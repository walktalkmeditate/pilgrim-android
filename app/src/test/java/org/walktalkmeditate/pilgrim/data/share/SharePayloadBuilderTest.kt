// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.share

import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.data.entity.ActivityInterval
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.domain.ActivityType
import org.walktalkmeditate.pilgrim.domain.LocationPoint

class SharePayloadBuilderTest {

    private fun walk(startMs: Long = 1_700_000_000_000L) = Walk(
        id = 1L,
        startTimestamp = startMs,
        endTimestamp = startMs + 60 * 60 * 1000L,
    )

    private fun baseInputs(
        routePoints: List<LocationPoint> = listOf(
            LocationPoint(timestamp = 1_700_000_000_000L, latitude = 45.0, longitude = -70.0),
            LocationPoint(timestamp = 1_700_000_060_000L, latitude = 45.001, longitude = -70.001),
        ),
        altitudes: List<AltitudeSample> = emptyList(),
        intervals: List<ActivityInterval> = emptyList(),
        recordings: List<VoiceRecording> = emptyList(),
        waypoints: List<Waypoint> = emptyList(),
    ) = ShareInputs(
        walk = walk(),
        routePoints = routePoints,
        altitudeSamples = altitudes,
        activityIntervals = intervals,
        voiceRecordings = recordings,
        waypoints = waypoints,
        distanceMeters = 1_234.0,
        activeDurationSeconds = 600.0,
        meditateDurationSeconds = 0.0,
        talkDurationSeconds = 0.0,
        elevationAscentMeters = 42.0,
        elevationDescentMeters = 40.0,
        steps = 1_500,
    )

    @Test
    fun `wander walk share payload wire bytes are pinned (U4 regression guard)`() {
        // The seek vocabulary (U4) must not move a single byte of the
        // wander share wire format. Same Json shape as
        // NetworkModule.provideJson; inputs fully deterministic (UTC
        // zone, fixed timestamps, no turning day near 2023-11-14).
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val payload = SharePayloadBuilder.build(
            inputs = baseInputs(
                waypoints = listOf(
                    Waypoint(
                        walkId = 1L, timestamp = 1_700_000_030_000L,
                        latitude = 45.0005, longitude = -70.0005,
                        label = "Bridge", icon = "leaf",
                    ),
                ),
            ),
            options = allOn().copy(includeWaypoints = true),
            zoneId = ZoneId.of("UTC"),
        )
        val encoded = json.encodeToString(SharePayload.serializer(), payload)
        assertEquals(GOLDEN_WANDER_PAYLOAD, encoded)
    }

    private fun allOn(expiry: ExpiryOption = ExpiryOption.Season) = WalkShareOptions(
        expiry = expiry,
        journal = "",
        includeDistance = true,
        includeDuration = true,
        includeElevation = true,
        includeActivityBreakdown = true,
        includeSteps = true,
        includeWaypoints = false,
    )

    @Test
    fun `expiry_days reflects the selected ExpiryOption`() {
        assertEquals(30, SharePayloadBuilder.build(baseInputs(), allOn(ExpiryOption.Moon)).expiryDays)
        assertEquals(90, SharePayloadBuilder.build(baseInputs(), allOn(ExpiryOption.Season)).expiryDays)
        assertEquals(365, SharePayloadBuilder.build(baseInputs(), allOn(ExpiryOption.Cycle)).expiryDays)
    }

    @Test
    fun `units is hardcoded metric`() {
        assertEquals("metric", SharePayloadBuilder.build(baseInputs(), allOn()).units)
    }

    @Test
    fun `distance and activeDuration are always sent regardless of toggle (iOS parity)`() {
        // Toggle semantics are DISPLAY-level, not data-transmission level
        // (iOS WalkShareViewModel.swift:261-262 parity). The
        // toggled_stats list tells the server which fields to render
        // on the generated HTML page; raw values for foundational
        // walk metrics (distance, duration, meditate, talk) ALWAYS
        // ride in the payload. This regression-guard test prevents a
        // well-intentioned "privacy fix" from accidentally diverging
        // from iOS by gating distance/duration on their toggles.
        val payload = SharePayloadBuilder.build(
            baseInputs(),
            allOn().copy(includeDistance = false, includeDuration = false),
        )
        assertEquals(1_234.0, payload.stats.distance!!, 0.0)
        assertEquals(600.0, payload.stats.activeDuration!!, 0.0)
        assertEquals(false, payload.toggledStats.contains("distance"))
        assertEquals(false, payload.toggledStats.contains("duration"))
    }

