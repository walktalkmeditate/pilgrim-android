// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.database.sqlite.SQLiteException
import org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.dao.WalkEventDao
import org.walktalkmeditate.pilgrim.data.entity.RouteDataSample
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.domain.Clock
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.domain.WalkState
import org.walktalkmeditate.pilgrim.domain.replayWalkEventTotals
import org.walktalkmeditate.pilgrim.sensor.fakeStepCounter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkControllerTest {

    private lateinit var db: PilgrimDatabase
    private lateinit var repository: WalkRepository
    private lateinit var clock: FakeClock
    private lateinit var controller: WalkController

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WalkRepository(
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
        clock = FakeClock(initial = 1_000L)
        controller = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `startWalk persists a Walk and transitions state to Active`() = runTest {
        val walk = controller.startWalk(intention = "silence")

        assertTrue("walk should have persistent id", walk.id > 0)
        val persisted = repository.getWalk(walk.id)
        assertEquals("silence", persisted?.intention)

        val state = controller.state.value
        assertTrue(state is WalkState.Active)
        assertEquals(walk.id, (state as WalkState.Active).walk.walkId)
    }

    @Test
    fun `recordLocation persists a sample and accumulates distance`() = runTest {
        val walk = controller.startWalk()

        controller.recordLocation(LocationPoint(timestamp = 1_100L, latitude = 0.0, longitude = 0.0))
        controller.recordLocation(LocationPoint(timestamp = 1_200L, latitude = 0.0, longitude = 0.001))

        val samples = repository.locationSamplesFor(walk.id)
        assertEquals(2, samples.size)

        val active = controller.state.value as WalkState.Active
        assertEquals(111.32, active.walk.distanceMeters, 0.5)
    }

    @Test
    fun `finishWalk updates end_timestamp in Room and transitions to Finished`() = runTest {
        val walk = controller.startWalk()
        clock.advanceTo(5_000L)

        controller.finishWalk()

        val persisted = repository.getWalk(walk.id)
        assertEquals(5_000L, persisted?.endTimestamp)
        assertTrue(controller.state.value is WalkState.Finished)
    }

    @Test
    fun `recordLocation after finishWalk leaves Finished and writes no sample`() = runTest {
        val walk = controller.startWalk()
        controller.recordLocation(LocationPoint(timestamp = 1_100L, latitude = 0.0, longitude = 0.0))
        controller.recordLocation(LocationPoint(timestamp = 1_200L, latitude = 0.0, longitude = 0.001))
        clock.advanceTo(5_000L)
        controller.finishWalk()
        val finished = controller.state.value as WalkState.Finished
        val samplesAtFinish = repository.locationSamplesFor(walk.id).size

        controller.recordLocation(LocationPoint(timestamp = 5_100L, latitude = 0.0, longitude = 0.002))

        val state = controller.state.value
        assertTrue("a late sample must not revive the walk, got $state", state is WalkState.Finished)
        assertEquals(
            finished.walk.distanceMeters,
            (state as WalkState.Finished).walk.distanceMeters,
            0.0,
        )
        assertEquals(samplesAtFinish, repository.locationSamplesFor(walk.id).size)
    }

    @Test
    fun `finishWalk from in-progress emits a WalkEnd bell trigger`() = runTest {
        controller.startWalk()
        clock.advanceTo(5_000L)
        controller.bellTriggers.test {
            controller.finishWalk()
            assertEquals(BellTrigger.WalkEnd, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `discardWalk from in-progress emits a WalkEnd bell trigger (BUG B4)`() = runTest {
        // iOS parity ActiveWalkViewModel.swift:243 — cancel() rings the
        // same walk-end bell as the finish path via
        // soundManagement.onWalkEnd().
        controller.startWalk()
        clock.advanceTo(5_000L)
        controller.bellTriggers.test {
            controller.discardWalk()
            assertEquals(BellTrigger.WalkEnd, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(
            "discard must leave the controller Idle",
            controller.state.value is WalkState.Idle,
        )
    }

    @Test
    fun `discardWalk from Idle does NOT emit a bell trigger (BUG B4 guard)`() = runTest {
        // The pre-walk "Leave" path: discard is a no-op from Idle, so
        // it must NOT ring a stray walk-end bell.
        controller.bellTriggers.test {
            controller.discardWalk()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `discardWalk from Finished does NOT emit a bell trigger (BUG B4 guard)`() = runTest {
        controller.startWalk()
        clock.advanceTo(2_000L)
        controller.finishWalk()
        controller.bellTriggers.test {
            controller.discardWalk()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `startWalk after finishing creates a fresh walk with a new id`() = runTest {
        val first = controller.startWalk(intention = "silence")
        clock.advanceTo(2_000L)
        controller.finishWalk()

        clock.advanceTo(5_000L)
        val second = controller.startWalk(intention = "grief")

        assertTrue("second walk should have a different id", second.id != first.id)
        val state = controller.state.value as WalkState.Active
        assertEquals(second.id, state.walk.walkId)
        assertEquals(0.0, state.walk.distanceMeters, 0.0)
        assertEquals(5_000L, state.walk.startedAt)
    }

    @Test
    fun `startWalk while already active throws`() = runTest {
        controller.startWalk()
        try {
            controller.startWalk()
            throw AssertionError("expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            // Expected.
        }
    }

    @Test
    fun `meditation start and end persist events and accumulate meditation time`() = runTest {
        controller.startWalk()
        clock.advanceTo(2_000L)
        controller.startMeditation()
        clock.advanceTo(3_500L)
        controller.endMeditation()

        val walk = repository.getActiveWalk()!!
        val events = repository.eventsFor(walk.id)
        assertEquals(WalkEventType.MEDITATION_START, events[0].eventType)
        assertEquals(WalkEventType.MEDITATION_END, events[1].eventType)

        val active = controller.state.value as WalkState.Active
        assertEquals(1_500L, active.walk.totalMeditatedMillis)
    }

    @Test
    fun `restoreActiveWalk returns null when no walk is in progress`() = runTest {
        val restored = controller.restoreActiveWalk()

        assertNull(restored)
        assertTrue(controller.state.value is WalkState.Idle)
    }

    @Test
    fun `restoreActiveWalk rebuilds Active state with distance and lastLocation`() = runTest {
        val walk = repository.startWalk(startTimestamp = 1_000L, intention = "silence")
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = 1_100L, latitude = 0.0, longitude = 0.0),
        )
        repository.recordLocation(
            RouteDataSample(walkId = walk.id, timestamp = 1_200L, latitude = 0.0, longitude = 0.001),
        )
        val fresh = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))

        val restored = fresh.restoreActiveWalk()

        assertEquals(walk.id, restored?.id)
        val state = fresh.state.value as WalkState.Active
        assertEquals(walk.id, state.walk.walkId)
        assertEquals(1_000L, state.walk.startedAt)
        // 0.001 degree at equator ≈ 111.32 meters.
        assertEquals(111.32, state.walk.distanceMeters, 0.5)
        assertEquals(1_200L, state.walk.lastLocation?.timestamp)
    }

    /** Room as an older version, which could pause, leaves it when the app updates during a pause. */
    private suspend fun walkLeftPausedAt(pausedAt: Long): WalkControllerImpl {
        val walk = repository.startWalk(startTimestamp = 1_000L)
        repository.recordLocation(RouteDataSample(walkId = walk.id, timestamp = 1_100L, latitude = 0.0, longitude = 0.0))
        repository.recordEvent(WalkEvent(walkId = walk.id, timestamp = pausedAt, eventType = WalkEventType.PAUSED))
        return WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
    }

    @Test
    fun `a walk left paused comes back Active, with the time until now as its pause`() = runTest {
        val revived = walkLeftPausedAt(1_200L)
        clock.advanceTo(5_000L)

        val restored = revived.restoreActiveWalk()

        val state = revived.state.value as WalkState.Active
        assertEquals(3_800L, state.walk.totalPausedMillis)
        assertEquals(
            listOf(WalkEventType.PAUSED to 1_200L, WalkEventType.RESUMED to 5_000L),
            repository.eventsFor(restored!!.id).map { it.eventType to it.timestamp },
        )
    }

    @Test
    fun `a walk left paused leaves out the ground covered until it came back`() = runTest {
        val revived = walkLeftPausedAt(1_200L)
        clock.advanceTo(5_000L)
        revived.restoreActiveWalk()

        revived.recordLocation(LocationPoint(timestamp = 5_100L, latitude = 0.0, longitude = 0.005))
        revived.recordLocation(LocationPoint(timestamp = 5_200L, latitude = 0.0, longitude = 0.006))

        assertEquals(111.2, (revived.state.value as WalkState.Active).walk.distanceMeters, 0.5)
    }

    @Test
    fun `a walk left paused and finished at once counts its pause up to the end`() = runTest {
        val revived = walkLeftPausedAt(1_200L)
        clock.advanceTo(5_000L)
        val walk = revived.restoreActiveWalk()!!

        revived.finishWalk()

        val ended = repository.getWalk(walk.id)!!.endTimestamp
        assertEquals(5_000L, ended)
        assertEquals(3_800L, replayWalkEventTotals(repository.eventsFor(walk.id), closeAt = ended).totalPausedMillis)
    }

    @Test
    fun `a clock set back during a pause never ends it before it began`() = runTest {
        val revived = walkLeftPausedAt(9_000L)

        val restored = revived.restoreActiveWalk()

        assertEquals(0L, (revived.state.value as WalkState.Active).walk.totalPausedMillis)
        assertEquals(
            listOf(WalkEventType.PAUSED to 9_000L, WalkEventType.RESUMED to 9_000L),
            repository.eventsFor(restored!!.id).map { it.eventType to it.timestamp },
        )
    }

    @Test
    fun `restoreActiveWalk folds completed pause durations into totals`() = runTest {
        val walk = repository.startWalk(startTimestamp = 1_000L)
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = 1_200L, eventType = WalkEventType.PAUSED),
        )
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = 1_500L, eventType = WalkEventType.RESUMED),
        )
        val fresh = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))

        fresh.restoreActiveWalk()

        val state = fresh.state.value as WalkState.Active
        assertEquals(300L, state.walk.totalPausedMillis)
    }

    @Test
    fun `a walk restored just after a pause still leaves the paused ground out`() = runTest {
        val walk = repository.startWalk(startTimestamp = 1_000L)
        repository.recordLocation(RouteDataSample(walkId = walk.id, timestamp = 1_100L, latitude = 0.0, longitude = 0.0))
        repository.recordEvent(WalkEvent(walkId = walk.id, timestamp = 1_200L, eventType = WalkEventType.PAUSED))
        repository.recordEvent(WalkEvent(walkId = walk.id, timestamp = 1_500L, eventType = WalkEventType.RESUMED))
        val fresh = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
        fresh.restoreActiveWalk()

        fresh.recordLocation(LocationPoint(timestamp = 1_600L, latitude = 0.0, longitude = 0.005))
        fresh.recordLocation(LocationPoint(timestamp = 1_700L, latitude = 0.0, longitude = 0.006))

        assertEquals(111.2, (fresh.state.value as WalkState.Active).walk.distanceMeters, 0.5)
    }

    @Test
    fun `restoreActiveWalk is a no-op when controller already has non-Idle state`() = runTest {
        controller.startWalk()
        val activeIdBefore = (controller.state.value as WalkState.Active).walk.walkId

        val restored = controller.restoreActiveWalk()

        assertNull(restored)
        assertEquals(activeIdBefore, (controller.state.value as WalkState.Active).walk.walkId)
    }

    // ---- Walk-mode carriage + SEEK_MODE marker (U8) ----------------------

    @Test
    fun `seek startWalk persists exactly one SEEK_MODE event and carries the mode`() = runTest {
        val walk = controller.startWalk(intention = "find the river", mode = WalkMode.Seek)

        val events = repository.eventsFor(walk.id)
        assertEquals(1, events.count { it.eventType == WalkEventType.SEEK_MODE })
        assertEquals(clock.now(), events.single { it.eventType == WalkEventType.SEEK_MODE }.timestamp)

        val active = controller.state.value as WalkState.Active
        assertEquals(WalkMode.Seek, active.walk.mode)
    }

    @Test
    fun `wander startWalk never writes a SEEK_MODE event`() = runTest {
        val walk = controller.startWalk()

        assertTrue(repository.eventsFor(walk.id).none { it.eventType == WalkEventType.SEEK_MODE })
        assertEquals(WalkMode.Wander, (controller.state.value as WalkState.Active).walk.mode)
    }

    @Test
    fun `second seek walk from cached Finished controller writes its own single marker`() = runTest {
        val first = controller.startWalk(mode = WalkMode.Seek)
        clock.advanceTo(5_000L)
        controller.finishWalk()
        assertTrue(controller.state.value is WalkState.Finished)

        clock.advanceTo(6_000L)
        val second = controller.startWalk(mode = WalkMode.Seek)

        assertEquals(1, repository.eventsFor(first.id).count { it.eventType == WalkEventType.SEEK_MODE })
        assertEquals(1, repository.eventsFor(second.id).count { it.eventType == WalkEventType.SEEK_MODE })
        assertEquals(WalkMode.Seek, (controller.state.value as WalkState.Active).walk.mode)
    }

    @Test
    fun `restoreActiveWalk re-derives Seek mode from the persisted marker without re-writing it`() =
        runTest {
            val walk = controller.startWalk(mode = WalkMode.Seek)
            // Simulate process death: fresh controller over the same Room.
            val revived = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))

            val restored = revived.restoreActiveWalk()

            assertNotNull(restored)
            val active = revived.state.value as WalkState.Active
            assertEquals(WalkMode.Seek, active.walk.mode)
            // Restore must not dispatch Start — the marker stays single.
            assertEquals(
                1,
                repository.eventsFor(walk.id).count { it.eventType == WalkEventType.SEEK_MODE },
            )
        }

    @Test
    fun `restoreActiveWalk derives Wander mode for an ordinary walk`() = runTest {
        controller.startWalk()
        val revived = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))

        assertNotNull(revived.restoreActiveWalk())
        assertEquals(WalkMode.Wander, (revived.state.value as WalkState.Active).walk.mode)
    }

    @Test
    fun `restoreActiveWalk re-derives Honor from its marker only with the release flag on`() = runTest {
        val walk = controller.startWalk()
        repository.recordEvent(
            WalkEvent(walkId = walk.id, timestamp = walk.startTimestamp, eventType = WalkEventType.HONOR_MODE),
        )

        val flagOn = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
        assertNotNull(flagOn.restoreActiveWalk())
        assertEquals(WalkMode.Honor, (flagOn.state.value as WalkState.Active).walk.mode)

        val flagOff = WalkControllerImpl(repository, clock, fakeStepCounter(), FixedReleaseFlags(honor = false))
        assertNotNull(flagOff.restoreActiveWalk())
        assertEquals(WalkMode.Wander, (flagOff.state.value as WalkState.Active).walk.mode)
    }

    @Test
    fun `seek startWalk survives a failing SEEK_MODE event write`() = runTest {
        // WalkTrackingService catches only IllegalStateException around
        // startWalk — an escaping SQLiteException from the marker write
        // would crash the :tracker recording process. The marker is best
        // effort: the walk must start (as a functional wander-equivalent
        // recording) even when the event row fails.
        val throwingDao = ThrowingWalkEventDao(db.walkEventDao())
        val fragileRepository = WalkRepository(
            database = db,
            walkDao = db.walkDao(),
            routeDao = db.routeDataSampleDao(),
            altitudeDao = db.altitudeSampleDao(),
            walkEventDao = throwingDao,
            activityIntervalDao = db.activityIntervalDao(),
            waypointDao = db.waypointDao(),
            voiceRecordingDao = db.voiceRecordingDao(),
            walkPhotoDao = db.walkPhotoDao(),
        )
        val fragile = WalkControllerImpl(fragileRepository, clock, fakeStepCounter(), FixedReleaseFlags(honor = true))
        throwingDao.throwOnInsert = true

        val walk = fragile.startWalk(intention = "find the river", mode = WalkMode.Seek)

        val state = fragile.state.value as WalkState.Active
        assertEquals(walk.id, state.walk.walkId)
        assertEquals("the in-memory mode survives the dropped marker", WalkMode.Seek, state.walk.mode)
        assertTrue(
            "the marker row was dropped, not retried",
            repository.eventsFor(walk.id).none { it.eventType == WalkEventType.SEEK_MODE },
        )
    }
}

/** Delegates to the real DAO; [throwOnInsert] simulates a disk failure. */
private class ThrowingWalkEventDao(private val delegate: WalkEventDao) : WalkEventDao {
    var throwOnInsert = false

    override suspend fun insert(event: WalkEvent): Long {
        if (throwOnInsert) throw SQLiteException("disk I/O error")
        return delegate.insert(event)
    }

    override suspend fun getForWalk(walkId: Long) = delegate.getForWalk(walkId)
    override fun observeForWalk(walkId: Long) = delegate.observeForWalk(walkId)
    override suspend fun walkIdsWithEvent(eventTypeName: String) =
        delegate.walkIdsWithEvent(eventTypeName)
    override suspend fun deleteByWalkId(walkId: Long) = delegate.deleteByWalkId(walkId)
}

private class FakeClock(initial: Long) : Clock {
    private var current: Long = initial
    override fun now(): Long = current
    fun advanceTo(millis: Long) {
        current = millis
    }
}
