// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.audio.soundscape

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes as SystemAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ExoPlayer-backed [SoundscapePlayer] for long-form looping ambient
 * playback. Gapless loop via a 2-item playlist of the same source
 * + `Player.REPEAT_MODE_ALL` — ExoPlayer pre-buffers the next item
 * ahead of the current one's end, so the cross-item boundary is
 * seamless. When item 2 ends, REPEAT_MODE_ALL transitions back to
 * item 0 along the same pre-buffered path. Matches iOS's
 * `AVAudioPlayer.numberOfLoops = -1` continuous-PCM-buffer loop.
 * See [play] for the playlist setup.
 *
 * Audio focus: standalone
 * `AudioFocusRequest(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)` —
 * the soundscape is a continuously-duckable ambient layer, NOT an
 * exclusive owner. `GAIN` would preempt the voice guide's own
 * `GAIN_TRANSIENT_MAY_DUCK` and trigger its stop-on-LOSS; a swap
 * mid-guide would silence the guide (BUG A2). Acquisition is
 * idempotent — a mid-meditation swap reuses the held request
 * instead of abandon+re-request (iOS parity
 * SoundscapePlayer.swift:30-33 — crossfade keeps the session
 * active). When voice-guide fires `GAIN_TRANSIENT_MAY_DUCK`, the OS
 * sends `LOSS_TRANSIENT_CAN_DUCK` to our listener. **We manually
 * lower the player's volume** to [SoundscapeLevel.DUCK_FRACTION]; the OS does NOT
 * auto-duck when we own focus via a standalone `AudioFocusRequest`
 * with `handleAudioFocus = false` on ExoPlayer — Stage 5-G
 * device-QA confirmed. `setWillPauseWhenDucked(false)` only
 * controls whether to PAUSE vs DUCK, not who performs the duck.
 * Matches iOS's manual volume-dip behavior (minus the fade curve,
 * for now).
 *
 * Focus-loss handling:
 *  - `LOSS` → stop + abandon (another app took focus permanently).
 *  - `LOSS_TRANSIENT` → pause; next `GAIN` resumes.
 *  - `LOSS_TRANSIENT_CAN_DUCK` → dip volume to [SoundscapeLevel.DUCK_FRACTION], unless a
 *    guide prompt's or a Way voice's duck is held ([holdDuck]).
 *  - `GAIN` → restore volume AND resume if paused-on-transient-loss.
 *
 * `handleAudioFocus = false` on ExoPlayer — we own the focus path.
 * `BECOMING_NOISY` receiver stops playback on headphone unplug
 * (Stage 5-E lesson — ExoPlayer's built-in noisy receiver is
 * part of its focus handling and gets disabled with
 * `handleAudioFocus = false`).
 *
 * A Way voice's duck ([WayVoiceSoundscapeDuck]) is iOS's, an absolute
 * level ramped over 0.5 s and held while the may-duck dip above stands
 * aside; [SoundscapeLevel] decides every volume.
 */
