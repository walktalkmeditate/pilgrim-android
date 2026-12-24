// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSensorManager
import org.walktalkmeditate.pilgrim.core.flags.FixedReleaseFlags
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.domain.Clock
import org.walktalkmeditate.pilgrim.sensor.StepCounter

/**
 * Integration coverage for the WalkController ↔ StepCounter pause/resume
 * wiring (`syncStepCounter`). Verifies steps taken while Paused /
 * Meditating are excluded from `controller.liveSteps`, mirroring iOS
 * `StepCounter.swift:75-83` (pedometer records only while `.recording`).
 * Uses a Robolectric-shadowed `TYPE_STEP_COUNTER` sensor so the
 * controller's transitions drive a real StepCounter.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkControllerStepCounterTest {

    private lateinit var db: PilgrimDatabase
    private lateinit var repository: WalkRepository
    private lateinit var clock: FixedClock
    private lateinit var shadow: ShadowSensorManager
    private lateinit var stepCounter: StepCounter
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
        clock = FixedClock(initial = 1_000L)
        val sensorManager =
            context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        shadow = shadowOf(sensorManager)
        shadow.addSensor(
            Sensor.TYPE_STEP_COUNTER,
            ShadowSensor.newInstance(Sensor.TYPE_STEP_COUNTER),
        )
        stepCounter = StepCounter(context)
        controller = WalkControllerImpl(repository, clock, stepCounter, FixedReleaseFlags(honor = true))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun emit(cumulativeSinceBoot: Long) {
        val event: SensorEvent = ShadowSensorManager.createSensorEvent(1)
        event.values[0] = cumulativeSinceBoot.toFloat()
        shadow.sendSensorEventToListeners(event)
    }

    @Test
    fun `startWalk arms the live step counter`() = runTest {
        controller.startWalk()
        assertNull(controller.liveSteps.value)
        emit(1000L)
        emit(1020L)
        assertEquals(20, controller.liveSteps.value)
    }

    @Test
    fun `pause excludes steps then resume keeps accumulating`() = runTest {
        controller.startWalk()
        emit(3000L)
        emit(3025L)
        assertEquals(25, controller.liveSteps.value)

        controller.pauseWalk()
        // OS counts steps during the pause; they must NOT be observed.
        emit(3100L)
        assertEquals(25, controller.liveSteps.value)

        controller.resumeWalk()
        emit(3100L)
        assertEquals(25, controller.liveSteps.value)
        emit(3110L)
        assertEquals(35, controller.liveSteps.value)
    }

    @Test
    fun `meditation start and end gate the step counter`() = runTest {
        controller.startWalk()
        emit(7000L)
        emit(7040L)
        assertEquals(40, controller.liveSteps.value)

        controller.startMeditation()
        emit(7200L)
        assertEquals(40, controller.liveSteps.value)

        controller.endMeditation()
        emit(7200L)
        emit(7205L)
        assertEquals(45, controller.liveSteps.value)
    }

    @Test
    fun `finishWalk persists the accumulated step total and clears live count`() = runTest {
        val walk = controller.startWalk()
        emit(100L)
        emit(150L)
        controller.pauseWalk()
        // Excluded paused steps.
        controller.resumeWalk()
        emit(900L)
        emit(912L)
        controller.finishWalk()

        assertEquals(62, repository.getWalk(walk.id)?.steps)
        assertNull(controller.liveSteps.value)
    }

    /** What a new `:tracker` process builds: the walk is in Room, the counter has seen nothing. */
    private suspend fun restoreInNewProcess(): WalkController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return WalkControllerImpl(repository, clock, StepCounter(context), FixedReleaseFlags(honor = true))
            .also { assertNotNull(it.restoreActiveWalk()) }
    }

    @Test
    fun `a restored walk counts on from its saved steps`() = runTest {
        val walk = controller.startWalk()
        repository.updateSteps(walk.id, 4_000)

        val revived = restoreInNewProcess()
        assertEquals(4_000, revived.liveSteps.value)
        emit(90_000L)
        emit(90_250L)
        assertEquals(4_250, revived.liveSteps.value)
        revived.finishWalk()

        assertEquals(4_250, repository.getWalk(walk.id)?.steps)
    }

    @Test
    fun `a walk restored while paused counts on after it resumes`() = runTest {
        val walk = controller.startWalk()
        repository.updateSteps(walk.id, 4_000)
        controller.pauseWalk()

        val revived = restoreInNewProcess()
        emit(90_000L)
        assertEquals("paused steps are not counted", 4_000, revived.liveSteps.value)
        revived.resumeWalk()
        emit(90_300L)
        emit(90_310L)
        revived.finishWalk()

        assertEquals(4_010, repository.getWalk(walk.id)?.steps)
    }

    @Test
    fun `a walk restored while meditating keeps its steps when it is finished there`() = runTest {
        val walk = controller.startWalk()
        repository.updateSteps(walk.id, 4_000)
        controller.startMeditation()

        restoreInNewProcess().finishWalk()

        assertEquals(4_000, repository.getWalk(walk.id)?.steps)
    }

    @Test
    fun `finishing without a step sensor keeps the saved steps`() = runTest {
        val walk = controller.startWalk()
        repository.updateSteps(walk.id, 4_000)
        shadow.removeSensor(shadow.getSensorList(Sensor.TYPE_STEP_COUNTER).single())

        restoreInNewProcess().finishWalk()

        assertEquals(4_000, repository.getWalk(walk.id)?.steps)
    }

    @Test
    fun `discardWalk stops the counter without persisting steps`() = runTest {
        val walk = controller.startWalk()
        emit(200L)
        emit(260L)
        controller.discardWalk()

        assertNull(repository.getWalk(walk.id))
        assertNull(controller.liveSteps.value)
    }
}

private class FixedClock(private val initial: Long) : Clock {
    override fun now(): Long = initial
}
