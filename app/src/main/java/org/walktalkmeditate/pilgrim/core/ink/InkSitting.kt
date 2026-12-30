// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWeather
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.shore
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.data.sounds.BreathPhase
import org.walktalkmeditate.pilgrim.domain.WalkMode

/**
 * A place to sit: one of the walker's own waters, as wide as the screen, at
 * the hour it is. Plain values, and everything its painting is made of.
 *
 * Heights count downward from the top of the page, which is 1000 wide.
 *
 * Ported from `Pilgrim/Models/Ink/InkSitting.swift`.
 *
 * @property tall the height of the page.
 * @property route the shape of the water. Without one it is a small still pond.
 */
internal data class InkSitting(
    val paper: InkPaper,
    val tall: Double,
    val dayOfYear: Double,
    val sunElevation: Double,
    private val route: List<List<Double>>?,
) {
    class Place(val x: Double, val y: Double, val width: Double, val tilt: Double)
    class Moon(val x: Double, val y: Double, val radius: Double)

    /** @property away how far it is from there to the closest shore. */
    class Widest(val x: Double, val y: Double, val away: Double)

    val water = still(route, sunElevation)
    val horizon: Double = horizon(tall)
    val place = Place(500.0, horizon + mix(430.0, 487.0, room(tall)), 900.0, mix(0.5, 0.56, room(tall)))

    /** Where the water ends, and where the breath lies on it. */
    val shore: List<EmakiPoint> = shore(water.route, place.x, place.y, place.width, place.tilt)
    val moon: Moon = widest(shore).let { Moon(it.x, it.y, clamp(it.away * 0.62, 66.0, 122.0)) }

    /** Where the walker sits. */
    val seat: EmakiPoint = seat(tall)
    val words: Double get() = words(tall)

    /** Where what comes down reaches the water, beside the moon. */
    val landing = EmakiPoint(moon.x - moon.radius * 1.5, moon.y + 20)
    val windowCount: Int get() = ceil(tall / EmakiCanvas.H).toInt()

    /** The same land as on Path, by the same light, and no moon in the sky: there is one on the water already. */
    val land: InkToday by lazy {
        InkToday(
            paper = paper, mode = WalkMode.Wander, room = InkToday.Room(stand = horizon + 400, foot = tall, clock = 0.0), dayOfYear = dayOfYear,
            sunElevation = sunElevation, moon = InkToday.Moon(lit = 0.0, isRightSide = true, isHidden = true), water = null, marks = emptyList(),
            landHeight = 0.0, passes = emptyList(),
        )
    }

    /** High noon and deep night each look the same for hours. */
    fun isAnotherLight(than: InkSitting): Boolean = abs(clamp(sunElevation, -24.0, 14.0) - clamp(than.sunElevation, -24.0, 14.0)) >= 3

    companion object {
        /**
         * An unfolded phone, a tablet and half a screen are wider for their
         * height than any iPhone. There the page is this tall and what is too
         * much of the sky goes above the screen.
         */
        const val SHORTEST = 1600.0

        fun pageHeight(wide: Int, high: Int): Double = if (wide <= 0) 0.0 else max(SHORTEST, (high * EmakiCanvas.W / wide).roundToInt().toDouble())

        private fun horizon(tall: Double) = min(600.0, tall * 0.275)
        private fun room(tall: Double) = clamp((tall - 1779) / 395)
        private fun seat(tall: Double) = EmakiPoint(300.0, horizon(tall) + mix(830.0, 922.0, room(tall)))

        /** Below this the time and the rest may stand. */
        fun words(tall: Double): Double = seat(tall).y + 36

        /** The round walk that began closest to [here], and of those from the same place the latest. Null before the first. */
        fun water(walks: List<EmakiWalk>, here: Pair<Double, Double>?): EmakiWalk? {
            val round = walks.filter { !it.isReleased && it.isLoop }
            if (here == null) return round.lastOrNull()
            return round.withIndex().minWithOrNull(compareBy({ degrees(it.value, here) }, { -it.index }))?.value
        }

        /** Rough, and to about a hundred meters, so that the same doorstep is the same place every time. */
        private fun degrees(to: EmakiWalk, here: Pair<Double, Double>): Long {
            val latitude = to.latitude ?: return Long.MAX_VALUE
            val longitude = to.longitude ?: return Long.MAX_VALUE
            val east = abs((longitude - here.second + 540) % 360 - 180) * cos(Math.toRadians(here.first))
            return (hypot(latitude - here.first, east) * 1000).roundToLong()
        }

        /** Water and nothing else about a walk. Without a route it is a small still pond. */
        fun still(route: List<List<Double>>? = null, sunElevation: Double = 0.0) = EmakiMonth.Walk(
            index = 0, km = 0.0, climb = 0.0, sitMinutes = 0.0, talkMinutes = 0.0, photos = emptyList(), condition = EmakiWeather.CLEAR, windSpeed = 0.0,
            sunElevation = sunElevation, dwell = emptyList(), route = route ?: POND, seekArrivals = 0, honorArrival = false, waypoints = 0,
        )

        private val POND = (0 until 90).map { step ->
            val turn = step / 90.0 * 2 * PI
            val wide = 1 + 0.07 * sin(turn * 2 + 0.7) + 0.05 * sin(turn * 3 + 2)
            listOf(0.5 + 0.3 * cos(turn) * wide, 0.5 + 0.4 * sin(turn) * wide)
        }

        /** The middle of a bent lake may be land, so the moon looks for the place farthest from every shore. */
        fun widest(shore: List<EmakiPoint>): Widest {
            val left = shore.minOf { it.x }
            val top = shore.minOf { it.y }
            val width = shore.maxOf { it.x } - left
            val height = shore.maxOf { it.y } - top
            var best = Widest(left + width / 2, top + height / 2, 0.0)
            for (row in 1 until 20) for (column in 1 until 32) {
                val x = left + width * column / 32
                val y = top + height * row / 20
                if (!holds(shore, x, y)) continue
                // The water is seen from the side, so down is farther than it looks.
                val away = shore.minOf { hypot(it.x - x, (it.y - y) * 1.5) }
                if (away > best.away) best = Widest(x, y, away)
            }
            return best
        }

        /** Water that a walk went around twice is water, as the brush fills it. */
        fun holds(shore: List<EmakiPoint>, x: Double, y: Double): Boolean {
            var turns = 0
            for (index in shore.indices) {
                val a = shore[index]
                val b = shore[(index + 1) % shore.size]
                if ((a.y > y) == (b.y > y)) continue
                if (x < a.x + (y - a.y) / (b.y - a.y) * (b.x - a.x)) turns += if (b.y > a.y) 1 else -1
            }
            return turns != 0
        }
    }
}

