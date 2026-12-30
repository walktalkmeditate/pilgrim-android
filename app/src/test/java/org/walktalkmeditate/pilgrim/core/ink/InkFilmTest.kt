// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.LocalDate
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `UnitTests/Ink/InkFilmTests.swift` */
class InkFilmTest {
    private fun film(moons: Int) = InkFilm(
        InkYear(
            2026, List(moons) { InkYear.Moon(320 + it, it * 29.0 + 14, rule = null, water = null, trace = null, walks = 2, talkMinutes = 0.0) },
            sunElevation = 10.0, walkCount = moons * 2, km = 40.0,
        ),
    )

    @Test
    fun `a whole year takes half a minute and a short one is shorter`() {
        assertEquals(31.0, film(13).seconds, 1.0)
        assertEquals(17.5, film(6).seconds, 0.0)
        assertEquals(12.0, film(1).seconds, 0.0)
    }

    @Test
    fun `the walker is always in the picture and never jumps`() {
        for (moons in listOf(1, 2, 3, 13)) {
            val film = film(moons)
            var before = film.at(0.0)
            assertEquals(film.from, before.up, 0.0)
            for (frame in 1..(film.seconds * 30).toInt()) {
                val now = film.at(frame / 30.0)
                assertTrue(now.bottom >= 0 && now.bottom + now.height <= film.height + 0.001)
                assertTrue(now.left >= 0 && now.left + now.width <= 1000.001)
                assertTrue("$moons moons, frame $frame", now.x in now.left + 40..now.left + now.width - 40)
                assertTrue(now.up in now.bottom + 40..now.bottom + now.height - 200)
                assertTrue(now.up >= before.up && now.up - before.up < 9)
                assertTrue(abs(now.bottom - before.bottom) < 9)
                before = now
            }
            assertEquals(film.to, before.up, 0.001)
            assertEquals("at the end they tip their hat", InkWalker.STEPS + InkWalker.SEATS + InkWalker.GREETINGS, before.figure)
            assertEquals(1.0, before.closing, 0.0)
        }
    }

    @Test
    fun `the year is there at both ends and not on the way`() {
        val film = film(13)
        assertEquals("the first picture stands for the film", 1.0, film.at(0.0).opening, 0.0)
        assertEquals("what it came to is told at the end", 0.0, film.at(1.5).closing, 0.0)
        assertEquals(0.0, film.at(12.0).opening + film.at(12.0).closing, 0.0)
        assertTrue(film.at(film.seconds).closing > 0.99)
        assertTrue(film.at(4.0).day < film.at(20.0).day)
    }

    @Test
    fun `the window is lit around the turn of the year`() {
        for ((day, isLit) in listOf("2026-12-20" to false, "2026-12-21" to true, "2027-01-06" to true, "2027-01-07" to false, "2026-06-21" to false)) {
            assertEquals(day, isLit, InkFilm.isSeason(LocalDate.parse(day)))
        }
    }
}
