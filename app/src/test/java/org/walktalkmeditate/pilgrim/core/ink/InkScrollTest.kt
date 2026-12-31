// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
import org.walktalkmeditate.pilgrim.core.ink.InkScroll.Numbers
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Figure
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Visitor
import org.walktalkmeditate.pilgrim.domain.honor.HonorWayKind
import org.walktalkmeditate.pilgrim.domain.seek.SeekDirectionHint
import org.walktalkmeditate.pilgrim.domain.seek.SeekGlanceState
import org.walktalkmeditate.pilgrim.walk.honor.HonorGlanceState

/** `UnitTests/Ink/InkScrollTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkScrollTest {
    private fun numbers(meters: Number, change: Numbers.() -> Numbers = { this }) = Numbers(meters.toDouble(), sun = 20.0).change()

    private fun InkScroll.walk(from: Int = 0, to: Number, by: Int = 15, change: Numbers.() -> Numbers = { this }): List<InkTile> =
        generateSequence(from.toDouble()) { it + by }.takeWhile { it <= to.toDouble() }.map { next(numbers(it, change)) }.toList()

    private fun honor(remaining: Int, isOnWay: Boolean = true, isArrived: Boolean = false) = HonorGlanceState(remaining, isOnWay, isArrived, HonorWayKind.SHARED)

    private fun seek(bucket: Int, hint: SeekDirectionHint? = null, isComplete: Boolean = false) = SeekGlanceState(bucket, hint, isComplete)

    // The scroll

    @Test
    fun `one scene is one kilometer or one mile`() {
        for ((isImperial, unit) in listOf(false to 1000.0, true to 1609.344)) {
            val scroll = InkScroll(seed = 7, isImperial = isImperial)
            assertEquals(4, scroll.walk(to = unit * 5 - 1).maxOf { it.turn })
            assertEquals(5, scroll.next(numbers(unit * 5 + 1)).turn)
        }
    }

    @Test
    fun `it begins at the house and never shows a scene twice in a row`() {
        for (seed in 0 until 40) {
            val kinds = InkScroll(seed, isImperial = false).walk(to = 20_000, by = 50).distinctBy { it.turn }.map { it.kind }
            assertEquals(Kind.HOME, kinds.first())
            assertFalse(Kind.HOME in kinds.drop(1))
            assertTrue("$kinds", kinds.zipWithNext().all { (one, next) -> one != next })
            assertTrue(kinds.containsAll(listOf(Kind.WATER, Kind.TREE, Kind.PINES, Kind.LANTERN)))
        }
    }

    @Test
    fun `where they stand is how much of the scene is walked`() {
        val tiles = InkScroll(seed = 7, isImperial = false).walk(to = 1999)
        for ((before, now) in tiles.zipWithNext()) if (before.turn == now.turn) assertTrue(now.x > before.x)
        assertTrue(tiles.all { it.x in 100..900 })
        assertEquals(890.0, tiles.last().x.toDouble(), 15.0)
    }

    @Test
    fun `a phone that was deaf for a while goes on where the walker is`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        scroll.next(numbers(200))
        assertEquals("it rolls once, and not past seven scenes", 1, scroll.next(numbers(7300)).turn)
        assertEquals(1, scroll.next(numbers(7999)).turn)
        assertEquals(2, scroll.next(numbers(8010)).turn)
    }

    // They do what you do

    @Test
    fun `whoever meditates sits by the water and goes on from there`() {
        for (seed in 0 until 20) {
            val scroll = InkScroll(seed, isImperial = false)
            scroll.walk(to = 2400)
            val seated = scroll.next(numbers(2400) { copy(isMeditating = true) })
            assertEquals(Kind.WATER, seated.kind)
            assertEquals(Figure.SITTING, seated.figure)
            assertTrue("beside the lake", seated.x in 280..860)
            val later = scroll.next(numbers(2400) { copy(isMeditating = true) })
            assertEquals("it does not roll while they sit", seated.turn, later.turn)
            assertTrue(later.count > seated.count)
            val up = scroll.next(numbers(2415))
            assertEquals(listOf(Kind.WATER, Kind.WATER), listOf(up.kind, scroll.next(numbers(2999)).kind))
            assertEquals(Figure.WALKING, up.figure)
            assertNotEquals("never the same scene twice in a row", Kind.WATER, scroll.next(numbers(3001)).kind)
        }
    }

    @Test
    fun `whoever sits down close to the gate or a clearing is left in peace`() {
        for ((kind, change) in listOf<Pair<Kind, Numbers.() -> Numbers>>(Kind.GATE to { copy(honor = honor(500)) }, Kind.CLEARING to { copy(seek = seek(500)) })) {
            val scroll = InkScroll(seed = 7, isImperial = false)
            assertEquals(kind, scroll.next(numbers(3500, change)).kind)
            val seated = List(5) { scroll.next(numbers(3500) { change().copy(isMeditating = true) }) }
            assertEquals("$kind", listOf(Kind.WATER), seated.map { it.kind }.distinct())
            assertEquals("it does not roll while they sit", 1, seated.map { it.turn }.distinct().size)
            assertEquals("and then it is there again", kind, scroll.next(numbers(3510, change)).kind)
        }
    }

    @Test
    fun `where they spoke a light stays`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        scroll.walk(to = 1200)
        assertEquals(1, scroll.next(numbers(1215) { copy(isSpeaking = true) }).lights.size)
        assertEquals("not one for every step", 1, scroll.next(numbers(1216) { copy(isSpeaking = true) }).lights.size)
        val last = scroll.walk(from = 1230, to = 1980) { copy(isSpeaking = true) }.last()
        assertEquals(12, last.lights.size)
        assertEquals(last.lights.sorted(), last.lights)
        assertEquals("they stay when nobody speaks any more", 12, scroll.next(numbers(1990)).lights.size)
        assertEquals(emptyList<Int>(), scroll.next(numbers(2010)).lights)
    }

    @Test
    fun `the gate stands in the last kilometer and they reach it`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        assertNotEquals(Kind.GATE, scroll.next(numbers(3000) { copy(honor = honor(2000)) }).kind)
        val far = scroll.next(numbers(4100) { copy(honor = honor(900)) })
        assertEquals(Kind.GATE, far.kind)
        val near = scroll.next(numbers(4900) { copy(honor = honor(100)) })
        val off = scroll.next(numbers(4990) { copy(honor = honor(100, isOnWay = false)) })
        assertTrue(near.x > far.x)
        assertEquals("a kilometer that ends meanwhile does not roll the gate away", far.turn, near.turn)
        assertEquals(near.x to Figure.STANDING, off.x to off.figure)
        val there = scroll.next(numbers(5000) { copy(honor = honor(0, isArrived = true)) })
        assertEquals(InkTile.GATE, there.x)
        assertEquals(Kind.GATE, scroll.next(numbers(5300) { copy(honor = honor(0, isArrived = true)) }).kind)
        assertNotEquals("whoever walks on leaves it behind", Kind.GATE, scroll.next(numbers(6010) { copy(honor = honor(0, isArrived = true)) }).kind)
    }

    @Test
    fun `the clearing comes out of the mist`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        assertNotEquals(Kind.CLEARING, scroll.next(numbers(1100) { copy(seek = seek(1500)) }).kind)
        val tiles = listOf(900, 600, 300, 0).map { bucket -> scroll.next(numbers(2000 - bucket) { copy(seek = seek(bucket)) }) }
        assertTrue(tiles.all { it.kind == Kind.CLEARING && it.turn == tiles[0].turn })
        assertEquals(tiles.map { it.mist }.sortedDescending(), tiles.map { it.mist })
        assertEquals(1.0 to 0.0, tiles[0].mist to tiles[3].mist)
        assertNotEquals("the next clearing is far again", Kind.CLEARING, scroll.next(numbers(2100) { copy(seek = seek(1400)) }).kind)
    }

    @Test
    fun `it never tells a direction`() {
        fun tiles(hint: SeekDirectionHint) = InkScroll(seed = 7, isImperial = false).walk(to = 2000) { copy(seek = seek(300, hint)) }
        for (hint in SeekDirectionHint.entries) assertEquals(tiles(SeekDirectionHint.AHEAD), tiles(hint))
    }

    // The day, and somebody by the trail

    @Test
    fun `the light is that of the sun`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        assertEquals(
            listOf(InkHomeLight.NOON, InkHomeLight.DAY, InkHomeLight.LOW, InkHomeLight.DUSK, InkHomeLight.LATE, InkHomeLight.NIGHT),
            listOf(40.0, 14.0, 5.0, -3.0, -9.0, -30.0).map { sun -> scroll.next(numbers(100) { copy(sun = sun) }).light },
        )
    }

    @Test
    fun `somebody waits once and never in the first scene`() {
        val visitors = mutableSetOf<Visitor>()
        for (seed in 0 until 60) {
            fun tiles() = InkScroll(seed, isImperial = false).walk(to = 9000, by = 100)
            val tiles = tiles()
            val turns = tiles.filter { it.visitor != null }.map { it.turn }.toSet()
            assertEquals(1, turns.size)
            assertFalse(0 in turns)
            visitors += tiles.mapNotNull { it.visitor }
            assertEquals("the same walk meets the same one", tiles, tiles())
        }
        assertEquals(Visitor.entries.toSet(), visitors)
    }

    // Coming home

    @Test
    fun `coming home the scroll rolls back to the house`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        val last = scroll.walk(to = 3300).last()
        val home = scroll.home()
        assertEquals(Kind.HOME to Figure.GREETING, home.kind to home.figure)
        assertTrue(home.isBack)
        assertEquals(emptyList<Int>(), home.lights)
        assertNull(home.visitor)
        assertTrue(home.turn > last.turn)
        assertEquals(last.light, home.light)
    }

    @Test
    fun `a short walk comes home without rolling`() {
        val scroll = InkScroll(seed = 7, isImperial = false)
        val last = scroll.walk(to = 400).last()
        val home = scroll.home()
        assertEquals("they are at the house already", last.turn, home.turn)
        assertTrue(home.x < last.x)
    }

    // The painting

    @Test
    fun `every scene ends in the same mist on both sides`() {
        for ((paper, light) in listOf(InkPaper.LIGHT to InkHomeLight.DAY, InkPaper.LIGHT to InkHomeLight.NIGHT, InkPaper.DARK to InkHomeLight.DAY)) {
            val sides = Kind.entries.map { kind ->
                val image = checkNotNull(InkPainter.paint(InkScrollScene(kind, paper, light, dayOfYear = 300.0, moon = InkToday.Moon(lit = 0.7, isRightSide = true))))
                assertEquals(1000 to 431, image.width to image.height)
                // The mean of small patches, because the paper has a grain of its own.
                listOf(0, 990).flatMap { left -> (240 until 420 step 20).map { top -> image.green(left, top) } }
            }
            for (side in sides) assertTrue("$paper $light: $side and ${sides[0]}", side.zip(sides[0]).all { (one, other) -> abs(one - other) <= 6 })
        }
    }

    private fun Bitmap.green(left: Int, top: Int): Int = IntArray(200).also { getPixels(it, 0, 10, left, top, 10, 20) }.sumOf { (it shr 8) and 0xFF } / 200

    @Test
    fun `a scene that is no longer wanted is not painted`() {
        assertNull(InkPainter.paint(InkScrollScene(Kind.TREE, InkPaper.LIGHT, InkHomeLight.DAY, 300.0, InkToday.Moon(0.7, true))) { false })
    }

    @Test
    fun `the walker stands on the trail`() {
        for (kind in Kind.entries) {
            assertEquals("one scene goes over into the next", InkTile.trail(940.0, kind), InkTile.trail(60.0, if (kind == Kind.HOME) Kind.TREE else kind), 6.0)
        }
        assertTrue("the door is a little higher than the trail", InkTile.trail(210.0, Kind.HOME) < 320)
    }

    // Made-up walks that both phones must turn into the same scroll

    @Serializable
    private data class Tile(
        val count: Int, val turn: Int, val kind: String, val x: Int, val figure: String, val light: String, val lights: List<Int>, val visitor: String? = null,
        val mist: Double, val isBack: Boolean,
    ) {
        constructor(tile: InkTile) : this(
            tile.count, tile.turn, tile.kind.name.lowercase(), tile.x, tile.figure.name.lowercase(), tile.light.key, tile.lights, tile.visitor?.name?.lowercase(),
            tile.mist, tile.isBack,
        )
    }

    @Serializable
    private data class Step(
        val meters: Double, val sun: Double, val isMeditating: Boolean, val isSpeaking: Boolean, val isOnWay: Boolean, val isArrived: Boolean, val isFound: Boolean,
        val toClearing: Int? = null, val toEnd: Int? = null, val tile: Tile,
    )

    @Serializable
    private data class Walk(val name: String, val seed: Int, val isImperial: Boolean, val steps: List<Step>, val home: Tile)

    /** The file is written by the iPhone's test, and is a copy of `UnitTests/Fixtures/Ink/scroll.json`. */
    @Test
    fun `made-up walks make the scroll that is written down`() {
        val file = checkNotNull(javaClass.classLoader?.getResourceAsStream("ink/scroll.json")).bufferedReader().use { it.readText() }
        val walks = Json.decodeFromString<List<Walk>>(file)
        for (walk in walks) {
            val scroll = InkScroll(walk.seed, walk.isImperial)
            for (step in walk.steps) {
                val tile = scroll.next(
                    Numbers(
                        step.meters, step.sun, step.isMeditating, step.isSpeaking,
                        seek = step.toClearing?.let { seek(it, isComplete = step.isFound) }, honor = step.toEnd?.let { honor(it, step.isOnWay, step.isArrived) },
                    ),
                )
                assertEquals("${walk.name} at ${step.meters}", step.tile, Tile(tile))
            }
            assertEquals(walk.name, walk.home, Tile(scroll.home()))
        }
        assertEquals(4, walks.size)
    }
}
