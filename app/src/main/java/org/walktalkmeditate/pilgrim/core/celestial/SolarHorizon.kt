// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.celestial

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * The sun over a walk, as the light reading measures it (iOS
 * `SolarHorizon.swift:29-123@6b112a5`).
 *
 * [SunCalc] answers the same questions a little differently: it anchors
 * the day to the walker's zone and takes the sun's place at noon. A
 * reading names minutes and turns on a tenth of a degree, so it keeps
 * iOS's own arithmetic, in which the day is the UTC one.
 */
internal object SolarHorizon {

    /** Null both when the sun doesn't cross the horizon that day. */
    data class Edges(val sunrise: Instant?, val sunset: Instant?)

    fun edges(instant: Instant, latitude: Double, longitude: Double): Edges {
        val (declination, equationOfTime) = solarPosition(centuries(instant))
        val phi = Math.toRadians(latitude)
        val delta = Math.toRadians(declination)
        val cosHourAngle = (cos(Math.toRadians(HORIZON_ZENITH)) - sin(phi) * sin(delta)) / (cos(phi) * cos(delta))
        if (cosHourAngle <= -1 || cosHourAngle >= 1) return Edges(null, null)

        val halfDayMinutes = Math.toDegrees(acos(cosHourAngle)) * 4
        val noonMinutes = 720 - 4 * longitude - equationOfTime
        val midnight = instant.atOffset(ZoneOffset.UTC).toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC)
        fun at(minutes: Double) = midnight.plusNanos((minutes * 60_000_000_000.0).toLong())
        return Edges(sunrise = at(noonMinutes - halfDayMinutes), sunset = at(noonMinutes + halfDayMinutes))
    }

    /** Degrees above the horizon, with no refraction: the sun's edge touches it at -0.833. */
    fun altitude(instant: Instant, latitude: Double, longitude: Double): Double {
        val (declination, equationOfTime) = solarPosition(centuries(instant))
        val utcHours = instant.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay() / 3_600.0
        val hourAngle = 15.0 * (utcHours + longitude / 15.0 + equationOfTime / 60.0 - 12.0)
        val phi = Math.toRadians(latitude)
        val delta = Math.toRadians(declination)
        return Math.toDegrees(asin(sin(phi) * sin(delta) + cos(phi) * cos(delta) * cos(Math.toRadians(hourAngle))))
    }

    /** iOS drops the fraction of a second before it counts days. */
    fun centuries(instant: Instant): Double =
        SunCalc.julianCenturies(SunCalc.julianDay(Instant.ofEpochSecond(instant.epochSecond)))

    /**
     * The sun's true longitude, which iOS takes for the seasons and the
     * moon's light (`CelestialCalculator.swift:77-87@6b112a5`).
     * [SunCalc.solarLongitude] is the apparent one, up to 0.011 degrees
     * away: enough to move a turning day's edge by a quarter of an hour.
     */
    fun trueLongitude(T: Double): Double {
        val anomaly = Math.toRadians(357.52911 + 35999.05029 * T - 0.0001537 * T * T)
        val equationOfCenter = (1.914602 - 0.004817 * T) * sin(anomaly) +
            (0.019993 - 0.000101 * T) * sin(2 * anomaly) +
            0.000289 * sin(3 * anomaly)
        return SunCalc.normalizeDeg(280.46646 + 36000.76983 * T + 0.0003032 * T * T + equationOfCenter)
    }

    /** Declination in degrees, and the equation of time in minutes. */
    private fun solarPosition(T: Double): Pair<Double, Double> {
        val anomaly = Math.toRadians(SunCalc.normalizeDeg(357.52911 + 35999.05029 * T - 0.0001537 * T * T))
        val meanLongitude = Math.toRadians(SunCalc.normalizeDeg(280.46646 + 36000.76983 * T + 0.0003032 * T * T))
        val eccentricity = 0.016708634 - 0.000042037 * T - 0.0000001267 * T * T
        val meanObliquity = 23.0 + (26.0 + (21.448 - T * (46.815 + T * (0.00059 - T * 0.001813))) / 60.0) / 60.0
        val obliquity = Math.toRadians(meanObliquity + 0.00256 * cos(Math.toRadians(125.04 - 1934.136 * T)))
        val declination = asin(sin(obliquity) * sin(Math.toRadians(SunCalc.solarLongitude(T))))
        val y = tan(obliquity / 2) * tan(obliquity / 2)
        val equationOfTime = y * sin(2 * meanLongitude) -
            2 * eccentricity * sin(anomaly) +
            4 * eccentricity * y * sin(anomaly) * cos(2 * meanLongitude) -
            0.5 * y * y * sin(4 * meanLongitude) -
            1.25 * eccentricity * eccentricity * sin(2 * anomaly)
        return Math.toDegrees(declination) to 4.0 * Math.toDegrees(equationOfTime)
    }

    private const val HORIZON_ZENITH = 90.833
}
