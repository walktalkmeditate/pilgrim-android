// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A finished moon loses the shapes of walks archived later, and nothing else
 * (`UnitTests/Emaki/EmakiArchivingTests.swift:5@6b112a5`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmakiArchivingTest {
    private fun book(walks: List<EmakiWalk>, ledger: EmakiLedger = EmakiLedger(), now: Int = 336) =
        EmakiBook(walks, ledger, EmakiWishes(), now = EmakiWalks.day(28.0, moon = now))

    private fun month(moon: Int, book: EmakiBook) = book.composition(book.leaves.first { it.moon == moon }) { null }.month

    private fun List<EmakiWalk>.archived() = map { it.archived() }

    @Test
    fun `a night of lanterns stays dark`() {
        val home = EmakiWalks.moon(330, count = 3)
        val trip = (10 until 14).map { EmakiWalks.walk(EmakiWalks.hour(0.0, day = it, moon = 330, longitude = 170.0), longitude = 170.0) }
        val before = book(home + trip)
        assertEquals(EmakiSceneKind.LANTERNS, before.leaves[0].scene)
        for (after in listOf(book(home, before.ledger), book(home + trip.archived(), before.ledger))) {
            assertEquals(EmakiSceneKind.LANTERNS, after.leaves[0].scene)
            assertTrue(month(330, after).sunElevation < EmakiAlmanac.NIGHT)
        }
    }

    @Test
    fun `an eclipse and a solstice survive archiving`() {
        val eclipse = EmakiWalks.walk(Instant.parse("2026-03-03T09:00:00Z"))
        val solstice = EmakiWalks.walk(Instant.parse("2026-12-21T21:00:00Z"))
        val last = EmakiWalks.moonOf(solstice.start)
        for (walks in listOf(listOf(eclipse, solstice), listOf(eclipse, solstice).archived())) {
            val book = book(walks, now = last)
            assertEquals(EmakiRule.ECLIPSE, month(EmakiWalks.moonOf(eclipse.start), book).rule)
            assertTrue(month(last, book).winterSolstice)
        }
    }

    /** The goose came for a walk that is still there. Archived walks have no climb or place, so on paper others are now rarer. */
    @Test
    fun `archiving old walks leaves later visitors alone`() {
        val old = EmakiWalks.moon(330, count = 12) { copy(climb = 90.0, temperature = 15.0) }
        val long = EmakiWalks.moon(331, count = 1) { copy(km = 4.0, climb = 80.0) }
        val before = book(old + long)
        assertEquals(EmakiVisitor.GOOSE, before.leaves[1].visitor)
        assertEquals(EmakiVisitor.GOOSE, book(old.archived() + long, before.ledger).leaves[1].visitor)
        assertNull("its own walk is gone", book(old + long.archived(), before.ledger).leaves[1].visitor)
    }

    @Test
    fun `archiving old walks leaves later accents alone`() {
        val old = (330 until 333).flatMap { moon ->
            EmakiWalks.moon(moon, count = 2) { copy(mark = EmakiMark.EXTRAORDINARY, seekArrivals = 1) }
        }
        val rich = EmakiWalks.moon(333, count = 4) { index ->
            copy(
                mark = if (index == 0) EmakiMark.EXTRAORDINARY else EmakiMark.TRANSFORMATIVE,
                seekArrivals = 1,
                honorArrival = true,
                talkMinutes = 35.0,
                line = EmakiWalks.loop,
            )
        }
        val before = book(old + rich)
        val after = book(old.archived() + rich, before.ledger)
        fun earned(book: EmakiBook) = month(333, book).walks.map { Triple(it.mark, it.seekArrivals, it.honorArrival) }
        assertEquals(earned(before), earned(after))
    }

    @Test
    fun `the great tree stays a pine without the peaceful walk`() {
        for (moon in 330 until 336) {
            val walks = EmakiWalks.moon(moon, count = 2) { index -> copy(mark = if (index == 0) EmakiMark.PEACEFUL else null) }
            val before = book(walks)
            assertEquals(EmakiSceneKind.TREE, before.leaves[0].scene)
            assertEquals(EmakiTree.PINE, month(moon, before).tree)
            assertEquals(EmakiTree.PINE, month(moon, book(listOf(walks[0].archived(), walks[1]), before.ledger)).tree)
        }
    }

    @Test
    fun `the great tree does not become a pine when its blossom is archived`() {
        val walks = EmakiWalks.moon(330, count = 2) { index ->
            copy(seekArrivals = if (index == 0) 1 else 0, mark = if (index == 1) EmakiMark.PEACEFUL else null)
        }
        val before = book(walks)
        assertEquals(EmakiTree.BROAD, month(330, before).tree)
        assertEquals(EmakiTree.BROAD, month(330, book(listOf(walks[0].archived(), walks[1]), before.ledger)).tree)
    }

    @Test
    fun `the season stays after a trip south is archived`() {
        val home = EmakiWalks.moon(330, count = 1)
        val trip = (10 until 12).map { EmakiWalks.walk(EmakiWalks.hour(12.0, day = it, moon = 330), latitude = -40.0) }
        val before = book(home + trip)
        val after = book(home + trip.archived(), before.ledger)
        assertEquals(month(330, before).dayOfYear, month(330, after).dayOfYear, 0.0)
        assertEquals(month(330, before).tree, month(330, after).tree)
    }

    @Test
    fun `a solstice abroad is still winter when archived`() {
        val june = Instant.parse("2026-06-21T12:00:00Z")
        val moon = EmakiWalks.moonOf(june)
        val home = EmakiWalks.moon(moon, count = 1)
        val trip = List(3) { EmakiWalks.walk(june.plusSeconds(it * 3600L), latitude = -40.0) }
        val before = book(home + trip, now = moon + 1)
        assertTrue(month(moon, before).winterSolstice)
        assertTrue(month(moon, book(home + trip.archived(), before.ledger, now = moon + 1)).winterSolstice)
    }

    /** Marks can be given to old walks, and what a walk earns must show. */
    @Test
    fun `a mark given later shows`() {
        for (moon in 330 until 336) {
            val walks = EmakiWalks.moon(moon, count = 2)
            val marked = listOf(walks[0].copy(mark = EmakiMark.TRANSFORMATIVE), walks[1])
            val after = month(moon, book(marked, book(walks).ledger))
            assertEquals(EmakiMark.TRANSFORMATIVE, after.walks[0].mark)
            assertEquals("only this one can turn red", EmakiTree.BROAD, after.tree)
        }
    }

    @Test
    fun `marks given later still leave three accents`() {
        val walks = EmakiWalks.moon(330, count = 4) { index ->
            copy(line = EmakiWalks.loop, seekArrivals = if (index == 0) 1 else 0, honorArrival = index == 1)
        }
        val marked = walks.take(2) + walks[2].copy(mark = EmakiMark.TRANSFORMATIVE) + walks[3].copy(mark = EmakiMark.EXTRAORDINARY)
        val after = book(marked, book(walks).ledger)
        assertEquals(3, EmakiAccent.due(month(330, after), after.leaves[0].scene).size)
    }

    /** With the date of a walk, an exact height of the sun would tell roughly where it was. */
    @Test
    fun `the ledger keeps the sun in whole degrees`() {
        val sun = book(EmakiWalks.moon(330, count = 1)).ledger.entries.getValue(330).sun
        assertEquals(0.0, sun % 1, 0.0)
    }

    // --- seats ---

    /** Walks of a year in many places, in day and night, some without a location. */
    private val journey = (320 until 330).flatMap { moon ->
        List(3 + moon % 6) { index ->
            val longitude = listOf(0.0, 170.0, -120.0)[(moon + index) % 3]
            val start = EmakiWalks.hour(((index * 7 + moon) % 24).toDouble(), day = 2 + index * 3, moon = moon, longitude = longitude)
            val around = EmakiWalks.circle(east = (index + moon) % 4 * 5000.0)
            EmakiWalks.walk(start, latitude = 40.0.takeIf { index != 1 }, longitude = longitude.takeIf { index != 1 }) {
                copy(
                    line = EmakiLine.of(EmakiWalks.fixes(around, longitude = longitude)),
                    km = 3.0 + (index * moon) % 9,
                    sitMinutes = (index * moon) % 40.0,
                )
            }
        }
    }

    @Test
    fun `archiving leaves every other finished moon as it was`() {
        val before = book(journey, now = 330)
        for (moon in listOf(320, 323, 327)) {
            val now = journey.map { if (EmakiWalks.moonOf(it.start) == moon) it.archived() else it }
            val after = book(now, before.ledger, now = 330)
            for (leaf in before.leaves.filter { it.isFinished && it.moon != moon }) {
                assertEquals("moon ${leaf.moon} after archiving $moon", month(leaf.moon, before), month(leaf.moon, after))
            }
        }
    }

    @Test
    fun `archiving keeps the seats of the others`() {
        val walks = EmakiWalks.moon(330, count = 4) { index ->
            copy(line = EmakiLine.of(EmakiWalks.fixes(EmakiWalks.circle(east = if (index == 3) 0.0 else index * 5000.0))))
        }
        val before = book(walks)
        val after = month(330, book(listOf(walks[0], walks[1].archived()) + walks.drop(2), before.ledger))
        assertEquals(listOf(0, 1, 2, 3), month(330, before).walks.map { it.seat })
        assertEquals(listOf(0, 2, 3), after.walks.map { it.seat })
        assertEquals(4, after.seats)
        assertEquals("the newest walk's lake comes last", listOf(2, 0, 1, 2), month(330, before).walks.map { it.place })
        assertEquals(listOf(2, 1, 2), after.walks.map { it.place })
        assertEquals(3, after.places)
    }

    /** A walk archived before its moon ended never had a seat. */
    @Test
    fun `a walk archived earlier has no seat`() {
        val walks = EmakiWalks.moon(330, count = 3)
        val month = month(330, book(listOf(walks[0].archived()) + walks.drop(1)))
        assertEquals(listOf(0, 1), month.walks.map { it.seat })
        assertEquals(2, month.seats)
    }

    @Test
    fun `visits to a lake stay without the old walks`() {
        val old = EmakiWalks.moon(330, count = 6) { copy(line = EmakiWalks.loop) }
        val home = EmakiWalks.moon(331, count = 2) { copy(line = EmakiWalks.loop) }
        val before = book(old + home)
        assertEquals(8, month(331, before).visits)
        assertEquals(8, month(331, book(old.archived() + home, before.ledger)).visits)
        val after = month(331, book(old + home[0] + home[1].archived(), before.ledger))
        assertEquals(0, after.returningWalk)
        assertEquals(8, after.visits)
        assertEquals(0, month(331, book(old + home.archived(), before.ledger)).visits)
    }

    @Test
    fun `imported old walks leave later visitors alone`() {
        val walks = EmakiWalks.moon(330, count = 12) + EmakiWalks.moon(331, count = 1) { copy(km = 9.0) }
        val before = book(walks)
        val older = EmakiWalks.moon(320, count = 5) { copy(km = 30.0) }
        assertEquals(EmakiVisitor.GOOSE, before.leaves[1].visitor)
        assertEquals(EmakiVisitor.GOOSE, month(331, book(older + walks, before.ledger)).visitor)
    }

    /** The sky where it was dawn: without the walk's own longitude it would be the day of the eclipse. */
    @Test
    fun `an eclipse does not come with archiving`() {
        val trip = EmakiWalks.walk(Instant.parse("2026-03-03T20:00:00Z"), longitude = 170.0)
        val moon = EmakiWalks.moonOf(trip.start)
        val home = EmakiWalks.moon(moon - 1, count = 1)
        val before = book(home + trip)
        assertNull(month(moon, before).rule)
        assertNull(month(moon, book(home + trip.archived(), before.ledger)).rule)
    }

    @Test
    fun `released walks keep their night and nothing else of the sun`() {
        val trip = listOf(0.0, 12.0).map { EmakiWalks.walk(EmakiWalks.hour(it, day = 5, moon = 330, longitude = 170.0), longitude = 170.0) }
        val home = EmakiWalks.moon(329, count = 1)
        val after = book(home + trip.archived(), book(home + trip).ledger)
        assertEquals(listOf(-12.0, 12.0), month(330, after).released.map { it.sunElevation })
    }

    @Test
    fun `a visitor belongs to the walk it came for`() {
        val walks = EmakiWalks.moon(330, count = 12) + EmakiWalks.moon(331, count = 3) { index -> copy(km = if (index == 1) 9.0 else 3.0) }
        assertEquals(1, month(331, book(walks)).visitorWalk)
    }

    /** Five shooting stars need a dark sky. By day they would only keep something else from showing. */
    @Test
    fun `stars fall only in a dark sky`() {
        val night = EmakiWalks.walk(Instant.parse("2026-08-13T00:30:00Z"))
        val moon = EmakiWalks.moonOf(night.start)
        val days = (1L until 4).map { day ->
            EmakiWalks.walk(night.start.minus(Duration.ofDays(day)).plusSeconds(41_400)) { copy(talkMinutes = 45.0) }
        }
        assertTrue(month(moon, book(listOf(night))).meteors)
        assertFalse(month(moon, book(days + night)).meteors)
    }
}
