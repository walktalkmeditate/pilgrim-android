// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Flower meadow: many photos. Wildflowers close to the eye, in the photos' own colors.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Meadow.swift:5-169@6b112a5`.
 */
internal fun paintMeadow(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val stage = EmakiStage(month, EmakiSetting(horizon = 0.33, skyReach = 0.33, moonY = 0.125, moonRadius = 0.064), isWanted)
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    val facing = if (stage.isLeft) 1.0 else -1.0
    stage.paintFarHills(5) { index, count, rise ->
        EmakiRidge(
            x = width * (0.05 + 0.96 * index / (count - 1)), width = width * 0.28,
            height = height * mix(0.03, 0.07, stage.r()) * rise, base = height * 0.345, seed = index * 3.7,
            tone = 0.36, pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.6,
        )
    }
    stage.wash(stage.ground.leaf) { x, y ->
        if (y < height * 0.35) return@wash 0.0
        val nearness = 0.1 + 0.3 * smoothstep(0.35, 1.0, y / height)
        smoothstep(height * 0.35, height * 0.42, y) * nearness * (0.6 + 0.8 * EmakiNoise.fractal(x * 0.005, y * 0.012))
    }
    val path = month.walks.lastOrNull()?.let { walk ->
        val shape = EmakiRiverShape(
            startX = if (stage.isLeft) 0.6 else 0.4, endX = if (stage.isLeft) 0.32 else 0.68, sway = 0.18, nearWidth = 34.0,
        )
        val stream = riverPoints(walk, far = height * 0.355, near = height * 0.72, shape = shape)
        stage.owned(walk) { stage.paintFlow(stream) }
        stream
    }.orEmpty()
    stage.paintAir(horizon = 0.345)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(0.33), 0.408, 66.0),
            grove = Place(stage.across(0.38), 0.385, 0.55),
            red = Place(stage.across(-0.36), 0.425, 0.095),
            bloom = Place(stage.across(-0.2), 0.412, 0.075),
            stones = Place(stage.across(0.26), 0.44, 0.7),
            birds = Place(stage.across(-0.05), 0.225, 0.16),
            gold = Gold(0.278, -facing),
        ),
    )
    stage.paintPilgrim(crossing(path, height * 0.445).x + facing * 62, height * 0.447, height = 46.0, facing = -facing)
    val blooms = stage.marks.photos.map { Bloom(it.walk, it.colors) }
    for (bed in flowerBeds) plant(bed, blooms, stage)
    return stage
}

private class Bloom(val walk: EmakiMonth.Walk, photo: List<List<Double>>) {
    private val main = photo[0]
    private val accent = photo.getOrElse(1) { main }
    val petal = EmakiInk.matching(main).blended(EmakiPigment.SLATE, 0.16)
    val heart = EmakiInk.matching(accent)
    val isPale = main.sum() > 600

    /** Made from the colors alone, so a photo keeps its flowers when others come or go. */
    val key = (main + accent).fold(0) { sum, value -> (sum * 31 + value.roundToInt()) % 1_000_003 }
    val kind: Int
    private val driftX: Double
    private val driftY: Double

    init {
        val r = EmakiRandom(key)
        kind = (r() * 3).toInt()
        driftX = r() * 200
        driftY = r() * 200
    }

    /** How strongly it grows here. Neighbors come out alike, so the meadow grows in drifts and not in confetti. */
    fun strength(x: Double, y: Double, layer: Int) = EmakiNoise(x * 0.006 + layer * 3 + driftX, y * 0.004 + driftY)
}

private class FlowerBed(val layer: Int, val count: Int, val top: Double, val bottom: Double) {
    val nearness = layer / 4.0
}

private val flowerBeds = listOf(
    FlowerBed(0, 260, 0.4, 0.5), FlowerBed(1, 170, 0.5, 0.64), FlowerBed(2, 90, 0.62, 0.82), FlowerBed(3, 40, 0.8, 1.0),
    FlowerBed(4, 17, 1.0, 1.16),
)

private class Flower(val x: Double, val y: Double, val radius: Double, val turn: Double, val bloom: Int)

private fun plant(bed: FlowerBed, blooms: List<Bloom>, stage: EmakiStage) {
    val flowers = sketchStems(bed, blooms, stage)
    sketchGrass(bed, stage)
    stage.shared(stage.month.walks) { stage.canvas.press(stage.ground.leaf, mix(0.55, 1.05, bed.nearness)) }
    blooms.forEachIndexed { index, bloom ->
        val mine = flowers.filter { it.bloom == index }
        if (mine.isEmpty()) return@forEachIndexed
        stage.owned(bloom.walk) {
            stage.apart(bloom.key + bed.layer) { paintFlowers(mine, bloom, seeds = if (bed.layer > 2) 14 else 2, stage = stage) }
        }
    }
}

