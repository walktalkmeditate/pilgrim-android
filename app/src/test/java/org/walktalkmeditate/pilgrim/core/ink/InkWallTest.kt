// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.ink.InkWallMotion.Behind
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/** There is no iPhone counterpart. */
class InkWallTest {
    /** A OnePlus, a small phone, a very tall one, one unfolded, and one on its side. */
    private val screens = listOf(1440 to 3168, 720 to 1280, 1080 to 2640, 2076 to 2152, 3168 to 1440)

    private fun today(page: InkWallPage, land: InkWallLand = InkWallLand(dayOfYear = 200.0)) =
        land.today(page.room, InkPaper.LIGHT, InkWallLand.Hour(InkHomeLight.DAY, 0.5, isRightSide = true, weather = null))

    // The page

    @Test
    fun `no screen ever looks beyond the page`() {
        for ((wide, high) in screens) {
            val page = InkWallPage(wide, high)
            for (down in listOf(0.0, 0.5, 1.0)) {
                assertTrue("$wide $high $down", page.top(down) >= 0)
                assertTrue("$wide $high $down", page.top(down) + page.seen <= page.tall + 0.5)
            }
            for (at in listOf(0.0, 0.5, 1.0)) for (y in listOf(0.0, 1000.0, page.tall.toDouble())) {
                val left = page.shift(y, at, horizon = 900.0) - InkWallPage.SIDE
                assertTrue("$wide $high", left <= 1e-9 && left + 1000 >= wide / page.unit - 1e-9)
            }
        }
    }

    @Test
    fun `the page is about a quarter taller than a phone`() {
        for ((wide, high) in screens.take(3)) assertEquals(1.25, InkWallPage(wide, high).let { it.tall / it.seen }, 0.02)
    }

    @Test
    fun `the moon is below the clock of the lock screen and still in the sky at home`() {
        for ((wide, high) in screens.take(3)) {
            val page = InkWallPage(wide, high)
            val today = today(page)
            assertEquals(0.4, (today.moonY - page.top(0.0)) / page.seen, 0.02)
            assertTrue("clear of the status bar", today.moonY - today.moonRadius > page.top(1.0) + 100)
            assertTrue("and of the peaks", today.moonY + today.moonRadius < today.horizon - 330 * today.scale)
        }
    }

    @Test
    fun `the walker and the water are on the home screen, whatever its shape`() {
        for ((wide, high) in screens) {
            val page = InkWallPage(wide, high)
            val places = InkWallPlaces(today(page))
            for (part in listOf(InkHomeMoment.FIRST, InkHomeMoment.LAST)) {
                val feet = places.feet(part)
                assertTrue("$wide $high", feet - places.at(feet).height > page.top(1.0) && feet < page.top(1.0) + page.seen * 0.8)
            }
            assertTrue(today(page).waterY > page.top(1.0))
        }
    }

    @Test
    fun `mountains stand still and near ground goes by`() {
        val page = InkWallPage(1440, 3168)
        val horizon = today(page).horizon
        for (y in listOf(0.0, horizon - 300, horizon)) assertEquals(0.0, page.shift(y, 1.0, horizon), 0.0)
        val rows = (horizon.toInt()..page.tall step 50).map { page.shift(it.toDouble(), 0.0, horizon) }
        rows.zipWithNext { above, below -> assertTrue(below > above) }
        assertEquals("forty over all pages", 40.0, page.shift(page.room.foot, 0.0, horizon) - page.shift(page.room.foot, 1.0, horizon), 1e-9)
        assertEquals(0.0, page.shift(page.room.foot, 0.5, horizon), 0.0)
    }

    @Test
    fun `a finger finds the ground it sees`() {
        val page = InkWallPage(1440, 3168)
        val at = EmakiPoint(700.0, 1900.0)
        val x = (at.x + page.shift(at.y, 1.0, 1600.0) - InkWallPage.SIDE) * page.unit
        val found = page.at(x, (at.y - page.top(1.0)) * page.unit, page.top(1.0), 1.0, 1600.0)
        assertEquals(at.x, found.x, 1e-6)
        assertEquals(at.y, found.y, 1e-6)
    }

    // The land and the hour

    private val noon = EmakiWalks.hour(12.0, day = 20, moon = 334)

    private fun land(now: Instant = noon, change: org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk.(Int) -> org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk = { this }): InkWallLand {
        val book = EmakiBook(EmakiWalks.moon(334, 4, change), EmakiLedger(), EmakiWishes(), now)
        return InkWallLand.of(EmakiRoll(book, 0), InkLand.of(book), now, ZoneOffset.UTC)
    }

