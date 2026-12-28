// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One step along a stream: its place and half its width there. */
internal data class EmakiRiverPoint(val x: Double, val y: Double, val halfWidth: Double)

internal data class EmakiRiverShape(
    val startX: Double = 0.5,
    val endX: Double = 0.5,
    val sway: Double = 0.3,
    val power: Double = 1.9,
    val farWidth: Double = 3.0,
    val nearWidth: Double = 110.0,
)

/**
 * The walk's own line, turned so it comes toward you.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+River.swift:12-122@6b112a5`.
 */
internal fun riverPoints(walk: EmakiMonth.Walk, far: Double, near: Double, shape: EmakiRiverShape): List<EmakiRiverPoint> {
    val route = outward(walk.route)
    val line = straightened(route)
    val shown = max(1, route.size - 1).toDouble() / max(1, walk.route.size - 1)
    val reach = (line.maxOfOrNull { abs(it.y) } ?: 0.0).let { if (it == 0.0) 1.0 else it }
    return line.mapIndexed { index, step ->
        val along = clamp(mix(clamp(step.x), index / 160.0, 0.72))
        val z = along.pow(shape.power)
        val middle = shape.startX * EmakiCanvas.W * (1 - z) + shape.endX * EmakiCanvas.W * z
        val bend = step.y / reach * EmakiCanvas.W * shape.sway * 0.9 * along.pow(0.8)
        // The last steps run off the page, so the stream never ends in view.
        val runoff = if (index > 150) (index - 150) * 7 else 0
        // One long rest makes a pool, not a flood.
        val lingered = walk.dwell.getOrNull((index * shown).roundToInt())?.let { clamp(it, 0.5, 2.0) } ?: 1.0
        val width = mix(shape.farWidth, shape.nearWidth, along.pow(1.7)) * (0.75 + 0.5 * lingered * 0.6)
        EmakiRiverPoint(middle + bend, mix(far, near, z) + runoff, width)
    }
}

/** A walk that ends near where it began has no line from start to end to bend around, so only the way out is painted. */
private fun outward(route: List<List<Double>>): List<List<Double>> {
    val first = route.firstOrNull() ?: return route
    val last = route.last()
    val away = route.map { hypot(it[0] - first[0], it[1] - first[1]) }
    val far = away.indices.maxBy { away[it] }
    if (far == 0 || hypot(last[0] - first[0], last[1] - first[1]) >= away[far] * 0.35) return route
    return route.take(far + 1)
}

/** The route as 161 smoothed steps: x along the line from start to end, y away from it. */
private fun straightened(route: List<List<Double>>): List<EmakiPoint> {
    val first = route.firstOrNull() ?: return emptyList()
    val last = route.last()
    val dx = last[0] - first[0]
    val dy = last[1] - first[1]
    val length = sqrt(dx * dx + dy * dy).let { if (it == 0.0) 1.0 else it }
    val ex = dx / length
    val ey = dy / length
    var line = List(161) { index ->
        val place = floor(index / 160.0 * (route.size - 1) + 0.5).toInt()
        val x = route[place][0] - first[0]
        val y = route[place][1] - first[1]
        EmakiPoint((x * ex + y * ey) / length, (y * ex - x * ey) / length)
    }
    repeat(18) {
        val before = line
        line = before.mapIndexed { index, b ->
            if (index == 0 || index == 160) return@mapIndexed b
            val a = before[index - 1]
            val c = before[index + 1]
            EmakiPoint((a.x + 2 * b.x + c.x) / 4, (a.y + 2 * b.y + c.y) / 4)
        }
    }
    return line
}

/** Water along any line on the page. */
internal fun EmakiStage.paintFlow(points: List<EmakiRiverPoint>, tone: Double = 1.0) {
    val y0 = max(0, ((points.minOfOrNull { it.y } ?: return) - 20).toInt())
    val y1 = min(EmakiCanvas.HEIGHT, (points.maxOf { it.y } + 40).toInt())
    if (y1 <= y0) return
    val width = EmakiCanvas.WIDTH
    val shore = FloatArray(width * (y1 - y0)) { 1000f }
    val scale = FloatArray(width * (y1 - y0)) { 1f }
    for (index in 0 until points.size - 1) measure(points[index], points[index + 1], y0, y1, shore, scale)
    val canvas = this.canvas
    val paper = canvas.paper
    val water = ground.water
    val bank = ground.land
    val start = canvas.top
    canvas.rows(y0 until y1) { row ->
        val y = row.toDouble()
        for (column in 0 until width) {
            val place = (row - y0) * width + column
            val index = row * width + column
            val x = column.toDouble()
            val distance = shore[place].toDouble() / scale[place]
            val edge = distance + (EmakiNoise.fractal(x * 0.03, (y + start) * 0.08, 3) - 0.5) * 9
            if (edge > 24) continue
            val inside = 1 - smoothstep(-1.2, 1.2, edge)
            if (inside < 1) {
                val broken = smoothstep(0.3, 0.75, EmakiNoise(x * 0.04 + 7, (y + start) * 0.12))
                val line = 0.15 * exp(-edge / 7) + 0.4 * exp(-edge / 1.6) * broken
                canvas.ink(index, (1 - inside) * tone * line, bank)
            }
            if (inside > 0) {
                val deep = smoothstep(0.0, 16.0, -edge)
                val ripple = smoothstep(0.57, 0.74, EmakiNoise.fractal(x * 0.008, (y + start) * 0.16, 3))
                val body = mix(0.5, 0.24, deep) + ripple * smoothstep(2.0, 7.0, -edge) * 0.26
                canvas.lift(index, inside * 0.86, paper)
                canvas.ink(index, inside * tone * body, water)
            }
        }
    }
    canvas.claimMiddles(EmakiCanvas.Box(0.0, y0.toDouble(), EmakiCanvas.W, y1.toDouble())) { x, y ->
        val row = y.toInt()
        row in y0 until y1 && shore[(row - y0) * width + x.toInt()] < 0
    }
}

/** Distance from every nearby pixel to one step of the stream, less its half width. */
private fun measure(a: EmakiRiverPoint, b: EmakiRiverPoint, top: Int, bottom: Int, shore: FloatArray, scale: FloatArray) {
    val width = EmakiCanvas.WIDTH
    val reach = max(a.halfWidth, b.halfWidth) + 26
    val rise = reach / EMAKI_WATER_SLANT
    val dx = b.x - a.x
    val dy = (b.y - a.y) * EMAKI_WATER_SLANT
    val length = (dx * dx + dy * dy).let { if (it == 0.0) 1.0 else it }
    val across = span(min(a.x, b.x) - reach, max(a.x, b.x) + reach, width)
    for (row in span(min(a.y, b.y) - rise - top, max(a.y, b.y) + rise - top, bottom - top)) {
        val py = (row + top - a.y) * EMAKI_WATER_SLANT
        for (column in across) {
            val px = column - a.x
            val u = clamp((px * dx + py * dy) / length)
            val half = mix(a.halfWidth, b.halfWidth, u)
            val ox = px - u * dx
            val oy = py - u * dy
            val distance = sqrt(ox * ox + oy * oy) - half
            val place = row * width + column
            if (distance < shore[place]) {
                shore[place] = distance.toFloat()
                scale[place] = clamp(half / 26, 0.25, 2.0).toFloat()
            }
        }
    }
}
