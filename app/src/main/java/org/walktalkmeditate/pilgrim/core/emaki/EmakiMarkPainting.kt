// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Ported from `Pilgrim/Models/Emaki/EmakiStage+Marks.swift:12-238@6b112a5`. */
internal fun EmakiStage.paintGate(x: Double, y: Double, height: Double, tone: Double, pigment: EmakiPigment = EmakiPigment.GATE_RED) {
    val h = height
    val box = EmakiCanvas.Box(x - h, y - h * 1.2, x + h, y + 6)
    fun beam(a: Double, b: Double, c: Double, d: Double, width: Double) {
        brush.lineWidth = width * h
        brush.stroke(EmakiPoint(x + a * h, y + b * h), EmakiPoint(x + c * h, y + d * h))
    }
    fun roof(lift: Double, width: Double) {
        brush.lineWidth = width * h
        strokeCurve(
            from = EmakiPoint(x - 0.58 * h, y - (1.02 + lift) * h), control = EmakiPoint(x, y - (0.9 + lift) * h),
            to = EmakiPoint(x + 0.58 * h, y - (1.02 + lift) * h),
        )
    }
    fun body() {
        brush.alpha = 1.0
        brush.isRound = false
        beam(-0.36, 0.0, -0.31, -0.93, 0.07)
        beam(0.36, 0.0, 0.31, -0.93, 0.07)
        beam(-0.43, -0.7, 0.43, -0.7, 0.055)
        beam(0.0, -0.7, 0.0, -0.9, 0.05)
        roof(0.0, 0.085)
    }
    body()
    canvas.wipe(canvas.paper, 0.97, box)
    body()
    canvas.press(pigment, tone * 1.35, box, grain = 0.22)
    brush.alpha = 1.0
    roof(0.045, 0.034)
    beam(-0.364, 0.004, -0.359, -0.075, 0.082)
    beam(0.364, 0.004, 0.359, -0.075, 0.082)
    canvas.press(EmakiPigment.SUMI, tone * 1.4, box, grain = 0.2)
    brush.alpha = 0.5
    beam(-0.335, 0.0, -0.288, -0.9, 0.012)
    beam(0.385, 0.0, 0.334, -0.9, 0.012)
    canvas.press(EmakiPigment.SUMI, tone * 0.6, box, grain = 0.3)
}

/** A short talk: a few birds crossing in a loose line. */
internal fun EmakiStage.paintBirds(minutes: Double, x: Double, y: Double, scale: Double, r: EmakiRandom) {
    val count = floor(clamp(minutes / 3, 3.0, 13.0) + 0.5).toInt()
    val size = mix(7.0, 16.0, scale)
    brush.isRound = true
    brush.alpha = 0.95
    for (index in 0 until count) {
        val q = index - (count - 1) / 2.0
        val bx = x + q * size * 2.3 + (r() - 0.5) * size
        val by = y + abs(q) * size * 0.75 + (r() - 0.5) * size * 1.2
        val k = size * (0.6 + r() * 0.5)
        val up = 0.25 + r() * 0.5
        brush.lineWidth = k * 0.13
        for (side in -1..1 step 2) {
            strokeCurve(
                from = EmakiPoint(bx, by), control = EmakiPoint(bx + side * k * 0.45, by - k * up),
                to = EmakiPoint(bx + side * k, by - k * 0.08),
            )
        }
    }
    canvas.press(
        EmakiPigment.SUMI, 0.9 + scale * 0.5, EmakiCanvas.Box(x - size * 40, y - size * 4, x + size * 40, y + size * 14),
    )
}

/** A long talk: a whole flock turning together, about three birds a minute. */
internal fun EmakiStage.paintMurmur(minutes: Double, x: Double, y: Double, scale: Double, r: EmakiRandom) {
    val count = min(260, (minutes * 3.2).toInt())
    val size = mix(90.0, 170.0, scale)
    val tilt = (r() - 0.5) * 0.7
    val c = cos(tilt)
    val s = sin(tilt)
    brush.isRound = true
    repeat(count) {
        val a = r() * 6.283
        val q = r().pow(0.62)
        val wobble = 1 + 0.45 * sin(a * 2 + minutes) + 0.25 * sin(a * 3)
        val fx = cos(a) * q * size * wobble * 1.25
        val fy = sin(a) * q * size * 0.4 * wobble + sin(fx / size * 2.4) * size * 0.22
        val bx = x + fx * c - fy * s
        val by = y + fx * s + fy * c
        val k = mix(2.2, 5.0, scale) * (0.6 + r() * 0.7)
        brush.lineWidth = k * 0.26
        for (side in -1..1 step 2) {
            brush.alpha = 0.55 + r() * 0.4
            strokeCurve(
                from = EmakiPoint(bx, by), control = EmakiPoint(bx + side * k * 0.5, by - k * 0.6),
                to = EmakiPoint(bx + side * k, by - k * 0.05),
            )
        }
    }
    canvas.press(EmakiPigment.SUMI, 1.15, EmakiCanvas.Box(x - size * 2.6, y - size * 2, x + size * 2.6, y + size * 2))
}

