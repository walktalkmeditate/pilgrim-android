// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.whisper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.walktalkmeditate.pilgrim.data.sounds.SoundsPreferencesRepository

/**
 * A newer master Sounds switch than this process's preferences hold, or
 * null with none. `:tracker`'s read of the preference freezes once the
 * process has made it, so while a seek session plays by the switch the UI
 * sends, `:tracker`'s whispers follow that one (plan U25). The UI process
 * never has one.
 */
fun interface WhisperSoundsOverride {
    fun soundsEnabled(): Boolean?

    companion object {
        val None = WhisperSoundsOverride { null }
    }
}

/**
 * iOS parity `WhisperPlayer.swift@db4196e`. Plays whisper audio files
 * fetched from `cdn.pilgrimapp.org/audio/whisper/<audioFileName>.aac`
 * and cached at `filesDir/whispers/<audioFileName>.aac`. Survives
 * across walks; cache cleared only on uninstall (matches iOS
 * `applicationSupportDirectory` semantics).
 *
 * Two playback channels (matches iOS — separate `AVAudioPlayer`
 * instances):
 *  - `play(definition)` — main channel (volume 0.8). Used by proximity
 *    auto-play + tap-on-pin + placement-success.
 *  - `preview(definition)` — preview channel (volume 0.6). Used by the
 *    WhisperPlacementSheet per-row play/stop button. Stops main
 *    channel via `stopPlay()` first.
 *
 * Concurrency: each channel serializes via its own Mutex. A second
 * `play()` while a play is in flight (e.g., rapid proximity entry)
 * stops the prior MediaPlayer + cancels its download Job. Network
 * failures fail silently (iOS parity — no user banner for whisper
 * audio failures).
 *
 * Cache eviction: NONE. Mirror of iOS — grows unbounded. Acceptable
 * because audio files are small (3-9s AAC, ~30-80KB each) and the
 * whisper catalog is bounded at ~35 entries.
 *
 * `isPlaying` StateFlow tracks the PREVIEW channel only — the
 * WhisperPlacementSheet UI gates its stop-button on this. Main-channel
 * playback (proximity / tap) is fire-and-forget from the UI's view.
 *
 * With the release flag on, in-walk whispers go through a one-slot queue
 * (`:tracker`'s walk audio arbiter, the UI's `UiWhisperQueue`) the way
 * iOS's go through `AudioPriorityQueue`: [fetch] downloads first and hands
 * the queue the landed whisper, the queue decides to [play] or park it,
 * and a higher voice [cut]s the audible one. A download still in flight
 * survives a cut and reaches the queue when it lands, as iOS's
 * `WhisperPlayer.play` only calls `playWhisper` after its download
 * (`WhisperPlayer.swift:142-156@7c200bf`, parity spec C §5.1).
 */
