// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.ln
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.INDIGO
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.MATSU
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.MIZU
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.MOSS
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.OCHRE
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.PLUM
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.ROSE
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.RUST
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.SLATE
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment.Companion.SUMI

/**
 * The pigments the time of year grinds for land, water and air.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiPalette.swift:18-51@6b112a5`.
 */
internal data class EmakiGround(
    val land: EmakiPigment,
    val foot: EmakiPigment,
    val water: EmakiPigment,
    val leaf: EmakiPigment,
    val air: EmakiPigment,
    val high: EmakiPigment,
) {
    companion object {
        private val winter = EmakiGround(
            land = INDIGO.blended(SUMI, 0.15), foot = SLATE, water = INDIGO, leaf = INDIGO, air = PLUM, high = INDIGO,
        )
        private val spring = EmakiGround(
            land = SUMI.blended(MOSS, 0.45), foot = MOSS, water = MIZU, leaf = SUMI.blended(MOSS, 0.4), air = ROSE, high = MIZU,
        )
        private val summer = EmakiGround(
            land = MATSU.blended(SUMI, 0.22), foot = MIZU.blended(MOSS, 0.5), water = MIZU.blended(INDIGO, 0.4),
            leaf = MATSU.blended(SUMI, 0.3), air = OCHRE.blended(RUST, 0.25), high = INDIGO.blended(MIZU, 0.45),
        )
        private val fall = EmakiGround(
            land = INDIGO.blended(SUMI, 0.25), foot = RUST, water = INDIGO.blended(SLATE, 0.4),
            leaf = SUMI.blended(RUST, 0.3), air = RUST.blended(ROSE, 0.3), high = SLATE.blended(INDIGO, 0.5),
        )
        private val year = listOf(
            -15.0 to winter, 40.0 to winter, 105.0 to spring, 150.0 to spring, 185.0 to summer,
            235.0 to summer, 285.0 to fall, 318.0 to fall, 350.0 to winter, 400.0 to winter,
        )

        /** [day] is the northern day of the year; southern walks arrive already shifted. */
        fun on(day: Double): EmakiGround {
            val (a, b, t) = between(year, day)
            return EmakiGround(
                land = a.land.blended(b.land, t), foot = a.foot.blended(b.foot, t), water = a.water.blended(b.water, t),
                leaf = a.leaf.blended(b.leaf, t), air = a.air.blended(b.air, t), high = a.high.blended(b.high, t),
            )
        }
    }
}

/** The sky at the sun's true height while walking (`EmakiPalette.swift:54-77@6b112a5`). */
internal data class EmakiLight(
    val high: EmakiPigment,
    val low: EmakiPigment,
    val density: Double,
    val reach: Double,
    val glow: Double,
    val stars: Double,
) {
    companion object {
        private val heights = listOf(
            -24.0 to EmakiLight(INDIGO, PLUM, density = 1.95, reach = 0.66, glow = 0.1, stars = 1.0),
            -13.0 to EmakiLight(INDIGO, PLUM, density = 1.55, reach = 0.6, glow = 0.38, stars = 0.75),
            -6.0 to EmakiLight(INDIGO.blended(PLUM, 0.25), ROSE.blended(PLUM, 0.25), density = 1.02, reach = 0.5, glow = 0.52, stars = 0.2),
            -1.0 to EmakiLight(SLATE, ROSE.blended(RUST, 0.35), density = 0.6, reach = 0.42, glow = 0.62, stars = 0.0),
            5.0 to EmakiLight(SLATE.blended(MIZU, 0.4), RUST.blended(OCHRE, 0.55), density = 0.44, reach = 0.38, glow = 0.56, stars = 0.0),
            14.0 to EmakiLight(MIZU.blended(INDIGO, 0.4), OCHRE, density = 0.46, reach = 0.38, glow = 0.42, stars = 0.0),
            40.0 to EmakiLight(INDIGO.blended(MIZU, 0.5), OCHRE, density = 0.62, reach = 0.42, glow = 0.14, stars = 0.0),
            80.0 to EmakiLight(INDIGO.blended(MIZU, 0.4), MIZU, density = 0.72, reach = 0.44, glow = 0.1, stars = 0.0),
        )

        fun at(sun: Double): EmakiLight {
            val (a, b, t) = between(heights, sun)
            return EmakiLight(
                high = a.high.blended(b.high, t), low = a.low.blended(b.low, t), density = mix(a.density, b.density, t),
                reach = mix(a.reach, b.reach, t), glow = mix(a.glow, b.glow, t), stars = mix(a.stars, b.stars, t),
            )
        }
    }
}

private fun <T> between(keys: List<Pair<Double, T>>, x: Double): Triple<T, T, Double> {
    var index = 0
    while (index < keys.size - 2 && x > keys[index + 1].first) index += 1
    val (from, a) = keys[index]
    val (to, b) = keys[index + 1]
    return Triple(a, b, clamp((x - from) / (to - from)))
}

/** `EmakiPalette.swift:79-96@6b112a5` */
internal object EmakiInk {
    /** Takes the gray out of a mixed pigment so it stays luminous when washed on. */
    fun clean(pigment: EmakiPigment, keep: Double = 0.7): EmakiPigment {
        val floor = minOf(pigment.x, pigment.y, pigment.z) * keep
        val raised = pigment - EmakiPigment(floor, floor, floor)
        val peak = maxOf(raised.x, raised.y, raised.z).let { if (it == 0.0) 1.0 else it }
        fun lit(value: Double) = clamp(value / peak * 1.05, 0.04, 1.3)
        return EmakiPigment(lit(raised.x), lit(raised.y), lit(raised.z))
    }

    /** The pigment that would leave this photo color on paper. Channels are 0...255. */
    fun matching(rgb: List<Double>): EmakiPigment {
        fun absorbed(value: Double, paper: Double) = -ln(clamp(value / paper, 0.06, 0.97))
        val raw = EmakiPigment(absorbed(rgb[0], 245.0), absorbed(rgb[1], 238.0), absorbed(rgb[2], 226.0))
        val most = maxOf(raw.x, raw.y, raw.z)
        return clean(EmakiPigment(raw.x / most, raw.y / most, raw.z / most), 0.8)
    }
}
