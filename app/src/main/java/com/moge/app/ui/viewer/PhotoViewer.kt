package com.moge.app.ui.viewer


import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.moge.app.data.image.QuestionPhotoFiles
import com.moge.app.data.image.GallerySaveRepository
import com.moge.app.ui.markdown.LocalFigurePathResolver
import com.moge.app.ui.photo.rotatePhotoAndSave
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.MonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ViewerSelection(val paths: List<String>, val index: Int, val generated: Boolean = false)

/**
 * 全屏看图：左右翻页、双指 / 双击缩放、下拉关闭，顶栏可保存到相册与系统分享。
 *
 * @param rotatable 用户照片可以逆时针旋转 90° 并原地保存（拍歪了能纠正，之后送模型的也是转正后的图）；
 *   生成的图表不开放旋转：它会按 spec 重画，旋转结果留不住。
 */
@Composable
internal fun PhotoViewer(
    paths: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    rotatable: Boolean = false,
    preferProcessed: Boolean = true,
    generated: Boolean = false,
) {
    val strings = rememberAppStrings()
    if (paths.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val context = LocalContext.current
    val gallery = remember(context) { GallerySaveRepository(context) }
    val scope = rememberCoroutineScope()
    val resolver = LocalFigurePathResolver.current
    val paper = MogeTheme.figurePaper
    val background = if (generated) Color(paper.background) else Color.Black
    val foreground = if (generated) MaterialTheme.colorScheme.onSurface else Color.White
    var busy by remember { mutableStateOf(false) }
    var permissionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, paths.lastIndex),
        pageCount = { paths.size },
    )

    val page = pagerState.currentPage.coerceIn(paths.indices)
    val current = paths[page]

    // 每次操作前都重新解析：用户可能刚在设置里清过图表缓存，或者切换过日夜主题
    fun withCurrentFile(
        processed: Boolean = preferProcessed, storedPath: String? = null,
        sharing: Boolean = false,
        action: suspend (String) -> String?,
    ) {
        if (busy || permissionTarget != null) return
        val stored = storedPath ?: current
        busy = true
        message = null
        scope.launch {
            try {
                // Read the selected page only on demand. A bitmap-only import
                // or an unreadable ledger still supports ordinary save and share.
                val spec = if (generated) resolver.readExportSpec(stored) else null
                if (spec != null) {
                    message = withFigurePng(context, spec, paper, sharing, action)
                    return@launch
                }
                val path = withContext(Dispatchers.IO) {
                    resolver.resolve(stored, paper)?.let { if (processed) QuestionPhotoFiles.displayPath(it) else it }
                }
                    ?: error(strings.text(R.string.ui_image_file_missing_831f9))
                message = action(path)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OutOfMemoryError) {
                message = strings.text(R.string.ui_operation_failed_try_again_51d3c)
            } catch (failure: Exception) {
                message = failure.message ?: strings.text(R.string.ui_operation_failed_try_again_51d3c)
            } finally {
                busy = false
            }
        }
    }

    fun saveToGallery(stored: String) {
        withCurrentFile(storedPath = stored) { path ->
            val result = withContext(Dispatchers.IO) { gallery.save(path) }
            if (result.alreadySaved) strings.text(R.string.ui_image_already_saved)
            else strings.text(R.string.ui_saved_to_album_1_s_3135c, result.album)
        }
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = permissionTarget
        permissionTarget = null
        if (granted && target != null) saveToGallery(target)
        else if (!granted) message = strings.text(R.string.ui_storage_permission_is_needed_to_save_aa370)
    }
    fun requestSave() {
        if (busy || permissionTarget != null || pagerState.isScrollInProgress) return
        if (galleryNeedsLegacyPermission() &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED) {
            permissionTarget = current
            legacyPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else saveToGallery(current)
    }

    val idle = !busy && permissionTarget == null
    val canExport = idle && !pagerState.isScrollInProgress
    // Gestures can retain an older callback while an export is in progress.
    fun dismissIfIdle() {
        if (!busy && permissionTarget == null) onDismiss()
    }

    LaunchedEffect(message) {
        if (message != null) {
            delay(2_500)
            message = null
        }
    }

    Dialog(
        onDismissRequest = ::dismissIfIdle,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(background).testTag("photo-viewer")
                .then(if (generated) Modifier.safeDrawingPadding() else Modifier),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, enabled = idle) {
                    Icon(Icons.Filled.Close, contentDescription = strings.text(R.string.ui_close_6c14b), tint = foreground)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (paths.size > 1) {
                        Text(
                            text = "${page + 1} / ${paths.size}",
                            color = foreground,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFamily),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    if (rotatable && !generated) {
                        IconButton(
                            enabled = idle,
                            onClick = {
                                withCurrentFile(processed = false) { path ->
                                    withContext(Dispatchers.IO) { rotatePhotoAndSave(path) }
                                    null
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = strings.text(R.string.ui_rotate_left_90_degrees_11e91), tint = foreground)
                        }
                    }
                    val saveIcon: @Composable () -> Unit = {
                        IconButton(enabled = canExport, onClick = ::requestSave) {
                            Icon(Icons.Filled.Download,
                                contentDescription = strings.text(R.string.ui_save_to_gallery_f32a9),
                                tint = if (generated) MaterialTheme.colorScheme.primary else foreground)
                        }
                    }
                    if (!generated) saveIcon()
                    IconButton(
                        enabled = canExport,
                        onClick = {
                            withCurrentFile(sharing = true) { path ->
                                shareImage(context, path)
                                null
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = strings.text(R.string.ui_share_7a924), tint = foreground)
                    }
                    if (generated) saveIcon()
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = idle,
                ) { page ->
                    ZoomableImage(
                        storedPath = paths[page],
                        foreground = foreground,
                        pageLabel = strings.text(R.string.ui_image_1_s_of_2_s_bffc8, page + 1, paths.size),
                        onTapToClose = ::dismissIfIdle,
                        onSwipeDownToClose = ::dismissIfIdle,
                        preferProcessed = preferProcessed,
                    )
                }
                // A brief export receipt must not shift the graph under a pinch or pan.
                if (generated) message?.let { text ->
                    Text(
                        text = text, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .background(Color(0xEE282828), RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            if (!generated) message?.let { text ->
                Text(
                    text = text,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .safeDrawingPadding()
                        .padding(bottom = 32.dp)
                        .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}
