// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.walktalkmeditate.pilgrim.core.celestial.SolarHorizon
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkSitting
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * Where somebody sits with Ink on: which water, and its painting for the hour
 * it is.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkSittingPlace.swift`. Android builds the
 * screen anew after another one lay over it, so opening it a second time
 * goes on where the first was cut short.
 */
internal class InkSittingPlace(private val studio: EmakiStudio, private val now: () -> Instant = Instant::now) {
    /**
     * @property sitting known before anything is painted, because the breath needs a place at once.
     * @property walkedAt when the walk whose water this is began. Null at the pond.
     */
    data class State(
        val sitting: InkSitting? = null, val image: Bitmap? = null, val walker: Bitmap? = null, val moon: Bitmap? = null, val walkedAt: Instant? = null,
    ) {
        /** Until there is a painting the words stand on [paper], and at night the land is dark on every paper. */
        fun isDark(paper: InkPaper): Boolean = if (image == null) paper != InkPaper.LIGHT else sitting?.land?.isDarkBelow == true
        fun isDarkAbove(paper: InkPaper): Boolean = if (image == null) paper != InkPaper.LIGHT else sitting?.land?.isDarkAbove == true
    }

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()

    private var here: Pair<Double, Double>? = null
    private var last: EmakiWalk? = null
    private var hemisphere = Hemisphere.Northern
    private var route: List<List<Double>>? = null
    private var hasRead = false
    private var paintedAt = Instant.MIN

    /** What was asked for last. A painting for anything else comes too late. */
    private var wanted: Pair<InkPaper, Double>? = null

    /** [here] is where the walker is now, latitude and longitude. */
    suspend fun open(paper: InkPaper, tall: Double, here: Pair<Double, Double>?) {
        val before = mutable.value
        if (before.image != null && before.sitting?.paper == paper && before.sitting.tall == tall) return
        wanted = paper to tall
        // On another paper it is another painting, and the words are already in another color.
        mutable.update { it.copy(image = null) }
        if (this.here == null) this.here = here
        if (!hasRead) {
            val first = place(paper, tall)
            mutable.update { it.copy(sitting = first) }
            // The breath begins at once, on paper.
            studio.figures(first)?.let { figures -> mutable.update { it.copy(moon = figures.moon) } }
            read()
        }
        paint(place(paper, tall))
    }

    /** Whether the light is another by now. Asked once a minute. */
    suspend fun look() {
        val state = mutable.value
        val sitting = state.sitting ?: return
        if (state.image == null || Duration.between(paintedAt, now()) < PATIENCE) return
        val next = place(sitting.paper, sitting.tall)
        if (next.isAnotherLight(sitting)) paint(next)
    }

    private suspend fun read() {
        val book = try {
            studio.open(now(), evenResting = true).book
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Ink", "Could not read the walks", e)
            null
        }
        // Asked again with the next painting, or somebody with many lakes would sit by the pond.
        if (book == null) return
        hasRead = true
        val water = InkSitting.water(book.walks, here)
        last = book.walks.lastOrNull { it.latitude != null }
        hemisphere = book.wishes.hemisphere
        route = water?.line?.route
        mutable.update { it.copy(walkedAt = water?.start) }
    }

    private suspend fun paint(next: InkSitting) {
        if (mutable.value.image == null) mutable.update { it.copy(sitting = next) }
        val image = studio.image(next) ?: return
        val figures = studio.figures(next) ?: return
        if (wanted != next.paper to next.tall) return
        mutable.update { it.copy(sitting = next, image = image, walker = figures.walker, moon = figures.moon) }
        paintedAt = now()
    }

    private fun place(paper: InkPaper, tall: Double): InkSitting {
        val now = now()
        val latitude = here?.first ?: last?.latitude
        val isSouthern = latitude?.let { it < 0 } ?: (hemisphere == Hemisphere.Southern)
        val sun = here?.let { (latitude, longitude) -> SolarHorizon.altitude(now, latitude, longitude) } ?: InkToday.sun(now, last)
        return InkSitting(
            paper, tall, EmakiAlmanac.dayOfYear(LunationCalendar.lunationContaining(now), isSouthern), sun.roundToInt().toDouble(), route,
        )
    }

    companion object {
        /** The least time between two paintings while the light changes. */
        val PATIENCE: Duration = Duration.ofMinutes(10)
    }
}

/** Holds the painting while another screen lies over the sitting, and lets go of it when the sitting ends. */
@HiltViewModel
internal class InkSittingViewModel @Inject constructor(studio: EmakiStudio) : ViewModel() {
    val place = InkSittingPlace(studio)
}
