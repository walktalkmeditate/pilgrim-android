// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.pilgrim.builder

import android.util.Log
import java.time.Instant
import org.walktalkmeditate.pilgrim.data.entity.ActivityInterval
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.SealNumbers
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkPhoto
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonCoordinates
import org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonFeature
import org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonFeatureCollection
import org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonGeometry
import org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonProperties
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimActivity
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimArchivedWalk
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimCustomPromptStyle
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimEvent
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimManifest
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPause
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPreferences
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimSchema
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimStats
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimVoiceRecording
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWeather
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.walk.AltitudeCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkDistanceCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.data.walk.deriveActivityIntervals
import org.walktalkmeditate.pilgrim.domain.ActivityType
import org.walktalkmeditate.pilgrim.domain.WalkEventType

/**
 * Walk → PilgrimWalk export converter. Field-for-field port of iOS
 * `PilgrimPackageConverter.convert(walk:system:celestialEnabled:includePhotos:)`.
 *
 * Most schema fields that iOS reads from the Walk object directly
 * are computed on Android from related entities (distance from
 * route, durations from walk events, ascent from altitude).
 * Fields Android doesn't track (heart rates, reflection style)
 * emit as null/empty arrays. Weather rides through starting
 * Stage 12 (`Walk.weatherCondition` + 3 friends). Seek and honor
 * events export under `workoutEvents` with iOS's wire identifiers
 * (`PilgrimPackageConverter.swift:493-517@7c200bf`); Android's
 * lifecycle events (pause/meditation/waypoint) stay out of that
 * array because they already ride as `pauses` / `activities` /
 * route GeoJSON points.
 *
 * Sittings live in `walk_events` (#223): export derives the
 * `"meditation"` activities from the MEDITATION_START/END events, and
 * import turns each `"meditation"` activity back into such a pair.
 * Every other activity is kept in `activity_intervals` and re-exports
 * as `"unknown"`, so an iOS-made walk round-trips unchanged.
 */
object PilgrimPackageConverter {

    /**
     * Result bundle: the walk JSON + photo skip count from the
     * conversion (photos that couldn't derive GPS from the route).
     * The builder accumulates `skippedCount` across walks for the
     * post-share alert.
     */
    data class ConvertResult(
        val walk: PilgrimWalk,
        val skippedPhotoCount: Int,
    )

