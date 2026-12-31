// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Instant
import kotlin.math.floor
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarker
import org.walktalkmeditate.pilgrim.core.threads.Lunation
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * Every moon since the first walk, each with its scene decided.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiBook.swift:4-222@6b112a5`.
 */
internal class EmakiBook(unordered: List<EmakiWalk>, ledger: EmakiLedger, val wishes: EmakiWishes, now: Instant) {
    /**
     * @property decided what was decided for it. Once the moon has ended this stays, whatever is archived later.
     * @property range where this moon's walks sit in [walks].
     */
    data class Leaf(val moon: Int, val decided: EmakiLedger.Entry, val range: IntRange, val isFinished: Boolean) {
        val scene: EmakiSceneKind get() = decided.scene
        val visitor: EmakiVisitor? get() = decided.visitor
    }

    /** In order of time. */
    val walks: List<EmakiWalk> = unordered.filter { it.start <= now }.sortedWith(compareBy({ it.start }, { it.id }))

    /** Oldest first, moons without walks included. */
    val leaves: List<Leaf>

    /** The one given, with every moon that has ended since. */
    val ledger: EmakiLedger

    /** The walks with a location for each. Only the sky may be read from them. */
    private val skies = EmakiAlmanac.placed(walks)
    private val suns = EmakiAlmanac.sunHeights(skies)
    private val places = EmakiPlaces.numbered(walks)

    init {
        val entries = ledger.entries.toMutableMap()
        leaves = if (walks.isEmpty()) emptyList() else decideAll(entries, now)
        this.ledger = EmakiLedger(entries)
    }

    /** Whether the sun was well under the horizon halfway through. */
    fun isDark(index: Int): Boolean = suns[index] < EmakiAlmanac.NIGHT

    /** How high the sun stood halfway through. */
    fun sun(index: Int): Double = suns[index]

    /** A number for the place of a walk, the same for all that went the same way. Null without a route. */
    fun place(index: Int): Int? = places[index]

    /** For each walk, how often its place had been walked by then, itself included. */
    val visitsSoFar: List<Int> by lazy {
        val counts = mutableMapOf<Int, Int>()
        places.map { place -> if (place == null) 1 else counts.merge(place, 1, Int::plus) ?: 1 }
    }

    private fun decideAll(entries: MutableMap<Int, EmakiLedger.Entry>, now: Instant): List<Leaf> {
        val leaves = mutableListOf<Leaf>()
        val earlier = mutableListOf<EmakiAmounts>()
        val scenes = mutableListOf<EmakiSceneKind>()
        val seen = mutableMapOf<EmakiAccent, Int>()
        var from = 0
        val first = LunationCalendar.lunationContaining(walks.first().start).index
        for (moon in first..LunationCalendar.lunationContaining(now).index) {
            val lunation = LunationCalendar.lunation(moon)
            var to = from
            while (to < walks.size && walks[to].start < lunation.end) to += 1
            val range = from until to
            val amounts = EmakiAmounts.of(walks.slice(range), suns.slice(range))
            val isFinished = now >= lunation.end
            val settled = entries[moon]?.takeIf { it.seatsAll(walks.slice(range)) }
            val leaf = if (settled != null) {
                // It leaves with the walk it came for, and no other takes its place.
                val isHere = range.any { walks[it].id == settled.visitorWalk && !walks[it].isReleased }
                Leaf(moon, if (isHere) settled else settled.copy(visitor = null), range, isFinished)
            } else {
                decide(moon, amounts.scene(earlier, scenes), range, lunation, seen, isFinished)
                    .also { if (isFinished) entries[moon] = it.decided }
            }
            leaves += leaf
            for (accent in EmakiAccent.due(month(leaf), leaf.scene)) seen.merge(accent, 1, Int::plus)
            if (!range.isEmpty()) {
                earlier += amounts
                scenes += leaf.scene
            }
            from = to
        }
        return leaves
    }

    private fun decide(
        moon: Int,
        scene: EmakiSceneKind,
        range: IntRange,
        lunation: Lunation,
        seen: Map<EmakiAccent, Int>,
        isFinished: Boolean,
    ): Leaf {
        val bare = Leaf(moon, decision(scene, range, lunation), range, isFinished)
        val month = month(bare)
        val due = EmakiAccent.due(month, scene)
        val trimmed = bare.copy(decided = bare.decided.copy(leftOut = due - EmakiAccent.kept(due, seen)))
        if (scene != EmakiSceneKind.TREE) return trimmed
        return trimmed.copy(decided = trimmed.decided.copy(tree = tree(trimmed, month)))
    }

    /**
     * Everything about a moon that could look different once some of its
     * walks, or of the walks before it, are archived.
     */
    private fun decision(scene: EmakiSceneKind, range: IntRange, lunation: Lunation): EmakiLedger.Entry {
        val until = 0..range.last
        val sun = floor(sun(suns.slice(range), scene))
        val visit = EmakiVisitorChoice.visitors(walks.slice(until), skies.slice(until), suns.slice(until), range.first).firstOrNull()
        val lakes = lakes(range)
        val visits = places.slice(until).filterNotNull().groupingBy { it }.eachCount()
        fun often(index: Int) = places[index]?.let { visits[it] } ?: 0
        val home = range.filter { places[it] != null }.maxWithOrNull(compareBy({ often(it) }, { it }))
        return EmakiLedger.Entry(
            scene = scene,
            visitor = visit?.visitor,
            visitorWalk = visit?.let { walks[it.walk].id },
            walks = range.map { EmakiLedger.Seat(walks[it].id, isDark = suns[it] < EmakiAlmanac.NIGHT, place = lakes[it]) },
            brush = EmakiPainter.BRUSH,
            sun = sun,
            isSouthern = isSouthern(skies.slice(range)),
            rule = rule(skies.slice(range), lunation),
            // By day nobody would see them.
            meteors = EmakiLight.at(sun).stars > 0 && range.any { EmakiAlmanac.hasMeteors(skies[it], suns[it]) },
            home = home?.let { lakes[it] },
            visits = home?.let(::often) ?: 0,
        )
    }

    /**
     * A number for the lake of each walk that has not been archived, counting
     * up to the lake of the newest walk.
     */
    private fun lakes(range: IntRange): Map<Int, Int> {
        val kept = range.filter { !walks[it].isReleased }
        // Without a trail a walk shares with nobody.
        val newest = kept.map { index -> places[index]?.let { place -> kept.last { places[it] == place } } ?: index }
        val order = newest.distinct().sorted()
        return kept.zip(newest) { index, lake -> index to order.indexOf(lake) }.toMap()
    }

    /**
     * Rolled by the moon and not by the brush, whose rolls shift with the
     * number of hills, and archiving adds hills.
     */
    private fun tree(leaf: Leaf, month: EmakiMonth): EmakiTree {
        val marks = EmakiMarks(trimmed(month, leaf).walks)
        // Only one kind can turn red or blossom, even when the mark is given long after the moon ended.
        val decided = leaf.decided.tree
        if (decided != null && !marks.hasRedTree && !marks.hasBlossom) return decided
        return GreatTree.kind(month.dayOfYear, marks, roll = EmakiRandom(leaf.moon * 31 + 79)())
    }

    private fun trimmed(month: EmakiMonth, leaf: Leaf): EmakiMonth {
        val due = EmakiAccent.due(month, leaf.scene)
        return month.without(due - EmakiAccent.kept(due - leaf.decided.leftOut, seen = emptyMap()))
    }

    /**
     * The walks behind the owners in a painting of this moon: `Walk(n)` is
     * `kept[n]`, `Released(n)` is `released[n]`.
     */
    data class People(val kept: List<EmakiWalk>, val released: List<EmakiWalk>)

    fun people(leaf: Leaf): People {
        val (released, kept) = walks.slice(leaf.range).partition { it.isReleased }
        return People(kept, released)
    }

    /** Everything the painter needs. [colors] gives two colors for a photo, or null when it is gone. */
    fun composition(leaf: Leaf, colors: (String) -> List<List<Double>>?): EmakiComposition {
        val all = month(leaf, colors)
        val lunation = LunationCalendar.lunation(leaf.moon)
        val here = walks.slice(leaf.range)
        val turning = here.firstNotNullOfOrNull { EmakiAlmanac.turning(it.start, leaf.decided.isSouthern) }
        val month = trimmed(all, leaf).copy(
            rule = if (leaf.range.isEmpty()) EmakiRule.NO_WALKS else leaf.decided.rule,
            supermoon = EmakiAlmanac.isSupermoon(lunation),
            tree = if (leaf.scene == EmakiSceneKind.TREE) tree(leaf, all) else null,
            winterSolstice = turning == SeasonalMarker.WinterSolstice,
            turningPigment = turning?.let(EmakiAlmanac::turningColor)?.let(EmakiInk::matching)?.let { listOf(it.x, it.y, it.z) },
            element = wishes.zodiac?.let { EmakiAlmanac.element(here, it) },
            sign = wishes.zodiac?.let { EmakiAlmanac.sign(lunation, it) },
        )
        return EmakiComposition(leaf.scene, month)
    }

    /** Without what takes long to look up and decides nothing: eclipses, solstices, the zodiac and the like. */
    private fun month(leaf: Leaf, colors: (String) -> List<List<Double>>? = { null }): EmakiMonth {
        val decided = leaf.decided
        val seats = decided.walks.filter { it.place != null }
        val people = people(leaf)
        val seatOf = people.kept.map { walk -> seats.indexOfFirst { it.id == walk.id }.takeIf { it >= 0 } }
        val dark = decided.walks.filter { it.isDark }.map { it.id }.toSet()
        fun height(walk: EmakiWalk) = if (walk.id in dark) -12.0 else 12.0
        val home = decided.home?.let { home ->
            seatOf.indexOfLast { seat -> seat != null && seats[seat].place == home }.takeIf { it >= 0 }
        }
        return EmakiMonth(
            id = leaf.moon,
            dayOfYear = EmakiAlmanac.dayOfYear(LunationCalendar.lunation(leaf.moon), decided.isSouthern),
            sunElevation = decided.sun,
            temperature = middle(people.kept.mapNotNull { it.temperature }) ?: 15.0,
            humidity = middle(people.kept.mapNotNull { it.humidity })?.let { if (it <= 1) it * 100 else it } ?: 60.0,
            visits = if (home == null) 0 else decided.visits,
            returningWalk = home,
            visitor = leaf.visitor,
            visitorWalk = people.kept.indexOfFirst { it.id == decided.visitorWalk }.takeIf { it >= 0 },
            meteors = decided.meteors,
            supermoon = false,
            winterSolstice = false,
            walks = people.kept.mapIndexed { index, walk ->
                painted(walk, index, height(walk), colors).copy(seat = seatOf[index], place = seatOf[index]?.let { seats[it].place })
            },
            released = people.released.map { EmakiMonth.Released(it.km, height(it)) },
            seats = seats.size,
            places = (seats.maxOfOrNull { it.place ?: -1 } ?: -1) + 1,
        )
    }

    internal fun painted(walk: EmakiWalk, index: Int, sun: Double, colors: (String) -> List<List<Double>>?) = EmakiMonth.Walk(
        index = index,
        km = walk.km,
        climb = walk.climb,
        sitMinutes = walk.sitMinutes,
        talkMinutes = walk.talkMinutes,
        photos = walk.photos.mapNotNull(colors),
        condition = when (walk.condition) {
            WeatherCondition.OVERCAST, WeatherCondition.FOG, WeatherCondition.HAZE -> EmakiWeather.OVERCAST
            WeatherCondition.LIGHT_RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM -> EmakiWeather.RAIN
            WeatherCondition.SNOW -> EmakiWeather.SNOW
            WeatherCondition.WIND -> EmakiWeather.WIND
            WeatherCondition.CLEAR, WeatherCondition.PARTLY_CLOUDY, null -> EmakiWeather.CLEAR
        },
        windSpeed = walk.windSpeed ?: 0.0,
        sunElevation = sun,
        dwell = walk.line?.dwell.orEmpty(),
        route = walk.line?.route.orEmpty(),
        profile = walk.line?.profile,
        mark = walk.mark,
        seekArrivals = walk.seekArrivals,
        honorArrival = walk.honorArrival,
        waypoints = walk.waypoints,
    )

    private fun rule(sky: List<EmakiWalk>, lunation: Lunation): EmakiRule? = when {
        sky.isEmpty() -> null
        sky.any(EmakiAlmanac::isEclipsed) -> EmakiRule.ECLIPSE
        EmakiAlmanac.isBlueMoon(lunation, sky.last().longitude) -> EmakiRule.BLUE_MOON
        else -> null
    }

    /** Where most of these walks were. */
    private fun isSouthern(walks: List<EmakiWalk>): Boolean {
        val latitudes = walks.mapNotNull { it.latitude }
        if (latitudes.isEmpty()) return wishes.hemisphere == Hemisphere.Southern
        return latitudes.count { it < 0 } * 2 > latitudes.size
    }

    private companion object {
        /** The middle height of the month's sun. A night of lanterns is always dark. */
        fun sun(heights: List<Double>, scene: EmakiSceneKind): Double {
            val night = if (scene == EmakiSceneKind.LANTERNS) middle(heights.filter { it < EmakiAlmanac.NIGHT }) else null
            return night ?: middle(heights) ?: -14.0
        }

        fun middle(values: List<Double>): Double? = values.sorted().getOrNull(values.size / 2)
    }
}
