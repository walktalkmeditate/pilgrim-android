// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.ink.InkHomeLight
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWallLand
import org.walktalkmeditate.pilgrim.core.ink.InkWallMoment
import org.walktalkmeditate.pilgrim.core.ink.InkWallPage

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkWallAirTest {
    /** One pixel for each of the page. */
    private val page = InkWallPage(960, 2110)

    private fun today(day: Double, paper: InkPaper = InkPaper.LIGHT, weather: InkToday.Weather? = null) =
        InkWallLand(dayOfYear = day).today(page.room, paper, InkWallLand.Hour(InkHomeLight.DAY, 0.5, isRightSide = true, weather = weather))

    private fun draw(air: InkWallAir, top: Double, valley: Double = 0.5, strength: Double = 1.0): IntArray {
        val image = Bitmap.createBitmap(page.wide, page.high, Bitmap.Config.ARGB_8888)
        air.draw(Canvas(image), page, InkWallMoment(top, valley, 1.0, InkHomeMoment.Walker.Away, false, 0.0, 0, 0.0, null, 0.0, time = 5000.0), strength)
        return IntArray(page.wide * page.high).also { image.getPixels(it, 0, page.wide, 0, 0, page.wide, page.high) }
    }

    @Test
    fun `between the seasons there is nothing to draw`() {
        assertNull(InkWallAir.of(today(66.0), page.unit))
        assertNull(InkWallAir.of(today(257.0), page.unit))
    }

    @Test
    fun `its small picture is painted again only for another air`() {
        val snow = checkNotNull(InkWallAir.of(today(5.0), page.unit))
        assertSame(snow, InkWallAir.of(today(20.0), page.unit, snow))
        assertNotSame("by night it is white", snow, InkWallAir.of(today(5.0, InkPaper.DARK), page.unit, snow))
        assertNotSame(snow, InkWallAir.of(today(100.0), page.unit, snow))
        assertNotSame("on a larger screen", snow, InkWallAir.of(today(5.0), page.unit * 2, snow))
    }

    @Test
    fun `it comes down with the land and stays where it is along the valley`() {
        for (day in listOf(5.0, 100.0, 200.0, 300.0)) {
            val air = checkNotNull(InkWallAir.of(today(day), page.unit))
            val before = draw(air, top = 100.0)
            assertArrayEquals("$day", before, draw(air, top = 100.0, valley = 1.0))
            val after = draw(air, top = 160.0)
            // Away from the edges, where they come and go.
            val rows = 400 until page.high - 400
            var seen = 0
            for (row in rows) for (x in 0 until page.wide) {
                val pixel = before[row * page.wide + x]
                if (Color.alpha(pixel) > 0) seen += 1
                assertEquals("$day $x $row", Color.alpha(pixel).toDouble(), Color.alpha(after[(row - 60) * page.wide + x]).toDouble(), 2.0)
            }
            assertTrue("$day $seen", seen > 100)
        }
    }

    @Test
    fun `it fades as a whole`() {
        val air = checkNotNull(InkWallAir.of(today(100.0), page.unit))
        assertEquals(204, draw(air, 100.0).maxOf(Color::alpha))
        assertEquals(51.0, draw(air, 100.0, strength = 0.25).maxOf(Color::alpha).toDouble(), 2.0)
        assertEquals(0, draw(air, 100.0, strength = 0.0).maxOf(Color::alpha))
    }
}
