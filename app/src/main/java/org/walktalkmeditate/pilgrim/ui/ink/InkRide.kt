// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.walktalkmeditate.pilgrim.core.ink.InkWay

/** The two places where the land comes to rest. */
internal enum class InkSide { PATH, JOURNAL }

/** What goes on while the land changes under it. */
@Stable
internal class InkUnderWay {
    /** How much mist lies over everything. */
    val mist = Animatable(0f)
    var isRiding by mutableStateOf(false)
}

/**
 * Where the land is, and what carries it from Path to the Journal and back.
 * Everything here counts in pixels. The land is a list whose first item is
 * Path.
 *
 * @param foot the height of the screen, which Path fills.
 * @param first the height of the topmost page, which ends where the land does, and [page] that of each other.
 */
@Stable
internal class InkRide(
    private val list: LazyListState,
    private val way: InkWay?,
    private val unit: Float,
    private val foot: Int,
    private val first: Int,
    private val page: Int,
    private val isStill: Boolean,
    private val under: InkUnderWay = InkUnderWay(),
) {
    /** Whether the land that can be seen is there. */
    var isPainted: () -> Boolean = { true }
    val mist get() = under.mist
    var isRiding by under::isRiding
        private set

    /** How far the land has been moved up, on a page 1000 wide. */
    val position: Double
        get() {
            val index = list.firstVisibleItemIndex
            val above = if (index == 0) 0 else foot + (if (index == 1) 0 else first + (index - 2) * page)
            return (above + list.firstVisibleItemScrollOffset) / unit.toDouble()
        }

    suspend fun jump(side: InkSide) {
        if (side == InkSide.PATH) list.scrollToItem(0) else if (way != null && position < way.journal - 0.5) list.scrollToItem(1)
    }

    suspend fun go(side: InkSide) {
        val way = way ?: return
        val start = position
        val target = if (side == InkSide.PATH) 0.0 else way.journal
        // A tab that changes because a finger brought the land there finds it there, or further on.
        if (if (side == InkSide.PATH) start < 0.5 else start > way.journal - 0.5) return
        if (isStill || !way.isRide(start)) return cross(side)
        val part = (abs(target - start) / way.journal).coerceIn(0.45, 1.0)
        isRiding = true
        try {
            list.animateScrollBy(((target - start) * unit).toFloat(), tween((InkWay.MILLIS * part).toInt(), easing = Easing { InkWay.eased(it.toDouble()).toFloat() }))
        } finally {
            isRiding = false
        }
    }

    /** Mist closes, and opens again on the other side. */
    private suspend fun cross(side: InkSide) {
        try {
            mist.animateTo(1f, tween(280))
            jump(side)
            mist.animateTo(0f, tween(400, delayMillis = 60))
        } finally {
            if (mist.value > 0f) mist.snapTo(0f)
        }
    }

    /** Brings the land to [position]. Nobody wants to see a year go by in three seconds, so from far away it changes behind mist. */
    suspend fun goTo(position: Double) {
        val far = abs(position - this.position)
        if (!isStill && far * unit < foot * 3) {
            val millis = ((0.7 + far * 0.0005).coerceIn(0.9, 3.0) * 1000).toInt()
            list.animateScrollBy(((position - this.position) * unit).toFloat(), tween(millis, easing = Easing { InkWay.eased(it.toDouble()).toFloat() }))
            return
        }
        try {
            mist.animateTo(1f, tween(350))
            val below = (position * unit).toInt() - foot
            when {
                below < 0 -> list.scrollToItem(0, foot + below)
                below < first -> list.scrollToItem(1, below)
                else -> list.scrollToItem(2 + (below - first) / page, (below - first) % page)
            }
            // Far away nothing may be painted yet, and there would be only bare paper behind the mist.
            withTimeoutOrNull(2_500) { while (!isPainted()) delay(50) }
            mist.animateTo(0f, tween(450))
        } finally {
            if (mist.value > 0f) withContext(NonCancellable) { mist.snapTo(0f) }
        }
    }

    /** Goes on until [step] has no further way, the land ends, or a finger takes it. It begins with a step of no time. */
    suspend fun stroll(step: (seconds: Double) -> Double?) = list.scroll {
        step(0.0)
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val way = step(((now - last) / 1e9).coerceIn(1e-6, 0.1)) ?: break
            last = now
            scrollBy((way * unit).toFloat())
            if (!list.canScrollForward) break
        }
    }

    /**
     * Whoever lets the land go between its two places still gets where they
     * were going, and [onRest] hears where it lies whenever it lies still.
     */
    suspend fun settle(isTouched: () -> Boolean, onRest: (InkSide) -> Unit) = coroutineScope {
        snapshotFlow { list.isScrollInProgress || isTouched() || isRiding || mist.isRunning }.collect { isMoving ->
            if (isMoving) return@collect
            onRest(side())
            val side = unrest() ?: return@collect
            // Apart from here, because the ride itself is a movement. Waiting for it, this would stop it as it sets off, and again without end.
            launch {
                go(side)
                if (unrest() != null && !isTouched()) jump(side)
            }
        }
    }

    /** Where the land would rest if it were let go here, or null where it may stay. */
    fun unrest(): InkSide? {
        val way = way ?: return null
        // On a window that is taller than the land there is nowhere further to go.
        if (position < 0.5 || position > way.journal - 0.5 || !list.canScrollForward) return null
        return if (way.rest(position, position) < way.journal) InkSide.PATH else InkSide.JOURNAL
    }

    fun side(): InkSide = if (way == null || position < way.journal / 2) InkSide.PATH else InkSide.JOURNAL

    /** A throw comes to rest on Path or at the top of the Journal, and never between them. */
    fun fling(usual: FlingBehavior, decay: DecayAnimationSpec<Float>) = object : FlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
            val way = way
            val start = position
            val rest = way?.rest(start + decay.calculateTargetValue(0f, initialVelocity) / unit, start)
            if (way == null || rest == null || rest > way.journal) return with(usual) { performFling(initialVelocity) }
            var last = 0f
            AnimationState(0f, initialVelocity).animateTo(((rest - start) * unit).toFloat(), spring(stiffness = Spring.StiffnessMediumLow)) {
                val step = value - last
                last = value
                if (abs(step - scrollBy(step)) > 0.5f) cancelAnimation()
            }
            return 0f
        }
    }
}
