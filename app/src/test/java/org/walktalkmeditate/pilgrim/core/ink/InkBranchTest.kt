// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.ink.InkBranch.Season

/** `UnitTests/Ink/InkBranchTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkBranchTest {
    private fun InkSway.run(seconds: Double, perSecond: Double = 0.0) = repeat((seconds * 60).toInt()) {
        push(perSecond / 60)
        step(1.0 / 60)
    }

    @Test
    fun `it hangs still until something moves it`() {
        val sway = InkSway().apply { run(1.0) }
        assertTrue(sway.isStill)
        assertEquals(0.0, sway.swing, 0.0)
    }

    @Test
    fun `a fast scroll moves it more than a slow one`() {
        val slow = InkSway().apply { run(0.4, perSecond = 500.0) }
        val fast = InkSway().apply { run(0.4, perSecond = 6000.0) }
        assertTrue(slow.swing > 0)
        assertTrue(fast.swing > slow.swing * 2)
        assertTrue(fast.bend > slow.bend * 2)
    }

    @Test
    fun `it moves with the hand`() {
        val down = InkSway().apply { run(0.3, perSecond = 2000.0) }
        val up = InkSway().apply { run(0.3, perSecond = -2000.0) }
        assertTrue(down.bend > 0)
        assertEquals(-down.bend, up.bend, 1e-9)
    }

    @Test
    fun `after the scroll it rocks both ways and comes to rest`() {
        val sway = InkSway().apply { run(0.5, perSecond = 5000.0) }
        val swings = List(120) { sway.step(1.0 / 60).let { sway.swing } }
        assertTrue("it swings past the middle", swings.min() < -0.01)
        sway.run(12.0)
        assertTrue("or it would keep the phone awake for nothing", sway.isStill)
    }

    @Test
    fun `no scroll throws it around`() {
        val sway = InkSway()
        repeat(20) { turn ->
            sway.run(0.35, perSecond = if (turn % 2 == 0) 60_000.0 else -60_000.0)
            assertTrue(abs(sway.swing) < 0.62)
            assertTrue(abs(sway.bend) < 0.16)
        }
        // After a pause the first frame can be very late.
        sway.push(4000.0)
        sway.step(5.0)
        assertTrue(abs(sway.swing) < 0.62)
    }

    @Test
    fun `a breeze is small`() {
        val sway = InkSway().apply { breeze() }
        val most = List(240) { sway.step(1.0 / 60).let { abs(sway.swing) } }.max()
        assertTrue(most > 0.02 && most < 0.12)
    }

    @Test
    fun `it rises just above the words it would cover`() {
        assertEquals(0.0, InkBranch.lift(emptyList()))
        assertEquals(0.0, InkBranch.lift(listOf(0.0..40.0, 900.0..940.0)))
        val lowest = InkBranch.LEAVES.start
        val lift = checkNotNull(InkBranch.lift(listOf(lowest + 20..lowest + 60)))
        assertTrue(lowest + lift > lowest + 60 && lowest + lift < lowest + 90)
        val dip = checkNotNull(InkBranch.lift(listOf(InkBranch.LEAVES.endInclusive - 20..InkBranch.LEAVES.endInclusive + 25)))
        assertTrue("words at its tip need only a little room", dip < -20 && dip > -45)
        assertNull("no height is free", InkBranch.lift(List(8) { 200.0 + it * 90..240.0 + it * 90 }))
    }

    @Test
    fun `it follows the seasons of both halves of the world`() {
        fun seasons(isSouthern: Boolean) = listOf(1, 4, 7, 10, 12).map { Season.on(LocalDate.of(2026, it, 15), isSouthern) }
        assertEquals(listOf(Season.WINTER, Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER), seasons(isSouthern = false))
        assertEquals(listOf(Season.SUMMER, Season.AUTUMN, Season.WINTER, Season.SPRING, Season.SUMMER), seasons(isSouthern = true))
    }

    /** [InkBranch.LEAVES] is what words are kept clear of, so nothing may be painted beyond it. */
    @Test
    fun `each season has its own branch where it is said to be`() {
        val pictures = Season.entries.associateWith { InkBranch.paint(it, isNight = false) }
        for ((season, picture) in pictures) {
            val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
            val clear = pixels.count { it ushr 24 == 0 } / pixels.size.toDouble()
            assertTrue("$season leaves $clear", clear in 0.4..0.95)
            val rows = (0 until picture.height).filter { row -> (0 until picture.width).any { pixels[row * picture.width + it] ushr 24 > 40 } }
            val top = EmakiCanvas.H - InkBranch.FRAME.y0 - rows.first()
            val bottom = EmakiCanvas.H - InkBranch.FRAME.y0 - rows.last()
            assertTrue("$season $bottom to $top", top <= InkBranch.LEAVES.endInclusive && bottom >= InkBranch.LEAVES.start)
            if (System.getenv("EMAKI_KEEP") != null) {
                val folder = File("build/ink").apply { mkdirs() }
                File(folder, "branch-$season.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertEquals(4, pictures.values.distinctBy { it.getPixel(200, 200) to it.getPixel(150, 230) to it.getPixel(260, 150) }.size)
        assertNotNull(InkBranch.paintTag(isNight = true))
    }
}
