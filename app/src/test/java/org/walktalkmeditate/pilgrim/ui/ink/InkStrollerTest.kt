// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPassing
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWalker
import org.walktalkmeditate.pilgrim.core.ink.InkWay

/** The gestures and what ends them, as `UnitTests/Ink/InkLandControllerTests.swift` on iPhone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkStrollerTest {
    @get:Rule val compose = createComposeRule()

    private val list = LazyListState(firstVisibleItemIndex = 1)
    private val land = InkLand.of(
        EmakiBook(EmakiWalks.moon(334, 19) { copy(line = EmakiWalks.loop.takeIf { _ -> it in listOf(0, 14, 17) }, talkMinutes = 3.0) }, EmakiLedger(), EmakiWishes(), EmakiWalks.day(20.0, 334)),
    )
    private val steps = InkSteps(isStill = false)
    private val answers = InkAnswers()
    private var isSeen = true
    private var opened = 0
    private lateinit var stroller: InkStroller
    private lateinit var ride: InkRide

    /** A page is 300 pixels wide here, and the screen 600 high. */
    private fun show(isStill: Boolean = false) {
        val foot = 2000.0
        val clock = 100.0
        val way = InkWay(InkToday.Room(1400.0, foot, clock), last = foot + clock + land.height - 260, end = clock + land.height)
        compose.setContent {
            val scope = rememberCoroutineScope()
            ride = remember { InkRide(list, way, unit = 0.3f, foot = 600, first = 300, page = 450, isStill) }
            stroller = remember {
                InkStroller(scope, steps, answers, InkQuietVoice(), isStill, isSeen = { isSeen }, alone = "alone", onTap = {}).also { it.ground = InkGround(land, way, ride, 0.3f) }
            }
            with(LocalDensity.current) {
                Box(Modifier.size(300.toDp(), 600.toDp()).held(stroller).testTag("land")) {
                    LazyColumn(Modifier.fillMaxSize(), list) {
                        item { Spacer(Modifier.height(600.toDp())) }
                        item { Spacer(Modifier.height(300.toDp())) }
                        items(((clock + land.height) * 0.3 / 450).toInt()) { Spacer(Modifier.height(450.toDp())) }
                    }
                    Box(Modifier.fillMaxSize().clickable { if (!stroller.isSwallowing) opened++ })
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun walkerAt() = checkNotNull(stroller.walkerBox()).center

    private fun press(at: Offset, millis: Long) {
        compose.onNodeWithTag("land").performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(millis)
        compose.onNodeWithTag("land").performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun `held long enough they walk into the past and a touch stops them and opens nothing`() {
        show()
        press(walkerAt(), 1500)
        assertTrue(stroller.isStrolling)
        val before = ride.position
        compose.mainClock.advanceTimeBy(4000)
        assertTrue("${ride.position}", ride.position > before + 150)
        press(Offset(30f, 30f), 50)
        assertFalse(stroller.isStrolling)
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("the touch that stops them is not meant for a walk", 0, opened)
        press(Offset(30f, 30f), 50)
        compose.mainClock.advanceTimeBy(500)
        assertEquals("and the next one is", 1, opened)
    }

    @Test
    fun `let go too soon the hat goes back on`() {
        show()
        press(walkerAt(), 450)
        assertTrue("${steps.picture}", steps.picture > InkWalker.STEPS + InkWalker.SEATS)
        compose.mainClock.advanceTimeBy(1000)
        assertFalse(stroller.isStrolling)
        assertEquals(0, steps.picture)
        assertFalse(steps.isHeld)
        assertEquals("a hold is no touch", 0, opened)
    }

    @Test
    fun `it ends when nobody looks and at the house`() {
        show()
        compose.runOnIdle { stroller.begin() }
        compose.mainClock.advanceTimeBy(200)
        assertTrue(stroller.isStrolling)
        isSeen = false
        compose.mainClock.advanceTimeBy(100)
        assertFalse(stroller.isStrolling)
        isSeen = true
        compose.runOnIdle { list.requestScrollToItem(list.layoutInfo.totalItemsCount - 1, 10_000) }
        compose.mainClock.advanceTimeBy(200)
        compose.runOnIdle { stroller.begin() }
        compose.mainClock.advanceTimeBy(500)
        assertFalse("nobody goes on below the house", stroller.isStrolling)
    }

    @Test
    fun `what was said is read for a while where it was said`() {
        show()
        val asked = mutableListOf<String>()
        stroller.passing = {
            asked += it
            InkPassing(null, "The ice is gone from the lake.", 5.0)
        }
        compose.runOnIdle { stroller.begin() }
        repeat(80) { if (stroller.said == null) compose.mainClock.advanceTimeBy(100) }
        assertEquals("The ice is gone from the lake.", stroller.said?.text)
        assertEquals(1, asked.size)
        compose.mainClock.advanceTimeBy(5000)
        assertNull(stroller.said)
        compose.runOnIdle { stroller.stop() }
    }

    /** Where nothing may glide. */
    @Test
    fun `without movement the land goes from walk to walk`() {
        show(isStill = true)
        compose.runOnIdle { stroller.begin() }
        compose.mainClock.advanceTimeBy(3000)
        val before = ride.position
        compose.mainClock.advanceTimeBy(3000)
        assertTrue(ride.position > before)
        compose.runOnIdle { stroller.stop() }
    }

    @Test
    fun `a lake that is held is answered and let go the land goes to the next`() {
        show()
        fun at(index: Int) = land.places[index].let { Offset((it.x * 0.3).toFloat(), ((checkNotNull(stroller.ground).down(it.up) - ride.position) * 0.3).toFloat()) }
        press(at(17), 2500)
        assertTrue("one of its own and two that answer", answers.dots.size == 3)
        assertFalse(answers.rings.isEmpty())
        compose.mainClock.advanceTimeBy(5000)
        assertTrue("${at(14)}", at(14).y in 0f..600f)
        compose.runOnIdle { stroller.goTo(land.places[0]) }
        compose.mainClock.advanceTimeBy(6000)
        assertTrue("${at(0)}", at(0).y in 0f..600f)
        assertEquals(0, opened)
    }

    /** Near the house the land lies still and the walker goes on alone. */
    @Test
    fun `next light leaves nobody out`() {
        show()
        lateinit var asker: InkAsker
        compose.runOnIdle {
            asker = InkAsker(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), stroller)
            val said = (0..5).associate { land.places[it].walk.id to listOf("My mother laughed.") }
            asker.read = { said to emptyList() }
            asker.toggle()
        }
        compose.waitUntil(5_000) { asker.asking != null }
        compose.runOnIdle { asker.ask("mother") }
        val seen = (0..5).map {
            compose.mainClock.advanceTimeBy(5_000)
            compose.runOnIdle { stroller.looking(checkNotNull(stroller.ground)).also { asker.goOn() } }
        }
        assertEquals((5 downTo 0).map { land.places[it].up }, seen)
    }

    @Test
    fun `whoever slides away has thought better of it`() {
        show()
        compose.onNodeWithTag("land").performTouchInput { down(walkerAt()) }
        compose.mainClock.advanceTimeBy(1500)
        compose.onNodeWithTag("land").performTouchInput { moveBy(Offset(120f, 0f)) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("land").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1000)
        assertFalse(stroller.isStrolling)
        assertEquals(0, steps.picture)
        assertEquals(0, opened)
    }

    @Test
    fun `at dusk a word lights its walks and by day nothing is left`() {
        show()
        lateinit var asker: InkAsker
        compose.runOnIdle {
            asker = InkAsker(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), stroller)
            stroller.isDusk = { asker.isDusk }
            val said = listOf(0, 9, 17).associate { land.places[it].walk.id to listOf("My mother laughed.") }
            asker.read = { said to listOf("mother", "dust") }
            asker.toggle()
        }
        assertTrue(asker.isDusk)
        compose.waitUntil(5_000) { asker.asking != null }
        assertEquals(listOf("mother"), asker.offered)
        compose.runOnIdle { asker.ask("mother") }
        assertEquals(listOf(0, 9, 17).map { land.places[it].walk.id }, asker.lights.map { it.place.walk.id })
        assertNull("nobody is held in the dark", stroller.target(walkerAt(), 20f))
        compose.runOnIdle { stroller.begin() }
        assertFalse(stroller.isStrolling)
        compose.runOnIdle { asker.ask("father") }
        assertTrue(asker.isDark)
        compose.runOnIdle { asker.toggle() }
        assertFalse(asker.isDusk)
        assertNull("nothing that was read is kept", asker.asking)
        assertTrue(asker.lights.isEmpty() && asker.word.isEmpty())
    }
}
