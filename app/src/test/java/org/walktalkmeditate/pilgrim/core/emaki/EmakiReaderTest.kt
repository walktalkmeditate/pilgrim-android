// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.entity.WalkPhoto
import org.walktalkmeditate.pilgrim.data.entity.Waypoint
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.domain.WalkEventType

/** `UnitTests/Emaki/EmakiReaderTests.swift:6@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiReaderTest {
    private lateinit var db: PilgrimDatabase
    private lateinit var reader: EmakiReader

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PilgrimDatabase::class.java)
            .allowMainThreadQueries().build()
        reader = EmakiReader(
            db.walkDao(), db.routeDataSampleDao(), db.altitudeSampleDao(), db.walkEventDao(),
            db.voiceRecordingDao(), db.waypointDao(), db.walkPhotoDao(),
        )
    }

    @After
    fun tearDown() = db.close()

    private val start = EmakiWalks.day(3.0, moon = 330).toEpochMilli()

    private suspend fun save(
        at: Long = start,
        fixes: List<EmakiFix> = emptyList(),
        change: Walk.() -> Walk = { this },
    ): Walk {
        val walk = Walk(startTimestamp = at, endTimestamp = at + 3_600_000, distanceMeters = 4200.0, meditationSeconds = 600).change()
        val saved = walk.copy(id = db.walkDao().insert(walk))
        db.routeDataSampleDao().insertAll(fixes.map { sample(saved.id, it, height = it.altitude) })
        db.voiceRecordingDao().insert(
            VoiceRecording(
                walkId = saved.id, startTimestamp = at, endTimestamp = at + 900_000, durationMillis = 900_000, fileRelativePath = "a.wav",
            ),
        )
        return saved
    }

    private fun sample(walkId: Long, fix: EmakiFix, height: Double?) = RouteDataSample(
        walkId = walkId, timestamp = fix.time.toEpochMilli(), latitude = fix.latitude, longitude = fix.longitude, altitudeMeters = height,
    )

    private suspend fun only(archived: Set<String> = emptySet(), known: Map<String, EmakiWalk> = emptyMap()) =
        reader.walks(archived, known).single()

    @Test
    fun `a walk comes out with its numbers and route`() = runBlocking {
        val fixes = EmakiWalks.fixes(EmakiWalks.circle())
        val saved = save(fixes = fixes.reversed()) { copy(weatherCondition = "snow", weatherTemperature = -3.0, favicon = "leaf") }
        for ((index, height) in listOf(100.0, 150.0, 120.0, 150.0).withIndex()) {
            db.altitudeSampleDao().insert(AltitudeSample(walkId = saved.id, timestamp = start + index, altitudeMeters = height))
        }
        val walk = only()
        assertEquals(listOf(4.2, 10.0, 15.0, 80.0), listOf(walk.km, walk.sitMinutes, walk.talkMinutes, walk.climb))
        assertEquals(WeatherCondition.SNOW, walk.condition)
        assertEquals(-3.0, walk.temperature)
        assertEquals(EmakiMark.PEACEFUL, walk.mark)
        assertEquals("in order of time, whatever the order in the database", fixes[0].latitude, walk.latitude)
        assertEquals(EmakiLine.of(fixes), walk.line)
    }

    @Test
    fun `each walk gets only its own route`() = runBlocking {
        save(at = EmakiWalks.day(2.0, moon = 330).toEpochMilli(), fixes = EmakiWalks.fixes(EmakiWalks.straight()))
        save(at = EmakiWalks.day(1.0, moon = 330).toEpochMilli(), fixes = EmakiWalks.fixes(EmakiWalks.circle()))
        assertEquals(listOf(true, false), reader.walks(archived = emptySet()).map { it.isLoop })
    }

    /** The walk on the road now has no end, and belongs to no painting yet. */
    @Test
    fun `a walk that is still going is left out`() = runBlocking {
        save { copy(endTimestamp = null) }
        assertEquals(emptyList<EmakiWalk>(), reader.walks(archived = emptySet()))
    }

    /** Older walks may not have their distance and sitting stored. */
    @Test
    fun `numbers that were never stored are worked out`() = runBlocking {
        val saved = save(fixes = EmakiWalks.fixes(EmakiWalks.straight())) { copy(distanceMeters = null, meditationSeconds = null) }
        for ((type, second) in listOf(WalkEventType.MEDITATION_START to 60L, WalkEventType.MEDITATION_END to 360L)) {
            db.walkEventDao().insert(WalkEvent(walkId = saved.id, timestamp = start + second * 1000, eventType = type))
        }
        val walk = only()
        assertEquals(1.0, walk.km, 0.01)
        assertEquals(5.0, walk.sitMinutes, 0.0)
    }

    /** GPS sometimes gives a place without a height. */
    @Test
    fun `a missing height takes the one before it`() = runBlocking {
        val saved = save()
        val fixes = EmakiWalks.fixes(EmakiWalks.straight()).mapIndexed { index, fix -> fix.copy(altitude = 1000.0 + index) }
        db.routeDataSampleDao().insertAll(
            fixes.mapIndexed { index, fix -> sample(saved.id, fix, height = fix.altitude.takeIf { index % 3 == 2 }) },
        )
        val profile = checkNotNull(only().line?.profile)
        assertTrue("$profile", profile.zipWithNext().all { (a, b) -> b >= a })
        assertEquals("no fall to sea level", 0.0, profile[0], 0.0)
        assertTrue(profile[32] > 0.4)
    }

    @Test
    fun `events become arrivals`() = runBlocking {
        val saved = save()
        val types = listOf(WalkEventType.SEEK_ARRIVAL, WalkEventType.SEEK_ARRIVAL, WalkEventType.HONOR_MODE, WalkEventType.HONOR_ARRIVAL)
        for (type in types) db.walkEventDao().insert(WalkEvent(walkId = saved.id, timestamp = start, eventType = type))
        val walk = only()
        assertEquals(2, walk.seekArrivals)
        assertTrue(walk.isHonor)
        assertTrue(walk.honorArrival)
    }

    /** An imported file may hold anything. */
    @Test
    fun `numbers that cannot be real are left out`() = runBlocking {
        val fixes = EmakiWalks.fixes(EmakiWalks.circle()).toMutableList()
        fixes[0] = fixes[0].copy(latitude = -180.0, longitude = -180.0)
        fixes[1] = fixes[1].copy(longitude = 1e19)
        save(fixes = fixes) { copy(distanceMeters = 1e21, meditationSeconds = -600) }
        val walk = only()
        assertEquals(fixes[2].latitude, walk.latitude)
        assertEquals(fixes[2].longitude, walk.longitude)
        assertEquals(0.0, walk.sitMinutes, 0.0)
        val book = EmakiBook(listOf(walk), EmakiLedger(), EmakiWishes(), now = EmakiWalks.day(20.0, moon = 330))
        assertNotNull(EmakiPainter.paint(book.composition(book.leaves[0]) { null }))
    }

    @Test
    fun `photos, waypoints and weather come along`() = runBlocking {
        val saved = save { copy(weatherHumidity = 0.7, weatherWindSpeed = 6.0, favicon = "flame") }
        for ((name, taken) in listOf("second" to 20L, "first" to 10L, "third" to null)) {
            db.walkPhotoDao().insert(
                WalkPhoto(walkId = saved.id, photoUri = name, pinnedAt = start + 1_800_000, takenAt = taken?.let { start + it * 60_000 }),
            )
        }
        db.waypointDao().insert(Waypoint(walkId = saved.id, timestamp = start, latitude = 40.0, longitude = 0.0))
        val walk = only()
        assertEquals(listOf("first", "second", "third"), walk.photos)
        assertEquals(1, walk.waypoints)
        assertEquals(listOf(0.7, 6.0), listOf(walk.humidity, walk.windSpeed))
        assertEquals(EmakiMark.TRANSFORMATIVE, walk.mark)
    }

    /** Whatever the database might still hold for an archived walk, the Emaki never sees it. */
    @Test
    fun `an archived walk comes out with its date, distance and sitting only`() = runBlocking {
        val saved = save(fixes = EmakiWalks.fixes(EmakiWalks.circle())) { copy(favicon = "star", weatherCondition = "snow") }
        val expected = EmakiWalk(
            id = saved.uuid,
            start = Instant.ofEpochMilli(start),
            end = Instant.ofEpochMilli(start + 3_600_000),
            km = 4.2,
            sitMinutes = 10.0,
            isReleased = true,
        )
        assertEquals(expected, only(archived = setOf(saved.uuid)))
    }

    /** Routes take the longest to read, and never change. */
    @Test
    fun `a walk read before keeps its route and shows what is new`() = runBlocking {
        val saved = save(fixes = EmakiWalks.fixes(EmakiWalks.straight())) { copy(favicon = "star") }
        val before = EmakiWalks.walk(EmakiWalks.day(3.0, moon = 330), latitude = 12.0) { copy(id = saved.uuid, line = EmakiWalks.loop) }
        val walk = only(known = mapOf(saved.uuid to before))
        assertEquals(EmakiWalks.loop, walk.line)
        assertEquals(12.0, walk.latitude)
        assertEquals(EmakiMark.EXTRAORDINARY, walk.mark)
        val released = only(archived = setOf(saved.uuid), known = mapOf(saved.uuid to before))
        assertNull("whatever was known, a released walk has no route", released.line)
    }

    @Test
    fun `each route is handed over as soon as it is read`() = runBlocking {
        val saved = save(fixes = EmakiWalks.fixes(EmakiWalks.circle()))
        val read = mutableListOf<EmakiWalk>()
        val walks = reader.walks(archived = emptySet()) { read += it }
        assertEquals(walks, read)
        assertEquals(saved.uuid, read.single().id)
        reader.walks(archived = emptySet(), known = walks.associateBy { it.id }) { fail("read again") }
        Unit
    }

    @Test
    fun `a cancelled reading stops`() = runBlocking {
        repeat(3) { save(at = start + it, fixes = EmakiWalks.fixes(EmakiWalks.circle())) }
        val read = mutableListOf<EmakiWalk>()
        val reading = async {
            reader.walks(archived = emptySet()) {
                read += it
                cancel()
            }
        }
        try {
            reading.await()
            fail("kept reading")
        } catch (_: CancellationException) {
            assertEquals(1, read.size)
        }
    }
}
