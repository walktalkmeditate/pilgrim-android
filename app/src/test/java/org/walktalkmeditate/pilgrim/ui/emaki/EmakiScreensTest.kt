// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.emaki.archived
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiScreensTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    private lateinit var fakes: EmakiStudioFakes
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val unrolling by lazy { EmakiUnrolling(fakes.studio(), scope) { painting, _, _ -> painting.image } }
    private val changes = MutableStateFlow(listOf(""))
    private val newest = EmakiWalks.moonOf(Instant.now().minus(1, ChronoUnit.DAYS))
    private val opened = mutableListOf<Any>()
    private var hasScrolledBack by mutableStateOf<Boolean?>(false)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = ((newest - 4) until newest).flatMap { EmakiWalks.moon(it, 2) { copy(line = EmakiWalks.loop) } }
    }

    @After
    fun tearDown() {
        fakes.rest()
        scope.cancel()
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        PilgrimTheme { Box(Modifier.size(360.dp, 700.dp)) { content() } }
    }

    private fun waitUntil(what: () -> Boolean) = compose.waitUntil(10_000) { what() }

    private fun card(walk: String = fakes.walks[0].id, isNew: Boolean = false) =
        show { EmakiCardContent(unrolling, changes, walk, isNew, { opened += it }) }

    private fun scroll() = show {
        EmakiScrollContent(unrolling, hasScrolledBack, UnitSystem.Metric, { hasScrolledBack = true }, { opened += it })
    }

    private fun has(text: String) = try {
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        true
    } catch (_: AssertionError) {
        false
    }

    // The card

    @Test
    fun `the card opens the scroll at the moon of its walk`() {
        card()
        waitUntil { unrolling.state.value.descriptions.isNotEmpty() }
        compose.waitForIdle()
        val moon = newest - 4
        compose.onNodeWithTag("emaki_card").assertContentDescriptionEquals(unrolling.state.value.description(moon)).performClick()
        assertEquals(listOf<Any>(moon), opened)
    }

    @Test
    fun `a card whose painting fails is not there`() {
        fakes.fails = true
        card()
        waitUntil { compose.onAllNodesWithTag("emaki_card").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `a card for a walk that is in no moon is not there`() {
        card(walk = "nobody")
        waitUntil { compose.onAllNodesWithTag("emaki_card").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `a mark given on the summary paints the card again`() {
        card()
        waitUntil { fakes.painted.size == 1 }
        compose.waitForIdle()
        fakes.walks = fakes.walks.map { it.copy(waypoints = 3) }
        changes.value = listOf("star")
        waitUntil { fakes.painted.size == 2 }
    }

    @Test
    fun `the ink waits until the card is seen`() {
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(2000.dp))
                EmakiCardContent(unrolling, changes, fakes.walks[0].id, isNew = true, { opened += it })
            }
        }
        waitUntil { unrolling.state.value.descriptions.isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithTag("emaki_card").assertExists()
    }

    // The scroll

    @Test
    fun `the scroll opens at the newest moon and one flick goes back one moon`() {
        scroll()
        waitUntil { unrolling.state.value.phase == EmakiUnrolling.Phase.OPEN && unrolling.state.value.paintings.size == 2 }
        val moons = unrolling.state.value.leaves.map { it.moon }
        assertEquals(setOf(moons[0], moons[1]), unrolling.state.value.paintings.keys)
        compose.onNodeWithText("Your older moons are painted too. Scroll back").assertIsDisplayed()
        compose.onNodeWithTag("emaki_scroll").performTouchInput { swipeLeft(durationMillis = 40) }
        compose.waitForIdle()
        waitUntil { unrolling.state.value.paintings.keys == setOf(moons[0], moons[1], moons[2]) }
        assertEquals(true, hasScrolledBack)
    }

    private fun front() = compose.onAllNodesWithTag("emaki_moon").fetchSemanticsNodes()
        .minBy { abs(it.boundsInRoot.center.x - compose.onNodeWithTag("emaki_scroll").fetchSemanticsNode().boundsInRoot.center.x) }
        .config[SemanticsProperties.StateDescription]

    /** On a real iPhone a picture flew past. The pager's own limit lets a long flick go two pages here too. */
    @Test
    fun `however a flick goes, it turns one moon at most`() {
        scroll()
        waitUntil { unrolling.state.value.phase == EmakiUnrolling.Phase.OPEN }
        val months = unrolling.state.value.leaves.map { EmakiWords.month(it.moon) }
        val pager = compose.onNodeWithTag("emaki_scroll")
        var at = 0
        fun turn(by: Int, name: String, move: TouchInjectionScope.() -> Unit) {
            pager.performTouchInput(move)
            compose.waitForIdle()
            at += by
            assertEquals(name, months[at], front())
        }
        turn(1, "long and fast") { swipe(Offset(width - 1f, centerY), Offset(0f, centerY), 40) }
        turn(1, "short and fast") { swipe(Offset(width * 0.7f, centerY), Offset(width * 0.4f, centerY), 40) }
        turn(1, "long and slow") { swipe(Offset(width - 1f, centerY), Offset(0f, centerY), 1500) }
        turn(0, "short and slow") { swipe(Offset(width * 0.6f, centerY), Offset(width * 0.4f, centerY), 1500) }
        turn(-1, "back, long and fast") { swipe(Offset(1f, centerY), Offset(width - 1f, centerY), 40) }
        turn(-2, "back twice") {
            repeat(2) { swipe(Offset(width * 0.3f, centerY), Offset(width * 0.8f, centerY), 60) }
        }
        turn(0, "at the end") { swipe(Offset(1f, centerY), Offset(width - 1f, centerY), 40) }
    }

    @Test
    fun `without walks the scroll says so`() {
        fakes.walks = emptyList()
        scroll()
        waitUntil { has("Your first walk begins the painting") }
    }

    // One painting

    private fun painting(moon: Int = newest - 1): Int {
        show {
            EmakiScrollContent(unrolling, true, UnitSystem.Metric, {}, { opened += it })
        }
        waitUntil { moon in unrolling.state.value.descriptions }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(unrolling.state.value.description(moon)).performClick()
        compose.waitForIdle()
        return moon
    }

    @Test
    fun `touching a lake names its walk and opens it`() {
        val moon = painting()
        val walk = fakes.walks.first { EmakiWalks.moonOf(it.start) == moon }
        val page = compose.onNodeWithTag("emaki_painting")
        page.performTouchInput { click(Offset(width * 0.1f, height * 0.05f)) }
        compose.onNodeWithText(EmakiWords.day(walk.start)).assertIsDisplayed()
        page.performTouchInput { click(Offset(width * 0.9f, height * 0.9f)) }
        assertTrue("touching nothing lets it go", !has(EmakiWords.day(walk.start)))
        page.performTouchInput { click(Offset(width * 0.1f, height * 0.05f)) }
        compose.onNodeWithText("Open this walk").performClick()
        assertEquals(listOf<Any>(walk.id), opened)
    }

    @Test
    fun `the list offers the same walks, and a released one cannot be opened`() {
        val moon = newest - 1
        val released = fakes.walks.last()
        fakes.walks = fakes.walks.map { if (it.id == released.id) it.archived() else it }
        painting(moon)
        compose.onNodeWithContentDescription("Walks").performClick()
        compose.onNodeWithText("${EmakiWords.day(released.start)}, released").performClick()
        compose.onNodeWithText("A walk you released").assertIsDisplayed()
        assertTrue(!has("Open this walk"))
    }

    @Test
    fun `a painting that is not there yet cannot be shared`() {
        fakes.fails = true
        show { EmakiPaintingContent(unrolling, newest - 1, UnitSystem.Metric, {}, {}) }
        compose.onNodeWithContentDescription("Share").assertIsNotEnabled()
    }
}