    @Test
    fun `without walks it is this hour over bare land`() {
        val land = InkWallLand.of(null, null, noon, ZoneOffset.UTC)
        assertNull(land.water)
        assertTrue(land.marks.isEmpty())
        assertEquals(InkHomeMoment.of(noon, InkHomeNote(), ZoneOffset.UTC).walker, land.moment(noon, null, ZoneOffset.UTC).walker)
    }

    @Test
    fun `it shows what Path shows`() {
        val land = land { copy(line = EmakiWalks.loop, km = it + 1.0) }
        assertEquals(4.0, land.water?.km)
        assertEquals("a place is rounded to a degree", 40.0, land.latitude)
    }

    @Test
    fun `the weather of the last walk is over after a day`() {
        val last = EmakiWalks.moon(334, 4).last().end
        val land = land(last.plusSeconds(60)) { copy(condition = WeatherCondition.LIGHT_RAIN) }
        assertEquals(InkToday.Weather.RAIN, land.hour(last.plusSeconds(3600 * 23), ZoneOffset.UTC).weather)
        assertNull(land.hour(last.plusSeconds(3600 * 25), ZoneOffset.UTC).weather)
    }

    /** Or it would be painted again with every look. */
    @Test
    fun `there are few paintings in a day`() {
        val land = land()
        val day = LocalDate.of(2026, 12, 28).atStartOfDay().toInstant(ZoneOffset.UTC)
        val hours = (0 until 24 * 60).map { land.hour(day.plusSeconds(it * 60L), ZoneOffset.UTC) }
        assertTrue("${hours.zipWithNext().count { (a, b) -> a != b }}", hours.zipWithNext().count { (a, b) -> a != b } <= 11)
    }

    @Test
    fun `it looks again when the hour ends or the light changes`() {
        val land = InkWallLand(dayOfYear = 350.0, latitude = 48.0, longitude = 0.0)
        val day = LocalDate.of(2026, 12, 28)
        fun next(hour: Int, minute: Int) = land.next(day.atTime(hour, minute, 20).toInstant(ZoneOffset.UTC), ZoneOffset.UTC).atZone(ZoneOffset.UTC).toLocalTime()
        assertEquals(LocalTime.of(23, 0), next(22, 15))
        val dusk = next(16, 5)
        assertTrue("$dusk", dusk > LocalTime.of(16, 5) && dusk < LocalTime.of(17, 0))
        assertEquals(LocalTime.of(0, 0), next(23, 59))
    }

    // The walker

    @Test
    fun `they come nearer all day and look where the trail goes`() {
        val places = InkWallPlaces(today(InkWallPage(1440, 3168)))
        val heights = (1..8).map { places.at(places.feet(it / 10.0)).height }
        heights.zipWithNext { far, near -> assertTrue(near > far) }
        val feet = places.feet(0.5)
        assertEquals(places.isTurned(feet), places.at(feet + 8).x < places.at(feet - 8).x)
        assertTrue("a few steps and no more", places.steps(feet) < places.at(feet).height / 2)
    }

    // The water

    private fun water(isLoop: Boolean) = InkWallWater.of(today(InkWallPage(1440, 3168), land { copy(line = if (isLoop) EmakiWalks.loop else EmakiWalks.line) }))

    @Test
    fun `whoever touches the water touches water`() {
        for (isLoop in listOf(true, false)) {
            val water = checkNotNull(water(isLoop))
            val middle = water.middle
            assertTrue(water.holds(middle.x, middle.y))
            assertEquals(middle, water.touched(middle.x, middle.y))
            val beside = checkNotNull(water.touched(middle.x, water.outline.maxOf { it.y } + 40))
            assertTrue("a finger is larger than the lake is high", water.holds(beside.x, beside.y))
            assertNull(water.touched(middle.x, middle.y + 300))
            assertNull(water.touched(100.0, middle.y))
        }
    }

    @Test
    fun `before the first walk of a moon there is none`() = assertNull(InkWallWater.of(today(InkWallPage(1440, 3168))))

    // What moves

    private val motion = InkWallMotion()

    private fun end(from: Double) = generateSequence(from) { it + 0.01 }.first { !motion.isMoving(it) }

    @Test
    fun `locked it rests in the sky, and unlocking comes down to the land`() {
        motion.show(10.0, isLocked = true, hasSlept = true, Behind.BOTH)
        assertEquals(0.0, motion.down(500.0), 0.0)
        assertFalse("nothing moves while it waits", motion.isMoving(10.0))
        assertEquals("a few steps from where they are going", 0.0, motion.steps(500.0), 0.0)
        motion.unlock(500.0)
        assertEquals(InkWay.eased(0.5), motion.down(500.0 + InkWallMotion.RIDE / 2), 1e-9)
        assertEquals(1.0, motion.down(500.0 + InkWallMotion.RIDE), 1e-9)
        assertTrue("within two seconds all is still", end(500.0) <= 502.0)
        assertEquals(1.0, motion.steps(502.0), 0.0)
        assertEquals("and they stand", 0, motion.picture(502.0))
    }

