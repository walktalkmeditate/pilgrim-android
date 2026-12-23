// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk.summary

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SummaryRevealPhaseTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var summaryShows by mutableStateOf(true)
    private val phases = mutableListOf<RevealPhase>()

    @Composable
    private fun Pages(summary: @Composable () -> Unit) {
        val pages = rememberSaveableStateHolder()
        if (summaryShows) {
            pages.SaveableStateProvider("summary") { summary() }
        } else {
            pages.SaveableStateProvider("scroll") { Text("the scroll") }
        }
    }

    private fun leaveAndComeBack() {
        summaryShows = false
        composeRule.waitForIdle()
        summaryShows = true
        composeRule.waitForIdle()
    }

    @Composable
    private fun Opening(walkId: Long?, showsAtOnce: Boolean = false) {
        val phase by rememberRevealPhase(walkId, showsAtOnce)
        if (phases.lastOrNull() != phase) phases += phase
    }

    private fun letItPlay() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(ZOOM_HOLD_MS * 2)
        composeRule.waitForIdle()
    }

    @Test
    fun theOpeningPlaysInOrder() {
        composeRule.setContent { Pages { Opening(walkId = 7) } }
        letItPlay()

        assertEquals(listOf(RevealPhase.Hidden, RevealPhase.Zoomed, RevealPhase.Revealed), phases)
    }

    @Test
    fun aFinishedOpeningIsNotPlayedAgain() {
        composeRule.setContent { Pages { Opening(walkId = 7) } }
        letItPlay()
        phases.clear()
        leaveAndComeBack()
        letItPlay()

        assertEquals(listOf(RevealPhase.Revealed), phases)
    }

    @Test
    fun anOpeningCutShortStartsAgain() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { Pages { Opening(walkId = 7) } }
        composeRule.mainClock.advanceTimeBy(ZOOM_HOLD_MS / 2)
        assertEquals(RevealPhase.Zoomed, phases.last())
        composeRule.mainClock.autoAdvance = true
        leaveAndComeBack()
        letItPlay()

        assertEquals(listOf(RevealPhase.Hidden, RevealPhase.Zoomed, RevealPhase.Revealed), phases)
    }

    @Test
    fun anotherWalkPlaysItsOwnOpening() {
        var walkId by mutableStateOf<Long?>(7)
        composeRule.setContent { Pages { Opening(walkId) } }
        letItPlay()
        phases.clear()
        walkId = 8
        letItPlay()

        assertEquals(listOf(RevealPhase.Hidden, RevealPhase.Zoomed, RevealPhase.Revealed), phases)
    }

    @Test
    fun withNothingToPlayItIsOpenAtOnce() {
        composeRule.setContent { Pages { Opening(walkId = 7, showsAtOnce = true) } }
        letItPlay()

        assertEquals(listOf(RevealPhase.Hidden, RevealPhase.Revealed), phases)
    }

    @Test
    fun nothingOpensWhileTheWalkLoads() {
        composeRule.setContent { Pages { Opening(walkId = null) } }
        letItPlay()

        assertEquals(listOf(RevealPhase.Hidden), phases)
    }
}
