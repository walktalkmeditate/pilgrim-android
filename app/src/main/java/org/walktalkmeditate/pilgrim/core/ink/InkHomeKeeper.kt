// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * Leaves the widget what it needs: the land in its lights, the walker, and a
 * note. Paints only what is missing, one picture at a time while the app is
 * open, so that a visit that is cut short is not for nothing.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkHomeKeeper.swift`. On iPhone the screen
 * tells it when a walk begins. Here a walk may begin and end without one, so
 * it hears of it from the database, in [follow].
 *
 * @param sizes those that are on the home screen.
 * @param reload draws the widget again.
 */
internal class InkHomeKeeper(
    private val shelf: EmakiShelf,
    private val studio: EmakiStudio,
    private val sizes: suspend () -> Set<InkHomeSize>,
    private val reload: suspend () -> Unit,
    private val now: () -> Instant = Instant::now,
) {
    val home: InkHomeShelf = checkNotNull(shelf.home) { "A shelf without a home screen" }

    private val changing = MutableStateFlow(0)

    /** Goes up when the widget would look different. A widget that is being shown already follows it. */
    val changes: StateFlow<Int> = changing.asStateFlow()

    private val asking = MutableStateFlow(0)

    /** Goes up each time somebody is about to add the widget. */
    val asked: StateFlow<Int> = asking.asStateFlow()

    /** Ink may be switched off while a painting is on its way. */
    @Volatile private var isOff = false

    /** Where a walk began. */
    data class Place(val latitude: Double, val longitude: Double)

    /**
     * For as long as the app lives, with or without a screen.
     *
     * @param walks when the walk began that is on now.
     * @param finished changes with the walks that are over, and [place] is where the last of them began.
     */
    suspend fun follow(walks: Flow<Instant?>, isInk: Flow<Boolean>, finished: Flow<Any?>, place: suspend () -> Place?) = coroutineScope {
        launch { combine(finished.distinctUntilChanged(), shelf.forgotten) { _, _ -> }.collect { walked(place()) } }
        launch { walks.distinctUntilChanged().collect(::walk) }
        launch {
            isInk.collect { isOn ->
                isOff = !isOn
                if (isOff) turnOff()
            }
        }
        // The pictures are gone, and the widget still shows one.
        launch { shelf.forgotten.drop(1).collect { change() } }
    }

    /** Draws the widget again. */
    suspend fun change() {
        changing.update { it + 1 }
        reload()
    }

    /** With Ink off the widget has the land that comes with the app, at once. */
    suspend fun turnOff() {
        if (home.change { it.copy(isOn = false) }) change()
    }

    /** With Ink off nothing else says so, and the evening of the land that comes with the app would be that of a clock. */
    private suspend fun walked(place: Place?) {
        val isChanged = home.change {
            if (place == null) return@change it.copy(latitude = null, longitude = null)
            it.copy(latitude = rounded(place.latitude), longitude = rounded(place.longitude), isSouthern = place.latitude < 0)
        }
        if (isChanged) change()
    }

    /** The walker is with their person from [since] until this is called without it. */
    suspend fun walk(since: Instant?) {
        if (home.change { it.copy(walkingSince = since?.toEpochMilli()) }) change()
    }

    /** Somebody is about to add the widget. */
    fun ask() {
        home.change { it.copy(isAsked = true) }
        asking.update { it + 1 }
    }

    /** [papers] are those by day and with the phone in the dark. Whoever calls it decides how long it may go on. */
    suspend fun refresh(roll: EmakiRoll, land: InkLand, papers: Pair<InkPaper, InkPaper>) = withContext(Dispatchers.IO) {
        // A walk is gone, and these are the walks from before.
        if (roll.edition != shelf.edition) return@withContext
        val scene = InkHomeScene.Land.of(roll, land, now())
        val key = EmakiShelf.key(scene) ?: return@withContext
        val all = papers.toList().distinct()
        if (!figures(all, roll.edition)) return@withContext
        val shown = if (home.note.isAsked) InkHomeSize.entries.toSet() else sizes()
        val last = roll.book.walks.lastOrNull { it.latitude != null }
        var isNoted = false
        var isPainted = false
        // The light it is now first, so that the widget changes over soon.
        val first = InkHomeLight.closest(InkToday.sun(now(), last)) ?: InkHomeLight.DAY
        for (light in listOf(first) + (InkHomeLight.entries - first)) {
            // For a size that nobody has put on the home screen yet, day and night are enough to begin with.
            val isBasic = light == InkHomeLight.DAY || light == InkHomeLight.NIGHT
            for (paper in all) for (size in InkHomeSize.entries) {
                if (size !in shown && !isBasic) continue
                val file = home.picture(size, paper.key, light, key)
                if (file.exists()) continue
                val image = studio.image(InkHomeScene(scene, size, paper, light)) ?: return@withContext
                if (!keep(image, Bitmap.CompressFormat.JPEG, file, roll.edition)) return@withContext
                isPainted = true
            }
            // From the first light on there is something to show in every size that is on the home screen.
            if (!isNoted && (shown.isNotEmpty() || isBasic)) {
                note(roll, last, papers, key, scene)
                isNoted = true
            }
        }
        shelf.atHome(roll.edition) { it.tidy(key) }
        if (isPainted) change()
    }

    private suspend fun note(roll: EmakiRoll, last: EmakiWalk?, papers: Pair<InkPaper, InkPaper>, key: String, scene: InkHomeScene.Land) {
        currentCoroutineContext().ensureActive()
        val lanterns = lanterns(roll.book.walks, now())
        val reflections = buildMap { for (size in InkHomeSize.entries) scene.reflection(size)?.let { put(size.key, it) } }
        var isChanged = false
        shelf.atHome(roll.edition) { home ->
            isChanged = home.change { before ->
                if (isOff) return@change before
                before.copy(
                    isOn = true, paper = papers.first.key, darkPaper = papers.second.key, land = key, lanterns = lanterns, reflections = reflections,
                    latitude = last?.latitude?.let(::rounded), longitude = last?.longitude?.let(::rounded),
                    isSouthern = last?.latitude?.let { it < 0 } ?: (roll.book.wishes.hemisphere == Hemisphere.Southern),
                )
            }
        }
        if (isChanged) change()
    }

    /** The walker, their lantern, and the moon in the sky and on the water. They never change, so they are painted once for each paper. */
    private suspend fun figures(papers: List<InkPaper>, edition: Int): Boolean {
        val png = Bitmap.CompressFormat.PNG
        if (!home.moon.exists() && !keep(studio.wholeMoon() ?: return false, png, home.moon, edition)) return false
        if (!home.reflection.exists() && !keep(studio.reflection() ?: return false, png, home.reflection, edition)) return false
        for (paper in papers) for (isNight in listOf(false, true)) {
            fun file(figure: InkHomeShelf.Figure) = home.figure(figure, paper.key, isNight)
            if (InkHomeShelf.Figure.entries.all { file(it).exists() }) continue
            val walker = studio.walker(paper, isNight) ?: return false
            val lantern = studio.lantern(isDark = paper != InkPaper.LIGHT || isNight) ?: return false
            val isKept = keep(walker.first(), png, file(InkHomeShelf.Figure.STANDING), edition) &&
                keep(walker.last(), png, file(InkHomeShelf.Figure.SITTING), edition) && keep(lantern, png, file(InkHomeShelf.Figure.LANTERN), edition)
            if (!isKept) return false
        }
        return true
    }

    /** False when it was not kept, because a walk is gone or the phone is full. */
    private suspend fun keep(image: Bitmap, format: Bitmap.CompressFormat, file: File, edition: Int): Boolean {
        currentCoroutineContext().ensureActive()
        val out = ByteArrayOutputStream()
        return image.compress(format, QUALITY, out) && shelf.atHome(edition) { it.keep(out.toByteArray(), file) }
    }

    companion object {
        private const val QUALITY = 88

        /** To a degree: enough for sunrise, and no more. */
        private fun rounded(degrees: Double) = degrees.roundToInt().toDouble()

        /** The coming two months. By then the app has been open again, or the widget is just without lanterns. */
        fun lanterns(walks: List<EmakiWalk>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Map<String, String> = buildMap {
            val today = now.atZone(zone)
            for (ahead in 0L until 60) {
                val day = today.plusDays(ahead)
                val found = InkRemembered.of(walks, day.toInstant(), zone) ?: continue
                put(InkHomeMoment.day(day.monthValue, day.dayOfMonth), found.walk)
            }
        }
    }
}
