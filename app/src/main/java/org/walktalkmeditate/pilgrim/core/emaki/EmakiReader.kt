// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.walktalkmeditate.pilgrim.data.dao.AltitudeSampleDao
import org.walktalkmeditate.pilgrim.data.dao.RouteDataSampleDao
import org.walktalkmeditate.pilgrim.data.dao.VoiceRecordingDao
import org.walktalkmeditate.pilgrim.data.dao.WalkDao
import org.walktalkmeditate.pilgrim.data.dao.WalkEventDao
import org.walktalkmeditate.pilgrim.data.dao.WalkPhotoDao
import org.walktalkmeditate.pilgrim.data.dao.WaypointDao
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkFavicon
import org.walktalkmeditate.pilgrim.data.walk.WalkDistanceCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.data.walk.computeAscend
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.domain.WalkEventType

/**
 * Brings walks out of the database as plain values, one route at a time, so
 * that saving a walk never waits for all of them.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiReader.swift:5-98@6b112a5`. iOS
 * stores a walk's climb and talking; here both are read from their own rows,
 * the climb together with the route because it never changes either.
 */
internal class EmakiReader @Inject constructor(
    private val walkDao: WalkDao,
    private val routeDao: RouteDataSampleDao,
    private val altitudeDao: AltitudeSampleDao,
    private val eventDao: WalkEventDao,
    private val recordingDao: VoiceRecordingDao,
    private val waypointDao: WaypointDao,
    private val photoDao: WalkPhotoDao,
) {
    /**
     * Every finished walk, in order of time. [archived] holds the uuids of
     * the released ones. [known] are walks read before, whose routes need not
     * be read again. [keep] gets each of the others as soon as it is whole,
     * so that a reading that is stopped was not for nothing.
     */
    suspend fun walks(
        archived: Set<String>,
        known: Map<String, EmakiWalk> = emptyMap(),
        keep: (EmakiWalk) -> Unit = {},
    ): List<EmakiWalk> = walkDao.getAll().filter { it.endTimestamp != null }.sortedBy { it.startTimestamp }.map { walk ->
        currentCoroutineContext().ensureActive()
        if (walk.uuid in archived) return@map released(walk)
        // What was kept belongs to the walk as it was then.
        val before = known[walk.uuid]?.takeIf {
            !it.isReleased && it.start.toEpochMilli() == walk.startTimestamp && it.end.toEpochMilli() == walk.endTimestamp
        }
        val whole = whole(walk, before)
        if (before == null) keep(whole)
        whole
    }

    private fun released(walk: Walk) = EmakiWalk(
        id = walk.uuid,
        start = Instant.ofEpochMilli(walk.startTimestamp),
        end = Instant.ofEpochMilli(walk.endTimestamp ?: walk.startTimestamp),
        km = sane((walk.distanceMeters ?: 0.0) / 1000),
        sitMinutes = sane((walk.meditationSeconds ?: 0L) / 60.0),
        isReleased = true,
    )

    private suspend fun whole(walk: Walk, before: EmakiWalk?): EmakiWalk {
        val events = eventDao.getForWalk(walk.id)
        val types = events.map { it.eventType }
        val sat = walk.meditationSeconds ?: WalkMetricsMath.computeMeditationSeconds(walk, events)
        val result = released(walk).copy(
            isReleased = false,
            sitMinutes = sane(sat / 60.0),
            talkMinutes = sane(recordingDao.getForWalk(walk.id).sumOf { it.durationMillis } / 60_000.0),
            condition = WeatherCondition.fromRawValue(walk.weatherCondition),
            temperature = walk.weatherTemperature,
            humidity = walk.weatherHumidity,
            windSpeed = walk.weatherWindSpeed,
            mark = when (WalkFavicon.fromRawValue(walk.favicon)) {
                WalkFavicon.FLAME -> EmakiMark.TRANSFORMATIVE
                WalkFavicon.LEAF -> EmakiMark.PEACEFUL
                WalkFavicon.STAR -> EmakiMark.EXTRAORDINARY
                null -> null
            },
            intention = walk.intention?.trim()?.ifEmpty { null },
            seekArrivals = types.count { it == WalkEventType.SEEK_ARRIVAL },
            isHonor = WalkEventType.HONOR_MODE in types,
            honorArrival = WalkEventType.HONOR_ARRIVAL in types,
            waypoints = waypointDao.getForWalk(walk.id).size,
            photos = photoDao.getForWalk(walk.id).sortedBy { it.takenAt ?: it.pinnedAt }.map { it.photoUri },
        )
        if (before != null) {
            return result.copy(
                km = before.km, climb = before.climb, latitude = before.latitude, longitude = before.longitude, line = before.line,
            )
        }
        val samples = routeDao.getForWalk(walk.id)
        val fixes = fixes(samples)
        return result.copy(
            km = sane((walk.distanceMeters ?: WalkDistanceCalculator.computeDistanceMeters(samples, events)) / 1000),
            climb = sane(computeAscend(altitudeDao.getForWalk(walk.id))),
            latitude = fixes.firstOrNull()?.latitude,
            longitude = fixes.firstOrNull()?.longitude,
            line = EmakiLine.of(fixes),
        )
    }

    /** A point without a height takes the one before it, so that a gap does not become a cliff. */
    private fun fixes(samples: List<RouteDataSample>): List<EmakiFix> {
        var height = samples.firstNotNullOfOrNull { it.altitudeMeters } ?: 0.0
        return samples.map { sample ->
            height = sample.altitudeMeters ?: height
            EmakiFix(sample.latitude, sample.longitude, height, Instant.ofEpochMilli(sample.timestamp))
        }.filter { it.isReal }
    }

    private companion object {
        /** An imported file may hold anything, and one absurd number must not cost a whole moon its painting. */
        fun sane(value: Double): Double = if (value.isFinite()) value.coerceIn(0.0, 100_000.0) else 0.0
    }
}