    fun convert(bundle: WalkExportBundle, includePhotos: Boolean): ConvertResult {
        val walk = bundle.walk
        val startInstant = Instant.ofEpochMilli(walk.startTimestamp)
        val endTimestamp = walk.endTimestamp ?: walk.startTimestamp
        val endInstant = Instant.ofEpochMilli(endTimestamp)

        val pauses = computePauses(bundle.walkEvents, walkEnd = endInstant)
        val pauseDurationSec = pauses.sumOf { (it.endDate.toEpochMilli() - it.startDate.toEpochMilli()) / 1000.0 }

        val (ascent, descent) = AltitudeCalculator.computeAscentDescent(bundle.altitudeSamples)

        // Stage 11-A: cache-first reads for distance + meditation. The
        // fallback path for meditation runs the same iOS-faithful clamp
        // ([WalkMetricsMath.computeMeditationSeconds]) the cache writer
        // applies, so cleared-cache and populated-cache exports match
        // byte-for-byte and corrupt walks (e.g. a 50-min sitting on an
        // 18-min active wall clock) cap at activeDuration.
        val numbers = WalkMetricsMath.sealNumbers(
            walk = walk,
            events = bundle.walkEvents,
            distanceMeters = walk.distanceMeters
                ?: WalkDistanceCalculator.computeDistanceMeters(bundle.routeSamples),
            talkMillis = bundle.voiceRecordings.sumOf { it.durationMillis },
        )
        // MEDITATING rows left in `activity_intervals` (pre-9 iOS imports,
        // repaired into events by MIGRATION_8_9) are skipped, so no
        // sitting is emitted twice.
        val sittings = deriveActivityIntervals(
            events = bundle.walkEvents,
            walkId = walk.id,
            closeAt = walk.endTimestamp,
        )
        val otherActivities = bundle.activityIntervals.filter { it.activityType != ActivityType.MEDITATING }
        val activities = (sittings + otherActivities).sortedBy { it.startTimestamp }

        val photoResult = PilgrimPackagePhotoConverter.exportPhotos(
            walkPhotos = bundle.walkPhotos,
            routeSamples = bundle.routeSamples,
            includePhotos = includePhotos,
        )

        // Stage 12: emit weather only when both required iOS fields are
        // present. PilgrimWeather mandates non-null condition +
        // temperature; humidity/windSpeed are optional and pass through.
        val weather: PilgrimWeather? =
            if (walk.weatherCondition != null && walk.weatherTemperature != null) {
                PilgrimWeather(
                    condition = walk.weatherCondition,
                    temperature = walk.weatherTemperature,
                    humidity = walk.weatherHumidity,
                    windSpeed = walk.weatherWindSpeed,
                )
            } else {
                null
            }

        val pilgrimWalk = PilgrimWalk(
            schemaVersion = PilgrimSchema.VERSION,
            id = walk.uuid,
            type = "walking",
            startDate = startInstant,
            endDate = endInstant,
            stats = PilgrimStats(
                distance = numbers.distance,
                steps = walk.steps,
                activeDuration = numbers.active,
                pauseDuration = pauseDurationSec,
                ascent = ascent,
                descent = descent,
                burnedEnergy = null,
                talkDuration = numbers.talk,
                meditateDuration = numbers.meditate,
            ),
            weather = weather,
            route = buildRouteGeoJson(bundle.routeSamples, bundle.waypoints),
            pauses = pauses,
            activities = activities.map { it.toPilgrimActivity() },
            voiceRecordings = bundle.voiceRecordings.map { it.toPilgrimVoiceRecording() },
            intention = walk.intention,
            // iOS v1.6.0 — emit PilgrimReflection with the user's notes
            // as text. Style + celestialContext stay null on Android
            // (no UI to capture style; celestial computation is
            // walk-time only). iOS does the same for walks predating
            // the celestial feature.
            reflection = walk.notes?.takeIf { it.isNotBlank() }?.let {
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimReflection(text = it)
            },
            heartRates = emptyList(),
            workoutEvents = bundle.walkEvents.mapNotNull { it.toPilgrimWorkoutEvent() },
            favicon = walk.favicon,
            isRace = false,
            isUserModified = false,
            finishedRecording = walk.endTimestamp != null,
            photos = photoResult.photos,
        )
        return ConvertResult(walk = pilgrimWalk, skippedPhotoCount = photoResult.skippedCount)
    }

    /**
     * Build the route GeoJSON. One LineString feature aggregating all
     * route samples (with parallel timestamp/speed/direction/accuracy
     * arrays). One Point feature per waypoint (lat/lng + label/icon
     * properties).
     */
    fun buildRouteGeoJson(
        routeSamples: List<RouteDataSample>,
        waypoints: List<Waypoint>,
    ): GeoJsonFeatureCollection {
        val features = mutableListOf<GeoJsonFeature>()

        if (routeSamples.isNotEmpty()) {
            val coords = routeSamples.map { sample ->
                listOf(sample.longitude, sample.latitude, sample.altitudeMeters ?: 0.0)
            }
            val timestamps = routeSamples.map { Instant.ofEpochMilli(it.timestamp) }
            val speeds = routeSamples.map { (it.speedMetersPerSecond ?: -1f).toDouble() }
            val directions = routeSamples.map { (it.directionDegrees ?: -1f).toDouble() }
            val hAccuracies = routeSamples.map { (it.horizontalAccuracyMeters ?: 0f).toDouble() }
            val vAccuracies = routeSamples.map { (it.verticalAccuracyMeters ?: 0f).toDouble() }
            features += GeoJsonFeature(
                geometry = GeoJsonGeometry(
                    type = "LineString",
                    coordinates = GeoJsonCoordinates.LineString(coords),
                ),
                properties = GeoJsonProperties(
                    timestamps = timestamps,
                    speeds = speeds,
                    directions = directions,
                    horizontalAccuracies = hAccuracies,
                    verticalAccuracies = vAccuracies,
                ),
            )
        }

        for (waypoint in waypoints) {
            features += GeoJsonFeature(
                geometry = GeoJsonGeometry(
                    type = "Point",
                    coordinates = GeoJsonCoordinates.Point(listOf(waypoint.longitude, waypoint.latitude)),
                ),
                properties = GeoJsonProperties(
                    markerType = "waypoint",
                    label = waypoint.label,
                    icon = waypoint.icon,
                    timestamp = Instant.ofEpochMilli(waypoint.timestamp),
                ),
            )
        }

        return GeoJsonFeatureCollection(features = features)
    }

