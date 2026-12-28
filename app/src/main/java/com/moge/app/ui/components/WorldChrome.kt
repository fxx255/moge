package com.moge.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moge.app.R
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World

@Composable
internal fun worldPageBrush(world: World?): Brush? {
    val c = MaterialTheme.colorScheme
    return when (world) {
        World.Garden -> Brush.linearGradient(0f to c.background, .45f to c.background, 1f to c.surfaceVariant)
        World.Tide -> Brush.verticalGradient(0f to c.background, .55f to c.background,
            .85f to c.surfaceVariant, 1f to c.background)
        else -> null
    }
}

@Composable
internal fun paperFibre(world: World?): Brush? {
    if (world != World.Garden || MogeTheme.enhancedContrast) return null
    val paper = ImageBitmap.imageResource(R.drawable.world_garden_fibre)
    return remember(paper) { ShaderBrush(ImageShader(paper, TileMode.Repeated, TileMode.Repeated)) }
}

internal const val FibreOpacity = .039f

@Composable
internal fun Modifier.worldPage(world: World): Modifier {
    val page = worldPageBrush(world)?.let { background(it) } ?: background(MaterialTheme.colorScheme.background)
    val fibre = paperFibre(world) ?: return page
    return page.background(fibre, alpha = FibreOpacity)
}

@Composable
internal fun Modifier.worldHeaderRule(home: Boolean = false): Modifier {
    val world = MogeTheme.world ?: return this
    val colors = MaterialTheme.colorScheme
    return drawBehind {
        val w = size.width
        val y = size.height - 1.dp.toPx()
        fun rule(from: Float, to: Float, ink: Color, thickness: Float = 1f) =
            drawLine(ink, Offset(w * from, y), Offset(w * to, y), thickness.dp.toPx())
        when (world) {
            World.Garden -> if (!home) rule(.07f, .93f, colors.outlineVariant)
            World.Orbit -> {
                rule(.055f, .16f, colors.secondary); rule(.17f, .83f, colors.outlineVariant)
                rule(.84f, .945f, colors.secondary)
            }
            World.Form -> if (home) rule(.06f, 1f, colors.onBackground, 1.6f)
            else -> Unit
        }
    }
}

@Composable
internal fun Modifier.pixelFace(
    fill: Color = MaterialTheme.colorScheme.surface,
    radius: Dp = 10.dp,
    depth: Dp = 4.dp,
    edge: Color = MaterialTheme.colorScheme.outline,
    interaction: InteractionSource? = null,
): Modifier {
    val enhanced = MogeTheme.enhancedContrast
    val shade = if (MogeTheme.paper.isChalk) Color(0xFF080C2F) else Color(0xFF203D5C)
    val shape = RoundedCornerShape(radius)
    val face = if (enhanced) Modifier.background(fill, shape) else Modifier
        .background(Brush.verticalGradient(0f to lerp(fill, Color.White, .12f), .98f to fill,
            1f to lerp(fill, shade, .2f)), shape)
    // Only the key face travels. Both the baseline shadow and touch bounds stay put.
    val press = if (interaction != null && MogeTheme.motionEnabled) {
        val pressed = interaction.collectIsPressedAsState()
        Modifier.drawWithContent {
            val travel = if (pressed.value) depth.toPx() * .75f else 0f
            translate(top = travel) { this@drawWithContent.drawContent() }
        }
    } else Modifier
    return drawBehind {
        drawRoundRect(shade, Offset(0f, depth.toPx()), size, CornerRadius(radius.toPx()))
    }.then(press).then(face).border(2.dp, edge, shape)
}

@Composable
internal fun Modifier.glassFace(shape: Shape = CircleShape, clear: Boolean = false): Modifier {
    val c = MaterialTheme.colorScheme
    val dark = MogeTheme.paper.isChalk
    if (MogeTheme.enhancedContrast) return background(c.surface, shape).border(1.dp, c.outline, shape)
    val glint = if (dark) Color(0x8980DCF1) else Color(0xEEFFFFFF)
    val base = if (clear) c.surface.copy(alpha = .46f) else c.surface.copy(alpha = .97f)
    val end = c.surfaceVariant.copy(alpha = if (clear) .31f else .94f)
    return shadow(if (clear) 2.dp else 6.dp, shape, clip = false, ambientColor = c.primary, spotColor = c.primary)
        .background(Brush.linearGradient(listOf(base, end)), shape)
        .border(1.dp, Brush.linearGradient(listOf(glint, glint.copy(alpha = .32f), glint)), shape)
}

@Composable
internal fun WorldActions(home: Boolean = false, content: @Composable () -> Unit) {
    val world = MogeTheme.world
    val c = MaterialTheme.colorScheme
    val plate = when (world) {
        World.Garden -> Modifier.background(c.surface.copy(alpha = if (MogeTheme.enhancedContrast) 1f else .86f), CircleShape)
            .border(1.dp, c.outlineVariant, CircleShape)
        World.Tide -> Modifier.glassFace(clear = home)
        else -> Modifier
    }
    Row(plate, horizontalArrangement = if (world == World.Port) Arrangement.spacedBy(8.dp) else Arrangement.Start) {
        content()
    }
}

@Composable
internal fun Modifier.worldModeButton(world: World, interaction: InteractionSource): Modifier = when (world) {
    World.Tide -> glassFace(clear = true)
    World.Port -> pixelFace(interaction = interaction)
    else -> this
}

/** Pixel paths use the same 24-unit grid as the standard icons, keeping hit bounds and labels intact. */
internal enum class WorldGlyph(val path: String) {
    Solve("M1 8h4V6h4V4h6v2h4v2h4v2h-4v2h-4v2H9v-2H5v-2H1zM5 10v6h3v2h8v-2h3v-6m3 0v6"),
    Chat("M4 4h16v2h2v10h-2v2H8v2H5v2H3V6h1zM7 9h10M7 13h6"),
    Settings("M9 2h6v4h4v3h3v6h-3v3h-4v4H9v-4H5v-3H2V9h3V6h4zM9 9h6v6H9z"),
    History("M3 5v6h6M3 9h2V6h2V4h3V3h6v2h3v2h2v10h-2v2h-3v2H9v-2H6v-2M12 7v6h4"),
    Send("M4 3h2v2h4v2h4v2h4v2h3v2h-3v2h-4v2h-4v2H6v2H4v-6h3V9H4zM7 12h6"),
}

@Composable
internal fun WorldIcon(glyph: WorldGlyph, standard: ImageVector, label: String?, modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current) {
    val world = MogeTheme.world
    val dot = world == World.Form && (glyph == WorldGlyph.Solve || glyph == WorldGlyph.Chat)
    if (world != World.Port && !dot) {
        Icon(standard, label, modifier, tint = tint)
        return
    }
    val red = if (MogeTheme.paper.isChalk) Color(0xFFFC573D) else Color(0xFFE14428)
    val path = remember(glyph) { PathParser().parsePathString(glyph.path).toPath() }
    Canvas(modifier.size(22.dp).semantics { if (label != null) contentDescription = label }) {
        if (dot) drawCircle(red, size.minDimension * .44f)
        else scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            if (glyph == WorldGlyph.Send) drawPath(path, tint)
            else drawPath(path, tint, style = Stroke(2f, cap = StrokeCap.Square))
        }
    }
}
