// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Avenue of gates: Honor walks and pilgrimage stages. A gate for each walk, receding into cedars.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Gates.swift:5-158@6b112a5`.
 */
internal fun paintGates(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(
        horizon = 0.47, skyDensity = 0.7, skyReach = 0.5, moonX = 0.5, moonY = 0.19, moonRadius = 0.072,
    )
    val stage = EmakiStage(month, setting, isWanted)
    val count = month.walks.size.coerceIn(3, 12)
    val depth = month.seatCount.coerceIn(3, 12)
    val facing = if (stage.isLeft) 1.0 else -1.0
    val avenue = Avenue(facing)
    if (month.released.isNotEmpty()) stage.paintReleasedRange(0.495)
    stage.paintAir(horizon = 0.49)
    // The avenue is made of gates, so an Honor arrival is not marked again.
    stage.place(EmakiSpots(birds = Place(0.5, 0.315, 0.1), gold = Gold(0.445, facing)))
    for (index in count - 1 downTo 0) {
        val q = 1 - index.toDouble() / depth
        val here = avenue.at(index.toDouble())
        // The farthest gates are hidden, so the nearest eight are enough to go around.
        stage.shared(stage.walksAt(index, marks = min(count, 8))) {
            stage.apart(100 + index) {
                paintCedars(avenue.at(index + 0.35), q, stage)
                paintPaving(avenue, index, stage)
            }
            stage.paintGate(here.x, here.y, height = EmakiCanvas.H * 0.485 * here.scale, tone = mix(0.5, 0.92, q))
        }
        if (index > 0) {
            stage.canvas.paintMist(here.y - 10, height = EmakiCanvas.H * 0.055 * here.scale + 12, amount = 0.4, seed = index * 3.0)
        }
        if (index == 1) paintWalker(avenue, stage)
    }
    return stage
}

private class AvenueStep(val x: Double, val y: Double, val scale: Double)

private class Avenue(val facing: Double) {
    fun at(distance: Double): AvenueStep {
        val scale = 1 / (1 + distance * 0.62)
        val x = EmakiCanvas.W * (0.5 + facing * 0.045 * sin(distance * 0.55))
        return AvenueStep(x, EmakiCanvas.H * 0.5 + EmakiCanvas.H * 0.43 / (1 + distance * 0.62), scale)
    }
}

private fun paintWalker(avenue: Avenue, stage: EmakiStage) {
    val here = avenue.at(0.45)
    stage.place(
        EmakiSpots(
            red = Place(stage.across(0.33), 0.955, 0.15), bloom = Place(stage.across(-0.33), 0.955, 0.15),
            stones = Place(stage.across(0.2), 0.935, 0.95), flowers = Place(stage.across(-0.21), 0.955, 1.1),
        ),
    )
    stage.paintPilgrim(here.x + avenue.facing * 34, here.y, height = 92.0, facing = -avenue.facing)
}

private fun paintPaving(avenue: Avenue, index: Int, stage: EmakiStage) {
    val r = stage.r
    val brush = stage.brush
    val half = EmakiCanvas.W * 0.19
    val far = avenue.at(index.toDouble())
    val near = avenue.at(max(-0.6, index - 1.0))
    brush.alpha = 1.0
    brush.polygon(
        listOf(
            EmakiPoint(far.x - far.scale * half, far.y), EmakiPoint(far.x + far.scale * half, far.y),
            EmakiPoint(near.x + near.scale * half, near.y), EmakiPoint(near.x - near.scale * half, near.y),
        ),
    )
    brush.fill()
    stage.canvas.wipe(stage.canvas.paper, 0.75)
    for (step in 0 until 5) {
        val e = avenue.at(index - step / 5.0)
        val reach = e.scale * EmakiCanvas.W * 0.185
        brush.alpha = 0.35 + r() * 0.3
        val left = EmakiPoint(e.x - reach, e.y + r() * 3)
        val middle = EmakiPoint(e.x + r() * 20, e.y + 2)
        val right = EmakiPoint(e.x + reach, e.y + r() * 3)
        stage.taper(listOf(left, middle, right), from = 2.6 * e.scale + 0.5, to = 1.4 * e.scale + 0.3)
    }
    stage.canvas.press(EmakiPigment.SUMI, 0.75)
}

private class Cedar(val x: Double, val y: Double, val height: Double, val girth: Double, val ink: Double)

private val cedarRows = doubleArrayOf(1.02, 1.55)

