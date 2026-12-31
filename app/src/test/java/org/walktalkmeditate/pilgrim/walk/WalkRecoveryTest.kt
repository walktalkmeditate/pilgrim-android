// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.data.recovery.WalkRecoveryRepository
import org.walktalkmeditate.pilgrim.data.units.FakeUnitsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.walk.WalkMetricsMath
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.domain.isInProgress
import org.walktalkmeditate.pilgrim.service.WalkTrackingService

/** Somebody opens the app and finds a walk without an end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkRecoveryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java).allowMainThreadQueries().build()
    private val repository = WalkRepository(
        database = db, walkDao = db.walkDao(), routeDao = db.routeDataSampleDao(), altitudeDao = db.altitudeSampleDao(), walkEventDao = db.walkEventDao(),
        activityIntervalDao = db.activityIntervalDao(), waypointDao = db.waypointDao(), voiceRecordingDao = db.voiceRecordingDao(), walkPhotoDao = db.walkPhotoDao(),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val watchdog = WalkTrackingWatchdog(context)
    private val controller = UiWalkController(repository, WalkActionPublisher(context), watchdog, scope, FixedReleaseFlags(honor = false), FakeUnitsPreferencesRepository(UnitSystem.Metric))
    private val banner = object : WalkRecoveryRepository {
        override val recoveredWalkId = MutableStateFlow<Long?>(null)
        override fun markRecoveredBlocking(walkId: Long) {
            recoveredWalkId.value = walkId
        }

        override suspend fun clearRecovered() {
            recoveredWalkId.value = null
        }
    }
    private val recovery = WalkRecovery(context, controller, banner)

    @After
    fun tearDown() {
        // Whoever still reads the database when it closes throws, and the next test is blamed for it.
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        db.close()
    }

    private suspend fun walk(): Long {
        val id = db.walkDao().insert(Walk(startTimestamp = 1_000))
        repository.recordLocation(RouteDataSample(walkId = id, timestamp = 61_000, latitude = 0.0, longitude = 0.0))
        withTimeout(10_000) { controller.state.first { it.isInProgress } }
        return id
    }

    /** What the system says of the tracker, or of another service of the app. */
    private fun listed(name: Class<*> = WalkTrackingService::class.java, change: ActivityManager.RunningServiceInfo.() -> Unit) =
        shadowOf(context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).setServices(
            listOf(ActivityManager.RunningServiceInfo().apply { service = ComponentName(context, name) }.apply(change)),
        )

    @Test
    fun `with a dead tracker it ends where it was last seen, and the banner says so`() = runBlocking {
        val id = walk()
        recovery.recover()
        assertEquals(61_000L, repository.getWalk(id)?.endTimestamp)
        assertEquals(id, banner.recoveredWalkId.value)
        assertFalse("the first screen does not find it going", controller.state.value.isInProgress)
    }

    @Test
    fun `a walk an older version left paused ends where it was last seen, with nothing walked after that`() = runBlocking {
        val id = walk()
        repository.recordEvent(WalkEvent(walkId = id, timestamp = 62_000, eventType = WalkEventType.PAUSED))
        recovery.recover()
        val ended = repository.getWalk(id)!!
        val spans = WalkMetricsMath.pauseSpans(ended, repository.eventsFor(id))
        assertEquals(61_000L to 60_000L, ended.endTimestamp to WalkMetricsMath.activeDurationMillis(ended, spans))
    }

    @Test
    fun `other services of the app are no tracker`() = runBlocking {
        val id = walk()
        listed(name = Application::class.java) { foreground = true }
        recovery.recover()
        assertNotNull(repository.getWalk(id)?.endTimestamp)
    }

    @Test
    fun `with the tracker in the foreground it goes on`() = runBlocking {
        val id = walk()
        listed { foreground = true; started = true }
        recovery.recover()
        assertNull(repository.getWalk(id)?.endTimestamp)
        assertNull(banner.recoveredWalkId.value)
    }

    @Test
    fun `with a tracker that the system will start again it goes on`() = runBlocking {
        val id = walk()
        listed { restarting = 123_456 }
        assertFalse("it is not alive", WalkTrackingService.isFgsAlive(context))
        recovery.recover()
        assertNull(repository.getWalk(id)?.endTimestamp)
    }

    @Test
    fun `with a tracker that was just started and is not in the foreground yet it goes on`() = runBlocking {
        val id = walk()
        listed { started = true }
        recovery.recover()
        assertNull(repository.getWalk(id)?.endTimestamp)
    }

    @Test
    fun `without a walk there is nothing to say`() {
        recovery.recover()
        assertNull(banner.recoveredWalkId.value)
        assertTrue(runBlocking { repository.allWalks() }.isEmpty())
    }
}
