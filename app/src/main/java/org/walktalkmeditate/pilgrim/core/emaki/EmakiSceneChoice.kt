// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.max
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/**
 * How much of each thing a moon holds, and which scene that calls for.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiSceneChoice.swift:4-66@6b112a5`.
 */
internal data class EmakiAmounts(private val amounts: Map<EmakiSceneKind, Double>) {
    /**
     * [earlier] are the moons before this one that had walks, and [last]
     * their scenes, the newest at the end.
     */
    fun scene(earlier: List<EmakiAmounts>, last: List<EmakiSceneKind>): EmakiSceneKind {
        val recent = last.takeLast(3).dropLast(1)
        var best = EmakiSceneKind.TREE
        var bestScore = 0.0
        var tree = 0.0
        for ((scene, least) in LEAST) {
            val amount = amounts.getValue(scene)
            if (scene == last.lastOrNull() || amount < least) continue
            // Two moons at the minimum steady the comparison while there is little history.
            val past = earlier.sumOf { it.amounts.getValue(scene) }
            val score = amount * (earlier.size + 2) / (past + least * 2) * (if (scene in recent) 0.8 else 1.0)
            if (scene == EmakiSceneKind.TREE) {
                tree = score
            } else if (score > bestScore) {
                best = scene
                bestScore = score
            }
        }
        // The tree is for moons when nothing stands out.
        return if (bestScore < 1 && tree >= bestScore) EmakiSceneKind.TREE else best
    }

    companion object {
        /** Less than this is not enough for the scene. In the order that breaks ties. */
        private val LEAST = linkedMapOf(
            EmakiSceneKind.RANGE to 12.0,
            EmakiSceneKind.LAKES to 2.0,
            EmakiSceneKind.RIVER to 4.0,
            EmakiSceneKind.LANTERNS to 0.35,
            EmakiSceneKind.TREE to 0.24,
            EmakiSceneKind.STILL to 20.0,
            EmakiSceneKind.REEDS to 0.15,
            EmakiSceneKind.RAIN to 0.25,
            EmakiSceneKind.SNOW to 0.15,
            EmakiSceneKind.MEADOW to 4.0,
            EmakiSceneKind.GATES to 1.0,
            EmakiSceneKind.FLOCK to 60.0,
        )

        /**
         * Released walks raise mountains and hang lanterns. They cannot paint
         * a flock or still water, so they do not call for them.
         */
        fun of(walks: List<EmakiWalk>, suns: List<Double>): EmakiAmounts {
            val kept = walks.filter { !it.isReleased }
            fun share(vararg conditions: WeatherCondition) =
                kept.count { it.condition in conditions }.toDouble() / max(1, kept.size)
            return EmakiAmounts(
                EmakiSceneKind.entries.associateWith { scene ->
                    when (scene) {
                        EmakiSceneKind.RANGE -> (walks.size - kept.size) * 0.6 + (kept.maxOfOrNull { it.climb } ?: 0.0) * 0.25
                        EmakiSceneKind.LAKES -> kept.count { it.isLoop }.toDouble()
                        EmakiSceneKind.RIVER -> kept.filter { it.line != null && !it.isLoop }.sumOf { it.km }
                        EmakiSceneKind.LANTERNS -> suns.count { it < EmakiAlmanac.NIGHT }.toDouble() / max(1, walks.size)
                        EmakiSceneKind.TREE -> 1.0 / (1 + kept.size)
                        EmakiSceneKind.STILL -> kept.sumOf { it.sitMinutes }
                        EmakiSceneKind.REEDS -> share(WeatherCondition.WIND)
                        EmakiSceneKind.RAIN ->
                            share(WeatherCondition.LIGHT_RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM)
                        EmakiSceneKind.SNOW -> share(WeatherCondition.SNOW)
                        EmakiSceneKind.MEADOW -> kept.sumOf { it.photos.size }.toDouble()
                        EmakiSceneKind.GATES -> kept.count { it.isHonor }.toDouble()
                        EmakiSceneKind.FLOCK -> kept.sumOf { it.talkMinutes }
                    }
                },
            )
        }
    }
}