private fun paintCedars(place: AvenueStep, nearness: Double, stage: EmakiStage) {
    val r = stage.r
    for (side in -1..1 step 2) for (row in cedarRows) {
        val x = place.x + side * place.scale * EmakiCanvas.W * row * 0.5
        if (x < -160 || x > EmakiCanvas.W + 160) continue
        val at = x + (r() - 0.5) * 40 * place.scale
        val height = EmakiCanvas.H * 1.1 * place.scale * (0.85 + r() * 0.3)
        val cedar = Cedar(at, place.y + 4, height, girth = 86 * place.scale, ink = mix(0.4, 1.05, nearness))
        val box = EmakiCanvas.Box(at - height * 0.5, 0.0, at + height * 0.5, cedar.y + cedar.girth)
        paintCedarTrunk(cedar, box, stage)
        paintCedarCrown(cedar, box, stage)
    }
}

private fun paintCedarTrunk(cedar: Cedar, box: EmakiCanvas.Box, stage: EmakiStage) {
    val r = stage.r
    val x = cedar.x
    val y = cedar.y
    val h = cedar.height
    val girth = cedar.girth
    fun trunk() {
        val line = listOf(EmakiPoint(x, y), EmakiPoint(x + girth * 0.05, y - h * 0.5), EmakiPoint(x, y - h * 0.9))
        stage.taper(line, from = girth * 0.72, to = 1.0)
        for (side in -2..2) {
            val root = curve(
                EmakiPoint(x + side * girth * 0.11, y - girth * 0.3), EmakiPoint(x + side * girth * 0.24, y),
                EmakiPoint(x + side * girth * 0.46, y + girth * 0.12),
            )
            stage.taper(root, from = girth * 0.18, to = 1.0)
        }
    }
    stage.brush.alpha = 1.0
    trunk()
    stage.canvas.wipe(stage.canvas.paper, 0.8, box)
    stage.brush.alpha = 0.8
    trunk()
    stage.brush.alpha = 1.0
    for (index in 0 until 9) {
        val offset = (index / 8.0 - 0.5) * girth * 0.6
        val low = EmakiPoint(x + offset, y - r() * girth)
        val high = EmakiPoint(x + offset * 0.8 + r() * 3, y - h * 0.4)
        stage.taper(listOf(low, high), from = 0.8 + girth * 0.025, to = 0.5)
    }
    stage.canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.42), cedar.ink * 0.85, box, grain = 0.25)
}

private const val CEDAR_TIERS = 15

private fun paintCedarCrown(cedar: Cedar, box: EmakiCanvas.Box, stage: EmakiStage) {
    val brush = stage.brush
    val r = stage.r
    val x = cedar.x
    val h = cedar.height
    fun edge(side: Int) = (0..CEDAR_TIERS).flatMap { tier ->
        val c = tier.toDouble() / CEDAR_TIERS
        val y = cedar.y - h * (1 - c * 0.7)
        val shape = c.pow(0.72) * (0.82 + r() * 0.36)
        val spread = h * 0.155 * shape * (1 - 0.82 * smoothstep(0.8, 1.0, c))
        listOf(EmakiPoint(x + side * spread, y + h * 0.03), EmakiPoint(x + side * spread * 0.62, y + h * 0.034))
    }
    val left = edge(-1)
    val right = edge(1)
    val crown = listOf(EmakiPoint(x, cedar.y - h * 1.01)) + left + right.asReversed()
    brush.alpha = 1.0
    brush.polygon(crown)
    brush.fill()
    stage.canvas.wipe(stage.canvas.paper, 0.85, box)
    brush.alpha = 0.62
    brush.polygon(crown)
    brush.fill()
    stage.canvas.press(EmakiPigment.MATSU.blended(EmakiPigment.SUMI, 0.3), cedar.ink * 0.85, box, grain = 0.45)
    sketchCedarNeedles(cedar, CEDAR_TIERS * 2, stage)
    stage.canvas.press(EmakiPigment.MATSU.blended(EmakiPigment.SUMI, 0.42), cedar.ink, box, grain = 0.35)
}

private fun sketchCedarNeedles(cedar: Cedar, rows: Int, stage: EmakiStage) {
    val r = stage.r
    val h = cedar.height
    for (row in 0 until rows) {
        val z = 1 - (row + r()) / rows * 0.7
        val y = cedar.y - h * z
        if (y < -40) continue
        val u = (1 - z) / 0.7
        val spread = h * 0.165 * u.pow(0.72) * (1 - 0.7 * smoothstep(0.82, 1.0, u))
        repeat(13) {
            val o = r() * 2 - 1
            val x = cedar.x + o * spread
            val length = h * (0.016 + r() * 0.026)
            val droop = y + abs(o) * spread * 0.22
            stage.brush.alpha = 0.35 + r() * 0.5
            val needle = curve(
                EmakiPoint(x - o * length, droop), EmakiPoint(x, droop + length * 0.15),
                EmakiPoint(x + o * length, droop + length * 0.75), steps = 3,
            )
            stage.taper(needle, from = max(0.8, h * 0.0052), to = 0.5)
        }
    }
}