private class GoldBar(val x: Double, val y: Double, val half: Double, val radius: Double)

/** Gold leaf drifting in from one edge of the page. [side] is 1 for the right edge, -1 for the left. */
internal fun EmakiStage.paintGold(y: Double, side: Double) {
    val edge = if (side > 0) EmakiCanvas.W else 0.0
    fun bar(length: Double, drop: Double, radius: Double, inset: Double) = GoldBar(
        x = edge - side * EmakiCanvas.W * (inset + length / 2) + side * (if (inset > 0) 0 else 20), y = y + drop,
        half = EmakiCanvas.W * length / 2, radius = radius,
    )
    val bars = arrayOf(bar(0.27, -36.0, 9.0, 0.0), bar(0.52, -6.0, 12.0, 0.0), bar(0.12, -6.0, 7.0, 0.58), bar(0.36, 26.0, 9.0, 0.0))
    val canvas = this.canvas
    canvas.rows(span(y - 100, floor(y + 120), EmakiCanvas.HEIGHT)) { row ->
        val py = row.toDouble()
        for (column in 0 until EmakiCanvas.WIDTH) {
            val px = column.toDouble()
            var distance = 1e9
            for (bar in bars) {
                val dx = max(0.0, abs(px - bar.x) - bar.half)
                val dy = py - bar.y
                val q = sqrt(dx * dx + dy * dy) - bar.radius
                val blend = clamp(0.5 + 0.5 * (distance - q) / 9)
                distance = mix(distance, q, blend) - 9 * blend * (1 - blend) * 0.8
            }
            val rough = distance + (EmakiNoise(px * 0.2, py * 0.2) - 0.5) * 2
            val leaf = (1 - smoothstep(-1.0, 1.0, rough)) * 0.94
            val isDust = distance > 0 && distance < 46 && EmakiNoise(px * 0.55, py * 0.55) > 0.885 + distance * 0.002
            val amount = max(leaf, if (isDust) 0.75 else 0.0)
            if (amount <= 0) continue
            val sheet = EmakiNoise.cell((column + 13) / 64 * 37 + (row + 20) / 64 * 91)
            val seam = if (min((column + 13) % 64, (row + 20) % 64) <= 1) 0.07 else 0.0
            val cloud = (EmakiNoise.fractal(px * 0.02, py * 0.05, 3) - 0.5) * 0.22
            val grain = (EmakiNoise(px * 0.8, py * 0.8) - 0.5) * 0.07
            val shade = 0.86 + sheet * 0.13 + cloud + grain + seam
            canvas.lift(row * EmakiCanvas.WIDTH + column, amount, EmakiPigment(0.86, 0.67, 0.33) * shade)
        }
    }
    for (bar in bars) {
        canvas.claim(EmakiCanvas.Box(bar.x - bar.half, bar.y - bar.radius, bar.x + bar.half, bar.y + bar.radius)) { _, _ -> true }
    }
}

private val lanternLight = EmakiPigment(1.0, 0.9, 0.66)

internal fun EmakiStage.paintLantern(x: Double, y: Double, radius: Double) {
    val canvas = this.canvas
    val columns = span(x - radius * 3, x + radius * 3, EmakiCanvas.WIDTH)
    canvas.rows(span(y - radius * 3, y + radius * 3, EmakiCanvas.HEIGHT)) { row ->
        for (column in columns) {
            val dx = (column - x) / radius
            val dy = (row - y) / radius
            val squared = dx * dx + dy * dy
            val index = row * EmakiCanvas.WIDTH + column
            canvas.lift(index, 0.75 * exp(-squared * 1.4), lanternLight)
            canvas.ink(index, 0.55 * exp(-squared * 0.9), EmakiPigment.OCHRE)
            canvas.ink(index, 0.28 * exp(-squared * 5), EmakiPigment.RUST)
        }
    }
    canvas.paintDot(x, y, radius = max(1.0, radius * 0.1), amount = 0.95, color = EmakiPigment(1.0, 0.97, 0.84))
    canvas.claim(EmakiCanvas.Box(x - radius, y - radius, x + radius, y + radius)) { _, _ -> true }
}

