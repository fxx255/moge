package com.moge.app.ui.solve

import com.moge.app.ui.components.WorldIcon
import com.moge.app.ui.components.WorldGlyph
import com.moge.app.ui.components.worldModeButton
import com.moge.app.ui.theme.World
import com.moge.app.ui.localization.label
import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moge.app.domain.ConversationMode
import com.moge.app.ui.components.excludePageSwipe
import com.moge.app.ui.components.HighlightedTitle
import com.moge.app.ui.components.HighlightedTitleEndInset
import com.moge.app.ui.components.HighlightedTitleStartInset
import com.moge.app.ui.components.LocalPaperPageMotion
import com.moge.app.ui.components.paperHeaderTitleStyle
import com.moge.app.ui.components.paperHeaderPressColor
import com.moge.app.ui.theme.MogeTheme

private data class HeaderTitle(val text: String, val newMode: ConversationMode?)

private const val ModeTitleTransitionMillis = 240
private val ModeIconSize = 20.dp
private val ModeIconEndInset = 8.dp

/** New pages switch mode here; saved conversations keep their mode and reveal title changes. */
@Composable
internal fun ConversationTitle(
    title: String,
    newMode: ConversationMode? = null,
    switchEnabled: Boolean = true,
    conversationMode: ConversationMode? = null,
    onEditTitle: (() -> Unit)? = null,
    onSelectMode: (ConversationMode) -> Unit = {},
) {
    val strings = rememberAppStrings()
    val solveTitle = strings.text(R.string.ui_new_question_f832f)
    val chatTitle = strings.text(R.string.ui_new_chat_1b7ab)
    val text = when (newMode) {
        ConversationMode.SOLVE -> solveTitle
        ConversationMode.CHAT -> chatTitle
        null -> title
    }
    val motion = MogeTheme.motionEnabled
    val page = LocalPaperPageMotion.current
    val animateChanges = motion && page.active && !page.switching
    val target = HeaderTitle(text, newMode)
    var previous by remember { mutableStateOf(target) }
    // Loading a saved page is not a new title being written. Capture this decision
    // per title, so making an incoming page active cannot restart its reveal.
    val writeTitle = remember(target) {
        animateChanges && target != previous &&
            (previous.newMode != null || previous.text.isNotBlank())
    }
    SideEffect { previous = target }
    val interaction = remember { MutableInteractionSource() }
    val world = MogeTheme.world
    val modeIcon = newMode ?: conversationMode.takeIf { world == null }
    val pressBackground = Modifier.background(
        paperHeaderPressColor(interaction, newMode == null || switchEnabled), MaterialTheme.shapes.small)
    val switch = if (newMode != null) Modifier.excludePageSwipe().testTag("conversation-mode-switch")
        .then(pressBackground)
        .clickable(interactionSource = interaction, indication = null,
            enabled = switchEnabled, role = Role.Button,
            onClickLabel = if (newMode == ConversationMode.SOLVE) strings.text(R.string.ui_switch_to_chat_1c3e0) else strings.text(R.string.ui_switch_to_solve_3e16b)) {
            onSelectMode(if (newMode == ConversationMode.SOLVE) ConversationMode.CHAT else ConversationMode.SOLVE)
        }.semantics { stateDescription = strings.text(R.string.ui_1_s_mode_3cfe2, strings.label(newMode)) }
    else if (onEditTitle != null) Modifier.excludePageSwipe().testTag("conversation-title")
        .then(pressBackground)
        .combinedClickable(interactionSource = interaction, indication = null,
            onClick = {}, onLongClickLabel = strings.text(R.string.ui_edit_conversation_title_9c8af), onLongClick = onEditTitle)
    else Modifier
    if (world != null && newMode != null) {
        WorldModeTitle(newMode, solveTitle, chatTitle, animateChanges,
            scroll = page.active, modifier = Modifier.worldModeButton(world, interaction).then(switch).heightIn(min = 48.dp))
        return
    }
    val titleSurface = (if (newMode != null) switch else Modifier).heightIn(min = 44.dp)
    Row(titleSurface, verticalAlignment = Alignment.CenterVertically) {
        modeIcon?.let { mode ->
            ConversationModeIcon(mode,
                tint = MaterialTheme.colorScheme.primary)
        }
        Box(Modifier.weight(1f, fill = false).then(if (newMode == null) switch.heightIn(min = 44.dp) else Modifier),
            contentAlignment = Alignment.CenterStart) {
            if (newMode == null) {
                // A saved title has one stable layout, including while its data loads.
                // AnimatedContent would briefly measure the empty outgoing title and
                // clip the incoming marquee even with a zero-duration transition.
                WritingTitle(text, animate = writeTitle, animateChanges = animateChanges, scroll = page.active)
            } else {
                AnimatedContent(target, contentAlignment = Alignment.CenterStart, transitionSpec = {
                    val duration = if (animateChanges) ModeTitleTransitionMillis else 0
                    modeTitleTransition(duration)
                        .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> tween(duration) }))
                }, label = "conversation-title") { shown ->
                    WritingTitle(shown.text, animate = false, animateChanges = animateChanges, scroll = page.active)
                }
            }
        }
    }
}

