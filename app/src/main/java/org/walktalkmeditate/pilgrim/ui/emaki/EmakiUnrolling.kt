// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.graphics.Bitmap
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPainting
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords

/**
 * What a screen of the Emaki shows. Keeps the painting in front and one on
 * each side, because each takes six megabytes.
 *
 * Ported from `Pilgrim/Scenes/Emaki/EmakiUnrolling.swift:7-93@6b112a5`.
 *
 * @param print makes the picture that is shared, from a painting, its name, and whether the moon has ended.
 */
internal class EmakiUnrolling(
    private val studio: EmakiStudio,
    scope: CoroutineScope,
    private val print: (EmakiPainting, String, Boolean) -> Bitmap,
) {
    enum class Phase { OPENING, OPEN, EMPTY, FAILED }

    /**
     * @property renewals goes up when a walk was archived or deleted
     * elsewhere. Whoever shows a painting asks for it again.
     * @property descriptions by moon, for those that have been in front.
     */
    data class State(
        val phase: Phase = Phase.OPENING,
        val roll: EmakiRoll? = null,
        val paintings: Map<Int, EmakiPainting> = emptyMap(),
        val descriptions: Map<Int, String> = emptyMap(),
        val renewals: Int = 0,
    ) {
        /** Newest first. */
        val leaves: List<EmakiBook.Leaf> = roll?.book?.leaves.orEmpty().reversed()

        /** This moon, or the newest when the scroll no longer has it. */
        fun present(moon: Int?): Int? = moon?.let { roll?.leaf(it)?.moon } ?: leaves.firstOrNull()?.moon

        fun description(moon: Int): String = descriptions[moon] ?: EmakiWords.name(moon)
    }

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()

    init {
        scope.launch {
            studio.shelf.forgotten.drop(1).collect {
                mutable.update { it.copy(paintings = emptyMap(), renewals = it.renewals + 1) }
            }
        }
    }

    /** The roll was read before something was forgotten, and nothing can be painted from it any more. */
    val isStale: Boolean get() = state.value.roll?.let { it.edition != studio.shelf.edition } ?: false

    suspend fun open(now: Instant = Instant.now()) {
        try {
            val roll = studio.open(now)
            val phase = if (roll.book.leaves.isEmpty()) Phase.EMPTY else Phase.OPEN
            mutable.update { it.copy(phase = phase, roll = roll, descriptions = emptyMap()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the walks", e)
            mutable.update { it.copy(phase = Phase.FAILED) }
        }
    }

    /** The moon in front first, then the older one, which is where a walker is heading, then the newer. */
    suspend fun show(moon: Int) {
        if (isStale) open()
        val near = listOf(moon, moon - 1, moon + 1)
        mutable.update { state -> state.copy(paintings = state.paintings.filterKeys { it in near }) }
        for (each in near) if (each !in state.value.paintings) paint(each)
    }

    /** For a page of its own, which cannot count on the scroll beneath it to go on painting. */
    suspend fun look(moon: Int) {
        if (isStale) open()
        if (moon !in state.value.paintings) paint(moon)
    }

    suspend fun paint(moon: Int) {
        val roll = state.value.roll ?: return
        val leaf = roll.leaf(moon) ?: return
        val painting = studio.painting(leaf, roll) ?: return
        if (isStale) return
        mutable.update { it.copy(paintings = it.paintings + (moon to painting)) }
        if (moon in state.value.descriptions) return
        val description = studio.description(leaf, roll)
        if (state.value.roll === roll) mutable.update { it.copy(descriptions = it.descriptions + (moon to description)) }
    }

    /** Written where archiving a walk also deletes it. */
    suspend fun picture(moon: Int): File? {
        val roll = state.value.roll ?: return null
        val leaf = roll.leaf(moon) ?: return null
        val painting = state.value.paintings[moon] ?: return null
        return withContext(Dispatchers.Default) {
            try {
                val name = EmakiWords.name(moon)
                val out = ByteArrayOutputStream()
                print(painting, name, leaf.isFinished).compress(Bitmap.CompressFormat.PNG, 100, out)
                studio.shelf.share(out.toByteArray(), name, roll.edition)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    private companion object {
        const val TAG = "Emaki"
    }
}
