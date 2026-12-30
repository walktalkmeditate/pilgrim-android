// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRule
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar

/**
 * A year as one tall picture: its moons above each other, each a range of
 * hills in its season with its largest water, on one trail from the first to
 * the last. The land itself would be about fifty times as high as it is wide.
 *
 * Ported from `Pilgrim/Models/Ink/InkYear.swift`.
 *
 * @property moons oldest first.
 * @property sunElevation the light of the last one, in whose sky the picture ends.
 */
internal data class InkYear(val year: Int, val moons: List<Moon>, val sunElevation: Double, val walkCount: Int, val km: Double) {
    /** @property water its largest. Null when all routes are gone, or none was long enough. */
    data class Moon(
        val index: Int,
        val dayOfYear: Double,
        val rule: EmakiRule?,
        val water: EmakiMonth.Walk?,
        val trace: InkTrace?,
        val walks: Int,
        val talkMinutes: Double,
    )

    val height: Double get() = max(InkPage.HEIGHT, FOOT + moons.size * BAND + HEAD)
    val pageCount: Int get() = ceil(height / InkPage.HEIGHT).toInt()

    /** A short year begins higher up, and the empty land is below it. */
    private fun bottom(number: Int): Double = height - HEAD - (moons.size - number) * BAND

    /** Where the land of a moon begins. */
    fun foot(number: Int): Double = bottom(number)

    /** Where its trail goes over the last mountain. */
    val passes: List<InkPage.Pass> get() = listOfNotNull(moons.lastOrNull()?.let { InkPage.Pass(up = height - 240, x = if (it.index % 2 != 0) 742.0 else 262.0) })

    /** Pages as those of the land, from the bottom up. */
    fun pages(paper: InkPaper): List<InkPage> {
        val last = moons.lastOrNull() ?: return emptyList()
        val isLeft = last.index % 2 != 0
        val isEclipsed = last.rule == EmakiRule.ECLIPSE
        val sky = InkPage.Sky(last.index, height, last.dayOfYear, if (isEclipsed) -16.0 else sunElevation, isLeft, isEclipsed)
        val top = InkLand.Moon(last.index, foot = height - HEAD, top = height, hasSky = true, dayOfYear = last.dayOfYear, sunElevation = sunElevation)
        val all = moons.indices
        return List(pageCount) { number ->
            InkPage(
                number = number, paper = paper, skies = listOf(sky), hills = InkHills.range(top) + all.reversed().flatMap(::hills), waters = all.mapNotNull(::water),
                passes = listOf(top.pass), trailFrom = max(70.0, number * InkPage.HEIGHT - 120),
                trailTo = min(height + 60, (number + 1) * InkPage.HEIGHT + 120), dots = all.flatMap(::dots), marks = all.reversed().mapNotNull(::mark),
                birds = all.mapNotNull(::birds),
                rares = all.mapNotNull { index ->
                    val rule = moons[index].rule?.takeIf { it != EmakiRule.NO_WALKS } ?: return@mapNotNull null
                    InkPage.Rare(rule, foot = bottom(index), // The last one ends far above the picture, or its ink would fade toward the upper edge.
                        top = if (index == moons.lastIndex) height + 400 else bottom(index) + BAND)
                },
            )
        }
    }

    // One moon

    private fun isLeft(number: Int) = moons[number].index % 2 == 0

    private fun hills(number: Int): List<InkPage.Hill> {
        val moon = moons[number]
        val foot = bottom(number)
        val r = EmakiRandom(moon.index * 53 + 7)
        val snow = if (moon.dayOfYear > 335 || moon.dayOfYear < 60) 0.7 else 0.0
        fun hill(x: Double, up: Double, width: Double, height: Double, tone: Double, sharp: Double, seed: Double) = InkPage.Hill(
            x = if (isLeft(number)) x else 1000 - x, base = foot + up, width = width, height = height, seed = moon.index % 97 * 11 + seed, tone = tone,
            sharp = sharp, mist = 1.1, snow = if (sharp > 1) snow else snow * 0.5, dayOfYear = moon.dayOfYear,
        )
        // From the farthest to the nearest.
        return listOf(
            hill(560 + 90 * r(), 262.0, 330.0, 62 + 22 * r(), tone = 0.3, sharp = 0.5, seed = 3.1),
            hill(935 - 60 * r(), 190.0, 380.0, 104 + 46 * r(), tone = 0.38, sharp = 0.6, seed = 17.9),
            hill(64 + 90 * r(), 74.0, 370.0, 196 + 74 * r(), tone = 0.46, sharp = 1.35, seed = 29.3),
            hill(330 + 60 * r(), 18.0, 300.0, 58 + 26 * r(), tone = 0.36, sharp = 0.45, seed = 41.7),
        )
    }

