// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** @property contains true well inside the shore, where a leaf or boat may float. */
internal class EmakiLake(
    val outline: List<EmakiPoint>,
    val x: Double,
    val y: Double,
    val width: Double,
    val tilt: Double,
    val contains: (Double, Double) -> Boolean,
)

/** How far every pixel around a lake is from its shore, and whether it is water. */
private class EmakiShoreline(val columns: IntRange, val rows: IntRange, val distance: FloatArray, val isWater: BooleanArray) {
    private val across = columns.last - columns.first + 1

    fun place(column: Int, row: Int) = (row - rows.first) * across + column - columns.first
    fun holds(column: Int, row: Int) = column in columns && row in rows
}

/**
 * A loop closes on itself, so it holds water. Any other walk becomes a long,
 * narrow lake along its own line.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+Lake.swift:32-221@6b112a5`.
 */
internal fun EmakiStage.paintLake(
    walk: EmakiMonth.Walk,
    x: Double,
    y: Double,
    width: Double,
    tilt: Double = 0.36,
    depth: Double = 0.5,
    tone: Double = 1.0,
): EmakiLake {
    val scale = width / 420
    val (outline, halfWidth) = lakeOutline(walk, x, y, width, tilt)
    val frame = EmakiCanvas.Box(x - width / 2, y - width * tilt / 2, x + width / 2, y + width * tilt / 2)
    val line = measureShore(outline, halfWidth, frame, scale)
    val canvas = this.canvas
    val paper = canvas.paper
    val water = ground.water
    val bank = ground.land
    val start = canvas.top
    val margin = 30 * scale + 8
    // From the lake itself and not from the rows on this sheet, which may show only half of it.
    val first = if (canvas.isWindow) frame.y0 - margin else line.rows.first.toDouble()
    val tall = if (canvas.isWindow) frame.y1 - frame.y0 + 2 * margin else line.rows.count().toDouble()
    canvas.rows(line.rows) { row ->
        val py = row.toDouble()
        val nearness = (row - first) / tall
        for (column in line.columns) {
            val place = line.place(column, row)
            val index = row * EmakiCanvas.WIDTH + column
            val px = column.toDouble()
            val signed = line.distance[place].toDouble() * (if (line.isWater[place]) -1 else 1)
            val edge = signed / scale + (EmakiNoise.fractal(px * 0.03, (py + start) * 0.08, 3) - 0.5) * 9
            if (edge > 22) continue
            val inside = 1 - smoothstep(-1.2, 1.2, edge)
            if (inside < 1) {
                val broken = smoothstep(0.3, 0.75, EmakiNoise(px * 0.04 + 7, (py + start) * 0.12))
                val stroke = 0.16 * exp(-edge / 7) + 0.42 * exp(-edge / 1.6) * broken
                canvas.ink(index, (1 - inside) * tone * stroke, bank)
            }
            if (inside > 0) {
                val ripple = smoothstep(0.58, 0.76, EmakiNoise.fractal(px * 0.007, (py + start) * 0.15, 3))
                val calm = ripple * smoothstep(4.0, 16.0, -edge) * 0.2 * (0.5 + depth)
                val body = 0.4 * exp(edge / 15) + mix(0.12, 0.34, clamp(nearness)) * depth * 1.6
                canvas.lift(index, inside * 0.9, paper)
                canvas.ink(index, inside * tone * (body + calm), water)
            }
        }
    }
    canvas.claimMiddles(frame) { px, py ->
        val column = px.toInt()
        val row = py.toInt()
        line.holds(column, row) && line.isWater[line.place(column, row)]
    }
    if (canvas.isWindow) {
        // This sheet may show only half of it, and what floats on it must float on both halves alike.
        return EmakiLake(outline, x, y, width, tilt) { px, py -> floats(px, py, outline, halfWidth, shore = 9 * scale) }
    }
    return EmakiLake(outline, x, y, width, tilt) { px, py ->
        val column = px.toInt()
        val row = py.toInt()
        if (px <= line.columns.first || py <= line.rows.first || !line.holds(column, row)) return@EmakiLake false
        val place = line.place(column, row)
        line.isWater[place] && line.distance[place] > 9 * scale
    }
}

