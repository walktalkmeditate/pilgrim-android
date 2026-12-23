// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * Lake country: every place walked holds water, with an island of pines.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Lakes.swift:5-137@6b112a5`.
 */
internal fun paintLakes(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val stage = EmakiStage(month, EmakiSetting(horizon = 0.3, skyReach = 0.3, moonY = 0.105, moonRadius = 0.06), isWanted)
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    val facing = if (stage.isLeft) 1.0 else -1.0
    stage.paintFarHills(5) { index, count, rise ->
        val along = index.toDouble() / (count - 1)
        EmakiRidge(
            x = width * (0.08 + 0.88 * along + stage.r() * 0.08), width = width * 0.26,
            height = height * mix(0.035, 0.085, stage.r()) * rise, base = height * (0.315 + 0.032 * along),
            seed = month.id + index * 4.4, tone = 0.34 + 0.2 * along,
            pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.7,
        )
    }
    val sat = month.walks.sumOf { it.sitMinutes }
    if (sat > 8) stage.paintMirror(top = height * 0.352, stillness = clamp(sat / 60) * 0.4, pigment = stage.ground.water)
    stage.paintAir(horizon = 0.33)
    stage.place(EmakiSpots(birds = Place(stage.across(-0.2), 0.205, 0.18), gold = Gold(0.262, facing)))
    val phase = stage.r()
    val waters = waters(month)
    val count = max(month.places ?: 0, waters.size)
    stage.place(shoreSpots(waters, stage))

    var stand = Stand(width / 2, height * 0.9, facing)
    for (water in waters) {
        stand = stage.apart(100 + water.number) { stage.shared(water.walks) { paintWalkedLake(water, count, phase, stage) } }
    }
    val x = clamp(stand.x, 60.0, width - 60)
    stage.place(
        EmakiSpots(
            stones = Place(clamp(x / width + stand.side * 0.1, 0.1, 0.9), stand.y / height + 0.022, 0.8),
            flowers = Place(clamp(x / width + stand.side * 0.02, 0.1, 0.9), stand.y / height + 0.035, 1.0),
        ),
    )
    stage.paintPilgrim(x, stand.y, height = 58.0, facing = stand.side)
    return stage
}

/** Where someone would stand on a shore. */
private class Stand(val x: Double, val y: Double, val side: Double)

/**
 * @property lake the newest walk here, as long as the longest.
 * @property number counted from the farthest lake.
 * @property earned what stands on its island, or null for a few pines.
 */
private class Water(val lake: EmakiMonth.Walk, val walks: List<EmakiMonth.Walk>, val number: Int, val earned: Earned?)

private enum class Earned(val isEarned: (EmakiMonth.Walk) -> Boolean) {
    RED_TREE({ it.mark == EmakiMark.TRANSFORMATIVE }),
    BLOSSOM({ it.seekArrivals > 0 }),
    GATE({ it.honorArrival }),
    GROVE({ it.mark == EmakiMark.PEACEFUL }),
}

/** One lake for each place, in the order of its newest walk. */
private fun waters(month: EmakiMonth): List<Water> {
    val lakes = month.walks.mapNotNull { newest ->
        if (newest.place == null) return@mapNotNull newest to listOf(newest)
        val together = month.walks.filter { it.place == newest.place }
        if (together.last().index != newest.index) return@mapNotNull null
        newest.copy(km = together.maxOf { it.km }) to together
    }
    return lakes.mapIndexed { index, (lake, walks) ->
        // Lotus leaves need the room an island would take.
        val isOpen = month.returningWalk == lake.index && EmakiLakeStage.of(month.visits) >= EmakiLakeStage.LOTUS
        Water(
            lake, walks, number = if (month.places == null) index else lake.place ?: index,
            earned = if (isOpen) null else Earned.entries.firstOrNull { walks.any(it.isEarned) },
        )
    }.sortedBy { it.number }
}

