// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.celestial

import androidx.compose.runtime.Immutable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import org.walktalkmeditate.pilgrim.domain.LocationPoint

/**
 * One sentence about the sky a walk was made under: the rarest thing
 * that was true of it (iOS `LightReading.swift` and
 * `LightReadingGenerator.swift@6b112a5`).
 *
 * The same walk reads the same forever, and the same on both phones: its
 * uuid picks the sentence, and nothing here reads a clock or a setting.
 */
@Immutable
data class LightReading(
    val tier: Tier,
    val sentence: String,
    val symbol: Symbol,
) {
    /** From rarest to plainest; the first that is true is the one told. */
    enum class Tier {
        LunarEclipse, Supermoon, SeasonalMarker, MeteorShowerPeak, FullMoon, NewMoon,
        DeepNight, SunriseSunset, GoldenHour, Twilight, MoonPhase, Daylight,
    }

    enum class Symbol(val iosName: String) {
        Eclipse("moon.circle.fill"),
        MoonAndStars("moon.stars.fill"),
        Moon("moon.fill"),
        NewMoon("circle"),
        Equinox("circle.lefthalf.filled"),
        CrossQuarter("circle.dashed"),
        Meteors("sparkles"),
        Star("sparkle"),
        Sunrise("sunrise"),
        Sunset("sunset"),
        LowSun("sun.haze"),
        Twilight("sun.horizon"),
        Sun("sun.max"),
    }

    companion object {
        /**
         * @param location the walk's first point, or null if it has none;
         *   nothing about the sun can be told without it.
         * @param zone whose days the rare events fall on, and in which a
         *   sunrise is given: the phone's own, as on iOS.
         */
        fun of(walkUuid: String, startedAt: Instant, location: LocationPoint?, zone: ZoneId): LightReading =
            Sky(walkUuid, startedAt, location, zone).read()
    }
}

