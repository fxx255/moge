package com.moge.app.data.figure

import com.moge.app.imaging.FigurePaper
import android.graphics.Bitmap
import android.util.Log
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * 图表 PNG 的持久化骨架：函数图与框图共用。
 *
 * 目录结构（都在 filesDir 下，系统不会像 cacheDir 那样按需清空）：
 * - `<prefix>_<variant>_<key>.png`：按配色区分变体，按需渲染；
 * - `spec_<key>.json`：与主题无关的 spec 台账。PNG 丢了、被「清理图表缓存」删了，
 *   或者用户切换了日夜主题，都凭它原样重画，不会出现「图表已过期」的空白占位。
 *
 * [key] 只由 spec 内容和渲染版本决定，与屏幕尺寸无关：重画总是写回同一个文件名，
 * 消息里存的路径永远有效。
 *
 * 任何异常都吞掉返回 null —— 画不出图绝不能影响文字回答。
 */
abstract class FigureImageStore<T>(
    private val rootDir: () -> File,
    private val dirName: String,
    private val prefix: String,
    private val serializer: KSerializer<T>,
    /** 改过布局、字体或配色后递增，让旧 PNG 失效。 */
    private val renderVersion: String,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        allowSpecialFloatingPointValues = true
    }

    protected abstract fun draw(spec: T, paper: FigurePaper): Bitmap

    /** 日志里帮助复现的 spec 摘要。 */
    protected abstract fun describe(spec: T): String

    fun dir(): File = File(rootDir(), dirName).apply { mkdirs() }

    fun render(spec: T, dark: Boolean): String? = render(spec, FigurePaper.classic(dark))

    @Synchronized
    fun render(spec: T, paper: FigurePaper): String? {
        val encoded = runCatching { json.encodeToString(serializer, spec) }
            .onFailure { Log.w(TAG, "$prefix spec encode failed: ${describe(spec)}", it) }
            .getOrNull() ?: return renderUncached(spec, paper)
        val key = sha256("$renderVersion:$encoded")
        val sidecar = File(dir(), "spec_$key.json")
        // Always repair a truncated ledger when we have the original spec again,
        // even if its PNG is already cached. Theme changes need both.
        runCatching {
            val bytes = encoded.toByteArray()
            if (!sidecar.isFile || sidecar.length() != bytes.size.toLong() || !sidecar.readBytes().contentEquals(bytes)) {
                writeAtomically(sidecar) { out -> out.write(bytes); out.fd.sync() }
            }
        }.onFailure { Log.w(TAG, "$prefix sidecar write failed: ${describe(spec)}", it) }
        val variant = variant(paper)
        return drawTo(spec, paper, pngFile(key, variant))?.also {
            runCatching { versionFile(key, variant).writeText(renderVersion) }
        }
    }

    /**
     * 把消息里存的路径解析成**当前主题**下可用的 PNG：
     * 主题和渲染版本均匹配才复用 PNG；否则凭台账重画，历史消息路径保持有效。
     */
    fun resolve(storedPath: String, dark: Boolean): String? = resolve(storedPath, FigurePaper.classic(dark))

    @Synchronized
    fun resolve(storedPath: String, paper: FigurePaper): String? {
        val name = File(storedPath).name
        val key = keyOf(name)
        if (key == null) {
            // 不是本 store 命名的文件（例如 spec 编码失败时的一次性 PNG），只能原样使用
            return storedPath.takeIf { isUsable(File(it)) }
        }
        val variant = variant(paper)
        val target = pngFile(key, variant)
        if (completePng(target) && runCatching { versionFile(key, variant).readText() }.getOrNull() == renderVersion) {
            return target.absolutePath
        }
        val sidecar = File(dir(), "spec_$key.json")
        if (!sidecar.isFile) {
            return storedPath.takeIf { isUsable(File(it)) }
        }
        val encoded = runCatching { sidecar.readText() }.getOrNull()
            ?: return storedPath.takeIf { isUsable(File(it)) }
        val stale = key != sha256("$renderVersion:$encoded")
        val spec = runCatching { json.decodeFromString(serializer, encoded) }
            .onFailure { Log.w(TAG, "$prefix sidecar decode failed: ${sidecar.name}", it) }
            .getOrNull() ?: return storedPath.takeIf { isUsable(File(it)) }
        return drawTo(spec, paper, target, forceRefresh = stale)?.also {
            runCatching { versionFile(key, variant).writeText(renderVersion) }
        } ?: storedPath.takeIf { isUsable(File(it)) }
    }

    /** 只读取本目录中已保存的台账，不要求 PNG 仍在缓存中。 */
    @Synchronized
    fun readSpec(storedPath: String): T? {
        val file = File(storedPath)
        val key = keyOf(file.name) ?: return null
        if (file.parentFile != dir()) return null
        val ledger = File(dir(), "spec_$key.json")
        if (!ledger.isFile || ledger.length() !in 1L..1_048_576L) return null
        return try {
            json.decodeFromString(serializer, ledger.readText())
        } catch (_: java.io.IOException) { null }
        catch (_: IllegalArgumentException) { null }
    }

    /** 是否是本 store 生成的文件路径。 */
    fun owns(path: String): Boolean = keyOf(File(path).name) != null

    /** PNG 占用字节数（台账很小，不计入）。 */
    fun pngBytes(): Long = dir().listFiles()?.filter { it.name.endsWith(".png") }?.sumOf { it.length() } ?: 0L

    /** 删掉所有 PNG，保留台账；之后显示时会按需重画。返回删掉的字节数。 */
    @Synchronized
    fun clearPngs(): Long {
        var freed = 0L
        dir().listFiles()?.filter { it.name.endsWith(".png") }?.forEach { file ->
            val size = file.length()
            if (file.delete()) freed += size
        }
        return freed
    }

    /**
     * 删掉没有任何消息引用、且早于 [cutoffMs] 的 PNG 与台账；返回删掉的字节数。
     * 同一 key 的所有配色变体与台账同进退：消息只存其中一个变体的路径。
     * [dryRun] 时只统计不删。
     */
    @Synchronized
    fun retainOnly(referencedNames: Set<String>, cutoffMs: Long, dryRun: Boolean = false): Long {
        val keys = referencedNames.mapNotNull(::keyOf).toSet()
        var freed = 0L
        dir().listFiles()?.filter { it.isFile && it.lastModified() < cutoffMs }?.forEach { file ->
            val key = keyOf(file.name) ?: Regex("^spec_([0-9a-f]{64})\\.json$").find(file.name)?.groupValues?.get(1)
                ?: versionName.matchEntire(file.name)?.groupValues?.get(1)
            val referenced = if (key != null) key in keys else file.name in referencedNames
            if (!referenced) {
                val size = file.length()
                if (dryRun || file.delete()) freed += size
            }
        }
        return freed
    }

    private fun renderUncached(spec: T, paper: FigurePaper): String? {
        val file = File(dir(), "${prefix}_once_${System.nanoTime()}.png")
        return drawTo(spec, paper, file)
    }

    private fun drawTo(spec: T, paper: FigurePaper, file: File, forceRefresh: Boolean = false): String? {
        if (!forceRefresh && completePng(file)) return file.absolutePath
        return runCatching {
            val bitmap = draw(spec, paper)
            try {
                writeAtomically(file) { out -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
            } finally {
                bitmap.recycle()
            }
            file.absolutePath
        }.onFailure { error ->
            Log.w(TAG, "$prefix render failed: ${describe(spec)}", error)
        }.getOrNull()
    }

    // Commit in one step. Never delete an older readable file on an unsuccessful write.
    private fun writeAtomically(file: File, encode: (FileOutputStream) -> Unit) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temporary).use(encode)
            check(temporary.length() > 0)
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }

    // The spec key stays stable. Include the actual colors in the variant so the
    // shared thumbnail cache and simultaneous exports never alias another theme.
    private fun variant(paper: FigurePaper): String {
        val mode = if (paper.dark) "dark" else "light"
        if (paper.isClassic) return mode
        val colors = "${paper.background}:${paper.ink}:${paper.muted}:${paper.enhanced}"
        return "$mode-" + sha256(colors).take(16)
    }

    private fun pngFile(key: String, variant: String): File = File(dir(), "${prefix}_${variant}_$key.png")

    private fun versionFile(key: String, variant: String): File = File(dir(), "render_${variant}_$key.version")

    private val pngName = Regex("${Regex.escape(prefix)}_${VARIANT_KEY}\\.png")
    private fun keyOf(fileName: String): String? = pngName.matchEntire(fileName)?.groupValues?.get(1)

    private fun isUsable(file: File): Boolean = file.isFile && file.length() > 0

    // Only our own Bitmap.compress output is guaranteed to have this envelope.
    // A non-empty truncated file otherwise shadows the ledger forever. Read only
    // the signature and final IEND chunk; a full decode belongs to the caller.
    private fun completePng(file: File): Boolean {
        if (!file.isFile) return false
        return try {
            RandomAccessFile(file, "r").use { input ->
                val size = input.length()
                if (size < 45 || input.readLong() != PNG_SIGNATURE) return@use false
                input.seek(size - 12)
                input.readInt() == 0 && input.readLong() == PNG_IEND
            }
        } catch (_: IOException) { false }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val TAG = "FigureImageStore"
        const val VARIANT_KEY = "(?:light|dark)(?:-[0-9a-f]{16})?_([0-9a-f]{64})"
        val versionName = Regex("render_${VARIANT_KEY}\\.version")
        val PNG_SIGNATURE = 0x89504E470D0A1A0AuL.toLong()
        const val PNG_IEND = 0x49454E44AE426082L // IEND and its fixed CRC
    }
}
