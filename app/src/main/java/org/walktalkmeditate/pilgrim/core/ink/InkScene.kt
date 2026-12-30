// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMarks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRidge
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRiverPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSetting
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.middleLine
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintAir
import org.walktalkmeditate.pilgrim.core.emaki.paintFlow
import org.walktalkmeditate.pilgrim.core.emaki.paintLake
import org.walktalkmeditate.pilgrim.core.emaki.paintMoonIn
import org.walktalkmeditate.pilgrim.core.emaki.paintPilgrim
import org.walktalkmeditate.pilgrim.core.emaki.paintReturningLake
import org.walktalkmeditate.pilgrim.core.emaki.paintRidge
import org.walktalkmeditate.pilgrim.core.emaki.paintVeil
import org.walktalkmeditate.pilgrim.core.emaki.shore
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.veiled

/**
 * One walk with a painting of its own: its water as large as the page, at the
 * hour it was walked. Plain values, like a page.
 *
 * Ported from `Pilgrim/Models/Ink/InkScene.swift`.
 *
 * @property walk one that was too short to draw has an empty route, and shows the trail instead.
 */
internal data class InkScene(
    val paper: InkPaper,
    val dayOfYear: Double,
    val sunElevation: Double,
    val walk: EmakiMonth.Walk,
    val visits: Int,
    val trace: InkTrace?,
    val seed: Int,
) {
    val hasBirds: Boolean get() = walk.talkMinutes > 2
    val hasWater: Boolean get() = walk.route.isNotEmpty()

    /** Where the sky is dark, words over it are light on every paper. */
    val isDarkAbove: Boolean get() = paper != InkPaper.LIGHT || sunElevation < -3

    /** Where its water lies on the page. */
    val water: Water
        get() {
            if (!walk.isLoop) return Water(500.0, 1110.0, 800.0, 0.62)
            val across = walk.route.maxOf { it[0] } - walk.route.minOf { it[0] }
            val down = walk.route.maxOf { it[1] } - walk.route.minOf { it[1] }
            return Water(480.0, 1110.0, 660.0, clamp(if (across > 0) down / across * 0.7 else 0.45, 0.2, 0.6))
        }

    class Water(val x: Double, val y: Double, val width: Double, val tilt: Double)

    /** The way of a walk too short to draw, from far away to the walker. */
    val trail: List<EmakiRiverPoint>
        get() = List(91) { step ->
            val t = step / 90.0
            val near = t * t
            EmakiRiverPoint(
                470 + 330 * near + sin(t * 7 + seed % 7) * mix(20.0, 95.0, t) * (1 - near * 0.6), mix(845.0, 1400.0, near),
                halfWidth = mix(2.5, 20.0, near),
            )
        }

    /** The way that was walked as it lies on the page, on a picture of this width. */
    fun way(width: Double): List<EmakiPoint> {
        val scale = width / EmakiCanvas.W
        if (!hasWater) return trail.map { EmakiPoint(it.x * scale, it.y * scale) }
        val place = water
        val line = if (walk.isLoop) shore(walk.route, place.x, place.y, place.width, place.tilt)
        else middleLine(walk.route, place.x, place.y, place.width * 0.88, place.tilt)
        return line.map { EmakiPoint(it.x * scale, it.y * scale) }
    }

    companion object {
        /** Where the birds are, on a page 1000 wide. A touch anywhere in here is meant for them. */
        val BIRDS = EmakiCanvas.Box(170.0, 520.0, 550.0, 710.0)

        /** Null when the walk is not on this land, or was released. */
        fun of(id: String, roll: EmakiRoll, land: InkLand, paper: InkPaper): InkScene? {
            val index = roll.book.walks.indexOfFirst { it.id == id && !it.isReleased }
            val place = land.places.firstOrNull { it.walk.id == id }
            val moon = land.moons.firstOrNull { it.index == place?.moon }
            if (index < 0 || place == null || moon == null) return null
            val sun = roll.book.sun(index)
            return InkScene(
                paper, moon.dayOfYear, sun, roll.book.painted(place.walk, 0, sun) { null }, place.visits, place.trace, InkLand.seed(place.walk),
            )
        }
    }
}

private val BIRDS_X = (InkScene.BIRDS.x0 + InkScene.BIRDS.x1) / 2
private val BIRDS_Y = (InkScene.BIRDS.y0 + InkScene.BIRDS.y1) / 2

/**
 * Slow enough that callers must stay off the main thread. [isBare] leaves out
 * what the walk itself brought: its water, what it left and what was said.
 */
