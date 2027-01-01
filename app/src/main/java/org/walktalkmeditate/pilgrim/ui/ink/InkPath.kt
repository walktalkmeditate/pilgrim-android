// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkRemembered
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
    first: WalkMode = WalkMode.Wander,
) {
    /**
     * @property shown what the painting on the screen shows, which may still be an hour or a choice ago. Null while there is only paper.
     * @property images windows from the top down, for each choice, all of them for the same land.
     * @property here the walker by the light of Path, and [below] by the light of the land.
     */
    data class State(
        val mode: WalkMode = WalkMode.Wander,
        val quote: String = "",
        val today: InkToday? = null,
        val shown: InkToday? = null,
        val images: Map<WalkMode, List<Bitmap>> = emptyMap(),
        val here: List<Bitmap> = emptyList(),
        val below: List<Bitmap> = emptyList(),
        /** Somebody else walked in the last hour. Their light is at the far end of the trail. */
        val isSomeoneOut: Boolean = false,
        /** A walk on this day in another year, and the lantern for it. */
        val remembered: InkRemembered? = null,
        val lantern: Bitmap? = null,
        /** The painting is from before the app started, and nothing was on the screen that it could come up through. */
        val isRecalled: Boolean = false,
    )

    private val mutable = MutableStateFlow(State(mode = first, quote = quote(first)))
    val state: StateFlow<State> = mutable.asStateFlow()

    private var room: InkToday.Room? = null
    private var paper: InkPaper? = null
    private var isClosed = false
    private var isResting = false
    private var painted: InkToday? = null
    private var figures: Pair<InkPaper, Boolean>? = null
    private var recalled: Pair<InkPaper, InkToday.Room>? = null
    private var work: Job? = null
    private var lastElsewhere: Instant? = null
    private var lastOwn: Instant? = null

    init {
        scope.launch {
            // It may show the water of the walk that is gone.
            studio.shelf.forgotten.drop(1).collect {
                stop()
                wipe()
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
        look()
        refresh()
    }

    /** The painting for what is chosen is on the screen, if there is one. */
    private fun look() = mutable.update { state ->
        if (state.mode in state.images) state.copy(shown = painted?.copy(mode = state.mode) ?: state.shown) else state
    }

    /** Paper, until there is a painting again. */
    private fun wipe() {
        painted = null
        mutable.update { it.copy(images = emptyMap(), shown = null, isRecalled = false) }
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
        if (isClosed) return
        // Words for a dark painting could not be read on the light one.
        if (paper != null && paper != land.paper) {
            stop()
            wipe()
        }
        paper = land.paper
        recall(land.paper, room)
        // A walk is gone, and these are the walks from before.
        if (journal.roll?.edition?.let { it != studio.shelf.edition } == true) return
        // While the walks are being read nobody knows yet where the trail goes on below.
        if (land.phase == InkJournal.Phase.OPENING) return
        val mode = state.value.mode
        val today = InkToday.of(journal.roll, land.land?.takeIf { it.places.isNotEmpty() }, land.paper, mode, room, now())
        mutable.update { it.copy(today = today, remembered = InkRemembered.of(journal.roll?.book?.walks.orEmpty(), now())) }
        look(lastElsewhere)
        val isSame = painted?.copy(mode = mode) == today
        val isLanternDue = state.value.remembered != null && state.value.lantern == null
        // After a walk only one choice is left, and the others are painted again.
        if (isSame && (work != null || state.value.images.size == WalkMode.entries.size && !isLanternDue)) return
        if (isResting) return
        paint(today, isSame)
    }

    /**
     * Until the walks are read and today is painted, what Path showed last.
     * Without it every start of the app begins with bare paper.
     */
    private fun recall(paper: InkPaper, room: InkToday.Room) {
        if (state.value.shown != null || recalled == paper to room) return
        recalled = paper to room
        val edition = studio.shelf.edition
        scope.launch {
            val last = studio.today(paper) ?: return@launch
            val isWanted = !isClosed && state.value.shown == null && paper == this@InkPath.paper && edition == studio.shelf.edition
            if (!isWanted || last.today.room != this@InkPath.room || last.today.mode != state.value.mode) return@launch
            // Today may be on its way already, and it then comes up through this one.
            if (work == null) painted = last.today
            mutable.update {
                it.copy(
                    images = mapOf(it.mode to last.windows), shown = last.today, isRecalled = true,
                    here = it.here.ifEmpty { listOf(last.walker) }, below = it.below.ifEmpty { listOf(last.walker) },
                )
            }
            refresh()
        }
    }

    /**
     * [walkedAt] is when anybody walked last, as the app hears it. The
     * walker's own last walk is no company, and the app hears of it before the
     * land has it, so [ownEnd] may say when it ended.
     */
    fun look(walkedAt: Instant?, ownEnd: Instant? = null) {
        lastElsewhere = walkedAt
        val own = listOfNotNull(lastOwn, ownEnd, journal.roll?.book?.walks?.lastOrNull()?.end).maxOrNull()
        lastOwn = own
        val isOut = walkedAt != null && Duration.between(walkedAt, now()).seconds in -600 until 3600 &&
            (own == null || Duration.between(own, walkedAt).abs().seconds > 600)
        mutable.update { it.copy(isSomeoneOut = isOut) }
    }

    /** Somebody looks at the land again. */
    fun resume() {
        isResting = false
        refresh()
    }

    /** Until [resume] nothing is painted, whatever changes in between. */
    fun rest() {
        isResting = true
        stop()
    }

    private fun stop() {
        if (work == null) return
        work?.cancel()
        work = null
        // Or nobody would know that the rest was never painted.
        painted = null
    }

    /** While another screen lies over the land, only what will be seen first afterward. */
    fun shrink() {
        stop()
        mutable.update { state -> state.copy(images = state.images.filterKeys { it == state.mode }) }
    }

    /** Ink is off. */
    fun close() {
        isClosed = true
        stop()
        wipe()
        figures = null
        recalled = null
        mutable.update { it.copy(here = emptyList(), below = emptyList(), lantern = null, remembered = null) }
    }

    fun open() {
        isClosed = false
    }

    private fun paint(today: InkToday, isSame: Boolean) {
        work?.cancel()
        painted = today
        val edition = studio.shelf.edition
        work = scope.launch {
            paintWalker(today)
            // What is chosen first, and the others for when they are.
            for (mode in listOf(today.mode) + (WalkMode.entries - today.mode)) {
                if (isSame && mode in state.value.images) continue
                val windows = (0 until today.windowCount).map { studio.image(today.copy(mode = mode), it) }
                if (windows.any { it == null }) {
                    // There was no memory for it. The next look tries again.
                    painted = null
                    break
                }
                mutable.update { it.copy(images = it.images + (mode to windows.filterNotNull()), isRecalled = false) }
                if (mode == state.value.mode) look()
                // The app always begins with this choice.
                val walker = state.value.here.firstOrNull()
                if (mode == WalkMode.Wander && walker != null) studio.keep(EmakiShelf.Today(today.copy(mode = mode), windows.filterNotNull(), walker), edition)
            }
            if (state.value.remembered != null && state.value.lantern == null) {
                val lantern = studio.lantern(today.isDarkBelow)
                mutable.update { it.copy(lantern = lantern) }
            }
            work = null
        }
    }

    private suspend fun paintWalker(today: InkToday) {
        val isNight = today.night > 0.5
        if (figures == today.paper to isNight) return
        val below = studio.walker(today.paper, isNight = false) ?: return
        val here = (if (isNight) studio.walker(today.paper, isNight = true) else below) ?: return
        // Only in the Journal can they be held.
        val greeting = studio.greeting(today.paper, isNight = false).orEmpty()
        mutable.update { it.copy(here = here, below = below + greeting, lantern = null) }
        figures = today.paper to isNight
    }
}
