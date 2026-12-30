// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.delay
import org.walktalkmeditate.pilgrim.core.ink.InkDrop
import org.walktalkmeditate.pilgrim.core.ink.InkMixer
import org.walktalkmeditate.pilgrim.core.ink.InkSounds

/**
 * Whether the land may make a sound of its own accord just now: not when the
 * ringer is off, on a call, or when something else is playing. Once it sounds
 * it holds the audio focus, so that it hears of whatever begins, and is quiet.
 */
internal class InkSilence(private val audio: AudioManager, private val isEnabled: () -> Boolean) {
    private var isHeld = false
    private var isTaken = false
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val request by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change -> if (change < 0) isTaken = true }.build()
    }

    val isAllowed: Boolean
        get() = isEnabled() && !isTaken && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL && audio.mode == AudioManager.MODE_NORMAL && (isHeld || !audio.isMusicActive)

    /** True when it may sound from now on, until it is given [back]. */
    fun take(): Boolean {
        if (isHeld) return isAllowed
        if (!isAllowed) return false
        isHeld = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return isHeld
    }

    fun back() {
        if (isHeld) audio.abandonAudioFocusRequest(request)
        isHeld = false
        isTaken = false
    }
}

/**
 * The quiet sound of the land. Its one player is there only while the land
 * moves, and for two seconds after.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkAmbience.swift`.
 *
 * @param file where a sound lies, null while the phone does not have it.
 * @param usual how loud the walker has set a soundscape.
 */
internal class InkAmbience(
    private val silence: InkSilence, private val file: (InkSounds) -> File?, private val usual: () -> Float, private val make: () -> MediaPlayer = ::MediaPlayer,
) {
    var mixer = InkMixer()
        private set
    private var player: MediaPlayer? = null
    private var playing: InkSounds? = null
    private var drop: AudioTrack? = null
    private var dropEnds = 0L
    val isPlaying: Boolean get() = player != null

    /** Runs for as long as somebody may move the land. [here] is null where it is silent. */
    suspend fun run(isMoving: () -> Boolean, isSomeoneSpeaking: () -> Boolean, here: () -> InkSounds?) {
        try {
            snapshotFlow { isMoving() }.collect { moves ->
                if (!moves) return@collect
                // Until the land rests, and is moved no more for as long as the sound takes to go.
                sound(isMoving, isSomeoneSpeaking, here)
            }
        } finally {
            stop()
        }
    }

    private suspend fun sound(isMoving: () -> Boolean, isSomeoneSpeaking: () -> Boolean, here: () -> InkSounds?) {
        var wanted = here() ?: return
        if (!silence.take()) return
        while (true) {
            delay(BEAT)
            val now = here()
            if (now == null || !silence.isAllowed) break
            wanted = now
            mixer.pass(BEAT / 1000.0, isMoving(), wanted)
            if (mixer.isOver) break
            if (mixer.current != playing) play(mixer.current)
            val volume = (mixer.loudness * usual() * InkSounds.LOUDNESS * (if (isSomeoneSpeaking()) 0.45 else 1.0)).toFloat()
            player?.setVolume(volume, volume)
        }
        // The drop of a lake falls when the land has come to rest.
        val left = dropEnds - System.currentTimeMillis()
        quiet()
        if (left > 0) delay(left)
        stop()
    }

    private fun play(sound: InkSounds?) {
        player?.release()
        player = null
        playing = sound
        val file = sound?.let(file) ?: return
        val next = make()
        player = next
        try {
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            next.setDataSource(file.path)
            next.setVolume(0f, 0f)
            next.isLooping = true
            next.setOnPreparedListener {
                if (player !== it) return@setOnPreparedListener
                // Not always the same first seconds.
                if (it.duration > 1000) it.seekTo(Random.nextInt(it.duration * 4 / 5))
                it.start()
            }
            next.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    failed.release()
                    player = null
                }
                true
            }
            next.prepareAsync()
        } catch (e: IOException) {
            Log.w("InkAmbience", "Could not play", e)
            next.release()
            player = null
        }
    }

    /** One drop into the water that answers. */
    fun drip(number: Int) {
        if (!silence.take()) return
        val samples = InkDrop.samples(number)
        val old = drop
        drop = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(InkDrop.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size * 2).build().apply {
                    write(samples, 0, samples.size)
                    setVolume(usual() * InkSounds.LOUDNESS * 0.9f)
                    play()
                }
        } catch (e: UnsupportedOperationException) {
            Log.w("InkAmbience", "No drop", e)
            null
        } catch (e: IllegalStateException) {
            Log.w("InkAmbience", "No drop", e)
            null
        }
        old?.release()
        dropEnds = System.currentTimeMillis() + 950
    }

    /** Puts a drop away that fell while the land lay still. */
    suspend fun dry() {
        while (dropEnds > System.currentTimeMillis()) delay(BEAT)
        if (player == null) stop()
    }

    private fun quiet() {
        player?.release()
        player = null
        playing = null
        mixer = InkMixer()
    }

    fun stop() {
        quiet()
        drop?.release()
        drop = null
        silence.back()
    }

    private companion object { const val BEAT = 100L }
}
