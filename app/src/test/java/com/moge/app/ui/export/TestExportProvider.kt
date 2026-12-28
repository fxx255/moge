package com.moge.app.ui.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.moge.app.ui.viewer.fileProviderAuthority
import java.io.File
import java.lang.reflect.Proxy

internal fun withExportProvider(context: Context, block: (String) -> Unit) {
    // Use FileProvider's actual narrow path strategy. Manifest resources are independently
    // packaged by Android; this test deliberately needs no app/Activity or DI startup.
    val authority = fileProviderAuthority(context)
    val cacheField = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    val cache = cacheField.get(null) as MutableMap<String, Any>
    val type = Class.forName("androidx.core.content.FileProvider\$SimplePathStrategy")
    val strategy = type.getDeclaredConstructor(String::class.java).apply { isAccessible = true }.newInstance(authority)
    type.getDeclaredMethod("addRoot", String::class.java, File::class.java).apply { isAccessible = true }
        .invoke(strategy, ExportLimits.CACHE_DIRECTORY, File(context.cacheDir, ExportLimits.CACHE_DIRECTORY))
    // FileProvider hardcodes Android '/' canonical-path separators. On a Windows JVM its
    // real strategy rejects even valid paths, so adapt ONLY URI lookup for that host.
    val providerStrategy = if (File.separatorChar != '\\') strategy else {
        val contract = Class.forName("androidx.core.content.FileProvider\$PathStrategy")
        val root = File(context.cacheDir, ExportLimits.CACHE_DIRECTORY).canonicalFile.toPath()
        Proxy.newProxyInstance(contract.classLoader, arrayOf(contract)) { _, method, args ->
            check(method.name == "getUriForFile")
            val path = (args!![0] as File).canonicalFile.toPath()
            require(path.startsWith(root))
            Uri.Builder().scheme("content").authority(authority).appendPath(ExportLimits.CACHE_DIRECTORY)
                .apply { root.relativize(path).forEach { appendPath(it.toString()) } }.build()
        }
    }
    val previous = cache.put(authority, providerStrategy)
    try {
        block(authority)
    } finally {
        if (previous == null) cache.remove(authority) else cache[authority] = previous
    }
}
