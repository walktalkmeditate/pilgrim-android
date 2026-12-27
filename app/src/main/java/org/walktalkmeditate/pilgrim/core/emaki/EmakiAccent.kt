// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.min
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The things a painting may hold only three of.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiAccent.swift:4-49@6b112a5`.
 */
@Serializable
internal enum class EmakiAccent {
    @SerialName("visitor") VISITOR,
    @SerialName("gold") GOLD,
    @SerialName("redTree") RED_TREE,
    @SerialName("blossom") BLOSSOM,
    @SerialName("gate") GATE,
    @SerialName("flock") FLOCK,
    @SerialName("meteors") METEORS,
    ;

    companion object {
        const val MOST = 3

        /** Up to this many minutes of talking stay a few birds. */
        private const val FEW_BIRDS = 30.0

        /** What a scene is made of does not count. */
        fun due(month: EmakiMonth, scene: EmakiSceneKind): Set<EmakiAccent> = buildSet {
            if (month.visitor != null) add(VISITOR)
            if (month.meteors) add(METEORS)
            for (walk in month.walks) {
                if (walk.mark == EmakiMark.EXTRAORDINARY) add(GOLD)
                if (walk.mark == EmakiMark.TRANSFORMATIVE) add(RED_TREE)
                if (walk.seekArrivals > 0) add(BLOSSOM)
                if (walk.honorArrival && scene != EmakiSceneKind.GATES) add(GATE)
                if (walk.talkMinutes > FEW_BIRDS && scene != EmakiSceneKind.FLOCK) add(FLOCK)
            }
        }

        /** Keeps the three that were due in the fewest moons so far. */
        fun kept(due: Set<EmakiAccent>, seen: Map<EmakiAccent, Int>): Set<EmakiAccent> =
            entries.filter { it in due }.sortedBy { seen[it] ?: 0 }.take(MOST).toSet()

        fun remove(accents: Set<EmakiAccent>, month: EmakiMonth): EmakiMonth = month.copy(
            visitor = month.visitor.takeIf { VISITOR !in accents },
            meteors = month.meteors && METEORS !in accents,
            walks = month.walks.map { walk ->
                val isMarkLeftOut = (GOLD in accents && walk.mark == EmakiMark.EXTRAORDINARY) ||
                    (RED_TREE in accents && walk.mark == EmakiMark.TRANSFORMATIVE)
                walk.copy(
                    mark = walk.mark.takeIf { !isMarkLeftOut },
                    seekArrivals = if (BLOSSOM in accents) 0 else walk.seekArrivals,
                    honorArrival = walk.honorArrival && GATE !in accents,
                    talkMinutes = if (FLOCK in accents) min(FEW_BIRDS, walk.talkMinutes) else walk.talkMinutes,
                )
            },
        )
    }
}

internal fun EmakiMonth.without(accents: Set<EmakiAccent>): EmakiMonth = EmakiAccent.remove(accents, this)
