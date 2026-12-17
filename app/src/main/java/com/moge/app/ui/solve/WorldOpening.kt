package com.moge.app.ui.solve

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.moge.app.R
import com.moge.app.domain.ConversationMode
import com.moge.app.ui.localization.rememberAppStrings
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World

/** Edge-to-edge opening. Only the page moves; the real header and composer stay in their measured layers. */
@Composable
internal fun WorldOpening(mode: ConversationMode, active: Boolean = true) {
    val world = MogeTheme.world ?: return
    val dark = MogeTheme.paper.isChalk
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(colors.background).testTag("world-opening")) {
        if (maxWidth <= 0.dp || maxHeight <= 0.dp) return@BoxWithConstraints
        // A portrait tablet can already fit a side-by-side composition.
        val aspect = maxWidth / maxHeight
        val phase = rememberOpeningPhase(world, active)
        val wide = when (world) {
            World.Garden, World.Tide, World.Port -> aspect >= .73f
            else -> aspect > 1f
        }
        when (world) {
            World.Orbit -> CelestialMap(dark, wide, phase)
            World.Form -> CompositionPoster(dark, wide, phase)
            World.Port -> PixelHarbor(dark, phase)
            World.Garden, World.Tide -> {
                val garden = world == World.Garden
                val scene = if (garden) {
                    if (dark) R.drawable.world_garden_night else R.drawable.world_garden_day
                } else {
                    if (dark) R.drawable.world_tide_night else R.drawable.world_tide_day
                }
                val paper = when {
                    garden -> if (dark) Color(0xFF06261E) else Color(0xFFFFF2D9)
                    dark -> Color(0xFF03132E)
                    else -> Color(0xFFCCE3FF)
                }
                // Limit magnification by height even in a very wide multi-window layout.
                val width = if (wide) minOf(maxWidth * .69f, maxHeight * .8f) else maxWidth
                if (wide) Spacer(Modifier.matchParentSize().background(paper))
                val artwork = ImageBitmap.imageResource(scene)
                val bias = if (!wide) -.35f else if (garden) .14f else .24f
                val panel = Modifier.fillMaxHeight().width(width).align(Alignment.CenterEnd)
                Image(artwork, null, panel.drawWithContent {
                        drawContent()
                        if (wide) drawRect(Brush.horizontalGradient(listOf(paper, paper.copy(alpha = 0f)),
                            endX = size.width * if (garden) .42f else .32f))
                    },
                    alignment = BiasAlignment(0f, bias),
                    contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
                if (phase != null) {
                    if (garden) GardenLights(panel, dark, wide, phase)
                    else TideHighlights(panel, artwork, bias, dark, phase)
                }
            }
        }
        if (maxHeight < 310.dp) return@BoxWithConstraints
        val split = world == World.Form || world == World.Garden
        val centered = world == World.Orbit || (!wide && !split)
        val left = when {
            centered -> 0f
            world == World.Form -> if (wide) .09f else .06f
            world == World.Port || world == World.Tide -> .02f
            wide -> .11f
            else -> .10f
        }
        val top = when {
            world == World.Orbit -> 0f
            world == World.Port && aspect >= .66f && aspect < .95f -> .13f
            wide && world == World.Port -> .29f
            wide -> .31f
            world == World.Port -> .26f
            world == World.Garden -> .25f
            else -> .24f
        }
        val available = when {
            world == World.Orbit -> (maxHeight * (if (wide) .28f else .244f)).coerceAtMost(maxWidth * .87f)
            wide -> maxWidth * (if (split) .35f else .53f)
            world == World.Form -> maxWidth * .57f
            split -> maxWidth * .53f
            else -> maxWidth * .9f
        }
        val alignment = when {
            world == World.Orbit -> Alignment.Center
            centered -> Alignment.TopCenter
            else -> Alignment.TopStart
        }
        val duration = if (MogeTheme.motionEnabled) 220 else 0
        val preferred = when (world) {
            World.Garden -> if (wide) 46 else 33
            World.Form -> if (wide) 64 else 46
            World.Orbit -> if (wide) 23 else 21
            World.Port -> if (wide) 36 else 27
            World.Tide -> if (wide) 38 else 30
        }
        val y = if (world == World.Orbit) 0.dp else maxOf(88.dp, maxHeight * top)
        AnimatedContent(mode, Modifier.align(alignment).offset(x = maxWidth * left, y = y).width(available),
            contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
            transitionSpec = { (fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))).using(null) },
            label = "world-greeting") { selected ->
            val strings = rememberAppStrings()
            val chat = selected == ConversationMode.CHAT
            val text = strings.text(when {
                split && chat -> R.string.world_chat_lines
                split -> R.string.world_solve_lines
                chat -> R.string.ui_what_shall_we_talk_about_ad45d
                else -> R.string.ui_what_would_you_like_to_solve_c1b45
            })
            Greeting(world, text, preferred, split, maxHeight.value)
        }
    }
}

