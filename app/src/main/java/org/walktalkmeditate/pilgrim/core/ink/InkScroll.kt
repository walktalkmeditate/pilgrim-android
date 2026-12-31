// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Figure
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Visitor
import org.walktalkmeditate.pilgrim.domain.seek.SeekGlanceState
import org.walktalkmeditate.pilgrim.walk.honor.HonorGlanceState

/**
 * Turns the numbers of a walk into the scroll. The same walk makes the same
 * one, on both phones.
 *
 * Ported from `Pilgrim/Models/Ink/InkScroll.swift`.
 *
 * @param kept where it was before the process that had it was gone.
 */
internal class InkScroll(seed: Int, isImperial: Boolean, kept: Kept? = null) {
    /** @property sun how high the sun stands. */
    data class Numbers(
        val meters: Double,
        val sun: Double,
        val isMeditating: Boolean = false,
        val isSpeaking: Boolean = false,
        val seek: SeekGlanceState? = null,
        val honor: HonorGlanceState? = null,
    ) {
        val isOnWay: Boolean get() = honor?.isOnWay ?: true
    }

    /**
     * Everything that a scroll of the same walk needs to go on.
     *
     * @property stretch which kilometer or mile the scene is, and [before] where the walk had come when it was last told.
     * @property next the next one in the order, and [scenes] how many there were.
     * @property arrived how far the walk had come when they arrived, or when the last clearing was found.
     * @property isWaiting another scene than the one that lies ready was needed. It is laid out with this update, and the next one rolls to it.
     */
    @Serializable
    data class Kept(
        val tile: InkTile,
        val stretch: Int = 0,
        val before: Double = 0.0,
        val next: Int = 0,
        val scenes: Int = 0,
        val hasMet: Boolean = false,
        val arrived: Double? = null,
        val isWaiting: Boolean = false,
    )

    private val unit = if (isImperial) 1609.344 else 1000.0
    private val order: List<Kind>
    private val meets: Int
    private val guest: Visitor
    var kept: Kept
        private set
    val isWaiting: Boolean get() = kept.isWaiting

    private var tile: InkTile
        get() = kept.tile
        set(value) {
            kept = kept.copy(tile = value)
        }

    init {
        val r = EmakiRandom(seed)
        fun pick(count: Int) = (r() * count).toInt()
        val kinds = mutableListOf(Kind.TREE, Kind.WATER, Kind.PINES, Kind.LANTERN)
        order = List(kinds.size) { kinds.removeAt(pick(kinds.size)) }
        meets = 1 + pick(2)
        guest = listOf(Visitor.HARE, Visitor.FOX, Visitor.DEER)[pick(3)]
        this.kept = kept ?: Kept(InkTile())
        if (kept == null) tile = tile.copy(coming = ready(usual(Kind.HOME).kind))
    }

    fun next(numbers: Numbers): InkTile {
        val hasMoved = numbers.meters - kept.before >= 1
        kept = kept.copy(before = numbers.meters)
        tile = tile.copy(count = tile.count + 1, from = tile.x, left = null, light = InkHomeLight.closest(numbers.sun) ?: tile.light)
        go(numbers)
        val scene = tile.scene
        val isSitting = numbers.isMeditating && scene.kind == Kind.WATER
        val place = place(numbers).let { if (isSitting) it.coerceIn(280, 860) else it }
        // Off the way they stand still, wherever they are. Buckets of distance go up and down, and nobody walks backward for that.
        val x = if (numbers.isOnWay || tile.isRolling || isSitting) max(tile.x, place) else tile.x
        val isLit = numbers.isSpeaking && scene.lights.size < MOST && x - (scene.lights.lastOrNull() ?: -APART) >= APART
        tile = tile.copy(
            scene = scene.copy(mist = if (scene.kind == Kind.CLEARING) mist(numbers.seek) else 0.0, lights = if (isLit) scene.lights + x else scene.lights),
            x = x,
            figure = when {
                isSitting -> Figure.SITTING
                hasMoved && numbers.isOnWay -> Figure.WALKING
                else -> Figure.STANDING
            },
        )
        return tile
    }

    /** The walk is over. They are at the house, and take off their hat. */
    fun home(): InkTile {
        val isAway = tile.scene.kind != Kind.HOME
        tile = tile.copy(
            count = tile.count + 1, turn = if (isAway) tile.turn + 1 else tile.turn, scene = InkTile.Scene(), left = if (isAway) tile.scene else null,
            coming = if (isAway) tile.scene else tile.coming, x = 345, from = tile.x, figure = Figure.GREETING, isBack = isAway || tile.isBack,
        )
        return tile
    }

