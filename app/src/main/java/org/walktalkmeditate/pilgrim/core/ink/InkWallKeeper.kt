// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio

/**
 * Paints the wallpaper, and keeps the last painting on disk so that a new
 * process has it at once. The same for the wallpaper and for its preview.
 */
internal class InkWallKeeper(
    private val shelf: EmakiShelf, private val studio: EmakiStudio, private val now: () -> Instant = Instant::now, private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val home = checkNotNull(shelf.home) { "A shelf without a home screen" }

    /** Goes up once the pictures of a walk that is gone are gone too. */
    val forgotten: StateFlow<Int> get() = shelf.forgotten

    /** A walk is gone, and [painting] may show it. */
    fun isForgotten(painting: InkWallPainting): Boolean = painting.edition != shelf.edition

    /** The walks as they were read last. They are read again only for another [walks], after a walk was forgotten, and on another day. */
    private class Read(val land: InkWallLand, val walks: Any?, val edition: Int, val day: LocalDate, val isBare: Boolean = false)

    private val reading = Mutex()

    @Volatile private var read: Read? = null

    /** What is painted of the page that is under way. Many look at their home screen for a second only, and the next look goes on from here. */
    private class Begun(val today: InkToday, val edition: Int, val windows: List<Bitmap>)

    @Volatile private var begun: Begun? = null

    /** The wallpaper and its preview want the same page, and it is painted for both. */
    private val brush = Mutex()

    /** For as long as the app lives. Nothing here keeps the route of a walk that is gone. */
    suspend fun follow(): Unit = forgotten.collect {
        read?.let { if (it.edition != shelf.edition) read = null }
        begun?.let { if (it.edition != shelf.edition) begun = null }
    }

    @Serializable
    private data class Note(val land: InkWallLand, val paper: InkPaper, val hour: InkWallLand.Hour, val brush: Int = InkPainter.BRUSH)

    /** What was painted last for this page, on whatever paper and at whatever hour. */
    suspend fun kept(page: InkWallPage): InkWallPainting? = kept(page) { true }

    private suspend fun kept(page: InkWallPage, isWanted: (Note) -> Boolean): InkWallPainting? = withContext(Dispatchers.IO) {
        val edition = shelf.edition
        try {
            val bytes = home.wall(page.tall).readBytes()
            val input = DataInputStream(bytes.inputStream())
            val note = Json.decodeFromString(Note.serializer(), input.readUTF8())
            if (note.brush != InkPainter.BRUSH || !isWanted(note)) return@withContext null
            val from = bytes.size - input.available()
            val image = BitmapFactory.decodeByteArray(bytes, from, input.available()) ?: return@withContext null
            image.setHasAlpha(false)
            image.prepareToDraw()
            InkWallPainting(image, note.land.today(page.room, note.paper, note.hour), note.land, edition).takeIf { edition == shelf.edition }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** For somebody who is about to choose it. */
    suspend fun prepare(page: InkWallPage, paper: InkPaper) {
        if (!home.wall(page.tall).exists()) painting(page, paper, walks = null, shown = null)
        figures(paper, isNight = false)
    }

    /**
     * What there should be now, or null when it is [shown] already or cannot
     * be painted. While a walk is on this waits for its end.
     *
     * @param walks another one means that the walks are others than before.
     */
    suspend fun painting(page: InkWallPage, paper: InkPaper, walks: Any?, shown: InkWallPainting?): InkWallPainting? {
        val read = try {
            read(walks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the walks", e)
            // This hour over bare land, but never in the place of a land that is there.
            if (shown != null) return null
            Read(InkWallLand.of(null, null, now(), zone()), walks, shelf.edition, now().atZone(zone()).toLocalDate(), isBare = true)
        }
        val hour = read.land.hour(now(), zone())
        val today = read.land.today(page.room, paper, hour)
        if (shown != null && !isForgotten(shown) && shown.today == today) {
            // Another light had begun, and it is over again.
            if (begun?.today?.room == today.room) begun = null
            return if (shown.land == read.land) null else InkWallPainting(shown.image, today, read.land, shown.edition)
        }
        return brush.withLock {
            // Somebody else may have waited for the same.
            val other = kept(page) { it.land == read.land && it.paper == paper && it.hour == hour }
            val painted = other ?: paint(page, today, read) ?: return null
            if (other == null && !read.isBare) keep(painted, Note(read.land, paper, hour), page)
            // It may have been forgotten while it was painted.
            painted.takeUnless(::isForgotten)
        }
    }

    private suspend fun paint(page: InkWallPage, today: InkToday, read: Read): InkWallPainting? {
        for (number in 0 until InkWallPicture.windows(page)) {
            val sofar = begun?.takeIf { it.today == today && it.edition == read.edition }?.windows.orEmpty()
            if (number < sofar.size) continue
            val window = studio.image(today, number) ?: return null
            if (read.edition != shelf.edition) return null
            begun = Begun(today, read.edition, sofar + window)
        }
        val windows = begun?.takeIf { it.today == today }?.windows ?: return null
        begun = null
        val image = withContext(Dispatchers.Default) {
            try {
                InkWallPicture.whole(page, windows)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
        return image?.let { InkWallPainting(it, today, read.land, read.edition) }
    }

    private suspend fun read(walks: Any?): Read = reading.withLock {
        val day = now().atZone(zone()).toLocalDate()
        read?.takeIf { it.walks == walks && it.edition == shelf.edition && it.day == day }?.let { return@withLock it }
        val roll = studio.open(now())
        val land = withContext(Dispatchers.Default) { InkWallLand.of(roll, InkLand.of(roll.book, 1.0, roll.shared, roll.colors), now(), zone()) }
        Read(land, walks, roll.edition, day).also { read = it }
    }

    private suspend fun keep(painting: InkWallPainting, note: Note, page: InkWallPage) = withContext(Dispatchers.IO) {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).writeUTF8(Json.encodeToString(Note.serializer(), note))
        if (!painting.image.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) return@withContext
        currentCoroutineContext().ensureActive()
        shelf.atHome(painting.edition) { it.keepWall(out.toByteArray(), page.tall) }
    }

    /** The walker and their lantern. They show no route and never change, so they are painted once and stay. While a walk is on this waits, too. */
    suspend fun figures(paper: InkPaper, isNight: Boolean): InkWallFigures? = withContext(Dispatchers.IO) {
        val steps = home.steps(paper.key, isNight)
        val sitting = home.figure(InkHomeShelf.Figure.SITTING, paper.key, isNight)
        val lantern = home.figure(InkHomeShelf.Figure.LANTERN, paper.key, isNight)
        figures(steps, sitting, lantern, home.reflection)?.let { return@withContext it }
        val walker = studio.walker(paper, isNight) ?: return@withContext null
        val floating = studio.lantern(isDark = paper != InkPaper.LIGHT || isNight) ?: return@withContext null
        val reflection = studio.reflection() ?: return@withContext null
        val going = walker.subList(0, InkWalker.STEPS + 1)
        val sheet = Bitmap.createBitmap(InkWalker.WIDE * going.size, InkWalker.TALL, Bitmap.Config.ARGB_8888)
        Canvas(sheet).let { canvas -> going.forEachIndexed { number, step -> canvas.drawBitmap(step, (number * InkWalker.WIDE).toFloat(), 0f, null) } }
        currentCoroutineContext().ensureActive()
        for ((image, file) in listOf(walker.last() to sitting, floating to lantern, reflection to home.reflection, sheet to steps)) {
            val out = ByteArrayOutputStream()
            if (image.compress(Bitmap.CompressFormat.PNG, 100, out)) shelf.atHome(shelf.edition) { it.keep(out.toByteArray(), file) }
        }
        InkWallFigures(going.first(), going.drop(1), walker.last(), floating, reflection)
    }

    private fun figures(steps: File, sitting: File, lantern: File, reflection: File): InkWallFigures? = try {
        val sheet = read(steps)
        if (sheet == null || sheet.width != InkWalker.WIDE * (InkWalker.STEPS + 1)) null else {
            val going = (0..InkWalker.STEPS).map { Bitmap.createBitmap(sheet, it * InkWalker.WIDE, 0, InkWalker.WIDE, InkWalker.TALL) }
            val sits = read(sitting) ?: return null
            val floating = read(lantern) ?: return null
            read(reflection)?.let { InkWallFigures(going.first(), going.drop(1), sits, floating, it) }
        }
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun read(file: File): Bitmap? = if (file.exists()) BitmapFactory.decodeFile(file.path) else null

    private companion object {
        const val TAG = "InkWallKeeper"
        const val QUALITY = 92

        /** `writeUTF` ends at 64 kilobytes, and a route may be longer. */
        fun DataOutputStream.writeUTF8(text: String) = text.toByteArray().let {
            writeInt(it.size)
            write(it)
        }

        fun DataInputStream.readUTF8(): String {
            val size = readInt()
            if (size !in 0..available()) throw IOException("Not a wallpaper")
            return ByteArray(size).also(::readFully).decodeToString()
        }
    }
}