@Singleton
class ExoPlayerSoundscapePlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioManager: AudioManager,
) : SoundscapePlayer, WayVoiceSoundscapeDuck {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow<SoundscapePlayer.State>(SoundscapePlayer.State.Idle)
    override val state: StateFlow<SoundscapePlayer.State> = _state.asStateFlow()

    // Main-looper-serialized fields; ExoPlayer access MUST happen on
    // the thread it was built on.
    private var player: ExoPlayer? = null

    /**
     * Test-only snapshot of the gapless-loop invariants — current
     * playlist size + repeat mode. Lets a Robolectric test pin
     * `mediaItemCount == 2` and `repeatMode == REPEAT_MODE_ALL` after
     * `play()` so a future refactor that drops the duplicated
     * MediaItem or flips back to REPEAT_MODE_ONE fails the suite
     * instead of silently regressing the audible loop boundary.
     * Captured when `play()` configures the player, so a playback error
     * that discards the player afterwards can't erase it. Null before
     * the first configured play.
     */
    @androidx.annotation.VisibleForTesting
    internal fun playbackInvariantSnapshot(): Pair<Int, Int>? = configuredInvariants

    @Volatile private var configuredInvariants: Pair<Int, Int>? = null

    /**
     * Test-only: the looper ExoPlayer's playback thread runs on. A test
     * holding it paused keeps placeholder bytes from ever being decoded,
     * so no asynchronous decode error races its assertions. Null in
     * production: ExoPlayer makes its own.
     */
    @androidx.annotation.VisibleForTesting
    internal var playbackLooperForTest: Looper? = null

    // Cross-thread publication: focus listener fires on the handler
    // thread (we pass mainHandler) but the write happens there too,
    // so @Volatile is mostly defensive. Keep it for clarity.
    private val activeFocusRequest = AtomicReference<AudioFocusRequest?>(null)

    @Volatile private var wasPlayingBeforeTransientLoss: Boolean = false

    /** A call or another app has the audio, rather than only dipping it. Main thread. */
    private var focusAway = false

    /**
     * The user's currently-configured soundscape volume in [0, 1],
     * applied at play time and used as the "full" reference for ducking,
     * and a Way voice's duck. Driven by [SoundscapeOrchestrator] from
     * [org.walktalkmeditate.pilgrim.data.sounds.SoundsPreferencesRepository.soundscapeVolume].
     * Its volume writes run on the main handler, where ExoPlayer lives.
     */
    private val volumes = SoundscapeLevel(
        mainHandler,
        object : SoundscapeLevel.Knob {
            override fun get(): Float? = player?.volume

            override fun set(volume: Float) {
                player?.volume = volume
            }
        },
    )

    override val targetVolume: Float get() = volumes.targetVolume

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            // Under REPEAT_MODE_ALL on the 2-item playlist (see [play]),
            // ExoPlayer fires `MEDIA_ITEM_TRANSITION_REPEAT` between
            // items and loops back to item 0 when item 1 ends — so
            // STATE_ENDED should not fire during normal playback.
            // If we see it (rare codec edge case in which the
            // playlist drains without the repeat cycle re-arming),
            // tear down cleanly — abandon focus, unregister noisy
            // receiver, and discard the player so the next play()
            // creates a fresh instance. Transitioning to Idle here
            // would silently leak the focus request (Stage 5-F
            // review lesson). Keeping the same ExoPlayer and calling
            // prepare() on it is technically legal per ExoPlayer's
            // contract, but STATE_ENDED is an abnormal terminal for
            // a looping player and reusing the instance relies on
            // codec/version-dependent behavior. Replace it.
            when (playbackState) {
                Player.STATE_READY -> {
                    _state.value = SoundscapePlayer.State.Playing
                }
                Player.STATE_ENDED -> {
                    discardPlayer()
                    abandonFocus()
                    unregisterNoisyReceiver()
                    _state.value = SoundscapePlayer.State.Error("loop ended unexpectedly")
                    wasPlayingBeforeTransientLoss = false
                }
                // STATE_IDLE, STATE_BUFFERING — no state transition here.
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "playback error", error)
            discardPlayer()
            _state.value = SoundscapePlayer.State.Error(
                error.message ?: "playback failed",
            )
            abandonFocus()
            unregisterNoisyReceiver()
            wasPlayingBeforeTransientLoss = false
        }
    }

    /**
     * BECOMING_NOISY receiver — headphone unplug / BT disconnect.
     * Without this, removing headphones mid-meditation would blast
     * the soundscape through the loudspeaker. ExoPlayer's built-in
     * receiver is gated on `handleAudioFocus = true`, which we've
     * disabled. Stage 5-E lesson.
     */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                Log.i(TAG, "audio becoming noisy — stopping soundscape")
                mainHandler.post {
                    internalStop()
                    abandonFocus()
                }
            }
        }
    }
    private var noisyReceiverRegistered = false

    override fun play(file: File) {
        mainHandler.post {
            if (!file.exists() || file.length() == 0L) {
                Log.w(TAG, "soundscape file missing: ${file.absolutePath}")
                _state.value = SoundscapePlayer.State.Error("file missing")
                return@post
            }
            // Tear down any in-flight play before starting the new one.
            if (_state.value is SoundscapePlayer.State.Playing ||
                _state.value is SoundscapePlayer.State.Paused
            ) {
                internalStop()
            }
            val granted = requestFocus()
            if (!granted) {
                _state.value = SoundscapePlayer.State.Error("audio focus denied")
                return@post
            }
            val p = player ?: createPlayer().also { player = it }
            // Gapless loop: AAC files (`<asset>.aac` per SoundscapeBaseUrl)
            // carry encoder priming + padding samples (~48 ms each at
            // 44.1 kHz). Under `REPEAT_MODE_ONE`, ExoPlayer re-seeks to
            // sample 0 of the same decoded MediaItem on STATE_ENDED —
            // the gap is audible (a soft tick / silence) on every loop
            // boundary, especially on quiet ambient tracks. iOS doesn't
            // have this because AVAudioPlayer decodes once to a PCM
            // buffer and loops the buffer in memory.
            //
            // Workaround: queue the same source TWICE and use
            // `REPEAT_MODE_ALL`. ExoPlayer pre-buffers the next playlist
            // item ahead of the current one ending, so the boundary
            // crossfade-in-software is seamless. When item 2 ends,
            // REPEAT_MODE_ALL transitions back to item 0 — the
            // already-buffered start of item 0 takes the same gapless
            // path. Net behavior: continuous ambient loop matching iOS.
            val uri = Uri.fromFile(file)
            p.setMediaItems(listOf(MediaItem.fromUri(uri), MediaItem.fromUri(uri)))
            p.repeatMode = Player.REPEAT_MODE_ALL
            configuredInvariants = p.mediaItemCount to p.repeatMode
            volumes.onPlay()
            p.prepare()
            p.play()
            registerNoisyReceiver()
            _state.value = SoundscapePlayer.State.Playing
            wasPlayingBeforeTransientLoss = false
        }
    }

    override fun stop() {
        mainHandler.post {
            internalStop()
            abandonFocus()
        }
    }

    override fun stopForSwap() {
        // Stop the current loop but DELIBERATELY do not abandonFocus():
        // a mid-meditation swap reuses the held focus so the voice
        // guide's GAIN_TRANSIENT_MAY_DUCK request isn't preempted
        // (BUG A2). iOS parity SoundscapePlayer.swift:30-33 — crossfade
        // keeps the audio session active. The next play() reuses the
        // request via the idempotent guard in requestFocus().
        mainHandler.post {
            internalStop()
        }
    }

    override fun release() {
        mainHandler.post {
            volumes.cancelRamp()
            val p = player
            player = null
            p?.removeListener(playerListener)
            p?.release()
            unregisterNoisyReceiver()
            abandonFocus()
            wasPlayingBeforeTransientLoss = false
            _state.value = SoundscapePlayer.State.Idle
        }
    }

    /** Must be called on main thread. */
    private fun internalStop() {
        volumes.cancelRamp()
        player?.stop()
        unregisterNoisyReceiver()
        _state.value = SoundscapePlayer.State.Idle
        wasPlayingBeforeTransientLoss = false
    }

    /**
     * Null the player and schedule its release on the main handler.
     * Must not call `release()` synchronously from within a listener
     * callback — that would re-enter ExoPlayer's dispatch loop. Used
     * by the `STATE_ENDED` and `onPlayerError` paths so the next
     * `play()` creates a fresh instance via `createPlayer()` instead
     * of reusing an ExoPlayer that's already terminated.
     */
    private fun discardPlayer() {
        volumes.cancelRamp()
        val p = player ?: return
        player = null
        mainHandler.post { p.release() }
    }

    override var onFocusBack: () -> Unit = {}

    override fun focusIsBack() {
        mainHandler.post { resumeFromTransientLoss() }
    }

    override fun holdDuck(level: Float) = volumes.holdDuck(level.coerceIn(0f, 1f))

    override fun releaseDuck(level: Float) = volumes.releaseDuck(level.coerceIn(0f, 1f))

    override fun setVolume(volume: Float) {
        // Applied live to the running player on the main handler, because
        // ExoPlayer access must happen on its build thread.
        //
        // We deliberately do NOT inspect the duck-state and re-scale
        // here: ducking events are short (sub-second voice-guide
        // prompt) and the next focus event re-applies the right
        // amplitude from the updated level. A null player just means
        // no playback in progress; the next [play] picks up the new
        // level.
        volumes.setUserVolume(volume.coerceIn(0f, 1f))
    }

    override fun setMuted(muted: Boolean) = volumes.setMuted(muted)

    /** Pause for transient focus loss — keep focus request, mark resumable. */
    private fun pauseForTransientLoss() {
        val p = player ?: return
        if (_state.value is SoundscapePlayer.State.Playing) {
            wasPlayingBeforeTransientLoss = true
            p.pause()
            _state.value = SoundscapePlayer.State.Paused
        }
    }

    /** Resume after focus regain if we were paused-on-transient-loss. */
    private fun resumeFromTransientLoss() {
        if (!wasPlayingBeforeTransientLoss) return
        val p = player ?: return
        wasPlayingBeforeTransientLoss = false
        p.play()
        _state.value = SoundscapePlayer.State.Playing
    }

    /** `setPlaybackLooper` is Media3's unstable API, used only with the test's looper. */
    @OptIn(UnstableApi::class)
    private fun createPlayer(): ExoPlayer {
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            // CONTENT_TYPE_MUSIC for ambient — distinguishes us from
            // voice-guide's CONTENT_TYPE_SPEECH so the OS can route
            // appropriately if spatial-audio features are present.
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(context)
            // handleAudioFocus = false — our standalone request owns focus.
            .setAudioAttributes(attrs, /* handleAudioFocus = */ false)
            .apply { playbackLooperForTest?.let { setPlaybackLooper(it) } }
            .build()
            .also { it.addListener(playerListener) }
    }

    private fun requestFocus(): Boolean {
        // Idempotent acquisition: if focus is already held (e.g. a
        // mid-meditation soundscape swap), reuse it. Abandon+re-request
        // on every play() would preempt the voice guide's
        // GAIN_TRANSIENT_MAY_DUCK request and silence the guide on a
        // track swap (BUG A2). iOS parity SoundscapePlayer.swift:30-33
        // — crossfade keeps the audio session active.
        if (activeFocusRequest.get() != null) return true
        val sysAttrs = SystemAudioAttributes.Builder()
            .setUsage(SystemAudioAttributes.USAGE_MEDIA)
            .setContentType(SystemAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        // GAIN_TRANSIENT_MAY_DUCK (not GAIN): the soundscape is a
        // continuously-duckable ambient layer under the voice guide,
        // never an exclusive owner. GAIN would preempt the guide's
        // own GAIN_TRANSIENT_MAY_DUCK and trigger its stop-on-LOSS
        // (ExoPlayerVoiceGuidePlayer LOSS path). iOS parity:
        // AudioSessionCoordinator mixWithOthers — soundscape stays
        // ducked under the guide, never preempts it (BUG A2).
        val request = AudioFocusRequest.Builder(
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        )
            .setAudioAttributes(sysAttrs)
            .setWillPauseWhenDucked(false) // OS auto-ducks when MAY_DUCK fires
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener({ focusChange ->
                when (focusChange) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        mainHandler.post {
                            internalStop()
                            abandonFocus()
                        }
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        focusAway = true
                        mainHandler.post { pauseForTransientLoss() }
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        // OS does NOT auto-duck when we own focus via a
                        // standalone AudioFocusRequest + handleAudioFocus
                        // = false on ExoPlayer. Dip the ExoPlayer volume
                        // manually. Stage 5-G lesson.
                        mainHandler.post { volumes.onMayDuck(true) }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        mainHandler.post {
                            volumes.onMayDuck(false)
                            resumeFromTransientLoss()
                        }
                        if (focusAway) {
                            focusAway = false
                            onFocusBack()
                        }
                    }
                }
            }, mainHandler)
            .build()
        val result = audioManager.requestAudioFocus(request)
        val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) {
            activeFocusRequest.set(request)
            volumes.onFocusReset()
            focusAway = false
        }
        return granted
    }

    private fun abandonFocus() {
        volumes.onFocusReset()
        val req = activeFocusRequest.getAndSet(null) ?: return
        audioManager.abandonAudioFocusRequest(req)
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(noisyReceiver, filter)
        }
        noisyReceiverRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        try {
            context.unregisterReceiver(noisyReceiver)
        } catch (t: IllegalArgumentException) {
            Log.w(TAG, "noisy receiver unregister failed", t)
        }
        noisyReceiverRegistered = false
    }

    private companion object {
        const val TAG = "SoundscapePlayer"
    }
}
