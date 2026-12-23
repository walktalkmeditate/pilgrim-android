// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * High range: many released walks, or a big climb. Mountains rise up the page.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Range.swift:5-103@6b112a5`.
 */
internal fun paintRange(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(horizon = 0.36, skyReach = 0.34, glowHeight = 0.22, moonY = 0.125, moonRadius = 0.062)
    val stage = EmakiStage(month, setting, isWanted)
    val facing = if (stage.isLeft) 1.0 else -1.0
    raiseMountains(stage)
    stage.paintAir(horizon = 0.4)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(0.02), 0.868, 58.0),
            grove = Place(stage.across(0.36), 0.8, 0.62),
            red = Place(stage.across(-0.38), 0.925, 0.105),
            bloom = Place(stage.across(0.36), 0.905, 0.085),
            birds = Place(stage.across(-0.22), 0.235, 0.15),
            gold = Gold(0.565, facing),
        ),
    )
    val home = stage.returningWalk
    val newest = month.walks.lastOrNull()
    if (home != null) {
        val y = EmakiCanvas.H * 0.945
        stage.owned(home) {
            stage.paintReturningLake(home, EmakiCanvas.W * (if (stage.isLeft) 0.58 else 0.42), y, EmakiCanvas.W * 0.5, tilt = 0.19)
        }
        stage.paintPilgrim(EmakiCanvas.W * (if (stage.isLeft) 0.2 else 0.8), y, height = 50.0, facing = facing)
    } else if (newest != null) {
        paintPath(newest, facing, stage)
    }
    return stage
}

/** The newest walk comes down out of the mountains as a stream. */
private fun paintPath(walk: EmakiMonth.Walk, facing: Double, stage: EmakiStage) {
    val shape = EmakiRiverShape(
        startX = stage.across(-0.14), endX = stage.across(0.12), sway = 0.16, power = 1.2, farWidth = 1.0, nearWidth = 48.0,
    )
    val stream = riverPoints(walk, far = EmakiCanvas.H * 0.885, near = EmakiCanvas.H * 1.02, shape = shape)
    stage.owned(walk) { stage.paintFlow(stream) }
    stage.place(EmakiSpots(stones = Place(stage.across(-0.19), 0.965, 0.8), flowers = Place(stage.across(0.2), 0.965, 0.9)))
    // A walk too short to draw leaves no stream to stand beside.
    val here = stream.getOrNull(70) ?: EmakiRiverPoint(stage.across(-0.1) * EmakiCanvas.W, EmakiCanvas.H * 0.93, 0.0)
    stage.paintPilgrim(here.x - facing * 70, here.y + 8, height = 46.0, facing = facing)
}

private class Climb(val owner: EmakiOwner, val height: Double, val profile: List<Double>?)

/** Tiers from far to near. The month's highest walks take the middle of each tier. */
private fun raiseMountains(stage: EmakiStage) {
    val month = stage.month
    val r = stage.r
    // Released walks have no climb left, so each stands for a modest hill.
    val climbs = month.walks.map { Climb(EmakiOwner.Walk(it.index), it.climb, it.profile) } +
        month.released.indices.map { Climb(EmakiOwner.Released(it), 60.0, null) }
    val highest = (climbs.maxOfOrNull { it.height } ?: 0.0).let { if (it == 0.0) 1.0 else it }
    val tiers = 5 + (r() * 3).toInt()
    val perTier = min(5, (climbs.size + tiers - 1) / tiers)
    val waiting = ArrayDeque(climbs.sortedBy { it.height })
    val summit = clamp((if (stage.isLeft) 0.7 else 0.3) + (r() - 0.5) * 0.34, 0.16, 0.84)
    val swing = 0.15 + r() * 0.17
    val tall = 0.85 + r() * 0.4
    val snow = if (month.walks.any { it.condition == EmakiWeather.SNOW }) 0.8 else 0.0
    for (tier in 0 until tiers) {
        val q = tier.toDouble() / (tiers - 1)
        val base = EmakiCanvas.H * mix(0.4, 0.87, q.pow(1.05))
        val step = if (tier == 0) 0.0 else (if (tier % 2 == 1) -1.0 else 0.75) * swing * (1 + r() * 0.7)
        val focus = clamp(summit + step * (if (summit > 0.5) 1 else -1), 0.12, 0.88)
        val main = waiting.removeLastOrNull() ?: climbs.getOrNull(if (climbs.isEmpty()) 0 else tier % climbs.size)
        for (place in 0 until perTier) {
            val seed = month.id + tier * 7.3 + place * 3.1
            val depth = mix(0.34, 0.98, q.pow(1.2))
            if (main == null || place != perTier - 1) {
                val small = waiting.removeFirstOrNull() ?: main
                val side = if (place % 2 == 1) 1 else -1
                val x = focus + side * (0.16 + 0.13 * place) + (r() - 0.5) * 0.08
                val height = mix(0.105, 0.085, q) * (0.7 + r() * 0.5)
                val ridge = EmakiRidge(
                    x = clamp(x, -0.05, 1.05) * EmakiCanvas.W, width = EmakiCanvas.W * mix(0.2, 0.3, q),
                    height = EmakiCanvas.H * height, base = base + 16, seed = seed, tone = depth * 0.8,
                    pigment = stage.ground.land, foot = stage.ground.foot, snow = snow, sharp = 1.1, mist = 1.05,
                )
                stage.claimed(listOfNotNull(small?.owner)) { stage.canvas.paintRidge(ridge) }
                continue
            }
            val share = 0.72 + 0.28 * main.height / highest
            val height = (if (tier == 0) tall else 1.0) * mix(0.225, 0.17, q) * share
            val ridge = EmakiRidge(
                x = focus * EmakiCanvas.W, width = EmakiCanvas.W * mix(0.3, 0.42, q), height = EmakiCanvas.H * height,
                base = base, seed = seed, tone = depth, pigment = stage.ground.land, foot = stage.ground.foot,
                snow = snow, sharp = 1.75, mist = 1.05, profile = main.profile?.let(::outline),
            )
            stage.claimed(listOf(main.owner)) { stage.canvas.paintRidge(ridge) }
        }
        if (tier < tiers - 1) stage.canvas.paintMist(base + 12, height = 22 + 14 * q, amount = 0.62, seed = tier * 3.0)
    }
}

/** The walk's own elevation, softened so a flat walk is still a hill. */
private fun outline(profile: List<Double>): (Double) -> Double = outline@{ along ->
    if (profile.size < 2) return@outline 1.0
    val place = along * (profile.size - 1)
    val index = max(0, min(profile.size - 2, place.toInt()))
    0.55 + 0.45 * mix(profile[index], profile[index + 1], place - index)
}
