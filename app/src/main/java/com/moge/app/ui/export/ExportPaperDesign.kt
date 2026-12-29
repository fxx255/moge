package com.moge.app.ui.export

import com.moge.app.imaging.FigurePaper
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withSave
import com.moge.app.R
import com.moge.app.data.prefs.AppFont
import com.moge.app.data.prefs.ExportPaperPreferences
import com.moge.app.data.prefs.ExportPaperTheme
import com.moge.app.data.prefs.ThemeStyle
import com.moge.app.ui.theme.World
import com.moge.app.ui.theme.appTypeface
import com.moge.app.ui.theme.worldPalette

/** null deliberately uses the unmodified notebook renderer, including the user's font. */
internal fun exportPaperDesign(
    context: Context, style: ThemeStyle, settings: ExportPaperPreferences,
): ExportPaperDesign? = when (settings.theme) {
    ExportPaperTheme.CLASSIC_GRID -> null
    ExportPaperTheme.CLEAN_WHITE -> ExportPaperDesign()
    ExportPaperTheme.FOLLOW_CURRENT -> if (style == ThemeStyle.DEFAULT) null else {
        val palette = worldPalette(style, settings.night, enhanced = false)
        val world = checkNotNull(palette.world)
        val scheme = palette.colors
        val heading = when (world) {
            World.Orbit -> AppFont.SOURCE_SERIF
            World.Tide -> AppFont.ROUNDED
            else -> world.font
        }
        val fibre = if (world == World.Garden) {
            val tile = BitmapFactory.decodeResource(context.resources, R.drawable.world_garden_fibre)
            BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        } else null
        ExportPaperDesign(
            world, settings.night, scheme.background.toArgb(), scheme.surface.toArgb(),
            scheme.onSurface.toArgb(), scheme.onSurfaceVariant.toArgb(), scheme.primary.toArgb(),
            scheme.secondary.toArgb(), scheme.outlineVariant.toArgb(), scheme.surfaceVariant.toArgb(),
            appTypeface(context, heading), fibre,
        )
    }
}

/**
 * Decorations use the 1080-unit layout grid and absolute page coordinates. A page may
 * be composited in dozens of 512px bands; motifs must never restart at a band edge.
 */