    @Test
    fun `it is heard of twice and only the first counts`() {
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.BOTH)
        motion.unlock(1.0)
        motion.unlock(1.6)
        assertEquals(InkWay.eased(0.6 / InkWallMotion.RIDE), motion.down(1.6), 1e-9)
    }

    /** A finger on the sensor opens the phone before there is a lock screen to be seen. */
    @Test
    fun `a phone that wakes unlocked comes down too`() {
        motion.show(0.0, isLocked = false, hasSlept = true, Behind.BOTH)
        assertEquals(0.0, motion.down(0.0), 0.0)
        assertEquals(1.0, motion.down(2.0), 0.0)
    }

    @Test
    fun `with another picture on the lock screen it begins at the land`() {
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.HOME)
        assertEquals(1.0, motion.down(0.0), 0.0)
        motion.unlock(5.0)
        assertFalse(motion.isRiding(5.0))
        assertEquals(1.0, motion.down(5.1), 0.0)
        assertNotEquals("they still take their steps", 0, motion.picture(5.5))
    }

    @Test
    fun `on the lock screen alone it stays in the sky`() {
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.LOCK)
        motion.unlock(5.0)
        assertEquals(0.0, motion.down(9.0), 0.0)
    }

    @Test
    fun `coming back from an app they do not set out every time`() {
        motion.show(100.0, isLocked = false, hasSlept = false, Behind.BOTH)
        assertEquals("no way down", 1.0, motion.down(100.0), 0.0)
        assertTrue(motion.isMoving(100.0))
        motion.hide()
        motion.show(110.0, isLocked = false, hasSlept = false, Behind.BOTH)
        assertFalse(motion.isMoving(110.0))
        motion.hide()
        motion.show(180.0, isLocked = false, hasSlept = false, Behind.BOTH)
        assertTrue(motion.isMoving(180.0))
    }

    @Test
    fun `locked again it is back in the sky`() {
        motion.show(0.0, isLocked = false, hasSlept = false, Behind.BOTH)
        motion.lock()
        assertEquals(0.0, motion.down(3.0), 0.0)
        assertFalse(motion.isMoving(0.5))
    }

    @Test
    fun `one ring for three seconds, and only at home`() {
        motion.show(0.0, isLocked = true, hasSlept = false, Behind.BOTH)
        motion.touch(EmakiPoint(1.0, 1.0), 1.0)
        assertNull(motion.ring(1.5))
        motion.unlock(2.0)
        motion.touch(EmakiPoint(1.0, 1.0), 10.0)
        motion.touch(EmakiPoint(2.0, 1.0), 11.0)
        assertEquals("the later one takes its place", 2.0, checkNotNull(motion.ring(12.0)).first.x, 0.0)
        assertEquals(14.0, end(11.0), 0.02)
        assertNull(motion.ring(14.0))
    }

    @Test
    fun `without movement everything is where it is going`() {
        motion.isStill = true
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.BOTH)
        assertEquals(0.0, motion.down(0.0), 0.0)
        motion.unlock(1.0)
        motion.come(1.0, isFirst = false)
        motion.light(true, 1.0)
        motion.touch(EmakiPoint(1.0, 1.0), 1.0)
        assertFalse(motion.isMoving(1.0))
        assertEquals(listOf(1.0, 1.0, 1.0, 1.0, 0.0), listOf(motion.down(1.0), motion.steps(1.0), motion.shown(1.0), motion.lit(1.0), motion.unrest(1.0)))
        assertEquals(0, motion.picture(1.0))
        assertNull(motion.ring(1.0))
    }

    @Test
    fun `whoever chooses it sees the sky first and then the way down`() {
        motion.show(0.0, isLocked = true, hasSlept = false, Behind.BOTH, isPreview = true)
        assertEquals(0.0, motion.down(InkWallMotion.PREVIEW), 0.0)
        assertEquals(1.0, motion.down(InkWallMotion.PREVIEW + InkWallMotion.RIDE), 0.0)
    }

    @Test
    fun `what floats comes to rest before the frames end`() {
        motion.show(0.0, isLocked = false, hasSlept = true, Behind.BOTH)
        assertEquals(1.0, motion.unrest(1.0), 0.0)
        assertTrue(abs(motion.unrest(InkWallMotion.WALK - 0.02)) < 0.05)
        assertEquals(0.0, motion.unrest(InkWallMotion.WALK), 0.0)
    }

    @Test
    fun `the air comes in, stays a while and fades before the frames end`() {
        motion.hasAir = true
        motion.show(100.0, isLocked = true, hasSlept = true, Behind.BOTH)
        assertEquals(listOf(0.0, 0.5, 1.0, 1.0, 0.5, 0.0), listOf(100.0, 100.5, 101.0, 106.0, 107.0, 108.0).map(motion::air))
        assertEquals(108.0, end(100.0), 0.02)
        assertEquals(0.0, motion.air(5000.0), 0.0)
    }

    @Test
    fun `the air goes on through the way down and does not begin again`() {
        motion.hasAir = true
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.BOTH)
        motion.unlock(3.0)
        assertEquals(1.0, motion.air(3.0), 0.0)
        assertEquals(8.0, end(3.0), 0.02)
    }

    @Test
    fun `whoever looked at the lock screen for long comes in with new air`() {
        motion.hasAir = true
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.BOTH)
        motion.unlock(300.0)
        assertEquals(1.0, motion.air(303.0), 0.0)
        assertEquals(308.0, end(300.0), 0.02)
    }

    @Test
    fun `coming back from an app the air moves only after a minute`() {
        motion.hasAir = true
        motion.show(0.0, isLocked = false, hasSlept = true, Behind.BOTH)
        motion.hide()
        assertEquals("behind an app there is none", 0.0, motion.air(3.0), 0.0)
        motion.show(3.0, isLocked = false, hasSlept = false, Behind.BOTH)
        assertEquals(0.0, motion.air(5.0), 0.0)
        assertFalse(motion.isMoving(3.0))
        motion.hide()
        motion.show(90.0, isLocked = false, hasSlept = false, Behind.BOTH)
        assertEquals(1.0, motion.air(92.0), 0.0)
        motion.hide()
        motion.show(95.0, isLocked = false, hasSlept = true, Behind.BOTH)
        assertEquals("a phone that wakes does not wait for the minute", 1.0, motion.air(97.0), 0.0)
    }

    @Test
    fun `without movement there is no air, and it does not come back in the middle`() {
        motion.hasAir = true
        motion.isStill = true
        motion.show(0.0, isLocked = false, hasSlept = true, Behind.BOTH)
        motion.isStill = false
        assertEquals(0.0, motion.air(3.0), 0.0)
        motion.show(200.0, isLocked = false, hasSlept = true, Behind.BOTH)
        assertEquals(1.0, motion.air(203.0), 0.0)
        motion.isStill = true
        assertEquals(0.0, motion.air(203.0), 0.0)
        assertFalse(motion.isMoving(203.0))
        motion.isStill = false
        assertEquals(0.0, motion.air(204.0), 0.0)
    }

    @Test
    fun `a touch does not prolong the air`() {
        motion.hasAir = true
        motion.show(0.0, isLocked = false, hasSlept = true, Behind.BOTH)
        motion.touch(EmakiPoint(1.0, 1.0), 7.0)
        assertEquals(0.5, motion.air(7.0), 0.0)
        assertEquals(0.0, motion.air(8.0), 0.0)
        assertEquals("and the ring goes to its own end", 10.0, end(7.0), 0.02)
    }

    @Test
    fun `clear air asks for no frame`() {
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.BOTH)
        assertFalse(motion.isMoving(3.0))
    }

    /** A new process may have to paint first, and nobody has seen the air until then. */
    @Test
    fun `the air waits for the first painting`() {
        motion.show(0.0, isLocked = true, hasSlept = true, Behind.BOTH)
        motion.hasAir = true
        motion.come(4.0, isFirst = true)
        assertEquals(0.0, motion.air(4.0), 0.0)
        assertEquals(12.0, end(4.0), 0.02)
        motion.come(6.0, isFirst = false)
        assertEquals("another light is no reason", 12.0, end(6.0), 0.02)
        motion.come(20.0, isFirst = true)
        assertEquals(0.0, motion.air(22.0), 0.0)
    }

    @Test
    fun `with nobody on their way there is nothing to draw`() {
        motion.isLively = false
        motion.show(0.0, isLocked = false, hasSlept = false, Behind.BOTH)
        assertFalse(motion.isMoving(0.1))
        motion.light(true, 1.0)
        assertTrue(motion.isMoving(1.1))
        assertEquals(0.5, motion.lit(1.0 + InkWallMotion.LIGHT / 2), 1e-9)
    }
}