internal fun EmakiStage.paintHaze(seed: Double, y: Double, r: EmakiRandom) {
    val middle = y - EmakiCanvas.H * mix(0.03, 0.1, r())
    val center = r() * EmakiCanvas.W
    val canvas = this.canvas
    val paper = canvas.paper
    canvas.rows(span(middle - 60, middle + 60, EmakiCanvas.HEIGHT)) { row ->
        for (column in 0 until EmakiCanvas.WIDTH) {
            val drift = EmakiNoise.fractal(column * 0.006 + seed, row * 0.02, 3) - 0.5
            val q = (row - middle) / 26 + drift * 2
            val reach = (column - center) / (EmakiCanvas.W * 0.42)
            canvas.lift(row * EmakiCanvas.WIDTH + column, 0.62 * exp(-reach * reach) * exp(-q * q), paper)
        }
    }
}

private fun softened(rgb: List<Double>) = EmakiInk.matching(rgb) * 0.72

/** Photographs come up as wildflowers, in their own color. */
internal fun EmakiStage.paintFlowers(photo: List<List<Double>>, place: EmakiPoint, scale: Double, share: Double, r: EmakiRandom) {
    val s = scale
    val main = softened(photo.firstOrNull() ?: return)
    val heart = photo.getOrNull(1)?.let(::softened)
    val box = EmakiCanvas.Box(place.x - 110 * s, place.y - 80 * s, place.x + 110 * s, place.y + 40 * s)
    brush.alpha = 0.5
    brush.lineWidth = 0.7 * s
    brush.isRound = true
    val heads = List(max(7.0, 26 / sqrt(share)).toInt()) {
        val fx = place.x + (r() + r() - 1) * 62 * s
        val fy = place.y + (r() + r() - 1) * 13 * s + 12 * s
        val h = (10 + r() * 22) * s
        val head = EmakiPoint(fx + (r() - 0.5) * h * 0.5, fy - h)
        strokeCurve(from = EmakiPoint(fx, fy), control = EmakiPoint(fx, fy - h * 0.6), to = head)
        head
    }
    canvas.press(ground.leaf, 1.1, box)
    brush.alpha = 0.62
    heads.forEachIndexed { index, head ->
        if (heart != null && index % 4 == 0) return@forEachIndexed
        for (petal in 0 until 5) {
            val a = petal * 1.257 + index
            brush.ellipse(head.x + cos(a) * 1.9 * s, head.y + sin(a) * 1.5 * s, 1.9 * s, 1.4 * s, turn = a)
        }
    }
    canvas.press(main, 1.75, box, grain = 0.3)
    if (heart == null) return
    brush.alpha = 0.8
    for (index in heads.indices step 4) brush.ellipse(heads[index].x, heads[index].y, 2.6 * s, 2.1 * s)
    canvas.press(heart, 1.6, box, grain = 0.3)
}

/** Standing stones: one for each waypoint, up to seven, smaller toward the edges. */
internal fun EmakiStage.paintStones(count: Int, x: Double, y: Double, scale: Double, r: EmakiRandom = chance(5)) {
    val s = scale
    val shown = min(7, count)
    val box = EmakiCanvas.Box(x - 200 * s, y - 80 * s, x + 200 * s, y + 20 * s)
    val stones = List(shown) { index ->
        val o = index - (shown - 1) / 2.0
        val h = (30 - abs(o) * 4 + r() * 12) * s
        val w = h * (0.34 + r() * 0.16)
        val px = x + o * 25 * s + (r() - 0.5) * 8 * s
        val py = y + (r() - 0.5) * 6 * s
        val lean = (r() - 0.5) * 0.22 * h
        EmakiShape().move(EmakiPoint(px - w * 0.5, py))
            .curve(EmakiPoint(px - w * 0.1 + lean, py - h), control = EmakiPoint(px - w * 0.62 + lean, py - h * 0.7))
            .curve(EmakiPoint(px + w * 0.52, py), control = EmakiPoint(px + w * 0.5 + lean, py - h * 0.95))
            .close()
    }
    brush.alpha = 1.0
    stones.forEach(brush::fill)
    canvas.wipe(canvas.paper, 0.9, box)
    for (stone in stones) {
        brush.alpha = 0.5
        brush.fill(stone)
        brush.alpha = 1.0
        brush.lineWidth = 1.4 * s
        brush.stroke(stone)
    }
    canvas.press(EmakiPigment.SLATE.blended(EmakiPigment.SUMI, 0.4), 1.05, box)
}
