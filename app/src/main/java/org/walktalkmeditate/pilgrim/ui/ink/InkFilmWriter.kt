// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import android.view.Surface
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.core.ink.InkFilm

/**
 * The film as a file, painted as fast as the phone can. It has no sound.
 *
 * Ported from `InkFilmWriter` in `Pilgrim/Scenes/Ink/InkFilmPainter.swift`.
 * There every picture is painted into memory. An encoder here takes them from
 * a surface, and only from a canvas that the graphics chip draws on.
 */
internal object InkFilmWriter {
    private const val KIND = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val TAG = "InkFilmWriter"
    private val SIZES = listOf(InkFilm.WIDE to InkFilm.TALL, 720 to 1280)

    /** False when it could not be written. Cancelled, it leaves nothing behind either. [seconds] is for tests. */
    suspend fun write(painter: InkFilmPainter, file: File, seconds: Double = painter.film.seconds, onPart: (Double) -> Unit = {}): Boolean = withContext(Dispatchers.Default) {
        // Not every encoder of every phone keeps its promises, and most phones have more than one.
        // A smaller film is better than none.
        SIZES.flatMap { size -> encoders().map { it to size } }.any { (name, size) ->
            var isWritten = false
            try {
                paint(painter, file, name, size, (seconds * InkFilm.RATE).roundToInt()) { part ->
                    ensureActive()
                    onPart(part)
                }
                isWritten = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "$name could not write", e)
            } catch (e: IllegalStateException) {
                // Which is what an encoder says when it does not like something.
                Log.w(TAG, "$name could not encode", e)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "$name cannot do this", e)
            } finally {
                if (!isWritten) file.delete()
            }
            isWritten
        }
    }

    /** The phone's own favorite first. */
    private fun encoders(): List<String> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
        info.isEncoder && info.supportedTypes.any { it.equals(KIND, ignoreCase = true) } &&
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in info.getCapabilitiesForType(KIND).colorFormats
    }.map { it.name }.take(3)

    private fun paint(painter: InkFilmPainter, file: File, name: String, size: Pair<Int, Int>, count: Int, onPart: (Double) -> Unit) {
        val (wide, tall) = size
        val codec = MediaCodec.createByCodecName(name)
        var surface: Surface? = null
        var muxer: MediaMuxer? = null
        try {
            require(codec.codecInfo.getCapabilitiesForType(KIND).videoCapabilities?.isSizeSupported(wide, tall) != false) { "not $wide by $tall" }
            val format = MediaFormat.createVideoFormat(KIND, wide, tall).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, InkFilm.RATE)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val page = codec.createInputSurface().also { surface = it }
            codec.start()
            val out = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val film = Reel(codec, out)
            val scope = CanvasDrawScope()
            for (number in 0 until count) {
                val canvas = page.lockHardwareCanvas()
                try {
                    scope.draw(Density(1f), LayoutDirection.Ltr, Canvas(canvas), Size(wide.toFloat(), tall.toFloat())) {
                        with(painter) { paint(number / InkFilm.RATE.toDouble()) }
                    }
                } finally {
                    page.unlockCanvasAndPost(canvas)
                }
                // Never far ahead, or the encoder would leave out what it cannot follow.
                film.follow(number)
                if (number % 15 == 0) onPart(number / count.toDouble())
            }
            film.take(until = count)
            codec.signalEndOfInputStream()
            film.finish()
            // An encoder may leave one out here and there, which nobody sees. A torn film is no film.
            check(film.taken >= count * 0.97) { "${film.taken} pictures of $count" }
            codec.stop()
            out.stop()
        } finally {
            codec.release()
            surface?.release()
            muxer?.release()
        }
    }

    /** Takes the finished pictures from the encoder, and gives each the time it has in the film and not the one it was painted at. */
    private class Reel(private val codec: MediaCodec, private val muxer: MediaMuxer) {
        var taken = 0
            private set
        private var track = -1
        private val info = MediaCodec.BufferInfo()

        /** How many pictures this encoder keeps to itself. */
        private var kept = 2

        fun follow(number: Int) {
            if (!take(until = number - kept) && kept < 16) kept++
        }

        /** False when it did not give so many in a tenth of a second. */
        fun take(until: Int): Boolean {
            var tries = 0
            while (taken < until && tries < 20) if (!next(waiting = 5_000)) tries++
            while (next(waiting = 0)) Unit
            return taken >= until
        }

        fun finish() {
            var tries = 0
            while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) if (!next(waiting = 10_000)) check(++tries < 500) { "The encoder does not end" }
        }

        /** @param waiting in microseconds. */
        private fun next(waiting: Long): Boolean {
            val index = codec.dequeueOutputBuffer(info, waiting)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
                return true
            }
            if (index < 0) return false
            val data = codec.getOutputBuffer(index)
            if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                info.presentationTimeUs = taken * 1_000_000L / InkFilm.RATE
                muxer.writeSampleData(track, data, info)
                taken++
            }
            codec.releaseOutputBuffer(index, false)
            return true
        }
    }
}
