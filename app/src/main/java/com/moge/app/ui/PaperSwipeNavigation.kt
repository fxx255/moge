package com.moge.app.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import com.moge.app.domain.ConversationMode
import com.moge.app.ui.components.InteractivePageSwipe
import com.moge.app.ui.components.PageSwipeDrag
import com.moge.app.ui.components.completePageSwipe
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun newConversationSwipeTarget(nav: NavHostController, mode: ConversationMode? = null): PaperSwipeTarget {
    val previous = nav.previousBackStackEntry?.takeIf {
        it.destination.route == Routes.SOLVE && it.logicalConversationId() == null
    }
    return PaperSwipeTarget(Routes.solve(newMode = mode), previous) {
        if (previous != null && mode != null) previous.savedStateHandle[Routes.NEW_CONVERSATION_MODE_RESULT] = mode.name
    }
}

internal fun conversationSwipeTarget(nav: NavHostController, id: String): PaperSwipeTarget =
    PaperSwipeTarget(Routes.solve(id), nav.previousBackStackEntry?.takeIf {
        it.destination.route == Routes.SOLVE && it.logicalConversationId() == id
    })

internal class PaperSwipeTarget(
    val route: String,
    val previous: NavBackStackEntry? = null,
    val onCommit: () -> Unit = {},
)

internal class PaperSwipeSession(
    val source: NavBackStackEntry,
    val target: NavBackStackEntry,
    val direction: Int,
    val width: Float,
    val pushed: Boolean,
    val onCommit: () -> Unit,
) {
    var progress by mutableFloatStateOf(0f)
    var settlesAtTarget by mutableStateOf<Boolean?>(null)
    val settling: Boolean get() = settlesAtTarget != null
}

/**
 * A previous entry is previewed without popping it. A fresh entry is pushed tentatively,
 * so cancelling only removes that entry; the source owner and its draft stay intact.
 */