/** The shore of round water, or the middle of narrow water and how far its shore is from there. */
internal fun lakeOutline(walk: EmakiMonth.Walk, x: Double, y: Double, width: Double, tilt: Double): Pair<List<EmakiPoint>, Double?> {
    if (walk.isLoop) return shore(walk.route, x, y, width, tilt) to null
    val halfWidth = width * 0.06
    return middleLine(walk.route, x, y, width - 2 * halfWidth, tilt) to halfWidth
}

/** Whether a point is on the water and at least this far from its shore. */
private fun floats(x: Double, y: Double, outline: List<EmakiPoint>, halfWidth: Double?, shore: Double): Boolean {
    var nearest = Double.MAX_VALUE
    var isInside = false
    for (index in outline.indices) {
        val a = outline[index]
        val b = outline[if (halfWidth == null) (index + 1) % outline.size else min(index + 1, outline.size - 1)]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = dx * dx + dy * dy
        val t = if (length == 0.0) 0.0 else clamp(((x - a.x) * dx + (y - a.y) * dy) / length)
        nearest = min(nearest, hypot(x - a.x - t * dx, y - a.y - t * dy))
        if ((a.y > y) != (b.y > y) && x < a.x + (y - a.y) / (b.y - a.y) * dx) isInside = !isInside
    }
    return if (halfWidth != null) nearest < halfWidth - shore else isInside && nearest > shore
}

internal fun shore(route: List<List<Double>>, x: Double, y: Double, width: Double, tilt: Double): List<EmakiPoint> {
    if (route.isEmpty()) return emptyList()
    val left = route.minOf { it[0] }
    val top = route.minOf { it[1] }
    // A route that only runs one way has no width to divide by.
    val spanX = (route.maxOf { it[0] } - left).let { if (it == 0.0) 1.0 else it }
    val spanY = (route.maxOf { it[1] } - top).let { if (it == 0.0) 1.0 else it }
    return route.map { (px, py) ->
        EmakiPoint(x + ((px - left) / spanX - 0.5) * width, y + ((py - top) / spanY - 0.5) * width * tilt)
    }
}

/** Keeps the line's proportions, and lays its longer side across the page. */
internal fun middleLine(route: List<List<Double>>, x: Double, y: Double, width: Double, tilt: Double): List<EmakiPoint> {
    if (route.isEmpty()) return emptyList()
    val left = route.minOf { it[0] }
    val right = route.maxOf { it[0] }
    val top = route.minOf { it[1] }
    val bottom = route.maxOf { it[1] }
    val isTall = bottom - top > right - left
    val span = max(right - left, bottom - top).let { if (it == 0.0) 1.0 else it }
    return route.map { (px, py) ->
        val across = (px - (left + right) / 2) / span
        val down = (py - (top + bottom) / 2) / span
        EmakiPoint(x + (if (isTall) down else across) * width, y + (if (isTall) across else down) * width * tilt)
    }
}

/** How much flatter the water lies than the page. */
internal const val EMAKI_WATER_SLANT = 2.3

