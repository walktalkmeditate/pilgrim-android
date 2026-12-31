// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.max
import kotlin.math.min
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
 */
internal class InkScroll(seed: Int, isImperial: Boolean) {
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

    private val unit = if (isImperial) 1609.344 else 1000.0
    private val order: List<Kind>
    private val meets: Int
    private val guest: Visitor
    private var tile = InkTile()

    /** Which kilometer or mile the scene is, and where the walk had come when it was last told. */
    private var stretch = 0
    private var before = 0.0
    private var following = 0
    private var scenes = 0
    private var hasMet = false

    /** How far the walk had come when they arrived, or when the last clearing was found. */
    private var arrived: Double? = null

    init {
        val r = EmakiRandom(seed)
        fun pick(count: Int) = (r() * count).toInt()
        val kinds = mutableListOf(Kind.TREE, Kind.WATER, Kind.PINES, Kind.LANTERN)
        order = List(kinds.size) { kinds.removeAt(pick(kinds.size)) }
        meets = 1 + pick(2)
        guest = listOf(Visitor.HARE, Visitor.FOX, Visitor.DEER)[pick(3)]
    }

    fun next(numbers: Numbers): InkTile {
        val hasMoved = numbers.meters - before >= 1
        before = numbers.meters
        tile = tile.copy(count = tile.count + 1, light = InkHomeLight.closest(numbers.sun) ?: tile.light)
        if (!stays(numbers)) roll(wanted(numbers), numbers.meters)
        if (numbers.isMeditating && tile.kind != Kind.WATER) roll(Kind.WATER, numbers.meters)
        val place = place(numbers).let { if (numbers.isMeditating) it.coerceIn(280, 860) else it }
        tile = tile.copy(
            // Buckets of distance go up and down, and nobody walks backward for that.
            x = if (numbers.isOnWay || tile.kind != Kind.GATE) max(tile.x, place) else tile.x,
            mist = if (tile.kind == Kind.CLEARING) mist(numbers.seek) else 0.0,
            figure = when {
                numbers.isMeditating -> Figure.SITTING
                hasMoved && numbers.isOnWay -> Figure.WALKING
                else -> Figure.STANDING
            },
        )
        if (numbers.isSpeaking && tile.lights.size < MOST && tile.x - (tile.lights.lastOrNull() ?: -APART) >= APART) tile = tile.copy(lights = tile.lights + tile.x)
        return tile
    }

    /** The walk is over. They are at the house, and take off their hat. */
    fun home(): InkTile {
        val hasRolled = tile.kind != Kind.HOME
        tile = InkTile(
            count = tile.count + 1, turn = if (hasRolled) tile.turn + 1 else tile.turn, kind = Kind.HOME, x = 345, figure = Figure.GREETING, light = tile.light,
            isBack = hasRolled || tile.isBack,
        )
        return tile
    }

    // From scene to scene

    /** The gate and the clearing are where they are, however many kilometers end on the way there. */
    private fun stays(numbers: Numbers): Boolean = when (tile.kind) {
        Kind.GATE -> {
            if (numbers.honor?.isArrived == true && arrived == null) arrived = numbers.meters
            arrived?.let { numbers.meters < it + unit } ?: (numbers.honor != null && numbers.honor.distanceRemainingBucketMeters < unit + 300)
        }
        Kind.CLEARING -> if (numbers.seek?.isComplete == true) {
            numbers.meters < (arrived ?: numbers.meters.also { arrived = it }) + unit
        } else {
            numbers.seek != null && numbers.seek.distanceBucketMeters < 1000
        }
        // The gate and the clearing wait until whoever sits by the water gets up.
        Kind.WATER -> numbers.isMeditating || isSameStretch(numbers)
        else -> isSameStretch(numbers)
    }

    private fun isSameStretch(numbers: Numbers) = special(numbers) == null && (numbers.meters / unit).toInt() == stretch

    private fun special(numbers: Numbers): Kind? = when {
        numbers.honor != null && !numbers.honor.isArrived && numbers.honor.distanceRemainingBucketMeters < unit -> Kind.GATE
        numbers.seek != null && !numbers.seek.isComplete && numbers.seek.distanceBucketMeters < 1000 -> Kind.CLEARING
        else -> null
    }

    private fun wanted(numbers: Numbers): Kind {
        special(numbers)?.let { return it }
        if (order[following % order.size] == tile.kind) following += 1
        return order[following % order.size].also { following += 1 }
    }

    private fun roll(kind: Kind, meters: Double) {
        scenes += 1
        stretch = (meters / unit).toInt()
        arrived = null
        val isMet = !hasMet && scenes >= meets && kind in order
        if (isMet) hasMet = true
        tile = tile.copy(
            turn = tile.turn + 1, kind = kind, x = 0, lights = emptyList(),
            // On a lake there is only one who can stand.
            visitor = if (!isMet) null else if (kind == Kind.WATER) Visitor.CRANE else guest,
        )
    }

    // In the scene

    private fun place(numbers: Numbers): Int {
        val part = numbers.meters / unit % 1
        return when (tile.kind) {
            Kind.HOME -> (290 + 600 * part).toInt()
            Kind.GATE -> arrived?.let { InkTile.GATE + (130 * min(1.0, (numbers.meters - it) / unit)).toInt() }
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
