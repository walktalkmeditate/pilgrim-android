// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.ui.design.seals.sealSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkRepositoryAltitudeTest {

    private lateinit var db: PilgrimDatabase
    private lateinit var repo: WalkRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = WalkRepository(
            database = db,
            walkDao = db.walkDao(),
            routeDao = db.routeDataSampleDao(),
            altitudeDao = db.altitudeSampleDao(),
            walkEventDao = db.walkEventDao(),
            activityIntervalDao = db.activityIntervalDao(),
            waypointDao = db.waypointDao(),
            voiceRecordingDao = db.voiceRecordingDao(),
            walkPhotoDao = db.walkPhotoDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun walkWithRoute(altitudes: List<Double?>): Walk {
        val id = db.walkDao().insert(Walk(startTimestamp = 0L, endTimestamp = 60_000L, distanceMeters = 500.0))
        altitudes.forEachIndexed { i, altitude ->
            db.routeDataSampleDao().insert(
                RouteDataSample(
                    walkId = id,
                    timestamp = i * 1_000L,
                    latitude = i / 10_000.0,
                    longitude = 0.0,
                    altitudeMeters = altitude,
                ),
            )
        }
        return requireNotNull(db.walkDao().getById(id))
    }

    @Test
    fun `an imported walk, whose heights are only on its route, has them all the same`() = runTest {
        val walk = walkWithRoute(listOf(10.0, null, 30.0))
        walkWithRoute(listOf(99.0))

        assertEquals(
            listOf(0L to 10.0, 2_000L to 30.0),
            repo.altitudeSamplesFor(walk.id).map { it.timestamp to it.altitudeMeters },
        )
    }

    @Test
    fun `a walk with its own height samples reads those and not the route's`() = runTest {
        val walk = walkWithRoute(listOf(10.0, 20.0))
        repo.recordAltitude(AltitudeSample(walkId = walk.id, timestamp = 500L, altitudeMeters = 15.0))

        assertEquals(listOf(15.0), repo.altitudeSamplesFor(walk.id).map { it.altitudeMeters })
    }

    @Test
    fun `an imported walk has its hills on its seal`() = runTest {
        val walk = walkWithRoute(List(20) { it * 5.0 })
        val route = repo.locationSamplesFor(walk.id).map { LocationPoint(it.timestamp, it.latitude, it.longitude) }

        assertNotNull(repo.sealSpec(walk, route, honoredWay = null, units = UnitSystem.Metric).elevation?.line)
    }
}