    @Test
    fun `toggled_stats list reflects toggles, elevation and steps drop when off`() {
        val partial = SharePayloadBuilder.build(
            baseInputs(),
            allOn().copy(includeElevation = false, includeSteps = false),
        )
        assertEquals(listOf("distance", "duration", "activity_breakdown"), partial.toggledStats)
        assertNull(partial.stats.elevationAscent)
        assertNull(partial.stats.steps)
    }

    @Test
    fun `route points zip altitude by timestamp, default 0 when missing`() {
        val route = listOf(
            LocationPoint(timestamp = 1_700_000_000_000L, latitude = 45.0, longitude = -70.0),
            LocationPoint(timestamp = 1_700_000_010_000L, latitude = 45.001, longitude = -70.001),
        )
        val alts = listOf(
            AltitudeSample(walkId = 1L, timestamp = 1_700_000_000_000L, altitudeMeters = 100.0),
            // Second sample missing altitude — builder defaults to 0.0.
        )
        val payload = SharePayloadBuilder.build(
            baseInputs(routePoints = route, altitudes = alts),
            allOn(),
        )
        assertEquals(100.0, payload.route[0].alt, 0.0)
        assertEquals(0.0, payload.route[1].alt, 0.0)
    }

    @Test
    fun `timestamps are converted from millis to seconds`() {
        val route = listOf(
            LocationPoint(timestamp = 1_700_000_000_000L, latitude = 45.0, longitude = -70.0),
            LocationPoint(timestamp = 1_700_000_060_000L, latitude = 45.001, longitude = -70.001),
        )
        val payload = SharePayloadBuilder.build(baseInputs(routePoints = route), allOn())
        assertEquals(1_700_000_000L, payload.route[0].ts)
        assertEquals(1_700_000_060L, payload.route[1].ts)
    }

    @Test
    fun `activity intervals include MEDITATING + voice recording talk entries`() {
        val intervals = listOf(
            ActivityInterval(
                walkId = 1L,
                startTimestamp = 1_700_000_000_000L,
                endTimestamp = 1_700_000_010_000L,
                activityType = ActivityType.MEDITATING,
            ),
            ActivityInterval(
                walkId = 1L,
                startTimestamp = 1_700_000_020_000L,
                endTimestamp = 1_700_000_030_000L,
                activityType = ActivityType.WALKING, // skipped
            ),
        )
        val recordings = listOf(
            VoiceRecording(
                walkId = 1L,
                startTimestamp = 1_700_000_040_000L,
                endTimestamp = 1_700_000_050_000L,
                durationMillis = 10_000L,
                fileRelativePath = "recordings/x.wav",
            ),
        )
        val payload = SharePayloadBuilder.build(
            baseInputs(intervals = intervals, recordings = recordings),
            allOn(),
        )
        assertEquals(2, payload.activityIntervals.size)
        assertEquals("meditation", payload.activityIntervals[0].type)
        assertEquals(1_700_000_000L, payload.activityIntervals[0].startTs)
        assertEquals("talk", payload.activityIntervals[1].type)
        assertEquals(1_700_000_040L, payload.activityIntervals[1].startTs)
    }

    @Test
    fun `waypoints are included only when the toggle is on, null when off or empty`() {
        val wps = listOf(
            Waypoint(
                walkId = 1L,
                timestamp = 1_700_000_000_000L,
                latitude = 45.0,
                longitude = -70.0,
                label = "rock",
                icon = "stone",
            ),
        )
        val withToggleOff = SharePayloadBuilder.build(
            baseInputs(waypoints = wps),
            allOn().copy(includeWaypoints = false),
        )
        assertNull(withToggleOff.waypoints)

        val withToggleOn = SharePayloadBuilder.build(
            baseInputs(waypoints = wps),
            allOn().copy(includeWaypoints = true),
        )
        assertNotNull(withToggleOn.waypoints)
        assertEquals(1, withToggleOn.waypoints!!.size)
        assertEquals("rock", withToggleOn.waypoints[0].label)
    }

    /**
     * The worker counts UTF-16 units and refuses the whole share over one label past 100; an
     * honored walk's arrival label is built from the Way's title, not typed.
     */
    @Test
    fun `a long waypoint label is cut to what the worker accepts, never through an emoji`() {
        val long = "Walked their way: " + "あ".repeat(80) + "👣👣👣"
        val wps = listOf(
            Waypoint(walkId = 1L, timestamp = 1_700_000_000_000L, latitude = 45.0, longitude = -70.0, label = long, icon = "leaf"),
        )

        val payload = SharePayloadBuilder.build(baseInputs(waypoints = wps), allOn().copy(includeWaypoints = true))

        assertEquals("Walked their way: " + "あ".repeat(80) + "👣", payload.waypoints!!.single().label)
    }

