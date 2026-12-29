// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Duration
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.celestial.AstronomicalEvents
import org.walktalkmeditate.pilgrim.core.celestial.CelestialSnapshotCalc
import org.walktalkmeditate.pilgrim.core.celestial.Planet
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarker
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarkerCalc
import org.walktalkmeditate.pilgrim.core.celestial.SolarHorizon
import org.walktalkmeditate.pilgrim.core.celestial.ZodiacSign
import org.walktalkmeditate.pilgrim.core.celestial.forSouthernHemisphere
import org.walktalkmeditate.pilgrim.core.celestial.isTurning
import org.walktalkmeditate.pilgrim.core.threads.Lunation
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.data.practice.ZodiacSystem

/**
 * The sky over a walk. Days and nights follow the sun where the walk was, not
 * the phone's time zone, so traveling never repaints a finished moon.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiAlmanac.swift:6-109@6b112a5`.
 */
internal object EmakiAlmanac {
    const val NIGHT = -6.0

    fun zone(longitude: Double?): ZoneOffset = ZoneOffset.ofHours(((longitude ?: 0.0) / 15).roundToInt())

    /** Hours since local midnight by the sun, 0 to 24. */
    fun hour(date: Instant, longitude: Double): Double =
        (date.toEpochMilli() / 3_600_000.0 + longitude / 15).mod(24.0)

    /**
     * The walks with a place for each, for reading the sky only. Give them in
     * order of time. A walk without a location borrows the nearest one in
     * time, from its own moon or earlier, else the first one after it.
     */
    fun placed(walks: List<EmakiWalk>): List<EmakiWalk> {
        val known = walks.filter { it.latitude != null && it.longitude != null }
        return walks.map { walk ->
            if (walk.latitude != null && walk.longitude != null) return@map walk
            val end = LunationCalendar.lunationContaining(walk.start).end
            val nearest = known.takeWhile { it.start < end }.minByOrNull { Duration.between(it.start, walk.start).abs() }
                ?: known.firstOrNull()
            walk.copy(latitude = nearest?.latitude, longitude = nearest?.longitude)
        }
    }

    /** About how high the sun is where nobody knows the place. */
    fun sunByClock(date: Instant, zone: ZoneId): Double {
        val time = date.atZone(zone)
        return 45 * sin((time.hour + time.minute / 60.0 - 6) / 12 * PI)
    }

    /** Height of the sun halfway through each walk. */
    fun sunHeights(walks: List<EmakiWalk>): List<Double> = placed(walks).map { walk ->
        if (walk.latitude != null && walk.longitude != null) {
            SolarHorizon.altitude(walk.middle, walk.latitude, walk.longitude)
        } else {
            sunByClock(walk.middle, ZoneId.systemDefault())
        }
    }

    /** Day of the year at full moon. In the south it is moved by half a year, to give the season there. */
    fun dayOfYear(lunation: Lunation, isSouthern: Boolean): Double {
        val day = lunation.fullMoon.atOffset(ZoneOffset.UTC).dayOfYear
        return (if (isSouthern) (day + 182) % 365 + 1 else day).toDouble()
    }

    /** The solstice or equinox a walk began on, named for the season where it was. */
    fun turning(date: Instant, isSouthern: Boolean): SeasonalMarker? {
        val marker = SeasonalMarkerCalc.seasonalMarker(SolarHorizon.trueLongitude(SolarHorizon.centuries(date)))
            ?.takeIf { it.isTurning() }
        return if (isSouthern) marker?.forSouthernHemisphere() else marker
    }

    /** iOS's own colors for the solstices and equinoxes, as in its asset catalog in light mode. */
    fun turningColor(marker: SeasonalMarker): List<Double>? = when (marker) {
        SeasonalMarker.SpringEquinox -> listOf(116.0, 180.0, 149.0)
        SeasonalMarker.SummerSolstice -> listOf(201.0, 166.0, 70.0)
        SeasonalMarker.AutumnEquinox -> listOf(139.0, 68.0, 85.0)
        SeasonalMarker.WinterSolstice -> listOf(35.0, 119.0, 164.0)
        else -> null
    }

    fun isEclipsed(walk: EmakiWalk): Boolean {
        val eclipse = AstronomicalEvents.eclipseOn(walk.start, zone(walk.longitude)) ?: return false
        return eclipse.type != AstronomicalEvents.EclipseType.Penumbral
    }

    fun hasMeteors(walk: EmakiWalk, sun: Double): Boolean =
        sun < NIGHT && AstronomicalEvents.meteorShowerOn(walk.start, zone(walk.longitude)) != null

    fun isSupermoon(lunation: Lunation): Boolean =
        AstronomicalEvents.supermoonNear(lunation.fullMoon, ZoneOffset.UTC) != null

    /** The second full moon in one calendar month. */
    fun isBlueMoon(lunation: Lunation, longitude: Double?): Boolean {
        fun month(moon: Lunation) = YearMonth.from(moon.fullMoon.atOffset(zone(longitude)))
        return month(LunationCalendar.lunation(lunation.index - 1)) == month(lunation)
    }

    /** The sign the full moon stands in. */
    fun sign(lunation: Lunation, system: ZodiacSystem): EmakiSign? {
        val moon = snapshot(lunation.fullMoon, system).position(Planet.Moon) ?: return null
        val sign = if (system == ZodiacSystem.Tropical) moon.tropical.sign else moon.sidereal.sign
        return EmakiSign.entries[sign.ordinal]
    }

    /** The element most often strongest over these walks. */
    fun element(walks: List<EmakiWalk>, system: ZodiacSystem): EmakiElement? {
        if (walks.isEmpty()) return null
        val counts = walks.map { snapshot(it.start, system).elementBalance.counts }
        val strongest = ZodiacSign.Element.entries.maxBy { element -> counts.sumOf { it[element] ?: 0 } }
        return when (strongest) {
            ZodiacSign.Element.Fire -> EmakiElement.FIRE
            ZodiacSign.Element.Earth -> EmakiElement.EARTH
            ZodiacSign.Element.Air -> EmakiElement.AIR
            ZodiacSign.Element.Water -> EmakiElement.WATER
        }
    }

    private fun snapshot(date: Instant, system: ZodiacSystem) =
        CelestialSnapshotCalc.snapshot(date.toEpochMilli(), ZoneOffset.UTC, system)
}
