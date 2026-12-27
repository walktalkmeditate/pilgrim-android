// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings.voiceguide

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.voiceguide.PromptDensity
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuidePack
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuidePackState
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoiceGuidePickerScreenTest {

    @get:Rule val composeRule = createComposeRule()

    private fun pack(id: String, name: String = id, tagline: String = "") = VoiceGuidePack(
        id = id, version = "1", name = name, tagline = tagline, description = "",
        theme = "", iconName = "", type = "walk", walkTypes = emptyList(),
        scheduling = PromptDensity(0, 0, 0, 0, 0),
        totalDurationSec = 0.0, totalSizeBytes = 0L,
        prompts = emptyList(),
    )

    private var guideVolume: Float? = null
    private var duckLevel: Float? = null

    @Composable
    private fun Picker(packs: List<VoiceGuidePackState>) = VoiceGuidePickerContent(
        packs = packs,
        guideVolume = 0.8f,
        duckLevel = 0.15f,
        onOpenPack = {},
        onSetGuideVolume = { guideVolume = it },
        onSetDuckLevel = { duckLevel = it },
    )

    private fun show(packs: List<VoiceGuidePackState>) = composeRule.setContent {
        PilgrimTheme { Box(Modifier.size(400.dp, 800.dp)) { Picker(packs) } }
    }

    private fun onePack() = listOf(VoiceGuidePackState.Downloaded(pack = pack("p"), isSelected = true))

    @Test fun `the guide's levels sit under the packs, at what is saved`() {
        show(onePack())
        listOf("Volume", "Guide Volume", "80%", "Soundscape during guide", "15%").forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test fun `each slider sets its own level`() {
        show(onePack())
        composeRule.onNodeWithTag(VOICE_GUIDE_VOLUME_SLIDER_TAG).performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        composeRule.onNodeWithTag(VOICE_GUIDE_DUCK_SLIDER_TAG).performSemanticsAction(SemanticsActions.SetProgress) { it(0.3f) }
        composeRule.waitForIdle()
        assertEquals(0.5f, guideVolume!!, 0.001f)
        assertEquals(0.3f, duckLevel!!, 0.001f)
    }

    @Test fun `with no packs there are no levels to set`() {
        show(emptyList())
        composeRule.onNodeWithText("Guide Volume").assertDoesNotExist()
    }

    @Test fun `empty state shows placeholder copy`() {
        composeRule.setContent {
            PilgrimTheme {
                Box(Modifier.size(400.dp, 800.dp)) {
                    Picker(emptyList())
                }
            }
        }
        composeRule.onNodeWithText(
            "No voice guides yet. Check your connection — the catalog will load when you're online.",
        ).assertIsDisplayed()
    }

    @Test fun `NotDownloaded pack shows name and tagline`() {
        val state = VoiceGuidePackState.NotDownloaded(
            pack = pack("morning-walk", name = "Morning Walk", tagline = "Begin gently"),
            isSelected = false,
        )
        composeRule.setContent {
            PilgrimTheme {
                Box(Modifier.size(400.dp, 800.dp)) {
                    Picker(listOf(state))
                }
            }
        }
        composeRule.onNodeWithText("Morning Walk").assertIsDisplayed()
        composeRule.onNodeWithText("Begin gently").assertIsDisplayed()
        composeRule.onNodeWithText("Not downloaded").assertIsDisplayed()
    }

    @Test fun `Downloading pack shows progress text`() {
        val state = VoiceGuidePackState.Downloading(
            pack = pack("noon-sit", name = "Noon Sit"),
            isSelected = false,
            completed = 2,
            total = 5,
        )
        composeRule.setContent {
            PilgrimTheme {
                Box(Modifier.size(400.dp, 800.dp)) {
                    Picker(listOf(state))
                }
            }
        }
        composeRule.onNodeWithText("Downloading 2 of 5").assertIsDisplayed()
    }

    @Test fun `Downloaded selected pack shows Selected label`() {
        val state = VoiceGuidePackState.Downloaded(
            pack = pack("evening-walk", name = "Evening Walk"),
            isSelected = true,
        )
        composeRule.setContent {
            PilgrimTheme {
                Box(Modifier.size(400.dp, 800.dp)) {
                    Picker(listOf(state))
                }
            }
        }
        composeRule.onNodeWithText("Evening Walk").assertIsDisplayed()
        composeRule.onNodeWithText("Selected").assertIsDisplayed()
        composeRule.onNodeWithText("Downloaded").assertIsDisplayed()
    }

    @Test fun `Failed pack shows failure status`() {
        val state = VoiceGuidePackState.Failed(
            pack = pack("broken"),
            isSelected = false,
            reason = "download_failed",
        )
        composeRule.setContent {
            PilgrimTheme {
                Box(Modifier.size(400.dp, 800.dp)) {
                    Picker(listOf(state))
                }
            }
        }
        composeRule.onNodeWithText("Download failed").assertIsDisplayed()
    }
}
