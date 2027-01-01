// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarker
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRule
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep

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
 * @property marks from the farthest to the nearest.
 * @property door the house the trail begins at, where it stands on this page.
 * @property years how many years ago the land above this page was walked, and [turns] the heights below which it is one more.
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
    val marks: List<Mark> = emptyList(),
    val birds: List<Birds> = emptyList(),
    val door: Door? = null,
    val rares: List<Rare> = emptyList(),
    val years: Int = 0,
    val turns: List<Double> = emptyList(),
    val suns: List<Sun> = emptyList(),
) {
    /** A clearing in the land, with its moon. */
    @Serializable
    data class Sky(
        val moon: Int,
        val top: Double,
        val dayOfYear: Double,
        val sunElevation: Double,
        val isMoonLeft: Boolean,
        /** The sky goes dark and the moon copper. */
        val isEclipsed: Boolean = false,
    )

    /** The house the trail begins at. Its last bend leads from below it to the door. */
    @Serializable
    data class Door(val x: Double, val up: Double, val dayOfYear: Double) {
        /** Beside the house, where the trail turns to the door. */
        val bend: Double get() = up + 10
    }

    /** The land of a moon that is painted by a rule of its own. */
    @Serializable
    data class Rare(val rule: EmakiRule, val foot: Double, val top: Double)

    /**
     * A low sun at the edge of the page, beside a walk on a solstice or an
     * equinox. Its light falls across the trail, down to [reach] on the
     * other side.
     *
     * @property x one of the two edges.
     */
    @Serializable
    data class Sun(val turning: SeasonalMarker, val x: Double, val up: Double, val reach: Double) {
        companion object {
            /** Farther than this, up or down, nothing of it is seen. */
            const val LIGHT = 330.0
        }
    }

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
    data class Water(
        val x: Double,
        val up: Double,
        val width: Double,
        val dayOfYear: Double,
        val walk: EmakiMonth.Walk,
        /** How often this place had been walked by then. Water that is walked to again deepens, and later flowers. */
        val visits: Int = 1,
        /** Whoever sat still beside it made it a mirror, and it holds the moon. */
        val isMirror: Boolean = false,
    ) {
        /** A loop keeps the proportions it was walked in, a little flattened, as land is from a hill. */
        val tilt: Double
            get() {
                if (!walk.isLoop) return 0.8
                val across = walk.route.maxOf { it[0] } - walk.route.minOf { it[0] }
                val down = walk.route.maxOf { it[1] } - walk.route.minOf { it[1] }
                return clamp(if (across > 0) down / across * 0.8 else 0.5, 0.2, 0.75)
            }
    }

    /**
     * What a walk left beside its water, standing on [base].
     *
     * @property seed from the walk, so that its tree always grows the same way.
     */
    @Serializable
    data class Mark(val x: Double, val base: Double, val height: Double, val trace: InkTrace, val dayOfYear: Double, val seed: Int) {
        /** The light of a stone lantern stands a little over half its height. */
        val light: Light get() = Light(x, base + height * 0.56 * 0.64, height * 0.56 * 0.2)
    }

    /** The middle of a lantern's light, and how far it reaches. */
    data class Light(val x: Double, val up: Double, val radius: Double)

    /** What was said on a walk, in the air over it. */
    @Serializable
    data class Birds(val x: Double, val up: Double, val minutes: Double, val seed: Int)

    /** Where the trail goes over the mountain beside a moon. */
    @Serializable
    data class Pass(val up: Double, val x: Double)

    val bottom: Double get() = number * HEIGHT
    val top: Double get() = bottom + HEIGHT

    fun trail(up: Double): Double = trail(up, passes)

    /** Whether everything that was on this page is still in its place. Something may have come, and it may look different. */
    fun holds(before: InkPage): Boolean =
        before.passes == passes && before.door?.up == door?.up && dots.containsAll(before.dots) &&
            before.skies.all { sky -> skies.any { it.moon == sky.moon && it.top == sky.top } } &&
            before.waters.all { water -> waters.any { it.x == water.x && it.up == water.up && it.walk.route == water.walk.route } }

    /** Years back, going over softly from one to the next. */
    fun age(up: Double): Double = turns.fold(years.toDouble()) { age, turn -> age + 1 - smoothstep(turn - TURN_REACH, turn + TURN_REACH, up) }

    companion object {
        const val HEIGHT = EmakiCanvas.H

        /** Farther from a pass than this the trail does not feel it. */
        const val PASS_REACH = 600.0
        const val TURN_REACH = 280.0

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
