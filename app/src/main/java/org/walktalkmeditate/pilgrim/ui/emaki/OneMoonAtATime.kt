// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * However long and fast the flick. Only the next moon is ready, and going
 * further flew past it to an empty page.
 *
 * As on iOS (`Pilgrim/Scenes/Emaki/EmakiScrollView.swift:5-17@6b112a5`), the
 * pager's own `PagerSnapDistance.atMost(1)` counts from where the finger lets
 * go, often a page too late.
 */
internal class OneMoonAtATime(private val pager: PagerState, private val fast: Float) : TargetedFlingBehavior {
    private var from = pager.settledPage
    private var heading = pager.settledPage
    private var settled = pager.settledPage

    /** A finger is down. When it stops a flick under way, it goes on from where that was heading. */
    fun begin() {
        from = if (pager.settledPage == settled) heading else pager.settledPage
    }

    override suspend fun ScrollScope.performFling(initialVelocity: Float, onRemainingDistanceUpdated: (Float) -> Unit): Float {
        val position = pager.currentPage + pager.currentPageOffsetFraction
        val target = page(position, initialVelocity, from, last = pager.pageCount - 1)
        settled = pager.settledPage
        heading = target
        val distance = (target - position) * (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing)
        // Pushed back from beyond, it must not swing out further first.
        val velocity = if (sign(initialVelocity) == sign(distance)) initialVelocity else 0f
        var gone = 0f
        AnimationState(0f, velocity).animateTo(distance, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f)) {
            gone += scrollBy(value - gone)
            onRemainingDistanceUpdated(distance - gone)
        }
        onRemainingDistanceUpdated(0f)
        return 0f
    }

    private fun page(position: Float, velocity: Float, from: Int, last: Int): Int {
        val near = when {
            abs(velocity) < fast -> position.roundToInt()
            velocity > 0 -> ceil(position).toInt()
            else -> floor(position).toInt()
        }
        return near.coerceIn(from - 1, from + 1).coerceIn(0, last.coerceAtLeast(0))
    }
}

@Composable
internal fun rememberOneMoonAtATime(pager: PagerState): OneMoonAtATime {
    val fast = with(LocalDensity.current) { 400.dp.toPx() }
    val behavior = remember(pager, fast) { OneMoonAtATime(pager, fast) }
    LaunchedEffect(behavior) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) behavior.begin() }
    }
    return behavior
}
