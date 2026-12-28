package com.moge.app.ui.solve

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.moge.app.R
import com.moge.app.ui.theme.World

/**
 * One uninterrupted painting per orientation. Register the lifted fragments in
 * the original portrait's coordinates so they stay attached under any crop.
 */
internal data class PlateProjection(
    val wide: Boolean,
    val zoom: Float,
    val left: Float,
    val top: Float,
    val origin: Offset,
    val scaleX: Float,
    val scaleY: Float,
)

@Composable
internal fun BoxWithConstraintsScope.IllustratedOpening(
    world: World, dark: Boolean, wide: Boolean, phase: FloatState?,
) {
    val scene: Int
    val sprites: Int
    when (world) {
        World.Garden -> {
            scene = if (wide) {
                if (dark) R.drawable.world_garden_night_wide else R.drawable.world_garden_day_wide
            } else if (dark) R.drawable.world_garden_night else R.drawable.world_garden_day
            sprites = if (dark) R.drawable.world_garden_night_layers else R.drawable.world_garden_day_layers
        }
        World.Tide -> {
            scene = if (wide) {
                if (dark) R.drawable.world_tide_night_wide else R.drawable.world_tide_day_wide
            } else if (dark) R.drawable.world_tide_night else R.drawable.world_tide_day
            sprites = if (dark) R.drawable.world_tide_night_layers else R.drawable.world_tide_day_layers
        }
        World.Port -> {
            scene = if (wide) {
                if (dark) R.drawable.world_port_night_wide else R.drawable.world_port_day_wide
            } else if (dark) R.drawable.world_port_night else R.drawable.world_port_day
            sprites = if (dark) R.drawable.world_port_night_layers else R.drawable.world_port_day_layers
        }
        else -> return
    }
    val art = ImageBitmap.imageResource(scene)
    val layers = ImageBitmap.imageResource(sprites)
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val zoom = maxOf(width / art.width, height / art.height)
    val spare = width - art.width * zoom
    val left = when {
        wide -> spare * .97f // Leave the lighthouse in frame even on a portrait tablet.
        world == World.Port -> minOf(spare / 2, spare + 40f * zoom)
        else -> spare / 2
    }
    val top = (height - art.height * zoom) * when {
        wide -> .42f
        world == World.Port -> .85f
        else -> .325f
    }
    fun register(x: Float, y: Float, sx: Float = 1f, sy: Float = 1f) =
        PlateProjection(wide, zoom, left, top, Offset(x, y), sx, sy)
    val projection = when {
        !wide -> register(0f, 0f)
        world == World.Port -> register(904f, -350f, 696f / 626, 1000f / 900)
        world == World.Tide -> register(800f, -352f, 800f / 626, 1.1f)
        dark -> register(835f, 178f - 822f * 822 / 1024, 765f / 852, 822f / 1024)
        else -> register(872f, 198f - 654f * 802 / 1192, 728f / 852, 802f / 1192)
    }
    val quality = if (world == World.Port) FilterQuality.None else FilterQuality.Medium
    Canvas(Modifier.matchParentSize()) {
        projection.onPlate(this) {
            drawImage(art, srcSize = IntSize(art.width, art.height), filterQuality = quality)
        }
    }
    val modifier = Modifier.matchParentSize()
    when (world) {
        World.Garden -> GardenLights(modifier, layers, projection, dark, phase)
        World.Tide -> TideHighlights(modifier, layers, projection, dark, phase)
        World.Port -> PixelHarbor(modifier, layers, projection, dark, phase)
        else -> Unit
    }
}

internal inline fun PlateProjection.onPlate(scope: DrawScope, draw: DrawScope.() -> Unit) = with(scope) {
    translate(left, top) { scale(zoom, Offset.Zero, draw) }
}

internal inline fun PlateProjection.portrait(scope: DrawScope, draw: DrawScope.() -> Unit) = onPlate(scope) {
    translate(origin.x, origin.y) { scale(scaleX, scaleY, Offset.Zero, draw) }
}

internal fun DrawScope.fragment(
    layers: ImageBitmap, x: Int, y: Int, width: Int, height: Int, left: Int, top: Int,
    quality: FilterQuality = FilterQuality.Low,
) {
    drawImage(layers, IntOffset(x, y), IntSize(width, height), IntOffset(left, top), filterQuality = quality)
}
