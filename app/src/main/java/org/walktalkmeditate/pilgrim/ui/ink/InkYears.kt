// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkFilm
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkYear

/**
 * The pictures of the years. Each is painted when it is looked at.
 *
 * Ported from `Pilgrim/Models/Ink/InkYears.swift`.
 */
internal class InkYears(private val journal: InkJournal, private val studio: EmakiStudio) {
    /** @property all the years somebody walked in.
     * @property finished the others are still being painted, from the first moon up. */
    data class State(
        val all: List<Int> = emptyList(),
        val years: Map<Int, InkYear> = emptyMap(), val pictures: Map<Int, Bitmap> = emptyMap(),
        val finished: Set<Int> = emptySet(),
    )

    private val mutable = MutableStateFlow(State(all = journal.roll?.book?.let { InkYear.years(it) }.orEmpty()))
    val state: StateFlow<State> = mutable.asStateFlow()
    private var edition = journal.roll?.edition

    suspend fun look(number: Int, paper: InkPaper) {
        val roll = journal.roll ?: return
        if (roll.edition != edition) {
            // A walk is gone, and it may be in here.
            edition = roll.edition
            mutable.value = State(all = InkYear.years(roll.book))
        }
        if (number in state.value.finished) return
        val year = withContext(Dispatchers.Default) { InkYear.of(number, roll, journal.colors) } ?: return
        // They are large, and nobody sees more than one and its neighbors.
        fun isNear(other: Int) = abs(other - number) <= 1
        mutable.update {
            it.copy(years = it.years + (number to year), pictures = it.pictures.filterKeys(::isNear), finished = it.finished.filterTo(mutableSetOf(), ::isNear))
        }
        val pages = mutableListOf<Bitmap>()
        for (page in year.pages(paper)) {
            pages += studio.passingImage(page, roll.edition) ?: return
            val picture = withContext(Dispatchers.Default) {
                try {
                    InkYear.joined(pages, year.height, paper)
                } catch (_: OutOfMemoryError) {
                    null
                }
            } ?: return
            mutable.update { it.copy(pictures = it.pictures + (number to picture)) }
        }
        mutable.update { it.copy(finished = it.finished + number) }
    }

    /** The walker for the film, painted when somebody first wants to see one. */
    private val figures = mutableMapOf<InkPaper, List<Bitmap>>()

    suspend fun film(context: Context, number: Int, paper: InkPaper, words: String?): InkFilmPainter? {
        val now = state.value
        val year = now.years[number] ?: return null
        val picture = now.pictures[number]?.takeIf { number in now.finished } ?: return null
        val walker = figures[paper] ?: ((studio.walker(paper, isNight = false) ?: return null) + (studio.greeting(paper, isNight = false) ?: return null)).also { figures[paper] = it }
        return withContext(Dispatchers.Default) {
            try {
                InkFilmPainter(context, InkFilm(year), picture, walker, paper, words)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    /** Null when it could not be written, or a walk has gone in the meantime. */
    suspend fun file(context: Context, painter: InkFilmPainter, onPart: (Double) -> Unit): File? {
        val edition = journal.roll?.edition ?: return null
        val passing = File(context.cacheDir, "film-${UUID.randomUUID()}.mp4")
        if (!InkFilmWriter.write(painter, passing, onPart = onPart)) return null
        return studio.shelf.shareFilm(passing, "Pilgrim ${painter.film.year.year}", edition)
    }

    /** Written where archiving a walk also deletes it. The words are the walker's to add. */
    suspend fun file(context: Context, number: Int, paper: InkPaper, words: Pair<String, String>?): File? {
        val roll = journal.roll ?: return null
        val picture = state.value.pictures[number]?.takeIf { number in state.value.finished } ?: return null
        return withContext(Dispatchers.Default) {
            try {
                val out = ByteArrayOutputStream()
                InkYearPrint.image(context, picture, paper, words).compress(Bitmap.CompressFormat.PNG, 100, out)
                studio.shelf.share(out.toByteArray(), "Pilgrim $number", roll.edition)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
}

/** The still picture of a year that leaves the phone: the painting on its paper, and words only when the walker wants them. */
internal object InkYearPrint {
    const val MARGIN = 60
    const val WORDS = 210

    fun image(context: Context, picture: Bitmap, paper: InkPaper, words: Pair<String, String>?): Bitmap {
        val image = createBitmap(picture.width + MARGIN * 2, picture.height + MARGIN + (if (words == null) MARGIN else WORDS))
        val canvas = Canvas(image)
        canvas.drawColor(InkColors.paper(paper).toArgb())
        canvas.drawBitmap(picture, MARGIN.toFloat(), MARGIN.toFloat(), null)
        val (title, line) = words ?: return image
        val top = (MARGIN + picture.height).toFloat()
        fun draw(text: String, font: Int, weight: Int, size: Float, color: Int, y: Float) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.create(ResourcesCompat.getFont(context, font), weight, false)
                textSize = size
                this.color = color
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(text, image.width / 2f, y - paint.ascent(), paint)
        }
        draw(title, R.font.cormorant_garamond_variable, 600, 76f, InkColors.ink(paper).toArgb(), top + 28)
        draw(line, R.font.lato_regular, 400, 30f, InkColors.quiet(paper).toArgb(), top + 126)
        return image
    }
}