/** With [halfWidth] the outline is the middle of the water; without, it is the shore and closes on itself. */
private fun EmakiStage.measureShore(
    outline: List<EmakiPoint>,
    halfWidth: Double?,
    frame: EmakiCanvas.Box,
    scale: Double,
): EmakiShoreline {
    val margin = 30 * scale + 8
    val reach = 70 * scale + 10 + (halfWidth ?: 0.0)
    val left = max(0, (frame.x0 - margin).toInt())
    val top = max(0, (frame.y0 - margin).toInt())
    val across = max(0, min(EmakiCanvas.WIDTH, (frame.x1 + margin).toInt()) - left)
    val down = max(0, min(EmakiCanvas.HEIGHT, (frame.y1 + margin).toInt()) - top)
    val distance = FloatArray(across * down) { 1000f }
    for (index in outline.indices) {
        val a = outline[index]
        val b = outline[if (halfWidth == null) (index + 1) % outline.size else min(index + 1, outline.size - 1)]
        val dx = b.x - a.x
        val dy = (b.y - a.y) * EMAKI_WATER_SLANT
        val length = (dx * dx + dy * dy).let { if (it == 0.0) 1.0 else it }
        val near = span(min(a.x, b.x) - reach - left, max(a.x, b.x) + reach - left, across)
        val rise = reach / EMAKI_WATER_SLANT
        for (row in span(min(a.y, b.y) - rise - top, max(a.y, b.y) + rise - top, down)) {
            val py = (row + top - a.y) * EMAKI_WATER_SLANT
            for (column in near) {
                val px = column + left - a.x
                val u = clamp((px * dx + py * dy) / length)
                val ox = px - u * dx
                val oy = py - u * dy
                val place = row * across + column
                val away = sqrt(ox * ox + oy * oy)
                if (away < distance[place]) distance[place] = away.toFloat()
            }
        }
    }
    val columns = left until left + across
    val rows = top until top + down
    if (halfWidth != null) {
        val isWater = BooleanArray(distance.size) { place ->
            val beyond = distance[place] - halfWidth
            distance[place] = abs(beyond).toFloat()
            beyond < 0
        }
        return EmakiShoreline(columns, rows, distance, isWater)
    }
    brush.alpha = 1.0
    brush.polygon(outline)
    brush.fill()
    return EmakiShoreline(columns, rows, distance, canvas.readScratch(columns, rows))
}

/** A low island with pines. */
internal fun EmakiStage.paintIslet(x: Double, y: Double, scale: Double, r: EmakiRandom, pines: Int = 2, lean: Double = 0.0) {
    val s = scale
    val width = 74 * s
    canvas.paintRidge(
        EmakiRidge(
            x = x, width = width, height = 15 * s, base = y + 6 * s, seed = x * 0.01 + y * 0.007, tone = 0.85,
            pigment = ground.land, foot = ground.foot, rough = 2.0, sharp = 0.1, mist = 0.8,
        ),
    )
    for (index in 0 until pines) {
        val px = x + (index - (pines - 1) / 2.0) * 34 * s + (r() - 0.5) * 12 * s
        val height = (100 + r() * 70) * s * (if (index == pines / 2) 1.15 else 0.8)
        val tilt = (r() - 0.5) * 0.5 + lean
        canvas.sketchPine(px, y - 5 * s, height, r, tilt)
    }
    val box = EmakiCanvas.Box(x - width * 2, y - 240 * s, x + width * 2, y + 20 * s)
    canvas.press(ground.land, 1.25, box, grain = 0.35)
}

/** Paints with mist and gaps lifting toward another color, as over water or at night. */
internal fun EmakiStage.veiled(paper: EmakiPigment, paint: () -> Unit) {
    val before = canvas.paper
    canvas.paper = paper
    paint()
    canvas.paper = before
}

/** The walk whose water has been visited often enough to grow. */
internal val EmakiStage.returningWalk: EmakiMonth.Walk?
    get() = if (month.hasReturningLake) month.walks.firstOrNull { it.index == month.returningWalk } else null

