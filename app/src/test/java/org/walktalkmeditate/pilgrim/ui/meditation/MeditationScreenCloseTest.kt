// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.meditation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.domain.WalkAccumulator
import org.walktalkmeditate.pilgrim.domain.WalkState

/** When the meditation screen closes itself ([meditationScreenShouldClose]). */
class MeditationScreenCloseTest {

    private val walk = WalkAccumulator(walkId = 1L, startedAt = 0L)
    private val active = WalkState.Active(walk)
    private val meditating = WalkState.Meditating(walk, meditationStartedAt = 1_000L)
    private val finished = WalkState.Finished(walk, endedAt = 2_000L)

    private fun closes(
        state: WalkState,
        hasSeenMeditating: Boolean = true,
        endedHere: Boolean = false,
        ceremonyComplete: Boolean = false,
    ) = meditationScreenShouldClose(state, hasSeenMeditating, endedHere, ceremonyComplete)

    @Test
    fun `stays open while meditating`() {
        assertFalse(closes(meditating))
    }

    @Test
    fun `closes at once when the meditation ends from the notification`() {
        assertTrue(closes(active))
    }

    @Test
    fun `closes at once when the walk finishes from the notification`() {
        assertTrue(closes(finished))
    }

    @Test
    fun `after Done it waits for the closing ceremony`() {
        assertFalse(closes(active, endedHere = true))
        assertTrue(closes(active, endedHere = true, ceremonyComplete = true))
    }

    @Test
    fun `never closes before it has seen the meditation`() {
        assertFalse(closes(active, hasSeenMeditating = false))
    }

    // A restored process reads Idle until Room answers; the meditation is still running.
    @Test
    fun `an idle state is not an ended meditation`() {
        assertFalse(closes(WalkState.Idle))
        assertTrue(closes(WalkState.Idle, endedHere = true, ceremonyComplete = true))
    }
}
