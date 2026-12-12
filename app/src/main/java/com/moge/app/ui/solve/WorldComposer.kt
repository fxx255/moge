package com.moge.app.ui.solve

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.moge.app.ui.components.WorldGlyph
import com.moge.app.ui.components.WorldIcon
import com.moge.app.ui.components.glassFace
import com.moge.app.ui.components.pixelFace
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World

@Composable
internal fun Modifier.worldNotice(): Modifier = if (MogeTheme.world == null) this else
    background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 6.dp)

@Composable
internal fun Modifier.worldComposer(world: World): Modifier {
    val c = MaterialTheme.colorScheme
    val enhanced = MogeTheme.enhancedContrast
    val shape = RoundedCornerShape(32.dp)
    return when (world) {
        World.Garden -> background(Brush.linearGradient(0f to c.surface, .42f to c.surface,
            1f to lerp(c.surface, c.surfaceVariant, .7f)), shape)
            .border(1.dp, if (enhanced) c.outline else c.outlineVariant, shape)
        World.Orbit -> background(c.surface, shape).border(1.dp, c.secondary, shape).drawBehind {
            val inset = 4.5.dp.toPx()
            drawRoundRect(c.secondary.copy(alpha = if (enhanced) .9f else .4f), Offset(inset, inset),
                Size(size.width - 2 * inset, size.height - 2 * inset), CornerRadius(27.dp.toPx()), style = Stroke(1.dp.toPx()))
        }
        World.Port -> pixelFace(radius = 23.dp, depth = 5.dp)
        World.Form -> drawBehind {
            drawRoundRect(c.onBackground, Offset(4.dp.toPx(), 5.dp.toPx()), size, CornerRadius(28.dp.toPx()))
        }.background(c.surface, RoundedCornerShape(28.dp)).border(2.dp, c.onBackground, RoundedCornerShape(28.dp))
        World.Tide -> glassFace(shape).drawBehind {
            val reflection = Color.White.copy(alpha = .78f)
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, reflection, Color.Transparent)),
                Offset(size.width * .12f, 1.dp.toPx()), Offset(size.width * .88f, 1.dp.toPx()), 2.dp.toPx())
        }
    }
}

/** Keep the entire 48dp target interactive without clipping the pixel key to a circular icon mask. */
@Composable
internal fun WorldComposerButton(
    world: World,
    label: String,
    send: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rotation: () -> Float = { 0f },
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val solid = MogeTheme.enhancedContrast
    val face = when {
        world == World.Port -> Modifier.pixelFace(if (send && !solid) Color(0xFFFF916D) else if (send) c.primary else c.surfaceVariant,
            radius = 8.dp, depth = 3.dp, interaction = interaction)
        !send && world == World.Form -> Modifier.border(1.dp, c.onSurface, CircleShape)
        !send && world == World.Orbit -> Modifier.background(c.surfaceVariant, CircleShape).border(1.dp, c.secondary, CircleShape)
        !send -> Modifier.background(c.surfaceVariant, CircleShape)
        world == World.Tide && !solid -> Modifier.drawBehind {
            drawCircle(Brush.radialGradient(0f to Color(0xFF65E5FF), .4f to Color(0xFF0373A4),
                .78f to Color(0xFF074083), 1f to Color(0xFF6EA8D9),
                center = Offset(size.width * .35f, size.height * .10f), radius = size.width * .95f))
        }
        else -> Modifier.background(c.primary, CircleShape)
    }
    val ink = when {
        send && world == World.Port && !solid -> Color(0xFF152549)
        send && world == World.Tide && !solid -> Color.White
        send -> c.onPrimary
        world == World.Form -> c.onSurface
        else -> c.secondary
    }
    Box(modifier.size(48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick,
        interactionSource = interaction, indication = ripple(bounded = false, radius = 22.dp)),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(if (world == World.Port) 41.dp else 40.dp).graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = if (enabled || solid) 1f else if (world == World.Port || world == World.Tide) .7f else .52f
        }.then(face), contentAlignment = Alignment.Center) {
            if (send) WorldIcon(WorldGlyph.Send, Icons.AutoMirrored.Filled.Send, label, Modifier.size(21.dp), ink)
            else Icon(Icons.Outlined.Add, label, Modifier.size(22.dp).graphicsLayer { rotationZ = rotation() }, tint = ink)
        }
    }
}
