// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.celestial.LightReading
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WalkLightReadingCardTest {

    @get:Rule val composeRule = createComposeRule()

    private val sentence = "Golden hour followed you the whole way."
    private val card get() = composeRule.onNodeWithContentDescription("A light reading for this walk: $sentence")

    private fun copied(): String? =
        (ApplicationProvider.getApplicationContext<Context>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .primaryClip?.getItemAt(0)?.text?.toString()

    private fun show() = composeRule.setContent {
        PilgrimTheme {
            WalkLightReadingCard(LightReading(LightReading.Tier.GoldenHour, sentence, LightReading.Symbol.LowSun))
        }
    }

    @Test fun `the card is read out as one sentence`() {
        show()
        card.assertIsDisplayed()
    }

    @Test fun `a long press copies the sentence`() {
        show()
        card.performTouchInput { longClick() }
        composeRule.runOnIdle { assertEquals(sentence, copied()) }
    }

    @Test fun `TalkBack can copy the sentence too`() {
        show()
        val action = card.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().single()
        composeRule.runOnIdle { action.action() }
        assertEquals("Copy", action.label)
        assertEquals(sentence, copied())
    }
}