/** One part of a breath, as the screen has just begun it. Times are in seconds, by the clock that draws it. */
internal data class InkBreath(val phase: BreathPhase?, val began: Double, val lasts: Double) {
    /** How far the ring has come and how much of it can be seen, both from 0 to 1. */
    class Ring(val reach: Double, val alpha: Double) {
        companion object {
            /** [part] of its way is behind it. */
            fun at(part: Double): Ring? = if (part >= 0 && part < 1) Ring(reach = 1 - (1 - part) * (1 - part), alpha = 1 - part) else null
        }
    }

    /** How open the moon is, from 0 to 1. */
    fun open(time: Double): Double {
        val part = if (lasts > 0) clamp((time - began) / lasts) else 1.0
        val eased = 0.5 - 0.5 * cos(part * PI)
        return when (phase) {
            BreathPhase.INHALE -> eased
            BreathPhase.HOLD_IN -> 1.0
            BreathPhase.EXHALE -> 1 - eased
            BreathPhase.HOLD_OUT -> 0.0
            null -> 0.6
        }
    }

    /** The ring that leaves with the breath out. */
    fun ring(time: Double): Ring? = if (phase == BreathPhase.EXHALE) Ring.at((time - began) / RING_LASTS) else null

    companion object {
        /** For sitting without a rhythm. */
        val STILL = InkBreath(phase = null, began = 0.0, lasts = 0.0)
        const val RING_LASTS = 6.5
    }
}

/** At first a breeze breaks the moon on the water into pieces. Only time calms it, the same for everyone. */
internal object InkSettling {
    const val STRIPS = 18
    const val LASTS = 600.0

    fun unrest(seconds: Double): Double = 1 - smoothstep(0.0, LASTS, seconds)

    /** How far to the side this strip of the moon lies, in widths of the moon. */
    fun shift(strip: Int, time: Double, unrest: Double): Double {
        if (unrest <= 0) return 0.0
        val own = strip * 2.4
        val wave = sin(time * 0.9 + own) + 0.55 * sin(time * 1.7 - own * 1.6)
        return wave * 0.16 * unrest * (0.35 + 0.65 * strip / (STRIPS - 1))
    }
}

/**
 * Every five minutes one thing comes down onto the water. [aside] and [up] are
 * counted from the place where it lands, on a page 1000 wide.
 */
internal class InkFall(val aside: Double, val up: Double, val turn: Double, val alpha: Double) {
    companion object {
        const val EVERY = 300
        const val FALLS = 6.0
        const val LASTS = 50.0

        fun kind(day: Double): InkAir = when {
            day >= 60 && day < 150 -> InkAir.PETALS
            day >= 150 && day < 250 -> InkAir.FIREFLIES
            day >= 250 && day < 335 -> InkAir.LEAVES
            else -> InkAir.SNOW
        }

        /** [age] seconds after it began to fall. */
        fun at(age: Double, number: Int): InkFall {
            val q = clamp(age / FALLS)
            val own = number * 1.3
            val left = 1 - q
            return InkFall(
                aside = 110 * left * sin(age * 1.3 + own) + max(0.0, age - FALLS) * 0.5, up = -560 * left,
                turn = if (q < 1) 1.1 * sin(age * 1.6 + own) else 0.3 * sin(own),
                alpha = smoothstep(0.0, 1.0, age) * (1 - smoothstep(LASTS - 8, LASTS, age)),
            )
        }
    }
}
