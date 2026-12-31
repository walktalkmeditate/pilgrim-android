// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WalkCompanionsTest {
    private var starts = 0
    private val companions = WalkCompanions { starts += 1 }
    private val walks = MutableStateFlow<Int?>(null)
    private var isRecording = false

    @Test
    fun `they come once, whoever asks first`() {
        assertTrue(companions.start())
        assertFalse(companions.start())
        assertEquals(1, starts)
    }

    @Test
    fun `without a walk nobody waits by the clock`() = runTest {
        var looks = 0
        val waiting = launch { companions.awaitRecording(walks) { looks += 1; isRecording } }
        advanceTimeBy(86_400_000)
        assertEquals(0, looks)
        assertTrue(waiting.isActive)
        waiting.cancel()
    }

    @Test
    fun `a walk that is recorded has them at once`() = runTest {
        walks.value = 1
        isRecording = true
        companions.awaitRecording(walks) { isRecording }
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun `a walk nobody records is no reason to speak, until the tracker is back`() = runTest {
        walks.value = 1
        val waiting = launch { companions.awaitRecording(walks) { isRecording } }
        advanceTimeBy(45_000)
        assertTrue(waiting.isActive)
        isRecording = true
        advanceTimeBy(20_000)
        assertFalse("it looks by itself", waiting.isActive)
    }

    @Test
    fun `after a while it looks only when the walk's row changes`() = runTest {
        walks.value = 1
        var looks = 0
        val waiting = launch { companions.awaitRecording(walks) { looks += 1; isRecording } }
        advanceTimeBy(86_400_000)
        assertEquals(WalkCompanions.LOOKS, looks)
        isRecording = true
        walks.value = 2
        runCurrent()
        assertFalse(waiting.isActive)
    }
}
