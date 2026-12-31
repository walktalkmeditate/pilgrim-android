// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkHomeScene
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkSitting
import org.walktalkmeditate.pilgrim.core.ink.InkToday

/** A shelf in a folder of its own. */
internal class EmakiSampleShelf(private val root: File) {
    val shelf = EmakiShelf(File(root, "pictures"), EmakiLedgerFile(File(root, "ledger.json")), InkHomeShelf(File(root, "home")))

    /** File names, each beginning with its moon. */
    val pictures: List<String> get() = shelf.folder.list().orEmpty().filter { '_' in it }.sorted()

    /** Every file, wherever it is. */
    val files: List<File> get() = root.walk().filter { it.isFile }.toList()
}

/** A small painting whose upper left corner is the first walk's. */
internal fun samplePainting(): EmakiPainting {
    val image = Bitmap.createBitmap(100, 150, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 90, 60)) }
    val owners = EmakiOwnerMap()
    for (row in 0 until 20) for (column in 0 until 20) owners.claim(column, row, EmakiOwner.Walk(0))
    return EmakiPainting(image, owners)
}

/** A studio with made-up walks, and a painter that takes no time (`UnitTests/Emaki/EmakiStudioFakes.swift:5@6b112a5`). */
internal class EmakiStudioFakes(root: File) {
    val files = EmakiSampleShelf(root)
    val shelf get() = files.shelf
    var walks: List<EmakiWalk> = emptyList()
    var archived: Set<String> = emptySet()
    var wishes = EmakiWishes()

    /** Photos on the phone, and whether they can be read. */
    var photos: Map<String, Boolean> = emptyMap()
    var seesPhotos = true

    /** The reading stops once it has read this many. */
    var interruption: Int? = null
    /** The phone has no memory for a painting. */
    var fails = false
    var whileReading: () -> Unit = {}

    /** How long each reading takes in milliseconds, by its number. The database lets another begin in the meantime. */
    var readingTimes: Map<Int, Long> = emptyMap()
    var paintBranch: () -> InkBranch.Picture = { samplePainting().image.let { InkBranch.Picture(it, it) } }
    var whilePainting: () -> Unit = {}
    val resting = MutableStateFlow(false)
    var readings = 0
        private set
    val painted = mutableListOf<EmakiComposition>()
    val pages: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf<Int>())

    /** Windows of Path, in the order they were painted. */
    val windows: MutableList<Pair<InkToday, Int>> = java.util.Collections.synchronizedList(mutableListOf<Pair<InkToday, Int>>())

    /** Single walks, and whether they were painted without what they brought. */
    val scenes: MutableList<Boolean> = java.util.Collections.synchronizedList(mutableListOf<Boolean>())

    /** Places to sit, in the order they were painted. */
    val sittings: MutableList<InkSitting> = java.util.Collections.synchronizedList(mutableListOf<InkSitting>())

    /** Lands for the home screen, in the order they were painted. */
    val homes: MutableList<InkHomeScene> = java.util.Collections.synchronizedList(mutableListOf<InkHomeScene>())

    /** How long one of the places to sit takes in milliseconds, on the studio's own thread. */
    @Volatile var sittingTime = 0L
    val known = mutableListOf<Int>()
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)

    fun studio() = EmakiStudio(
        shelf,
        EmakiStudio.Sources(
            walks = { _, before, keep ->
                readings += 1
                known += before.size
                val read = walks
                readingTimes[readings]?.let { delay(it) }
                whileReading()
                read.take(interruption ?: 0).forEach(keep)
                if (interruption != null) throw CancellationException("stopped")
                read
            },
            archived = { archived },
            wishes = { wishes },
            presence = { photo ->
                when {
                    !seesPhotos -> EmakiPhotos.Presence.HIDDEN
                    photo in photos -> EmakiPhotos.Presence.HERE
                    else -> EmakiPhotos.Presence.DELETED
                }
            },
            colors = { photo -> if (photos[photo] == true) listOf(listOf(200.0, 80.0, 90.0), listOf(250.0, 220.0, 60.0)) else null },
            paint = { composition, isWanted ->
                painted += composition
                whilePainting()
                if (isWanted() && !fails) samplePainting() else null
            },
            resting = resting,
            paintScene = { _, isBare, isWanted ->
                scenes += isBare
                if (isWanted() && !fails) samplePainting().image else null
            },
            paintToday = { today, window, isWanted ->
                windows += today to window
                whilePainting()
                if (isWanted() && !fails) samplePainting().image else null
            },
            paintSitting = { sitting, isWanted ->
                sittings += sitting
                Thread.sleep(sittingTime)
                if (isWanted() && !fails) samplePainting().image else null
            },
            paintHome = { home, isWanted ->
                homes += home
                whilePainting()
                if (isWanted() && !fails) samplePainting().image else null
            },
            paintPage = { page, isWanted ->
                pages += page.number
                whilePainting()
                if (isWanted() && !fails) samplePainting().image else null
            },
            paintBranch = { _, _ -> paintBranch() },
        ),
        dispatcher,
    )

    /**
     * For the end of a test that leaves a screen painting. The temporary
     * folder is deleted next, and a picture still being kept would find its
     * files gone from under it.
     */
    fun rest() {
        resting.value = true
        runBlocking { withContext(dispatcher) {} }
    }
}