private fun modeTitleTransition(duration: Int) =
    (fadeIn(tween(duration)) + slideInVertically(tween(duration, easing = FastOutSlowInEasing)) { it / 4 })
        .togetherWith(fadeOut(tween(duration / 2)) +
            slideOutVertically(tween(duration, easing = FastOutSlowInEasing)) { -it / 4 })

@Composable
private fun ConversationModeIcon(mode: ConversationMode, tint: Color) {
    val strings = rememberAppStrings()
    WorldIcon(if (mode == ConversationMode.CHAT) WorldGlyph.Chat else WorldGlyph.Solve,
        if (mode == ConversationMode.CHAT) Icons.AutoMirrored.Outlined.Chat else Icons.Outlined.School,
        strings.text(R.string.ui_1_s_mode_3cfe2, strings.label(mode)),
        Modifier.padding(end = ModeIconEndInset).size(ModeIconSize).testTag("conversation-mode-icon"),
        tint = tint)
}

/** Keep the print marks and touch target fixed. The icon and title travel as one unit. */
@Composable
private fun WorldModeTitle(
    mode: ConversationMode,
    solveTitle: String,
    chatTitle: String,
    animate: Boolean,
    scroll: Boolean,
    modifier: Modifier,
) {
    val style = paperHeaderTitleStyle()
    val world = requireNotNull(MogeTheme.world)
    val edge = when (world) { World.Port -> 8.dp; World.Tide -> 14.dp; else -> 0.dp }
    val tint = if (world == World.Orbit) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val motion = MogeTheme.motionEnabled
    val padding = if (edge > 0.dp) Modifier.padding(start = edge, end = edge - HighlightedTitleEndInset) else Modifier
    BoxWithConstraints(modifier.then(padding), contentAlignment = Alignment.CenterStart) {
        val insets = ModeIconSize + ModeIconEndInset + HighlightedTitleStartInset + HighlightedTitleEndInset
        val textWidth = if (constraints.hasBoundedWidth) {
            with(density) { (maxWidth - insets).roundToPx() }.coerceAtLeast(1)
        } else Int.MAX_VALUE
        val (fittedStyle, longestTitleWidth) = remember(solveTitle, chatTitle, style, textWidth, measurer) {
            fun measure(size: Int): Int {
                val sizedStyle = style.copy(fontSize = size.sp)
                return maxOf(
                    measurer.measure(solveTitle, style = sizedStyle, maxLines = 1, softWrap = false).size.width,
                    measurer.measure(chatTitle, style = sizedStyle, maxLines = 1, softWrap = false).size.width,
                )
            }
            var size = style.fontSize.value.toInt()
            var width = measure(size)
            while (size > 12 && width > textWidth) {
                size--
                width = measure(size)
            }
            style.copy(fontSize = size.sp) to width.coerceAtMost(textWidth)
        }
        val width = (with(density) { longestTitleWidth.toDp() } + insets).coerceAtMost(maxWidth)
        val ink: @Composable (ConversationMode) -> Unit = { shown ->
            val outgoing = if (shown == mode) Modifier else Modifier.semantics { hideFromAccessibility() }
            Row(outgoing.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                ConversationModeIcon(shown, tint)
                HighlightedTitle(if (shown == ConversationMode.SOLVE) solveTitle else chatTitle,
                    maxLines = 1, style = fittedStyle, textModifier = titleMarquee(motion, scroll))
            }
        }
        val titleSlot = Modifier.width(width).clipToBounds()
        if (animate) {
            AnimatedContent(mode, modifier = titleSlot, contentAlignment = Alignment.CenterStart,
                transitionSpec = { modeTitleTransition(ModeTitleTransitionMillis).using(null) },
                label = "world-mode-title") { shown -> ink(shown) }
        } else {
            Box(titleSlot, contentAlignment = Alignment.CenterStart) { ink(mode) }
        }
    }
}

private fun titleMarquee(motion: Boolean, scroll: Boolean): Modifier = if (motion) Modifier.basicMarquee(
    iterations = if (scroll) Int.MAX_VALUE else 0,
    initialDelayMillis = 2_000,
    repeatDelayMillis = 2_000,
    spacing = MarqueeSpacing(36.dp),
    velocity = 18.dp,
) else Modifier

/** Reveal the title ink without moving header actions. */
@Composable
private fun WritingTitle(
    title: String, animate: Boolean, animateChanges: Boolean, scroll: Boolean,
) {
    val motion = MogeTheme.motionEnabled
    val reveal = remember(title) { Animatable(if (animate && animateChanges) 0f else 1f) }
    val revealed by remember(reveal) { derivedStateOf { reveal.value >= 1f } }
    LaunchedEffect(reveal, animateChanges) {
        if (animateChanges) {
            val duration = (title.codePointCount(0, title.length) * 26).coerceIn(180, 600)
            reveal.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
        } else reveal.snapTo(1f)
    }
    val marquee = titleMarquee(motion, revealed && scroll)
    val style = paperHeaderTitleStyle()
    HighlightedTitle(title, maxLines = 1, style = style,
        revealProgress = { reveal.value }, textModifier = marquee)
}
