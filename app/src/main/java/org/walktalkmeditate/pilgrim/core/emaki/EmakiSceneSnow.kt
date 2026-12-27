// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

private val white = EmakiPigment(0.975, 0.978, 0.972)

/**
 * Snowfield: snowy walks. White ground under a dark sky.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Snow.swift:5-110@6b112a5`.
 */
internal fun paintSnow(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(
        horizon = 0.46, skyDensity = 1.5, glow = 0.35, stars = 0.0, gray = 0.7, skyReach = 0.95, moonY = 0.17, moonRadius = 0.074,
        paleMoon = true,
    )
    val stage = EmakiStage(month, setting, isWanted)
    val r = stage.r
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    val facing = if (stage.isLeft) 1.0 else -1.0
    stage.wash(EmakiPigment.SLATE) { x, y -> 0.3 * (0.8 + 0.4 * EmakiNoise.fractal(x * 0.004, y * 0.01, 3)) }
    val far = stage.chance(23)
    for (index in month.released.indices) {
        val ridge = EmakiRidge(
            x = (index * 0.618 + 0.2) % 1 * width, width = width * 0.3, height = height * (0.06 + 0.06 * far()),
            base = height * 0.475, seed = index * 4.1 + 1, tone = 0.62, pigment = EmakiPigment.SLATE, foot = EmakiPigment.SLATE,
            snow = 1.1, sharp = 1.2,
        )
        stage.claimed(listOf(EmakiOwner.Released(index))) { stage.canvas.paintRidge(ridge) }
    }
    for (index in 0 until 5) paintDriftedField(index, stage)
    stage.paintAir(horizon = 0.465)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(-0.28), 0.64, 92.0),
            grove = Place(stage.across(-0.36), 0.585, 0.8),
            red = Place(stage.across(-0.33), 0.845, 0.155),
            bloom = Place(stage.across(0.33), 0.775, 0.13),
            stones = Place(stage.across(0.2), 0.905, 1.0),
            birds = Place(stage.across(-0.1), 0.3, 0.2),
            gold = Gold(0.415, -facing),
        ),
    )
    month.walks.firstOrNull()?.let { walk -> stage.owned(walk) { paintFootprints(walk, facing, stage) } }
    val flake = EmakiPigment(0.99, 0.99, 0.985)
    repeat(900) {
        val x = r() * width
        val y = r() * height * 0.97
        val radius = 0.6 + r().pow(5) * 6
        stage.canvas.paintDot(x, y, radius, amount = 0.55 + r() * 0.4, color = flake)
    }
    return stage
}

private val pinesOnFold = listOf(9, 6, 3, 1, 0)

