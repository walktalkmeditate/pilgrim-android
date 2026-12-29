// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar

/**
 * The Journal as one piece of land: where every walk and every moon lies. No
 * painting, no screen.
 *
 * Ported from `Pilgrim/Models/Ink/InkLand.swift`.
 *
 * @property moons oldest first, and so are [places].
 */
internal class InkLand private constructor(
    val moons: List<Moon>,
    val places: List<Place>,
    /** On which half of the world the newest walks are. */
    val isSouthern: Boolean,
    private val stretch: Double,
    private val painted: Map<String, EmakiMonth.Walk>,
) {
    /** Where the words about a walk or a moon stand, as wide as they usually are. */
    data class Words(val left: Double, val right: Double, val top: Double, val bottom: Double)

    /**
     * One walk and its place. Heights count upward from the first walk, so a new one moves nothing.
     *
     * @property hasWater a released walk has no route left, and a very short one never had a shape.
     */
    data class Place(val walk: EmakiWalk, val moon: Int, val x: Double, val up: Double, val hasWater: Boolean, val width: Double)

    /** @property hasSky the newest moon is still being walked, and lies under the sky of Path. */
    data class Moon(
        val index: Int,
        val foot: Double,
        val top: Double,
        val hasSky: Boolean,
        val dayOfYear: Double,
        val sunElevation: Double,
    ) {
        /** Where its name stands. */
        val title: Double get() = if (hasSky) top - 205 else top - 150
        val isMoonLeft: Boolean get() = index % 2 != 0

        /** The trail keeps to the other side of the moon. */
        val pass: InkPage.Pass get() = InkPage.Pass(up = top - 240, x = if (isMoonLeft) 742.0 else 262.0)
    }

    val height: Double get() = moons.lastOrNull()?.top ?: 0.0
    /** With a little land beyond the top, which shows behind the clock. */
    val pageCount: Int get() = if (places.isEmpty() && moons.isEmpty()) 0 else ceil((height + HEADROOM) / InkPage.HEIGHT).toInt()
    private val passes = moons.filter { it.hasSky }.map { it.pass }
    val words: List<Words> = places.map(::words) + moons.map { moon ->
        val (left, right) = if (!moon.hasSky) 72.0 to 430.0 else if (moon.isMoonLeft) 278.0 to 640.0 else 360.0 to 720.0
        Words(left, right, top = moon.title, bottom = moon.title - 120 * (1 + (stretch - 1) * 1.6))
    }

    private fun words(place: Place): Words {
        // Large words stand on two lines.
        val height = 46 + (stretch - 1) * 245
        if (place.hasWater) return Words(place.x - 150, place.x + 150, top = place.up - 92, bottom = place.up - 92 - height)
        val middle = trail(place.up) + (if (place.x < 500) -175 else 175)
        return Words(middle - 130, middle + 130, top = place.up + height / 2, bottom = place.up - height / 2)
    }

    override fun equals(other: Any?): Boolean = other is InkLand && moons == other.moons && places == other.places

    override fun hashCode(): Int = 31 * moons.hashCode() + places.hashCode()

    /** How far across the page the trail is. */
    fun trail(up: Double): Double = InkPage.trail(up, passes)

    fun page(number: Int, paper: InkPaper): InkPage {
        val bottom = number * InkPage.HEIGHT
        val top = bottom + InkPage.HEIGHT
        fun shows(up: Double, above: Double, below: Double) = up + above > bottom && up - below < top
        // Higher up is farther away.
        val near = moons.asReversed().filter { it.top + 400 > bottom && it.foot - 400 < top }
        val days = near.associate { it.index to it.dayOfYear }
        val here = places.filter { shows(it.up, above = 200.0, below = 200.0) }
        val passReach = InkPage.PASS_REACH + 120
        return InkPage(
            number = number,
            paper = paper,
            skies = near.filter { it.hasSky && shows(it.top, above = LIGHT_ABOVE, below = LIGHT_BELOW) }
                .map { InkPage.Sky(it.index, it.top, it.dayOfYear, it.sunElevation, it.isMoonLeft) },
            hills = near.flatMap { InkHills.of(it, words) }.filter { shows(it.base, above = it.height * 1.5, below = it.height * 0.6 + 40) },
            waters = here.mapNotNull { place ->
                val walk = painted[place.walk.id] ?: return@mapNotNull null
                val day = days[place.moon] ?: return@mapNotNull null
                InkPage.Water(place.x, place.up, place.width, day, walk)
            },
            passes = passes.filter { shows(it.up, above = passReach, below = passReach) },
            trailFrom = max(0.0, bottom - 120),
            trailTo = min(height + 600, top + 120),
            dots = here.map { it.up }.filter { shows(it, above = 20.0, below = 20.0) },
        )
    }

    companion object {
        const val HEADROOM = 600.0
        private const val FOOT = 180.0

        /** Under the first walk of all there is the bar. */
        private const val FIRST = 320.0
        private const val WATER = 245.0
        private const val DOT = 200.0

        /** From the last walk up to the top of its moon. */
        private const val SKY = 760.0
        private const val NO_SKY = 300.0
        private const val EMPTY_MOON = 660.0

        /** As tall as a tall screen. Under a single walk there would otherwise be nothing. */
        private const val LEAST = 2500.0

        /** How far a moon still lights the land at night, from the top of its sky. */
        private const val LIGHT_ABOVE = 460.0
        private const val LIGHT_BELOW = 960.0

        private fun hasWater(walk: EmakiWalk) = !walk.isReleased && walk.line != null

        /** From the last walk of a moon up to its top. A name in large words needs more of it. */
        private fun head(leaf: EmakiBook.Leaf, isNewest: Boolean, stretch: Double): Double =
            if (isNewest) NO_SKY * (1 + (stretch - 1) * 2.5)
            else (if (leaf.range.isEmpty()) EMPTY_MOON - FOOT else SKY) + (stretch - 1) * 600

        private fun height(book: EmakiBook, stretch: Double): Double = FIRST - FOOT + book.leaves.sumOf { leaf ->
            FOOT + book.walks.slice(leaf.range).sumOf { (if (hasWater(it)) WATER else DOT) * stretch } +
                head(leaf, isNewest = leaf.moon == book.leaves.last().moon, stretch = stretch)
        }

        /** [stretch] makes room for larger words: twice the text needs more land, not smaller walks. */
        fun of(book: EmakiBook, stretch: Double = 1.0): InkLand {
            val moons = mutableListOf<Moon>()
            val places = mutableListOf<Place>()
            val painted = mutableMapOf<String, EmakiMonth.Walk>()
            var up = max(0.0, LEAST - height(book, stretch))
            var waters = 0
            var dots = 0
            for (leaf in book.leaves) {
                val foot = if (moons.isEmpty()) 0.0 else up
                val isNewest = leaf.moon == book.leaves.last().moon
                up += if (moons.isEmpty()) FIRST else FOOT
                for (walk in book.walks.slice(leaf.range)) {
                    val hasWater = hasWater(walk)
                    val usual = if (hasWater) WATER else DOT
                    // Water takes turns with water, or a run of dots would push it all to one side.
                    val isLeft = (if (hasWater) waters else dots) % 2 == 0
                    places += Place(
                        walk = walk, moon = leaf.moon, x = if (isLeft) 218.0 else 782.0, up = up + usual * stretch - usual * 0.45,
                        hasWater = hasWater, width = 185 + 85 * clamp(walk.km / 12),
                    )
                    if (hasWater) painted[walk.id] = book.painted(walk, 0, 12.0) { null }
                    if (hasWater) waters++ else dots++
                    up += usual * stretch
                }
                up += head(leaf, isNewest, stretch)
                moons += Moon(
                    index = leaf.moon, foot = foot, top = up, hasSky = !isNewest,
                    dayOfYear = EmakiAlmanac.dayOfYear(LunationCalendar.lunation(leaf.moon), leaf.decided.isSouthern),
                    sunElevation = leaf.decided.sun,
                )
            }
            return InkLand(moons, places, isSouthern = book.leaves.lastOrNull()?.decided?.isSouthern == true, stretch = stretch, painted = painted)
        }
    }
}
