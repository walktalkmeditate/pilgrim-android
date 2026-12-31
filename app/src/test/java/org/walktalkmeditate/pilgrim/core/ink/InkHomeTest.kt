// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.celestial.MoonCalc
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.emaki.shore
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment.Walker

/** `UnitTests/Ink/InkHomeTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkHomeTest {
    @get:Rule val folder = TemporaryFolder()

    private fun date(month: Int, day: Int, hour: Double): Instant =
        LocalDate.of(2026, month, day).atStartOfDay().toInstant(ZoneOffset.UTC).plusSeconds((hour * 3600).toLong())

    private fun moment(month: Int, day: Int, hour: Double, change: InkHomeNote.() -> InkHomeNote = { this }) =
        InkHomeMoment.of(date(month, day, hour), InkHomeNote(isOn = true, latitude = 48.0, longitude = 0.0).change(), ZoneOffset.UTC)

    // The day

    @Test
    fun `the walker comes closer all day`() {
        val parts = (8..18).map { (moment(6, 20, it.toDouble()).walker as Walker.Walking).part }
        assertEquals(parts.sorted(), parts)
        assertTrue(parts.last() - parts.first() > 0.4)
    }

    @Test
    fun `after dark they sit by the water`() {
        assertEquals(Walker.Sitting, moment(12, 20, 21.0).walker)
        assertEquals(Walker.Sitting, moment(12, 20, 3.0).walker)
        assertNotEquals("in summer it is still light", Walker.Sitting, moment(6, 20, 20.0).walker)
    }

    @Test
    fun `where there is no night or no day`() {
        for (hour in 0 until 24) {
            assertNotEquals(Walker.Sitting, moment(6, 20, hour.toDouble()) { copy(latitude = 80.0) }.walker)
            assertEquals(Walker.Sitting, moment(12, 20, hour.toDouble()) { copy(latitude = 80.0) }.walker)
        }
    }

    @Test
    fun `during a walk they are away and never for long`() {
        fun after(hours: Double) = moment(6, 20, 12.0) { copy(walkingSince = date(6, 20, 12 - hours).toEpochMilli()) }.walker
        assertEquals(Walker.Away, after(2.0))
        assertNotEquals("the app was never told that it ended", Walker.Away, after(25.0))
    }

    @Test
    fun `the hour is the phone's after a journey`() {
        assertTrue(moment(6, 20, 12.0) { copy(longitude = 170.0) }.sun > 30)
        assertTrue(moment(6, 20, 12.0) { copy(latitude = null, longitude = null) }.sun > 30)
    }

    @Test
    fun `the moon is tonight's and lit from the other side in the south`() {
        val north = moment(6, 20, 22.0)
        val south = moment(6, 20, 22.0) { copy(isSouthern = true) }
        assertEquals(MoonCalc.moonPhase(date(6, 20, 22.0)).illumination, north.lit, 0.001)
        assertNotEquals(north.isRightSide, south.isRightSide)
    }

    @Test
    fun `the moon is on the water only on nights when it is full`() {
        assertTrue(moment(5, 31, 23.0).isMoonOnWater)
        assertFalse("not by day", moment(5, 31, 12.0).isMoonOnWater)
        assertFalse("nor without a moon", moment(6, 14, 23.0).isMoonOnWater)
    }

    @Test
    fun `a lantern is there only on its day`() {
        assertEquals("walk", moment(6, 20, 12.0) { copy(lanterns = mapOf("06-20" to "walk")) }.lantern)
        assertNull(moment(6, 21, 12.0) { copy(lanterns = mapOf("06-20" to "walk")) }.lantern)
    }

    // The lights

    @Test
    fun `the closest light that is painted`() {
        assertEquals(InkHomeLight.NOON, InkHomeLight.closest(60.0))
        assertEquals(InkHomeLight.NIGHT, InkHomeLight.closest(-50.0))
        assertEquals(InkHomeLight.DUSK, InkHomeLight.closest(-2.0))
        assertEquals(InkHomeLight.DAY, InkHomeLight.closest(-2.0, setOf(InkHomeLight.NIGHT, InkHomeLight.DAY)))
        assertNull(InkHomeLight.closest(3.0, emptySet()))
    }

    // The composition

    @Test
    fun `nothing leaves the picture`() {
        for (size in InkHomeSize.entries) {
            for (step in 0..14) {
                val walker = size.walker(0.1 + step * 0.05)
                assertTrue(walker.x in 80.0..920.0)
                assertTrue("$size $step", walker.y < size.tall)
                assertTrue(walker.y - walker.height > 0)
            }
            assertTrue(size.seat.y < size.tall)
            assertTrue(size.lake.x + size.lake.width / 2 < 1000)
            assertTrue(size.moon.y - size.moon.radius > 0)
        }
    }

    /** Round, bent, narrow at one end, and with a bay straight above its widest water. */
    private val lakes: Map<String, List<List<Double>>> = mapOf(
        "round" to EmakiWalks.loop.route,
        "bent" to around { turn -> 1 + 0.16 * sin(turn * 2 + 0.7) + 0.12 * sin(turn * 3 + 2) },
        "pointed" to around { turn -> 1 + 0.45 * cos(turn) },
        "slanted" to around { turn -> 1 + 0.4 * sin(2 * turn) },
        "with a bay" to around { turn -> if (abs(turn - 1.5 * PI) < 0.12) 2.2 else 1.0 },
    )

    private fun around(wide: (Double) -> Double) = (0..160).map { step -> step / 160.0 * 2 * PI }.map { listOf(cos(it) * wide(it), 0.6 * sin(it) * wide(it)) }

    private fun water(route: List<List<Double>>) = EmakiWalks.walk(date(6, 1, 12.0)) { copy(line = EmakiWalks.loop) }.let { walk ->
        checkNotNull(EmakiBook(listOf(walk), EmakiLedger(), EmakiWishes(), date(6, 2, 12.0)).painted(walk, 0, 12.0) { null }).copy(route = route)
    }

    /** The whole of it, or it would shine on the land. */
    @Test
    fun `the moon and its light lie inside every lake`() {
        val places = InkHomeSize.entries.map { it.name to it.lake } + ("WALL" to InkHomeSize.Lake(700.0, 1400.0, 340.0, 0.24))
        for ((name, lake) in places) for ((kind, route) in lakes) {
            val told = "$name $kind"
            val moon = checkNotNull(InkReflection.on(water(route), lake.x, lake.y, lake.width, lake.tilt)) { told }
            val shore = shore(route, lake.x, lake.y, lake.width, lake.tilt)
            val disc = (0 until 24).map { it / 24.0 * 2 * PI }.map { cos(it) to 0.62 * sin(it) }
            val light = listOf(-0.6, 0.0, 0.6).flatMap { across -> listOf(1.0, 1.5, 2.0, 2.5).map { across to it } }
            for ((x, y) in disc + light) assertTrue("$told $x $y", InkSitting.holds(shore, moon.x + x * moon.radius, moon.y + y * moon.radius))
            assertTrue("$told is large enough to be seen: ${moon.radius}", moon.radius > lake.width * 0.03)
        }
    }

    @Test
    fun `a stream is too narrow for the moon`() {
        val lake = InkHomeSize.LARGE.lake
        assertNull(InkReflection.on(water(EmakiWalks.line.route), lake.x, lake.y, lake.width, lake.tilt))
        assertNull(InkReflection.on(null, lake.x, lake.y, lake.width, lake.tilt))
    }

    // Any shape a launcher may give

    @Test
    fun `a widget is one of the three by its shape`() {
        assertEquals(InkHomeSize.SMALL, InkHomeSize.of(170f, 180f))
        assertEquals(InkHomeSize.SMALL, InkHomeSize.of(110f, 400f))
        assertEquals(InkHomeSize.MEDIUM, InkHomeSize.of(360f, 180f))
        assertEquals(InkHomeSize.MEDIUM, InkHomeSize.of(420f, 110f))
        assertEquals(InkHomeSize.LARGE, InkHomeSize.of(360f, 400f))
    }

    @Test
    fun `in its own shape a picture is whole`() {
        for (size in InkHomeSize.entries) {
            val window = InkHomeWindow(size, size.tall / 1000, Walker.Sitting)
            assertEquals(listOf(0.0, 0.0, 1000.0, size.tall), listOf(window.left, window.top, window.width, window.height))
            assertEquals(size.moon.y, window.moon.y, 1e-9)
            assertEquals(size.moon.radius, window.moon.radius, 1e-9)
            assertEquals(0.8, window.part(0.8), 1e-3)
        }
    }

    @Test
    fun `neither the moon nor the walker's feet are ever cut`() {
        for (size in InkHomeSize.entries) for (step in 0..60) {
            val shape = 0.2 + step * 0.06
            for (walker in (0..14).map { Walker.Walking(0.1 + it * 0.05) } + Walker.Sitting) {
                val window = InkHomeWindow(size, shape, walker)
                val told = "$size $shape $walker"
                val right = window.left + window.width
                val bottom = window.top + window.height
                assertEquals("it covers the widget: $told", shape, window.height / window.width, 1e-9)
                assertTrue(told, window.left >= 0 && right <= 1000.0001 && window.top >= 0 && bottom <= size.tall + 0.0001)
                val moon = window.moon
                assertTrue("moon $told", moon.x - moon.radius >= window.left && moon.x + moon.radius <= right)
                assertTrue("moon $told", moon.y - moon.radius >= window.top && moon.y + moon.radius <= bottom)
                val place = if (walker is Walker.Walking) window.walker(walker.part) else size.seat
                assertTrue("feet $told", place.y + 7.9 <= bottom)
                assertTrue("hat $told", place.x - place.height * 0.31 >= window.left && place.x + place.height * 0.34 <= right)
            }
        }
    }

    @Test
    fun `the land does not move while the day passes`() {
        for (size in InkHomeSize.entries) for (shape in if (size == InkHomeSize.MEDIUM) listOf(0.3, 0.6) else listOf(0.75, 1.2, 1.6)) {
            val places = ((0..14).map { Walker.Walking(0.1 + it * 0.05) } + Walker.Sitting + Walker.Away).map { walker -> InkHomeWindow(size, shape, walker).let { it.left to it.top } }
            assertEquals("$size $shape", 1, places.distinct().size)
        }
    }

    // The folder between the app and the widget

    private fun shelf() = InkHomeShelf(folder.root.resolve("home"))

    @Test
    fun `a note comes back as it was left`() {
        val shelf = shelf()
        assertFalse("off until the app says otherwise", shelf.note.isOn)
        val note = InkHomeNote(isOn = true, latitude = 48.0, longitude = 2.0, land = "a", walkingSince = 5, lanterns = mapOf("01-02" to "walk"), reflections = mapOf("small" to InkHomeSize.Moon(1.0, 2.0, 3.0)))
        assertTrue(shelf.change { note })
        assertEquals(note, shelf().note)
        assertFalse("nothing is different", shelf.change { it })
    }

    @Test
    fun `a walk that is forgotten leaves no picture and no place`() {
        val shelf = shelf()
        shelf.change { InkHomeNote(isOn = true, latitude = 48.0, longitude = 2.0, land = "a", lanterns = mapOf("01-02" to "walk"), reflections = mapOf("small" to InkHomeSize.Moon(1.0, 2.0, 3.0))) }
        shelf.keep(byteArrayOf(1), shelf.picture(InkHomeSize.SMALL, "light", InkHomeLight.DAY, "a"))
        assertEquals(setOf(InkHomeLight.DAY), shelf.lights(InkHomeSize.SMALL, "light", "a"))
        shelf.forget()
        assertTrue(shelf.names.isEmpty())
        assertEquals(InkHomeNote(isOn = true), shelf.note)
    }

    @Test
    fun `another land takes the place of the one before`() {
        val shelf = shelf()
        for (land in listOf("a", "b")) shelf.keep(byteArrayOf(1), shelf.picture(InkHomeSize.LARGE, "dark", InkHomeLight.NOON, land))
        shelf.tidy("b")
        assertEquals(listOf("b_large_dark_noon.jpg"), shelf.names)
    }

    @Test
    fun `a note that cannot be read is no note`() {
        val file = folder.root.resolve("home/note.json")
        checkNotNull(file.parentFile).mkdirs()
        file.writeText("{")
        assertEquals(InkHomeNote(), shelf().note)
    }
}
