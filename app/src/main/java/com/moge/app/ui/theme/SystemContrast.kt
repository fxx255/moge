package com.moge.app.ui.theme

import android.app.UiModeManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun rememberSystemContrast(): Boolean =
    if (Build.VERSION.SDK_INT >= 34) observeSystemContrast() else false

@RequiresApi(34)
@Composable
private fun observeSystemContrast(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(UiModeManager::class.java) } ?: return false
    var enhanced by remember(manager) { mutableStateOf(manager.contrast > 0f) }
    DisposableEffect(context, manager) {
        val listener = UiModeManager.ContrastChangeListener { contrast -> enhanced = contrast > 0f }
        manager.addContrastChangeListener(context.mainExecutor, listener)
        enhanced = manager.contrast > 0f
        onDispose { manager.removeContrastChangeListener(listener) }
    }
    return enhanced
}