/** Time spent sitting stills the water under the hills until it holds them. */
internal fun EmakiStage.paintMirror(top: Double, stillness: Double, pigment: EmakiPigment) {
    val depth = EmakiCanvas.H * mix(0.05, 0.15, stillness)
    val width = EmakiCanvas.WIDTH
    val canvas = this.canvas
    val source = canvas.pixels.copyOf((top + 2).toInt() * width * 3)
    val paper = canvas.paper
    val first = top.toInt()
    val last = min(EmakiCanvas.HEIGHT, first + ceil(depth).toInt())
    canvas.rows(first until last) { row ->
        val step = (row - first).toDouble()
        val q = step / depth
        val y = row.toDouble()
        val fade = (0.34 + 0.38 * stillness) * (1 - q).pow(1.2) * smoothstep(0.0, 0.06, q + 0.02)
        for (column in 0 until width) {
            val x = column.toDouble()
            val ripple = (EmakiNoise.fractal(x * 0.012, y * 0.3, 2) - 0.5) * (4 + 34 * q)
            val wave = (EmakiNoise(x * 0.02, y * 0.8) - 0.5) * 9
            val fromRow = min(max((top - 3 - step * 1.55 + wave).toInt(), 0), (top - 1).toInt())
            val fromColumn = min(max((x + ripple).toInt(), 0), width - 1)
            val from = (fromRow * width + fromColumn) * 3
            val index = row * width + column
            for (channel in 0 until 3) {
                val here = canvas.pixels[index * 3 + channel].toDouble()
                val sheet = paper[channel]
                val held = source[from + channel] * 0.5 + sheet * 0.5 * (here / sheet)
                canvas.pixels[index * 3 + channel] = mix(here, held, fade).toFloat()
            }
            val streak = smoothstep(0.62, 0.78, EmakiNoise.fractal(x * 0.006, y * 0.26, 3)) * 0.13 * stillness * (1 - q)
            canvas.ink(index, 0.1 * fade + streak, pigment)
        }
    }
}

/** Released walks have no route or weather left. Each one raises the far mountains a little. */
internal fun EmakiStage.paintReleasedRange(base: Double) {
    val walks = month.released
    val count = walks.size.toDouble()
    val r = chance(23)
    val focus = if (moon.x < 0.5) mix(0.6, 0.74, r()) else mix(0.26, 0.4, r())
    val share = mix(1.0, base / 0.475, 0.5)
    val longest = walks.maxOfOrNull { it.km } ?: 1.0
    val peak = EmakiCanvas.H * clamp(0.05 + count * 0.0062, 0.0, 0.235) * share
    val lights = mutableListOf<Triple<Double, Double, Double>>()
    walks.forEachIndexed { index, walk ->
        val q = (index + 0.5) / count
        val u = (index * 0.618034 + r() * 0.06 + 0.17) % 1
        val x = mix(-0.04, 1.04, u)
        val main = exp(-((x - focus) / 0.27).pow(2))
        val other = 0.46 * exp(-((x - (1 - focus)) / 0.24).pow(2))
        val size = 0.55 + 0.45 * (if (longest > 0) walk.km / longest else 1.0)
        val rise = (0.22 + 0.78 * max(main, other)) * mix(1.0, 0.36, q)
        val h = peak * rise * size * (0.82 + r() * 0.3)
        val foot = EmakiCanvas.H * base + EmakiCanvas.H * 0.05 * (q - 0.5)
        claimed(listOf(EmakiOwner.Released(index))) {
            canvas.paintRidge(
                EmakiRidge(
                    x = x * EmakiCanvas.W, width = EmakiCanvas.W * (0.15 + 0.17 * size) * mix(1.15, 0.85, q), height = h,
                    base = foot, seed = index * 5.31 + month.id, tone = mix(0.3, 0.66, q.pow(1.3)),
                    pigment = ground.land, foot = ground.foot, sharp = mix(1.5, 0.6, q), mist = mix(1.25, 1.0, q),
                ),
            )
        }
        val drift = (r() - 0.5) * 90
        if (walk.sunElevation < -6) lights += Triple(x * EmakiCanvas.W + drift, foot - h * 0.1, 6 + 6 * q)
    }
    for ((x, y, radius) in lights) paintLantern(clamp(x, 14.0, EmakiCanvas.W - 14), y, radius)
}
