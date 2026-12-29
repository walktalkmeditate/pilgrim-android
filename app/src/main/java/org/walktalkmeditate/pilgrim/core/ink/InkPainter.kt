// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.floor
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRidge
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRiverPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSetting
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.paintBirds
import org.walktalkmeditate.pilgrim.core.emaki.paintDot
import org.walktalkmeditate.pilgrim.core.emaki.paintFlow
import org.walktalkmeditate.pilgrim.core.emaki.paintLake
import org.walktalkmeditate.pilgrim.core.emaki.paintMoonIn
import org.walktalkmeditate.pilgrim.core.emaki.paintMurmur
import org.walktalkmeditate.pilgrim.core.emaki.paintReturningLake
import org.walktalkmeditate.pilgrim.core.emaki.paintRidge
import org.walktalkmeditate.pilgrim.core.emaki.paintVeil
import org.walktalkmeditate.pilgrim.core.emaki.veiled

/**
 * Paints one page of the Journal with Emaki's brush. Slow enough that callers
 * must stay off the main thread.
 *
 * Ported from `Pilgrim/Models/Ink/InkPainter.swift`.
 */
internal object InkPainter {
    /** Raise this with any change that alters a page. */
    const val BRUSH = 1

    val PAPER = EmakiPigment(0.953, 0.943, 0.913)

    /** Water at night holds more light than the land around it. */
    val NIGHT_WATER = EmakiPigment(0.52, 0.6, 0.7)
    private val NIGHT_TRAIL = EmakiPigment(0.52, 0.52, 0.48)

    /** Bare paper with a brush. */
    fun stage(isWanted: () -> Boolean = { true }) = EmakiStage(BLANK, EmakiSetting(horizon = 0.3, isBare = true), isWanted)

    fun paint(page: InkPage, isWanted: () -> Boolean = { true }): Bitmap? {
        val stage = stage(isWanted)
        val canvas = stage.canvas
        canvas.paper = PAPER
        canvas.damp = 1.0
        canvas.isWindow = true
        canvas.top = -page.top
        canvas.fill(PAPER)
        for (sky in page.skies) canvas.paintSky(sky, page)
        for (hill in page.hills) {
            val ground = EmakiGround.on(hill.dayOfYear)
            canvas.paintRidge(
                EmakiRidge(
                    x = hill.x, width = hill.width, height = hill.height, base = page.top - hill.base, seed = hill.seed, tone = hill.tone,
                    pigment = ground.land, foot = ground.foot, snow = hill.snow, sharp = hill.sharp, mist = hill.mist,
                ),
            )
        }
        val isNight = page.paper != InkPaper.LIGHT
        if (isNight) {
            // Moonlight finds the trail before the land.
            canvas.dim(page)
            stage.veiled(NIGHT_TRAIL) { stage.paintTrail(page, tone = 0.45) }
        } else {
            stage.paintTrail(page, tone = 0.8)
        }
        val dot = if (isNight) EmakiPigment(0.95, 0.91, 0.82) else EmakiPigment(0.16, 0.15, 0.15)
        for (up in page.dots) canvas.paintDot(page.trail(up), page.top - up, radius = 6.5, amount = 0.95, color = dot)
        for (mark in page.marks) {
            stage.ground = EmakiGround.on(mark.dayOfYear)
            stage.veiled(if (isNight) NIGHT_WATER else PAPER) { stage.paint(mark, page.top - mark.base, land(page.paper), isNight) }
        }
        for (water in page.waters) {
            stage.ground = EmakiGround.on(water.dayOfYear)
            if (isNight) stage.veiled(NIGHT_WATER) { stage.paint(water, page, tone = 0.7) } else stage.paint(water, page, tone = 1.1)
        }
        for (birds in page.birds) {
            val y = page.top - birds.up
            if (isNight) stage.veiled(NIGHT_WATER) { stage.paintVeil(birds.x, y, radiusX = 110.0, radiusY = 44.0, amount = 0.4) }
            stage.paintTalk(birds.minutes, birds.x, y, flock = 0.0, few = 0.2, r = EmakiRandom(birds.seed))
        }
        return canvas.image()
    }

    private fun EmakiStage.paint(water: InkPage.Water, page: InkPage, tone: Double) {
        val xs = water.walk.route.map { it[0] }
        val ys = water.walk.route.map { it[1] }
        val across = (xs.maxOrNull() ?: 0.0) - (xs.minOrNull() ?: 0.0)
        val down = (ys.maxOrNull() ?: 0.0) - (ys.minOrNull() ?: 0.0)
        // A loop keeps the proportions it was walked in, a little flattened, as land is from a hill.
        val tilt = if (water.walk.isLoop) clamp(if (across > 0) down / across * 0.8 else 0.5, 0.2, 0.75) else 0.8
        val y = page.top - water.up
        if (!water.walk.isLoop) {
            paintLake(water.walk, x = water.x, y = y, width = water.width, tilt = tilt, depth = if (water.visits < 3) 0.5 else 0.8, tone = tone)
            return
        }
        // A third visit deepens it, and from the seventh on it begins to grow.
        val lake = if (water.visits < 3) {
            paintLake(water.walk, x = water.x, y = y, width = water.width, tilt = tilt, depth = 0.5, tone = tone)
        } else {
            paintReturningLake(water.walk, x = water.x, y = y, width = water.width, tilt = tilt, visits = water.visits, tone = tone)
        }
        if (water.isMirror && water.visits < 108) paintMoonIn(lake, water.width / 760 * 1.25)
    }

    /** Past half an hour the few birds are a whole flock. */
    fun EmakiStage.paintTalk(minutes: Double, x: Double, y: Double, flock: Double, few: Double, r: EmakiRandom) =
        if (minutes > 30) paintMurmur(minutes, x, y, flock, r) else paintBirds(minutes, x, y, few, r)

    /** What the land looks like with nothing on it. */
    fun land(paper: InkPaper): EmakiPigment = when (paper) {
        InkPaper.LIGHT -> PAPER
        InkPaper.DARK -> EmakiPigment(0.2, 0.265, 0.33)
        InkPaper.CONSTELLATION -> EmakiPigment(0.135, 0.17, 0.31)
    }

    private fun EmakiStage.paintTrail(page: InkPage, tone: Double) {
        if (page.trailTo <= page.trailFrom) return
        val before = ground
        ground = before.copy(water = EmakiPigment.OCHRE.blended(EmakiPigment.SLATE, 0.4), land = EmakiGround.on(300.0).land)
        // The same steps on every page, or the line would bend differently on the two sides of an edge.
        val steps = (ceil(page.trailFrom / 9).toInt()..floor(page.trailTo / 9).toInt()).reversed().map { step ->
            val up = step * 9.0
            EmakiRiverPoint(page.trail(up), page.top - up, halfWidth = 8.5 * (0.7 + 0.7 * EmakiNoise(up * 0.012, 4.0)))
        }
        paintFlow(steps, tone)
        ground = before
    }

    /** The stage wants a month, but everything that would come from it is in the page already. */
    val BLANK = EmakiMonth(
        id = 0, dayOfYear = 1.0, sunElevation = 12.0, temperature = 15.0, humidity = 60.0, visits = 0, returningWalk = null, rule = null,
        visitor = null, meteors = false, supermoon = false, winterSolstice = false, walks = emptyList(), released = emptyList(),
    )
}