private class Sky(
    private val walkUuid: String,
    private val startedAt: Instant,
    private val location: LocationPoint?,
    private val zone: ZoneId,
) {
    private val sunLongitude: Double
    private val moonElongation: Double

    init {
        val centuries = SolarHorizon.centuries(startedAt)
        sunLongitude = SolarHorizon.trueLongitude(centuries)
        moonElongation = SunCalc.normalizeDeg(PlanetCalc.lunarLongitude(centuries) - sunLongitude)
    }

    private val illumination = (1 - cos(Math.toRadians(moonElongation))) / 2
    private val litPercent = (illumination * 100).roundToInt().toString()
    private val sunAltitude = location?.let { SolarHorizon.altitude(startedAt, it.latitude, it.longitude) }

    /** Without a place the sun is unknown, and the moon may still speak. */
    private val sunIsUp = sunAltitude != null && sunAltitude > SUN_EDGE_ALTITUDE

    fun read(): LightReading =
        lunarEclipse() ?: supermoon() ?: seasonalMarker() ?: meteorShower() ?: fullOrNewMoon()
            ?: deepNight() ?: sunriseOrSunset() ?: goldenHour() ?: twilight() ?: moonPhase() ?: daylight()

    private fun lunarEclipse(): LightReading? =
        AstronomicalEvents.eclipseOn(startedAt, zone)?.let {
            reading(LightReading.Tier.LunarEclipse, LightReading.Symbol.Eclipse, LightReadingTemplates.lunarEclipse)
        }

    private fun supermoon(): LightReading? =
        AstronomicalEvents.supermoonNear(startedAt, zone)?.let { event ->
            val date = Instant.ofEpochSecond(event.epochSeconds)
            reading(
                LightReading.Tier.Supermoon, LightReading.Symbol.MoonAndStars, LightReadingTemplates.supermoon,
                "month" to monthName(date),
                "year" to date.atZone(zone).year.toString(),
                "distanceKm" to event.distanceKm.toString(),
                "pct" to litPercent,
            )
        }

    private fun seasonalMarker(): LightReading? =
        SeasonalMarkerCalc.seasonalMarker(sunLongitude)?.let { marker ->
            val symbol = when (marker) {
                SeasonalMarker.SpringEquinox, SeasonalMarker.AutumnEquinox -> LightReading.Symbol.Equinox
                SeasonalMarker.SummerSolstice -> LightReading.Symbol.Sun
                SeasonalMarker.WinterSolstice -> LightReading.Symbol.Moon
                SeasonalMarker.Imbolc, SeasonalMarker.Beltane, SeasonalMarker.Lughnasadh, SeasonalMarker.Samhain ->
                    LightReading.Symbol.CrossQuarter
            }
            LightReading(LightReading.Tier.SeasonalMarker, LightReadingTemplates.seasonal(marker), symbol)
        }

    private fun meteorShower(): LightReading? =
        AstronomicalEvents.meteorShowerOn(startedAt, zone)?.let { shower ->
            reading(
                LightReading.Tier.MeteorShowerPeak, LightReading.Symbol.Meteors, LightReadingTemplates.meteorShowerPeak,
                "showerName" to shower.name,
                "zhr" to shower.zhr.toString(),
            )
        }

    private fun fullOrNewMoon(): LightReading? = when {
        sunIsUp -> null
        illumination >= 0.95 -> reading(
            LightReading.Tier.FullMoon, LightReading.Symbol.MoonAndStars, LightReadingTemplates.fullMoon,
            "pct" to litPercent,
            "month" to monthName(startedAt),
        )
        illumination <= 0.05 -> reading(
            LightReading.Tier.NewMoon, LightReading.Symbol.NewMoon, LightReadingTemplates.newMoon,
            "pct" to litPercent,
        )
        else -> null
    }

    private fun deepNight(): LightReading? =
        if (sunAltitude != null && sunAltitude <= NIGHT_ALTITUDE && illumination <= 0.10) {
            reading(LightReading.Tier.DeepNight, LightReading.Symbol.Star, LightReadingTemplates.deepNight)
        } else {
            null
        }

    private fun sunriseOrSunset(): LightReading? {
        val edges = location?.let { SolarHorizon.edges(startedAt, it.latitude, it.longitude) } ?: return null
        val sunrise = edges.sunrise ?: return null
        val sunset = edges.sunset ?: return null
        val fromSunrise = Duration.between(sunrise, startedAt).abs()
        val fromSunset = Duration.between(sunset, startedAt).abs()
        val rising = fromSunrise <= fromSunset
        val away = minOf(fromSunrise, fromSunset)
        if (away > NEAR_THE_HORIZON) return null

        val minutes = (away.toNanos() / 60_000_000_000.0).roundToInt().coerceAtLeast(1)
        return reading(
            LightReading.Tier.SunriseSunset,
            if (rising) LightReading.Symbol.Sunrise else LightReading.Symbol.Sunset,
            if (rising) LightReadingTemplates.sunrisePool else LightReadingTemplates.sunsetPool,
            "N" to minutes.toString(),
            "unit" to if (minutes == 1) "minute" else "minutes",
            "time" to CLOCK.format((if (rising) sunrise else sunset).atZone(zone)),
        )
    }

    private fun goldenHour(): LightReading? =
        if (sunAltitude != null && sunAltitude in -6.0..6.0) {
            reading(LightReading.Tier.GoldenHour, LightReading.Symbol.LowSun, LightReadingTemplates.goldenHour)
        } else {
            null
        }

    private fun twilight(): LightReading? =
        if (sunAltitude != null && sunAltitude >= NIGHT_ALTITUDE && sunAltitude < -6.0) {
            reading(LightReading.Tier.Twilight, LightReading.Symbol.Twilight, LightReadingTemplates.twilight)
        } else {
            null
        }

    private fun moonPhase(): LightReading? =
        if (sunIsUp) {
            null
        } else {
            reading(
                LightReading.Tier.MoonPhase, LightReading.Symbol.Moon, LightReadingTemplates.moonPhase,
                "phaseName" to PHASES[((moonElongation + 22.5) / 45).toInt() % PHASES.size],
                "pct" to litPercent,
            )
        }

    private fun daylight(): LightReading {
        val local = startedAt.atOffset(sunZone())
        return reading(
            LightReading.Tier.Daylight, LightReading.Symbol.Sun, LightReadingTemplates.daylight,
            "season" to when (local.monthValue) {
                3, 4, 5 -> "spring"
                6, 7, 8 -> "summer"
                9, 10, 11 -> "autumn"
                else -> "winter"
            },
            "timeOfDay" to when (local.hour) {
                in 5..10 -> "morning"
                in 11..14 -> "midday"
                in 15..17 -> "afternoon"
                in 18..20 -> "evening"
                else -> "late"
            },
        )
    }

    /** The hour the sun keeps where the walk was, whatever zone the phone is in now. */
    private fun sunZone(): ZoneOffset {
        val hours = (location?.longitude ?: 0.0) / 15.0
        return ZoneOffset.ofHours((sign(hours) * floor(abs(hours) + 0.5)).toInt())
    }

    private fun monthName(instant: Instant): String =
        instant.atZone(zone).month.getDisplayName(TextStyle.FULL, Locale.US)

    private fun reading(
        tier: LightReading.Tier,
        symbol: LightReading.Symbol,
        sentences: List<String>,
        vararg values: Pair<String, String>,
    ): LightReading {
        val sentence = sentences[(draw() % sentences.size.toULong()).toInt()]
        return LightReading(tier, values.fold(sentence) { text, (key, value) -> text.replace("{$key}", value) }, symbol)
    }

    /** iOS's `SeededGenerator`, which a reading asks for one number only. */
    private fun draw(): ULong {
        val seed = runCatching { UUID.fromString(walkUuid).mostSignificantBits }.getOrDefault(startedAt.epochSecond)
        return (if (seed == 0L) 1L else seed).toULong() * 6364136223846793005uL + 1442695040888963407uL
    }

    private companion object {
        /** The sun's upper edge on the horizon, refraction and all. */
        const val SUN_EDGE_ALTITUDE = -0.833
        const val NIGHT_ALTITUDE = -18.0
        val NEAR_THE_HORIZON: Duration = Duration.ofMinutes(30)
        val PHASES = listOf(
            "new", "waxing crescent", "first quarter", "waxing gibbous",
            "full", "waning gibbous", "last quarter", "waning crescent",
        )

        /** iOS sets a narrow no-break space between the time and its AM or PM. */
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm\u202Fa", Locale.US)
    }
}