@Singleton
open class WhisperPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
    private val soundsPreferences: SoundsPreferencesRepository,
    // A default keeps the test constructions source-compatible; Hilt injects the binding.
    private val soundsOverride: WhisperSoundsOverride = WhisperSoundsOverride.None,
) {
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val playMutex = Mutex()
    private val previewMutex = Mutex()
    private val downloadMutex = Mutex()

    @Volatile private var playPlayer: MediaPlayer? = null
    @Volatile private var previewPlayer: MediaPlayer? = null
    @Volatile private var playJob: Job? = null
    @Volatile private var previewJob: Job? = null
    @Volatile private var fetchJob: Job? = null
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val audioAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    @Volatile private var focusRequest: AudioFocusRequest? = null
    @Volatile private var focusHolders: Int = 0

    private val _isPlaying = MutableStateFlow(false)
    open val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isAnyChannelPlaying = MutableStateFlow(false)

    /**
     * True while EITHER channel (main play or preview) holds a live
     * MediaPlayer. The seek sonar's suppression gate reads this — iOS
     * `AudioPriorityQueue.shared.isPlayingWhisper` covers both channels
     * (`SeekSoundPlayer.swift:48@c1745e8`), while [isPlaying] above
     * deliberately tracks the preview channel only for the placement
     * sheet's stop button. U9 port spec B14.
     */
    open val isAnyChannelPlaying: StateFlow<Boolean> = _isAnyChannelPlaying.asStateFlow()

    private fun refreshAnyChannelPlaying() {
        _isAnyChannelPlaying.value = playPlayer != null || previewPlayer != null
    }

    private fun soundsEnabled(): Boolean = soundsOverride.soundsEnabled() ?: soundsPreferences.soundsEnabled.value

    /**
     * Whether [definition]'s audio is already cached on disk (the same
     * target `ensureCached` writes). iOS parity
     * `WhisperPlayer.shared.isAvailable` — the seek reveal whisper only
     * ever plays locally-downloaded whispers (never triggers a fetch).
     */
    open fun isAvailable(definition: WhisperDefinition): Boolean {
        val target = File(File(context.filesDir, CACHE_DIR_NAME), "${definition.audioFileName}.aac")
        return target.exists() && target.length() > 0L
    }

    /**
     * Play [definition] at [PLAY_VOLUME] (0.8). Fetches from CDN +
     * caches to disk on first hit; replays from cache thereafter.
     * No-op when `soundsEnabled` is false.
     */
    open fun play(definition: WhisperDefinition) {
        if (!soundsEnabled()) return
        playJob?.cancel()
        playJob = scope.launch {
            playMutex.withLock {
                val file = ensureCached(definition.audioFileName) ?: return@withLock
                stopPlay()
                startMediaPlayer(file, PLAY_VOLUME) { player ->
                    playPlayer = player
                }
                // A cut or stop that landed while `prepare()` blocked found no
                // player to stop; it must still win over this start.
                if (!currentCoroutineContext().isActive) stopPlay()
            }
        }
    }

    /**
     * Downloads [definition] if it isn't cached, then calls [onLanded] from
     * a background thread, where a queue decides whether it plays now. A
     * newer fetch replaces one still downloading, as a newer [play] does;
     * [cut] leaves it downloading, and only [stop] drops it. No-op when
     * `soundsEnabled` is false.
     */
    open fun fetch(definition: WhisperDefinition, onLanded: (WhisperDefinition) -> Unit) {
        if (!soundsEnabled()) return
        fetchJob?.cancel()
        fetchJob = scope.launch {
            ensureCached(definition.audioFileName) ?: return@launch
            onLanded(definition)
        }
    }

    /**
     * The main channel's half of iOS `interruptForVoiceGuide()` and
     * `interruptForWayVoice()` (`AudioPriorityQueue.swift:66-84@7c200bf`):
     * the audible whisper, or one about to start, is gone, never re-parked;
     * a [fetch] still downloading is left to land.
     */
    open fun cut() {
        playJob?.cancel()
        stopPlay()
    }

    /**
     * The walk is over: the whisper sounding, one about to, and one still
     * downloading. The preview channel is not the walk's, and plays on.
     */
    open fun stopPlaying() {
        fetchJob?.cancel()
        cut()
    }

    /**
     * Preview [definition] at [PREVIEW_VOLUME] (0.6). Used by the
     * placement sheet's per-row play/stop. Stops both channels first
     * — only one preview active at a time.
     */
    open fun preview(definition: WhisperDefinition) {
        if (!soundsEnabled()) return
        previewJob?.cancel()
        previewJob = scope.launch {
            previewMutex.withLock {
                val file = ensureCached(definition.audioFileName) ?: return@withLock
                stopPreview()
                _isPlaying.value = true
                startMediaPlayer(file, PREVIEW_VOLUME) { player ->
                    previewPlayer = player
                }
            }
        }
    }

    /**
     * Stop both channels. Reserved for explicit "kill everything"
     * paths (process teardown, debug). Most UI dismiss paths should
     * use [stopPreviewOnly] — see reviewer note on
     * [WalkViewModel.stopWhisperPreview].
     */
    open fun stop() {
        fetchJob?.cancel()
        playJob?.cancel()
        previewJob?.cancel()
        stopPlay()
        stopPreview()
    }

    /**
     * Stop ONLY the preview channel. Called by
     * [WhisperPlacementSheet]'s `onDismiss` so a proximity / tap /
     * placement whisper that's mid-playback in the main channel
     * isn't cut off when the user opens + closes the sheet.
     */
    open fun stopPreviewOnly() {
        previewJob?.cancel()
        stopPreview()
    }

    private fun stopPlay() {
        synchronized(this) {
            val wasPlaying = playPlayer != null
            playPlayer?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            playPlayer = null
            refreshAnyChannelPlaying()
            if (wasPlaying) releaseFocusHolder()
        }
    }

    private fun stopPreview() {
        synchronized(this) {
            val wasPlaying = previewPlayer != null
            previewPlayer?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            previewPlayer = null
            _isPlaying.value = false
            refreshAnyChannelPlaying()
            if (wasPlaying) releaseFocusHolder()
        }
    }

    /**
     * Refcounted transient duck-focus. Each active MediaPlayer holds
     * one ref; the OS-level focus request fires on 0→1 and abandons
     * on N→0. iOS uses `.mixWithOthers` instead — Android doesn't
     * have an equivalent that auto-ducks background music, so we use
     * `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` to get the same UX.
     */
    private fun acquireFocusHolder() {
        synchronized(this) {
            if (focusHolders == 0) requestDuckFocus()
            focusHolders += 1
        }
    }
    private fun releaseFocusHolder() {
        synchronized(this) {
            focusHolders -= 1
            if (focusHolders <= 0) {
                focusHolders = 0
                abandonDuckFocus()
            }
        }
    }
    private fun requestDuckFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            ).setAudioAttributes(audioAttrs).build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
        }
    }
    private fun abandonDuckFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
    }

    private suspend fun ensureCached(audioFileName: String): File? {
        val dir = File(context.filesDir, CACHE_DIR_NAME).also { it.mkdirs() }
        val target = File(dir, "$audioFileName.aac")
        if (target.exists() && target.length() > 0L) return target
        // Serialize concurrent downloads of the SAME file via the mutex.
        // Different files can download in parallel (each call holds its
        // own Job + serializes only against same-file races).
        return downloadMutex.withLock {
            if (target.exists() && target.length() > 0L) return@withLock target
            val url = "$CDN_BASE_URL/$audioFileName.aac"
            val request = Request.Builder().url(url).get().build()
            try {
                withContext(Dispatchers.IO) {
                    httpClient.newCall(request).awaitResponse().use { response ->
                        if (!response.isSuccessful) {
                            Log.w(TAG, "whisper fetch HTTP ${response.code} for $audioFileName")
                            return@withContext null
                        }
                        val tmp = File(dir, "$audioFileName.tmp")
                        response.body.byteStream().use { input ->
                            tmp.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        // Truncation guard — iOS checks Content-Length.
                        val expectedLen = response.body.contentLength()
                        if (expectedLen > 0L && tmp.length() != expectedLen) {
                            Log.w(TAG, "truncated download: ${tmp.length()} != $expectedLen")
                            tmp.delete()
                            return@withContext null
                        }
                        if (!tmp.renameTo(target)) {
                            // Fallback if renameTo fails (e.g., target
                            // appeared between exists-check and rename).
                            tmp.delete()
                            return@withContext if (target.exists()) target else null
                        }
                        target
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "whisper fetch IO: ${e.message}")
                null
            }
        }
    }

    private fun startMediaPlayer(
        file: File,
        volume: Float,
        bindPlayer: (MediaPlayer) -> Unit,
    ) {
        val player = MediaPlayer().apply {
            setAudioAttributes(audioAttrs)
            setVolume(volume, volume)
            setOnCompletionListener { mp ->
                runCatching { mp.release() }
                if (mp === previewPlayer) {
                    previewPlayer = null
                    _isPlaying.value = false
                }
                if (mp === playPlayer) {
                    playPlayer = null
                }
                refreshAnyChannelPlaying()
                releaseFocusHolder()
            }
            setOnErrorListener { mp, what, extra ->
                Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                runCatching { mp.release() }
                if (mp === previewPlayer) {
                    previewPlayer = null
                    _isPlaying.value = false
                }
                if (mp === playPlayer) playPlayer = null
                refreshAnyChannelPlaying()
                releaseFocusHolder()
                true
            }
        }
        var focusAcquired = false
        try {
            player.setDataSource(file.absolutePath)
            player.prepare()
            acquireFocusHolder()
            focusAcquired = true
            player.start()
            bindPlayer(player)
            refreshAnyChannelPlaying()
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer start failed: ${e.message}")
            runCatching { player.release() }
            _isPlaying.value = false
            // Reviewer-flagged: if `prepare()` succeeded and
            // `acquireFocusHolder()` ran but `start()` threw, the
            // listeners never fire and the refcount stays at +1
            // permanently → background music stays ducked for the
            // rest of the walk. Symmetrically release here.
            if (focusAcquired) releaseFocusHolder()
        }
    }

    private suspend fun Call.awaitResponse(): Response =
        suspendCancellableCoroutine { cont ->
            enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    cont.resume(response) { _, _, _ -> runCatching { response.close() } }
                }
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isCancelled) return
                    cont.resumeWithException(e)
                }
            })
            cont.invokeOnCancellation { runCatching { cancel() } }
        }

    private companion object {
        const val TAG = "WhisperPlayer"
        const val CDN_BASE_URL = "https://cdn.pilgrimapp.org/audio/whisper"
        const val CACHE_DIR_NAME = "whispers"
        const val PLAY_VOLUME = 0.8f
        const val PREVIEW_VOLUME = 0.6f
    }
}
