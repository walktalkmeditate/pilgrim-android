// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import java.time.ZoneId
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkFavicon
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.honor.Way
import org.walktalkmeditate.pilgrim.domain.walkDistanceMeters
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * Everything one walk's goshuin seal is drawn from (iOS `SealInput` and
 * `SealRenderer.Input`). [sealSpec] builds it from a finished walk; the
 * caller resolves [ink] with [SealColorPalette].
 */
@Immutable
data class SealSpec(
    val uuid: String,
    val startMillis: Long,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val displayDistance: String,
    val unitLabel: String,
    val ink: Color,
    /** The walk's mood tag, which chooses the ink's family. No part of the hash. */
    val favicon: WalkFavicon? = null,
    /**
     * Whether the walk began below the equator, by its first route
     * coordinate (iOS `routePoints.first`), not the device's place: it
     * turns the turning-day ink over. No part of the hash.
     */
    val southernHemisphere: Boolean = false,
    /** The ghost route, already fitted; null with fewer than two samples. */
    val watermark: SealWatermark? = null,
    /** The [sealHash] that decides the seal's shape; by default, that of a walk with no route. */
    val hash: String = sealHash(emptyList(), distanceMeters, durationSeconds, 0.0, 0.0, startMillis),
    /** Share of the active time spent sitting. */
    val meditateRatio: Double = 0.0,
    /** Share of the active time spent talking. */
    val talkRatio: Double = 0.0,
    /** The walk's hills; null leaves the third ring round. */
    val elevation: SealElevation? = null,
    /** The walk's stored weather, by [org.walktalkmeditate.pilgrim.data.weather.WeatherCondition.rawValue]. */
    val weather: String? = null,
    /** The words around the edge; null writes none. */
    val writing: SealWriting? = null,
)

/**
 * The seal of a finished [walk], as iOS `SealGenerator.generate` prepares
 * it (`SealGenerator.swift:24-80@6089500`). Every surface builds its seal
 * here, from the same reads, so a walk has one seal wherever it is shown.
 *
 * iOS saves a finished seal and keeps it. Android draws it anew each
 * time, from rows that no longer change once a walk is over; what may
 * change is the unit, which follows the setting.
 */
suspend fun WalkRepository.sealSpec(
    walk: Walk,
    route: List<LocationPoint>,
    honoredWay: Way?,
    units: UnitSystem,
): SealSpec = sealSpec(
    walk = walk,
    route = route,
    altitudes = altitudeSamplesFor(walk.id).map { it.altitudeMeters },
    events = eventsFor(walk.id),
    talkMillis = voiceRecordingsFor(walk.id).sumOf { it.durationMillis },
    honoredWay = honoredWay,
    units = units,
)

internal fun sealSpec(
    walk: Walk,
    route: List<LocationPoint>,
    altitudes: List<Double>,
    events: List<WalkEvent>,
    talkMillis: Long,
    honoredWay: Way?,
    units: UnitSystem,
    zone: ZoneId = ZoneId.systemDefault(),
): SealSpec {
    val end = requireNotNull(walk.endTimestamp) {
        "sealSpec called on an unfinished walk (uuid=${walk.uuid}); filter before calling."
    }
    val distance = walk.distanceMeters ?: walkDistanceMeters(route)
    val activeMillis = WalkMetricsMath.activeDurationMillis(walk, WalkMetricsMath.pauseSpans(walk, events))
    val active = activeMillis / 1_000.0
    val meditate = WalkMetricsMath.computeMeditationSeconds(walk, events).toDouble()
    val talk = talkMillis.coerceAtMost(activeMillis) / 1_000.0
    val latitude = route.firstOrNull()?.latitude ?: 0.0
    val hash = sealHash(
        route = route.map { SealRoutePoint(it.latitude, it.longitude) },
        distanceMeters = distance,
        activeSeconds = active,
        meditateSeconds = meditate,
        talkSeconds = talk,
        startMillis = walk.startTimestamp,
    )
    val meditateRatio = if (active > 0) meditate / active else 0.0
    val talkRatio = if (active > 0) talk / active else 0.0
    val kilometers = distance / 1_000
    return SealSpec(
        uuid = walk.uuid,
        startMillis = walk.startTimestamp,
        distanceMeters = distance,
        durationSeconds = (end - walk.startTimestamp) / 1_000.0,
        displayDistance = sealDecimal(if (units == UnitSystem.Imperial) kilometers * MILES_PER_KM else kilometers, 1),
        unitLabel = if (units == UnitSystem.Imperial) "MILES" else "KM",
        ink = Color.Transparent,
        favicon = WalkFavicon.fromRawValue(walk.favicon),
        southernHemisphere = Hemisphere.fromLatitude(latitude) == Hemisphere.Southern,
        watermark = sealWatermark(route, honoredWay),
        hash = hash,
        meditateRatio = meditateRatio,
        talkRatio = talkRatio,
        elevation = SealElevation.of(altitudes, sealGeometry(hash, meditateRatio, talkRatio)),
        weather = walk.weatherCondition,
        writing = SealWriting.of(walk.startTimestamp, latitude, zone),
    )
}

private const val MILES_PER_KM = 0.621371