    /**
     * Build the manifest. Preferences come from the prefs reads the
     * caller passes in (the converter stays pure; the builder hops
     * into Hilt-injected repos).
     *
     * Android has no `customPromptStyles` storage, no
     * `IntentionHistoryStore`, no `Event` calendar surface — emit
     * empty arrays for all three. iOS imports tolerate the missing
     * fields silently.
     */
    fun buildManifest(
        appVersion: String,
        walkCount: Int,
        distanceUnits: UnitSystem,
        celestialAwareness: Boolean,
        zodiacSystem: String,
        beginWithIntention: Boolean,
        exportInstant: Instant = Instant.now(),
        archived: List<PilgrimArchivedWalk> = emptyList(),
    ): PilgrimManifest {
        val (distanceUnit, altitudeUnit, speedUnit) = when (distanceUnits) {
            UnitSystem.Metric -> Triple("km", "m", "km/h")
            UnitSystem.Imperial -> Triple("mi", "ft", "mph")
        }
        return PilgrimManifest(
            schemaVersion = PilgrimSchema.VERSION,
            exportDate = exportInstant,
            appVersion = appVersion,
            walkCount = walkCount,
            preferences = PilgrimPreferences(
                distanceUnit = distanceUnit,
                altitudeUnit = altitudeUnit,
                speedUnit = speedUnit,
                energyUnit = "kcal",
                celestialAwareness = celestialAwareness,
                zodiacSystem = zodiacSystem,
                beginWithIntention = beginWithIntention,
            ),
            customPromptStyles = emptyList<PilgrimCustomPromptStyle>(),
            intentions = emptyList<String>(),
            events = emptyList<PilgrimEvent>(),
            archived = archived.takeIf { it.isNotEmpty() },
        )
    }

    /** What a backup says of a walk archived at [archivedAt]: the few numbers it kept. */
    fun archivedEntry(walk: Walk, archivedAt: Double): PilgrimArchivedWalk {
        val numbers = WalkMetricsMath.sealNumbers(walk, events = emptyList(), walk.distanceMeters ?: 0.0, talkMillis = 0L)
        return PilgrimArchivedWalk(
            id = walk.uuid,
            startDate = walk.startTimestamp / 1_000.0,
            endDate = (walk.endTimestamp ?: walk.startTimestamp) / 1_000.0,
            archivedAt = archivedAt,
            stats = PilgrimArchivedWalk.Stats(
                distance = numbers.distance,
                activeDuration = numbers.active,
                talkDuration = numbers.talk,
                meditateDuration = numbers.meditate,
                steps = walk.steps,
            ),
        )
    }

    // MARK: - Reverse Conversion (Import)

    /**
     * The row of an archived walk this phone never had (iOS
     * `PilgrimPackageImporter.createStubWalk`). The active and talking time
     * have no column of their own and no children to come from, so they are
     * kept in [Walk.sealNumbers].
     */
    fun archivedWalk(entry: PilgrimArchivedWalk): Walk {
        val start = millis(entry.startDate)
        val stats = entry.stats
        return Walk(
            uuid = entry.id,
            startTimestamp = start,
            endTimestamp = millis(entry.endDate).coerceAtLeast(start),
            distanceMeters = stats.distance.takeIf(::isPossible) ?: 0.0,
            meditationSeconds = stats.meditateDuration.takeIf(::isPossible)?.toLong() ?: 0L,
            steps = stats.steps,
            sealNumbers = SealNumbers(
                distance = stats.distance,
                active = stats.activeDuration,
                meditate = stats.meditateDuration,
                talk = stats.talkDuration,
            ).takeIf { it.isPossible() },
        )
    }

    private fun millis(epochSeconds: Double): Long = Math.round(epochSeconds * 1_000)

    private fun SealNumbers.isPossible(): Boolean = listOf(distance, active, meditate, talk).all(::isPossible)

    private fun isPossible(value: Double): Boolean = value.isFinite() && value >= 0

