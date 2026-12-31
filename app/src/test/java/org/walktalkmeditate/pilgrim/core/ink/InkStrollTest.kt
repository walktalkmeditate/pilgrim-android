// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes

/** `UnitTests/Ink/InkStrollTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkStrollTest {
    @Test
    fun `the hat comes off while they are held and goes back on`() {
        var greeting = InkGreeting()
        assertEquals(0, greeting.picture)
        assertEquals("one tap, however long they are held", 1, (0 until 60).count { greeting.pass(0.02, isHeld = true) })
        assertEquals(InkWalker.GREETINGS, greeting.picture)
        repeat(60) { greeting.pass(0.02, isHeld = false) }
        assertEquals(0.0, greeting.amount, 0.0)
        greeting = InkGreeting()
        repeat(5) { greeting.pass(0.02, isHeld = true) }
        assertFalse("a short touch is not enough", greeting.isUnderstood)
    }

    @Test
    fun `they walk evenly and slow down to listen and come to an end`() {
        val stroll = InkStroll()
        val gone = (0 until 600).sumOf { stroll.step(1 / 60.0, isListening = false) }
        assertEquals(InkStroll.PACE, stroll.speed, 0.1)
        assertEquals("slower only at the beginning", InkStroll.PACE * 10, gone, InkStroll.PACE)
        repeat(600) { stroll.step(1 / 60.0, isListening = true) }
        assertEquals(InkStroll.LISTENING, stroll.speed, 0.1)
        assertFalse(stroll.isOver)
        repeat(1800) { stroll.step(1.0, isListening = false) }
        assertTrue(stroll.isOver)
    }

    @Test
    fun `they stop to listen only where something was said`() {
        val walks = EmakiWalks.moon(330, 6) { copy(line = EmakiWalks.loop, talkMinutes = if (it % 2 == 0) 4.0 else 0.0, isReleased = it == 4) }
        val land = InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), EmakiWalks.day(28.0, 330)))
        val places = land.places
        assertEquals(places[2].walk.id, InkStroll.said(places[2].up + 20, land)?.walk?.id)
        assertNull(InkStroll.said(places[3].up + 20, land))
        assertNull("archived", InkStroll.said(places[4].up, land))
        assertNull("not there yet", InkStroll.said(places[2].up + 140, land))
        assertEquals(places[2].walk.id, InkStroll.older(places[3].up, land)?.walk?.id)
        assertNull(InkStroll.older(places[0].up, land))
    }

    @Test
    fun `what is heard is never long and needs no sound`() {
        val long = InkPassing.Recording("a.wav", 2500.0, " The hills. ")
        val silent = InkPassing.Recording("gone.wav", 30.0, null)
        fun passing(all: List<InkPassing.Recording>, isHeard: Boolean = true) = InkPassing.of(all, isHeard, { it }) { it != "gone.wav" }
        assertEquals(InkPassing("a.wav", "The hills.", InkPassing.LONGEST), passing(listOf(silent, long)))
        val read = checkNotNull(passing(listOf(long), isHeard = false))
        assertNull("with Sounds off there are only the words", read.path)
        assertTrue(read.seconds < 3)
        assertNull(passing(listOf(silent)))
        assertNull(passing(listOf(InkPassing.Recording("b.wav", 9.0, null)), isHeard = false))
    }

    @Test
    fun `the greeting is painted on every paper`() {
        for (paper in InkPaper.entries) {
            val frames = InkWalker.paintGreeting(paper, isNight = false)
            assertEquals(InkWalker.GREETINGS, frames.size)
            assertEquals(InkWalker.WIDE, frames[0].width)
            assertFalse(frames.first().sameAs(frames.last()))
        }
    }
}
