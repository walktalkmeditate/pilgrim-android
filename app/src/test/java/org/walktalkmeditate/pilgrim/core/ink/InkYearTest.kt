// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.ui.ink.InkInvitationViewModel
import org.walktalkmeditate.pilgrim.ui.ink.InkJournal
import org.walktalkmeditate.pilgrim.ui.ink.InkYearPrint
import org.walktalkmeditate.pilgrim.ui.ink.InkYears

/** `UnitTests/Ink/InkYearTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkYearTest {
    @get:Rule val folder = TemporaryFolder()

    private fun date(year: Int, month: Int, day: Int): Instant = LocalDate.of(year, month, day).atTime(12, 0).toInstant(ZoneOffset.UTC)

    private fun walk(start: Instant, km: Double = 5.0, isReleased: Boolean = false) =
        EmakiWalk("$start-$km", start, start.plusSeconds(3600), km = km, isReleased = isReleased, line = if (isReleased) null else EmakiWalks.loop)

    private fun roll(vararg walks: EmakiWalk) = EmakiRoll(EmakiBook(walks.toList(), EmakiLedger(), EmakiWishes(), walks.last().end.plusSeconds(86400)), 0)

    private fun year(roll: EmakiRoll, year: Int = 2026) = InkYear.of(year, roll, emptyMap(), ZoneOffset.UTC)

    @Test
    fun `a year has its own walks only`() {
        val roll = roll(walk(date(2025, 12, 30)), walk(date(2026, 1, 2), 3.0), walk(date(2026, 1, 4), 9.0), walk(date(2026, 4, 20)), walk(date(2027, 1, 1)))
        assertEquals(listOf(2025, 2026, 2027), InkYear.years(roll.book, ZoneOffset.UTC))
        val year = checkNotNull(year(roll))
        assertEquals(3, year.walkCount)
        assertEquals(17.0, year.km, 0.0)
        assertEquals("the largest of its moon", 9.0, year.moons.first().water?.km)
        assertEquals("the empty moons between them hang, too", listOf(2, 0, 0, 0, 1), year.moons.map { it.walks })
        assertNull(year(roll, 2024))
    }

    /** Whatever leaves the phone must not show where a released walk went. */
    @Test
    fun `a released walk has no water`() {
        // As if its route had been left behind by mistake.
        val released = walk(date(2026, 3, 1), 30.0, isReleased = true).copy(line = EmakiWalks.loop)
        assertEquals(2.0, checkNotNull(year(roll(released, walk(date(2026, 3, 3), 2.0)))).moons[0].water?.km)
        val year = checkNotNull(year(roll(released, walk(date(2026, 3, 3), isReleased = true))))
        assertNull(year.moons[0].water)
        assertTrue(year.pages(InkPaper.LIGHT).all { it.waters.isEmpty() })
        assertEquals(2, year.walkCount)
    }

    @Test
    fun `it is a hanging scroll for one walk and for three hundred`() {
        assertEquals(1500.0, checkNotNull(year(roll(walk(date(2026, 6, 1))))).height, 0.0)
        val all = checkNotNull(year(roll(*Array(300) { walk(date(2026, 1, 1).plusSeconds((it * 86400 * 1.2).toLong())) })))
        assertTrue(all.moons.size in 12..14)
        assertTrue("${all.height}", all.height in 4000.0..5200.0)
        for (page in all.pages(InkPaper.LIGHT)) page.dots.zipWithNext { below, above -> assertTrue("no bead lies on another", above - below > 14) }
    }

    @Test
    fun `it is painted from the first moon up and not kept`() = runBlocking {
        val fakes = EmakiStudioFakes(folder.root)
        fakes.walks = List(12) { walk(date(2026, it + 1, 10)) }
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            val studio = fakes.studio()
            val journal = InkJournal(studio, scope)
            journal.open(date(2026, 12, 20))
            val years = InkYears(journal, studio)
            assertEquals(listOf(2026), years.state.value.all)
            years.look(2026, InkPaper.LIGHT)
            val year = checkNotNull(years.state.value.years[2026])
            assertEquals(1000 to year.height.toInt(), years.state.value.pictures[2026]?.let { it.width to it.height })
            assertEquals(setOf(2026), years.state.value.finished)
            assertEquals((0 until year.pageCount).toList(), fakes.pages.toList())
            val first = year.pages(InkPaper.LIGHT)[0]
            assertFalse("or it would push a page of the Journal out", fakes.shelf.hasPage(first, checkNotNull(EmakiShelf.key(first))))
            assertNull("a walk may be gone since then", studio.passingImage(first, edition = -1))
            val context = RuntimeEnvironment.getApplication()
            val picture = checkNotNull(years.state.value.pictures[2026])
            val bare = InkYearPrint.image(context, picture, InkPaper.LIGHT, words = null)
            assertEquals(picture.height + 120, bare.height)
            assertTrue(InkYearPrint.image(context, picture, InkPaper.LIGHT, "2026" to "12 walks").height > bare.height)
        } finally {
            scope.cancel()
            fakes.rest()
        }
    }

    /** A walk was deleted while they were open. */
    @Test
    fun `the years are read again when a walk is gone`() = runBlocking {
        val fakes = EmakiStudioFakes(folder.root)
        fakes.walks = listOf(walk(date(2025, 6, 10)), walk(date(2026, 6, 10)))
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            val studio = fakes.studio()
            val journal = InkJournal(studio, scope)
            journal.open(date(2026, 12, 20))
            val before = journal.state.value.edition
            val years = InkYears(journal, studio)
            assertEquals(listOf(2025, 2026), years.state.value.all)
            years.look(2026, InkPaper.LIGHT)
            fakes.shelf.forget(listOf(fakes.walks[0].start))
            fakes.walks = fakes.walks.drop(1)
            // The journal hears of it and reads by itself.
            withTimeout(10_000) { while (journal.state.value.edition == before) delay(10) }
            years.look(2026, InkPaper.LIGHT)
            assertEquals(listOf(2026), years.state.value.all)
            assertEquals(setOf(2026), years.state.value.finished)
        } finally {
            scope.cancel()
            fakes.rest()
        }
    }

    @Test
    fun `the Journal invites only once and not too early`() {
        assertTrue(InkInvitationViewModel.isDue(3, isOn = false, wasInvited = false))
        assertFalse(InkInvitationViewModel.isDue(2, isOn = false, wasInvited = false))
        assertFalse(InkInvitationViewModel.isDue(30, isOn = true, wasInvited = false))
        assertFalse(InkInvitationViewModel.isDue(30, isOn = false, wasInvited = true))
    }
}