internal class ExportPaperDesign(
    private val world: World? = null,
    val night: Boolean = false,
    private val page: Int = Color.WHITE,
    val surface: Int = Color.WHITE,
    val ink: Int = Color.BLACK,
    val muted: Int = Color.DKGRAY,
    val primary: Int = Color.BLACK,
    val accent: Int = Color.DKGRAY,
    val rule: Int = 0xFFC0C0C0.toInt(),
    val tableHead: Int = 0xFFF3F3F3.toInt(),
    val displayFace: Typeface = Typeface.DEFAULT,
    private val fibre: Shader? = null,
) {
    val figurePaper = if (world == null) FigurePaper.LIGHT else FigurePaper(night, surface, ink, muted)
    val headingInk = if (world == World.Garden || world == World.Tide) primary else ink
    private val scale = ExportLimits.SCALE.toFloat()
    private val sheetWidth = ExportLimits.WIDTH / scale
    private val left = ExportLimits.MARGIN / scale
    private val right = sheetWidth - left

    private fun fill(value: Int, opacity: Int = 255) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = value
        alpha = opacity
    }

    private fun line(value: Int, thickness: Float = 1.5f, opacity: Int = 255) =
        fill(value, opacity).apply { style = Paint.Style.STROKE; strokeWidth = thickness }

    fun paintPage(canvas: Canvas, actualHeight: Int) = canvas.withSave {
        drawColor(page)
        val h = actualHeight / scale
        scale(scale, scale)
        when (world) {
            World.Garden -> {
                drawRect(0f, 0f, sheetWidth, h, fill(ink, 10).apply { shader = fibre })
                drawLine(left, 46f, right, 46f, line(primary, 1.2f, 119))
                drawLine(left, 46f, left + 92f, 46f, line(primary, 3f))
                sprig(this, right - 23f, 33f)
            }
            World.Orbit -> {
                val hair = line(accent, 1.3f, 176)
                drawRect(28f, 28f, sheetWidth - 28f, h - 28f, hair)
                drawRect(34f, 34f, sheetWidth - 34f, h - 34f, line(accent, .9f, 97))
                for (i in -18..18) {
                    val x = sheetWidth * .5f + 10f * i
                    drawLine(x, 34f, x, if (i % 6 == 0) 51f else 41f, hair)
                }
                for (x in listOf(31f, sheetWidth - 31f)) {
                    star(this, x, 31f, 14f)
                    star(this, x, h - 31f, 14f)
                }
            }
            World.Port -> {
                drawLine(left, 41f, right, 41f, line(ink, 3f))
                for (i in 0..2) {
                    val x = right - 59f + i * 22f
                    drawRect(x - 4, 32f, x + 17, 50f, fill(page))
                    drawRect(x, 34f, x + 13, 48f, fill(if (i == 1) primary else ink))
                }
            }
            World.Form -> {
                drawRect(left, 35f, right, 42f, fill(ink))
                drawRect(right - 179f, 27f, right - 76f, 52f, fill(primary))
                drawCircle(right - 45f, 39.5f, 16f, fill(accent))
            }
            World.Tide -> {
                val light = if (night) 0xFF06466D.toInt() else 0xFFB7E7F7.toInt()
                val lens = Paint().apply {
                    shader = LinearGradient(0f, 0f, 0f, 310f,
                        intArrayOf(light, tableHead, page), null, Shader.TileMode.CLAMP)
                }
                drawRect(0f, 0f, sheetWidth, 385f.coerceAtMost(h), lens)
                drawRoundRect(34f, 36f, sheetWidth - 34f, h - 36f, 41f, 41f, fill(surface))
                drawRoundRect(34f, 36f, sheetWidth - 34f, h - 36f, 41f, 41f, line(Color.WHITE, 2f, 100))
                drawRoundRect(left, 49f, left + 112f, 55f, 3f, 3f, fill(primary, 185))
            }
            null -> Unit
        }
    }

    fun decorateHeading(canvas: Canvas, y: Float, height: Float, textWidth: Float, isTitle: Boolean) = canvas.withSave {
        scale(scale, scale)
        val top = y / scale
        val bottom = (y + height) / scale
        val center = (top + bottom) / 2f
        val end = (left + textWidth / scale).coerceAtMost(right)
        when (world) {
            World.Garden -> {
                sprig(this, left - 32f, center)
                if (!isTitle && end + 55f < right) drawLine(end + 24f, center + 4f, right, center + 4f, line(primary, 1f, 100))
            }
            World.Orbit -> {
                if (!isTitle) {
                    star(this, left - 18f, center, 11f)
                    if (end + 76f < right) {
                        drawLine(end + 26f, center, right - 14f, center, line(accent, 1f, 185))
                        star(this, right, center, 7f)
                    }
                } else drawLine(left, bottom + 3f, right, bottom + 3f, line(accent, 1.3f))
            }
            World.Port -> {
                if (isTitle) {
                    drawRoundRect(left - 15f, top - 9f, right + 15f, bottom + 9f, 6f, 6f, fill(surface))
                    drawRoundRect(left - 20f, top - 11f, right + 20f, bottom + 11f, 8f, 8f, line(ink, 4f))
                    drawRoundRect(left - 13f, top - 4f, right + 13f, bottom + 4f, 3f, 3f, line(ink, 1.8f))
                } else {
                    val pixel = fill(primary)
                    for (i in -2..2) {
                        val w = 5 * (3 - kotlin.math.abs(i))
                        drawRect(left - 24f, center + i * 5f, left - 24f + w, center + (i + 1) * 5f, pixel)
                    }
                }
            }
            World.Form -> {
                if (isTitle) drawRect(left, bottom + 2f, right, bottom + 7f, fill(ink))
                else {
                    drawRect(left - 28f, top + 9f, left - 10f, bottom - 9f, fill(primary))
                    if (end + 72f < right) drawRect(end + 31f, center - 2f, right, center + 2f, fill(ink))
                }
            }
            World.Tide -> if (!isTitle) {
                drawRoundRect(left - 15f, top, (end + 25f).coerceAtMost(right + 15f), bottom, 30f, 30f, fill(tableHead))
            }
            null -> Unit
        }
    }

    private fun sprig(canvas: Canvas, x: Float, y: Float) = canvas.withSave {
        translate(x, y)
        rotate(18f)
        drawLine(0f, 16f, 0f, -12f, line(primary, 1.6f))
        val leaf = Path().apply {
            moveTo(0f, 0f)
            cubicTo(-12f, 0f, -16f, -9f, -18f, -16f)
            cubicTo(-8f, -15f, -2f, -11f, 0f, 0f)
        }
        drawPath(leaf, fill(primary))
        translate(0f, 8f)
        scale(-.83f, .83f)
        drawPath(leaf, fill(primary, 179))
    }

    private fun star(canvas: Canvas, x: Float, y: Float, r: Float) {
        val diamond = Path().apply {
            moveTo(x, y - r)
            quadTo(x + r * .23f, y - r * .18f, x + r, y)
            quadTo(x + r * .23f, y + r * .18f, x, y + r)
            quadTo(x - r * .23f, y + r * .18f, x - r, y)
            quadTo(x - r * .23f, y - r * .18f, x, y - r)
        }
        canvas.drawPath(diamond, fill(accent))
    }
}