/** One fold of the snow, with the pines that stand on its edge. */
private fun paintDriftedField(index: Int, stage: EmakiStage) {
    val r = stage.r
    val canvas = stage.canvas
    val isLeft = stage.isLeft
    val q = index / 4.0
    val level = EmakiCanvas.H * mix(0.475, 0.86, q.pow(1.15))
    val swell = EmakiCanvas.H * mix(0.012, 0.045, q)
    val phase = r() * 9
    fun edge(x: Double): Double {
        val drift = (EmakiNoise.fractal(x * 0.004 + phase, index.toDouble(), 3) - 0.5) * swell * 2
        return level + sin(x / EmakiCanvas.W * 4.2 + phase) * swell + drift
    }
    val edges = DoubleArray(EmakiCanvas.WIDTH) { edge(it.toDouble()) }
    val slopes = DoubleArray(EmakiCanvas.WIDTH) { (edge(it + 70.0) - edge(it - 70.0)) / 140 * (if (isLeft) 1.6 else -1.6) }
    val shade = EmakiPigment.INDIGO.blended(EmakiPigment.SLATE, 0.4)
    canvas.rows(max(0, edges.min().toInt()) until EmakiCanvas.HEIGHT) { row ->
        for (column in 0 until EmakiCanvas.WIDTH) {
            if (row < edges[column].toInt()) continue
            val v = row - edges[column]
            val cover = smoothstep(-0.5, 1.5, v)
            val at = row * EmakiCanvas.WIDTH + column
            canvas.lift(at, cover * 0.97, white)
            val hollow = (0.05 + 0.3 * clamp(slopes[column] + 0.25)) * exp(-v / (50 + 90 * q))
            val mottle = 0.05 * smoothstep(0.5, 0.8, EmakiNoise.fractal(column * 0.006, row * 0.02, 3))
            canvas.ink(at, cover * (hollow + 0.035 + mottle), shade)
        }
    }
    val trees = pinesOnFold[index]
    val before = pinesOnFold.take(index).sum()
    for (tree in 0 until trees) {
        val middle = (if (isLeft) 0.74 else 0.26) + (tree.toDouble() / trees - 0.5) * mix(1.1, 0.3, q)
        val x = clamp(middle + (r() - 0.5) * 0.1, 0.05, 0.95) * EmakiCanvas.W
        val h = EmakiCanvas.H * mix(0.055, 0.25, q) * (0.75 + r() * 0.4)
        // Counted from the nearest, because the farthest can be hidden.
        stage.shared(stage.walksAt(18 - before - tree, marks = 10)) {
            paintSnowyPine(x, edge(x) + 4, h, ink = mix(0.75, 1.35, q), stage = stage)
        }
    }
}

private fun paintSnowyPine(x: Double, y: Double, h: Double, ink: Double, stage: EmakiStage) {
    val r = stage.r
    val box = EmakiCanvas.Box(x - h, y - h * 1.3, x + h, y + 8)
    stage.canvas.sketchPine(x, y, h, r, lean = (r() - 0.5) * 0.3)
    stage.canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.INDIGO, 0.4), ink, box)
    stage.brush.alpha = 0.9
    for (branch in 0 until 11) {
        val z = 0.36 + 0.62 * branch / 10
        val spread = h * 0.22 * (1.12 - z * 0.85)
        repeat(5) {
            val px = x + (r() * 2 - 1) * spread * 1.1
            val py = y - z * h - h * 0.018 + (r() - 0.5) * h * 0.02
            val rx = spread * (0.16 + r() * 0.2)
            val ry = h * 0.01 * (0.7 + r())
            stage.brush.ellipse(px, py, rx, ry, turn = (r() - 0.5) * 0.3)
        }
    }
    stage.canvas.wipe(white, 0.95, box)
}

/** The walk is a line of footprints, with the walker at its far end. */
private fun paintFootprints(walk: EmakiMonth.Walk, facing: Double, stage: EmakiStage) {
    val shape = EmakiRiverShape(
        startX = if (stage.isLeft) 0.4 else 0.6, endX = if (stage.isLeft) 0.56 else 0.44, sway = 0.2, power = 1.4,
    )
    val path = riverPoints(walk, far = EmakiCanvas.H * 0.6, near = EmakiCanvas.H * 0.985, shape = shape)
    var index = 8
    var side = 1
    stage.brush.alpha = 0.8
    while (index < min(158, path.size)) {
        val step = path[index]
        val scale = mix(0.18, 1.0, index / 160.0)
        if (index >= 14 && step.y <= EmakiCanvas.H * 0.955) {
            stage.brush.ellipse(step.x + side * 9 * scale, step.y, 8 * scale, 4.4 * scale)
        }
        index += max(2.0, 7 - index / 26.0).toInt()
        side = -side
    }
    stage.canvas.press(EmakiPigment.INDIGO.blended(EmakiPigment.SLATE, 0.5), 0.62)
    // A walk too short to draw leaves no footprints, only the walker.
    val here = path.getOrNull(13) ?: EmakiRiverPoint(shape.startX * EmakiCanvas.W, EmakiCanvas.H * 0.61, 0.0)
    stage.paintPilgrim(here.x, here.y + 2, height = 44.0, facing = facing)
}
