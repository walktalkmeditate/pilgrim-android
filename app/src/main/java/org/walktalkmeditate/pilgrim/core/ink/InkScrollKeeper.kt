// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.walktalkmeditate.pilgrim.core.celestial.SolarHorizon
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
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
 */
internal class InkScrollKeeper(
    val walk: Long, private val mode: WalkMode, private val shelf: InkScrollShelf, private val order: (InkScrollOrder) -> Unit,
    private val now: () -> Instant = Instant::now, private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val before = shelf.kept(walk)
    private val isImperial = before?.isImperial ?: shelf.look?.isImperial ?: false
    private val scroll = scroll(walk, this.isImperial, before?.scroll)
    private var kept = before?.scroll
    private var firstLight: InkHomeLight? = null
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
        if (place == null) EmakiAlmanac.sunByClock(now(), zone) else SolarHorizon.altitude(now(), place.latitude, place.longitude)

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
        val first = firstLight ?: light.also { firstLight = it }
        val kinds = listOf(tile.scene.kind, tile.coming.kind, Kind.WATER)
        val pictures = when {
            // What every walk needs, while there is still somebody to see it painted.
            light == first -> listOf(Kind.HOME, Kind.TREE, Kind.WATER, Kind.PINES, Kind.LANTERN).map { Picture(it) } + when (mode) {
                WalkMode.Wander -> emptyList()
                WalkMode.Honor -> listOf(Picture(Kind.GATE))
                WalkMode.Seek -> listOf(Picture(Kind.CLEARING), Picture(Kind.CLEARING, isMisty = true))
            }
            else -> kinds.map { Picture(it) } + (if (Kind.CLEARING in kinds) listOf(Picture(Kind.CLEARING, isMisty = true)) else emptyList()) + Picture(Kind.HOME)
        }.distinct()
        val papers = shelf.look?.papers ?: return
        if (papers.all { paper -> pictures.all { shelf.scene(it, paper, light, walk).exists() } }) return
        // Whoever paints may have been gone, or was saving the battery.
        if (pictures == asked && light == askedIn && Duration.between(askedAt, now()) < PATIENCE) return
        asked = pictures
        askedIn = light
        askedAt = now()
        order(InkScrollOrder(walk, light, place?.let { it.latitude < 0 }, pictures))
    }

    companion object {
        val PATIENCE: Duration = Duration.ofMinutes(5)

        fun scroll(walk: Long, isImperial: Boolean, kept: InkScroll.Kept?) = InkScroll(seed = (walk / 1000).toInt(), isImperial = isImperial, kept = kept)
    }
}