    /**
     * The numbers [pilgrim]'s seal was drawn from, as its file carries them.
     * Null leaves the seal to the rows: for numbers no walk can have, and for
     * a file from before Android 2.2.0, which wrote a talking time of 0
     * whatever was recorded.
     */
    fun sealNumbers(pilgrim: PilgrimWalk): SealNumbers? {
        val stats = pilgrim.stats
        if (stats.talkDuration == 0.0 && pilgrim.voiceRecordings.isNotEmpty()) return null
        return SealNumbers(
            distance = stats.distance,
            active = stats.activeDuration,
            meditate = stats.meditateDuration,
            talk = stats.talkDuration,
        ).takeIf { it.isPossible() }
    }

    /**
     * Decode an imported [PilgrimWalk] into a [PendingImport] bundle.
     * Caller (importer) runs the actual Room inserts inside a
     * `database.withTransaction { ... }` block, captures the
     * autoGenerated walk id, and rewrites the child entities'
     * `walkId` before bulk-inserting.
     *
     * Drops on import (silently logged in caller):
     * - `reflection` — Android has no reflection storage.
     * - `heartRates` — no HeartRateSample entity.
     * - `isRace`, `isUserModified` — no schema columns.
     * - `intentions` from manifest, `events` from manifest,
     *   `customPromptStyles` from manifest — all dropped.
     *
     * `workoutEvents` import as [WalkEvent] rows: seek and honor
     * identifiers map to their domain types; anything unrecognized
     * (including iOS's legacy lap/marker/segment, which Android doesn't
     * model) is KEPT as [WalkEventType.UNKNOWN] — mirroring iOS's
     * `walkEventType(from:)` default (`.unknown`, never dropped).
     *
     * Each `"meditation"` activity becomes a MEDITATION_START/END event
     * pair, the walk's one source of sittings. `stats.meditateDuration`
     * is not copied (iOS stores it as-is): the walk's cached meditation
     * stays null, and the metrics backfill recomputes it from those
     * events, clamped, in whole seconds.
     *
     * Weather (4 cols since Stage 12) rides through unchanged.
     *
     * The walk is over whatever `finishedRecording` says: iOS writes false
     * for a walk it recovered after a crash, and a row with no end is the
     * walk being recorded now.
     */
    fun convertToImport(pilgrim: PilgrimWalk): PendingImport {
        val walk = Walk(
            id = 0L,
            uuid = pilgrim.id,
            startTimestamp = pilgrim.startDate.toEpochMilli(),
            endTimestamp = pilgrim.endDate.toEpochMilli(),
            steps = pilgrim.stats.steps,
            intention = pilgrim.intention,
            favicon = pilgrim.favicon,
            // iOS v1.6.0 — round-trip reflection.text → walk.notes so
            // tended re-imports preserve the user's reflection edit.
            notes = pilgrim.reflection?.text,
            weatherCondition = pilgrim.weather?.condition,
            weatherTemperature = pilgrim.weather?.temperature,
            weatherHumidity = pilgrim.weather?.humidity,
            weatherWindSpeed = pilgrim.weather?.windSpeed,
            sealNumbers = sealNumbers(pilgrim),
        )

        val (routeSamples, waypoints) = decomposeRoute(pilgrim.route, walkStart = pilgrim.startDate)
        val (meditations, otherActivities) = pilgrim.activities.partition { it.type == MEDITATION_ACTIVITY }
        // iOS writes only "meditation" and "unknown". Android can't
        // recover what an "unknown" was, so it is stored as WALKING —
        // never MEDITATING, which would invent a sitting — and
        // re-exports as "unknown".
        val activityIntervals = otherActivities.map { activity ->
            ActivityInterval(
                walkId = 0L,
                startTimestamp = activity.startDate.toEpochMilli(),
                endTimestamp = activity.endDate.toEpochMilli(),
                activityType = ActivityType.WALKING,
            )
        }
        // A sitting that doesn't end after it starts contributes nothing
        // (the derivation's strict rule), so it gets no events either.
        val sittingEvents = meditations
            .filter { it.endDate.isAfter(it.startDate) }
            .flatMap { sitting ->
                listOf(
                    WalkEvent(
                        walkId = 0L,
                        timestamp = sitting.startDate.toEpochMilli(),
                        eventType = WalkEventType.MEDITATION_START,
                    ),
                    WalkEvent(
                        walkId = 0L,
                        timestamp = sitting.endDate.toEpochMilli(),
                        eventType = WalkEventType.MEDITATION_END,
                    ),
                )
            }
        val voiceRecordings = pilgrim.voiceRecordings.map { vr ->
            val startMs = vr.startDate.toEpochMilli()
            val endMs = vr.endDate.toEpochMilli()
            VoiceRecording(
                walkId = 0L,
                startTimestamp = startMs,
                endTimestamp = endMs,
                durationMillis = endMs - startMs,
                fileRelativePath = "",
                transcription = vr.transcription,
                wordsPerMinute = vr.wordsPerMinute,
                isEnhanced = vr.isEnhanced,
            )
        }
        val pauseEvents = pilgrim.pauses.flatMap { pause ->
            listOf(
                WalkEvent(
                    walkId = 0L,
                    timestamp = pause.startDate.toEpochMilli(),
                    eventType = WalkEventType.PAUSED,
                ),
                WalkEvent(
                    walkId = 0L,
                    timestamp = pause.endDate.toEpochMilli(),
                    eventType = WalkEventType.RESUMED,
                ),
            )
        }
        val workoutEvents = pilgrim.workoutEvents.map { event ->
            WalkEvent(
                walkId = 0L,
                timestamp = event.timestamp.toEpochMilli(),
                eventType = walkEventTypeFromWire(event.type),
            )
        }
        val walkEvents = (pauseEvents + workoutEvents + sittingEvents).sortedBy { it.timestamp }
        val walkPhotos = PilgrimPackagePhotoConverter.importPhotos(exported = pilgrim.photos)

        return PendingImport(
            walk = walk,
            routeSamples = routeSamples,
            walkEvents = walkEvents,
            activityIntervals = activityIntervals,
            waypoints = waypoints,
            voiceRecordings = voiceRecordings,
            walkPhotos = walkPhotos,
        )
    }

