// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarker
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMark
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRule
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.emaki.archived
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar

/** `UnitTests/Ink/InkLandTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkLandTest {
    private val now: Instant = EmakiWalks.day(28.0, MOON)

    private fun book(walks: List<EmakiWalk>) = EmakiBook(walks, EmakiLedger(), EmakiWishes(), now)
    private fun land(walks: List<EmakiWalk>, stretch: Double = 1.0) = InkLand.of(book(walks), stretch)
    private fun walks(count: Int, moon: Int = MOON) =
        EmakiWalks.moon(moon, count) { index -> copy(line = if (index % 2 == 0) EmakiWalks.loop else EmakiWalks.line) }

    @Test
    fun `without walks there is no land`() {
        assertEquals(0.0, land(emptyList()).height, 0.0)
        assertEquals(0, land(emptyList()).pageCount)
    }

    private fun noon(day: String): Instant = Instant.parse(day + "T12:00:00Z")

    /** A walk each week of June, three of them around the solstice, and one in July. */
    private fun summer(latitude: Double = 40.0): InkLand {
        val walks = listOf("2026-06-07", "2026-06-14", "2026-06-20", "2026-06-21", "2026-06-22", "2026-07-05").mapIndexed { index, day ->
            EmakiWalks.walk(noon(day), latitude = latitude) { copy(line = if (index % 2 == 0) EmakiWalks.loop else EmakiWalks.line) }
        }
        return InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), noon("2026-07-08")))
    }

    @Test
    fun `only the first walk of a solstice has its sun`() {
        val land = summer()
        val solstice = SeasonalMarker.SummerSolstice
        assertEquals(listOf(null, null, solstice, solstice, solstice, null), land.places.map { it.turning })
        assertEquals(listOf(solstice), land.suns.map { it.turning })
        assertEquals("across the trail from its walk", if (land.places[2].isLeft) 1000.0 else 0.0, land.suns[0].x, 0.0)
        assertTrue(abs(land.suns[0].up - land.places[2].up) < 120)
    }

    /** Somebody may walk on that day alone, year after year. */
    @Test
    fun `the same day of another year has its own sun`() {
        val walks = listOf("2025-12-21", "2026-12-21").map { EmakiWalks.walk(noon(it)) { copy(line = EmakiWalks.loop) } }
        val land = InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), noon("2026-12-30")))
        assertEquals(listOf(SeasonalMarker.WinterSolstice, SeasonalMarker.WinterSolstice), land.suns.map { it.turning })
    }

    @Test
    fun `in the south June is winter`() {
        assertEquals(listOf(SeasonalMarker.WinterSolstice), summer(latitude = -40.0).suns.map { it.turning })
    }

    /** Pages are kept by what is on them, and nobody should have to wait for all of them again. */
    @Test
    fun `a page without a turning does not know of any`() {
        val land = summer()
        val sun = land.suns[0]
        for (number in 0 until land.pageCount) {
            val page = land.page(number, InkPaper.LIGHT)
            assertEquals(page.suns.isNotEmpty(), Json.encodeToString(InkPage.serializer(), page).contains("suns"))
            if (page.bottom < sun.up && page.top > sun.up) assertEquals(1, page.suns.size)
        }
        assertFalse(Json.encodeToString(InkPage.serializer(), land(walks(3)).page(0, InkPaper.LIGHT)).contains("suns"))
    }

    @Test
    fun `the sign of a solstice stands clear of words and water`() {
        val days = listOf("2026-05-30", "2026-06-07", "2026-06-14", "2026-06-21", "2026-06-29", "2026-07-05")
        for (stretch in listOf(1.0, 1.8)) for (first in 0..1) {
            val walks = days.drop(first).map { day ->
                EmakiWalks.walk(noon(day)) { copy(line = EmakiWalks.loop, km = 14.0, intention = "a long walk to the sea and back") }
            }
            val land = InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), noon("2026-07-08")), stretch)
            val sign = land.suns[0].sign
            for (words in land.words) if (words.left < sign.right && words.right > sign.left) {
                assertFalse("stretch $stretch", words.bottom < sign.top && words.top > sign.bottom)
            }
            for (place in land.places) if (place.x - place.width / 2 < sign.right && place.x + place.width / 2 > sign.left) {
                assertFalse("stretch $stretch", place.up - place.half < sign.top && place.up + place.half > sign.bottom)
            }
        }
    }

    @Test
    fun `a full moon gets more land and not smaller walks`() {
        val few = land(walks(14))
        val many = land(walks(28))
        assertEquals(28, many.places.size)
        assertTrue(many.height > few.height + 14 * 200)
        many.places.zipWithNext().forEach { (older, newer) -> assertTrue(newer.up - older.up >= 200) }
    }

    @Test
    fun `a short land still fills the screen`() {
        val land = land(walks(1))
        assertTrue(land.height >= 2400)
        assertTrue("the walk is near the top, where the Journal opens", land.places[0].up > land.height - 600)
    }

    @Test
    fun `there is land behind the clock and the bar`() {
        for (count in 1..12) land(walks(count)).let { assertTrue(it.pageCount * InkPage.HEIGHT >= it.height + 500) }
    }

    /** The list ends where the land does, or the trail would not meet that of Path. */
    @Test
    fun `the top page reaches the clock and none lies above it`() {
        for (count in 1..29) for (clock in listOf(53.0, 154.0)) {
            val land = land(walks(count))
            val top = land.topPage(clock)
            assertTrue("$count", (top + 1) * InkPage.HEIGHT >= land.height + clock)
            assertTrue("$count", top * InkPage.HEIGHT < land.height + clock)
        }
    }

    /** The land runs on behind the bar, and the words of the first walk must not. */
    @Test
    fun `the first walk stands clear of the bar`() {
        for (stretch in listOf(1.0, 1.8)) assertTrue(land(walks(20), stretch).words.minOf { it.bottom } > 240)
    }

    /** Somebody who sits down at a walk must not hide its date. */
    @Test
    fun `the words are clear of the walker and on the page`() {
        for (count in 1..29) {
            val land = land(EmakiWalks.moon(MOON - count % 7, count) { copy(line = null) })
            for (place in land.places) {
                val middle = land.wordsMiddle(place)
                assertTrue("$count: $middle", middle - 150 >= 12 && middle + 150 <= 988)
                assertTrue("$count", abs(middle - land.trail(place.up)) - 150 >= 42)
            }
        }
    }

    @Test
    fun `the trail begins at a house`() {
        assertNull(land(emptyList()).door)
        for ((count, stretch) in listOf(1 to 1.0, 20 to 1.0, 20 to 1.8)) {
            val land = land(walks(count), stretch)
            val door = checkNotNull(land.door)
            assertTrue("the first walk and its words stand above the roof", door.up + 170 < land.words[0].bottom - 20)
            assertTrue("the trail goes by, and not through it", abs(door.x - land.trail(door.up)) > 120)
            assertTrue(door.x in 140.0..860.0)
            assertEquals(door.bend, land.page(0, InkPaper.LIGHT).trailFrom, 0.0)
            assertNotNull(land.page(0, InkPaper.LIGHT).door)
            assertNull(land.page(1, InkPaper.LIGHT).door)
        }
    }

    /** Paper that ages with every moon would be painted again with every moon. */
    @Test
    fun `a new moon ages only the pages at the borders`() {
        val years = (0 until 30).flatMap { EmakiWalks.moon(MOON - 29 + it, 2) { copy(line = EmakiWalks.loop) } }
        val before = land(years)
        val after = InkLand.of(EmakiBook(years + walks(2, MOON + 1), EmakiLedger(), EmakiWishes(), EmakiWalks.day(28.0, MOON + 1)))
        val ages = generateSequence(before.height) { it - 50 }.takeWhile { it >= 0 }
            .map { before.page(minOf(before.pageCount - 1, (it / InkPage.HEIGHT).toInt()), InkPaper.LIGHT).age(it) }.toList()
        assertEquals(0.0, ages.first(), 0.01)
        assertEquals(2.0, ages.last(), 0.01)
        assertEquals(ages.sorted(), ages)
        val same = (0 until before.pageCount - 2).count { before.page(it, InkPaper.LIGHT) == after.page(it, InkPaper.LIGHT) }
        assertTrue("$same of ${before.pageCount}", same > before.pageCount * 2 / 3)
    }

    @Test
    fun `pages agree about the age where they meet`() {
        val land = land((0 until 80).flatMap { EmakiWalks.moon(MOON - 79 + it, 1) })
        // The ragged border reaches 150 beyond its page.
        for (number in 1 until land.pageCount) for (step in -4..4) {
            val up = number * InkPage.HEIGHT + step * 50
            assertEquals(land.page(number, InkPaper.LIGHT).age(up), land.page(number - 1, InkPaper.LIGHT).age(up), 0.001)
        }
        assertEquals("and no older than that", 5.0, land.page(0, InkPaper.LIGHT).age(100.0), 0.001)
    }

    /** Emaki decides it once, when the moon ends. */
    @Test
    fun `a rare moon keeps its rule here`() {
        val rare = (280 until MOON).first { EmakiAlmanac.isBlueMoon(LunationCalendar.lunation(it), longitude = 0.0) }
        val book = EmakiBook(walks(3, rare - 1) + walks(3, rare) + walks(3, rare + 1), EmakiLedger(), EmakiWishes(), EmakiWalks.day(28.0, rare + 1))
        val land = InkLand.of(book)
        val blue = land.moons.first { it.index == rare }
        assertEquals(EmakiRule.BLUE_MOON, blue.rule)
        assertNull(land.moons.last().rule)
        val rares = (0 until land.pageCount).flatMap { land.page(it, InkPaper.LIGHT).rares }.toSet()
        assertEquals(setOf(InkPage.Rare(EmakiRule.BLUE_MOON, blue.foot, blue.top)), rares)
    }

    /** The branch keeps clear of them. */
    @Test
    fun `every walk and every moon has its words`() {
        val land = land(walks(3, MOON - 2) + walks(2))
        assertEquals("and the house has its own", land.places.size + land.moons.size + 1, land.words.size)
        for (moon in land.moons.filter { it.hasSky && !it.isMoonLeft }) assertTrue(land.words.any { it.top == moon.title && it.right > InkBranch.REACH })
    }

    /** The page above lies over the one below, and would cover what reaches up into it. */
    @Test
    fun `the page with a walk's words has their top`() {
        val land = land((MOON - 9..MOON).flatMap { moon -> EmakiWalks.moon(moon, 27) { copy(line = null) } })
        val pages = (0 until land.pageCount).map { land.placesOn(it) }
        assertEquals("each walk is on one page", land.places.indices.toList(), pages.flatten().sorted())
        pages.forEachIndexed { page, places ->
            for (index in places) assertTrue(land.words[index].top < (page + 1) * InkPage.HEIGHT)
        }
    }

    /** A ridge through a date makes it hard to read. */
    @Test
    fun `no ridge runs through the words`() {
        for (stretch in listOf(1.0, 1.8)) for (count in listOf(1, 6, 15, 28)) {
            val older = EmakiWalks.moon(MOON - 1, count) { index -> copy(line = if (index % 3 == 0) EmakiWalks.loop else null) }
            val land = land(older + walks(9), stretch)
            val hills = (0 until land.pageCount).flatMap { land.page(it, InkPaper.LIGHT).hills }
            assertTrue(hills.size > count / 2)
            // A moon's name stands in its own sky, with mountains around it.
            val inSky = land.moons.filter { it.hasSky }.map { it.title }
            for (words in land.words.filter { it.top !in inSky }) for (hill in hills) {
                val crest = hill.crest(words.left..words.right) ?: continue
                assertFalse("$count walks, words at ${words.top}, hill at ${hill.base}", crest.start <= words.top && crest.endInclusive >= words.bottom)
            }
        }
    }

    @Test
    fun `larger words get more land`() {
        val walks = walks(5)
        val usual = land(walks)
        val large = land(walks, stretch = 1.8)
        assertTrue(large.places[3].up - large.places[2].up > 400)
        assertEquals(usual.places.map { it.x }, large.places.map { it.x })
        val both = walks(2, MOON - 1) + walks(2)
        fun room(land: InkLand) = land.moons[0].top - land.places[1].up
        assertTrue(room(land(both, stretch = 1.8)) > room(land(both)) + 400)
    }

    @Test
    fun `a moon without walks still hangs and only the newest has no sky`() {
        val land = land(walks(2, MOON - 2) + walks(2))
        assertEquals(listOf(MOON - 2, MOON - 1, MOON), land.moons.map { it.index })
        assertEquals(listOf(true, true, false), land.moons.map { it.hasSky })
        assertTrue(land.moons[1].top - land.moons[1].foot > 500)
    }

    @Test
    fun `a new walk is added on top and nothing older moves`() {
        val before = walks(3, MOON - 1) + walks(3)
        val old = land(before)
        val now = land(before + EmakiWalks.walk(EmakiWalks.day(20.0, MOON)) { copy(line = EmakiWalks.loop) })
        assertEquals(old.places, now.places.take(6))
        assertTrue(now.height > old.height)
        assertEquals(old.page(0, InkPaper.LIGHT), now.page(0, InkPaper.LIGHT))
    }

    @Test
    fun `a released walk has no water`() {
        val walks = walks(4).toMutableList()
        walks[1] = walks[1].archived()
        val land = land(walks)
        assertEquals(listOf(true, false, true, true), land.places.map { it.hasWater })
        val waters = (0 until land.pageCount).flatMap { land.page(it, InkPaper.LIGHT).waters.map { water -> water.up } }.toSet()
        assertEquals(3, waters.size)
        assertFalse(land.places[1].up in waters)
    }

    @Test
    fun `the trail never breaks`() {
        val land = land(walks(4, MOON - 3) + walks(1, MOON - 1) + walks(5))
        for (up in 0 until land.height.toInt()) assertTrue("at $up", abs(land.trail(up + 1.0) - land.trail(up.toDouble())) < 4)
    }

    @Test
    fun `pages agree about everything where they meet`() {
        val land = land(walks(6, MOON - 2) + walks(3, MOON - 1) + walks(5))
        for (number in 1 until land.pageCount) {
            val edge = number * InkPage.HEIGHT
            val lower = land.page(number - 1, InkPaper.LIGHT)
            val upper = land.page(number, InkPaper.LIGHT)
            for (step in -10..10) {
                val up = edge + step * 10
                assertEquals(land.trail(up), lower.trail(up), 1e-9)
                assertEquals(land.trail(up), upper.trail(up), 1e-9)
            }
            for (place in land.places.filter { it.hasWater && abs(it.up - edge) < 100 }) {
                assertTrue(lower.waters.any { it.up == place.up } && upper.waters.any { it.up == place.up })
            }
        }
    }

    /** Trees, gates and lanterns stand across the trail from their water, on free land. */
    @Test
    fun `nothing stands on words or water`() {
        for (stretch in listOf(1.0, 1.8)) for (count in listOf(1, 6, 28)) {
            val walks = EmakiWalks.moon(MOON, count) { index ->
                copy(
                    line = if (index % 3 == 1) null else if (index % 2 == 0) EmakiWalks.loop else EmakiWalks.line, km = 12.0, mark = EmakiMark.PEACEFUL,
                    intention = if (index % 2 == 0) "Slowly, before the year ends and the snow comes" else null,
                )
            }
            val land = land(walks, stretch)
            val pages = (0 until land.pageCount).map { land.page(it, InkPaper.LIGHT) }
            assertEquals("$count walks at $stretch", count, pages.flatMap { page -> page.marks.map { it.base } }.toSet().size)
            for (page in pages) for (mark in page.marks) {
                assertTrue(mark.height >= 60)
                val top = mark.base + mark.height
                val across = mark.x - 90..mark.x + 90
                land.words.filter { it.right > across.start && it.left < across.endInclusive }
                    .forEach { assertFalse("$count walks at $stretch: words at ${it.top}", it.bottom < top && it.top > mark.base) }
                page.waters.filter { it.x + it.width / 2 > across.start && it.x - it.width / 2 < across.endInclusive }
                    .forEach { assertFalse("water at ${it.up}", it.up - 60 < top && it.up + 60 > mark.base) }
            }
        }
    }

    @Test
    fun `an intention needs room and is left out in the largest text`() {
        val walks = EmakiWalks.moon(MOON, 1) { copy(line = EmakiWalks.loop, intention = "Slowly, before the year ends") }
        val land = land(walks)
        assertEquals("Slowly, before the year ends", land.places[0].intention)
        assertTrue(land.words[0].top - land.words[0].bottom > 100)
        assertEquals(null, land(walks, stretch = 1.3).places[0].intention)
    }

    @Test
    fun `each walk is found by its height`() {
        val land = land(walks(9, MOON - 1) + walks(4))
        land.places.forEachIndexed { index, place ->
            assertEquals(index, land.place(place.up + 30, within = 40.0))
            assertEquals(null, land.place(place.up + 90, within = 40.0))
        }
        assertEquals(null, land.place(land.height + 500, within = 40.0))
    }

    private companion object {
        const val MOON = 330
    }
}
