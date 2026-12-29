// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRule
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.emaki.paintBirds
import org.walktalkmeditate.pilgrim.core.emaki.paintMoonIn
import org.walktalkmeditate.pilgrim.core.emaki.paintMurmur
import org.walktalkmeditate.pilgrim.core.emaki.paintReturningLake

/** `UnitTests/Ink/InkPainterTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkPainterTest {
    private fun land(vararg counts: Pair<Int, Int>) = InkLand.of(
        EmakiBook(
            counts.flatMap { (moon, count) ->
                EmakiWalks.moon(moon, count) { copy(line = if (it % 2 == 0) EmakiWalks.loop else EmakiWalks.line, km = it * 2.0) }
            },
            EmakiLedger(), EmakiWishes(), EmakiWalks.day(28.0, MOON),
        ),
    )

    /** The rows on both sides of an edge must be as alike as any two neighbors inside a page. */
    @Test
    fun `nothing shows where two pages meet`() {
        val land = land(MOON - 2 to 4, MOON - 1 to 5, MOON to 6)
        for (paper in listOf(InkPaper.LIGHT, InkPaper.DARK)) {
            val pages = (0 until land.pageCount).map { number -> checkNotNull(InkPainter.paint(land.page(number, paper))).also { keep(it, "$paper-$number") } }
            pages.zipWithNext().forEachIndexed { number, (lower, upper) -> assertMeets(upper, lower, "$paper above page $number") }
        }
    }

    /** Years, rare moons and the house, laid across an edge. */
    @Test
    fun `time and rare moons have no edge either`() {
        val land = land(MOON - 2 to 4, MOON - 1 to 5, MOON to 6)
        for (paper in listOf(InkPaper.LIGHT, InkPaper.DARK)) for (rule in listOf(EmakiRule.BLUE_MOON, EmakiRule.ECLIPSE, null)) {
            fun page(number: Int) = checkNotNull(
                InkPainter.paint(
                    land.page(number, paper).copy(
                        rares = listOfNotNull(rule?.let { InkPage.Rare(it, foot = InkPage.HEIGHT - 700, top = InkPage.HEIGHT + 60) }),
                        years = 1, turns = listOf(InkPage.HEIGHT + 90), door = InkPage.Door(400.0, InkPage.HEIGHT - 60, 100.0),
                        trailFrom = InkPage.HEIGHT - 50, trailTo = InkPage.HEIGHT + 1600,
                    ),
                ),
            ).also { keep(it, "time-$paper-$rule-$number") }
            val upper = page(1)
            val lower = page(0)
            val inside = (1380 until 1499).map { difference(upper, it, upper, it + 1) } + (0 until 40).map { difference(lower, it, lower, it + 1) }
            assertTrue("$rule on $paper", difference(upper, 1499, lower, 0) <= inside.max() * 1.1 + 0.1)
        }
    }

    /** Moonlight reaches beyond the moon's own sky, onto a page that has none of it. */
    @Test
    fun `moonlight has no edge either`() {
        val land = (1..28).map { land(MOON - 1 to it, MOON to 4) }.first { InkPage.HEIGHT - it.moons[0].top % InkPage.HEIGHT in 1.0..160.0 }
        val number = (land.moons[0].top / InkPage.HEIGHT).toInt()
        assertMeets(
            checkNotNull(InkPainter.paint(land.page(number + 1, InkPaper.DARK))), checkNotNull(InkPainter.paint(land.page(number, InkPaper.DARK))), "moonlight",
        )
    }

    /** Everything a walk can leave, set down on an edge. */
    @Test
    fun `what walks left has no edge either`() {
        val colors = listOf(listOf(200.0, 80.0, 90.0), listOf(250.0, 220.0, 60.0))
        for (paper in listOf(InkPaper.LIGHT, InkPaper.DARK)) for (kind in InkTrace.Kind.entries) {
            fun page(number: Int) = InkPage(
                number, paper, emptyList(), emptyList(), emptyList(), emptyList(), 0.0, 0.0, emptyList(),
                marks = listOf(InkPage.Mark(850.0, InkPage.HEIGHT - 60, 150.0, InkTrace(kind, amount = 4, colors = colors), 200.0, kind.ordinal)),
                birds = listOf(InkPage.Birds(300.0, InkPage.HEIGHT, if (kind.ordinal % 2 == 0) 12.0 else 60.0, kind.ordinal)),
            )
            val upper = checkNotNull(InkPainter.paint(page(1)))
            val lower = checkNotNull(InkPainter.paint(page(0)))
            keep(lower, "trace-$paper-$kind")
            val inside = (1380 until 1499).map { difference(upper, it, upper, it + 1) } + (0 until 40).map { difference(lower, it, lower, it + 1) }
            assertTrue("$kind on $paper", difference(upper, 1499, lower, 0) <= inside.max() * 1.1 + 0.1)
        }
    }

    /** Two sheets that both show a thing must show the same thing, or it would tear where pages meet. */
    @Test
    fun `a sheet paints the same wherever it begins`() {
        val walk = EmakiBook(listOf(EmakiWalks.walk(EmakiWalks.day(3.0, MOON)) { copy(line = EmakiWalks.loop) }), EmakiLedger(), EmakiWishes(), EmakiWalks.day(20.0, MOON))
            .let { it.painted(it.walks[0], 0, 12.0) { null } }
        val things = mutableMapOf<String, EmakiStage.(Double) -> Unit>()
        for (visits in listOf(1, 7, 12, 42, 77, 108)) {
            things["lake after $visits visits"] = { y -> paintMoonIn(paintReturningLake(walk, 500.0, y, 270.0, 0.5, visits), 0.4) }
        }
        for (kind in InkTrace.Kind.entries) {
            val trace = InkTrace(kind, amount = 4, colors = listOf(listOf(200.0, 80.0, 90.0), listOf(250.0, 220.0, 60.0)))
            val mark = InkPage.Mark(500.0, 0.0, 150.0, trace, 200.0, kind.ordinal)
            things["$kind"] = { y -> paint(mark, y, InkPainter.PAPER, isNight = kind.ordinal % 2 == 0) }
        }
        things["birds"] = { y -> paintBirds(12.0, 500.0, y, 0.2, EmakiRandom(3)) }
        things["a flock"] = { y -> paintMurmur(60.0, 500.0, y, 0.0, EmakiRandom(3)) }
        val torn = things.mapNotNull { (name, paint) ->
            // The second sheet begins just above the middle of it, and shows only its lower part.
            fun sheet(top: Double) = InkPainter.stage().apply {
                canvas.isWindow = true
                canvas.top = top
                canvas.paper = InkPainter.PAPER
                canvas.fill(InkPainter.PAPER)
                paint(700 - top)
            }.canvas.pixels
            val whole = sheet(0.0)
            val half = sheet(670.0)
            // Ten pixels in a row, because single ones on the edge of a stroke may differ.
            val worst = (0 until 40_000).maxOf { run -> (0 until 30).sumOf { abs(whole[run * 30 + it + 670 * 3000] - half[run * 30 + it]).toDouble() } / 30 }
            if (worst < 0.03) null else "$name: $worst"
        }
        assertEquals(emptyList<String>(), torn)
    }

    @Test
    fun `the same page is always the same picture and stops when it is not wanted`() {
        val page = land(MOON to 6).page(1, InkPaper.LIGHT)
        assertTrue(checkNotNull(InkPainter.paint(page)).sameAs(InkPainter.paint(page)))
        assertTrue(InkPainter.paint(page) { false } == null)
    }

    private fun assertMeets(upper: Bitmap, lower: Bitmap, what: String) {
        val inside = (1380 until 1499).maxOf { difference(upper, it, upper, it + 1) }
        val edge = difference(upper, 1499, lower, 0)
        assertTrue("$what: $edge against $inside", edge <= inside * 1.1 + 0.1)
    }

    private fun difference(a: Bitmap, row: Int, b: Bitmap, other: Int): Double {
        val one = IntArray(1000).also { a.getPixels(it, 0, 1000, 0, row, 1000, 1) }
        val two = IntArray(1000).also { b.getPixels(it, 0, 1000, 0, other, 1000, 1) }
        return one.indices.sumOf { x -> listOf(0, 8, 16).sumOf { abs(((one[x] shr it) and 255) - ((two[x] shr it) and 255)) } } / 3000.0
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
