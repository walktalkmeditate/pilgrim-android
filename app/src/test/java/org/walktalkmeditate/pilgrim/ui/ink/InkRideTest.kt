// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWay

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkRideTest {
    @get:Rule val compose = createComposeRule()

    private val list = LazyListState()
    private val isTouched = mutableStateOf(false)
    private val rests = mutableListOf<InkSide>()
    private lateinit var ride: InkRide
    private lateinit var scope: CoroutineScope

    /** A page is 300 pixels wide here, and the screen 600 high. */
    private fun show(isStill: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            scope = androidx.compose.runtime.rememberCoroutineScope()
            ride = remember { InkRide(list, InkWay(InkToday.Room(1400.0, 2000.0, 100.0), last = 20_000.0), unit = 0.3f, foot = 600, first = 300, page = 450, isStill) }
            LaunchedEffect(ride) { ride.settle({ isTouched.value }) { rests += it } }
            with(density) {
                LazyColumn(Modifier.size(300.toDp(), 600.toDp()), list) {
                    item { Spacer(Modifier.height(600.toDp())) }
                    item { Spacer(Modifier.height(300.toDp())) }
                    items(20) { Spacer(Modifier.height(450.toDp())) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun pull(pixels: Float) {
        isTouched.value = true
        scope.launch { list.scrollBy(pixels) }
        compose.waitForIdle()
    }

    private fun letGo() {
        isTouched.value = false
        compose.waitForIdle()
    }

    /** It once went on forever here, and the app stood still. */
    @Test(timeout = 60_000)
    fun `let go in between it goes to the nearer place`() {
        show()
        pull(200f)
        assertEquals(200 / 0.3, ride.position, 0.01)
        letGo()
        assertEquals(0.0, ride.position, 0.01)
        assertEquals(InkSide.PATH, rests.last())
        pull(400f)
        letGo()
        assertEquals(2000.0, ride.position, 0.01)
        assertEquals(InkSide.JOURNAL, rests.last())
    }

    @Test(timeout = 60_000)
    fun `it stays anywhere in the Journal`() {
        show()
        pull(1500f)
        letGo()
        assertEquals(5000.0, ride.position, 0.01)
        assertEquals(InkSide.JOURNAL, rests.last())
    }

    private fun fling(speed: Float) {
        scope.launch {
            list.scroll {
                val throws = ride.fling(ScrollThrough, splineBasedDecay(Density(1f)))
                with(throws) { performFling(speed) }
            }
        }
        compose.waitForIdle()
    }

    /** Stands for the list's own way of coming to rest. */
    private object ScrollThrough : FlingBehavior {
        override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
            scrollBy(initialVelocity / 2)
            return 0f
        }
    }

    @Test(timeout = 60_000)
    fun `a throw ends in one of the two places`() {
        show()
        pull(280f)
        fling(700f)
        assertEquals(2000.0, ride.position, 1.0)
        pull(900f)
        fling(-6000f)
        assertEquals("a throw up through the Journal ends at its top", 2000.0, ride.position, 1.0)
        pull(-30f)
        fling(-4000f)
        assertEquals(0.0, ride.position, 1.0)
        pull(30f)
        fling(9000f)
        assertTrue("a strong one goes on through the Journal", ride.position > 5000)
    }

    @Test(timeout = 60_000)
    fun `without animations there is mist and no ride`() {
        show(isStill = true)
        compose.mainClock.autoAdvance = false
        scope.launch { ride.go(InkSide.JOURNAL) }
        compose.mainClock.advanceTimeBy(200)
        assertTrue(ride.mist.value > 0)
        assertEquals(0.0, ride.position, 0.01)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(2000.0, ride.position, 0.01)
    }

    @Test(timeout = 60_000)
    fun `the ride goes all the way`() {
        show()
        scope.launch { ride.go(InkSide.JOURNAL) }
        compose.waitForIdle()
        assertEquals(2000.0, ride.position, 0.01)
        scope.launch { ride.go(InkSide.PATH) }
        compose.waitForIdle()
        assertEquals(0.0, ride.position, 0.01)
    }

    @Test(timeout = 60_000)
    fun `from far down mist takes its place`() {
        show()
        pull(4000f)
        letGo()
        compose.mainClock.autoAdvance = false
        scope.launch { ride.go(InkSide.PATH) }
        compose.mainClock.advanceTimeBy(200)
        assertTrue(ride.mist.value > 0)
        assertTrue("still far down", ride.position > 5000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0.0, ride.position, 0.01)
        assertEquals(0f, ride.mist.value)
    }
}
