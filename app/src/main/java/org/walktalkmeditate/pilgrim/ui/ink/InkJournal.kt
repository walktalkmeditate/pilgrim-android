// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import android.util.Log
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScene

/**
 * What the painted Journal shows. Keeps the pages near the screen, and paints
 * the others while nobody waits for one. Call it from the main thread.
 *
 * Ported from `Pilgrim/Models/Ink/InkJournal.swift`.
 */
internal class InkJournal(private val studio: EmakiStudio, private val scope: CoroutineScope) {
    enum class Phase { OPENING, OPEN, EMPTY, FAILED }

    data class State(
        val phase: Phase = Phase.OPENING,
        val land: InkLand? = null,
        val images: Map<Int, Bitmap> = emptyMap(),
        val paper: InkPaper = InkPaper.LIGHT,
        /** Another one means that the walks were read again because one is gone. */
        val edition: Int = 0,
    )

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()

    private var stretch = 1.0
    /** How often the walks were asked for, and the latest of those whose answer is shown. */
    private var readings = 0
    private var answered = 0
    private var isClosed = false

    /** Nobody looks at the land. It may still be read and laid out, for the home screen, but no page of it is painted. */
    private var isResting = false
    var roll: EmakiRoll? = null
        private set

    /** Two colors for the photos whose flowers grow on the land, the walk whose photos come next, and those seen on the way. */
    var colors: Map<String, List<List<Double>>> = emptyMap()
        private set
    private var hasColors = false
    private var photosFrom: Int? = 0
    private var seen: Map<String, List<List<Double>>> = emptyMap()

    /** Pages that show what the land was before. They stay until they are painted again, so that nobody looks at bare paper. */
    private var old: Set<Int> = emptySet()

    /** Null until the screen has said what it shows. Before that the wrong end of the land would be painted first. */
    private var shown: IntRange? = null
    private var work: Job? = null

    init {
        scope.launch {
            // A page may still show the walk that is gone.
            studio.shelf.forgotten.drop(1).collect {
                mutable.update { it.copy(images = emptyMap()) }
                colors = emptyMap()
                hasColors = false
                old = emptySet()
                if (!isClosed) open()
            }
        }
    }

    /** Ink is off, and nothing of the land is kept. */
    fun close() {
        isClosed = true
        rest()
        readings += 1
        answered = readings
        shown = null
        roll = null
        mutable.update { State(paper = it.paper) }
    }

