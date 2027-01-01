// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.celestial.MoonCalc
import org.walktalkmeditate.pilgrim.core.celestial.SolarHorizon
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * Path: this hour over the land of this moon so far. Plain values, and
 * everything its painting is made of.
 *
 * Heights count downward from the top of the screen, on a page 1000 wide. The
 * land begins a little below the screen.
 *
 * Ported from `Pilgrim/Models/Ink/InkToday.swift`.
 *
 * @property water the largest water of this moon. A new moon has none, and nearly bare paper.
 * @property marks what its last walks left, at most two, the newest first.
 * @property landHeight how high the land is, and [passes] where its trail goes beside the last moons.
 */
@Serializable
internal data class InkToday(
    val paper: InkPaper,
    val mode: WalkMode,
    val room: Room,
    val dayOfYear: Double,
    val sunElevation: Double,
    val moon: Moon,
    val water: EmakiMonth.Walk?,
    val marks: List<Mark>,
    val landHeight: Double,
    val passes: List<InkPage.Pass>,
    val weather: Weather? = null,
) {
    /** What the last walk was made in. It stays for a day. */
    enum class Weather {
        RAIN, SNOW, MIST;

        companion object {
            fun of(walk: EmakiWalk, now: Instant): Weather? {
                if (Duration.between(walk.end, now).seconds !in 0 until 86_400) return null
                return when (walk.condition) {
                    WeatherCondition.LIGHT_RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM -> RAIN
                    WeatherCondition.SNOW -> SNOW
                    WeatherCondition.FOG, WeatherCondition.HAZE -> MIST
                    WeatherCondition.CLEAR, WeatherCondition.PARTLY_CLOUDY, WeatherCondition.OVERCAST, WeatherCondition.WIND, null -> null
                }
            }
        }
    }

    /**
     * What the screen leaves for the painting.
     *
     * @property stand where the walker stands, above the choices.
     * @property foot the lower edge of the screen.
     * @property clock how far down the clock reaches.
     * @property moon where the middle of the moon is, for a page with another sky than the screen has.
     * @property hasChoices whether the trail goes into mist below, so that the choices can be read.
     */
    @Serializable
    data class Room(val stand: Double, val foot: Double, val clock: Double, val moon: Double? = null, val hasChoices: Boolean = true)

    /**
     * @property lit how much of it is lit, from 0 to 1.
     * @property isHidden where another moon is already in the picture.
     */
    @Serializable
    data class Moon(val lit: Double, val isRightSide: Boolean, val isHidden: Boolean = false)

    @Serializable
    data class Mark(val trace: InkTrace, val seed: Int)

    /** On a short screen the land lies closer to the walker, or there would be no sky. */
    val horizon: Double = room.stand - mix(400.0, 474.0, clamp((room.stand - 1000) / 600))

    /** How large mountains and moon are. */
    val scale: Double = clamp(horizon / 1130, 0.62, 1.0)
    val moonRadius: Double = 92 * max(0.8, scale)
    val moonX: Double get() = 742.0
    val moonY: Double = room.moon ?: max(room.clock + moonRadius + 30, horizon * 0.35)

    /** Where the newest walk's land begins. */
    val landTop: Double get() = room.foot + room.clock

    /** The painting goes over into the land from the lower edge of the screen down to here. */
    val end: Double get() = landTop + 110
    val windowCount: Int get() = ceil(end / EmakiCanvas.H).toInt()

    /** Where its water lies. */
    val waterY: Double get() = room.stand - 262
    val waterTilt: Double get() = if (water?.isLoop == true) 0.24 else 0.36

    /** Where what a walk left stands: beside the trail, near and far. */
    class Spot(val x: Double, val down: Double, val height: Double)

    /** 1 at night, 0 by day. */
    val night: Double = 1 - smoothstep(-9.0, -3.0, sunElevation)

    /** Where the sky is dark, words over it are light on every paper. */
    val isDarkAbove: Boolean get() = paper != InkPaper.LIGHT || sunElevation < -3
    val isDarkBelow: Boolean get() = paper != InkPaper.LIGHT || night > 0.4

    /** Whether whatever flies is out by night. */
    val isDarkInAir: Boolean get() = paper != InkPaper.LIGHT || night > 0.5

    /** The weather of the last walk goes before the season. */
    val air: InkAir?
        get() = when (weather) {
            Weather.RAIN -> InkAir.RAIN
            Weather.SNOW -> InkAir.SNOW
            Weather.MIST, null -> InkAir.of(dayOfYear, isDarkInAir)
        }

    /** Where the trail comes into sight, and whoever is on it now. */
    val farthest: EmakiPoint get() = EmakiPoint(trail(trailStart), trailStart - 5)

    /** The lantern for a walk on this day in another year, afloat on the water, or beside the trail where there is none. */
    val floating: EmakiPoint get() = EmakiPoint(735.0, room.stand - 250)

    val trailStart: Double get() = horizon + (if (mode == WalkMode.Seek) 197 else 138)

    /** From far away toward the walker, and from there on the land's own trail. */
    fun trail(y: Double): Double {
        val near = clamp((y - horizon - 138) / 992).pow(1 / 1.75)
        val path = mix(470.0, 520.0, near.pow(1.75)) + sin(near * 6.6 + 0.4) * mix(26.0, 150.0, near)
        val bend = becomesLand(y)
        return if (bend == 0.0) path else mix(path, InkPage.trail(up(y), passes), bend)
    }

    fun trailHalfWidth(y: Double): Double {
        val path = mix(2.5, 21.0, smoothstep(horizon + 138, room.stand + 36, y)) * (0.85 + 0.3 * EmakiNoise(y * 0.012, 4.0))
        return mix(path, 8.5 * (0.7 + 0.7 * EmakiNoise(up(y) * 0.012, 4.0)), becomesLand(y))
    }

    /** The same place counted as the land counts. */
    fun up(y: Double): Double = landHeight + landTop - y

    private fun becomesLand(y: Double) = smoothstep(room.stand + 56, min(room.stand + 556, room.foot - 30), y)

    companion object {
        const val WATER_X = 700.0

        /** The words of the lantern stand to the left of it, clear of what a walk left on the right. */
        const val FLOATING_WORDS = 650.0
        const val WATER_WIDTH = 340.0
        val SPOTS = listOf(Spot(878.0, -55.0, 235.0), Spot(140.0, -165.0, 215.0))

        /** Without walks, or when they could not be read, it is this hour over bare land. */
        fun of(
            roll: EmakiRoll?, land: InkLand?, paper: InkPaper, mode: WalkMode, room: Room, now: Instant,
            zone: ZoneId = ZoneId.systemDefault(),
        ): InkToday {
            val lunation = LunationCalendar.lunationContaining(now)
            val last = roll?.book?.walks?.lastOrNull { it.latitude != null }
            val isSouthern = if (land?.moons.isNullOrEmpty()) roll?.book?.wishes?.hemisphere == Hemisphere.Southern else land!!.isSouthern
            val latest = land?.moons?.lastOrNull()?.index
            val here = land?.places?.filter { it.moon == latest }.orEmpty()
            return InkToday(
                paper = paper, mode = mode, room = room,
                dayOfYear = EmakiAlmanac.dayOfYear(lunation, isSouthern),
                // In steps, or it would be another painting every minute.
                sunElevation = (sun(now, last, zone) / 2).roundToInt() * 2.0,
                moon = moon(now, isSouthern),
                water = here.filter { it.hasWater }.maxByOrNull { it.walk.km }?.let { roll?.book?.painted(it.walk, 0, 12.0) { null } },
                marks = here.asReversed().mapNotNull { place -> place.trace?.let { Mark(it, InkLand.seed(place.walk)) } }.take(2),
                landHeight = land?.height ?: 0.0, passes = land?.lastPasses.orEmpty(),
                weather = roll?.book?.walks?.lastOrNull()?.let { Weather.of(it, now) },
            )
        }

        /** Tonight's, in steps for the same reason as the sun. */
        fun moon(now: Instant, isSouthern: Boolean): Moon {
            val phase = MoonCalc.moonPhase(now)
            return Moon(lit = (phase.illumination * 20).roundToInt() / 20.0, isRightSide = (phase.ageInDays < MoonCalc.SYNODIC_DAYS / 2) != isSouthern)
        }

        /**
         * Where the last walk was, or by the clock when no walk has a place.
         * After a journey the last walk may be on the other side of the
         * world, and then its season holds but the hour is the phone's.
         */
        fun sun(now: Instant, last: EmakiWalk?, zone: ZoneId = ZoneId.systemDefault()): Double = sun(now, last?.latitude, last?.longitude, zone)

        fun sun(now: Instant, latitude: Double?, longitude: Double?, zone: ZoneId): Double {
            if (latitude == null || longitude == null) return EmakiAlmanac.sunByClock(now, zone)
            val clock = zone.rules.getStandardOffset(now).totalSeconds / 240.0
            val apart = abs((longitude - clock + 540) % 360 - 180)
            return SolarHorizon.altitude(now, latitude, if (apart > 40) clock else longitude)
        }
    }
}