@Composable
private fun Greeting(world: World, text: String, preferred: Int, split: Boolean, height: Float) {
    val enhanced = MogeTheme.enhancedContrast
    val colors = MaterialTheme.colorScheme
    val ink = colors.onBackground
    val port = world == World.Port
    val plate = enhanced && world != World.Form
    val shape = RoundedCornerShape(14.dp)
    val backdrop = if (plate) Modifier.background(colors.surface, shape).border(1.dp, ink, shape)
        .padding(horizontal = 12.dp, vertical = 6.dp) else Modifier
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = MaterialTheme.typography.titleLarge.copy(
        fontWeight = when (world) {
            World.Form -> FontWeight.Black
            World.Garden, World.Tide -> FontWeight.Medium
            else -> FontWeight.Bold
        }, letterSpacing = when (world) { World.Form -> (-.01).em; World.Tide -> .10.em; else -> .07.em },
        textAlign = if (split) TextAlign.Start else TextAlign.Center,
    )
    val leading = when (world) { World.Garden -> 1.64f; World.Form -> 1.23f; else -> 1.48f }
    Column(backdrop, horizontalAlignment = if (split) Alignment.Start else Alignment.CenterHorizontally) {
        if (world == World.Form) {
            Spacer(Modifier.size(54.dp, 9.dp).background(ink))
            Spacer(Modifier.height((height * .032f).dp))
        }
        BoxWithConstraints {
            // Fit the actual localized glyphs into the blank area, including non-linear Android font scaling.
            val width = constraints.maxWidth
            val style = remember(base, text, width, preferred, density, height, measurer) {
                val maxInk = with(density) { (height * (if (split) .197f else .071f)).dp.roundToPx() }
                fun size(n: Int) = base.copy(fontSize = n.sp, lineHeight = (n * leading).sp)
                // At 200% scaling even 10sp can make the last two characters fall outside the orbit.
                var low = with(density) { 16.dp.toSp().value.toInt().coerceIn(8, 10) }
                var high = preferred
                while (low < high) {
                    val candidate = (low + high + 1) / 2
                    val bounds = measurer.measure(text, style = size(candidate), softWrap = false).size
                    if (bounds.width <= width && bounds.height <= maxInk) low = candidate else high = candidate - 1
                }
                size(low)
            }
            if (world == World.Form || world == World.Orbit) {
                // Some CJK faces expose only a regular cut. Reinforce the poster ink and engraved lettering.
                val stroke = if (world == World.Form) 1.7.dp else .45.dp
                Text(text, style = style.copy(drawStyle = Stroke(with(density) { stroke.toPx() }, join = StrokeJoin.Round)),
                    color = ink, modifier = Modifier.clearAndSetSemantics {})
            } else if (port && !enhanced) {
                val navy = Color(0xFF153561)
                Text(text, style = style.copy(drawStyle = Stroke(with(density) { 4.dp.toPx() }, join = StrokeJoin.Round),
                    shadow = Shadow(navy, Offset(0f, with(density) { 3.dp.toPx() }), .1f)), color = navy,
                    modifier = Modifier.clearAndSetSemantics {})
            }
            Text(text, style = style, modifier = Modifier.testTag("world-greeting"),
                color = if (port && !enhanced) Color(0xFFFFFDF0) else ink)
        }
        when (world) {
            World.Garden -> Canvas(Modifier.padding(top = 4.dp).size(86.dp, 7.dp)) {
                val w = size.width; val h = size.height
                drawPath(Path().apply {
                    moveTo(0f, h * .6f); quadraticTo(w * .28f, 0f, w, 0f)
                    lineTo(w * .74f, h * .32f); lineTo(w * .96f, h * .42f); lineTo(0f, h); close()
                }, Brush.horizontalGradient(listOf(Color(0xFFB88A44), Color(0x33B88A44))))
            }
            World.Port -> Canvas(Modifier.padding(top = 12.dp).size(18.dp, 12.dp)) {
                val unit = size.height / 3
                listOf(1f, .6f, .24f).forEachIndexed { i, fraction ->
                    drawRect(if (enhanced) colors.primary else Color(0xFFFFF9CF),
                        Offset(size.width * (1 - fraction) / 2, i * unit), Size(size.width * fraction, unit))
                }
            }
            World.Tide -> Canvas(Modifier.padding(top = 14.dp).size(58.dp, 5.dp)) {
                drawOval(Brush.horizontalGradient(listOf(Color.Transparent, colors.primary.copy(alpha = .65f), Color.Transparent)))
            }
            else -> Unit
        }
    }
}
