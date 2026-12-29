// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Nothing may stay over the app, and the setting is what was asked last. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkSwitchTest {
    private val asked = mutableListOf<Boolean>()

    private fun TestScope.switch(picture: suspend () -> Bitmap? = { Bitmap.createBitmap(40, 80, Bitmap.Config.ARGB_8888) }): InkSwitch {
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                delay(16)
                return onFrame(currentTime * 1_000_000)
            }
        }
        return InkSwitch(CoroutineScope(backgroundScope.coroutineContext + clock), picture)
    }

    /** Without motion, because the edge is worked out on another thread that this clock knows nothing of. */
    private fun InkSwitch.turn(isOn: Boolean) = turn(isOn, Offset.Zero, isStill = true) { asked += isOn }

    @Test
    fun `the picture of the page before goes away`() = runTest {
        val switch = switch()
        switch.turn(true)
        advanceTimeBy(100)
        assertNotNull(switch.cover)
        assertEquals(listOf(true), asked)
        advanceTimeBy(1_000)
        assertNull(switch.cover)
    }

    @Test
    fun `two quick touches end as asked last`() = runTest {
        val switch = switch()
        switch.turn(true)
        switch.turn(false)
        advanceTimeBy(2_000)
        assertEquals(listOf(true, false), asked)
        assertNull(switch.cover)
    }

    @Test
    fun `whoever leaves the app before the picture is taken finds it done`() = runTest {
        val switch = switch { awaitCancellation() }
        switch.turn(true)
        advanceTimeBy(100)
        assertEquals(emptyList<Boolean>(), asked)
        switch.finish()
        advanceUntilIdle()
        advanceTimeBy(100)
        assertEquals(listOf(true), asked)
        assertNull(switch.cover)
    }

    @Test
    fun `without a picture it only changes`() = runTest {
        val switch = switch { null }
        switch.turn(true)
        advanceTimeBy(100)
        assertEquals(listOf(true), asked)
        assertNull(switch.cover)
    }

    /** While one page gives way to another, both have a wish. */
    @Test
    fun `the clock follows the page that came last and is left as it was found`() {
        var isDark = false
        val wishes = ClockWishes({ isDark }) { isDark = it }
        val settings = ClockWishes.Wish()
        val path = ClockWishes.Wish()
        wishes.put(settings, false)
        wishes.put(path, true)
        wishes.put(settings, false)
        assertEquals(true, isDark)
        wishes.take(settings)
        assertEquals("the page that went has no say any more", true, isDark)
        wishes.take(path)
        assertEquals(false, isDark)
    }
}
