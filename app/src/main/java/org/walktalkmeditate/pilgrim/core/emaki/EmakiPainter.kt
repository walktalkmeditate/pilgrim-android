// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap

internal class EmakiPainting(val image: Bitmap, val owners: EmakiOwnerMap)

/**
 * Turns one moon's values into a picture. Slow enough that callers must stay
 * off the main thread.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiPainter.swift:11-60@6b112a5`.
 */
internal object EmakiPainter {
    /** Raise this with any change that alters a painting. Finished moons remember the brush they were painted with. */
    const val BRUSH = 1

    private val oneAtATime = Any()

    fun paint(composition: EmakiComposition, isWanted: () -> Boolean = { true }): Bitmap? = painting(composition, isWanted)?.image

    /**
     * Null when a value in the composition cannot be painted, when the
     * painting stops being wanted, or when the phone has no memory for it.
     */
    fun painting(composition: EmakiComposition, isWanted: () -> Boolean = { true }): EmakiPainting? {
        val month = composition.month.prepared() ?: return null
        return synchronized(oneAtATime) {
            try {
                finished(stage(month, composition.scene, isWanted))
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    private fun stage(month: EmakiMonth, scene: EmakiSceneKind, isWanted: () -> Boolean): EmakiStage {
        if (month.rule == EmakiRule.NO_WALKS) return emptyMoon(month, isWanted)
        val stage = when (scene) {
            EmakiSceneKind.RANGE -> paintRange(month, isWanted)
            EmakiSceneKind.LAKES -> paintLakes(month, isWanted)
            EmakiSceneKind.RIVER -> paintRiver(month, isWanted)
            EmakiSceneKind.TREE -> paintTree(month, isWanted)
            EmakiSceneKind.STILL -> paintStill(month, isWanted)
            EmakiSceneKind.LANTERNS -> paintLanterns(month, isWanted)
            EmakiSceneKind.FLOCK -> paintFlock(month, isWanted)
            EmakiSceneKind.REEDS -> paintReeds(month, isWanted)
            EmakiSceneKind.RAIN -> paintRain(month, isWanted)
            EmakiSceneKind.SNOW -> paintSnow(month, isWanted)
            EmakiSceneKind.MEADOW -> paintMeadow(month, isWanted)
            EmakiSceneKind.GATES -> paintGates(month, isWanted)
        }
        month.visitor?.let { visitor ->
            stage.owned(month.walks.firstOrNull { it.index == month.visitorWalk }) { stage.paintVisitor(visitor, scene) }
        }
        month.rule?.let(stage::finish)
        return stage
    }

    private fun finished(stage: EmakiStage): EmakiPainting? {
        val image = stage.canvas.image()
        stage.brush.recycle()
        return image?.let { EmakiPainting(it, stage.canvas.owners) }
    }

    /** No walks at all: bare paper, sky and moon. */
    private fun emptyMoon(month: EmakiMonth, isWanted: () -> Boolean) = EmakiStage(
        month,
        EmakiSetting(
            horizon = 0.62, skyReach = 0.56, glowHeight = 0.5, moonX = if (month.id % 2 == 0) 0.36 else 0.64, moonY = 0.3,
            moonRadius = 0.135,
        ),
        isWanted,
    )
}
