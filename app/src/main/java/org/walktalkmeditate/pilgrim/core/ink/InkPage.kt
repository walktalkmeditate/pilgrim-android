// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.mix

/** The light the land is seen in, chosen by the theme. */
internal enum class InkPaper { LIGHT, DARK, CONSTELLATION }

/**
 * Everything one page of the Journal is painted from, and nothing else, so
 * that a page is painted again only when something on it changed. A page is a
 * window onto one long painting: what crosses its edge is on both pages.
 *
 * Heights count upward from the first walk. New land is added on top, and
 * what is already there stays where it is.
 *
 * Ported from `Pilgrim/Models/Ink/InkPage.swift`.
 *
 * @property number counted from the bottom.
 * @property hills from back to front.
 * @property trailFrom the part of the trail that shows here, with a little beyond both edges, ends at [trailTo].
 * @property dots walks without water are a dot on the trail, and so is the place where water belongs to it.
 */
@Serializable
internal data class InkPage(
    val number: Int,
    val paper: InkPaper,
    val skies: List<Sky>,
    val hills: List<Hill>,
    val waters: List<Water>,
    val passes: List<Pass>,
    val trailFrom: Double,
    val trailTo: Double,
    val dots: List<Double>,
) {
    /** A clearing in the land, with its moon. */
    @Serializable
    data class Sky(val moon: Int, val top: Double, val dayOfYear: Double, val sunElevation: Double, val isMoonLeft: Boolean)

    @Serializable
    data class Hill(
        val x: Double,
        val base: Double,
        val width: Double,
        val height: Double,
        val seed: Double,
        val tone: Double,
        val sharp: Double,
        val mist: Double,
        val snow: Double,
        val dayOfYear: Double,
    )

    @Serializable
    data class Water(val x: Double, val up: Double, val width: Double, val dayOfYear: Double, val walk: EmakiMonth.Walk)

    /** Where the trail goes over the mountain beside a moon. */
    @Serializable
    data class Pass(val up: Double, val x: Double)

    val bottom: Double get() = number * HEIGHT
    val top: Double get() = bottom + HEIGHT

    fun trail(up: Double): Double = trail(up, passes)

    companion object {
        const val HEIGHT = EmakiCanvas.H

        /** Farther from a pass than this the trail does not feel it. */
        const val PASS_REACH = 600.0

        fun trail(up: Double, passes: List<Pass>): Double {
            var x = 500 + 78 * sin(up / 170 + 0.7) + 50 * sin(up / 97 + 2) + 20 * sin(up / 41)
            for (pass in passes) {
                if (abs(up - pass.up) >= PASS_REACH) continue
                x = mix(x, pass.x + 34 * sin(up / 74), exp(-((up - pass.up) / 250).pow(4)))
            }
            return x
        }
    }
}
