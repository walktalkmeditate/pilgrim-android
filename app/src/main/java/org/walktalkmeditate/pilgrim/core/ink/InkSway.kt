// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

/**
 * How the branch and the seal on its thread answer the hand. Angles in
 * radians, distances in thousandths of the page's width.
 *
 * Ported from `Pilgrim/Models/Ink/InkSway.swift`.
 */
internal class InkSway {
    var bend = 0.0
        private set
    var swing = 0.0
        private set
    private var bendSpeed = 0.0
    private var swingSpeed = 0.0

    /** How fast the land goes by, smoothed, and what it moved since the last step. */
    private var wind = 0.0
    private var moved = 0.0

    val isStill: Boolean
        get() = moved == 0.0 && abs(wind) < 1 && abs(bend) < 0.0006 && abs(swing) < 0.004 && abs(bendSpeed) < 0.004 && abs(swingSpeed) < 0.016

    /** Positive when the land moves up. */
    fun push(distance: Double) {
        moved += distance
    }

    fun breeze() {
        bendSpeed += 0.05
        swingSpeed += 0.3
    }

    fun step(seconds: Double) {
        if (seconds <= 0) return
        // A frame that comes very late counts as a short one.
        val time = min(seconds, 0.1)
        val parts = max(1, ceil(time * 240).toInt())
        val part = time / parts
        val speed = moved / seconds
        moved = 0.0
        repeat(parts) {
            wind += (speed - wind) * (1 - exp(-part / 0.07))
            val pull = tanh(wind / 3600)
            bendSpeed += (BRANCH_PACE * BRANCH_PACE * (MOST_BEND * pull - bend) - 2 * BRANCH_REST * BRANCH_PACE * bendSpeed) * part
            swingSpeed += (THREAD_PACE * THREAD_PACE * (MOST_SWING * pull - swing) - 2 * THREAD_REST * THREAD_PACE * swingSpeed) * part
            bend += bendSpeed * part
            swing += swingSpeed * part
        }
        if (isStill) {
            bend = 0.0
            swing = 0.0
            bendSpeed = 0.0
            swingSpeed = 0.0
            wind = 0.0
        }
    }

    private companion object {
        const val MOST_BEND = 0.06
        const val MOST_SWING = 0.24

        /** Turns in a second, and how soon each comes to rest. */
        const val BRANCH_PACE = 2 * PI * 0.9
        const val BRANCH_REST = 0.16
        const val THREAD_PACE = 2 * PI * 0.65
        const val THREAD_REST = 0.11
    }
}
