// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Reeds in wind: windy walks. Tall reeds, all leaning one way.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Reeds.swift:5-109@6b112a5`.
 */
internal fun paintReeds(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(horizon = 0.64, glow = 1.2, skyReach = 0.58, glowHeight = 0.56, moonY = 0.27, moonRadius = 0.15)
    val stage = EmakiStage(month, setting, isWanted)
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    val facing = if (stage.isLeft) 1.0 else -1.0
    stage.paintFarHills(4) { index, count, rise ->
        EmakiRidge(
            x = width * (0.1 + 0.84 * index / (count - 1)), width = width * 0.3,
            height = height * mix(0.025, 0.055, stage.r()) * rise, base = height * 0.655,
            seed = index * 3.3 + 1, tone = 0.3, pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.5,
        )
    }
    stage.paintAir(horizon = 0.655)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(0.05), 0.715, 84.0),
            grove = Place(stage.across(0.33), 0.668, 0.8),
            red = Place(stage.across(0.37), 0.695, 0.125),
            bloom = Place(stage.across(0.2), 0.69, 0.1),
            birds = Place(stage.across(0.24), 0.36, 0.35),
            gold = Gold(0.585, -facing),
        ),
    )
    month.walks.firstOrNull()?.let { walk ->
        val shape = EmakiRiverShape(endX = if (stage.isLeft) 0.7 else 0.3, sway = 0.3, nearWidth = 70.0)
        val stream = riverPoints(walk, far = height * 0.67, near = height * 0.99, shape = shape)
        stage.owned(walk) { stage.paintFlow(stream, tone = 0.9) }
    }
    val speeds = month.walks.map { it.windSpeed }.sorted()
    val wind = clamp((speeds.getOrNull(speeds.size / 2) ?: 0.0) / 12, 0.3, 1.0)
    stage.shared(month.walks) { for (bed in reedBeds) paintReedBed(bed, wind, facing, stage) }
    stage.place(EmakiSpots(stones = Place(stage.across(0.25), 0.838, 0.9), flowers = Place(stage.across(0.39), 0.85, 1.1)))
    stage.paintPilgrim(width * (if (stage.isLeft) 0.84 else 0.16), height * 0.815, height = 66.0, facing = -facing)
    paintDrift(facing, stage)
    return stage
}

private class ReedBed(
    val layer: Int,
    val count: Int,
    val tufts: Int,
    val foot: Double,
    val tall: Double,
    val stem: Double,
    val tip: Double,
    val leaf: Double,
    val belly: Double,
    val tuft: Double,
    val ink: Double,
    val tuftInk: Double,
) {
    /** Nearer beds crowd toward one side, so the view stays open. */
    fun place(chance: Double, isLeft: Boolean): Double {
        if (layer == 0) return chance
        val crowded = chance.pow(1 + layer * 0.55) * (if (layer == 2) 0.92 else 1.0)
        // The nearest bed is mirrored twice and so always counts from its own edge.
        return if (layer == 2) crowded * 0.98 - 0.03 else if (isLeft) 1 - crowded else crowded
    }
}

private val reedBeds = listOf(
    ReedBed(
        layer = 0, count = 80, tufts = 16, foot = 0.8, tall = 0.2, stem = 1.6, tip = 0.6, leaf = 1.0, belly = 1.6, tuft = 0.7,
        ink = 0.42, tuftInk = 0.55,
    ),
    ReedBed(
        layer = 1, count = 46, tufts = 34, foot = 0.93, tall = 0.36, stem = 3.0, tip = 1.0, leaf = 2.0, belly = 4.0, tuft = 1.1,
        ink = 0.78, tuftInk = 0.95,
    ),
    ReedBed(
        layer = 2, count = 26, tufts = 80, foot = 1.04, tall = 0.62, stem = 5.6, tip = 1.6, leaf = 3.0, belly = 8.0, tuft = 2.0,
        ink = 1.25, tuftInk = 1.35,
    ),
)

private fun paintReedBed(bed: ReedBed, wind: Double, facing: Double, stage: EmakiStage) {
    val r = stage.r
    val isLeft = stage.isLeft
    val y = EmakiCanvas.H * bed.foot
    stage.brush.alpha = 1.0
    val heads = List(bed.count) {
        val u = bed.place(r(), isLeft)
        val open = if (isLeft) clamp(u) else 1 - clamp(u)
        val h = EmakiCanvas.H * bed.tall * (0.55 + r() * 0.55) * (if (bed.layer == 2) mix(1.0, 0.5, open) else 1.0)
        val x = u * EmakiCanvas.W
        val bend = h * mix(0.22, 0.62, wind) * (0.75 + r() * 0.5) * facing
        val tip = EmakiPoint(x + bend, y - h)
        val stem = curve(EmakiPoint(x, y), EmakiPoint(x + bend * 0.12, y - h * 0.62), tip, steps = 16)
        stage.taper(stem, from = bed.stem, to = bed.tip)
        repeat(2 + (r() * 3).toInt()) {
            val a = stem[3 + (r() * 9).toInt()]
            val length = h * (0.2 + r() * 0.2)
            val end = EmakiPoint(a.x + facing * length * (1 + wind * 0.2), a.y + length * (0.02 + r() * 0.22))
            val leaf = curve(a, EmakiPoint(a.x + facing * length * 0.45, a.y - length * 0.42), end)
            stage.taper(leaf, from = bed.leaf, to = 0.3, belly = bed.belly)
        }
        tip to h
    }
    stage.canvas.press(if (bed.layer == 0) stage.ground.foot else stage.ground.leaf.blended(stage.ground.land, 0.4), bed.ink)
    for ((tip, height) in heads) sketchTuft(bed, tip, length = height * 0.19, facing = facing, stage = stage)
    stage.canvas.press(EmakiPigment.RUST.blended(EmakiPigment.OCHRE, 0.35), bed.tuftInk)
}

private fun sketchTuft(bed: ReedBed, tip: EmakiPoint, length: Double, facing: Double, stage: EmakiStage) {
    val r = stage.r
    repeat(bed.tufts) {
        val q = r()
        val x = tip.x + facing * length * q * 0.75 - facing * length * 0.25
        val y = tip.y - length * 0.12 * sin(q * 3) + q * q * length * 0.3
        val hair = length * (0.18 + r() * 0.24)
        stage.brush.alpha = 0.3 + r() * 0.4
        val end = EmakiPoint(x + facing * hair, y + hair * (0.1 + r() * 0.45))
        val line = curve(EmakiPoint(x, y), EmakiPoint(x + facing * hair * 0.6, y - hair * 0.1), end, steps = 4)
        stage.taper(line, from = bed.tuft, to = 0.3)
    }
}

/** Seeds carried off on the wind. */
private fun paintDrift(facing: Double, stage: EmakiStage) {
    val r = stage.r
    stage.brush.alpha = 0.5
    repeat(90) {
        val x = r() * EmakiCanvas.W
        val y = EmakiCanvas.H * (0.3 + r() * 0.42)
        val length = 5 + r() * 12
        stage.taper(listOf(EmakiPoint(x, y), EmakiPoint(x + facing * length, y - length * 0.25)), from = 1.4, to = 0.4)
    }
    stage.canvas.press(EmakiPigment.RUST, 0.7)
}
