// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.ink.InkBranch
import org.walktalkmeditate.pilgrim.core.ink.InkFloatingLantern
import org.walktalkmeditate.pilgrim.core.ink.InkHangingLantern
import org.walktalkmeditate.pilgrim.core.ink.InkHomeScene
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPainter
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScene
import org.walktalkmeditate.pilgrim.core.ink.InkSitting
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWalker
import org.walktalkmeditate.pilgrim.core.ink.paint
import org.walktalkmeditate.pilgrim.core.ink.paintGreeting
import org.walktalkmeditate.pilgrim.core.ink.reflection
import org.walktalkmeditate.pilgrim.core.ink.wholeMoon

/**
 * Reads, decides and paints, one thing at a time and away from the main
 * thread. Rests while a walk is on.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStudio.swift:24-153@6b112a5`. On iOS
 * work asked for during a walk is refused. Here the end of a walk reaches the
 * summary before it reaches [Sources.resting], so work waits for it instead.
 */
internal class EmakiStudio(
    val shelf: EmakiShelf,
    private val sources: Sources,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    /**
     * @property walks takes the uuids of the archived walks and the walks
     * read before, and hands over each walk as soon as its route is read.
     * @property resting while a walk is on nothing begins, and what was under way stops.
     */
    class Sources(
        val walks: suspend (Set<String>, Map<String, EmakiWalk>, (EmakiWalk) -> Unit) -> List<EmakiWalk>,
        val archived: suspend () -> Set<String>,
        val wishes: suspend () -> EmakiWishes,
        val presence: (String) -> EmakiPhotos.Presence,
        val colors: (String) -> List<List<Double>>?,
        val paint: (EmakiComposition, () -> Boolean) -> EmakiPainting?,
        val resting: StateFlow<Boolean>,
        val paintPage: (InkPage, () -> Boolean) -> Bitmap? = InkPainter::paint,
        val paintScene: (InkScene, Boolean, () -> Boolean) -> Bitmap? = { scene, isBare, isWanted -> InkPainter.paint(scene, isBare, isWanted) },
        val paintToday: (InkToday, Int, () -> Boolean) -> Bitmap? = { today, window, isWanted -> InkPainter.paint(today, window, isWanted) },
        val paintSitting: (InkSitting, () -> Boolean) -> Bitmap? = { sitting, isWanted -> InkPainter.paint(sitting, isWanted) },
        val paintHome: (InkHomeScene, () -> Boolean) -> Bitmap? = { scene, isWanted -> InkPainter.paint(scene, isWanted) },
        val shared: suspend () -> Set<String> = { emptySet() },
        val paintBranch: (InkBranch.Season, Boolean) -> InkBranch.Picture = InkBranch::picture,
    )

    private class Interrupted : Exception()

    private val oneAtATime = Mutex()

    /** Routes never change, so each is read from the database once, and then kept. Null until what was kept is looked up. */
    private var known: Map<String, EmakiWalk>? = null

    /** The walks whose routes are kept, and when they ended. */
    private var kept: Map<String, Instant> = emptyMap()
    private var knownEdition = 0

    /**
     * Does [work] again when a walk stopped it. [evenResting] is for somebody
     * who sits down during a walk, and nothing else.
     */
    private suspend fun <T : Any> atWork(evenResting: Boolean = false, work: suspend (isWanted: () -> Boolean) -> T?): T? = withContext(dispatcher) {
        var result: T?
        do {
            if (!evenResting) sources.resting.first { !it }
            val context = currentCoroutineContext()
            val wasStopped = AtomicBoolean(false)
            val isWanted = { (context.isActive && (evenResting || !sources.resting.value)).also { if (!it) wasStopped.set(true) } }
            result = oneAtATime.withLock { work(isWanted) }
            context.ensureActive()
        } while (result == null && wasStopped.get())
        result
    }

    /** Reads the walks as they are now and decides every moon. */
    suspend fun open(now: Instant = Instant.now(), evenResting: Boolean = false): EmakiRoll =
        checkNotNull(atWork(evenResting) { isWanted -> read(now, isWanted) })

    private fun lookUp(): Map<String, EmakiWalk> = known ?: shelf.routes().also { routes ->
        known = routes
        kept = routes.mapValues { it.value.end }
    }

    private fun remember(walks: Map<String, EmakiWalk>, edition: Int) {
        known = walks
        val whole = walks.filterValues { !it.isReleased }
        val ends = whole.mapValues { it.value.end }
        if (ends == kept) return
        shelf.keep(whole.values, edition)
        kept = ends
    }

    /** Null when a walk stopped it. */
    private suspend fun read(now: Instant, isWanted: () -> Boolean): EmakiRoll? {
        while (isWanted()) {
            val edition = shelf.edition
            if (edition != knownEdition) {
                known = emptyMap()
                kept = emptyMap()
                knownEdition = edition
            }
            val known = lookUp()
            val sofar = known.toMutableMap()
            val walks = try {
                sources.walks(sources.archived(), known) { walk ->
                    sofar[walk.id] = walk
                    if (!isWanted()) throw Interrupted()
                }
            } catch (_: Interrupted) {
                null
            } finally {
                if (edition == shelf.edition) remember(sofar, edition)
            }
            if (walks == null) return null
            // A walk was archived or deleted in the meantime, and may be in here as it was before.
            if (edition != shelf.edition) continue
            remember(walks.associateBy { it.id }, edition)
            val ledger = shelf.ledger()
            val book = EmakiBook(walks, ledger, sources.wishes(), now)
            if (book.ledger != ledger) shelf.keep(book.ledger, edition)
            return EmakiRoll(book, edition, sources.shared(), shelf.colors())
        }
        return null
    }

    /** Null when it cannot be painted, or when [roll] is from before something was forgotten. */
    suspend fun painting(leaf: EmakiBook.Leaf, roll: EmakiRoll): EmakiPainting? = atWork { isWanted ->
        if (!isWanted() || roll.edition != shelf.edition) return@atWork null
        val composition = roll.book.composition(leaf, colors(leaf, roll))
        val key = EmakiShelf.key(composition, leaf.decided.brush) ?: return@atWork null
        val painting = shelf.painting(leaf.moon, key)
            ?: sources.paint(composition, isWanted)?.also { shelf.keep(it, leaf.moon, key, roll.edition) }
        // A walk may have been archived in the meantime, and this would still show its route.
        painting.takeIf { roll.edition == shelf.edition }
    }

    /** Null when it cannot be painted, or when it is from before something was forgotten. */
    suspend fun image(page: InkPage, edition: Int): Bitmap? = atWork { isWanted ->
        if (!isWanted() || edition != shelf.edition) return@atWork null
        val key = EmakiShelf.key(page) ?: return@atWork null
        val image = shelf.image(page, key) ?: sources.paintPage(page, isWanted)?.also { shelf.keep(it, page, key, edition) }
        image.takeIf { edition == shelf.edition }
    }

    /** The colors of photos that were looked at before and can still be seen. */
    suspend fun knownColors(): Map<String, List<List<Double>>> =
        atWork { shelf.colors().filterKeys { sources.presence(it) == EmakiPhotos.Presence.HERE } }.orEmpty()

    /**
     * Null when it is no longer wanted, or there is no memory for it. It is
     * not kept: it takes a moment, and only one is ever looked at.
     */
    suspend fun image(scene: InkScene, isBare: Boolean = false): Bitmap? = atWork { isWanted ->
        try {
            sources.paintScene(scene, isBare, isWanted)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** @property next the walk to go on with, null after the last. */
    class Flowers(val found: Map<String, List<List<Double>>>, val next: Int?)

    /**
     * One window of Path. Null when it is no longer wanted, or there is no
     * memory for it. Only the first of them are kept, for the next
     * start of the app.
     */
    suspend fun image(today: InkToday, window: Int): Bitmap? = atWork { isWanted ->
        try {
            sources.paintToday(today, window, isWanted)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    suspend fun keep(today: EmakiShelf.Today, edition: Int) {
        atWork { shelf.keep(today, edition) }
    }

    /** See [EmakiShelf.today]. Waits for no painting. */
    suspend fun today(paper: InkPaper): EmakiShelf.Today? = withContext(dispatcher) { shelf.today(paper) }

    /**
     * Where somebody sits during a walk. With [figures] the one thing the
     * studio gets up for while it rests. Null when it is no longer wanted, or
     * there is no memory for it.
     */
    suspend fun image(sitting: InkSitting): Bitmap? = atWork(evenResting = true) { isWanted ->
        try {
            sources.paintSitting(sitting, isWanted)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** The [walker] sitting there, and the [moon] on the water. */
    class Figures(val walker: Bitmap, val moon: Bitmap)

    suspend fun figures(sitting: InkSitting): Figures? = atWork(evenResting = true) {
        try {
            Figures(InkWalker.paint(sitting.paper, isNight = sitting.land.night > 0.5).last(), InkPainter.reflection())
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** The land for the home screen, in one light. Null when it is no longer wanted, or there is no memory for it. */
    suspend fun image(home: InkHomeScene): Bitmap? = atWork { isWanted ->
        try {
            sources.paintHome(home, isWanted)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    suspend fun wholeMoon(): Bitmap? = atWork {
        try {
            InkPainter.wholeMoon()
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** The moon as it lies on water. */
    suspend fun reflection(): Bitmap? = atWork {
        try {
            InkPainter.reflection()
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    suspend fun walker(paper: InkPaper, isNight: Boolean): List<Bitmap>? = atWork {
        try {
            InkWalker.paint(paper, isNight)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    suspend fun greeting(paper: InkPaper, isNight: Boolean): List<Bitmap>? = atWork {
        try {
            InkWalker.paintGreeting(paper, isNight)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Null when there is no memory for it. Path does without it then. */
    suspend fun lantern(isDark: Boolean): Bitmap? = atWork {
        try {
            InkFloatingLantern.paint(isDark)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** A page that is not kept, because it is seldom looked at. Null when it is no longer wanted, or there is no memory for it. */
    suspend fun passingImage(page: InkPage, edition: Int): Bitmap? = atWork { isWanted ->
        if (!isWanted() || edition != shelf.edition) return@atWork null
        try {
            sources.paintPage(page, isWanted).takeIf { edition == shelf.edition }
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /**
     * A walk's flowers have the colors of its first photo that is still
     * there. Looking at photos nobody has looked at yet takes a while, so it
     * is done a few at a time, and a painting somebody waits for goes in
     * between. Null when something was forgotten in the meantime.
     */
    suspend fun flowers(roll: EmakiRoll, start: Int): Flowers? = atWork { isWanted ->
        val before = shelf.colors()
        val known = before.toMutableMap()
        val found = mutableMapOf<String, List<List<Double>>>()
        val walks = roll.book.walks
        var looked = 0
        var index = start
        try {
            while (index < walks.size && looked < PHOTOS_AT_ONCE && index < start + 60) {
                if (!isWanted() || roll.edition != shelf.edition) return@atWork null
                val walk = walks[index]
                for (photo in if (walk.isReleased) emptyList() else walk.photos) {
                    if (sources.presence(photo) != EmakiPhotos.Presence.HERE) continue
                    if (photo !in known) {
                        looked += 1
                        sources.colors(photo)?.let { known[photo] = it }
                    }
                    found[photo] = known[photo] ?: continue
                    break
                }
                index += 1
            }
        } finally {
            if (known != before) shelf.keep(known, roll.edition)
        }
        Flowers(found, index.takeIf { it < walks.size })
    }

    /** Paints a page for later, unless it is kept already. */
    suspend fun prepare(page: InkPage, edition: Int) {
        val isKept = withContext(dispatcher) { EmakiShelf.key(page)?.let { shelf.hasPage(page, it) } ?: true }
        if (!isKept) image(page, edition)
    }

    /** Null when there is no memory for it. The Journal does without it then. */
    suspend fun branch(season: InkBranch.Season, isNight: Boolean): InkBranch.Picture? = atWork {
        try {
            sources.paintBranch(season, isNight)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** The paper lantern on the branch, by day and lit. */
    suspend fun hangingLantern(): Pair<Bitmap, Bitmap>? = atWork {
        try {
            InkHangingLantern.paint(isLit = false) to InkHangingLantern.paint(isLit = true)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    companion object {
        const val PHOTOS_AT_ONCE = 6
    }

    /** Looks at the sky of a whole month, too slow for the main thread. */
    suspend fun description(leaf: EmakiBook.Leaf, roll: EmakiRoll): String =
        withContext(dispatcher) { EmakiWords.description(roll.book.composition(leaf) { null }) }

    private fun colors(leaf: EmakiBook.Leaf, roll: EmakiRoll): (String) -> List<List<Double>>? {
        val presence = roll.book.people(leaf).kept.flatMap { it.photos }.distinct().associateWith(sources.presence)
        val before = shelf.colors()
        val everywhere = roll.book.walks.flatMapTo(HashSet()) { it.photos }
        val colors = before.filterKeys { it in everywhere && presence[it] != EmakiPhotos.Presence.DELETED }.toMutableMap()
        val here = presence.filterValues { it == EmakiPhotos.Presence.HERE }.keys
        for (photo in here) if (photo !in colors) sources.colors(photo)?.let { colors[photo] = it }
        if (colors != before) shelf.keep(colors, roll.edition)
        return { photo -> colors[photo].takeIf { photo in here } }
    }
}
