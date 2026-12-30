// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EmakiRestTest {
    @Test
    fun `the brush rests during a walk, and not for one that nobody records any more`() = runTest {
        val walks = MutableStateFlow(false)
        var isTracked = true
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { restsDuring(walks) { isTracked }.toList(seen) }
        runCurrent()
        walks.value = true
        runCurrent()
        assertEquals(listOf(false, true), seen)
        isTracked = false
        advanceTimeBy(16.minutes)
        assertEquals(listOf(false, true, false), seen)
        isTracked = true
        advanceTimeBy(16.minutes)
        assertEquals("the tracker is back", listOf(false, true, false, true), seen)
        walks.value = false
        runCurrent()
        assertEquals(false, seen.last())
    }

    @Test
    fun `after a restart of the phone in the middle of a walk it paints at once`() = runTest {
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { restsDuring(MutableStateFlow(true)) { false }.toList(seen) }
        runCurrent()
        assertEquals(listOf(false), seen)
    }
}
