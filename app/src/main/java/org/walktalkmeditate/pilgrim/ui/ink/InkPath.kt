// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.domain.WalkMode

/**
 * Path with Ink on: what is chosen there, and its painting for the hour it is.
 * Call it from the main thread.
 *
 * Ported from `Pilgrim/Models/Ink/InkPath.swift`.
 *
 * @param quote a quote for a choice.
 */
internal class InkPath(
    private val journal: InkJournal,
    private val studio: EmakiStudio,
    private val scope: CoroutineScope,
    private val quote: (WalkMode) -> String,
    private val now: () -> Instant = Instant::now,
) {
    /**
     * @property images windows from the top down, for each choice, all of them for the same land.
     * @property here the walker by the light of Path, and [below] by the light of the land.
     */
    data class State(
        val mode: WalkMode = WalkMode.Wander,
        val quote: String = "",
        val today: InkToday? = null,
        val images: Map<WalkMode, List<Bitmap>> = emptyMap(),
        val here: List<Bitmap> = emptyList(),
        val below: List<Bitmap> = emptyList(),
    )

    private val mutable = MutableStateFlow(State(quote = quote(WalkMode.Wander)))
    val state: StateFlow<State> = mutable.asStateFlow()

    private var room: InkToday.Room? = null
    private var painted: InkToday? = null
    private var figures: Pair<InkPaper, Boolean>? = null
    private var work: Job? = null

    init {
        scope.launch {
            // It may show the water of the walk that is gone.
            studio.shelf.forgotten.drop(1).collect {
                rest()
                painted = null
                mutable.update { it.copy(images = emptyMap()) }
            }
        }
        scope.launch {
            // Another walk, another paper, or the walks have been read at last.
            journal.state.collect { refresh() }
        }
    }

    fun choose(mode: WalkMode) {
        if (mode == state.value.mode) return
        mutable.update { it.copy(mode = mode, quote = quote(mode)) }
        refresh()
    }

    fun fit(room: InkToday.Room) {
        if (room == this.room) return
        this.room = room
        refresh()
    }

    /** Looks at the hour, the moon and the walks again. Paints only when something is different. */
    fun refresh() {
        val room = room ?: return
        val land = journal.state.value
        // While the walks are being read nobody knows yet where the trail goes on below.
        if (land.phase == InkJournal.Phase.OPENING) return
        val mode = state.value.mode
        val today = InkToday.of(journal.roll, land.land?.takeIf { it.places.isNotEmpty() }, land.paper, mode, room, now())
        mutable.update { it.copy(today = today) }
        if (painted?.copy(mode = mode) == today && (mode in state.value.images || work != null)) return
        paint(today)
    }

    fun rest() {
        work?.cancel()
        work = null
    }

    private fun paint(today: InkToday) {
        work?.cancel()
        painted = today
        work = scope.launch {
            paintWalker(today)
            // What is chosen first, and the others for when they are.
            for (mode in listOf(today.mode) + (WalkMode.entries - today.mode)) {
                val windows = (0 until today.windowCount).map { studio.image(today.copy(mode = mode), it) }
                if (windows.any { it == null }) break
                mutable.update { it.copy(images = it.images + (mode to windows.filterNotNull())) }
            }
            work = null
        }
    }

    private suspend fun paintWalker(today: InkToday) {
        val isNight = today.night > 0.5
        if (figures == today.paper to isNight) return
        val below = studio.walker(today.paper, isNight = false) ?: return
        val here = (if (isNight) studio.walker(today.paper, isNight = true) else below) ?: return
        mutable.update { it.copy(here = here, below = below) }
        figures = today.paper to isNight
    }
}