internal fun InkPainter.paint(scene: InkScene, isBare: Boolean = false, isWanted: () -> Boolean = { true }): Bitmap? {
    val month = BLANK.copy(id = scene.seed, dayOfYear = scene.dayOfYear, sunElevation = scene.sunElevation)
    // The words stand on the left.
    val stage = EmakiStage(month, EmakiSetting(horizon = 0.52, isLeft = false, moonX = 0.822, moonY = 0.15, moonRadius = 0.088), isWanted)
    val canvas = stage.canvas
    val isNight = scene.paper != InkPaper.LIGHT
    canvas.isWindow = true
    stage.paintHills(scene)
    stage.paintAir(0.5, EmakiMarks(listOf(scene.walk)))
    if (isNight) {
        // The moon is where a page of the land would have it, a little higher.
        val sky = InkPage.Sky(moon = 0, top = InkPage.HEIGHT + 25, dayOfYear = scene.dayOfYear, sunElevation = scene.sunElevation, isMoonLeft = false)
        canvas.dim(InkPage(0, scene.paper, listOf(sky), emptyList(), emptyList(), emptyList(), 0.0, 0.0, emptyList()))
    }
    stage.veiled(if (isNight) NIGHT_WATER else canvas.paper) {
        scene.trace?.takeIf { !isBare }?.let { trace ->
            val mark = InkPage.Mark(x = 868.0, base = 0.0, height = 205.0, trace = trace, dayOfYear = scene.dayOfYear, seed = scene.seed)
            stage.paint(mark, 985.0, if (isNight) land(scene.paper) else canvas.paper, isNight)
        }
        if (!isBare) stage.paintWater(scene, tone = if (isNight) 0.75 else 1.05)
        if (scene.hasBirds && !isBare) {
            if (isNight) stage.paintVeil(BIRDS_X, BIRDS_Y, radiusX = 190.0, radiusY = 80.0, amount = 0.35)
            stage.paintTalk(minOf(scene.walk.talkMinutes, 80.0), BIRDS_X, BIRDS_Y, flock = 0.45, few = 0.9, r = EmakiRandom(scene.seed))
        }
        stage.paintPilgrim(868.0, 1392.0, 150.0, facing = -1.0)
    }
    canvas.fadeOut(bare(scene.paper))
    return canvas.image()
}

private class Hill(val x: Double, val width: Double, val height: Double, val base: Double, val tone: Double, val sharp: Double)

private val HILLS = listOf(
    Hill(180.0, 340.0, 190.0, 800.0, 0.4, 1.3), Hill(850.0, 360.0, 240.0, 804.0, 0.44, 1.7), Hill(500.0, 420.0, 90.0, 850.0, 0.5, 0.5),
)

private fun EmakiStage.paintHills(scene: InkScene) {
    val snow = if (scene.dayOfYear > 335 || scene.dayOfYear < 60) 0.6 else 0.0
    val turn = (scene.seed % 89) * 1.7
    for (hill in HILLS) {
        canvas.paintRidge(
            EmakiRidge(
                x = hill.x, width = hill.width, height = hill.height, base = hill.base, seed = turn + hill.x * 0.031, tone = hill.tone,
                pigment = ground.land, foot = ground.foot, snow = if (hill.sharp > 1) snow else 0.0, sharp = hill.sharp,
            ),
        )
    }
}

private fun EmakiStage.paintWater(scene: InkScene, tone: Double) {
    val walk = scene.walk
    if (!scene.hasWater) {
        // Only the way they went.
        val before = ground
        ground = before.copy(water = EmakiPigment.OCHRE.blended(EmakiPigment.SLATE, 0.4))
        paintFlow(scene.trail, 0.8)
        ground = before
        return
    }
    val place = scene.water
    if (!walk.isLoop) {
        paintLake(walk, x = place.x, y = place.y, width = place.width, tilt = place.tilt, depth = if (scene.visits < 3) 0.55 else 0.85, tone = tone)
        return
    }
    val lake = if (scene.visits < 3) {
        paintLake(walk, x = place.x, y = place.y, width = place.width, tilt = place.tilt, depth = 0.55, tone = tone)
    } else {
        paintReturningLake(walk, x = place.x, y = place.y, width = place.width, tilt = place.tilt, visits = scene.visits, tone = tone)
    }
    if (walk.sitMinutes >= 5 && scene.visits < 108) paintMoonIn(lake, 660.0 / 760)
}

/** The page goes on below as bare paper, with words on it. */
private fun EmakiCanvas.fadeOut(paper: EmakiPigment) = rows(1330 until EmakiCanvas.HEIGHT) { row ->
    val y = row.toDouble()
    for (column in 0 until EmakiCanvas.WIDTH) {
        val ragged = (EmakiNoise.fractal(column * 0.004, y * 0.012, 3) - 0.5) * 90 * (1 - smoothstep(1440.0, 1490.0, y))
        lift(row * EmakiCanvas.WIDTH + column, smoothstep(1405.0, 1492.0, y + ragged), paper)
    }
}

/** The same colors as the paper behind the words. */
private fun bare(paper: InkPaper): EmakiPigment = when (paper) {
    InkPaper.LIGHT -> InkPainter.PAPER
    InkPaper.DARK -> EmakiPigment(0.18, 0.25, 0.31)
    InkPaper.CONSTELLATION -> EmakiPigment(0.12, 0.16, 0.3)
}