    suspend fun open(now: Instant = Instant.now()) {
        isClosed = false
        readings += 1
        val reading = readings
        try {
            val roll = studio.open(now)
            val known = if (hasColors) colors else studio.knownColors()
            // A reading that began later knows more, even when it finished first. Nobody waits for one that is still on its way.
            if (reading > answered) {
                answered = reading
                if (!hasColors) colors = known
                hasColors = true
                photosFrom = 0
                seen = emptyMap()
                layOut(roll)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the walks", e)
            if (reading == readings) mutable.update { it.copy(phase = Phase.FAILED) }
        }
    }

    private suspend fun layOut(roll: EmakiRoll) {
        val reading = answered
        val before = state.value
        val colors = colors
        val (land, kept) = withContext(Dispatchers.Default) {
            val land = InkLand.of(roll.book, stretch, roll.shared, colors)
            // A page on which nothing moved is nearly right until it is painted again. The others would have water under the wrong words.
            land to before.images.keys.mapNotNull { number ->
                if (before.land == null || number >= min(before.land.pageCount, land.pageCount)) return@mapNotNull null
                val was = before.land.page(number, before.paper)
                val page = land.page(number, before.paper)
                if (page == was) number to false else if (page.holds(was)) number to true else null
            }.toMap()
        }
        // Laid out on another thread, and a newer reading may be there by now.
        if (reading != answered) return
        this.roll = roll
        mutable.update { now ->
            now.copy(
                phase = if (land.places.isEmpty()) Phase.EMPTY else Phase.OPEN, land = land, edition = roll.edition,
                images = if (now.paper == before.paper) now.images.filterKeys { it in kept } else emptyMap(),
            )
        }
        old = state.value.images.keys.filterTo(HashSet()) { it in old || kept[it] == true }
        withContext(Dispatchers.IO) { studio.shelf.removePages(from = land.pageCount) }
        restart()
    }

    fun use(paper: InkPaper, stretch: Double = 1.0) {
        if (paper != state.value.paper) {
            mutable.update { it.copy(paper = paper, images = emptyMap()) }
            restart()
        }
        if (stretch != this.stretch) {
            this.stretch = stretch
            // Everything lies elsewhere now.
            work?.cancel()
            mutable.update { it.copy(images = emptyMap()) }
            val roll = roll ?: return
            scope.launch { layOut(roll) }
        }
    }

    /** One walk with a painting of its own. Null when it is no longer on the land. */
    fun scene(walk: String): InkScene? {
        val land = state.value.land ?: return null
        return InkScene.of(walk, roll ?: return null, land, state.value.paper)
    }

    suspend fun image(scene: InkScene): Bitmap? = studio.image(scene)

    /**
     * Called while scrolling, with the pages that can be seen. Whatever is
     * under way is finished first, because a page thrown away with every step
     * would leave the land bare for as long as the scrolling lasts.
     */
    fun show(pages: IntRange) {
        if (pages == shown && work != null) return
        shown = pages
        val near = wanted().toSet()
        mutable.update { state -> state.copy(images = state.images.filterKeys { it in near }) }
        old = old intersect near
        if (work == null) restart()
    }

    fun resume() {
        isResting = false
        if (work == null) restart()
    }

    /** Until [resume], whatever is opened or shown in between. */
    fun rest() {
        isResting = true
        work?.cancel()
        work = null
    }

    private fun wanted(): List<Int> {
        val count = state.value.land?.pageCount ?: 0
        val shown = shown
        if (count == 0 || shown == null) return emptyList()
        val middle = (shown.first + shown.last) / 2
        return (max(0, shown.first - MARGIN)..min(count - 1, max(0, shown.last + MARGIN)))
            .sortedWith(compareBy({ if (it in shown) 0 else 1 }, { abs(it - middle) }, { it }))
    }

    private fun restart() {
        work?.cancel()
        work = if (shown == null || isResting) null else scope.launch { paint() }
    }

    private suspend fun paint() {
        val land = state.value.land ?: return
        val paper = state.value.paper
        val edition = roll?.edition ?: return
        // Oldest last, because the Journal opens at the newest.
        val later = (0 until land.pageCount).toMutableList()
        val failed = mutableSetOf<Int>()
        while (true) {
            // What is on the screen first, and there and elsewhere bare paper before what is only not new.
            val due = wanted().filter { it !in failed && (it !in state.value.images || it in old) }
            val inView = due.filter { number -> shown?.let { number in it } == true }
            val number = inView.firstOrNull { it !in state.value.images } ?: inView.firstOrNull() ?: due.firstOrNull { it !in state.value.images } ?: due.firstOrNull()
            if (number != null) {
                val image = studio.image(land.page(number, paper), edition)
                if (image == null) {
                    failed += number
                } else if (number in wanted()) {
                    mutable.update { it.copy(images = it.images + (number to image)) }
                    old -= number
                }
            } else if (photosFrom != null) {
                // Whoever opens the Journal sees the land first, and then the flowers come up.
                val roll = roll ?: return
                val looked = studio.flowers(roll, photosFrom ?: 0) ?: return
                seen = seen + looked.found
                photosFrom = looked.next
                if (looked.next == null && seen != colors) {
                    colors = seen
                    // It begins to paint anew, and this work would be thrown away with it.
                    scope.launch { layOut(roll) }
                    return
                }
            } else {
                studio.prepare(land.page(later.removeLastOrNull() ?: break, paper), edition)
            }
        }
        work = null
    }

    companion object {
        private const val TAG = "Ink"

        /** Pages kept on each side of those on screen, so that none comes into view unpainted. */
        const val MARGIN = 2
    }
}
