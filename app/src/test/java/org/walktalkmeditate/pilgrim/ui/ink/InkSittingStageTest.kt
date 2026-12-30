// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.ink.InkBreath
import org.walktalkmeditate.pilgrim.core.ink.InkFall
import org.walktalkmeditate.pilgrim.core.ink.InkPainter
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkReflection
import org.walktalkmeditate.pilgrim.core.ink.InkSitting
import org.walktalkmeditate.pilgrim.core.ink.reflection
import org.walktalkmeditate.pilgrim.data.sounds.BreathPhase
import org.walktalkmeditate.pilgrim.data.sounds.BreathRhythm
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion

/** What moves while somebody sits by the water, for as long as they sit and not longer. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkSittingStageTest {
    @get:Rule val compose = createComposeRule()

    private fun sheet() = InkSittingMotion.Sheet(Bitmap.createBitmap(4, 8, Bitmap.Config.ARGB_8888), walker = null)

    private fun InkSittingMotion.beat(from: Double, to: Double, fallen: Int = 0, isListening: Boolean = false, isClosing: Boolean = false, isStill: Boolean = false) {
        var at = from
        while (at <= to) {
            pass(at, fallen, isListening, isClosing, isStill)
            at += 0.1
        }
    }

    // The breath

    private fun TestScope.turns(rhythm: Int, slowness: () -> Double = { 1.0 }, onBreath: () -> Unit = {}): List<InkBreath> {
        val turns = mutableListOf<InkBreath>()
        backgroundScope.launch { breathe(BreathRhythm.byId(rhythm), { currentTime / 1000.0 }, slowness, { turns += it }, onBreath) }
        runCurrent()
        return turns
    }

    @Test
    fun `a breath goes through the parts its rhythm has`() = runTest {
        var breaths = 0
        val turns = turns(rhythm = 2) { breaths += 1 }
        advanceTimeBy(18_900)
        assertEquals(0, breaths)
        advanceTimeBy(200)
        assertEquals(1, breaths)
        assertEquals(
            listOf(
                InkBreath(BreathPhase.INHALE, 0.0, 4.0), InkBreath(BreathPhase.HOLD_IN, 4.0, 7.0), InkBreath(BreathPhase.EXHALE, 11.0, 8.0),
                InkBreath(BreathPhase.INHALE, 19.0, 4.0),
            ),
            turns,
        )
    }

    @Test
    fun `while the guide speaks the next breath is slower`() = runTest {
        var slowness = 1.0
        val turns = turns(rhythm = 0, { slowness })
        advanceTimeBy(1_000)
        slowness = 2.0
        advanceTimeBy(4_100)
        assertEquals(listOf(5.0, 14.0), turns.map { it.lasts })
    }

    @Test
    fun `without a rhythm nothing turns`() = runTest {
        val turns = turns(rhythm = 6) { error("nothing to count") }
        advanceTimeBy(600_000)
        assertEquals(listOf(InkBreath.STILL), turns)
    }

    // The light

    @Test
    fun `there are never more than two paintings`() {
        val (noon, dusk, night) = List(3) { sheet() }
        val motion = InkSittingMotion(null, 0, isClosing = false)
        motion.show(noon, 1.0)
        motion.beat(1.0, 3.0)
        assertEquals("the first comes out of the paper at once", 1.0, motion.come, 0.0)
        motion.show(dusk, 10.0)
        motion.beat(10.0, 40.0)
        assertEquals(0.5, motion.come, 0.01)
        assertEquals(noon, motion.before)
        motion.beat(40.0, 71.0)
        assertNull("and lets go of the one before", motion.before)
        motion.show(night, 80.0)
        assertEquals(dusk, motion.before)
        motion.show(null, 81.0)
        assertEquals(night, motion.before)
        motion.beat(81.0, 83.0)
        assertNull(motion.before)
        assertNull(motion.shown)
    }

    @Test
    fun `whoever comes back finds the painting there`() {
        val motion = InkSittingMotion(sheet(), fallen = 2, isClosing = true)
        motion.beat(1.0, 1.0, fallen = 2, isClosing = true)
        assertEquals(1.0, motion.come, 0.0)
        assertEquals("the moon had sunk already", 1.0, motion.gone, 0.0)
        assertNull("and this one had come down", motion.drop)
    }

    // What comes down

    @Test
    fun `one thing comes down every five minutes and is gone after a while`() {
        val motion = InkSittingMotion(null, 0, isClosing = false)
        motion.beat(1.0, 2.0)
        assertNull(motion.drop)
        motion.beat(300.0, 300.2, fallen = 1)
        assertEquals(1, motion.drop?.number)
        val began = motion.drop?.began
        motion.beat(301.0, 340.0, fallen = 1)
        assertEquals(began, motion.drop?.began)
        motion.beat(340.0, 300.3 + InkFall.LASTS + 1, fallen = 1)
        assertNull(motion.drop)
        motion.beat(600.0, 600.0, fallen = 2)
        assertEquals(2, motion.drop?.number)
    }

    @Test
    fun `without motion nothing falls`() {
        val motion = InkSittingMotion(null, 0, isClosing = false)
        motion.beat(1.0, 302.0, fallen = 1, isStill = true)
        assertNull(motion.drop)
    }

    @Test
    fun `after Done the moon sinks and nothing more comes down`() {
        val motion = InkSittingMotion(null, 0, isClosing = false)
        motion.beat(1.0, 2.0)
        assertEquals(0.0, motion.gone, 0.0)
        motion.beat(10.0, 11.0, isClosing = true)
        assertEquals(0.5, motion.gone, 0.06)
        motion.beat(11.0, 12.5, fallen = 1, isClosing = true)
        assertEquals(1.0, motion.gone, 0.0)
        assertNull(motion.drop)
    }

    @Test
    fun `the moon dims while the guide speaks and not at once`() {
        val motion = InkSittingMotion(null, 0, isClosing = false)
        motion.beat(1.0, 2.0, isListening = true)
        assertTrue("${motion.voice}", motion.voice in 0.3..0.7)
        motion.beat(2.0, 4.0, isListening = true)
        assertEquals(1.0, motion.voice, 0.0)
        motion.beat(4.0, 7.0)
        assertEquals(0.0, motion.voice, 0.0)
    }

    // The clock

    /** Somebody sits for an hour, and a second clock or a faster one would warm the phone all that time. */
    @Test
    fun `it beats thirty times a second and only while the app is in front`() {
        compose.mainClock.autoAdvance = false
        val owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry.createUnsafe(this) }
        var isThere by mutableStateOf(true)
        var beats = 0
        val state = InkSittingPlace.State(InkSitting(InkPaper.LIGHT, 2000.0, 200.0, 20.0, null))
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                if (isThere) Box(Modifier.size(200.dp, 400.dp)) {
                    InkSittingStage(state, InkSittingPage(200, 400), InkBreath.STILL, 0, isListening = false, isClosing = false) {
                        beats += 1
                        compose.mainClock.currentTime / 1000.0
                    }
                }
            }
        }
        fun beatsIn(seconds: Int): Int {
            beats = 0
            compose.mainClock.advanceTimeBy(seconds * 1000L)
            return beats
        }
        beatsIn(1)
        assertTrue("$beats", beatsIn(10) in 280..305)
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        beatsIn(1)
        assertEquals("behind another app", 0, beatsIn(10))
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        assertTrue(beatsIn(10) in 280..305)
        isThere = false
        Snapshot.sendApplyNotifications()
        beatsIn(1)
        assertEquals("the sitting is over", 0, beatsIn(10))
    }

    /** The composed water at two moments of a held breath, and at the end of a breath out. */
    private fun moments(isStill: Boolean): List<Bitmap> {
        compose.mainClock.autoAdvance = false
        val state = InkSittingPlace.State(InkSitting(InkPaper.LIGHT, 2000.0, 200.0, 20.0, null), sheet().land, moon = InkPainter.reflection())
        var breath by mutableStateOf(InkBreath(BreathPhase.HOLD_IN, 0.0, 100.0))
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides isStill) {
                Box(Modifier.size(200.dp, 400.dp)) {
                    InkSittingStage(state, InkSittingPage(200, 400), breath, 0, isListening = false, isClosing = false) { compose.mainClock.currentTime / 1000.0 }
                }
            }
        }
        fun picture(): Bitmap {
            compose.mainClock.advanceTimeBy(1_500)
            val root = compose.onRoot().fetchSemanticsNode().root as ViewRootForTest
            return compose.runOnUiThread { Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888).also { root.view.draw(Canvas(it)) } }
        }
        return listOf(picture(), picture()) + run {
            breath = InkBreath(BreathPhase.EXHALE, compose.mainClock.currentTime / 1000.0 - 5, 5.0)
            Snapshot.sendApplyNotifications()
            picture()
        }
    }

    @Test
    fun `the breeze moves the moon`() {
        val (one, other) = moments(isStill = false)
        assertFalse(one.sameAs(other))
    }

    /** The system's setting for removed animations. */
    @Test
    fun `without motion the moon only gets darker`() {
        val (one, other, out) = moments(isStill = true)
        assertTrue("nothing moves", one.sameAs(other))
        val changed = (0 until 400).flatMap { y -> (0 until 200).filter { x -> one.getPixel(x, y) != out.getPixel(x, y) }.map { x -> x to y } }
        assertTrue("the breath can be seen", changed.size > 100)
        val moon = InkSitting(InkPaper.LIGHT, 2000.0, 200.0, 20.0, null).moon
        val reach = InkReflection.WIDTH / 2 * moon.radius / InkReflection.RADIUS / 5
        assertTrue("and only where the moon lies", changed.all { (x, _) -> abs(x - moon.x / 5) <= reach + 1 })
    }

    @Test
    fun `the date has its year when it is another one`() {
        var name: String? = null
        var none: String? = "?"
        val now = ZonedDateTime.now()
        val walked = now.minusYears(2).withMonth(10).withDayOfMonth(12).toInstant()
        compose.setContent {
            name = inkWaterName(walked)
            none = inkWaterName(null)
        }
        compose.waitForIdle()
        assertEquals("By the water of October 12, ${now.year - 2}", name)
        assertNull("the pond has no name", none)
    }
}
