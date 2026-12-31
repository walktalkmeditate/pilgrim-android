// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment.Walker

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkHomePictureTest {
    @get:Rule val folder = TemporaryFolder()

    private val shelf by lazy { InkHomeShelf(folder.root) }

    private val land by lazy {
        val now = EmakiWalks.hour(12.0, day = 5, moon = 334)
        val book = EmakiBook(listOf(EmakiWalks.walk(now) { copy(line = EmakiWalks.loop) }), EmakiLedger(), EmakiWishes(), now)
        InkHomeScene.Land(dayOfYear = 350.0, water = book.painted(book.walks[0], 0, 12.0) { null }, mark = InkHomeScene.Land.Mark(InkTrace(InkTrace.Kind.RED_TREE), seed = 3))
    }

    /** What the app would leave for the widget. */
    private fun leave(size: InkHomeSize, paper: InkPaper, vararg lights: InkHomeLight) {
        fun keep(image: Bitmap, file: File) = file.apply { checkNotNull(parentFile).mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (light in lights) keep(checkNotNull(InkPainter.paint(InkHomeScene(land, size, paper, light))), shelf.picture(size, paper.key, light, "a"))
        if (!shelf.moon.exists()) keep(InkPainter.wholeMoon(), shelf.moon)
        if (!shelf.reflection.exists()) keep(InkPainter.reflection(), shelf.reflection)
        for (isNight in listOf(false, true)) {
            if (shelf.figure(InkHomeShelf.Figure.LANTERN, paper.key, isNight).exists()) continue
            val walker = InkWalker.paint(paper, isNight)
            keep(walker.first(), shelf.figure(InkHomeShelf.Figure.STANDING, paper.key, isNight))
            keep(walker.last(), shelf.figure(InkHomeShelf.Figure.SITTING, paper.key, isNight))
            keep(InkFloatingLantern.paint(isDark = paper != InkPaper.LIGHT || isNight), shelf.figure(InkHomeShelf.Figure.LANTERN, paper.key, isNight))
        }
    }

    private val note = InkHomeNote(isOn = true, latitude = 48.0, longitude = 0.0, land = "a")

    private fun at(hour: Double, day: Int = 28, change: InkHomeNote.() -> InkHomeNote = { this }): InkHomeMoment {
        val now: Instant = LocalDate.of(2026, 12, day).atStartOfDay().toInstant(ZoneOffset.UTC).plusSeconds((hour * 3600).toLong())
        return InkHomeMoment.of(now, note.change(), ZoneOffset.UTC)
    }

    private fun picture(size: InkHomeSize, moment: InkHomeMoment, shape: Double = size.tall / 1000, wide: Int = 1000, note: InkHomeNote = this.note, isDark: Boolean = false, bytes: Int = Int.MAX_VALUE) =
        InkHomePicture(shelf, note, isDark).paint(InkHomeWindow(size, shape, moment.walker), moment, wide, bytes)

    private fun keep(image: Bitmap, name: String) = System.getenv("INK_PICTURES")?.let { folder ->
        File(folder, "home-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `every size is painted as large as it may be`() {
        for (size in InkHomeSize.entries) {
            val image = checkNotNull(InkPainter.paint(InkHomeScene(land, size, InkPaper.DARK, InkHomeLight.DUSK)))
            assertEquals(size.pixels, image.width)
            assertEquals((size.pixels * size.tall / 1000).roundToInt(), image.height)
            assertTrue("iPhone refuses larger ones", image.width * image.height < 718_080)
        }
    }

    @Test
    fun `the hours of a day in every size`() {
        for (size in InkHomeSize.entries) {
            leave(size, InkPaper.LIGHT, InkHomeLight.LOW, InkHomeLight.DAY, InkHomeLight.DUSK, InkHomeLight.NIGHT)
            for ((name, hour) in listOf("morning" to 8.5, "noon" to 12.0, "dusk" to 16.2, "night" to 21.0)) {
                keep(checkNotNull(picture(size, at(hour))), "${size.key}-$name")
            }
        }
    }

    @Test
    fun `dark paper, a walk that is on, a lantern and odd shapes`() {
        leave(InkHomeSize.MEDIUM, InkPaper.LIGHT, InkHomeLight.DAY, InkHomeLight.NIGHT)
        leave(InkHomeSize.MEDIUM, InkPaper.DARK, InkHomeLight.DAY)
        leave(InkHomeSize.SMALL, InkPaper.LIGHT, InkHomeLight.DAY, InkHomeLight.NIGHT)
        val away = at(13.0) { copy(walkingSince = LocalDate.of(2026, 12, 28).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + 43_200_000) }
        val lantern = at(20.0) { copy(lanterns = mapOf("12-28" to "walk")) }
        assertEquals(Walker.Away, away.walker)
        for ((name, size, moment, shape, paper) in listOf(
            Case("dark", InkHomeSize.MEDIUM, at(13.0), 0.467, true), Case("away", InkHomeSize.MEDIUM, away, 0.467), Case("away-small", InkHomeSize.SMALL, away, 1.0),
            Case("lantern", InkHomeSize.MEDIUM, lantern, 0.467), Case("strip", InkHomeSize.MEDIUM, at(20.0), 0.27), Case("strip-evening", InkHomeSize.MEDIUM, at(15.0), 0.3),
            Case("tower", InkHomeSize.SMALL, lantern, 2.4), Case("tower-noon", InkHomeSize.SMALL, at(12.0), 1.7), Case("wide-small", InkHomeSize.SMALL, at(15.0), 0.75),
        )) keep(checkNotNull(picture(size, moment, shape, isDark = paper)), name)
    }

    private data class Case(val name: String, val size: InkHomeSize, val moment: InkHomeMoment, val shape: Double, val isDark: Boolean = false)

    @Test
    fun `it is never larger than what was painted, nor than there is room for`() {
        leave(InkHomeSize.LARGE, InkPaper.LIGHT, InkHomeLight.DAY)
        val image = checkNotNull(picture(InkHomeSize.LARGE, at(12.0), wide = 3000))
        assertEquals(820, image.width)
        val small = checkNotNull(picture(InkHomeSize.LARGE, at(12.0), wide = 3000, bytes = 1_000_000))
        assertTrue("${small.byteCount}", small.byteCount < 1_010_000)
        assertEquals("on a small widget no more than its own pixels", 300, checkNotNull(picture(InkHomeSize.LARGE, at(12.0), wide = 300)).width)
    }

    @Test
    fun `it reaches its own edges`() {
        val file = shelf.picture(InkHomeSize.LARGE, "light", InkHomeLight.DAY, "a").apply { checkNotNull(parentFile).mkdirs() }
        val white = Bitmap.createBitmap(820, 859, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        file.outputStream().use { white.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (wide in listOf(820, 377, 541)) {
            val image = checkNotNull(picture(InkHomeSize.LARGE, at(12.0), wide = wide))
            for (x in 0 until image.width) assertEquals("$wide $x", Color.WHITE, image.getPixel(x, image.height - 1))
            for (y in 0 until image.height) assertEquals("$wide $y", Color.WHITE, image.getPixel(image.width - 1, y))
        }
    }

    @Test
    fun `only the lit side of the moon can be seen`() {
        leave(InkHomeSize.MEDIUM, InkPaper.LIGHT, InkHomeLight.NIGHT)
        fun bright(isRightSide: Boolean, x: Int): Int {
            val moment = at(20.0).copy(lit = 0.5, isRightSide = isRightSide)
            return Color.red(checkNotNull(picture(InkHomeSize.MEDIUM, moment)).getPixel(x, 99))
        }
        assertTrue(bright(isRightSide = true, x = 780) > bright(isRightSide = true, x = 704) + 60)
        assertTrue(bright(isRightSide = false, x = 704) > bright(isRightSide = false, x = 780) + 60)
    }

    /** What the app writes down about its land. */
    private val lakeside by lazy { note.copy(reflections = InkHomeSize.entries.associate { it.key to checkNotNull(land.reflection(it)) }) }

    @Test
    fun `on nights when the moon is full it lies on the lake`() {
        leave(InkHomeSize.LARGE, InkPaper.LIGHT, InkHomeLight.NIGHT)
        val at = lakeside.reflections.getValue(InkHomeSize.LARGE.key)
        fun bright(moment: InkHomeMoment, note: InkHomeNote = lakeside): Int {
            val image = checkNotNull(picture(InkHomeSize.LARGE, moment, note = note))
            return Color.red(image.getPixel((at.x * 0.82).roundToInt(), (at.y * 0.82).roundToInt()))
        }
        val full = bright(at(21.0, day = 24))
        assertTrue("$full", full > 200)
        assertTrue("not when half of it is lit", bright(at(21.0, day = 24).copy(lit = 0.5)) < full - 60)
        assertTrue("nor on land without a lake", bright(at(21.0, day = 24), note) < full - 60)
    }

    @Test
    fun `the full moon on the lake in every size`() {
        for (paper in listOf(InkPaper.LIGHT, InkPaper.DARK)) for (size in InkHomeSize.entries) {
            leave(size, paper, InkHomeLight.NIGHT)
            keep(checkNotNull(picture(size, at(21.0, day = 24), note = lakeside.copy(paper = paper.key))), "full-${size.key}-${paper.key}")
        }
        val lantern = at(21.0, day = 24) { copy(lanterns = mapOf("12-24" to "walk")) }
        keep(checkNotNull(picture(InkHomeSize.LARGE, lantern, note = lakeside)), "full-lantern")
        keep(checkNotNull(picture(InkHomeSize.SMALL, at(21.0, day = 24), shape = 2.4, note = lakeside)), "full-tower")
        keep(checkNotNull(picture(InkHomeSize.MEDIUM, at(21.0, day = 24), shape = 0.27, note = lakeside)), "full-strip")
    }

    @Test
    fun `there is none with Ink off or before the app has painted`() {
        assertFalse(InkHomePicture(shelf, note, isDark = false).isReady(InkHomeSize.SMALL))
        assertNull(picture(InkHomeSize.SMALL, at(12.0)))
        leave(InkHomeSize.SMALL, InkPaper.LIGHT, InkHomeLight.DAY)
        assertNotNull(picture(InkHomeSize.SMALL, at(12.0)))
        assertNotNull("until the dark one is painted the other will do", picture(InkHomeSize.SMALL, at(12.0), isDark = true))
        assertNull(picture(InkHomeSize.SMALL, at(12.0), note = note.copy(isOn = false)))
        assertNull(picture(InkHomeSize.LARGE, at(12.0)))
    }
}
