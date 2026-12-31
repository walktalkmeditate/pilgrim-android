// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.walktalkmeditate.pilgrim.core.emaki.writeWhole

/**
 * Where the scroll of a walk is kept. The app paints its pictures, and
 * `:tracker`, which posts the walk's notification, finds them here and leaves
 * where the scroll is. The two share nothing but these files.
 *
 * On iPhone it is a part of `InkHomeShelf` (`Pilgrim/Models/Ink/InkHome.swift`).
 * The pictures show no route and no words, and still go with the walk.
 */
internal class InkScrollShelf(private val folder: File) {
    /**
     * What `:tracker` cannot know, because only the app reads the settings.
     *
     * @property paper by day, and [darkPaper] with the phone in the dark. The same twice when a theme is chosen.
     * @property isImperial whether one scene is a mile. `:tracker` reads the units, too, but a walk may begin before it has.
     */
    @Serializable
    data class Look(val paper: InkPaper, val darkPaper: InkPaper, val isImperial: Boolean = false) {
        val papers: List<InkPaper> get() = listOf(paper, darkPaper).distinct()

        fun paper(isDark: Boolean) = if (isDark) darkPaper else paper
    }

    /** Where the scroll of a walk is, so that another process can go on with it. One scene is as long as it was at the beginning. */
    @Serializable
    data class Kept(val walk: Long, val isImperial: Boolean, val scroll: InkScroll.Kept)

    /** The walker's pictures on the scroll. */
    enum class Pose { STANDING, WALKING, SITTING, GREETING }

    data class Picture(val kind: InkTile.Kind, val isMisty: Boolean = false)

    private val walks = File(folder, "Walk")
    private val figures = File(folder, "Figures")
    private val lookFile = File(folder, "look.json")

    // Ink

    /** With Ink off nothing outside the app is painted. */
    val isOn: Boolean get() = lookFile.exists()

    /** Null with Ink off. */
    val look: Look? get() = read(Look.serializer(), lookFile)

    fun show(look: Look) {
        if (look != this.look) write(Look.serializer(), look, lookFile)
    }

    /** Follows the settings for as long as it is called. Null is Ink off. */
    @OptIn(FlowPreview::class)
    suspend fun follow(looks: Flow<Look?>) = looks.debounce(SETTLED_MS).collect { look -> if (look == null) hide() else show(look) }

    /** Ink is off. */
    fun hide() = remove(folder)

    // Pictures. A walk is told by when it began, in milliseconds.

    fun scene(picture: Picture, paper: InkPaper, light: InkHomeLight, walk: Long) =
        File(walks, "$walk/${name(picture.kind)}${if (picture.isMisty) "-mist" else ""}_${name(paper)}_${light.key}.jpg")

    /** The light this scene is painted in that is closest to [light], or null when it is painted in none. */
    fun painted(picture: Picture, paper: InkPaper, light: InkHomeLight, walk: Long): InkHomeLight? =
        InkHomeLight.closest(light.sun, InkHomeLight.entries.filterTo(HashSet()) { scene(picture, paper, it, walk).exists() })

    fun pose(pose: Pose, paper: InkPaper, isNight: Boolean) = File(figures, "${name(pose)}_${name(paper)}_${hour(isNight)}.png")

    fun visitor(visitor: InkTile.Visitor, isNight: Boolean) = File(figures, "${name(visitor)}_${hour(isNight)}.png")

    private fun name(what: Enum<*>) = what.name.lowercase(Locale.ROOT)

    private fun hour(isNight: Boolean) = if (isNight) "night" else "day"

    fun keep(bytes: ByteArray, file: File) = file.writeWhole(bytes)

    fun bitmap(file: File): Bitmap? = if (file.exists()) BitmapFactory.decodeFile(file.path) else null

    /** Only what belongs to this [walk] stays, or nothing. */
    fun tidy(walk: Long?) = walks.list().orEmpty().filter { it != "$walk" }.forEach { remove(File(walks, it)) }

    // Where the scroll is

    private fun keptFile(walk: Long) = File(walks, "$walk/scroll.json")

    /** Null for a walk that has none, or one that cannot be read. */
    fun kept(walk: Long): Kept? = read(Kept.serializer(), keptFile(walk))?.takeIf { it.walk == walk }

    fun keep(kept: Kept) = write(Kept.serializer(), kept, keptFile(kept.walk))

    // Disk

    private fun <T> read(serializer: KSerializer<T>, file: File): T? = try {
        json.decodeFromString(serializer, file.readText())
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun <T> write(serializer: KSerializer<T>, value: T, file: File) = try {
        file.writeWhole(json.encodeToString(serializer, value).toByteArray())
    } catch (e: IOException) {
        Log.w(TAG, "Could not write ${file.name}", e)
    }

    private fun remove(file: File) {
        if (!file.deleteRecursively()) Log.w(TAG, "Could not remove ${file.name}")
    }

    companion object {
        const val FOLDER = "ink_scroll"
        private const val TAG = "InkScrollShelf"

        /** The settings have their defaults for a moment when the process begins, and `:tracker` may be reading. */
        private const val SETTLED_MS = 300L
        private val json = Json { ignoreUnknownKeys = true }
    }
}
