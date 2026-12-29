// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes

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
