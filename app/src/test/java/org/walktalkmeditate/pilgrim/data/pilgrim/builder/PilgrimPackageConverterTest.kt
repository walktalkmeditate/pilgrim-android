// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.pilgrim.builder

import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.data.entity.ActivityInterval
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.SealNumbers
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonCoordinates
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.walk.WalkDistanceCalculator
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.data.walk.deriveActivityIntervals
import org.walktalkmeditate.pilgrim.domain.ActivityType
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.domain.honor.HonorPersistence
import org.walktalkmeditate.pilgrim.domain.seek.SeekPersistence

class PilgrimPackageConverterTest {

    @Test
    fun `convert builds PilgrimWalk with computed stats`() {
        val walkUuid = UUID.randomUUID().toString()
        val bundle = WalkExportBundle(
            walk = Walk(id = 1, uuid = walkUuid, startTimestamp = 1_000, endTimestamp = 1_000_000, intention = "calm"),
            routeSamples = listOf(
                sample(walkId = 1, timestamp = 1_000, lat = 0.0, lng = 0.0),
                sample(walkId = 1, timestamp = 60_000, lat = 0.001, lng = 0.0),
            ),
            altitudeSamples = listOf(
                AltitudeSample(walkId = 1, timestamp = 1_000, altitudeMeters = 100.0),
                AltitudeSample(walkId = 1, timestamp = 60_000, altitudeMeters = 110.0),
            ),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 100_000, eventType = WalkEventType.MEDITATION_START),
                WalkEvent(walkId = 1, timestamp = 700_000, eventType = WalkEventType.MEDITATION_END),
            ),
            activityIntervals = listOf(
                ActivityInterval(walkId = 1, startTimestamp = 700_000, endTimestamp = 800_000, activityType = ActivityType.TALKING),
            ),
            waypoints = emptyList(),
            voiceRecordings = emptyList(),
            walkPhotos = emptyList(),
        )
        val result = PilgrimPackageConverter.convert(bundle, includePhotos = false)
        val walk = result.walk
        assertEquals(walkUuid, walk.id)
        assertEquals("walking", walk.type)
        assertEquals(Instant.ofEpochMilli(1_000), walk.startDate)
        assertEquals(Instant.ofEpochMilli(1_000_000), walk.endDate)
        assertTrue("distance ${walk.stats.distance}", kotlin.math.abs(walk.stats.distance - 111.0) < 5.0)
        assertEquals(10.0, walk.stats.ascent, 0.001)
        assertEquals(0.0, walk.stats.descent, 0.001)
        assertEquals(600.0, walk.stats.meditateDuration, 0.001)
        assertEquals(0.0, walk.stats.talkDuration, 0.001)
        assertEquals("calm", walk.intention)
        assertNull(walk.photos)
        assertNull(walk.weather)
        assertNull(walk.reflection)
        assertEquals(0, walk.heartRates.size)
        assertEquals(0, walk.workoutEvents.size)
        assertTrue(walk.finishedRecording)
    }

    @Test
    fun `convert with no end timestamp treats as zero-duration walk`() {
        val walkUuid = UUID.randomUUID().toString()
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = walkUuid, startTimestamp = 1_000, endTimestamp = null),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(walk.startDate, walk.endDate)
        assertEquals(0.0, walk.stats.activeDuration, 0.001)
    }

    @Test
    fun `pause pairing closes dangling pause at walk end`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 100_000),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 50_000, eventType = WalkEventType.PAUSED),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(1, walk.pauses.size)
        assertEquals(Instant.ofEpochMilli(50_000), walk.pauses[0].startDate)
        assertEquals(Instant.ofEpochMilli(100_000), walk.pauses[0].endDate)
        assertEquals("manual", walk.pauses[0].type)
        assertEquals(50.0, walk.stats.pauseDuration, 0.001)
        assertEquals(49.0, walk.stats.activeDuration, 0.001)
    }

    @Test
    fun `a pause that began after the walk's end is left out`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 40_000),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 20_000, eventType = WalkEventType.PAUSED),
                WalkEvent(walkId = 1, timestamp = 30_000, eventType = WalkEventType.RESUMED),
                WalkEvent(walkId = 1, timestamp = 50_000, eventType = WalkEventType.PAUSED),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(listOf(Instant.ofEpochMilli(20_000) to Instant.ofEpochMilli(30_000)), walk.pauses.map { it.startDate to it.endDate })
        assertEquals(10.0, walk.stats.pauseDuration, 0.001)
    }

    @Test
    fun `pause pairing pairs each PAUSED with next RESUMED`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 100_000),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 20_000, eventType = WalkEventType.PAUSED),
                WalkEvent(walkId = 1, timestamp = 30_000, eventType = WalkEventType.RESUMED),
                WalkEvent(walkId = 1, timestamp = 60_000, eventType = WalkEventType.PAUSED),
                WalkEvent(walkId = 1, timestamp = 70_000, eventType = WalkEventType.RESUMED),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(2, walk.pauses.size)
        assertEquals(20.0, walk.stats.pauseDuration, 0.001)
    }

    @Test
    fun `route GeoJSON has LineString and waypoint Points`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 60_000),
            routeSamples = listOf(
                sample(walkId = 1, timestamp = 1_000, lat = 47.6, lng = -122.3),
                sample(walkId = 1, timestamp = 30_000, lat = 47.7, lng = -122.4),
            ),
            waypoints = listOf(
                Waypoint(walkId = 1, timestamp = 15_000, latitude = 47.65, longitude = -122.35, label = "Bridge", icon = "bridge"),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        val features = walk.route.features
        assertEquals(2, features.size)
        assertEquals("LineString", features[0].geometry.type)
        assertTrue(features[0].geometry.coordinates is GeoJsonCoordinates.LineString)
        assertEquals("Point", features[1].geometry.type)
        assertEquals("waypoint", features[1].properties.markerType)
        assertEquals("Bridge", features[1].properties.label)
    }

    @Test
    fun `voice recording duration converts millis to seconds`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 100_000),
            voiceRecordings = listOf(
                VoiceRecording(
                    walkId = 1,
                    startTimestamp = 5_000,
                    endTimestamp = 65_000,
                    durationMillis = 60_000,
                    fileRelativePath = "walks/1/rec.wav",
                    transcription = "hello",
                    wordsPerMinute = 120.5,
                ),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(1, walk.voiceRecordings.size)
        assertEquals(60.0, walk.voiceRecordings[0].duration, 0.001)
        assertEquals("hello", walk.voiceRecordings[0].transcription)
        assertEquals(120.5, walk.voiceRecordings[0].wordsPerMinute!!, 0.001)
    }

    @Test
    fun `talking activity maps to unknown wire type`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 100_000),
            activityIntervals = listOf(
                ActivityInterval(walkId = 1, startTimestamp = 10_000, endTimestamp = 70_000, activityType = ActivityType.TALKING),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(1, walk.activities.size)
        assertEquals("unknown", walk.activities[0].type)
    }

    @Test
    fun `talkDuration is the recordings' time, never more than the walk's active time`() {
        fun talk(vararg durations: Long): Double {
            val bundle = emptyBundle().copy(voiceRecordings = durations.map { recording(it) })
            return PilgrimPackageConverter.convert(bundle, includePhotos = false).walk.stats.talkDuration
        }
        assertEquals(30.5, talk(10_250, 20_250), 0.0)
        assertEquals(99.0, talk(80_000, 80_000), 0.0)
    }

    @Test
    fun `an iPhone walk keeps its seal numbers to the last digit, in and out again`() {
        val numbers = SealNumbers(distance = 5_432.123456789, active = 98.7654321, meditate = 12.3456789, talk = 7.0000001)
        val fromIphone = synthesizePilgrimWalk().let {
            it.copy(
                stats = it.stats.copy(
                    distance = numbers.distance, activeDuration = numbers.active,
                    meditateDuration = numbers.meditate, talkDuration = numbers.talk,
                ),
            )
        }
        assertEquals(numbers, PilgrimPackageConverter.convertToImport(fromIphone).walk.sealNumbers)

        val again = roundTrip(fromIphone).stats
        assertEquals(
            numbers,
            SealNumbers(again.distance, again.activeDuration, again.meditateDuration, again.talkDuration),
        )
    }

    @Test
    fun `an older Android file, which wrote no talking time, leaves the seal to the rows`() {
        val walk = synthesizePilgrimWalk(
            voiceRecordings = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimVoiceRecording(
                    startDate = Instant.ofEpochMilli(10_000), endDate = Instant.ofEpochMilli(20_000),
                    duration = 10.0, isEnhanced = false,
                ),
            ),
        )
        assertNull(PilgrimPackageConverter.convertToImport(walk).walk.sealNumbers)
    }

    @Test
    fun `a walk with a number no walk can have stores no seal numbers`() {
        val walk = synthesizePilgrimWalk()
        for (wrong in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val broken = walk.copy(stats = walk.stats.copy(distance = wrong))
            assertNull("$wrong", PilgrimPackageConverter.convertToImport(broken).walk.sealNumbers)
        }
    }

    @Test
    fun `a walk recorded here has the same seal numbers after a backup and restore`() {
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = "w", startTimestamp = 1_700_000_000_123, endTimestamp = 1_700_003_600_457),
            routeSamples = listOf(
                sample(1, 1_700_000_000_123, 0.0, 0.0), sample(1, 1_700_000_900_000, 0.0123456789, 0.0),
            ),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 1_700_000_100_001, eventType = WalkEventType.PAUSED),
                WalkEvent(walkId = 1, timestamp = 1_700_000_200_334, eventType = WalkEventType.RESUMED),
            ),
            voiceRecordings = listOf(recording(10_667)),
        )
        val wire = pilgrimJson.encodeToString(PilgrimPackageConverter.convert(bundle, includePhotos = false).walk)
        val restored = PilgrimPackageConverter.convertToImport(pilgrimJson.decodeFromString(wire)).walk

        assertEquals(1_700_000_000_123, restored.startTimestamp)
        assertEquals(1_700_003_600_457, restored.endTimestamp)
        assertEquals(
            WalkMetricsMath.sealNumbers(
                bundle.walk, bundle.walkEvents,
                distanceMeters = WalkDistanceCalculator.computeDistanceMeters(bundle.routeSamples, bundle.walkEvents), talkMillis = 10_667,
            ),
            restored.sealNumbers,
        )
    }

    @Test
    fun `buildManifest emits metric units and empty arrays`() {
        val manifest = PilgrimPackageConverter.buildManifest(
            appVersion = "0.1.0",
            walkCount = 5,
            distanceUnits = UnitSystem.Metric,
            celestialAwareness = true,
            zodiacSystem = "tropical",
            beginWithIntention = false,
            exportInstant = Instant.ofEpochSecond(1_700_000_000),
        )
        assertEquals("1.0", manifest.schemaVersion)
        assertEquals("0.1.0", manifest.appVersion)
        assertEquals(5, manifest.walkCount)
        assertEquals("km", manifest.preferences.distanceUnit)
        assertEquals("m", manifest.preferences.altitudeUnit)
        assertEquals("km/h", manifest.preferences.speedUnit)
        assertEquals("kcal", manifest.preferences.energyUnit)
        assertTrue(manifest.preferences.celestialAwareness)
        assertEquals("tropical", manifest.preferences.zodiacSystem)
        assertTrue(manifest.customPromptStyles.isEmpty())
        assertTrue(manifest.intentions.isEmpty())
        assertTrue(manifest.events.isEmpty())
    }

    @Test
    fun `buildManifest emits imperial units when chosen`() {
        val manifest = PilgrimPackageConverter.buildManifest(
            appVersion = "0.1.0",
            walkCount = 0,
            distanceUnits = UnitSystem.Imperial,
            celestialAwareness = false,
            zodiacSystem = "sidereal",
            beginWithIntention = true,
        )
        assertEquals("mi", manifest.preferences.distanceUnit)
        assertEquals("ft", manifest.preferences.altitudeUnit)
        assertEquals("mph", manifest.preferences.speedUnit)
        assertEquals("kcal", manifest.preferences.energyUnit)
    }

    @Test
    fun `convertToImport restores Walk metadata + uuid`() {
        val pilgrimUuid = UUID.randomUUID().toString()
        val pilgrimWalk = synthesizePilgrimWalk(uuid = pilgrimUuid)
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(pilgrimUuid, pending.walk.uuid)
        assertEquals(0L, pending.walk.id)
        assertEquals(pilgrimWalk.startDate.toEpochMilli(), pending.walk.startTimestamp)
        assertEquals(pilgrimWalk.endDate.toEpochMilli(), pending.walk.endTimestamp)
        assertEquals(pilgrimWalk.intention, pending.walk.intention)
    }

    @Test
    fun `convertToImport reconstructs route samples from LineString feature`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            routeFeatures = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonFeature(
                    geometry = org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonGeometry(
                        type = "LineString",
                        coordinates = GeoJsonCoordinates.LineString(
                            listOf(
                                listOf(-122.3, 47.6, 50.0),
                                listOf(-122.4, 47.7, 55.0),
                            ),
                        ),
                    ),
                    properties = org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonProperties(
                        timestamps = listOf(Instant.ofEpochMilli(1_000), Instant.ofEpochMilli(2_000)),
                        speeds = listOf(1.5, 2.0),
                    ),
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(2, pending.routeSamples.size)
        assertEquals(-122.3, pending.routeSamples[0].longitude, 0.001)
        assertEquals(47.6, pending.routeSamples[0].latitude, 0.001)
        assertEquals(50.0, pending.routeSamples[0].altitudeMeters!!, 0.001)
        assertEquals(1_000L, pending.routeSamples[0].timestamp)
        assertEquals(1.5f, pending.routeSamples[0].speedMetersPerSecond!!, 0.001f)
    }

    @Test
    fun `convertToImport extracts waypoints from Point features`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            routeFeatures = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonFeature(
                    geometry = org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonGeometry(
                        type = "Point",
                        coordinates = GeoJsonCoordinates.Point(listOf(-122.35, 47.65)),
                    ),
                    properties = org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonProperties(
                        markerType = "waypoint",
                        label = "Bridge",
                        icon = "bridge",
                        timestamp = Instant.ofEpochMilli(15_000),
                    ),
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(1, pending.waypoints.size)
        assertEquals("Bridge", pending.waypoints[0].label)
        assertEquals(15_000L, pending.waypoints[0].timestamp)
    }

    @Test
    fun `convertToImport restores pauses as PAUSED+RESUMED event pairs`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            pauses = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPause(
                    startDate = Instant.ofEpochMilli(20_000),
                    endDate = Instant.ofEpochMilli(30_000),
                    type = "manual",
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(2, pending.walkEvents.size)
        assertEquals(WalkEventType.PAUSED, pending.walkEvents[0].eventType)
        assertEquals(20_000L, pending.walkEvents[0].timestamp)
        assertEquals(WalkEventType.RESUMED, pending.walkEvents[1].eventType)
        assertEquals(30_000L, pending.walkEvents[1].timestamp)
    }

    @Test
    fun `convertToImport voice recording duration converts seconds to millis`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            voiceRecordings = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimVoiceRecording(
                    startDate = Instant.ofEpochMilli(5_000),
                    endDate = Instant.ofEpochMilli(65_000),
                    duration = 60.0,
                    transcription = "hello",
                    wordsPerMinute = 120.0,
                    isEnhanced = false,
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(1, pending.voiceRecordings.size)
        assertEquals(60_000L, pending.voiceRecordings[0].durationMillis)
        assertEquals("hello", pending.voiceRecordings[0].transcription)
        assertEquals("", pending.voiceRecordings[0].fileRelativePath)
    }

    // iOS saves a walk recovered after a crash with finishedRecording false. A walk with no end is the live one here.
    @Test
    fun `an imported walk is over, finished on the iPhone or not`() {
        for (finished in listOf(true, false)) {
            val pilgrimWalk = synthesizePilgrimWalk(uuid = UUID.randomUUID().toString()).copy(finishedRecording = finished)
            val walk = PilgrimPackageConverter.convertToImport(pilgrimWalk).walk
            assertEquals(pilgrimWalk.endDate.toEpochMilli(), walk.endTimestamp)
            assertNotNull(walk.sealNumbers)
        }
    }

    @Test
    fun `export distance cache hit equals live compute`() {
        // Same clean walk — cache populated vs cleared. Meditation
        // also asserted invariant across both reads.
        val baseWalk = Walk(
            id = 1,
            uuid = UUID.randomUUID().toString(),
            startTimestamp = 0L,
            endTimestamp = 30 * 60_000L,
        )
        // Three samples ~111m apart at equator → ~222m of route.
        val routeSamples = listOf(
            sample(walkId = 1, timestamp = 0L, lat = 0.0, lng = 0.0),
            sample(walkId = 1, timestamp = 60_000L, lat = 0.0, lng = 0.001),
            sample(walkId = 1, timestamp = 120_000L, lat = 0.0, lng = 0.002),
        )
        val sittingEvents = listOf(
            WalkEvent(walkId = 1, timestamp = 60_000L, eventType = WalkEventType.MEDITATION_START),
            WalkEvent(walkId = 1, timestamp = 360_000L, eventType = WalkEventType.MEDITATION_END),
        )
        val liveDistance = WalkDistanceCalculator.computeDistanceMeters(routeSamples, sittingEvents)

        val cachedBundle = WalkExportBundle(
            walk = baseWalk.copy(distanceMeters = liveDistance, meditationSeconds = 300L),
            routeSamples = routeSamples,
            altitudeSamples = emptyList(),
            walkEvents = sittingEvents,
            activityIntervals = emptyList(),
            waypoints = emptyList(),
            voiceRecordings = emptyList(),
            walkPhotos = emptyList(),
        )
        val liveBundle = cachedBundle.copy(
            walk = baseWalk.copy(distanceMeters = null, meditationSeconds = null),
        )

        val cachedExport = PilgrimPackageConverter.convert(cachedBundle, includePhotos = false).walk
        val liveExport = PilgrimPackageConverter.convert(liveBundle, includePhotos = false).walk

        assertEquals(cachedExport.stats.distance, liveExport.stats.distance, 0.0001)
        assertEquals(
            cachedExport.stats.meditateDuration,
            liveExport.stats.meditateDuration,
            0.0001,
        )
    }

    @Test
    fun `export corrupt meditation clamped regardless of cache state`() {
        // 30-min walk with a 12-min pause via PAUSED/RESUMED → activeDuration = 18min = 1080s.
        // Corrupt 50-min sitting. Both paths must clamp to 1080s.
        val walk = Walk(
            id = 1,
            uuid = UUID.randomUUID().toString(),
            startTimestamp = 0L,
            endTimestamp = 30 * 60_000L,
        )
        val events = listOf(
            WalkEvent(walkId = 1, timestamp = 0L, eventType = WalkEventType.MEDITATION_START),
            WalkEvent(walkId = 1, timestamp = 5 * 60_000L, eventType = WalkEventType.PAUSED),
            WalkEvent(walkId = 1, timestamp = 17 * 60_000L, eventType = WalkEventType.RESUMED),
            WalkEvent(walkId = 1, timestamp = 50 * 60_000L, eventType = WalkEventType.MEDITATION_END),
        )
        val baseBundle = WalkExportBundle(
            walk = walk,
            routeSamples = emptyList(),
            altitudeSamples = emptyList(),
            walkEvents = events,
            activityIntervals = emptyList(),
            waypoints = emptyList(),
            voiceRecordings = emptyList(),
            walkPhotos = emptyList(),
        )

        val clearedExport = PilgrimPackageConverter.convert(
            baseBundle.copy(walk = walk.copy(meditationSeconds = null)),
            includePhotos = false,
        ).walk
        val cachedExport = PilgrimPackageConverter.convert(
            baseBundle.copy(walk = walk.copy(meditationSeconds = 1080L)),
            includePhotos = false,
        ).walk

        assertEquals(1080.0, clearedExport.stats.meditateDuration, 0.001)
        assertEquals(1080.0, cachedExport.stats.meditateDuration, 0.001)
    }

    @Test
    fun `convert emits weather when walk has it`() {
        val walk = Walk(
            id = 1,
            uuid = UUID.randomUUID().toString(),
            startTimestamp = 1_000,
            endTimestamp = 100_000,
            weatherCondition = "rain",
            weatherTemperature = 12.5,
            weatherHumidity = 88.0,
            weatherWindSpeed = 4.2,
        )
        val bundle = emptyBundle().copy(walk = walk)
        val exported = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        val weather = exported.weather
        assertTrue("expected non-null weather", weather != null)
        assertEquals("rain", weather!!.condition)
        assertEquals(12.5, weather.temperature, 0.0001)
        assertEquals(88.0, weather.humidity!!, 0.0001)
        assertEquals(4.2, weather.windSpeed!!, 0.0001)
    }

    @Test
    fun `convert omits weather when columns are null`() {
        val bundle = emptyBundle()
        val exported = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertNull(exported.weather)
    }

    @Test
    fun `convert omits weather when only condition is set without temperature`() {
        // Defensive — PilgrimWeather requires both fields, partial
        // captures should round-trip through Walk's nullable cols
        // but never fabricate a half-populated weather payload.
        val walk = Walk(
            id = 1,
            uuid = UUID.randomUUID().toString(),
            startTimestamp = 1_000,
            endTimestamp = 100_000,
            weatherCondition = "rain",
            weatherTemperature = null,
        )
        val bundle = emptyBundle().copy(walk = walk)
        val exported = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertNull(exported.weather)
    }

    @Test
    fun `convertToImport propagates weather to walk`() {
        val pilgrimWalk = synthesizePilgrimWalk().copy(
            weather = org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWeather(
                condition = "snow",
                temperature = -3.4,
                humidity = 92.0,
                windSpeed = 6.1,
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals("snow", pending.walk.weatherCondition)
        assertEquals(-3.4, pending.walk.weatherTemperature!!, 0.0001)
        assertEquals(92.0, pending.walk.weatherHumidity!!, 0.0001)
        assertEquals(6.1, pending.walk.weatherWindSpeed!!, 0.0001)
    }

    @Test
    fun `convertToImport handles absent weather`() {
        val pilgrimWalk = synthesizePilgrimWalk()
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertNull(pending.walk.weatherCondition)
        assertNull(pending.walk.weatherTemperature)
        assertNull(pending.walk.weatherHumidity)
        assertNull(pending.walk.weatherWindSpeed)
    }

    @Test
    fun `convert then convertToImport round-trips weather lossless`() {
        val originalWalk = Walk(
            id = 1,
            uuid = UUID.randomUUID().toString(),
            startTimestamp = 1_000,
            endTimestamp = 100_000,
            weatherCondition = "clear",
            weatherTemperature = 21.0,
            weatherHumidity = 55.5,
            weatherWindSpeed = 2.7,
        )
        val bundle = emptyBundle().copy(walk = originalWalk)
        val exported = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        val pending = PilgrimPackageConverter.convertToImport(exported)
        assertEquals(originalWalk.weatherCondition, pending.walk.weatherCondition)
        assertEquals(originalWalk.weatherTemperature!!, pending.walk.weatherTemperature!!, 0.0001)
        assertEquals(originalWalk.weatherHumidity!!, pending.walk.weatherHumidity!!, 0.0001)
        assertEquals(originalWalk.weatherWindSpeed!!, pending.walk.weatherWindSpeed!!, 0.0001)
    }

    @Test
    fun `convertToImport turns a meditation activity into a START and END event pair`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            activities = listOf(activity("meditation", 10_000, 70_000)),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertTrue("a sitting is never stored as a MEDITATING row", pending.activityIntervals.isEmpty())
        assertEquals(
            listOf(WalkEventType.MEDITATION_START to 10_000L, WalkEventType.MEDITATION_END to 70_000L),
            pending.walkEvents.map { it.eventType to it.timestamp },
        )
    }

    @Test
    fun `convertToImport keeps every other activity as a WALKING row`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            activities = listOf(
                activity("unknown", 5_000, 9_000),
                activity("meditation", 10_000, 70_000),
                activity("someFutureType", 80_000, 90_000),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(
            listOf(
                Triple(ActivityType.WALKING, 5_000L, 9_000L),
                Triple(ActivityType.WALKING, 80_000L, 90_000L),
            ),
            pending.activityIntervals.map { Triple(it.activityType, it.startTimestamp, it.endTimestamp) },
        )
        assertEquals(2, pending.walkEvents.size)
    }

    @Test
    fun `convertToImport drops a meditation activity that does not end after it starts`() {
        // It contributes nothing, and a lone START would read as a sitting
        // left open until the walk's end.
        val pilgrimWalk = synthesizePilgrimWalk(
            activities = listOf(activity("meditation", 20_000, 20_000), activity("meditation", 40_000, 30_000)),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertTrue(pending.walkEvents.isEmpty())
        assertTrue(pending.activityIntervals.isEmpty())
    }

    @Test
    fun `convertToImport leaves the meditation cache for the backfill to recompute`() {
        // iOS stores stats.meditateDuration verbatim; Android recomputes it
        // from the sitting events so every surface reads one source.
        val pilgrimWalk = synthesizePilgrimWalk(activities = listOf(activity("meditation", 10_000, 70_000)))
            .let { it.copy(stats = it.stats.copy(meditateDuration = 999.0)) }
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertNull(pending.walk.meditationSeconds)
    }

    @Test
    fun `a package without activities imports no sittings and no invented events`() {
        // Android 1.5.0 and earlier exported `activities: []` for native
        // walks (#223), with only pauses and seek events.
        val pilgrimWalk = synthesizePilgrimWalk(
            pauses = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPause(
                    startDate = Instant.ofEpochMilli(20_000),
                    endDate = Instant.ofEpochMilli(30_000),
                    type = "manual",
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(listOf(WalkEventType.PAUSED, WalkEventType.RESUMED), pending.walkEvents.map { it.eventType })
        assertTrue(pending.activityIntervals.isEmpty())
        assertTrue(deriveActivityIntervals(pending.walkEvents, walkId = 0L, closeAt = 100_000L).isEmpty())
    }

    // MARK: - #223: sittings export from walk_events

    @Test
    fun `a native walk's sitting exports in activities and in the meditation total`() {
        // Before #223 both were empty: export read the activity_intervals
        // table, which native walks never write.
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 0, endTimestamp = 600_000),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 60_000, eventType = WalkEventType.MEDITATION_START),
                WalkEvent(walkId = 1, timestamp = 360_000, eventType = WalkEventType.MEDITATION_END),
                WalkEvent(walkId = 1, timestamp = 500_000, eventType = WalkEventType.MEDITATION_START),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(
            listOf(
                Triple("meditation", 60_000L, 360_000L),
                Triple("meditation", 500_000L, 600_000L),
            ),
            walk.activities.map { Triple(it.type, it.startDate.toEpochMilli(), it.endDate.toEpochMilli()) },
        )
        assertEquals(400.0, walk.stats.meditateDuration, 0.0)
    }

    @Test
    fun `MEDITATING rows left in activity_intervals never export a second copy`() {
        val bundle = emptyBundle().copy(
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 10_000, eventType = WalkEventType.MEDITATION_START),
                WalkEvent(walkId = 1, timestamp = 40_000, eventType = WalkEventType.MEDITATION_END),
            ),
            activityIntervals = listOf(
                ActivityInterval(walkId = 1, startTimestamp = 10_000, endTimestamp = 40_000, activityType = ActivityType.MEDITATING),
                ActivityInterval(walkId = 1, startTimestamp = 50_000, endTimestamp = 60_000, activityType = ActivityType.WALKING),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(listOf("meditation", "unknown"), walk.activities.map { it.type })
        assertEquals(30.0, walk.stats.meditateDuration, 0.0)
    }

    @Test
    fun `an iOS walk's activities round-trip through import and export unchanged`() {
        val iosActivities = listOf(
            activity("unknown", 2_000, 9_000),
            activity("meditation", 10_000, 40_000),
            activity("unknown", 45_000, 50_000),
            activity("meditation", 60_000, 90_000),
        )
        val exported = roundTrip(synthesizePilgrimWalk(activities = iosActivities, meditateDuration = 60.0))
        assertEquals(iosActivities, exported.activities)
        assertEquals(60.0, exported.stats.meditateDuration, 0.0)
    }

    @Test
    fun `overlapping imported sittings merge into one on the round trip`() {
        // iOS sums overlaps before its clamp; Android's single source
        // counts their union (a recorded gate row, not a defect). The
        // total goes back out as the iPhone wrote it, for the seal's sake.
        val exported = roundTrip(
            synthesizePilgrimWalk(
                activities = listOf(activity("meditation", 10_000, 40_000), activity("meditation", 30_000, 60_000)),
                meditateDuration = 60.0,
            ),
        )
        assertEquals(listOf(activity("meditation", 10_000, 60_000)), exported.activities)
        assertEquals(60.0, exported.stats.meditateDuration, 0.0)
    }

    // MARK: - Seek persistence vocabulary (U4, iOS SeekPersistenceTests.swift@c1745e8)

    @Test
    fun `seek events export with iOS wire identifiers verbatim`() {
        val bundle = emptyBundle().copy(
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 1_000, eventType = WalkEventType.SEEK_MODE),
                WalkEvent(walkId = 1, timestamp = 600_000, eventType = WalkEventType.SEEK_ARRIVAL),
                WalkEvent(walkId = 1, timestamp = 900_000, eventType = WalkEventType.SEEK_ARRIVAL),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(listOf("seekMode", "seekArrival", "seekArrival"), walk.workoutEvents.map { it.type })
        assertEquals(Instant.ofEpochMilli(1_000), walk.workoutEvents[0].timestamp)
    }

    @Test
    fun `UNKNOWN event exports as unknown wire identifier like iOS`() {
        val bundle = emptyBundle().copy(
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 5_000, eventType = WalkEventType.UNKNOWN),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(listOf("unknown"), walk.workoutEvents.map { it.type })
    }

    @Test
    fun `wander lifecycle events stay out of workoutEvents`() {
        // PAUSED/RESUMED already export as pauses, MEDITATION_* as
        // activities, WAYPOINT_MARKED's waypoint as a GeoJSON Point —
        // a second representation would double-count on import.
        val bundle = emptyBundle().copy(
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 10_000, eventType = WalkEventType.PAUSED),
                WalkEvent(walkId = 1, timestamp = 20_000, eventType = WalkEventType.RESUMED),
                WalkEvent(walkId = 1, timestamp = 30_000, eventType = WalkEventType.MEDITATION_START),
                WalkEvent(walkId = 1, timestamp = 40_000, eventType = WalkEventType.MEDITATION_END),
                WalkEvent(walkId = 1, timestamp = 50_000, eventType = WalkEventType.WAYPOINT_MARKED),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertTrue(walk.workoutEvents.isEmpty())
        assertEquals(1, walk.pauses.size)
        assertEquals(listOf("meditation"), walk.activities.map { it.type })
    }

    @Test
    fun `seek walk round-trips events and arrival waypoints through pilgrim JSON`() {
        // Same Json shape as PilgrimJsonModule.providePilgrimJson —
        // the converter test stays Hilt-free.
        val json = kotlinx.serialization.json.Json {
            prettyPrint = true
            encodeDefaults = false
            explicitNulls = false
            ignoreUnknownKeys = true
        }
        val bundle = emptyBundle().copy(
            walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 3_600_000),
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 1_000, eventType = WalkEventType.SEEK_MODE),
                WalkEvent(walkId = 1, timestamp = 600_000, eventType = WalkEventType.SEEK_ARRIVAL),
                WalkEvent(walkId = 1, timestamp = 1_200_000, eventType = WalkEventType.SEEK_ARRIVAL),
            ),
            waypoints = listOf(
                Waypoint(
                    walkId = 1, timestamp = 600_000, latitude = 48.8584, longitude = 2.2945,
                    label = "First clearing", icon = SeekPersistence.ARRIVAL_WAYPOINT_ICON,
                ),
                Waypoint(
                    walkId = 1, timestamp = 1_200_000, latitude = 48.8600, longitude = 2.2960,
                    label = "Second clearing", icon = SeekPersistence.ARRIVAL_WAYPOINT_ICON,
                ),
            ),
        )
        val exported = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(listOf("seekMode", "seekArrival", "seekArrival"), exported.workoutEvents.map { it.type })

        val decoded = json.decodeFromString(
            org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk.serializer(),
            json.encodeToString(org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk.serializer(), exported),
        )
        val pending = PilgrimPackageConverter.convertToImport(decoded)

        assertEquals(
            listOf(
                WalkEventType.SEEK_MODE to 1_000L,
                WalkEventType.SEEK_ARRIVAL to 600_000L,
                WalkEventType.SEEK_ARRIVAL to 1_200_000L,
            ),
            pending.walkEvents.map { it.eventType to it.timestamp },
        )
        assertEquals(
            listOf(SeekPersistence.ARRIVAL_WAYPOINT_ICON, SeekPersistence.ARRIVAL_WAYPOINT_ICON),
            pending.waypoints.map { it.icon },
        )
        assertEquals(listOf("First clearing", "Second clearing"), pending.waypoints.map { it.label })
        assertEquals(listOf(600_000L, 1_200_000L), pending.waypoints.map { it.timestamp })
        assertEquals(2, pending.waypoints.count { SeekPersistence.isArrivalWaypoint(it.icon) })
    }

    @Test
    fun `unknown workout event identifier imports as UNKNOWN and is kept`() {
        // Mirrors iOS walkEventType(from:) default — unrecognized ids
        // (future vocabulary, legacy lap/marker/segment) fall back to
        // the unknown sentinel, never crash, never drop.
        val pilgrimWalk = synthesizePilgrimWalk(
            workoutEvents = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent(
                    timestamp = Instant.ofEpochMilli(5_000), type = "seekWhisper",
                ),
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent(
                    timestamp = Instant.ofEpochMilli(6_000), type = "lap",
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(
            listOf(WalkEventType.UNKNOWN, WalkEventType.UNKNOWN),
            pending.walkEvents.map { it.eventType },
        )
    }

    @Test
    fun `import interleaves pause and workout events chronologically`() {
        val pilgrimWalk = synthesizePilgrimWalk(
            pauses = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPause(
                    startDate = Instant.ofEpochMilli(20_000),
                    endDate = Instant.ofEpochMilli(30_000),
                    type = "manual",
                ),
            ),
            workoutEvents = listOf(
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent(
                    timestamp = Instant.ofEpochMilli(1_000), type = "seekMode",
                ),
                org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent(
                    timestamp = Instant.ofEpochMilli(25_000), type = "seekArrival",
                ),
            ),
        )
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        assertEquals(
            listOf(
                WalkEventType.SEEK_MODE to 1_000L,
                WalkEventType.PAUSED to 20_000L,
                WalkEventType.SEEK_ARRIVAL to 25_000L,
                WalkEventType.RESUMED to 30_000L,
            ),
            pending.walkEvents.map { it.eventType to it.timestamp },
        )
    }

    // MARK: - Honor persistence vocabulary (iOS HonorPersistence.swift@7c200bf)

    @Test
    fun `honor events export with iOS wire identifiers verbatim`() {
        val bundle = emptyBundle().copy(
            walkEvents = listOf(
                WalkEvent(walkId = 1, timestamp = 1_000, eventType = WalkEventType.HONOR_MODE),
                WalkEvent(walkId = 1, timestamp = 90_000, eventType = WalkEventType.HONOR_ARRIVAL),
            ),
        )
        val walk = PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
        assertEquals(listOf("honorMode", "honorArrival"), walk.workoutEvents.map { it.type })
    }

    @Test
    fun `an iOS 2_0_0 honor walk re-exports honorMode, honorArrival, and the signpost waypoint`() {
        // Covers AE6. Decoded from JSON exactly as an iOS 2.0.0 export
        // writes it, imported, then exported again.
        val iosJson = """
            {
              "schemaVersion": "1.0",
              "id": "6F1C2D3E-0000-4000-8000-000000000001",
              "type": "walking",
              "startDate": 1759140000,
              "endDate": 1759143600,
              "stats": {
                "distance": 4200.5, "activeDuration": 3600, "pauseDuration": 0,
                "ascent": 12, "descent": 10, "talkDuration": 0, "meditateDuration": 0
              },
              "route": {
                "type": "FeatureCollection",
                "features": [
                  {
                    "type": "Feature",
                    "geometry": { "type": "Point", "coordinates": [-8.5446, 42.8805] },
                    "properties": {
                      "markerType": "waypoint",
                      "label": "Walked their way: Camino",
                      "icon": "signpost.right.fill",
                      "timestamp": 1759143500
                    }
                  }
                ]
              },
              "pauses": [],
              "activities": [],
              "voiceRecordings": [],
              "heartRates": [],
              "workoutEvents": [
                { "timestamp": 1759140000, "type": "honorMode" },
                { "timestamp": 1759143500, "type": "honorArrival" }
              ],
              "isRace": false,
              "isUserModified": false,
              "finishedRecording": true
            }
        """.trimIndent()
        val decoded = pilgrimJson.decodeFromString(
            org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk.serializer(),
            iosJson,
        )

        val pending = PilgrimPackageConverter.convertToImport(decoded)
        assertEquals(
            listOf(WalkEventType.HONOR_MODE, WalkEventType.HONOR_ARRIVAL),
            pending.walkEvents.map { it.eventType },
        )
        val exported = roundTrip(decoded)

        assertEquals(decoded.workoutEvents, exported.workoutEvents)
        assertEquals(listOf("honorMode", "honorArrival"), exported.workoutEvents.map { it.type })
        val waypoint = exported.route.features.single { it.geometry.type == "Point" }.properties
        assertEquals(HonorPersistence.ARRIVAL_WAYPOINT_ICON, waypoint.icon)
        assertEquals("Walked their way: Camino", waypoint.label)
        assertEquals(Instant.ofEpochSecond(1_759_143_500), waypoint.timestamp)
    }

    @Test
    fun `an unknown future event name imports as UNKNOWN and re-exports as unknown`() {
        // iOS loses a name it doesn't know the same way
        // (walkEventType(from:) default → .unknown → "unknown").
        val exported = roundTrip(
            synthesizePilgrimWalk(
                workoutEvents = listOf(
                    org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent(
                        timestamp = Instant.ofEpochMilli(5_000), type = "someFutureEvent",
                    ),
                ),
            ),
        )
        assertEquals(listOf("unknown" to Instant.ofEpochMilli(5_000)), exported.workoutEvents.map { it.type to it.timestamp })
    }

    /**
     * Import → Room-shaped rows → export, as a real re-export would see
     * them (ids stamped, events in timestamp order like the DAO returns).
     */
    private fun roundTrip(
        pilgrimWalk: org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk,
    ): org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk {
        val pending = PilgrimPackageConverter.convertToImport(pilgrimWalk)
        val bundle = WalkExportBundle(
            walk = pending.walk.copy(id = 7),
            routeSamples = pending.routeSamples.map { it.copy(walkId = 7) },
            altitudeSamples = emptyList(),
            walkEvents = pending.walkEvents.map { it.copy(walkId = 7) },
            activityIntervals = pending.activityIntervals.map { it.copy(walkId = 7) },
            waypoints = pending.waypoints.map { it.copy(walkId = 7) },
            voiceRecordings = emptyList(),
            walkPhotos = emptyList(),
        )
        return PilgrimPackageConverter.convert(bundle, includePhotos = false).walk
    }

    private fun activity(type: String, startMs: Long, endMs: Long) =
        org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimActivity(
            type = type,
            startDate = Instant.ofEpochMilli(startMs),
            endDate = Instant.ofEpochMilli(endMs),
        )

    // Same Json shape as PilgrimJsonModule.providePilgrimJson.
    private val pilgrimJson = kotlinx.serialization.json.Json {
        prettyPrint = true
        encodeDefaults = false
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    private fun synthesizePilgrimWalk(
        uuid: String = UUID.randomUUID().toString(),
        routeFeatures: List<org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonFeature> = emptyList(),
        pauses: List<org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimPause> = emptyList(),
        voiceRecordings: List<org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimVoiceRecording> = emptyList(),
        activities: List<org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimActivity> = emptyList(),
        workoutEvents: List<org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWorkoutEvent> = emptyList(),
        meditateDuration: Double = 0.0,
    ) = org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk(
        schemaVersion = "1.0",
        id = uuid,
        type = "walking",
        startDate = Instant.ofEpochMilli(1_000),
        endDate = Instant.ofEpochMilli(100_000),
        stats = org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimStats(
            distance = 0.0, activeDuration = 0.0, pauseDuration = 0.0,
            ascent = 0.0, descent = 0.0, talkDuration = 0.0, meditateDuration = meditateDuration,
        ),
        weather = null,
        route = org.walktalkmeditate.pilgrim.data.pilgrim.GeoJsonFeatureCollection(features = routeFeatures),
        pauses = pauses,
        activities = activities,
        voiceRecordings = voiceRecordings,
        intention = "calm",
        reflection = null,
        heartRates = emptyList(),
        workoutEvents = workoutEvents,
        favicon = null,
        isRace = false,
        isUserModified = false,
        finishedRecording = true,
        photos = null,
    )

    private fun sample(walkId: Long, timestamp: Long, lat: Double, lng: Double) = RouteDataSample(
        walkId = walkId, timestamp = timestamp, latitude = lat, longitude = lng,
    )

    private fun recording(durationMillis: Long) = VoiceRecording(
        walkId = 1, startTimestamp = 2_000, endTimestamp = 2_000 + durationMillis,
        durationMillis = durationMillis, fileRelativePath = "",
    )

    private fun emptyBundle() = WalkExportBundle(
        walk = Walk(id = 1, uuid = UUID.randomUUID().toString(), startTimestamp = 1_000, endTimestamp = 100_000),
        routeSamples = emptyList(),
        altitudeSamples = emptyList(),
        walkEvents = emptyList(),
        activityIntervals = emptyList(),
        waypoints = emptyList(),
        voiceRecordings = emptyList(),
        walkPhotos = emptyList(),
    )
}
