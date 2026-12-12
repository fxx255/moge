package com.moge.app.ui.solve

import com.moge.app.ui.theme.World
import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.moge.app.ui.theme.MogeTheme
import kotlin.math.cos
import kotlin.math.sin

private val AttachmentActionSize = 48.dp
private val AttachmentFanRadius = 86.dp
private const val DiagonalProjection = 0.70710677f

/** A separate window keeps the fan out of the composer's measurements and clipping. */
@Composable
internal fun ComposerAttachmentMenu(
    enabled: Boolean,
    photosEnabled: Boolean,
    onTakePhoto: () -> Unit,
    onPickPhotos: () -> Unit,
    onPickDocument: () -> Unit,
    composerHeight: Dp = 64.dp,
) {
    var expanded by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val motion = MogeTheme.motionEnabled
    val shadowInset = 24.dp
    val density = LocalDensity.current
    val shadowInsetPx = with(density) { shadowInset.roundToPx() }
    LaunchedEffect(expanded, enabled, motion) {
        if (!enabled) expanded = false
        val opening = expanded && enabled
        if (opening) visible = true
        if (motion) progress.animateTo(if (opening) 1f else 0f,
            tween(if (opening) 320 else 180, easing = FastOutSlowInEasing))
        else progress.snapTo(if (opening) 1f else 0f)
        if (!opening) visible = false
    }
    Box(Modifier.size(AttachmentActionSize)) {
        AttachmentToggle(expanded, enabled, progress, onClick = { expanded = !expanded },
            modifier = if (visible) Modifier.clearAndSetSemantics {}.drawWithContent {} else Modifier)
        if (visible) Popup(
            popupPositionProvider = remember(shadowInsetPx) { AttachmentFanPositionProvider(shadowInsetPx) },
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = true, clippingEnabled = false),
        ) {
            // Android's popup has its own density. Keep the pivot, shadow and action sizes in the same units as the composer.
            CompositionLocalProvider(LocalDensity provides density) {
                AttachmentFan(expanded, enabled, photosEnabled, progress, shadowInset, composerHeight,
                    onDismiss = { expanded = false }, onTakePhoto, onPickPhotos, onPickDocument)
            }
        }
    }
}

@Composable
private fun AttachmentFan(
    expanded: Boolean,
    enabled: Boolean,
    photosEnabled: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    shadowInset: Dp,
    composerHeight: Dp,
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickPhotos: () -> Unit,
    onPickDocument: () -> Unit,
) {
    val strings = rememberAppStrings()
    val dismiss by rememberUpdatedState(onDismiss)
    val halfAction = AttachmentActionSize / 2
    // The diagonal buttons sit lowest. Lift the entire fan above a multiline composer.
    val extraRise = (composerHeight / 2 + halfAction + 4.dp - AttachmentFanRadius * DiagonalProjection)
        .coerceAtLeast(0.dp)
    BoxWithConstraints(Modifier.pointerInput(Unit) {
        detectTapGestures { dismiss() }
    }.size(184.dp + shadowInset * 2, 176.dp + shadowInset * 2 + extraRise)) {
        // Android limits the popup to the visible window, even when clipping is disabled.
        val pivotX = maxWidth / 2
        val pivotY = maxHeight - shadowInset - halfAction
        val radiusX = ((pivotX - halfAction) / DiagonalProjection).coerceIn(0.dp, AttachmentFanRadius)
        val radiusY = (pivotY - halfAction).coerceIn(0.dp, AttachmentFanRadius)
        val rise = extraRise.coerceAtMost((pivotY - halfAction - radiusY).coerceAtLeast(0.dp))
        val actions = listOf(
            Triple(Icons.Outlined.PhotoCamera, strings.text(R.string.ui_take_photo_3da4b), onTakePhoto),
            Triple(Icons.Outlined.PhotoLibrary, strings.text(R.string.ui_choose_photos_97c18), onPickPhotos),
            Triple(Icons.Outlined.AttachFile, strings.text(R.string.ui_attach_documents_95594), onPickDocument),
        )
        actions.forEachIndexed { index, (icon, label, action) ->
            val available = enabled && expanded && (index == 2 || photosEnabled)
            Surface(onClick = { onDismiss(); action() }, enabled = available,
                shape = if (MogeTheme.world == World.Port) MaterialTheme.shapes.medium else CircleShape,
                shadowElevation = 6.dp, tonalElevation = if (MogeTheme.world == null) 3.dp else 0.dp,
                color = MaterialTheme.colorScheme.surface,
                border = when (MogeTheme.world) {
                    World.Port, World.Form -> BorderStroke(2.dp, MaterialTheme.colorScheme.outline)
                    World.Orbit -> BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
                    else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                },
                modifier = Modifier.align(AbsoluteAlignment.TopLeft).size(AttachmentActionSize).graphicsLayer {
                    // Auto creates a button-sized alpha buffer that crops the Surface's shadow.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    val fraction = progress.value
                    // Positive angular movement opens clockwise; reversing it closes counterclockwise.
                    val angle = Math.toRadians(-180.0 + (45.0 + index * 45.0) * fraction)
                    translationX = pivotX.toPx() + cos(angle).toFloat() * radiusX.toPx() * fraction - size.width / 2f
                    translationY = pivotY.toPx() + (sin(angle).toFloat() * radiusY.toPx() - rise.toPx()) * fraction - size.height / 2f
                    alpha = fraction
                    scaleX = 0.65f + 0.35f * fraction
                    scaleY = scaleX
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, label, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface
                        .copy(alpha = if (available) 1f else 0.38f))
                }
            }
        }
        // Include the pivot in the popup window so orbiting icons are never cut off.
        AttachmentToggle(expanded, enabled, progress, onClick = onDismiss,
            modifier = Modifier.align(Alignment.BottomCenter).offset(y = -shadowInset))
    }
}

@Composable
private fun AttachmentToggle(expanded: Boolean, enabled: Boolean,
    progress: Animatable<Float, AnimationVector1D>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val strings = rememberAppStrings()
    val world = MogeTheme.world
    val label = strings.text(if (expanded) R.string.ui_collapse_attachments_69b7e else R.string.ui_add_attachments_dba9e)
    val target = modifier.size(AttachmentActionSize).semantics {
        stateDescription = if (expanded) strings.text(R.string.ui_expanded_fa83a) else strings.text(R.string.ui_collapsed_5dd9d)
    }
    if (world != null) {
        WorldComposerButton(world, label, send = false, enabled = enabled, onClick = onClick, modifier = target) {
            45f * progress.value
        }
    } else IconButton(onClick = onClick, enabled = enabled, modifier = target) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.size(34.dp)) {
            Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Icon(Icons.Outlined.Add, label,
                    Modifier.size(22.dp).graphicsLayer { rotationZ = 45f * progress.value })
            }
        }
    }
}

private class AttachmentFanPositionProvider(private val shadowInsetPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        IntOffset(anchorBounds.center.x - popupContentSize.width / 2,
            anchorBounds.bottom - popupContentSize.height + shadowInsetPx)
}
