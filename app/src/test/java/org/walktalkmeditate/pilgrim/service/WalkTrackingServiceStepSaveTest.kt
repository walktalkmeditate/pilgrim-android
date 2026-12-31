// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.service

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkAccumulator
import org.walktalkmeditate.pilgrim.domain.WalkState

/**
 * The saved count is all the walk screen can show (it runs in another process) and all a restarted
 * `:tracker` has to count on from.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkTrackingServiceStepSaveTest {

    private val saved = mutableListOf<Pair<Long, Int>>()
    private var liveSteps: Int? = 0

    private fun walk(fixes: Int) = WalkAccumulator(
        walkId = 7L,
        startedAt = 0L,
        lastLocation = LocationPoint(timestamp = fixes * 1_000L, latitude = fixes * 0.0001, longitude = 0.0),
        distanceMeters = fixes * 10.0,
    )

    @Test
    fun `steps are saved every 30 seconds while GPS fixes keep arriving`() = runTest {
        val state = MutableStateFlow<WalkState>(WalkState.Active(walk(fixes = 0)))
        backgroundScope.launchStepSaving(state)

        repeat(95) { second ->
            liveSteps = second * 2
            state.value = WalkState.Active(walk(fixes = second))
            advanceTimeBy(1_000L)
        }

        assertEquals(3, saved.size)
        assertEquals(setOf(7L), saved.map { it.first }.toSet())
    }

    @Test
    fun `nothing is saved while the walker is sitting or before a step arrives`() = runTest {
        liveSteps = null
        val state = MutableStateFlow<WalkState>(WalkState.Active(walk(fixes = 1)))
        backgroundScope.launchStepSaving(state)
        advanceTimeBy(40_000L)

        liveSteps = 12
        state.value = WalkState.Meditating(walk(fixes = 1), meditationStartedAt = 40_000L)
        advanceTimeBy(90_000L)

        assertEquals(emptyList<Pair<Long, Int>>(), saved)
    }

    @Test
    fun `a save that fails does not stop the next one`() = runTest {
        var attempts = 0
        backgroundScope.launchStepSaving(MutableStateFlow(WalkState.Active(walk(fixes = 1)))) {
            attempts += 1
            if (attempts == 1) error("disk is full")
        }
        advanceTimeBy(61_000L)
        runCurrent()

        assertEquals(2, attempts)
    }

    private fun CoroutineScope.launchStepSaving(
        state: MutableStateFlow<WalkState>,
        onSave: () -> Unit = {},
    ) = launch {
        WalkTrackingService.saveStepsWhileActive(state, { liveSteps }) { walkId, steps ->
            onSave()
            saved += walkId to steps
        }
    }
}