private fun sketchStems(bed: FlowerBed, blooms: List<Bloom>, stage: EmakiStage): List<Flower> {
    val r = stage.r
    val q = bed.nearness
    stage.brush.alpha = 0.9
    return List(bed.count) {
        val x = r() * EmakiCanvas.W
        val y = EmakiCanvas.H * mix(bed.top, bed.bottom, r())
        val h = EmakiCanvas.H * mix(0.012, 0.34, q.pow(1.5)) * (0.65 + r() * 0.6)
        val bend = (r() - 0.5) * h * 0.28
        val radius = mix(3.0, 52.0, q.pow(1.6)) * (0.65 + r() * 0.6)
        val stem = curve(EmakiPoint(x, y), EmakiPoint(x - bend * 0.3, y - h * 0.6), EmakiPoint(x + bend, y - h))
        stage.taper(stem, from = mix(0.6, 4.0, q), to = mix(0.4, 2.0, q))
        if (bed.layer > 1) repeat(2) {
            val from = y - h * (0.2 + r() * 0.4)
            val side = if (r() < 0.5) -1 else 1
            val length = h * 0.26
            val leaf = curve(
                EmakiPoint(x, from), EmakiPoint(x + side * length * 0.4, from - length * 0.7),
                EmakiPoint(x + side * length * 0.8, from - length * 0.6),
            )
            stage.taper(leaf, from = 1.0, to = 0.4, belly = mix(2.0, 11.0, q))
        }
        val strongest = blooms.indices.maxByOrNull { blooms[it].strength(x, y, bed.layer) } ?: 0
        Flower(x + bend, y - h, radius, turn = r() * 6, bloom = strongest)
    }
}

private fun sketchGrass(bed: FlowerBed, stage: EmakiStage) {
    val r = stage.r
    val q = bed.nearness
    stage.brush.alpha = 0.55
    repeat(ceil(bed.count * 2.2).toInt()) {
        val x = r() * EmakiCanvas.W
        val y = EmakiCanvas.H * mix(bed.top, bed.bottom, r())
        val h = EmakiCanvas.H * mix(0.012, 0.2, q.pow(1.4)) * (0.5 + r() * 0.7)
        val blade = curve(EmakiPoint(x, y), EmakiPoint(x, y - h * 0.6), EmakiPoint(x + (r() - 0.5) * h * 0.6, y - h))
        stage.taper(blade, from = mix(0.7, 4.0, q), to = 0.3)
    }
}

private fun paintFlowers(flowers: List<Flower>, bloom: Bloom, seeds: Int, stage: EmakiStage) {
    val r = stage.r
    val brush = stage.brush
    brush.alpha = 1.0
    for (flower in flowers) sketchPetals(flower, bloom.kind, stage)
    stage.canvas.wipe(stage.canvas.paper, 0.9)
    for (flower in flowers) {
        brush.alpha = 0.34
        sketchPetals(flower, bloom.kind, stage, scale = 1.02)
        brush.alpha = 0.26
        sketchPetals(flower, bloom.kind, stage, scale = 0.72, turn = 0.3)
    }
    stage.canvas.press(bloom.petal, if (bloom.isPale) 0.55 else 0.95, grain = 0.3)
    brush.alpha = 0.9
    for (flower in flowers) repeat(seeds) {
        val x = flower.x + (r() + r() - 1) * flower.radius * 0.24
        val y = flower.y + (r() + r() - 1) * flower.radius * 0.18
        val radius = max(0.7, flower.radius * 0.055)
        brush.ellipse(x, y, radius, radius)
    }
    stage.canvas.press(bloom.heart, 1.5, grain = 0.2)
}

private val petalCounts = intArrayOf(5, 13, 6)

private fun sketchPetals(flower: Flower, kind: Int, stage: EmakiStage, scale: Double = 1.0, turn: Double = 0.0) {
    // Seeded by the flower's place, so every pass over it lands on the same petals.
    val r = EmakiRandom((flower.x * 131 + flower.y * 17).toInt())
    val radius = flower.radius * scale
    val isDaisy = kind == 1
    val count = petalCounts[kind]
    val flat = 0.55 + 0.35 * r()
    val reach = radius * (if (isDaisy) 0.62 else 0.48)
    for (index in 0 until count) {
        val a = flower.turn + turn + index * 6.283 / count + (r() - 0.5) * 0.2
        stage.brush.ellipse(
            flower.x + cos(a) * reach, flower.y + sin(a) * reach * flat, radius * (if (isDaisy) 0.42 else 0.5),
            radius * (if (isDaisy) 0.13 else 0.36), turn = atan2(sin(a) * flat, cos(a)),
        )
    }
}
