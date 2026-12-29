package com.moge.app.ui.solve

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import com.moge.app.ui.components.FibreOpacity
import com.moge.app.ui.components.paperFibre
import com.moge.app.ui.components.pixelFace
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World

@Composable
internal fun Modifier.worldScratchPad(world: World): Modifier {
    val c = MaterialTheme.colorScheme
    val solid = MogeTheme.enhancedContrast
    val edge = if (solid) c.onSurface else c.secondary
    val shape = world.shapes.medium
    return when (world) {
        World.Garden -> {
            val fibre = paperFibre(world)
            val note = background(c.surface, shape)
            val surface = if (fibre != null) note.background(fibre, shape, FibreOpacity) else note
            surface.border(1.dp, edge.copy(alpha = if (solid) 1f else .48f), shape).drawBehind {
                val u = 1.dp.toPx()
                drawLine(edge, Offset(u, 17 * u), Offset(u, size.height - 17 * u), 3 * u, StrokeCap.Round)
            }
        }
        World.Orbit -> background(c.surface, shape).border(1.dp, edge, shape).drawBehind {
            val u = 1.dp.toPx()
            for (i in -3..3) {
                val x = center.x + i * u * 7f
                drawLine(edge, Offset(x, 0f), Offset(x, (if (i == 0) 6f else 3f) * u), u)
            }
            drawCircle(c.surface, 4f * u, Offset(center.x, size.height))
            rotate(45f, Offset(center.x, size.height)) {
                drawRect(edge, Offset(center.x - 2 * u, size.height - 2 * u), Size(4 * u, 4 * u))
            }
        }
        World.Port -> pixelFace(radius = 7.dp, depth = 3.dp)
            .border(2.dp, c.outline, RoundedCornerShape(7.dp)).drawBehind {
                val u = 1.dp.toPx()
                drawRoundRect(c.outline, Offset(4 * u, 4 * u), Size(size.width - 8 * u, size.height - 8 * u),
                    CornerRadius(3 * u), style = Stroke(u))
            }
        World.Form -> background(c.surface, shape).border(2.dp, c.onSurface, shape).drawBehind {
            val u = 1.dp.toPx()
            drawRect(c.onSurface, Offset(0f, 2 * u), Size(5 * u, size.height - 4 * u))
            drawRect(c.primary, Offset(size.width - 42 * u, 0f), Size(26 * u, 5 * u))
            drawRect(c.secondary, Offset(size.width - 14 * u, 0f), Size(12 * u, 5 * u))
        }
        World.Tide -> if (solid) background(c.surface, shape).border(1.dp, edge, shape)
            else background(Brush.linearGradient(listOf(c.surface.copy(.97f), c.surfaceVariant.copy(.69f), c.surface)), shape)
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.89f), c.primary.copy(.35f),
                    Color.White.copy(.68f), c.primary.copy(.48f))), shape)
    }
}
