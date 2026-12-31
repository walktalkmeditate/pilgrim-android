// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.meditation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.ink.InkBreath
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode
import org.walktalkmeditate.pilgrim.data.sounds.BreathPhase
import org.walktalkmeditate.pilgrim.data.sounds.BreathRhythm
import org.walktalkmeditate.pilgrim.ui.ink.InkSittingPlace
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

/** The meditation screen with Ink on, and that nothing of it shows with Ink off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeditationByTheWaterTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    private lateinit var fakes: EmakiStudioFakes

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 3) { copy(line = EmakiWalks.loop) }
        compose.mainClock.autoAdvance = false
    }

    @After
    fun tearDown() = fakes.rest()

    private val now: Instant = EmakiWalks.hour(12.0, day = 20, moon = 334)

    /** Opened before the screen is, for the page this screen has. */
    private fun place(tall: Double) = InkSittingPlace(fakes.studio()) { now }.also {
        runBlocking { it.open(InkPaper.LIGHT, tall, 40.0 to 0.0) }
    }

    private fun show(
        water: () -> MeditationWater?, fontScale: Float = 1f, phase: () -> ClosingPhase = { ClosingPhase.None },
        onLongPress: () -> Unit = {},
    ) = compose.setContent {
        PilgrimTheme(appearanceMode = AppearanceMode.Light) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.fillMaxSize()) {
                    MeditationScreenContent(
                        elapsedSeconds = 67, mossColor = Color(0xFF7A8B6F), enabled = true, onDone = {}, breathRhythm = BreathRhythm.byId(0), breathCount = 4,
                        sittingCaption = "they sat here 12 min", closingPhase = phase(), closingPhrase = "Return gently", water = water(), soundscapeName = "Gentle Stream",
                        onCircleLongPress = onLongPress,
                    )
                }
            }
        }
    }

    private val breath = InkBreath(BreathPhase.INHALE, began = 0.0, lasts = 1.0)

    @Test
    fun `with Ink off it is the breathing circle`() {
        show(water = { null })
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Breathing circle").assertExists()
        compose.onNodeWithContentDescription("The moon on the water").assertDoesNotExist()
        assertEquals(0, fakes.sittings.size)
    }

    @Test
    fun `with Ink on it is the moon on the water of that day`() {
        var opened = 0
        val place = place(2000.0)
        show({ MeditationWater(place, breath, null) }) { opened += 1 }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Breathing circle").assertDoesNotExist()
        val moon = compose.onNodeWithContentDescription("The moon on the water").fetchSemanticsNode().config
        val walked = fakes.walks[2].start.atZone(ZoneId.systemDefault())
        assertTrue(moon[SemanticsProperties.StateDescription], "${walked.dayOfMonth}" in moon[SemanticsProperties.StateDescription])
        assertTrue(moon[SemanticsProperties.StateDescription].startsWith("By the water of "))
        compose.runOnUiThread { moon[SemanticsActions.CustomActions].first { it.label == "Meditation options" }.action() }
        assertEquals(1, opened)
        for (text in listOf("4", "1:07", "they sat here 12 min", "♪ Gentle Stream", "Done")) compose.onNodeWithText(text).assertExists()
    }

    @Test
    fun `after Done the closing words come up below the water`() {
        var phase by mutableStateOf(ClosingPhase.None)
        val place = place(2000.0)
        show({ MeditationWater(place, breath, null) }, phase = { phase })
        compose.mainClock.advanceTimeBy(100)
        phase = ClosingPhase.Summary
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Return gently").assertExists()
        compose.onNodeWithText("Done").assertDoesNotExist()
    }

    /** The smallest phone with the largest words. */
    @Test
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    fun `on a small phone with large text everything can still be read`() {
        val place = place(1775.0)
        show({ MeditationWater(place, breath, null) }, fontScale = 2f)
        compose.mainClock.advanceTimeBy(100)
        var above = 0.dp
        for (text in listOf("4", "1:07", "they sat here 12 min", "♪ Gentle Stream", "Done")) {
            val bounds = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("$text begins at ${bounds.top}, and what is above ends at $above", bounds.top >= above - 1.dp)
            above = bounds.bottom
        }
        assertTrue("$above", above <= 568.dp)
    }
}
