// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

/** Which walks were in the same place (`Pilgrim/Models/Emaki/EmakiPlaces.swift:2-20@6b112a5`). */
internal object EmakiPlaces {
    /**
     * A place number for each walk, or null without a trail. Give walks in
     * order of time: later ones never change the numbers of earlier ones.
     */
    fun numbered(walks: List<EmakiWalk>): List<Int?> {
        val places = mutableListOf<MutableList<EmakiTrail>>()
        return walks.map { walk ->
            val trail = walk.line?.trail ?: return@map null
            val shares = places.map { place -> place.maxOf { trail.shared(it) } }
            val best = shares.indices.maxByOrNull { shares[it] }
            if (best != null && shares[best] >= 0.6) {
                // The first walks describe a place well enough, and comparing with hundreds would be slow.
                if (places[best].size < 6) places[best] += trail
                return@map best
            }
            places += mutableListOf(trail)
            places.lastIndex
        }
    }
}