    // From scene to scene

    /** The gate and the clearing are where they are, however many kilometers end on the way there. */
    private fun stays(numbers: Numbers): Boolean = when (tile.scene.kind) {
        Kind.GATE -> {
            if (numbers.honor?.isArrived == true) arrive(numbers.meters)
            kept.arrived?.let { numbers.meters < it + unit } ?: (numbers.honor != null && numbers.honor.distanceRemainingBucketMeters < unit + 300)
        }
        Kind.CLEARING -> if (numbers.seek?.isComplete == true) numbers.meters < arrive(numbers.meters) + unit else numbers.seek != null && numbers.seek.distanceBucketMeters < 1000
        Kind.WATER -> numbers.isMeditating || isSameStretch(numbers)
        else -> isSameStretch(numbers)
    }

    /** Where they arrived: here, unless they have been there for a while. */
    private fun arrive(meters: Double): Double = kept.arrived ?: meters.also { kept = kept.copy(arrived = it) }

    private fun isSameStretch(numbers: Numbers) = special(numbers) == null && (numbers.meters / unit).toInt() == kept.stretch

    private fun special(numbers: Numbers): Kind? = when {
        numbers.honor != null && !numbers.honor.isArrived && numbers.honor.distanceRemainingBucketMeters < unit -> Kind.GATE
        numbers.seek != null && !numbers.seek.isComplete && numbers.seek.distanceBucketMeters < 1000 -> Kind.CLEARING
        else -> null
    }

    /** Rolls on if it is time, and if what is wanted lies ready. */
    private fun go(numbers: Numbers) {
        kept = kept.copy(isWaiting = false)
        val usual = usual(tile.scene.kind)
        val wanted = when {
            numbers.isMeditating && tile.scene.kind != Kind.WATER -> Kind.WATER
            stays(numbers) -> return
            else -> special(numbers) ?: usual.kind
        }
        if (tile.coming.kind != wanted) {
            kept = kept.copy(tile = tile.copy(coming = ready(wanted)), isWaiting = true)
            return
        }
        kept = kept.copy(
            tile = tile.copy(left = tile.scene, scene = tile.coming, x = 0, turn = tile.turn + 1), next = if (wanted == usual.kind) usual.place + 1 else kept.next,
            scenes = kept.scenes + 1, stretch = (numbers.meters / unit).toInt(), arrived = null, hasMet = kept.hasMet || tile.coming.visitor != null,
        )
        tile = tile.copy(coming = ready(usual(wanted).kind))
    }

    private class Usual(val kind: Kind, val place: Int)

    private fun usual(after: Kind): Usual {
        val place = if (order[kept.next % order.size] == after) kept.next + 1 else kept.next
        return Usual(order[place % order.size], place)
    }

    /** A scene as it is before anybody has been in it. */
    private fun ready(kind: Kind): InkTile.Scene {
        val isMet = !kept.hasMet && kept.scenes + 1 >= meets && kind in order
        // On a lake there is only one who can stand.
        return InkTile.Scene(kind, visitor = if (!isMet) null else if (kind == Kind.WATER) Visitor.CRANE else guest, mist = if (kind == Kind.CLEARING) 1.0 else 0.0)
    }

    // In the scene

    private fun place(numbers: Numbers): Int {
        val part = numbers.meters / unit % 1
        return when (tile.scene.kind) {
            Kind.HOME -> (290 + 600 * part).toInt()
            Kind.GATE -> kept.arrived?.let { InkTile.GATE + (130 * min(1.0, (numbers.meters - it) / unit)).toInt() }
                ?: (110 + 650 * (1 - min(1.0, (numbers.honor?.distanceRemainingBucketMeters ?: 0) / unit))).toInt()
            Kind.CLEARING -> (110 + 490 * (1 - min(1.0, (numbers.seek?.distanceBucketMeters ?: 0) / 1000.0))).toInt()
            else -> (110 + 780 * part).toInt()
        }
    }

    private fun mist(seek: SeekGlanceState?): Double = if (seek == null || seek.isComplete) 0.0 else clamp(seek.distanceBucketMeters / 900.0)

    private companion object {
        const val MOST = 12
        const val APART = 45
    }
}