    private fun decomposeRoute(
        collection: GeoJsonFeatureCollection,
        walkStart: Instant,
    ): Pair<List<RouteDataSample>, List<Waypoint>> {
        val routeSamples = mutableListOf<RouteDataSample>()
        val waypoints = mutableListOf<Waypoint>()

        for (feature in collection.features) {
            when (feature.geometry.type) {
                "LineString" -> {
                    val coords = feature.geometry.coordinates as? GeoJsonCoordinates.LineString
                        ?: continue
                    val timestamps = feature.properties.timestamps ?: emptyList()
                    val speeds = feature.properties.speeds ?: emptyList()
                    val directions = feature.properties.directions ?: emptyList()
                    val hAccuracies = feature.properties.horizontalAccuracies ?: emptyList()
                    val vAccuracies = feature.properties.verticalAccuracies ?: emptyList()

                    for ((index, coord) in coords.coords.withIndex()) {
                        val lng = coord.getOrElse(0) { 0.0 }
                        val lat = coord.getOrElse(1) { 0.0 }
                        val alt = coord.getOrNull(2)
                        val ts = timestamps.getOrNull(index)?.toEpochMilli() ?: walkStart.toEpochMilli()
                        routeSamples += RouteDataSample(
                            walkId = 0L,
                            timestamp = ts,
                            latitude = lat,
                            longitude = lng,
                            altitudeMeters = alt,
                            horizontalAccuracyMeters = hAccuracies.getOrNull(index)?.toFloat(),
                            verticalAccuracyMeters = vAccuracies.getOrNull(index)?.toFloat(),
                            speedMetersPerSecond = speeds.getOrNull(index)?.toFloat(),
                            directionDegrees = directions.getOrNull(index)?.toFloat(),
                        )
                    }
                }
                "Point" -> {
                    if (feature.properties.markerType != "waypoint") continue
                    val coords = feature.geometry.coordinates as? GeoJsonCoordinates.Point
                        ?: continue
                    val lng = coords.coords.getOrElse(0) { 0.0 }
                    val lat = coords.coords.getOrElse(1) { 0.0 }
                    val ts = feature.properties.timestamp?.toEpochMilli() ?: walkStart.toEpochMilli()
                    waypoints += Waypoint(
                        walkId = 0L,
                        timestamp = ts,
                        latitude = lat,
                        longitude = lng,
                        label = feature.properties.label,
                        icon = feature.properties.icon,
                    )
                }
            }
        }
        return routeSamples to waypoints
    }

