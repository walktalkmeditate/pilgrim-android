// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Duration
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarker
import org.walktalkmeditate.pilgrim.core.celestial.forSouthernHemisphere
import org.walktalkmeditate.pilgrim.core.celestial.isTurning
import org.walktalkmeditate.pilgrim.core.celestial.turningMarkerForEpochMillis
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRule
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
    data class Place(
        val walk: EmakiWalk,
        val moon: Int,
        val x: Double,
        val up: Double,
        val hasWater: Boolean,
        val width: Double,
        /** Null where it is left out, too. */
        val intention: String?,
        val trace: InkTrace?,
        val visits: Int,
        /** Set out on a solstice or an equinox, as it is called where they walked. */
        val turning: SeasonalMarker? = null,
        /** The same number for all walks that went the same way. */
        val home: Int? = null,
    ) {
        /** How much of the page's height the water takes, up and down from its middle. */
        val half: Double get() = if (hasWater) width * 0.39 else 0.0
        val isLeft: Boolean get() = x < 500
    }

    /**
     * The sun of a solstice or an equinox.
     *
     * @property sign where its sign stands: below the sun, on the free side of the trail.
     */
    data class Sun(val turning: SeasonalMarker, val x: Double, val up: Double, val reach: Double, val sign: Words)

    /** @property hasSky the newest moon is still being walked, and lies under the sky of Path. */
    data class Moon(
        val index: Int,
        val foot: Double,
        val top: Double,
        val hasSky: Boolean,
        val dayOfYear: Double,
        val sunElevation: Double,
        /** Seldom: the moon had an eclipse, or was the second in its month. */
        val rule: EmakiRule? = null,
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

    /** The one the trail above the land may still feel. */
    val lastPasses: List<InkPage.Pass> get() = passes.filter { it.up > height - InkPage.PASS_REACH - 200 }

    /** Oldest first. The sun stands still for three days, and only the first walk of them has it. */
    val suns: List<Sun> = places.mapIndexedNotNull { index, place ->
        val turning = place.turning ?: return@mapIndexedNotNull null
        val before = places.getOrNull(index - 1)
        // The walk before may have been on the same day of another year.
        if (before?.turning == turning && Duration.between(before.walk.start, place.walk.start).toDays() < 10) return@mapIndexedNotNull null
        val middle = if (place.isLeft) 954.0 else 46.0
        val up = place.up + 52
        Sun(turning, x = if (place.isLeft) 1000.0 else 0.0, up = up, reach = place.up - 30, sign = Words(middle - 28, middle + 28, top = up - 62, bottom = up - 172))
    }

    /** Where it all began. Null without a walk. */
    val door: InkPage.Door? = moons.firstOrNull()?.takeIf { places.isNotEmpty() }?.let { first ->
        val up = HOUSE + larger(stretch)
        // On the left, because the branch hangs on the right.
        InkPage.Door(trail(up) - 190, up, first.dayOfYear)
    }

    /** Those of the walks, then those of the moons, and last those of the house. */
    val words: List<Words> = places.map(::words) + moons.map { moon ->
        val (left, right) = if (!moon.hasSky) 72.0 to 430.0 else if (moon.isMoonLeft) 278.0 to 640.0 else 360.0 to 720.0
        Words(left, right, top = moon.title, bottom = moon.title - 120 * (1 + (stretch - 1) * 1.6))
    } + listOfNotNull(door?.let { Words(270.0, 730.0, top = it.up - 95, bottom = 320.0) })

    /** The house stands on bare land, too. */
    private val bare = words + listOfNotNull(door?.let { Words(it.x - 130, it.x + 130, top = it.up + 190, bottom = it.up - 20) })

    /**
     * How many years before the newest moon this one was, five at most. A new
     * moon moves these borders on by one moon, and everything between them
     * stays as it is.
     */
    private fun years(moon: Moon): Int = min(5, ((moons.last().index - moon.index) / MOONS_IN_A_YEAR).toInt())

    /** The heights below which the land is a year older. */
    private val turns: List<Double> = moons.zipWithNext().flatMap { (older, newer) -> List(max(0, years(older) - years(newer))) { older.top } }

    private fun words(place: Place): Words {
        // Large words stand on two lines, and an intention on one or two of its own.
        val height = 48 + (stretch - 1) * 245 + lines(place.intention) * 58
        if (place.hasWater) return Words(place.x - 150, place.x + 150, top = place.up - 92, bottom = place.up - 92 - height)
        val middle = wordsMiddle(place)
        return Words(middle - 130, middle + 130, top = place.up + height / 2, bottom = place.up - height / 2)
    }

    /** Under the water, or beside the trail where there is none, clear of its bends. */
    fun wordsMiddle(place: Place): Double {
        if (place.hasWater) return place.x
        val bends = (-70..70 step 35).map { trail(place.up + it) }
        return if (place.isLeft) max(bends.min() - 200, 165.0) else min(bends.max() + 200, 835.0)
    }

    /**
     * The first page anybody sees, with [clock] of land above the newest
     * moon. The pages above it are only there for land that ends behind the clock.
     */
    fun topPage(clock: Double): Int = min(pageCount - 1, max(0, ceil((height + clock) / InkPage.HEIGHT).toInt() - 1))

    /**
     * The walks whose words belong to page [number], as places in [places].
     * It is the page their top is on: a page lies over the one below it.
     */
    fun placesOn(number: Int): List<Int> =
        places.indices.filter { floor(max(places[it].up, words[it].top) / InkPage.HEIGHT).toInt() == number }

    /** The walk that lies this high, give or take a little. */
    fun place(up: Double, within: Double): Int? {
        // In order of height, so half of them can be left out each time.
        var low = 0
        var high = places.size
        while (low < high) {
            val middle = (low + high) / 2
            if (places[middle].up < up - within) low = middle + 1 else high = middle
        }
        return low.takeIf { it < places.size && places[it].up <= up + within }
    }

    /** Across the trail from its walk, in the free land between what lies above and below. Null where nothing would fit. */
    private fun mark(index: Int, dayOfYear: Double): InkPage.Mark? {
        val place = places[index]
        val trace = place.trace ?: return null
        val x = if (place.isLeft) 850.0 else 150.0
        val reach = 100.0
        var top = place.up + 130
        var foot = place.up - 165
        for (near in max(0, index - 3)..min(places.size - 1, index + 3)) {
            if (near == index) continue
            val other = places[near]
            val words = words[near]
            val taken = mutableListOf<ClosedFloatingPointRange<Double>>()
            if (words.right > x - reach && words.left < x + reach) taken += words.bottom..words.top
            if (other.hasWater && abs(other.x - x) < reach + other.width / 2) taken += other.up - other.half..other.up + other.half
            for (span in taken) if (near > index) top = min(top, span.start - 14) else foot = max(foot, span.endInclusive + 16)
        }
        val height = min(165.0, top - foot)
        return if (height < 60) null else InkPage.Mark(x, foot, height, trace, dayOfYear, seed(place.walk))
    }

    /** Only a real conversation puts birds in the air. */
    private fun birds(index: Int): InkPage.Birds? {
        val place = places[index]
        if (place.walk.talkMinutes <= 2) return null
        return InkPage.Birds(
            x = if (place.hasWater) place.x + (if (place.isLeft) 40 else -40) else (words[index].left + words[index].right) / 2,
            up = if (place.hasWater) place.up + place.half + 34 else words[index].top + 40,
            minutes = min(place.walk.talkMinutes, 80.0), seed = seed(place.walk),
        )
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
        val near = moons.asReversed().filter { it.top + 460 > bottom && it.foot - 460 < top }
        val days = near.associate { it.index to it.dayOfYear }
        val beside = places.indices.filter { shows(places[it].up, above = 420.0, below = 420.0) }
        val here = places.filter { shows(it.up, above = 200.0, below = 200.0) }
        val passReach = InkPage.PASS_REACH + 120
        return InkPage(
            number = number,
            paper = paper,
            skies = near.filter { it.hasSky && shows(it.top, above = LIGHT_ABOVE, below = LIGHT_BELOW) }
                .map { InkPage.Sky(it.index, it.top, it.dayOfYear, it.sunElevation, it.isMoonLeft, isEclipsed = it.rule == EmakiRule.ECLIPSE) },
            hills = near.flatMap { InkHills.of(it, bare) }.filter { shows(it.base, above = it.height * 1.5, below = it.height * 0.6 + 40) },
            waters = here.mapNotNull { place ->
                val walk = painted[place.walk.id] ?: return@mapNotNull null
                val day = days[place.moon] ?: return@mapNotNull null
                InkPage.Water(place.x, place.up, place.width, day, walk, place.visits, isMirror = place.walk.sitMinutes >= 5)
            },
            passes = passes.filter { shows(it.up, above = passReach, below = passReach) },
            trailFrom = max(door?.bend ?: 0.0, bottom - 120),
            trailTo = min(height + 600, top + 120),
            dots = here.map { it.up }.filter { shows(it, above = 20.0, below = 20.0) },
            marks = beside.asReversed().mapNotNull { index -> days[places[index].moon]?.let { mark(index, it) } }
                .filter { shows(it.base, above = it.height * 1.6 + 20, below = 60.0) },
            birds = beside.asReversed().mapNotNull(::birds).filter { shows(it.up, above = 300.0, below = 300.0) },
            door = door?.takeIf { shows(it.up, above = 280.0, below = 100.0) },
            rares = near.mapNotNull { moon -> moon.rule?.takeIf { it != EmakiRule.NO_WALKS }?.let { InkPage.Rare(it, moon.foot, moon.top) } },
            years = turns.count { it >= top + 2 * InkPage.TURN_REACH },
            turns = turns.filter { it < top + 2 * InkPage.TURN_REACH && it > bottom - 2 * InkPage.TURN_REACH },
            suns = suns.filter { shows(it.up, above = InkPage.Sun.LIGHT, below = InkPage.Sun.LIGHT) }.map { InkPage.Sun(it.turning, it.x, it.up, it.reach) },
        )
    }

    // What moves

    /** Every water, as it is painted. */
    fun waters(): List<InkPage.Water> =
        places.mapNotNull { place -> painted[place.walk.id]?.let { InkPage.Water(place.x, place.up, place.width, dayOfYear = 0.0, walk = it) } }

    fun lanterns(): List<InkPage.Light> =
        places.indices.filter { places[it].trace?.kind == InkTrace.Kind.LANTERN }.mapNotNull { mark(it, dayOfYear = 0.0)?.light }

    /** The season at a height, as a day of the northern year. */
    fun day(up: Double): Double? = (moons.firstOrNull { it.top >= up } ?: moons.lastOrNull())?.dayOfYear

    /** Heights of the walks that followed somebody. */
    val honored: List<Double> = places.filter { it.walk.isHonor && !it.walk.isReleased }.map { it.up }

    companion object {
        const val HEADROOM = 600.0
        private const val FOOT = 180.0

        /** Under the first walk of all there is the house, and under that the bar. */
        private const val FIRST = 864.0
        private const val HOUSE = 556.0
        private const val MOONS_IN_A_YEAR = 12.3683

        /** The house and what is under it need this much more for larger words. */
        private fun larger(stretch: Double) = (stretch - 1) * 220
        private const val WATER = 245.0
        private const val DOT = 200.0

        /** From the last walk up to the top of its moon. */
        private const val SKY = 760.0
        private const val NO_SKY = 300.0
        private const val EMPTY_MOON = 660.0

        /** For each line of an intention. */
        private const val LINE = 24.0

        /** As tall as a tall screen. Under a single walk there would otherwise be nothing. */
        private const val LEAST = 2500.0

        /** How far a moon still lights the land at night, from the top of its sky. */
        private const val LIGHT_ABOVE = 460.0
        private const val LIGHT_BELOW = 960.0

        /** In the largest text it would push everything else off the page. The opened walk has it. */
        private fun intention(walk: EmakiWalk, stretch: Double) = if (stretch > 1 || walk.isReleased) null else walk.intention

        /** As it stands on the land, in one line or two. */
        private fun lines(intention: String?): Int = if (intention == null) 0 else if (intention.length > 18) 2 else 1

        /** What a walk needs from the one below it. */
        private fun room(walk: EmakiWalk, stretch: Double) =
            (if (hasWater(walk)) WATER else DOT) * stretch + lines(intention(walk, stretch)) * LINE

        /** Looking it up takes a while, and it can only be near the end of four months. */
        private fun turning(walk: EmakiWalk, isSouthern: Boolean): SeasonalMarker? {
            val day = walk.start.atOffset(ZoneOffset.UTC)
            if (day.monthValue % 3 != 0 || day.dayOfMonth !in 17..26) return null
            val marker = turningMarkerForEpochMillis(walk.start.toEpochMilli())?.takeIf { it.isTurning() } ?: return null
            return if (isSouthern) marker.forSouthernHemisphere() else marker
        }

        fun seed(walk: EmakiWalk): Int = walk.id.filter { it != '-' }.take(4).toIntOrNull(16) ?: 0

        private fun hasWater(walk: EmakiWalk) = !walk.isReleased && walk.line != null

        /** From the last walk of a moon up to its top. A name in large words needs more of it. */
        private fun head(leaf: EmakiBook.Leaf, isNewest: Boolean, stretch: Double): Double =
            if (isNewest) NO_SKY * (1 + (stretch - 1) * 2.5)
            else (if (leaf.range.isEmpty()) EMPTY_MOON - FOOT else SKY) + (stretch - 1) * 600

        private fun height(book: EmakiBook, stretch: Double): Double = FIRST + larger(stretch) - FOOT + book.leaves.sumOf { leaf ->
            FOOT + book.walks.slice(leaf.range).sumOf { room(it, stretch) } +
                head(leaf, isNewest = leaf.moon == book.leaves.last().moon, stretch = stretch)
        }

        /**
         * [shared] are the walks with a page that can still be opened, and
         * [colors] two colors for each photo that is still there. [stretch]
         * makes room for larger words: twice the text needs more land, not
         * smaller walks.
         */
        fun of(
            book: EmakiBook,
            stretch: Double = 1.0,
            shared: Set<String> = emptySet(),
            colors: Map<String, List<List<Double>>> = emptyMap(),
        ): InkLand {
            val traces = InkTraces.all(book, shared, colors)
            val visits = book.visitsSoFar
            val moons = mutableListOf<Moon>()
            val places = mutableListOf<Place>()
            val painted = mutableMapOf<String, EmakiMonth.Walk>()
            var up = max(0.0, LEAST - height(book, stretch))
            var waters = 0
            var dots = 0
            for (leaf in book.leaves) {
                val foot = if (moons.isEmpty()) 0.0 else up
                val isNewest = leaf.moon == book.leaves.last().moon
                up += if (moons.isEmpty()) FIRST + larger(stretch) else FOOT
                for (index in leaf.range) {
                    val walk = book.walks[index]
                    val room = room(walk, stretch)
                    val hasWater = hasWater(walk)
                    val usual = if (hasWater) WATER else DOT
                    // Water takes turns with water, or a run of dots would push it all to one side.
                    val isLeft = (if (hasWater) waters else dots) % 2 == 0
                    places += Place(
                        walk = walk, moon = leaf.moon, x = if (isLeft) 218.0 else 782.0, up = up + room - usual * 0.45,
                        hasWater = hasWater, width = 185 + 85 * clamp(walk.km / 12), intention = intention(walk, stretch), trace = traces[walk.id],
                        visits = visits[index], turning = turning(walk, leaf.decided.isSouthern), home = book.place(index),
                    )
                    if (hasWater) painted[walk.id] = book.painted(walk, 0, 12.0) { null }
                    if (hasWater) waters++ else dots++
                    up += room
                }
                up += head(leaf, isNewest, stretch)
                moons += Moon(
                    index = leaf.moon, foot = foot, top = up, hasSky = !isNewest,
                    dayOfYear = EmakiAlmanac.dayOfYear(LunationCalendar.lunation(leaf.moon), leaf.decided.isSouthern),
                    // Under an eclipse it is always night, or its copper moon would hang in a bright sky.
                    sunElevation = if (leaf.decided.rule == EmakiRule.ECLIPSE) min(leaf.decided.sun, -16.0) else leaf.decided.sun,
                    rule = leaf.decided.rule.takeUnless { isNewest },
                )
            }
            return InkLand(moons, places, isSouthern = book.leaves.lastOrNull()?.decided?.isSouthern == true, stretch = stretch, painted = painted)
        }
    }
}