internal class PaperSwipeNavigation(
    private val nav: NavHostController,
    private val navigator: ComposeNavigator,
    private val scope: CoroutineScope,
) {
    var session by mutableStateOf<PaperSwipeSession?>(null)
        private set
    var finishing by mutableStateOf<List<NavBackStackEntry>?>(null)
        private set
    var parked by mutableStateOf<NavBackStackEntry?>(null)
        private set
    var parkedSide = 1
        private set
    var motionEnabled = true
    var minimumVelocity = 600f
    var beginPaperPose: (() -> Unit)? = null
    var finishPaperPose: (suspend (Boolean) -> Unit)? = null
    private var settlingJob: Job? = null
    private var followUpJob: Job? = null
    private val gestures = mutableMapOf<String, InteractivePageSwipe>()

    fun registerGesture(entry: NavBackStackEntry, gesture: InteractivePageSwipe) {
        gestures[entry.id] = gesture
    }

    fun unregisterGesture(entry: NavBackStackEntry, gesture: InteractivePageSwipe) {
        if (gestures[entry.id] === gesture) gestures.remove(entry.id)
    }

    fun followUpSource(point: Offset): NavBackStackEntry? {
        if (followUpJob?.isActive == true) return null
        val swipe = session
        val landing = if (swipe != null) {
            val commit = swipe.settlesAtTarget ?: return null
            if (commit) swipe.target else swipe.source
        } else {
            // The shield can still receive a DOWN before Compose removes its old hit target.
            nav.currentBackStackEntry ?: return null
        }
        return landing.takeIf { gestures[it.id]?.input?.acceptsDown?.invoke(point) == true }
    }

    fun retainFollowUp(source: NavBackStackEntry, direction: Int, width: Float): PageSwipeDrag? {
        val gesture = gestures[source.id] ?: return null
        if (followUpJob?.isActive == true || gesture.input?.acceptsDirection?.invoke(direction) != true) return null
        val pending = RetainedPageSwipe(gesture)
        followUpJob = scope.launch {
            // Wait for the old page owners to finish their handoff before resolving the new neighbour.
            snapshotFlow { session == null && finishing == null }.first { it }
            if (nav.currentBackStackEntry?.id != source.id || gestures[source.id] !== gesture ||
                gesture.input?.acceptsDirection?.invoke(direction) != true
            ) return@launch
            if (pending.shouldStart(direction, width, minimumVelocity) && gesture.start(direction, width)) {
                pending.attach()
            }
        }
        return pending
    }

    fun cancelFollowUp() {
        followUpJob?.cancel()
        followUpJob = null
    }

    fun start(source: NavBackStackEntry, target: PaperSwipeTarget, direction: Int, width: Float): Boolean {
        if (session != null || finishing != null || nav.currentBackStackEntry?.id != source.id || width <= 0) return false
        val previous = target.previous?.takeIf { it.id == nav.previousBackStackEntry?.id }
        val destination = if (previous != null) {
            navigator.prepareForTransition(source)
            navigator.prepareForTransition(previous)
            previous
        } else {
            nav.navigate(target.route)
            nav.currentBackStackEntry ?: return false
        }
        if (source.id == destination.id) return false
        beginPaperPose?.invoke()
        session = PaperSwipeSession(source, destination, direction, width, previous == null, target.onCommit)
        return true
    }

    fun drag(displacement: Float) {
        session?.takeUnless { it.settling }?.let {
            it.progress = (displacement * it.direction / it.width).coerceIn(0f, 1f)
        }
    }

    fun release(velocity: Float, cancelled: Boolean, displacement: Float? = null) {
        val swipe = session?.takeUnless { it.settling } ?: return
        val progress = displacement?.let { (it * swipe.direction / swipe.width).coerceIn(0f, 1f) } ?: swipe.progress
        val commit = !cancelled && completePageSwipe(progress, velocity * swipe.direction, minimumVelocity)
        swipe.settlesAtTarget = commit
        settlingJob = scope.launch {
            val target = if (commit) 1f else 0f
            if (motionEnabled && swipe.progress != target) animate(swipe.progress, target,
                initialVelocity = pageSettleVelocity(swipe.progress, target, velocity * swipe.direction / swipe.width),
                animationSpec = spring(dampingRatio = 1f, stiffness = SwipeSettleStiffness,
                    visibilityThreshold = pageSettleThreshold(swipe.width))) { value, _ ->
                swipe.progress = value.coerceIn(0f, 1f)
            }
            swipe.progress = target
            if (session !== swipe) return@launch
            val expected = if (swipe.pushed) swipe.target else swipe.source
            if (nav.currentBackStackEntry?.id != expected.id) {
                // An external share/deep link may replace navigation while a finger is down.
                finishPaperPose?.invoke(false)
                finishing = listOf(swipe.source, swipe.target)
                session = null
                return@launch
            }
            finishPaperPose?.invoke(commit)
            if (commit) {
                if (!swipe.pushed) nav.popBackStack()
                swipe.onCommit()
            } else if (swipe.pushed) nav.popBackStack()
            if (commit && swipe.pushed) {
                parked = swipe.source
                parkedSide = swipe.direction
            } else if (!commit && !swipe.pushed) {
                parked = swipe.target
                parkedSide = -swipe.direction
            }
            // The host removes the outgoing composition before releasing its lifecycle/VM.
            finishing = listOf(swipe.source, swipe.target)
            session = null
        }
    }

    /** Do not save a tentative destination when the activity pauses or rotates mid-drag. */
    fun cancelImmediately() {
        cancelFollowUp()
        val swipe = session ?: return
        settlingJob?.cancel()
        if (swipe.pushed && nav.currentBackStackEntry?.id == swipe.target.id) nav.popBackStack()
        finishing = listOf(swipe.source, swipe.target)
        session = null
        scope.launch { finishPaperPose?.invoke(false) }
    }

    fun finishTransitions() {
        finishing?.forEach(navigator::onTransitionComplete)
        finishing = null
    }
}

/** Retain physical movement for the decision, and start drawing at the handoff position. */
private class RetainedPageSwipe(private val gesture: InteractivePageSwipe) : PageSwipeDrag {
    private data class Release(val displacement: Float, val velocity: Float, val cancelled: Boolean)

    private var displacement = 0f
    private var release: Release? = null
    private var origin: Float? = null

    fun shouldStart(direction: Int, width: Float, minimumVelocity: Float): Boolean {
        val result = release ?: return true
        return !result.cancelled && completePageSwipe(
            (result.displacement * direction / width).coerceIn(0f, 1f), result.velocity * direction, minimumVelocity,
        )
    }

    fun attach() {
        origin = displacement
        release?.let { gesture.release(it.displacement, it.velocity, it.cancelled) }
    }

    override fun drag(displacement: Float) {
        this.displacement = displacement
        origin?.let { gesture.drag(displacement - it) }
    }

    override fun release(displacement: Float, velocity: Float, cancelled: Boolean) {
        release = Release(displacement, velocity, cancelled)
        if (origin != null) gesture.release(displacement, velocity, cancelled)
    }
}

internal const val SwipeSettleStiffness = 550f

/** A fraction-based spring must finish within the same pixel tolerance on every screen. */
internal fun pageSettleThreshold(width: Float): Float = 0.5f / width

/** For a critically damped spring this is the fastest release that won't cross the target. */
internal fun pageSettleVelocity(progress: Float, target: Float, velocity: Float): Float {
    val remaining = target - progress
    val direction = sign(remaining)
    return direction * (velocity * direction).coerceAtMost(sqrt(SwipeSettleStiffness) * abs(remaining))
}
