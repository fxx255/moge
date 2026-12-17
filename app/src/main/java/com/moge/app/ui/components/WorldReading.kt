package com.moge.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World

@Composable
internal fun Modifier.worldQuestion(world: World): Modifier {
    val c = MaterialTheme.colorScheme
    val fill = MogeTheme.paper.stickyNote
    return when (world) {
        World.Garden -> {
            val shape = RoundedCornerShape(25.dp, 6.dp, 25.dp, 25.dp)
            // Paint the edge inside the bubble so it never takes space from text or formulas.
            background(c.primary.copy(alpha = .55f), shape).drawWithCache {
                val inset = 2.dp.toPx().coerceAtMost(size.width)
                val face = shape.createOutline(Size(size.width - inset, size.height), layoutDirection, this)
                onDrawBehind { translate(left = inset) { drawOutline(face, fill) } }
            }
        }
        World.Orbit -> background(fill, RoundedCornerShape(10.dp, 10.dp, 4.dp, 10.dp))
        World.Port -> pixelFace(fill, 11.dp)
        World.Form -> drawBehind { drawRect(c.secondary, size = Size(6.dp.toPx(), size.height)) }
        World.Tide -> {
            val shape = RoundedCornerShape(25.dp, 25.dp, 5.dp, 25.dp)
            background(fill, shape).border(1.dp, c.onPrimary.copy(.28f), shape)
        }
    }
}

@Composable
internal fun Modifier.worldAnswer(world: World): Modifier {
    val c = MaterialTheme.colorScheme
    return when (world) {
        World.Garden -> this
        World.Orbit -> drawBehind {
            drawLine(c.secondary, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
            val marker = Offset(size.width - 6.dp.toPx(), 0f)
            rotate(45f, marker) { drawRect(c.secondary, marker - Offset(4.dp.toPx(), 4.dp.toPx()),
                Size(8.dp.toPx(), 8.dp.toPx())) }
            val start = Offset(3.dp.toPx(), 57.dp.toPx())
            val end = Offset(start.x, size.height - 48.dp.toPx())
            if (end.y - start.y >= 36.dp.toPx()) {
                drawLine(c.secondary, start, end, 1.dp.toPx(), pathEffect =
                    PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx())))
                drawCircle(c.secondary, 3.dp.toPx(), start)
                drawCircle(c.secondary, 3.dp.toPx(), end)
            }
        }
        World.Port -> pixelFace(radius = 12.dp)
        World.Form -> drawBehind { drawLine(c.onSurface, Offset.Zero, Offset(size.width, 0f), 2.dp.toPx()) }
        World.Tide -> {
            val shape = RoundedCornerShape(7.dp, 25.dp, 25.dp, 25.dp)
            background(c.surface, shape).border(1.dp, c.onSurface.copy(.15f), shape)
        }
    }
}

@Composable
internal fun Modifier.worldLabel(): Modifier {
    val c = MaterialTheme.colorScheme
    return when (MogeTheme.world) {
        World.Garden -> drawBehind {
            val pivot = Offset(6.dp.toPx(), center.y)
            rotate(-30f, pivot) {
                val u = 1.dp.toPx()
                drawPath(Path().apply {
                    moveTo(0f, center.y + u); quadraticTo(4 * u, center.y - 6 * u, 12 * u, center.y - u)
                    quadraticTo(8 * u, center.y + 6 * u, 0f, center.y + u)
                }, c.primary)
            }
        }.padding(start = 21.dp)
        World.Form -> background(c.primary).padding(horizontal = 9.dp, vertical = 3.dp)
        else -> this
    }
}

@Composable
internal fun Modifier.worldSection(): Modifier {
    val c = MaterialTheme.colorScheme
    return when (MogeTheme.world) {
        World.Garden -> background(c.surface, RoundedCornerShape(5.dp, 22.dp, 22.dp, 5.dp)).drawBehind {
            for (x in listOf(1.dp.toPx(), 4.dp.toPx())) drawLine(c.primary, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        }
        World.Orbit -> background(c.surface, MaterialTheme.shapes.medium).border(1.dp, c.secondary, MaterialTheme.shapes.medium)
        World.Port -> pixelFace()
        World.Form -> worldAnswer(World.Form)
        World.Tide -> glassFace(MaterialTheme.shapes.medium)
        null -> paperCard(c.surface, MogeTheme.paper.cardStroke)
    }
}
