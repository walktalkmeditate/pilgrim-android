// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.location.Location
import kotlin.math.max
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/**
 * The animal that comes for the month's most unusual walk.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiVisitorChoice.swift:5-85@6b112a5`.
 */
internal object EmakiVisitorChoice {
    const val FEWEST_WALKS = 10

    /** [walk] is the position of the walk it came for. */
    data class Visit(val visitor: EmakiVisitor, val walk: Int)

    /**
     * @property least smaller amounts are never unusual.
     * @property amount null when the walk has nothing to measure.
     */
    private class Measure(val visitor: EmakiVisitor, val least: Double, val amount: (walk: EmakiWalk, sun: Double) -> Double?)

    private val measures = listOf(
        Measure(EmakiVisitor.OWL, least = 1.0) { walk, sun ->
            if (sun >= EmakiAlmanac.NIGHT || walk.longitude == null) return@Measure null
            // Nights run from noon to noon, so 1 a.m. is later than 11 p.m.
            val late = (EmakiAlmanac.hour(walk.start, walk.longitude) + 12) % 24
            late.takeIf { it < 15 }
        },
        Measure(EmakiVisitor.HARE, least = 1.0) { walk, _ ->
            val hour = walk.longitude?.let { EmakiAlmanac.hour(walk.start, it) }
            if (hour != null && hour >= 3 && hour < 8) 9 - hour else null
        },
        Measure(EmakiVisitor.CRANE, least = 5.0) { walk, _ -> walk.sitMinutes },
        Measure(EmakiVisitor.GOOSE, least = 2.0) { walk, _ -> walk.km },
        Measure(EmakiVisitor.GOAT, least = 30.0) { walk, _ -> walk.climb },
        Measure(EmakiVisitor.CROW, least = 5.0) { walk, _ -> walk.talkMinutes },
        Measure(EmakiVisitor.FROG, least = 1.0) { walk, _ ->
            when (walk.condition) {
                WeatherCondition.LIGHT_RAIN -> 1.0
                WeatherCondition.HEAVY_RAIN -> 2.0
                WeatherCondition.THUNDERSTORM -> 3.0
                else -> null
            }
        },
        Measure(EmakiVisitor.FOX, least = 1.0) { walk, _ -> if (walk.condition == WeatherCondition.SNOW) 1.0 else null },
        Measure(EmakiVisitor.KITE, least = 5.0) { walk, _ -> walk.windSpeed },
        // Counted from where heat and cold begin to be felt, so that they can be compared by proportion.
        Measure(EmakiVisitor.DRAGONFLY, least = 5.0) { walk, _ -> walk.temperature?.let { it - 20 } },
        Measure(EmakiVisitor.DEER, least = 5.0) { walk, _ -> walk.temperature?.let { 10 - it } },
    )

    /**
     * Every animal with a reason to come and its walk, the strongest first.
     * [walks], [skies] and [suns] run from the walker's first walk to the last
     * one of the moon; the moon's own begin at [first].
     */
    fun visitors(walks: List<EmakiWalk>, skies: List<EmakiWalk>, suns: List<Double>, first: Int): List<Visit> {
        val records = arrayOfNulls<Double>(measures.size)
        val reasons = mutableListOf<Pair<Visit, Double>>()
        fun offer(visitor: EmakiVisitor, walk: Int, strength: Double) {
            if (strength > 1) reasons += Visit(visitor, walk) to strength
        }
        for ((index, walk) in walks.withIndex()) {
            val mayBring = index >= first && index >= FEWEST_WALKS && !walk.isReleased
            for ((number, measure) in measures.withIndex()) {
                val amount = measure.amount(skies[index], suns[index])?.takeIf { it >= measure.least } ?: continue
                val record = records[number]
                // The first of its kind counts as half again as much as nothing.
                if (mayBring) offer(measure.visitor, index, if (record == null) 1.5 else amount / record)
                records[number] = max(record ?: amount, amount)
            }
            if (mayBring) distanceToNearest(walk, walks.subList(0, index))?.let { far ->
                if (far > 50) offer(EmakiVisitor.TURTLE, index, far / 50)
            }
        }
        // Stable, so of two equal reasons the earlier walk's wins.
        return reasons.sortedByDescending { it.second }.map { it.first }
    }

    private fun distanceToNearest(walk: EmakiWalk, earlier: List<EmakiWalk>): Double? {
        if (walk.latitude == null || walk.longitude == null) return null
        val result = FloatArray(1)
        return earlier.mapNotNull { other ->
            if (other.latitude == null || other.longitude == null) return@mapNotNull null
            Location.distanceBetween(walk.latitude, walk.longitude, other.latitude, other.longitude, result)
            result[0] / 1000.0
        }.minOrNull()
    }
}
