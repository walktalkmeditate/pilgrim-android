// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** `UnitTests/Ink/InkSceneTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkSceneTest {
    private fun scene(paper: InkPaper = InkPaper.LIGHT, change: EmakiWalk.() -> EmakiWalk = { this }): InkScene? {
        val walks = EmakiWalks.moon(MOON, 5) { index -> copy(line = EmakiWalks.loop).let { if (index == 2) it.change() else it } }
        val book = EmakiBook(walks, EmakiLedger(), EmakiWishes(), EmakiWalks.day(20.0, MOON))
        return InkScene.of(walks[2].id, EmakiRoll(book, 0), InkLand.of(book), paper)
    }

    @Test
    fun `it knows the hour the water and what was left`() {
        val day = checkNotNull(scene { copy(mark = EmakiMark.PEACEFUL, talkMinutes = 12.0) })
        assertTrue(day.sunElevation > 10)
        assertEquals(InkTrace.Kind.PINES, day.trace?.kind)
        assertEquals(3, day.visits)
        assertTrue(day.hasBirds)
        assertFalse(day.isDarkAbove)
        val late = EmakiWalks.hour(23.0, day = 3, moon = MOON)
        assertTrue(checkNotNull(scene { copy(start = late, end = late.plusSeconds(1800)) }).isDarkAbove)
        assertFalse(checkNotNull(scene { copy(talkMinutes = 1.0) }).hasBirds)
        assertNull("a released walk has none", scene { copy(isReleased = true, line = null) })
    }

    @Test
    fun `it is painted at every hour and ends in bare paper`() {
        for (paper in InkPaper.entries) {
            val image = checkNotNull(InkPainter.paint(checkNotNull(scene(paper) { copy(mark = EmakiMark.TRANSFORMATIVE, talkMinutes = 40.0, sitMinutes = 20.0) })))
            keep(image, "scene-$paper")
            val row = IntArray(1000).also { image.getPixels(it, 0, 1000, 0, 1499, 1000, 1) }
            val red = when (paper) {
                InkPaper.LIGHT -> 0.953
                InkPaper.DARK -> 0.18
                InkPaper.CONSTELLATION -> 0.12
            }
            assertEquals(red * 255, row.map { (it shr 16) and 255 }.average(), 5.0)
        }
        assertNull("not when nobody wants it", InkPainter.paint(checkNotNull(scene())) { false })
    }

    @Test
    fun `a walk too short to draw is still painted`() {
        val scene = checkNotNull(scene { copy(line = null) })
        assertFalse(scene.hasWater)
        assertNotNull(InkPainter.paint(scene)?.also { keep(it, "scene-trail") })
    }

    private fun keep(image: Bitmap, name: String) {
        if (System.getenv("EMAKI_KEEP") == null) return
        val folder = File("build/ink").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val MOON = 330
    }
}