/** An island has room for one thing. What found none stands on the far shore. */
private fun shoreSpots(waters: List<Water>, stage: EmakiStage): EmakiSpots {
    val shown = waters.mapNotNull { it.earned }.toSet()
    return EmakiSpots(
        red = Place(stage.across(-0.38), 0.362, 0.075).takeIf { Earned.RED_TREE !in shown },
        bloom = Place(stage.across(-0.2), 0.356, 0.062).takeIf { Earned.BLOSSOM !in shown },
        gate = Place(stage.across(0.02), 0.358, 56.0).takeIf { Earned.GATE !in shown },
        grove = Place(stage.across(0.24), 0.354, 0.5).takeIf { Earned.GROVE !in shown },
    )
}

private fun paintWalkedLake(water: Water, count: Int, phase: Double, stage: EmakiStage): Stand {
    val r = stage.r
    val walk = water.lake
    val index = water.number
    val far = clamp((7 - count) / 14.0, 0.0, 0.3)
    val along = mix(far, 1.0, index.toDouble() / max(1, count - 1))
    val q = clamp(along - (if (count > 1) r() * 0.05 else -0.55))
    val near = q.pow(1.25)
    val wide = EmakiCanvas.W * mix(0.3, 0.86, near) * mix(0.85, 1.1, clamp(walk.km / 7))
    val u = (index * 0.618 + phase) % 1
    val side = if (u > 0.5) 1.0 else -1.0
    val x = EmakiCanvas.W * mix(mix(0.14, 0.24, near), mix(0.86, 0.76, near), u)
    val y = EmakiCanvas.H * mix(0.38, 0.9, q.pow(1.12))
    val isHome = walk.index == stage.returningWalk?.index
    val lake = if (isHome) {
        stage.paintReturningLake(walk, x, y, wide, tilt = mix(0.24, 0.34, near))
    } else {
        stage.paintLake(walk, x, y, wide, tilt = mix(0.2, 0.3, near), depth = 0.55)
    }
    if (!isHome || EmakiLakeStage.of(stage.month.visits) < EmakiLakeStage.LOTUS) {
        val island = EmakiPoint(x + side * wide * 0.1 * (r() - 0.3), y - wide * lake.tilt * 0.02)
        paintIsland(water, island, scale = mix(0.42, 1.35, near), stage = stage)
    }
    return Stand(x - side * wide * 0.53, y + wide * lake.tilt * 0.12, side)
}

/** A tree or gate a walk earned stands in its own lake. */
private fun paintIsland(water: Water, place: EmakiPoint, scale: Double, stage: EmakiStage) {
    val index = water.number
    val r = stage.r
    val (x, y) = place
    val paper = stage.canvas.paper
    val tint = stage.ground.water
    val overWater = EmakiPigment(paper.x * exp(-tint.x * 0.26), paper.y * exp(-tint.y * 0.26), paper.z * exp(-tint.z * 0.26))
    stage.veiled(overWater) {
        when (water.earned) {
            Earned.RED_TREE, Earned.BLOSSOM -> {
                stage.paintIslet(x, y, scale, r, pines = 0)
                val pigment = if (water.earned == Earned.RED_TREE) EmakiPigment.LEAF_RED else EmakiPigment.BLOSSOM_PINK
                stage.paintBlossom(x, y - 5 * scale, height = 150 * scale, r = r, pigment = pigment)
            }
            Earned.GATE -> {
                stage.paintIslet(x, y, scale, r, pines = 0)
                stage.paintGate(x, y - 2 * scale, height = 78 * scale, tone = 0.85)
            }
            Earned.GROVE -> stage.paintIslet(x, y, scale, r, pines = 5, lean = stage.lean)
            null -> {
                val pines = 1 + (if (index * 7 % 3 > 0) 1 else 0) + (if (index % 4 == 3) 1 else 0)
                stage.paintIslet(x, y, scale, r, pines, stage.lean)
            }
        }
    }
}
