// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Instant
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One recorded place along a walk (`Pilgrim/Models/Emaki/EmakiLine.swift:4-9@6b112a5`). */
internal data class EmakiFix(val latitude: Double, val longitude: Double, val altitude: Double, val time: Instant) {
    val isReal: Boolean get() = abs(latitude) <= 90 && abs(longitude) <= 180 && altitude.isFinite()
}

/**
 * A route turned into a shape that no longer says where it was, and a trail
 * that does.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiLine.swift:12-86@6b112a5`.
 *
 * @property route 161 evenly spaced points, turned to the long axis, with the longer side one unit long.
 * @property dwell how long the walker lingered at each point, around 1.
 * @property profile 65 heights from 0 to 1, or null when the walk was flat or had no altitude.
 * @property trail never leaves the device and never reaches a painting. Only tells whether two walks share a path.
 */
internal data class EmakiLine(
    val route: List<List<Double>>,
    val dwell: List<Double>,
    val profile: List<Double>?,
    val trail: EmakiTrail,
) {
    companion object {
        const val STEPS = 160

        /** Raise this with any change to what a route becomes. Those that were kept are then read from the database again. */
        const val VERSION = 1

        /** Null under 20 points or 100 meters. */
        fun of(recorded: List<EmakiFix>): EmakiLine? {
            val fixes = recorded.filter { it.isReal }
            if (fixes.size < 20) return null
            val first = fixes.first()
            val narrowing = max(0.01, cos(Math.toRadians(first.latitude)))
            val places = fixes.map { fix ->
                // A walk across the date line continues instead of circling the earth.
                val east = (fix.longitude - first.longitude + 540) % 360 - 180
                EmakiPoint(
                    east * narrowing * EmakiTrail.METERS_PER_DEGREE,
                    (first.latitude - fix.latitude) * EmakiTrail.METERS_PER_DEGREE,
                )
            }
            val walked = places.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.runningFold(0.0, Double::plus)
            val total = walked.last()
            if (total < 100) return null

            val points = mutableListOf<EmakiPoint>()
            val heights = mutableListOf<Double>()
            val times = mutableListOf<Double>()
            var index = 0
            for (step in 0..STEPS) {
                val distance = total * step / STEPS
                while (index < places.size - 2 && walked[index + 1] < distance) index += 1
                val gap = walked[index + 1] - walked[index]
                val share = if (gap > 0) clamp((distance - walked[index]) / gap) else 0.0
                val from = places[index]
                val to = places[index + 1]
                points += EmakiPoint(mix(from.x, to.x, share), mix(from.y, to.y, share))
                // Between fixes, because a short walk has fewer fixes than steps.
                heights += mix(fixes[index].altitude, fixes[index + 1].altitude, share)
                times += mix(fixes[index].seconds, fixes[index + 1].seconds, share)
            }
            return EmakiLine(turned(points), lingering(times), outline(heights), EmakiTrail.of(fixes))
        }

        private val EmakiFix.seconds: Double get() = time.toEpochMilli() / 1000.0

        /** Turning to the long axis loses the compass direction. */
        private fun turned(points: List<EmakiPoint>): List<List<Double>> {
            val middle = EmakiPoint(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size)
            val centered = points.map { EmakiPoint(it.x - middle.x, it.y - middle.y) }
            val xx = centered.sumOf { it.x * it.x }
            val yy = centered.sumOf { it.y * it.y }
            val angle = 0.5 * atan2(2 * centered.sumOf { it.x * it.y }, xx - yy)
            val c = cos(angle)
            val s = sin(angle)
            val level = centered.map { EmakiPoint(it.x * c + it.y * s, it.y * c - it.x * s) }
            val span = max(level.maxOf { it.x } - level.minOf { it.x }, level.maxOf { it.y } - level.minOf { it.y })
            return level.map { if (span > 0) listOf(it.x / span, it.y / span) else listOf(0.0, 0.0) }
        }

        private fun lingering(times: List<Double>): List<Double> {
            val spent = times.indices.map { step ->
                val before = max(step - 1, 0)
                val after = min(step + 1, times.lastIndex)
                max(0.001, (times[after] - times[before]) / (after - before))
            }
            val usual = spent.sorted()[spent.size / 2]
            return spent.map { clamp(it / usual, 0.4, 4.0) }
        }

        private fun outline(heights: List<Double>): List<Double>? {
            val low = heights.min()
            val rise = heights.max() - low
            if (!rise.isFinite() || rise < 5) return null
            return (0..64).map { (heights[it * heights.lastIndex / 64] - low) / rise }
        }
    }
}