    private fun computePauses(events: List<WalkEvent>, walkEnd: Instant): List<PilgrimPause> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedBy { it.timestamp }
        val pauses = mutableListOf<PilgrimPause>()
        var pendingPauseAt: Long? = null
        for (event in sorted) {
            when (event.eventType) {
                WalkEventType.PAUSED -> {
                    if (pendingPauseAt != null) {
                        Log.w(TAG, "Consecutive PAUSED events at ${event.timestamp}; ignoring duplicate")
                    } else {
                        pendingPauseAt = event.timestamp
                    }
                }
                WalkEventType.RESUMED -> {
                    val pausedAt = pendingPauseAt
                    if (pausedAt == null) {
                        Log.w(TAG, "RESUMED event with no pending PAUSED at ${event.timestamp}; ignoring")
                    } else {
                        pauses += PilgrimPause(
                            startDate = Instant.ofEpochMilli(pausedAt),
                            endDate = Instant.ofEpochMilli(event.timestamp),
                            type = "manual",
                        )
                        pendingPauseAt = null
                    }
                }
                else -> { /* not a pause/resume — ignore */ }
            }
        }
        pendingPauseAt?.let { pausedAt ->
            pauses += PilgrimPause(
                startDate = Instant.ofEpochMilli(pausedAt),
                endDate = walkEnd,
                type = "manual",
            )
        }
        return pauses
    }

    private fun ActivityInterval.toPilgrimActivity(): PilgrimActivity {
        val type = when (activityType) {
            ActivityType.MEDITATING -> MEDITATION_ACTIVITY
            ActivityType.TALKING -> "unknown"
            ActivityType.WALKING -> "unknown"
        }
        return PilgrimActivity(
            type = type,
            startDate = Instant.ofEpochMilli(startTimestamp),
            endDate = Instant.ofEpochMilli(endTimestamp),
        )
    }

    /**
     * Wire identifiers must stay byte-for-byte with iOS
     * `workoutEventTypeString` (`PilgrimPackageConverter.swift:493-504@7c200bf`)
     * or cross-platform imports lose seek-ness and honor-ness. Android
     * lifecycle events return null: PAUSED/RESUMED already export as
     * `pauses`, MEDITATION_* as `activities`, and WAYPOINT_MARKED's
     * waypoint rides in the route GeoJSON — a second representation
     * under `workoutEvents` would double-count on import.
     */
    private fun WalkEvent.toPilgrimWorkoutEvent(): PilgrimWorkoutEvent? {
        val wireType = when (eventType) {
            WalkEventType.SEEK_MODE -> "seekMode"
            WalkEventType.SEEK_ARRIVAL -> "seekArrival"
            WalkEventType.HONOR_MODE -> "honorMode"
            WalkEventType.HONOR_ARRIVAL -> "honorArrival"
            WalkEventType.UNKNOWN -> "unknown"
            WalkEventType.PAUSED,
            WalkEventType.RESUMED,
            WalkEventType.MEDITATION_START,
            WalkEventType.MEDITATION_END,
            WalkEventType.WAYPOINT_MARKED,
            -> null
        } ?: return null
        return PilgrimWorkoutEvent(
            timestamp = Instant.ofEpochMilli(timestamp),
            type = wireType,
        )
    }

    /**
     * iOS `walkEventType(from:)` (`PilgrimPackageConverter.swift:506-517@7c200bf`):
     * unrecognized identifiers fall back to the unknown sentinel and the
     * event is kept, never dropped.
     */
    private fun walkEventTypeFromWire(type: String): WalkEventType = when (type) {
        "seekMode" -> WalkEventType.SEEK_MODE
        "seekArrival" -> WalkEventType.SEEK_ARRIVAL
        "honorMode" -> WalkEventType.HONOR_MODE
        "honorArrival" -> WalkEventType.HONOR_ARRIVAL
        else -> WalkEventType.UNKNOWN
    }

    private fun VoiceRecording.toPilgrimVoiceRecording(): PilgrimVoiceRecording =
        PilgrimVoiceRecording(
            startDate = Instant.ofEpochMilli(startTimestamp),
            endDate = Instant.ofEpochMilli(endTimestamp),
            duration = durationMillis / 1000.0,
            transcription = transcription,
            wordsPerMinute = wordsPerMinute,
            isEnhanced = isEnhanced,
        )

    private const val TAG = "PilgrimPackageConverter"

    /** iOS `PilgrimActivity.type` for a sitting (`PilgrimPackageConverter.swift:58-64@7c200bf`). */
    private const val MEDITATION_ACTIVITY = "meditation"
}