    @Test
    fun `nullable waypoint label and icon default to empty strings`() {
        val wps = listOf(
            Waypoint(
                walkId = 1L,
                timestamp = 1_700_000_000_000L,
                latitude = 45.0,
                longitude = -70.0,
                label = null,
                icon = null,
            ),
        )
        val payload = SharePayloadBuilder.build(
            baseInputs(waypoints = wps),
            allOn().copy(includeWaypoints = true),
        )
        assertEquals("", payload.waypoints!![0].label)
        assertEquals("", payload.waypoints[0].icon)
    }

    @Test
    fun `journal is null when blank, trimmed-preserved otherwise`() {
        val blank = SharePayloadBuilder.build(baseInputs(), allOn().copy(journal = "   "))
        assertNull(blank.journal)

        val real = SharePayloadBuilder.build(baseInputs(), allOn().copy(journal = "a quiet walk"))
        assertEquals("a quiet walk", real.journal)
    }

    @Test
    fun `tz_identifier reflects the supplied zoneId`() {
        val payload = SharePayloadBuilder.build(
            baseInputs(),
            allOn(),
            zoneId = ZoneId.of("Asia/Tokyo"),
        )
        assertEquals("Asia/Tokyo", payload.tzIdentifier)
    }

    @Test
    fun `start_date is a locale-root ISO offset string`() {
        val payload = SharePayloadBuilder.build(
            baseInputs(),
            allOn(),
            zoneId = ZoneId.of("UTC"),
        )
        // Shape: 2023-11-14T22:13:20Z (no offset colon on Z per
        // ISO_OFFSET_DATE_TIME behavior — epoch 1_700_000_000 in UTC)
        assertTrue(
            "unexpected start_date shape '${payload.startDate}'",
            payload.startDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")),
        )
    }

    @Test
    fun `distance drops to null when zero`() {
        val payload = SharePayloadBuilder.build(
            baseInputs().copy(distanceMeters = 0.0),
            allOn(),
        )
        assertNull(payload.stats.distance)
    }

    @Test
    fun `weather rides through when walk captured it`() {
        val walkWithWeather = walk().copy(
            weatherCondition = "fog",
            weatherTemperature = 8.5,
        )
        val payload = SharePayloadBuilder.build(
            baseInputs().copy(walk = walkWithWeather),
            allOn(),
        )
        assertEquals("fog", payload.stats.weatherCondition)
        assertEquals(8.5, payload.stats.weatherTemperature!!, 0.0)
    }

    @Test
    fun `weather is null when walk has no weather`() {
        val payload = SharePayloadBuilder.build(baseInputs(), allOn())
        assertNull(payload.stats.weatherCondition)
        assertNull(payload.stats.weatherTemperature)
    }

    @Test
    fun `photos are omitted unless includePhotos is on`() {
        val photo = SharePayload.Photo(lat = 1.0, lon = 2.0, ts = 3L, data = "DATA")
        val off = SharePayloadBuilder.build(
            baseInputs(),
            allOn().copy(includePhotos = false),
            photos = listOf(photo),
        )
        assertNull(off.photos)
    }

    @Test
    fun `photos pass through when includePhotos is on`() {
        val photo = SharePayload.Photo(lat = 1.0, lon = 2.0, ts = 3L, data = "DATA")
        val on = SharePayloadBuilder.build(
            baseInputs(),
            allOn().copy(includePhotos = true),
            photos = listOf(photo),
        )
        assertEquals(listOf(photo), on.photos)
    }

    private companion object {
        // Captured from the production builder + serializer, which U4
        // leaves untouched (ShareInputs carries no walk events) — so
        // these are the pre-seek wire bytes. Any diff here means the
        // wander wire format moved.
        const val GOLDEN_WANDER_PAYLOAD =
            """{"stats":{"distance":1234.0,"active_duration":600.0,"elevation_ascent":42.0,""" +
                """"elevation_descent":40.0,"steps":1500},"route":[{"lat":45.0,"lon":-70.0,"alt":0.0,""" +
                """"ts":1700000000},{"lat":45.001,"lon":-70.001,"alt":0.0,"ts":1700000060}],""" +
                """"activity_intervals":[],"expiry_days":90,"units":"metric",""" +
                """"start_date":"2023-11-14T22:13:20Z","tz_identifier":"UTC",""" +
                """"toggled_stats":["distance","duration","elevation","activity_breakdown","steps"],""" +
                """"waypoints":[{"lat":45.0005,"lon":-70.0005,"label":"Bridge","icon":"leaf",""" +
                """"ts":1700000030}]}"""
    }
}
