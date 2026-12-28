// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.domain

/**
 * The walked distance: haversine legs between consecutive [points],
 * leaving out every leg that touches one of the pauses in [events]. No fix
 * is recorded while paused, so the first leg after a pause is a straight
 * line over ground the walker chose not to count; a walk imported from
 * iPhone has fixes inside the pause as well, and iPhone leaves those out
 * too. [WalkReducer] keeps the same rule live, so a walk restored from
 * Room goes on from the distance it had.
 */
fun walkDistanceMeters(points: List<LocationPoint>, events: List<WalkEventLike>): Double {
    val pauses = pairPauses(events.sortedBy { it.timestamp }).closed.iterator()
    var pause = pauses.nextOrNull()
    var distance = 0.0
    var last: LocationPoint? = null
    for (point in points) {
        val from = last
        last = point
        if (from == null) continue
        while (pause != null && pause.end <= from.timestamp) pause = pauses.nextOrNull()
        val paused = pause != null && pause.start < point.timestamp
        if (!paused) distance += haversineMeters(from, point)
    }
    return distance
}

private fun <T : Any> Iterator<T>.nextOrNull(): T? = if (hasNext()) next() else null
