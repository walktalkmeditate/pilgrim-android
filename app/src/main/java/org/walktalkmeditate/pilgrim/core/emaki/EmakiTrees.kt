// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun EmakiBrush.line(from: EmakiPoint, to: EmakiPoint, width: Double, alpha: Double) {
    this.alpha = alpha
    lineWidth = width
    stroke(from, to)
}

/**
 * Draws on the scratch sheet; the caller presses it.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+Trees.swift:14-52@6b112a5`.
 */
internal fun EmakiCanvas.sketchPine(x: Double, y: Double, height: Double, r: EmakiRandom, lean: Double) {
    val h = height
    brush.isRound = true
    var px = x
    val spine = List(11) { step ->
        val q = step / 10.0
        px += (sin(q * 4 + lean * 20) * 0.035 + lean * 0.1) * h * 0.5
        EmakiPoint(px, y - q * h)
    }
    for (step in 0 until 10) {
        val alpha = 0.55 + r() * 0.3
        brush.line(spine[step], spine[step + 1], width = max(0.6, h * 0.021 * (1 - step / 13.0)), alpha = alpha)
    }
    val clusters = 9 + (h / 16).toInt()
    for (cluster in 0 until clusters) {
        val q = 0.34 + 0.66 * (cluster.toDouble() / (clusters - 1)).pow(0.85)
        val stem = spine[min(10, (q * 10).toInt())]
        val spread = h * 0.24 * (1.12 - q * 0.82)
        val side = if (cluster % 2 == 0) -1 else 1
        val bx = stem.x + side * spread * (0.25 + r() * 0.75)
        val by = y - q * h + spread * 0.12 * (r() - 0.3)
        brush.alpha = 0.4
        brush.lineWidth = max(0.4, h * 0.006)
        brush.move(EmakiPoint(stem.x, y - q * h + h * 0.02))
        brush.curve(EmakiPoint(bx, by), control = EmakiPoint((stem.x + bx) / 2, by + h * 0.02))
        brush.stroke()
        val needles = (26 + h * 0.24).toInt()
        val dark = 0.22 + r() * 0.5
        repeat(needles) {
            val ox = (r() + r() - 1) * spread * 0.78
            val oy = (r() + r() - 1) * h * 0.035 - abs(ox) * 0.05
            val angle = -1.57 + ox / spread + (r() - 0.5) * 0.7
            val length = h * (0.028 + r() * 0.045)
            val alpha = dark * (0.35 + r() * 0.65)
            val width = max(0.35, h * 0.0042 * (0.6 + r()))
            val from = EmakiPoint(bx + ox, by + oy)
            brush.line(from, EmakiPoint(from.x + cos(angle) * length, from.y + sin(angle) * length), width, alpha)
        }
    }
}

/**
 * Draws on the scratch sheet and collects the twig ends, where blossom goes;
 * the caller presses it (`EmakiStage+Trees.swift:56-81@6b112a5`).
 */
internal fun EmakiStage.sketchTrunk(
    from: EmakiPoint,
    height: Double,
    r: EmakiRandom,
    tips: MutableList<EmakiPoint>,
    angle: Double? = null,
    depth: Int = 0,
) {
    val a = angle ?: (-1.57 + (r() - 0.5) * 0.35)
    if (depth > 6) {
        tips += from
        return
    }
    val length = height * (if (depth > 0) 0.24 else 0.27) * 0.8.pow(depth) * (0.75 + r() * 0.5)
    val end = EmakiPoint(from.x + cos(a) * length, from.y + sin(a) * length)
    brush.alpha = 0.85
    brush.isRound = true
    brush.lineWidth = max(0.5, height * 0.058 * 0.64.pow(depth))
    val bendX = (r() - 0.5) * length * 0.5
    val bendY = (r() - 0.5) * length * 0.2
    strokeCurve(from, control = EmakiPoint((from.x + end.x) / 2 + bendX, (from.y + end.y) / 2 + bendY), to = end)
    if (depth > 1) tips += end
    val count = if (depth < 1) 3 else if (r() < 0.25) 3 else 2
    val twist = (r() - 0.5) * 0.5
    for (index in 0 until count) {
        val fan = (index - (count - 1) / 2.0) * (0.5 + r() * 0.62)
        sketchTrunk(end, height, r, tips, angle = (a + fan + twist) * 0.86 - 1.57 * 0.14, depth = depth + 1)
    }
}

private class Petals(val count: Int, val size: Double, val spread: Double, val alpha: Double, val strength: Double)

private val petalPasses = listOf(
    Petals(1, 0.06, 0.1, 0.05, 0.75), Petals(2, 0.02, 0.09, 0.16, 0.8), Petals(3, 0.0085, 0.13, 0.55, 0.95),
)

/** A small tree in flower, or in red leaf, with petals on the ground (`EmakiStage+Trees.swift:84-118@6b112a5`). */
internal fun EmakiStage.paintBlossom(x: Double, y: Double, height: Double, r: EmakiRandom, pigment: EmakiPigment) {
    val h = height
    paintVeil(x, y - h * 0.62, radiusX = h * 0.55, radiusY = h * 0.42, amount = 0.85)
    val tips = mutableListOf<EmakiPoint>()
    sketchTrunk(EmakiPoint(x, y), h, r, tips)
    val box = EmakiCanvas.Box(x - h, y - h * 1.5, x + h, y + 6)
    canvas.press(EmakiPigment.SUMI, 1.0, box)
    for (pass in petalPasses) {
        brush.alpha = pass.alpha
        val spread = h * pass.spread
        for (tip in tips) repeat(pass.count) {
            val radius = h * pass.size * (0.45 + r() * 0.9)
            val px = tip.x + (r() + r() - 1) * spread
            val py = tip.y + (r() + r() - 1) * spread
            brush.ellipse(px, py, radius, radius * 0.8, turn = r() * 3)
        }
        canvas.press(pigment, pass.strength, box, grain = 0.35)
    }
    brush.alpha = 0.6
    repeat(26) {
        val radius = h * 0.008 * (0.6 + r())
        val px = x + (r() + r() - 1) * h * 0.9
        val py = y + r() * h * 0.07 - h * 0.01
        brush.ellipse(px, py, radius * 1.3, radius * 0.7)
    }
    canvas.press(pigment, 0.8, box, grain = 0.3)
}

/** Clears a soft patch of paper so what stands in front can be read. */
internal fun EmakiStage.paintVeil(x: Double, y: Double, radiusX: Double, radiusY: Double, amount: Double) {
    val canvas = this.canvas
    val paper = canvas.paper
    val columns = span(x - radiusX * 2, x + radiusX * 2, EmakiCanvas.WIDTH)
    canvas.rows(span(y - radiusY * 2, y + radiusY * 2, EmakiCanvas.HEIGHT)) { row ->
        for (column in columns) {
            val dx = (column - x) / radiusX
            val dy = (row - y) / radiusY
            val cloud = 0.6 + 0.8 * EmakiNoise(column * 0.008, (row + canvas.top) * 0.02)
            canvas.lift(row * EmakiCanvas.WIDTH + column, amount * exp(-(dx * dx + dy * dy) * 1.5) * cloud, paper)
        }
    }
}
