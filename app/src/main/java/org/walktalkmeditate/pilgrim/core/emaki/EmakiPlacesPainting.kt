// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * What the month earned, to be set down wherever a scene has room for it.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+Places.swift:5-144@6b112a5`.
 */
internal class EmakiMarks(walks: List<EmakiMonth.Walk>) {
    class Photo(val walk: EmakiMonth.Walk, val colors: List<List<Double>>)

    val hasRedTree = walks.any { it.mark == EmakiMark.TRANSFORMATIVE }
    val hasGold = walks.any { it.mark == EmakiMark.EXTRAORDINARY }
    val hasGrove = walks.any { it.mark == EmakiMark.PEACEFUL }
    val hasBlossom = walks.any { it.seekArrivals > 0 }
    val hasGate = walks.any { it.honorArrival }
    val hasRain = walks.any { it.condition == EmakiWeather.RAIN }
    val isOvercast = walks.any { it.condition == EmakiWeather.OVERCAST }
    val talkMinutes = walks.maxOfOrNull { it.talkMinutes } ?: 0.0
    val photos = walks.flatMap { walk -> walk.photos.filter { it.isNotEmpty() }.map { Photo(walk, it) } }
    val waypoints = walks.sumOf { it.waypoints }
    val nightWalks = walks.filter { it.sunElevation < -6 }
}

/** The places a scene offers, in fractions of the page. */
internal data class EmakiSpots(
    val gate: Place? = null,
    val grove: Place? = null,
    val red: Place? = null,
    val bloom: Place? = null,
    val stones: Place? = null,
    val flowers: Place? = null,
    val birds: Place? = null,
    val gold: Gold? = null,
) {
    data class Place(val x: Double, val y: Double, val size: Double, val tone: Double = 0.8)

    data class Gold(val y: Double, val side: Double)
}

/** A scene calls this at the moment in its painting when these belong. */
internal fun EmakiStage.place(spots: EmakiSpots) {
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    if (spots.gate != null && marks.hasGate) {
        val spot = spots.gate
        owned(month.walks.first { it.honorArrival }) { paintGate(spot.x * width, spot.y * height, spot.size, spot.tone) }
    }
    if (spots.grove != null && marks.hasGrove) {
        val spot = spots.grove
        owned(walkMarked(EmakiMark.PEACEFUL)) { paintGrove(spot.x * width, spot.y * height, spot.size) }
    }
    if (spots.red != null && marks.hasRedTree) {
        val spot = spots.red
        owned(walkMarked(EmakiMark.TRANSFORMATIVE)) {
            paintBlossom(spot.x * width, spot.y * height, spot.size * height, chance(3), EmakiPigment.LEAF_RED)
        }
    }
    if (spots.bloom != null && marks.hasBlossom) {
        val spot = spots.bloom
        owned(month.walks.first { it.seekArrivals > 0 }) {
            paintBlossom(spot.x * width, spot.y * height, spot.size * height, chance(4), EmakiPigment.BLOSSOM_PINK)
        }
    }
    if (spots.stones != null && marks.waypoints > 0) {
        val spot = spots.stones
        shared(month.walks.filter { it.waypoints > 0 }) {
            paintStones(marks.waypoints, spot.x * width, spot.y * height, spot.size)
        }
    }
    if (spots.flowers != null && marks.photos.isNotEmpty()) {
        paintBeds(spots.flowers.x * width, spots.flowers.y * height, spots.flowers.size)
    }
    if (spots.birds != null && marks.talkMinutes > 2) {
        val spot = spots.birds
        owned(month.walks.first { it.talkMinutes == marks.talkMinutes }) {
            if (marks.talkMinutes > 30) {
                paintMurmur(marks.talkMinutes, spot.x * width, spot.y * height, spot.size, chance(13))
            } else {
                paintBirds(marks.talkMinutes, spot.x * width, spot.y * height, spot.size, chance(13))
            }
        }
    }
    if (spots.gold != null && marks.hasGold) {
        owned(walkMarked(EmakiMark.EXTRAORDINARY)) { paintGold(spots.gold.y * height, spots.gold.side) }
    }
}

private fun EmakiStage.walkMarked(mark: EmakiMark) = month.walks.first { it.mark == mark }

/** Up to four photos, side by side. */
private fun EmakiStage.paintBeds(x: Double, y: Double, scale: Double) {
    val r = chance(17)
    val shown = min(4, marks.photos.size)
    val share = shown.toDouble()
    for (photo in marks.photos.take(shown).withIndex()) {
        val step = floor((photo.index + 0.5) / share * 160)
        val along = (step / 160 - 0.5) * 150 * scale * share / 2
        owned(photo.value.walk) { paintFlowers(photo.value.colors, EmakiPoint(x + along, y), scale, share, r) }
    }
}

private fun EmakiStage.paintGrove(x: Double, y: Double, scale: Double) {
    val s = scale
    val r = chance(11)
    for (index in 0 until 5) {
        val offset = index - 2.0
        val height = (105 - abs(offset) * 18 + r() * 20) * s
        val tilt = (r() - 0.5) * 0.3 + lean
        canvas.sketchPine(x + offset * 30 * s, y + index % 2 * 5 * s, height, r, tilt)
    }
    val box = EmakiCanvas.Box(x - 160 * s, y - 180 * s, x + 160 * s, y + 14 * s)
    canvas.press(ground.land, 1.2, box, grain = 0.35)
}

/** Far hills: at least [count], so the page has a horizon; more and taller for each released walk. */
internal fun EmakiStage.paintFarHills(count: Int, ridge: (index: Int, count: Int, rise: Double) -> EmakiRidge) {
    val released = month.released.size
    val shown = max(count, min(9, released))
    val rise = 1 + min(0.9, released * 0.06)
    apart(23) {
        for (index in 0 until shown) {
            val owners = if (released == 0) emptyList() else listOf(EmakiOwner.Released(index % released))
            claimed(owners) { canvas.paintRidge(ridge(index, shown, rise)) }
        }
    }
}

/** Weather that is not the scene's own subject stays in the distance. */
internal fun EmakiStage.paintAir(horizon: Double, marks: EmakiMarks = this.marks) {
    val r = chance(19)
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    if (marks.isOvercast) {
        paintHaze(seed = 2.0, y = horizon * height, r = r)
        paintHaze(seed = 5.0, y = horizon * height - 30, r = r)
    }
    if (marks.hasRain) {
        val side = if (isLeft) 0.74 else 0.26
        brush.isRound = true
        repeat(190) {
            val x = side * width + (r() + r() - 1) * width * 0.22
            val y = height * (horizon - 0.2) + r() * height * 0.14
            val length = 40 + r() * 70
            brush.alpha = 0.12 + r() * 0.25
            brush.lineWidth = 0.5 + r() * 0.7
            brush.stroke(EmakiPoint(x, y), EmakiPoint(x - length * 0.2, y + length))
        }
        canvas.press(EmakiPigment.SLATE, 0.8)
    }
    marks.nightWalks.take(6).forEachIndexed { index, walk ->
        val x = (index * 0.618 + 0.23) % 1
        val y = (horizon + 0.008 + r() * 0.012) * height
        owned(walk) { paintLantern(mix(0.06, 0.94, x) * width, y, radius = 7 + r() * 3) }
    }
}
