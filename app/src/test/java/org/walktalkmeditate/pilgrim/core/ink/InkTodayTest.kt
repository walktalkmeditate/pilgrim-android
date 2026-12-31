// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMark
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.domain.WalkMode

/** `UnitTests/Ink/InkTodayTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkTodayTest {
    private val room = InkToday.Room(1560.0, 2174.0, 154.0)

    private fun lands(
        walks: List<EmakiWalk>, paper: InkPaper = InkPaper.LIGHT, mode: WalkMode = WalkMode.Wander, now: Instant = EmakiWalks.day(20.0, MOON),
    ): Pair<InkToday, InkLand> {
        val book = EmakiBook(walks, EmakiLedger(), EmakiWishes(), now)
        val land = InkLand.of(book)
        return InkToday.of(EmakiRoll(book, 0), land, paper, mode, room, now) to land
    }

    private fun today(walks: List<EmakiWalk>, now: Instant = EmakiWalks.day(20.0, MOON)) = lands(walks, now = now).first

    @Test
    fun `without walks it is this hour over bare land`() {
        val today = InkToday.of(null, null, InkPaper.LIGHT, WalkMode.Wander, room, EmakiWalks.day(20.0, MOON))
        assertNull(today.water)
        assertEquals(emptyList<InkToday.Mark>(), today.marks)
        assertEquals(0.0, today.landHeight, 0.0)
    }

    @Test
    fun `its water is the longest walk of this moon`() {
        val before = EmakiWalks.moon(MOON - 1, 2) { copy(line = EmakiWalks.loop, km = 40.0) }
        val walks = before + EmakiWalks.moon(MOON, 4) { copy(line = EmakiWalks.loop, km = listOf(3.0, 9.0, 5.0, 20.0)[it], isReleased = it == 3) }
        assertEquals(9.0, today(walks).water?.km)
        assertNull("a new moon has none yet", today(before).water)
    }

    @Test
    fun `the last two things left stand beside the trail newest first`() {
        val marks = listOf(null, EmakiMark.PEACEFUL, EmakiMark.EXTRAORDINARY, null, EmakiMark.TRANSFORMATIVE, null)
        val left = today(EmakiWalks.moon(MOON, 6) { copy(mark = marks[it]) }).marks.map { it.trace.kind }
        assertEquals(listOf(InkTrace.Kind.RED_TREE, InkTrace.Kind.GOLDEN_TREE), left)
    }

    @Test
    fun `the weather of the last walk stays for a day`() {
        fun weather(condition: WeatherCondition?, hours: Long): InkToday.Weather? {
            val walks = EmakiWalks.moon(MOON, 3) { copy(condition = if (it == 2) condition else WeatherCondition.SNOW) }
            return today(walks, walks[2].end.plusSeconds(hours * 3600)).weather
        }
        assertEquals(InkToday.Weather.RAIN, weather(WeatherCondition.HEAVY_RAIN, 1))
        assertEquals(InkToday.Weather.SNOW, weather(WeatherCondition.SNOW, 23))
        assertEquals(InkToday.Weather.MIST, weather(WeatherCondition.HAZE, 5))
        assertNull(weather(WeatherCondition.LIGHT_RAIN, 25))
        assertNull("and not that of the walk before", weather(WeatherCondition.CLEAR, 1))
        assertNull(weather(null, 1))
    }

    @Test
    fun `a walk on this day in another year is remembered`() {
        val zone = ZoneId.of("Asia/Tokyo")
        fun day(year: Int, month: Int, day: Int, hour: Int = 9) = LocalDateTime.of(year, month, day, hour, 0).atZone(zone).toInstant()
        fun walk(start: Instant, km: Double = 3.0, intention: String? = null, isReleased: Boolean = false) =
            EmakiWalk("$start", start, start.plusSeconds(3600), km = km, intention = intention, isReleased = isReleased)
        fun remembered(walks: List<EmakiWalk>, now: Instant) = InkRemembered.of(walks, now, zone)
        val now = day(2028, 5, 4, 23)
        val old = walk(day(2025, 5, 4))
        val long = walk(day(2027, 5, 4), km = 20.0)
        val short = walk(day(2027, 5, 4, 18), km = 2.0, intention = "For my grandmother")
        assertEquals("the latest year, and there the one with words", short.id, remembered(listOf(old, long, short), now)?.walk)
        assertEquals(long.id, remembered(listOf(old, long), now)?.walk)
        assertEquals(3, remembered(listOf(old), now)?.years)
        assertNull(remembered(listOf(walk(day(2027, 5, 4), isReleased = true)), now))
        assertNull(remembered(listOf(walk(day(2028, 5, 4)), walk(day(2027, 5, 5)), walk(day(2027, 4, 4))), now))
        val leap = walk(day(2024, 2, 29))
        assertEquals(3, remembered(listOf(leap), day(2027, 2, 28))?.years)
        assertNull("in a leap year it has a day of its own", remembered(listOf(leap), day(2028, 2, 28)))
        assertEquals(4, remembered(listOf(leap), day(2028, 2, 29))?.years)
    }

    /** Or it would be painted again with every look. */
    @Test
    fun `a few minutes change nothing`() {
        val walks = EmakiWalks.moon(MOON, 3)
        val noon = EmakiWalks.hour(12.0, day = 20, moon = MOON)
        assertEquals(today(walks, noon), today(walks, noon.plusSeconds(120)))
        assertNotEquals(today(walks, noon), today(walks, noon.plusSeconds(9 * 3600)))
    }

    @Test
    fun `the moon is lit from the other side in the south`() {
        fun moon(latitude: Double) = today(EmakiWalks.moon(MOON, 3) { copy(latitude = latitude) }, EmakiWalks.day(5.0, MOON)).moon
        assertTrue("it grows from the right", moon(40.0).isRightSide)
        assertFalse(moon(-40.0).isRightSide)
    }

    /** Whoever walked in Spain last month and opens the app at noon at home must not find it night. */
    @Test
    fun `a walk in another part of the world does not tell the hour`() {
        val noon = EmakiWalks.hour(12.0, day = 20, moon = MOON, longitude = -100.0)
        for (longitude in listOf(-100.0, 140.0, 5.0)) {
            val walk = EmakiWalks.moon(MOON, 1) { copy(latitude = 40.0, longitude = longitude) }.single()
            assertTrue("$longitude", InkToday.sun(noon, walk, ZoneOffset.ofHours(-6)) > 20)
        }
    }

    @Test
    fun `the trail goes over into the land's own`() {
        for (mode in WalkMode.entries) {
            val (today, land) = lands(EmakiWalks.moon(MOON - 1, 3) + EmakiWalks.moon(MOON, 5), mode = mode)
            generateSequence(room.foot) { it + 10 }.takeWhile { it <= today.end }.forEach { assertEquals(land.trail(today.up(it)), today.trail(it), 0.01) }
            generateSequence(room.stand) { it + 4 }.takeWhile { it <= today.end }.map(today::trail)
                .zipWithNext { one, other -> assertEquals("it never jumps", one, other, 6.0) }.count()
        }
    }

    // Painted

    private fun row(image: Bitmap, y: Int) = IntArray(1000).also { image.getPixels(it, 0, 1000, 0, y, 1000, 1) }.map { Color.red(it).toDouble() }

    private fun difference(a: List<Double>, b: List<Double>) = a.zip(b) { one, other -> abs(one - other) }.average()

    @Test
    fun `no line shows where two windows meet`() {
        for (paper in InkPaper.entries) {
            val (today, _) = lands(EmakiWalks.moon(MOON, 5) { copy(line = EmakiWalks.loop, mark = EmakiMark.PEACEFUL) }, paper, WalkMode.Honor)
            val above = checkNotNull(InkPainter.paint(today, 0))
            val below = checkNotNull(InkPainter.paint(today, 1))
            val usual = (1490 until 1499).maxOf { difference(row(above, it), row(above, it + 1)) }
            assertTrue("$paper", difference(row(above, 1499), row(below, 0)) < usual * 1.25 + 0.3)
            System.getenv("INK_PICTURES")?.let { folder ->
                listOf(above, below).forEachIndexed { window, image ->
                    File(folder, "today-${paper.name.lowercase()}-$window.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
    }

    @Test
    fun `it ends in the land`() {
        val today = today(EmakiWalks.moon(MOON, 5))
        assertEquals(2, today.windowCount)
        val image = checkNotNull(InkPainter.paint(today, 1))
        assertEquals("nothing of the land shows on Path", 255, Color.alpha(image.getPixel(500, (room.foot - 5 - 1500).toInt())))
        assertTrue(Color.alpha(image.getPixel(500, (today.end + 5 - 1500).toInt())) < 3)
    }

    @Test
    fun `the walker has every step and nothing behind`() {
        val frames = InkWalker.paint(InkPaper.LIGHT, isNight = false)
        assertEquals(12, frames.size)
        for (frame in frames) assertEquals(0, Color.alpha(frame.getPixel(3, 3)))
    }

    private companion object { const val MOON = 334 }

    /** They have the color of the day's sky, and a dark one at the edge looked like a bite out of the moon. */
    @Test
    fun `by day the moon has only a hint of its patches`() {
        assertEquals(0.04, moonPatches(night = 0.0), 1e-9)
        assertEquals(0.085, moonPatches(night = 1.0), 1e-9)
        fun darkest(elevation: Double): Double {
            val today = today(EmakiWalks.moon(MOON, 1)).copy(sunElevation = elevation, moon = InkToday.Moon(lit = 1.0, isRightSide = true))
            val image = checkNotNull(InkPainter.paint(today, 0))
            val reach = (today.moonRadius * 0.6).toInt()
            val reds = (-reach..reach step 3).flatMap { x -> (-reach..reach step 3).map { y -> Color.red(image.getPixel(today.moonX.toInt() + x, today.moonY.toInt() + y)) } }.sorted()
            return reds[reds.size / 50].toDouble()
        }
        assertTrue(darkest(40.0) > darkest(-22.0) + 5)
    }
}
