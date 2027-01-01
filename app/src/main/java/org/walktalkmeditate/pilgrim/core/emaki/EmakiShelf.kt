// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.walktalkmeditate.pilgrim.core.ink.InkHomeScene
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPainter
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar

/**
 * Keeps pictures, photo colors and the ledger on disk, and forgets them when
 * a walk goes. A picture holds the shapes of routes, so it is as private as
 * they are.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiShelf.swift:8-196@6b112a5`. Android
 * has no way to delete every walk at once, so there is no way to forget
 * everything either.
 */
class EmakiShelf internal constructor(
    internal val folder: File,
    private val ledgerFile: EmakiLedgerFile,
    /** The home screen shows the same routes. */
    internal val home: InkHomeShelf? = null,
) {
    private val lock = Any()

    @Volatile
    private var forgettings = 0
    private val forgetting = MutableStateFlow(0)
    private var isForgetting = false

    /** Goes up whenever something is forgotten. Work begun in an earlier edition may still hold it, so it is not kept. */
    internal val edition: Int get() = forgettings

    /** The [edition], but only once the files are gone. Whoever shows a painting follows it. */
    internal val forgotten: StateFlow<Int> = forgetting.asStateFlow()

    // Pictures

    internal fun painting(moon: Int, key: String): EmakiPainting? {
        val bytes = try {
            file(moon, key).readBytes()
        } catch (_: IOException) {
            return null
        }
        if (bytes.size <= EmakiOwnerMap.BYTE_COUNT) return null
        val owners = EmakiOwnerMap.from(bytes.copyOf(EmakiOwnerMap.BYTE_COUNT)) ?: return null
        val image = try {
            BitmapFactory.decodeByteArray(bytes, EmakiOwnerMap.BYTE_COUNT, bytes.size - EmakiOwnerMap.BYTE_COUNT)
        } catch (_: OutOfMemoryError) {
            null
        }
        return image?.let { EmakiPainting(it, owners) }
    }

    internal fun keep(painting: EmakiPainting, moon: Int, key: String, edition: Int) {
        val picture = encoded(painting.image) ?: return
        write(painting.owners.bytes() + picture, file(moon, key), edition) { removePictures(setOf(moon)) }
    }

    private fun file(moon: Int, key: String) = File(folder, "${moon}_$key")

    private fun encoded(image: Bitmap): ByteArray? {
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val out = ByteArrayOutputStream()
        return if (image.compress(format, QUALITY, out)) out.toByteArray() else null
    }

    // Pages of the Journal

    private val pagesFolder = File(folder, PAGES)

    private fun file(page: InkPage, key: String) = File(pagesFolder, "${page.number}_${page.paper.name}_$key")

    internal fun hasPage(page: InkPage, key: String): Boolean = file(page, key).exists()

    internal fun image(page: InkPage, key: String): Bitmap? {
        val file = file(page, key)
        return try {
            if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /**
     * Takes the place of whatever this page looked like before on the same
     * paper. The other papers are kept, or a phone that goes dark in the
     * evening would paint everything twice a day.
     */
    internal fun keep(image: Bitmap, page: InkPage, key: String, edition: Int) {
        val out = ByteArrayOutputStream()
        if (!image.compress(Bitmap.CompressFormat.JPEG, PAGE_QUALITY, out)) return
        write(out.toByteArray(), file(page, key), edition) { removePages { number, paper -> number == page.number && paper == page.paper.name } }
    }

    /** The land got shorter, or the pages above were painted for more walks than there are. */
    internal fun removePages(from: Int) {
        synchronized(lock) { removePages { number, _ -> number >= from } }
    }

    private fun removePages(isGone: (number: Int, paper: String) -> Boolean) {
        for (name in pagesFolder.list().orEmpty()) {
            val parts = name.split('_')
            val number = parts.first().toIntOrNull() ?: continue
            if (parts.size == 3 && isGone(number, parts[1])) remove(File(pagesFolder, name))
        }
    }

    // Path

    /**
     * Path's last painting on one paper.
     *
     * @property walker standing, by the light of Path.
     */
    internal class Today(val today: InkToday, val windows: List<Bitmap>, val walker: Bitmap)

    /** With the pages, because it shows the same walks and must go when they go. */
    private fun todayFile(paper: InkPaper) = File(pagesFolder, "today_${paper.name}")

    internal fun today(paper: InkPaper): Today? = try {
        DataInputStream(todayFile(paper).readBytes().inputStream()).use { file ->
            fun part() = ByteArray(file.readInt()).also(file::readFully)
            fun picture() = part().let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: throw IOException("Not a picture")
            if (file.readInt() != InkPainter.BRUSH) return null
            val today = Json.decodeFromString(InkToday.serializer(), part().decodeToString())
            Today(today, walker = picture(), windows = List(file.readInt()) { picture() })
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    /** In one file, so that none of it can be from another hour. */
    internal fun keep(today: Today, edition: Int) {
        val out = ByteArrayOutputStream()
        val file = DataOutputStream(out)
        fun put(part: ByteArray) {
            file.writeInt(part.size)
            file.write(part)
        }
        file.writeInt(InkPainter.BRUSH)
        put(Json.encodeToString(InkToday.serializer(), today.today).toByteArray())
        // The walker has nothing around them, and the last window ends in nothing.
        put(encoded(today.walker) ?: return)
        file.writeInt(today.windows.size)
        for (window in today.windows) put(encoded(window) ?: return)
        write(out.toByteArray(), todayFile(today.today.paper), edition)
    }

    // Photo colors

    private val colorsFile = File(folder, "colors.json")

    /** By photo. Kept because a photo that has moved to the cloud may not be readable again. */
    internal fun colors(): Map<String, List<List<Double>>> = try {
        Json.decodeFromString(colorsFormat, colorsFile.readText())
    } catch (_: IOException) {
        emptyMap()
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }

    internal fun keep(colors: Map<String, List<List<Double>>>, edition: Int) {
        write(Json.encodeToString(colorsFormat, colors).toByteArray(), colorsFile, edition)
    }

    // Routes

    private val routesFile = File(folder, "routes")

    /** What the paintings need of each route, by walk. Without it every start would read every point of every walk. */
    internal fun routes(): Map<String, EmakiWalk> = try {
        DataInputStream(routesFile.readBytes().inputStream()).use { file ->
            if (file.readInt() != EmakiLine.VERSION) return emptyMap()
            List(file.readInt()) { EmakiRoutes.read(file) }.associateBy { it.id }
        }
    } catch (_: IOException) {
        emptyMap()
    } catch (_: RuntimeException) {
        // A broken file may promise anything.
        emptyMap()
    } catch (_: OutOfMemoryError) {
        emptyMap()
    }

    internal fun keep(routes: Collection<EmakiWalk>, edition: Int) {
        val out = ByteArrayOutputStream()
        val file = DataOutputStream(out)
        file.writeInt(EmakiLine.VERSION)
        file.writeInt(routes.size)
        routes.forEach { EmakiRoutes.write(it, file) }
        synchronized(lock) {
            if (!isForgetting) write(out.toByteArray(), routesFile, edition)
        }
    }

    // Pictures to share

    /** Where a picture waits for the share sheet, so that it is forgotten with the others. Null when it could not be written. */
    internal fun share(png: ByteArray, name: String, edition: Int): File? {
        val file = File(folder, "$SHARED/$name.png")
        return file.takeIf { write(png, it, edition) }
    }

    /** Where a film is written. One that was left half finished goes now, and all of them when a walk is forgotten. */
    internal fun placeForFilm(): File {
        val films = File(folder, FILMS)
        synchronized(lock) { remove(films) }
        films.mkdirs()
        return File(films, "${UUID.randomUUID()}.mp4")
    }

    /** Takes a film that was written elsewhere in the meantime. Null when a walk has gone since then, and the film with it. */
    internal fun shareFilm(film: File, name: String, edition: Int): File? = synchronized(lock) {
        val file = File(folder, "$SHARED/$name.mp4")
        if (edition != forgettings) {
            film.delete()
            return null
        }
        file.parentFile?.mkdirs()
        file.delete()
        file.takeIf { film.renameTo(it) }
    }

    // The home screen

    /** Does [work] unless something was forgotten since [edition]. What it leaves there could still show it. */
    internal fun atHome(edition: Int, work: (InkHomeShelf) -> Unit): Boolean = synchronized(lock) {
        val home = home?.takeIf { edition == forgettings } ?: return false
        attempt { work(home) }
    }

    // Ledger

    internal fun ledger(): EmakiLedger = ledgerFile.read()

    internal fun keep(ledger: EmakiLedger, edition: Int) {
        synchronized(lock) {
            if (edition == forgettings) attempt { ledgerFile.write(ledger) }
        }
    }

    // Forgetting

    /**
     * Call it before walks go from the database. Should the app end before
     * [forget], their routes would be back at the next start, and no reading
     * that is still on its way may keep them again. At worst all are read
     * once more.
     */
    fun willForget() {
        synchronized(lock) {
            isForgetting = true
            remove(routesFile)
        }
    }

    /**
     * Call it once the database no longer has what these walks held, and an
     * archived walk is marked as such. [dates] are when they began, and
     * [photos] those that went with them.
     */
    fun forget(dates: Collection<Instant>, photos: Set<String> = emptySet()) {
        synchronized(lock) {
            isForgetting = false
            if (dates.isEmpty()) return
            forgettings += 1
            removePictures(dates.mapTo(HashSet()) { LunationCalendar.lunationContaining(it).index })
            val before = colors()
            val left = before - photos
            if (left != before) {
                remove(colorsFile)
                attempt { colorsFile.writeWhole(Json.encodeToString(colorsFormat, left).toByteArray()) }
            }
            remove(File(folder, SHARED))
            remove(File(folder, FILMS))
            remove(routesFile)
            // One page can show walks of several moons, and without a walk the land above it lies elsewhere.
            remove(pagesFolder)
            home?.forget()
            forgetting.value = forgettings
        }
    }

    private fun removePictures(moons: Set<Int>) {
        folder.list().orEmpty().filter { it.substringBefore('_').toIntOrNull() in moons }.forEach { remove(File(folder, it)) }
    }

    // Disk

    private fun write(bytes: ByteArray, file: File, edition: Int, before: () -> Unit = {}): Boolean = synchronized(lock) {
        if (edition != forgettings) return false
        before()
        attempt { file.writeWhole(bytes) }
    }

    private fun remove(file: File) {
        if (!file.deleteRecursively()) Log.w(TAG, "Could not remove ${file.name}")
    }

    private fun attempt(work: () -> Unit): Boolean = try {
        work()
        true
    } catch (e: IOException) {
        Log.w(TAG, "Could not write", e)
        false
    }

    internal companion object {
        private const val TAG = "EmakiShelf"
        private const val QUALITY = 90

        /** Also in `res/xml/file_paths.xml`. */
        const val FOLDER = "emaki"
        const val SHARED = "shared"
        const val FILMS = "films"
        const val PAGES = "ink"
        private const val PAGE_QUALITY = 88

        private val colorsFormat = MapSerializer(String.serializer(), ListSerializer(ListSerializer(Double.serializer())))

        /** Changes with anything that would change the picture. Null when the composition cannot be painted. */
        fun key(composition: EmakiComposition, brush: Int): String? = key(EmakiComposition.serializer(), composition, brush)

        /** Changes with anything that would change the page. */
        fun key(page: InkPage): String? = key(InkPage.serializer(), page, InkPainter.BRUSH)

        /** Changes with anything that would change the land on the home screen. */
        internal fun key(land: InkHomeScene.Land): String? = key(InkHomeScene.Land.serializer(), land, InkPainter.BRUSH)

        private fun <T> key(serializer: KSerializer<T>, value: T, brush: Int): String? {
            val text = try {
                Json.encodeToString(serializer, value)
            } catch (_: IllegalArgumentException) {
                return null
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            return "$brush-" + hash.take(12).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        }
    }
}
