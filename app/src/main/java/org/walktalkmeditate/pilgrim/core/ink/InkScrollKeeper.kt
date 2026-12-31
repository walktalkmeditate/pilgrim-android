// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.walktalkmeditate.pilgrim.core.celestial.SolarHorizon
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Picture
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.domain.seek.SeekGlanceState
import org.walktalkmeditate.pilgrim.walk.honor.HonorGlanceState

/**
 * Pictures that somebody would like to have, the first one most.
 *
 * @property isSouthern null while nobody knows where the walk is.
 */
internal data class InkScrollOrder(val walk: Long, val light: InkHomeLight, val isSouthern: Boolean?, val pictures: List<Picture>)

/**
 * The scroll of the walk that is on: says what each update shows, keeps where
 * it is, and orders its pictures a scene ahead of the walker.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkTileKeeper.swift`. There one object does
 * all of it. Here this half lives with the recording in `:tracker`, and the
 * painting is done by [InkScrollBrush] in the app's own process, so that
 * nothing about a picture can ever cost a walk.
 *
 * @param walk when the walk began, in milliseconds.
 * @param lastPlace where the last walk was. Until the first fix that says more of the sun than the clock does.
 */
internal class InkScrollKeeper(
    val walk: Long, private val mode: WalkMode, private val shelf: InkScrollShelf, private val order: (InkScrollOrder) -> Unit,
    private val now: () -> Instant = Instant::now, private val zone: ZoneId = ZoneId.systemDefault(),
    private val lastPlace: () -> InkHomeKeeper.Place? = { null },
) {
    private val before = shelf.kept(walk)
    private val isImperial = before?.isImperial ?: shelf.look?.isImperial ?: false
    private val scroll = scroll(walk, this.isImperial, before?.scroll)
    private var kept = before?.scroll
    private var asked: List<Picture>? = null
    private var askedIn: InkHomeLight? = null
    private var askedAt = Instant.EPOCH

    /** What the next update shows. */
    fun next(meters: Double, isMeditating: Boolean, isSpeaking: Boolean, seek: SeekGlanceState?, honor: HonorGlanceState?, place: LocationPoint?): InkTile {
        val numbers = InkScroll.Numbers(meters, sun(place), isMeditating, isSpeaking, seek, honor)
        // Nothing moves here, so nobody has to wait for a scene that was not expected.
        val tile = scroll.next(numbers).let { if (scroll.isWaiting) scroll.next(numbers) else it }
        keep()
        order(tile, place)
        return tile
    }

    private fun sun(place: LocationPoint?): Double =
        if (place != null) SolarHorizon.altitude(now(), place.latitude, place.longitude) else lastPlace().let { InkToday.sun(now(), it?.latitude, it?.longitude, zone) }

    /** Written only when there is something that the distance alone would not bring back. */
    private fun keep() {
        val now = scroll.kept
        if (kept?.essence() == now.essence()) return
        kept = now
        shelf.keep(InkScrollShelf.Kept(walk, isImperial, now))
    }

    private fun InkScroll.Kept.essence() = copy(tile = tile.copy(count = 0, x = 0, from = 0, left = null, figure = InkTile.Figure.STANDING, light = InkHomeLight.DAY), before = 0.0)

    private fun order(tile: InkTile, place: LocationPoint?) {
        val light = tile.light
        // All that the walk can come to, what is seen soon first.
        val kinds = listOf(tile.scene.kind, tile.coming.kind, Kind.WATER, Kind.HOME, Kind.TREE, Kind.PINES, Kind.LANTERN) + when (mode) {
            WalkMode.Wander -> emptyList()
            WalkMode.Honor -> listOf(Kind.GATE)
            WalkMode.Seek -> listOf(Kind.CLEARING)
        }
        val pictures = kinds.distinct().flatMap { if (it == Kind.CLEARING) listOf(Picture(it), Picture(it, isMisty = true)) else listOf(Picture(it)) }
        val papers = shelf.look?.papers ?: return
        if (papers.all { paper -> pictures.all { shelf.scene(it, paper, light, walk).exists() } }) return
        // Whoever paints may have been gone, or was saving the battery.
        if (pictures == asked && light == askedIn && Duration.between(askedAt, now()) < PATIENCE) return
        asked = pictures
        askedIn = light
        askedAt = now()
        order(InkScrollOrder(walk, light, (place?.latitude ?: lastPlace()?.latitude)?.let { it < 0 }, pictures))
    }

    companion object {
        val PATIENCE: Duration = Duration.ofMinutes(5)

        fun scroll(walk: Long, isImperial: Boolean, kept: InkScroll.Kept?) = InkScroll(seed = (walk / 1000).toInt(), isImperial = isImperial, kept = kept)
    }
}
