// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.data.practice.ZodiacSystem

/** `UnitTests/Emaki/EmakiBookTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiBookTest {
    private fun book(walks: List<EmakiWalk>, now: Int, ledger: EmakiLedger = EmakiLedger(), zodiac: ZodiacSystem? = null) =
        EmakiBook(walks, ledger, EmakiWishes(zodiac = zodiac), now = EmakiWalks.day(28.0, moon = now))

    private fun compositions(book: EmakiBook, before: Int = Int.MAX_VALUE): List<EmakiComposition> =
        book.leaves.filter { it.moon < before }.map { leaf -> book.composition(leaf) { listOf(RED) } }

    private fun month(book: EmakiBook, at: Int = 0) = compositions(book)[at].month

    /** A year of varied walks, moons 320 to 331. */
    private val year = (320 until 332).flatMap { moon ->
        EmakiWalks.moon(moon, count = 1 + moon * 7 % 9) { index ->
            copy(
                line = if (index % 2 == 0) EmakiWalks.loop else EmakiWalks.line,
                km = 3.0 + (index + moon) % 5,
                talkMinutes = (index * moon) % 50.0,
                climb = (index * 31 + moon * 17) % 160.0,
                photos = if (index % 3 == 0) listOf("photo") else emptyList(),
                temperature = moon % 12 * 3.0,
                mark = if (index == 1) EmakiMark.EXTRAORDINARY else null,
            )
        }
    }

    // --- every moon since the first walk ---

    @Test
    fun `every moon since the first walk has a leaf`() {
        val book = book(EmakiWalks.moon(320, count = 3) + EmakiWalks.moon(323, count = 2), now = 325)
        assertEquals((320..325).toList(), book.leaves.map { it.moon })
        assertEquals(listOf(3, 0, 0, 2, 0, 0), book.leaves.map { it.range.count() })
        assertEquals(listOf(true, true, true, true, true, false), book.leaves.map { it.isFinished })
        assertEquals(
            listOf(false, true, true, false, true, true),
            compositions(book).map { it.month.rule == EmakiRule.NO_WALKS },
        )
    }

    @Test
    fun `no walks is an empty book`() {
        assertTrue(book(emptyList(), now = 330).leaves.isEmpty())
    }

    @Test
    fun `finished moons are written into the ledger at once`() {
        assertEquals((320..330).toList(), book(year, now = 331).ledger.entries.keys.sorted())
    }

    @Test
    fun `a walk over the new moon belongs to the moon it began in`() {
        val walk = EmakiWalks.walk(LunationCalendar.lunation(330).end.minusSeconds(600))
        assertEquals(listOf(1, 0), book(listOf(walk), now = 331).leaves.map { it.range.count() })
    }

    @Test
    fun `neighboring moons never share a scene`() {
        val scenes = book(year, now = 331).leaves.map { it.scene }
        for ((a, b) in scenes.zipWithNext()) if (a != EmakiSceneKind.TREE) assertNotEquals(a, b)
        assertTrue(scenes.toSet().size > 3)
    }

    // --- what later changes may do ---

    @Test
    fun `later walks never change a finished moon`() {
        val early = year.filter { it.start < EmakiWalks.day(0.0, moon = 327) }
        val before = compositions(book(early, now = 327, zodiac = ZodiacSystem.Tropical), before = 327)
        assertEquals(before, compositions(book(year, now = 331, zodiac = ZodiacSystem.Tropical), before = 327))
    }

    @Test
    fun `a phone in another time zone paints the same moons`() {
        val home = TimeZone.getDefault()
        try {
            val painted = listOf("Pacific/Honolulu", "Pacific/Auckland").map { name ->
                TimeZone.setDefault(TimeZone.getTimeZone(name))
                compositions(book(year, now = 331, zodiac = ZodiacSystem.Tropical))
            }
            assertEquals(painted[0], painted[1])
        } finally {
            TimeZone.setDefault(home)
        }
    }

    @Test
    fun `archived walks leave no shape and the same scene`() {
        val before = book(year, now = 332)
        val after = book(year.map { it.archived() }, now = 332, ledger = before.ledger)
        assertEquals(before.leaves.dropLast(1).map { it.scene }, after.leaves.dropLast(1).map { it.scene })
        for (composition in compositions(after)) {
            assertTrue(composition.month.walks.isEmpty())
            assertNull(composition.month.visitor)
            assertEquals(0, composition.month.visits)
        }
    }

    /** Archiving adds a hill. The great tree must not turn from a pine into a willow for it. */
    @Test
    fun `archiving a walk leaves the same kind of tree`() {
        for (moon in 320 until 332) {
            val walks = EmakiWalks.moon(moon, count = 3)
            val before = book(walks, now = moon + 1)
            val after = book(listOf(walks[0].archived()) + walks.drop(1), now = moon + 1, ledger = before.ledger)
            assertEquals(EmakiSceneKind.TREE, before.leaves[0].scene)
            assertEquals(checkNotNull(month(before).tree) { "left to the brush" }, month(after).tree)
        }
    }

    @Test
    fun `the great tree is not always the same`() {
        val trees = (320 until 345).map { moon -> month(book(EmakiWalks.moon(moon, count = 2), now = moon)).tree }
        assertEquals(EmakiTree.entries.toSet(), trees.toSet())
    }

    @Test
    fun `a seek arrival blossoms on the great tree`() {
        val walks = EmakiWalks.moon(330, count = 1) { copy(seekArrivals = 1) }
        assertEquals(EmakiTree.BROAD, month(book(walks, now = 330)).tree)
    }

    @Test
    fun `archiving an earlier walk brings no new visitor`() {
        // The longest sit of all comes first, so moon 321 has no visitor.
        val walks = EmakiWalks.moon(320, count = 12) { index -> copy(sitMinutes = if (index == 0) 90.0 else 5.0) } +
            EmakiWalks.moon(321, count = 1) { copy(sitMinutes = 40.0) }
        val before = book(walks, now = 322)
        assertNull(before.leaves[1].visitor)
        assertNull(book(walks.drop(1), now = 322, ledger = before.ledger).leaves[1].visitor)
    }

    @Test
    fun `imported walks decide their moon again`() {
        val few = EmakiWalks.moon(320, count = 1)
        val before = book(few, now = 321)
        assertEquals(EmakiSceneKind.TREE, before.leaves[0].scene)
        val more = few + EmakiWalks.moon(320, count = 6) { copy(talkMinutes = 40.0) }
        val after = book(more, now = 321, ledger = before.ledger)
        assertEquals(EmakiSceneKind.FLOCK, after.leaves[0].scene)
        assertEquals(7, after.ledger.entries[320]?.walks?.size)
    }

    // --- what a painting is told ---

    @Test
    fun `a returning lake counts visits up to that moon`() {
        val walks = (320 until 323).flatMap { moon ->
            EmakiWalks.moon(moon, count = 3) { index -> copy(line = if (index < 2) EmakiWalks.loop else EmakiWalks.line) }
        }
        val months = compositions(book(walks, now = 322)).map { it.month }
        assertEquals(listOf(2, 4, 6), months.map { it.visits })
        assertEquals(listOf(1, 1, 1), months.map { it.returningWalk })
        assertEquals(months[0].walks[0].place, months[0].walks[1].place)
    }

    @Test
    fun `the zodiac shows only when wished`() {
        val walks = EmakiWalks.moon(330, count = 2)
        val without = month(book(walks, now = 330))
        val with = month(book(walks, now = 330, zodiac = ZodiacSystem.Sidereal))
        assertNull(without.sign)
        assertNull(without.element)
        assertNotNull(with.sign)
        assertNotNull(with.element)
    }

    @Test
    fun `a painting has at most three accents`() {
        val walks = EmakiWalks.moon(329, count = 12) + EmakiWalks.moon(330, count = 5) { index ->
            copy(
                line = EmakiWalks.loop,
                mark = if (index == 0) EmakiMark.EXTRAORDINARY else EmakiMark.TRANSFORMATIVE,
                seekArrivals = 1,
                honorArrival = true,
                km = 30.0,
            )
        }
        val last = compositions(book(walks, now = 330))[1]
        assertEquals(3, EmakiAccent.due(last.month, last.scene).size)
    }

    @Test
    fun `a photo that is gone leaves no flower`() {
        val book = book(EmakiWalks.moon(330, count = 1) { copy(photos = listOf("here", "gone")) }, now = 330)
        val month = book.composition(book.leaves[0]) { if (it == "here") listOf(RED) else null }.month
        assertEquals(listOf(listOf(RED)), month.walks[0].photos)
    }

    @Test
    fun `walkers in the south get their own season`() {
        fun day(latitude: Double) =
            month(book(EmakiWalks.moon(330, count = 3) { copy(latitude = latitude) }, now = 330)).dayOfYear
        assertEquals(182.0, abs(day(40.0) - day(-40.0)), 2.0)
    }

    /** A walker's place is never part of what is painted, cached or compared. */
    @Test
    fun `a composition holds no coordinates`() {
        val fixes = EmakiWalks.fixes(EmakiWalks.circle(), latitude = 40.123456, longitude = 7.654321)
        val walks = EmakiWalks.moon(330, count = 3) {
            copy(latitude = 40.123456, longitude = 7.654321, line = EmakiLine.of(fixes))
        }
        val text = Json.encodeToString(EmakiComposition.serializer(), compositions(book(walks, now = 330))[0])
        assertFalse("40.12" in text)
        assertFalse("7.65" in text)
    }

    @Test
    fun `a busy moon paints from sixty walks`() {
        val walks = List(60) { index ->
            EmakiWalks.walk(EmakiWalks.day(0.1 + index * 0.45, moon = 330)) {
                copy(line = if (index % 2 == 0) EmakiWalks.loop else EmakiWalks.line)
            }
        }
        assertNotNull(EmakiPainter.paint(compositions(book(walks, now = 330))[0]))
    }

    private companion object {
        val RED = listOf(214.0, 78.0, 62.0)
    }
}
