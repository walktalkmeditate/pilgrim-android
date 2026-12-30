// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A lake that is held sends out rings, and one after another the walks from
 * the same place answer.
 *
 * Ported from `Pilgrim/Models/Ink/InkEcho.swift`.
 */
internal class InkEcho(val count: Int) {
    private var seconds = 0.0
    private var rings = 0
    private var answered = 0

    /** All of them within eight seconds, however many there are. */
    private val pause = min(0.34, 8.0 / max(count, 1))

    /** Whether another ring goes out now, and who answers. */
    fun pass(seconds: Double): Pair<Boolean, IntRange> {
        this.seconds += seconds
        val due = (this.seconds / 1.05).toInt() + 1
        val hasRing = due > rings
        rings = due
        val before = answered
        answered = max(before, min(count, floor((this.seconds - 0.65) / pause).toInt() + 1))
        return hasRing to (before until answered)
    }

    companion object {
        /** Longer than a touch that opens the walk. */
        const val PATIENCE = 450L
    }
}

/** The water under a finger, or the words that belong to it. [reach] is what a finger needs. */
internal fun InkLand.water(x: Double, up: Double, reach: Double): InkLand.Place? {
    val wet = places.filter { it.hasWater }
    return wet.firstOrNull { place -> hypot((x - place.x) / max(reach, place.width * 0.55), (up - place.up) / max(reach * 0.8, place.half)) < 1 }
        ?: places.zip(words).firstOrNull { (place, words) -> place.hasWater && x in words.left..words.right && up in words.bottom - 10..words.top + 10 }?.first
}

/** The other walks from the same place, the nearest first. */
internal fun InkLand.others(place: InkLand.Place): List<InkLand.Place> {
    val home = place.home ?: return emptyList()
    return places.filter { it.home == home && it.hasWater && it.walk.id != place.walk.id }.sortedBy { abs(it.up - place.up) }
}

/** The next older one, and after the oldest the newest again. */
internal fun InkLand.next(place: InkLand.Place): InkLand.Place? {
    val others = others(place).sortedBy { it.up }
    return others.lastOrNull { it.up < place.up } ?: others.lastOrNull()
}
