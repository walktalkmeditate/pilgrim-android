// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLine
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.data.sounds.BreathPhase
import org.walktalkmeditate.pilgrim.data.sounds.BreathRhythm

/** `UnitTests/Ink/InkSittingTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkSittingTest {
    private fun walk(day: Int, latitude: Double?, longitude: Double?, line: EmakiLine? = EmakiWalks.loop): EmakiWalk =
        EmakiWalks.walk(EmakiWalks.hour(12.0, day = day, moon = MOON), latitude, longitude) { copy(line = line) }

    private fun sitting(sun: Double = 20.0, tall: Double = 2174.0, paper: InkPaper = InkPaper.LIGHT, route: List<List<Double>>? = null) =
        InkSitting(paper, tall, dayOfYear = 200.0, sunElevation = sun, route = route)

    // Which water

    @Test
    fun `the closest round walk is the water`() {
        val walks = listOf(walk(1, 40.0, 0.0), walk(2, 41.0, 0.0), walk(3, 45.0, 0.0))
        assertEquals(walks[1].id, InkSitting.water(walks, 40.8 to 0.0)?.id)
    }

    @Test
    fun `a stream is too narrow for a moon`() {
        val walks = listOf(walk(1, 45.0, 0.0), walk(2, 40.0, 0.0, EmakiWalks.line), walk(3, 40.0, 0.0, line = null))
        assertEquals(walks[0].id, InkSitting.water(walks, 40.0 to 0.0)?.id)
        assertNull(InkSitting.water(walks.drop(1), 40.0 to 0.0))
        assertNull(InkSitting.water(emptyList(), null))
    }

    @Test
    fun `an archived walk is nobody's water`() {
        assertNull(InkSitting.water(listOf(walk(1, 40.0, 0.0).copy(isReleased = true)), 40.0 to 0.0))
    }

    @Test
    fun `without a place it is the latest`() {
        val walks = listOf(walk(1, 40.0, 0.0), walk(2, 50.0, 0.0))
        assertEquals(walks[1].id, InkSitting.water(walks, null)?.id)
        assertEquals(walks[0].id, InkSitting.water(listOf(walk(1, null, null), walks[0]), 40.0 to 0.0)?.id)
    }

    @Test
    fun `the same road again is the latest walk on it`() {
        val walks = listOf(walk(1, 40.0, 0.0), walk(2, 40.0001, 0.0))
        assertEquals(walks[1].id, InkSitting.water(walks, 40.0 to 0.0)?.id)
    }

    @Test
    fun `the date line is no distance`() {
        val walks = listOf(walk(1, 0.0, 179.9), walk(2, 0.0, 170.0))
        assertEquals(walks[0].id, InkSitting.water(walks, 0.0 to -179.9)?.id)
    }

    // Where things are

    @Test
    fun `the moon lies on the water and the words below it on short and tall phones`() {
        for (tall in listOf(1779.0, 2174.0)) for (route in listOf(null, EmakiWalks.loop.route)) {
            val sitting = sitting(tall = tall, route = route)
            val ys = sitting.shore.map { it.y }
            assertTrue(sitting.moon.x in sitting.shore.minOf { it.x }..sitting.shore.maxOf { it.x })
            assertTrue(sitting.moon.y in ys.min()..ys.max())
            assertTrue(sitting.moon.radius > 60)
            assertTrue(sitting.words > ys.max())
            assertTrue("room for the time and Done", sitting.words < tall - 380)
        }
    }

    /** The middle of a bent lake may be land. */
    @Test
    fun `the moon finds the widest water of a bent lake`() {
        val turns = (0..40).map { it / 40.0 * 1.5 * PI }
        val route = turns.map { listOf(0.5 + 0.5 * cos(it), 0.5 + 0.5 * sin(it)) } + turns.reversed().map { listOf(0.5 + 0.2 * cos(it), 0.5 + 0.2 * sin(it)) }
        val sitting = sitting(route = route)
        assertTrue(InkSitting.holds(sitting.shore, sitting.moon.x, sitting.moon.y))
        assertFalse("its middle is land", InkSitting.holds(sitting.shore, sitting.place.x, sitting.place.y))
    }

    /** A tablet or an unfolded phone is not as tall as any iPhone. */
    @Test
    fun `on a wide screen the page keeps its height and loses its sky`() {
        assertEquals(2174.0, InkSitting.pageHeight(1000, 2174), 0.0)
        assertEquals(1779.0, InkSitting.pageHeight(1080, 1921), 0.5)
        assertEquals(InkSitting.SHORTEST, InkSitting.pageHeight(2000, 2300), 0.0)
        assertEquals("nothing was measured yet", 0.0, InkSitting.pageHeight(0, 0), 0.0)
    }

    // The light

    @Test
    fun `only another light is worth another painting`() {
        assertTrue(sitting(1.0).isAnotherLight(sitting(5.0)))
        assertFalse(sitting(1.0).isAnotherLight(sitting(2.0)))
        assertFalse("at noon nobody sees it", sitting(50.0).isAnotherLight(sitting(35.0)))
        assertFalse("nor at midnight", sitting(-50.0).isAnotherLight(sitting(-30.0)))
    }

    // The breath

    @Test
    fun `the moon opens with the breath`() {
        val breath = InkBreath(BreathPhase.INHALE, began = 100.0, lasts = 5.0)
        assertEquals(0.0, breath.open(100.0), 0.001)
        assertEquals(0.5, breath.open(102.5), 0.001)
        assertEquals(1.0, breath.open(105.0), 0.001)
        assertEquals("it waits for the next turn", 1.0, breath.open(300.0), 0.001)
        assertEquals(0.0, InkBreath(BreathPhase.EXHALE, 100.0, 7.0).open(107.0), 0.001)
        assertEquals(1.0, InkBreath(BreathPhase.HOLD_IN, 100.0, 7.0).open(103.0), 0.0)
        assertEquals(0.0, InkBreath(BreathPhase.HOLD_OUT, 100.0, 7.0).open(103.0), 0.0)
    }

    @Test
    fun `no rhythm jumps where one part ends and the next begins`() {
        for (rhythm in BreathRhythm.all.filterNot { it.isNone }) {
            val parts = rhythm.phases
            for ((part, next) in parts.zip(parts.drop(1) + parts.take(1))) {
                val end = InkBreath(part.first, 0.0, part.second).open(part.second)
                assertEquals(rhythm.name, end, InkBreath(next.first, part.second, next.second).open(part.second), 0.001)
            }
        }
    }

    @Test
    fun `without a rhythm the moon lies still`() {
        assertEquals(emptyList<Pair<BreathPhase, Double>>(), BreathRhythm.byId(6).phases)
        assertEquals(InkBreath.STILL.open(3.0), InkBreath.STILL.open(900.0), 0.0)
        assertNull(InkBreath.STILL.ring(3.0))
    }

    @Test
    fun `one ring leaves with each breath out`() {
        val out = InkBreath(BreathPhase.EXHALE, began = 100.0, lasts = 7.0)
        val early = checkNotNull(out.ring(101.0))
        val late = checkNotNull(out.ring(104.0))
        assertTrue(late.reach > early.reach)
        assertTrue(late.alpha < early.alpha)
        assertNull(out.ring(100 + InkBreath.RING_LASTS))
        assertNull(InkBreath(BreathPhase.INHALE, 100.0, 5.0).ring(101.0))
    }

    // While somebody sits

    @Test
    fun `the water settles in ten minutes`() {
        assertEquals(1.0, InkSettling.unrest(0.0), 0.0)
        assertTrue(InkSettling.unrest(300.0) < 0.6)
        assertEquals(0.0, InkSettling.unrest(600.0), 0.0)
        assertEquals(0.0, InkSettling.unrest(7200.0), 0.0)
        val strips = 0 until InkSettling.STRIPS
        for (strip in strips) assertEquals(0.0, InkSettling.shift(strip, 50.0, unrest = 0.0), 0.0)
        assertTrue(strips.map { InkSettling.shift(it, 50.0, unrest = 1.0) }.toSet().size > InkSettling.STRIPS / 2)
    }

    @Test
    fun `what comes down belongs to the season`() {
        assertEquals(
            listOf(InkAir.SNOW, InkAir.PETALS, InkAir.FIREFLIES, InkAir.LEAVES, InkAir.SNOW),
            listOf(10.0, 100.0, 200.0, 300.0, 350.0).map(InkFall::kind),
        )
    }

    @Test
    fun `it comes down onto the water and floats a while`() {
        val floating = InkFall.at(InkFall.FALLS + 20, number = 1)
        assertTrue(InkFall.at(0.0, number = 1).up < -300)
        assertEquals(0.0, InkFall.at(InkFall.FALLS, number = 1).up, 1.0)
        assertEquals(0.0, floating.up, 1.0)
        assertTrue(floating.alpha > 0.5)
        assertEquals(0.0, InkFall.at(InkFall.LASTS, number = 1).alpha, 0.01)
    }

    // The painting

    private fun keep(name: String, image: Bitmap) = System.getenv("INK_PICTURES")?.let { folder ->
        File(folder, "sitting-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `it is painted in one piece at any height`() {
        fun row(image: Bitmap, y: Int) = IntArray(1000).also { image.getPixels(it, 0, 1000, 0, y, 1000, 1) }.map { Color.red(it) }
        for (paper in InkPaper.entries) {
            val image = checkNotNull(InkPainter.paint(sitting(sun = -20.0, tall = 1779.0, paper = paper, route = EmakiWalks.loop.route)))
            assertEquals(1000 to 1779, image.width to image.height)
            fun step(y: Int) = row(image, y).zip(row(image, y + 1)) { a, b -> abs(a - b) }.average()
            assertTrue("$paper has a line where two windows meet", step(1499) < (1490 until 1499).maxOf(::step) * 1.25 + 0.3)
            keep("short-${paper.name.lowercase()}", image)
        }
    }

    @Test
    fun `whoever stops waiting gets nothing`() {
        assertNull(InkPainter.paint(sitting(), isWanted = { false }))
    }

    @Test
    fun `the moon on the water is a picture with nothing behind`() {
        val moon = InkPainter.reflection()
        assertEquals(InkReflection.WIDTH to InkReflection.HEIGHT, moon.width to moon.height)
        assertEquals(0, Color.alpha(moon.getPixel(3, 3)))
        assertTrue(Color.alpha(moon.getPixel(InkReflection.WIDTH / 2, InkReflection.MIDDLE.toInt())) > 200)
        keep("moon", moon)
    }

    /** There is one on the water already. */
    @Test
    fun `no moon stands in the sky`() {
        val land = sitting().land
        fun sky(moon: InkToday.Moon) =
            Color.red(checkNotNull(InkPainter.paint(land.copy(moon = moon), window = 0)).getPixel(land.moonX.toInt(), land.moonY.toInt()))
        assertTrue(land.moon.isHidden)
        assertTrue(sky(InkToday.Moon(lit = 1.0, isRightSide = true)) > sky(land.moon) + 20)
    }

    /** The pictures to look at, from a made-up walk that is not a circle. */
    @Test
    fun `pictures to look at`() {
        if (System.getenv("INK_PICTURES") == null) return
        val route = (0 until 90).map { step ->
            val turn = step / 90.0 * 2 * PI
            val wide = 1 + 0.25 * cos(2 * turn) + 0.12 * sin(3 * turn)
            listOf(0.5 + 0.5 * cos(turn) * wide, 0.5 + 0.4 * sin(turn) * wide)
        }
        for ((name, sitting) in listOf(
            "day" to sitting(sun = 35.0, route = route), "dusk" to sitting(sun = -2.0, route = route), "night" to sitting(sun = -25.0, route = route),
            "dark" to sitting(sun = 35.0, paper = InkPaper.DARK, route = route), "stars" to sitting(sun = -25.0, paper = InkPaper.CONSTELLATION, route = route),
            "short" to sitting(sun = 35.0, tall = 1779.0, route = route), "pond" to sitting(sun = 10.0),
        )) keep(name, checkNotNull(InkPainter.paint(sitting)))
    }

    private companion object { const val MOON = 330 }
}
