// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Duration
import kotlin.math.min
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMark
import org.walktalkmeditate.pilgrim.ui.goshuin.GoshuinMilestones

/**
 * What a walk left on the land beside its water. At most one thing, and never
 * by chance.
 *
 * Ported from `Pilgrim/Models/Ink/InkTrace.swift`.
 *
 * @property amount stones, for a cairn and for standing stones.
 * @property colors two colors of a photo, for its flowers.
 */
@Serializable
internal data class InkTrace(val kind: Kind, val amount: Int = 0, val colors: List<List<Double>> = emptyList()) {
    /** In the order in which they win. */
    enum class Kind { STONE_GATE, RED_GATE, CAIRN, STAFFS, TEAHOUSE, RED_TREE, GOLDEN_TREE, PINES, PAPER, FLOWERS, STONES, LANTERN }
}

internal object InkTraces {
    /**
     * [shared] are the walks with a page that can still be opened. [colors]
     * gives two colors for each photo that is still there.
     */
    fun all(book: EmakiBook, shared: Set<String>, colors: Map<String, List<List<Double>>>): Map<String, InkTrace> {
        val traces = mutableMapOf<String, InkTrace>()
        var found = 0
        var honored = 0
        // The very first walk is not a long one yet.
        val longest = if (book.walks.size < 3) null else book.walks.filter { !it.isReleased && it.km > 0 }.maxWithOrNull(compareBy { it.km })?.id
        book.walks.forEachIndexed { index, walk ->
            if (walk.isReleased) return@forEachIndexed
            val arrivals = if (walk.honorArrival) 1 else 0
            val isThreshold = GoshuinMilestones.seekingMilestones(walk.seekArrivals, found).isNotEmpty() ||
                GoshuinMilestones.honorMilestones(arrivals, honored).isNotEmpty()
            found += walk.seekArrivals
            honored += arrivals
            val flowers = walk.photos.firstNotNullOfOrNull { photo -> colors[photo]?.takeIf { it.isNotEmpty() } }
            val trace = when {
                isThreshold -> InkTrace(InkTrace.Kind.STONE_GATE)
                index == 0 || (index + 1) % 10 == 0 -> InkTrace(InkTrace.Kind.RED_GATE)
                walk.seekArrivals > 0 -> InkTrace(InkTrace.Kind.CAIRN, amount = min(2 + walk.seekArrivals, 5))
                walk.honorArrival -> InkTrace(InkTrace.Kind.STAFFS)
                walk.id == longest -> InkTrace(InkTrace.Kind.TEAHOUSE)
                walk.mark == EmakiMark.TRANSFORMATIVE -> InkTrace(InkTrace.Kind.RED_TREE)
                walk.mark == EmakiMark.PEACEFUL -> InkTrace(InkTrace.Kind.PINES)
                walk.mark == EmakiMark.EXTRAORDINARY -> InkTrace(InkTrace.Kind.GOLDEN_TREE)
                walk.id in shared -> InkTrace(InkTrace.Kind.PAPER)
                flowers != null -> InkTrace(InkTrace.Kind.FLOWERS, colors = flowers)
                walk.waypoints > 0 -> InkTrace(InkTrace.Kind.STONES, amount = min(walk.waypoints, 7))
                book.isDark(index) -> InkTrace(InkTrace.Kind.LANTERN)
                else -> null
            }
            if (trace != null) traces[walk.id] = trace
        }
        return traces
    }
}

/** How a walk feels under the thumb as it goes by. */
internal enum class InkTouch {
    PLAIN, LONG, GATE, CAIRN;

    companion object {
        fun of(place: InkLand.Place): InkTouch = when (place.trace?.kind) {
            InkTrace.Kind.RED_GATE, InkTrace.Kind.STONE_GATE -> GATE
            InkTrace.Kind.CAIRN, InkTrace.Kind.STAFFS -> CAIRN
            else -> if (Duration.between(place.walk.start, place.walk.end) > Duration.ofHours(1)) LONG else PLAIN
        }
    }
}
