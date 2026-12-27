// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * One great tree: very few walks. A single tree and open paper.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+Tree.swift:5-92@6b112a5`.
 */
internal fun paintTree(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(horizon = 0.62, skyDensity = 0.75, skyReach = 0.5, moonY = 0.235, moonRadius = 0.15)
    val stage = EmakiStage(month, setting, isWanted)
    val width = EmakiCanvas.W
    val height = EmakiCanvas.H
    val facing = if (stage.isLeft) 1.0 else -1.0
    paintTreeDistance(stage)
    stage.place(EmakiSpots(gold = Gold(0.625, -facing)))
    val home = stage.returningWalk
    val first = month.walks.firstOrNull()
    if (home != null) {
        val x = width * (if (stage.isLeft) 0.36 else 0.64)
        stage.owned(home) { stage.paintReturningLake(home, x, height * 0.9, width * 0.58, tilt = 0.27) }
    } else if (first != null) {
        val x = width * (if (stage.isLeft) 0.34 else 0.66)
        stage.owned(first) { stage.paintLake(first, x, height * 0.895, width * 0.5, tilt = 0.26, depth = 0.35) }
    }
    val foot = EmakiPoint(width * (if (stage.isLeft) 0.62 else 0.38), height * 0.765)
    val tall = height * 0.5
    val dress = GreatTree(month, stage.marks, stage.ground.leaf, roll = stage.r())
    stage.shared(month.walks) {
        when (dress.kind) {
            EmakiTree.PINE -> stage.paintGreatPine(foot, tall, leaning = -facing, isSnowy = dress.isCold)
            EmakiTree.WILLOW -> stage.paintGreatWillow(foot, tall, leaning = -facing)
            EmakiTree.BARE, EmakiTree.BROAD, EmakiTree.GINKGO -> stage.paintCrown(dress, foot, tall, leaning = -facing)
        }
    }
    stage.canvas.paintRidge(
        EmakiRidge(
            x = foot.x, width = width * 0.44, height = 24.0, base = foot.y + 22, seed = month.id + 2.0, tone = 0.85,
            pigment = stage.ground.land, foot = stage.ground.foot, rough = 2.0, sharp = 0.1, mist = 0.8,
        ),
    )
    if (dress.kind == EmakiTree.BROAD || dress.kind == EmakiTree.GINKGO) stage.paintFallenLeaves(dress.pigment, foot, tall)
    stage.place(
        EmakiSpots(
            gate = Place(stage.across(-0.36), 0.778, 92.0),
            stones = Place(stage.across(-0.24), 0.8, 0.9),
            flowers = Place(stage.across(-0.14), 0.815, 1.0),
            birds = Place(stage.across(-0.3), 0.43, 0.3),
        ),
    )
    stage.paintPilgrim(foot.x - facing * 118, foot.y + 22, height = 62.0, facing = facing)
    return stage
}

private fun paintTreeDistance(stage: EmakiStage) {
    if (stage.month.released.isNotEmpty()) {
        stage.paintFarHills(3) { index, count, rise ->
            EmakiRidge(
                x = EmakiCanvas.W * (0.04 + 0.92 * ((index * 0.618 + 0.2) % 1)), width = EmakiCanvas.W * 0.3,
                height = EmakiCanvas.H * mix(0.045, 0.085, stage.r()) * rise,
                base = EmakiCanvas.H * (0.655 + 0.01 * index / count),
                seed = stage.month.id + index * 4.7, tone = 0.3,
                pigment = stage.ground.land, foot = stage.ground.foot, sharp = 0.8,
            )
        }
    }
    stage.paintAir(horizon = 0.655)
}

/** Which tree this moon grows, and what color it wears. */
internal class GreatTree(month: EmakiMonth, marks: EmakiMarks, leaf: EmakiPigment, roll: Double) {
    /** A tree that turned red or blossomed did so whatever the season. */
    val isCold = isWinter(month.dayOfYear) && !marks.hasRedTree && !marks.hasBlossom
    val kind: EmakiTree = month.tree ?: kind(month.dayOfYear, marks, roll)
    val pigment: EmakiPigment = when {
        kind == EmakiTree.GINKGO -> EmakiPigment.OCHRE.blended(EmakiPigment.RUST, 0.12)
        marks.hasRedTree -> EmakiPigment.LEAF_RED
        marks.hasBlossom -> EmakiPigment.ROSE
        isCold -> leaf
        month.dayOfYear > 255 -> EmakiPigment.RUST
        month.dayOfYear < 135 -> EmakiPigment.ROSE
        else -> leaf
    }

    companion object {
        fun kind(day: Double, marks: EmakiMarks, roll: Double): EmakiTree = when {
            marks.hasRedTree || marks.hasBlossom -> EmakiTree.BROAD
            marks.hasGrove -> EmakiTree.PINE
            isWinter(day) -> if (roll < 0.5) EmakiTree.BARE else EmakiTree.PINE
            day < 135 -> if (roll < 0.65) EmakiTree.BROAD else EmakiTree.WILLOW
            day <= 255 -> if (roll < 0.34) EmakiTree.BROAD else if (roll < 0.67) EmakiTree.PINE else EmakiTree.WILLOW
            else -> if (roll < 0.5) EmakiTree.BROAD else EmakiTree.GINKGO
        }

        private fun isWinter(day: Double) = day < 60 || day > 335
    }
}