    private fun water(number: Int): InkPage.Water? {
        val moon = moons[number]
        val walk = moon.water ?: return null
        return InkPage.Water(
            x = if (isLeft(number)) 768.0 else 232.0, up = bottom(number) + 108, width = 180 + 80 * clamp(walk.km / 12), dayOfYear = moon.dayOfYear, walk = walk,
            isMirror = walk.sitMinutes >= 5,
        )
    }

    private fun mark(number: Int): InkPage.Mark? {
        val moon = moons[number]
        val trace = moon.trace ?: return null
        return InkPage.Mark(if (isLeft(number)) 150.0 else 850.0, bottom(number) + 34, 118.0, trace, moon.dayOfYear, seed = moon.index * 31 + 5)
    }

    private fun birds(number: Int): InkPage.Birds? {
        val moon = moons[number]
        if (moon.talkMinutes <= 30) return null
        return InkPage.Birds(if (isLeft(number)) 700.0 else 300.0, bottom(number) + 262, minutes = min(24.0, moon.talkMinutes / 6), seed = moon.index)
    }

    /** One for each walk, evenly along the trail, and none on top of another. */
    private fun dots(number: Int): List<Double> {
        val count = min(moons[number].walks, 16)
        return List(count) { bottom(number) + (it + 0.5) * BAND / count }
    }

    companion object {
        private const val FOOT = 200.0
        private const val BAND = 300.0
        private const val HEAD = 640.0

        private fun year(walk: EmakiWalk, zone: ZoneId) = walk.start.atZone(zone).year

        /** The years somebody walked in, from the first to the last. */
        fun years(book: EmakiBook, zone: ZoneId = ZoneId.systemDefault()): List<Int> = book.walks.map { year(it, zone) }.distinct().sorted()

        fun of(year: Int, roll: EmakiRoll, colors: Map<String, List<List<Double>>>, zone: ZoneId = ZoneId.systemDefault()): InkYear? {
            val book = roll.book
            val traces = InkTraces.all(book, roll.shared, colors)
            val moons = book.leaves.map { leaf -> leaf to book.walks.slice(leaf.range).filter { year(it, zone) == year } }
                // Between two walks a moon without any hangs here, too.
                .dropWhile { (_, walks) -> walks.isEmpty() }.dropLastWhile { (_, walks) -> walks.isEmpty() }
            if (moons.isEmpty()) return null
            val walked = moons.flatMap { (_, walks) -> walks }
            return InkYear(
                year,
                moons.map { (leaf, walks) ->
                    Moon(
                        index = leaf.moon, dayOfYear = EmakiAlmanac.dayOfYear(LunationCalendar.lunation(leaf.moon), leaf.decided.isSouthern),
                        rule = leaf.decided.rule,
                        water = walks.filter { !it.isReleased && it.line != null }.maxByOrNull { it.km }?.let { book.painted(it, 0, 12.0) { null } },
                        trace = walks.mapNotNull { traces[it.id] }.minByOrNull { it.kind }, walks = walks.size, talkMinutes = walks.sumOf { it.talkMinutes },
                    )
                },
                sunElevation = moons.last().first.decided.sun, walkCount = walked.size, km = walked.sumOf { it.km },
            )
        }

        /** The pages there are so far, one on top of the other, on the paper of the rest. */
        fun joined(pages: List<Bitmap>, height: Double, paper: InkPaper): Bitmap {
            val image = createBitmap(EmakiCanvas.WIDTH, height.toInt())
            val land = InkPainter.land(paper)
            val canvas = Canvas(image)
            canvas.drawColor(Color.rgb((land.x * 255).toInt(), (land.y * 255).toInt(), (land.z * 255).toInt()))
            pages.forEachIndexed { number, page -> canvas.drawBitmap(page, 0f, (height - (number + 1) * InkPage.HEIGHT).toFloat(), null) }
            return image
        }
    }
}
