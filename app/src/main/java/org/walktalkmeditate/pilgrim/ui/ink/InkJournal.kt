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
    private var readings = 0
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
            // Another reading began after this one and knows more, even when it finished first.
            if (reading == readings) {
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
        val reading = readings
        val before = state.value
        val colors = colors
        val (land, changed) = withContext(Dispatchers.Default) {
            val land = InkLand.of(roll.book, stretch, roll.shared, colors)
            land to before.images.keys.filterTo(HashSet()) { number ->
                before.land == null || number >= min(before.land.pageCount, land.pageCount) ||
                    before.land.page(number, before.paper) != land.page(number, before.paper)
            }
        }
        // Laid out on another thread, and a newer reading may be there by now.
        if (reading != readings) return
        this.roll = roll
        // A new walk moves nothing below it, so the pages from before are nearly right until they are painted again.
        mutable.update { now ->
            now.copy(
                phase = if (land.places.isEmpty()) Phase.EMPTY else Phase.OPEN, land = land, edition = roll.edition,
                images = if (now.paper == before.paper) now.images.filterKeys { it in before.images && it < land.pageCount } else emptyMap(),
            )
        }
        old = (old + changed).intersect(state.value.images.keys)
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
        val asked = mutableSetOf<Int>()
        while (true) {
            val bare = wanted().firstOrNull { it !in state.value.images && it !in asked }
            val number = wanted().firstOrNull { (it !in state.value.images || it in old) && it !in failed }
            if (bare != null) {
                asked += bare
                val last = studio.lastImage(land.page(bare, paper), edition)
                if (last == null || bare !in wanted()) continue
                mutable.update { it.copy(images = it.images + (bare to last.image)) }
                if (last.isCurrent) old -= bare else old += bare
            } else if (number != null) {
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
