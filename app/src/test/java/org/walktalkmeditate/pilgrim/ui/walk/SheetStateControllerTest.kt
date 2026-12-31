// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.domain.WalkAccumulator
import org.walktalkmeditate.pilgrim.domain.WalkState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SheetStateControllerTest {

    @get:Rule val composeRule = createComposeRule()

    @Test
    fun `Active emission triggers Minimized`() {
        val captures = mutableListOf<SheetState>()
        composeRule.setContent {
            SheetStateController(
                walkState = WalkState.Active(WalkAccumulator(walkId = 1L, startedAt = 0L)),
                onUpdateState = { captures += it },
            )
        }
        composeRule.waitForIdle()
        assertEquals(listOf(SheetState.Minimized), captures)
    }

    @Test
    fun `Meditating emission triggers Expanded immediately`() {
        val captures = mutableListOf<SheetState>()
        composeRule.setContent {
            SheetStateController(
                walkState = WalkState.Meditating(
                    walk = WalkAccumulator(walkId = 1L, startedAt = 0L),
                    meditationStartedAt = 1_000L,
                ),
                onUpdateState = { captures += it },
            )
        }
        composeRule.waitForIdle()
        assertEquals(listOf(SheetState.Expanded), captures)
    }
}
