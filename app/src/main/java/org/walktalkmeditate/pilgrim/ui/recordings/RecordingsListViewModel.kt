// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.recordings

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.audio.PlaybackState
import org.walktalkmeditate.pilgrim.audio.TranscriptionScheduler
import org.walktalkmeditate.pilgrim.audio.VoicePlaybackController
import org.walktalkmeditate.pilgrim.audio.model.WhisperModelStore
import org.walktalkmeditate.pilgrim.audio.model.modelUsableIn
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.voice.VoiceRecordingFileSystem

/**
 * iOS `AudioPlayerModel.swift:11@db4196e` — `[1.0, 1.5, 2.0]` array + modulo
 * cycle. firstIndex(of:) returns nil for non-array values; fallback to
 * index 0 means an unknown speed resets to 1.0. This intentionally
 * differs from the prior Android threshold logic which would map an
 * "in-between" speed like 1.3 → 2.0 (semantically wrong).
 */
internal val SPEED_CYCLE = listOf(1.0f, 1.5f, 2.0f)

internal fun nextPlaybackSpeed(current: Float): Float {
    val index = SPEED_CYCLE.indexOf(current)
    return if (index < 0) {
        SPEED_CYCLE[0]
    } else {
        SPEED_CYCLE[(index + 1) % SPEED_CYCLE.size]
    }
}

/**
 * UI state for the Recordings tab. The flow joins all voice recordings
 * with all walks, groups recordings under their walk (newest walk
 * first, then by recording start ascending within each walk),
 * applies a case-insensitive transcription search, and surfaces the
 * currently playing recording's id + position fraction.
 *
 * `Loading` is observed only at first composition while the upstream
 * Room flows publish their first emission; after that the state is
 * always `Loaded` (an empty database lands as `Loaded(visibleSections=[])`).
 */
sealed interface RecordingsListUiState {
    data object Loading : RecordingsListUiState

    @Immutable
    data class Loaded(
        val visibleSections: List<RecordingsSection>,
        val hasAnyRecordings: Boolean,
        val searchQuery: String,
        val playingRecordingId: Long?,
        val playbackPositionFraction: Float,
        val playbackSpeed: Float,
        val editingRecordingId: Long?,
        /**
         * Per-recording-id snapshot of `fileSystem.fileExists` resolved
         * inside the VM's `combine`. The map is rebuilt whenever any
         * upstream source emits OR a delete handler bumps
         * [RecordingsListViewModel] `fileSystemVersion`. UI reads via
         * `fileExistenceById[recording.id] ?: false`.
         */
        val fileExistenceById: Map<Long, Boolean>,
        /**
         * Per-recording-id snapshot of `fileSystem.fileSizeBytes`. Computed
         * alongside [fileExistenceById] inside the same VM-side combine so
         * [RecordingRow] can render the meta-string size without running a
         * `File.length()` syscall in `remember {}` on the Main thread —
         * mass-deletion otherwise stat-storms Main on row recompose.
         * Missing entry → 0 bytes (e.g. file unavailable).
         */
        val fileSizeById: Map<Long, Long>,
    ) : RecordingsListUiState
}

/**
 * Brain of the Recordings screen. Joins seven sources — recordings,
 * walks, search query, playback state + speed + position, edit-mode
 * id — and orchestrates play / pause / seek / edit / delete /
 * retranscribe operations against the repo, controller, scheduler,
 * and file system.
 *
 * `SharingStarted.Eagerly` (not `WhileSubscribed`): the playback-
 * position tick keeps the upstream `combine` hot when the user
 * backgrounds the screen mid-playback. `WhileSubscribed(5_000)`
 * would unsubscribe and resubscribe, dropping the position cursor
 * on backgrounding. The flow lives for the VM's lifetime;
 * `viewModelScope` cancels it on `onCleared`.
 */
@HiltViewModel
class RecordingsListViewModel @Inject constructor(
    private val walkRepository: WalkRepository,
    private val playbackController: VoicePlaybackController,
    private val transcriptionScheduler: TranscriptionScheduler,
    /**
     * Plumbed through the VM (rather than re-injected at the screen
     * boundary) so [RecordingRow] resolves file existence + size at the
     * same single seam used by [onDeleteFile] / [onDeleteAllFiles].
     * Exposed via the [recordingFileSystem] accessor below for
     * Compose-side reads — the constructor parameter stays private so
     * direct mutation paths still flow through this VM.
     */
    private val fileSystem: VoiceRecordingFileSystem,
    private val waveformCache: WaveformCache,
    whisperModelStore: WhisperModelStore,
    private val threadsAnalyzer: org.walktalkmeditate.pilgrim.core.threads.TranscriptContextAnalyzer,
    @Suppress("UNUSED_PARAMETER")
    @ApplicationContext context: Context,
) : ViewModel() {

    /**
     * U11 gate (parity spec `docs/parity/2026-07-26-port-download-ux-u11.md`
     * section 5): the StartToEnd retranscribe swipe destroys the
     * transcript before scheduling, so it stays disabled until a
     * usable model is on disk — verified base OR the transitional
     * tiny, open through the base download window. Derivation +
     * Eagerly rationale live on [modelUsableIn].
     */
    val retranscribeEnabled: StateFlow<Boolean> = whisperModelStore.modelUsableIn(viewModelScope)

    /** Read-only view of the bound [VoiceRecordingFileSystem]. */
    val recordingFileSystem: VoiceRecordingFileSystem get() = fileSystem

    /** Read-only view of the bound [WaveformCache] for [RecordingRow]. */
    val recordingWaveformCache: WaveformCache get() = waveformCache

    private val searchQuery = MutableStateFlow("")
    private val editingRecordingId = MutableStateFlow<Long?>(null)

    /**
     * Monotonic counter bumped after each successful `fileSystem.deleteFile`
     * call inside [onDeleteFile] / [onDeleteAllFiles]. The combine block
     * reads this as a dependency so the resulting `fileExistenceById`
     * map recomputes after a delete — without it, the map staleness
     * after a delete kept the player UI rendered for a now-missing file
     * (the per-row `remember(recording.fileRelativePath)` key didn't
     * change because we intentionally preserve the Room row).
     */
    private val fileSystemVersion = MutableStateFlow(0L)

    private val recordingsFlow = walkRepository.observeAllVoiceRecordings()
    private val walksFlow = walkRepository.observeAllWalks()

    /**
     * Optimistic post-press feedback for the retranscribe swipe
     * (v1.3.0 device-QA finding: nothing on screen changed between the
     * swipe and the transcript popping back in). Ids land in
     * [onRetranscribe] after the null write; [RecordingRow] renders
     * "Transcribing…" for rows in the set whose transcription is still
     * null. VM-local only — no WorkManager plumbing; the clearer below
     * removes ids as their transcripts land.
     */
    private val _manualTranscribing = MutableStateFlow<Set<Long>>(emptySet())
    val manualTranscribing: StateFlow<Set<Long>> = _manualTranscribing.asStateFlow()

    @Suppress("unused")
    private val manualTranscribingClearer: Job = viewModelScope.launch {
        try {
            recordingsFlow.collect { recs ->
                val landed = recs.filter { it.transcription != null }.map { it.id }
                if (landed.isNotEmpty()) {
                    _manualTranscribing.update { it - landed.toSet() }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            // A Room observer throw would otherwise kill the clearer
            // for the VM's lifetime, freezing rows on "Transcribing…"
            // after their transcripts land.
            android.util.Log.e(TAG, "manualTranscribingClearer collect failed", t)
        }
    }

    /**
     * Slow-moving per-recording snapshot — file existence + file size on
     * disk. Recomputes only when the recordings list changes upstream OR a
     * delete handler bumps [fileSystemVersion]. The fast-moving 100 ms
     * playback-position tick in the main `state` combine reads these cached
     * maps, NOT the file system — the earlier shape ran
     * `fileSystem.fileExists` per recording on every tick (50 recordings ×
     * 10 ticks/sec = 500 syscalls/sec on Main during playback). Cost is now
     * O(N×deletes) instead of O(N×ticks).
     *
     * The syscall loop hops to [Dispatchers.IO] via `withContext` INSIDE
     * the combine lambda. This lifts the heavyweight stat block off Main
     * (mass deletion across 50+ rows otherwise stat-storms Main and risks
     * an ANR on budget devices) WITHOUT changing the upstream / downstream
     * flow's dispatcher — `flowOn(Dispatchers.IO)` on the chain bypasses
     * the test dispatcher injected via `Dispatchers.setMain(...)`, breaking
     * virtual-time tests for the search/edit-mode toggle paths. Internal
     * `withContext` keeps the test-dispatcher invariant intact while still
     * paying the IO hop on production.
     */
    private val fileSnapshotFlow: Flow<FileSnapshot> = combine(
        recordingsFlow,
        fileSystemVersion,
    ) { recordings, _ ->
        withContext(Dispatchers.IO) {
            val exists = HashMap<Long, Boolean>(recordings.size)
            val sizes = HashMap<Long, Long>(recordings.size)
            for (rec in recordings) {
                val present = fileSystem.fileExists(rec.fileRelativePath)
                exists[rec.id] = present
                sizes[rec.id] = if (present) fileSystem.fileSizeBytes(rec.fileRelativePath) else 0L
            }
            FileSnapshot(existsById = exists, sizeById = sizes)
        }
    }

    private data class FileSnapshot(
        val existsById: Map<Long, Boolean>,
        val sizeById: Map<Long, Long>,
    )

    val state: StateFlow<RecordingsListUiState> = combine(
        recordingsFlow,
        walksFlow,
        searchQuery,
        playbackController.state,
        playbackController.playbackSpeed,
        playbackController.playbackPositionMillis,
        editingRecordingId,
        fileSnapshotFlow,
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        val recordings = args[0] as List<VoiceRecording>
        @Suppress("UNCHECKED_CAST")
        val walks = args[1] as List<Walk>
        val query = args[2] as String
        val playbackState = args[3] as PlaybackState
        val speed = args[4] as Float
        val posMs = args[5] as Long
        val editingId = args[6] as Long?
        val snapshot = args[7] as FileSnapshot

        val sections = walks
            .filter { walk -> recordings.any { it.walkId == walk.id } }
            .sortedByDescending { it.startTimestamp }
            .map { walk ->
                RecordingsSection(
                    walk = walk,
                    recordings = recordings
                        .filter { it.walkId == walk.id }
                        .sortedBy { it.startTimestamp },
                )
            }

        val visible = if (query.isBlank()) {
            sections
        } else {
            val q = query.lowercase()
            sections.mapNotNull { section ->
                val filtered = section.recordings.filter {
                    (it.transcription ?: "").lowercase().contains(q)
                }
                if (filtered.isEmpty()) null else section.copy(recordings = filtered)
            }
        }

        val playingId = (playbackState as? PlaybackState.Playing)?.recordingId
        val playingRecording = playingId?.let { id -> recordings.firstOrNull { it.id == id } }
        val fraction = if (playingRecording != null && playingRecording.durationMillis > 0L) {
            (posMs.toFloat() / playingRecording.durationMillis.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        RecordingsListUiState.Loaded(
            visibleSections = visible,
            hasAnyRecordings = sections.isNotEmpty(),
            searchQuery = query,
            playingRecordingId = playingId,
            playbackPositionFraction = fraction,
            playbackSpeed = speed,
            editingRecordingId = editingId,
            fileExistenceById = snapshot.existsById,
            fileSizeById = snapshot.sizeById,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecordingsListUiState.Loading)
    // No `flowOn(Dispatchers.Default)`: the combine body is pure
    // in-memory list transforms — section grouping, filter, fraction
    // math — running them on the Main dispatcher is cheap. Hopping
    // to Default would also bypass the test dispatcher injected via
    // `Dispatchers.setMain(...)`, breaking virtual-time tests for
    // the search/edit-mode toggle paths.

    fun onSearchChange(query: String) {
        searchQuery.value = query
    }

    fun onPlay(recordingId: Long) {
        viewModelScope.launch {
            val recording = walkRepository.getVoiceRecording(recordingId) ?: return@launch
            playbackController.play(recording)
        }
    }

    fun onPause() {
        playbackController.pause()
    }

    /**
     * iOS parity: tapping the waveform on an inactive row STARTS playback
     * of that recording first, then seeks. Without this, Android's tap
     * was a no-op for non-playing rows, breaking the "tap-to-resume from
     * here" affordance the iOS app provides.
     *
     * The [SEEK_AFTER_START_DELAY_MILLIS] hop mirrors iOS's
     * `DispatchQueue.main.asyncAfter(deadline: .now() + 0.1)` — gives
     * ExoPlayer time to transition into a Ready/Playing state where its
     * `seekTo(...)` is honoured. A faster hop risks the seek being
     * silently dropped on a still-preparing player.
     */
    fun onSeek(recordingId: Long, fraction: Float) {
        viewModelScope.launch {
            val currentPlaying =
                (playbackController.state.value as? PlaybackState.Playing)?.recordingId
            if (currentPlaying != recordingId) {
                val recording = walkRepository.getVoiceRecording(recordingId) ?: return@launch
                playbackController.play(recording)
                delay(SEEK_AFTER_START_DELAY_MILLIS)
            }
            playbackController.seek(fraction)
        }
    }

    /**
     * Global speed cycle 1.0 → 1.5 → 2.0 → 1.0 via [nextPlaybackSpeed].
     * iOS parity (`AudioPlayerModel.swift:11@db4196e`): `[1.0, 1.5, 2.0]`
     * array + modulo. Unknown speeds reset to 1.0 (iOS firstIndex(of:)
     * nil-fallback).
     */
    fun onSpeedCycle() {
        val current = playbackController.playbackSpeed.value
        playbackController.setPlaybackSpeed(nextPlaybackSpeed(current))
    }

    /**
     * BEH-59 carry: after a successful write, [threadsAnalyzer] either
     * eagerly (re)analyzes the hand-edited text (toggle on) or removes any
     * stale stored context (toggle off) — see
     * [org.walktalkmeditate.pilgrim.core.threads.TranscriptContextAnalyzer.analyzeOrForget].
     * Appended AFTER the existing state updates (never reordered ahead of
     * them) so the edit-mode exit stays synchronously observable; the
     * analysis itself is explicitly hopped to [Dispatchers.IO] since
     * `viewModelScope.launch` defaults to Main and analysis does real
     * CPU/file work (house rule — Stage 2-E lesson).
     */
    fun onTranscriptionEdit(recordingId: Long, newText: String) {
        viewModelScope.launch {
            val recording = walkRepository.getVoiceRecording(recordingId) ?: return@launch
            walkRepository.updateVoiceRecording(recording.copy(transcription = newText))
            editingRecordingId.value = null
            analyzeOrForgetSafely(recording.uuid, newText)
        }
    }

    /**
     * Analysis is strictly best-effort once the transcription write has
     * landed: an unwrapped throw here would escape `viewModelScope.launch`
     * and crash the process (mirrors
     * [org.walktalkmeditate.pilgrim.audio.TranscriptionRunner]'s
     * `analyzeThreadsSafely`).
     */
    private suspend fun analyzeOrForgetSafely(uuid: String, transcription: String?) {
        try {
            withContext(Dispatchers.IO) { threadsAnalyzer.analyzeOrForget(uuid, transcription) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "threads analyzeOrForget failed for recording $uuid", t)
        }
    }

    /**
     * Delete the WAV but keep the Room row. Transcription stays
     * visible; the row composable resolves "file unavailable" by
     * checking [VoiceRecordingFileSystem.fileExists] against the
     * preserved [VoiceRecording.fileRelativePath]. Per Stage 5-D
     * memory, the delete path computes its target through the same
     * helper the write path used.
     *
     * If the recording being deleted is the one currently playing,
     * stop playback first — otherwise the controller would keep an
     * active session pointed at a now-deleted file (iOS parity:
     * `audioPlayer.stop()` before `DataManager.deleteRecordingFile()`).
     */
    fun onDeleteFile(recordingId: Long) {
        viewModelScope.launch {
            val recording = walkRepository.getVoiceRecording(recordingId) ?: return@launch
            val currentlyPlayingId =
                (playbackController.state.value as? PlaybackState.Playing)?.recordingId
            if (currentlyPlayingId == recordingId) {
                playbackController.stop()
            }
            try {
                fileSystem.deleteFile(recording.fileRelativePath)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "deleteFile failed for recording $recordingId", t)
            }
            waveformCache.invalidate(recordingId)
            fileSystemVersion.value += 1L
        }
    }

    fun onDeleteAllFiles() {
        viewModelScope.launch {
            // iOS parity: stop any active playback BEFORE walking the
            // delete loop. Without this, ExoPlayer would keep its file
            // descriptor open against a recording whose file is about
            // to disappear — emitting confusing intermediate states.
            playbackController.stop()
            // Snapshot recordings per walk via the suspend reader — a
            // single `observeAllVoiceRecordings().first()` would also
            // work, but iterating walks lets a per-walk failure log
            // its walk id. The user's intent is "delete what I see":
            // any insert that lands mid-loop is fine to keep.
            val walks = try {
                walkRepository.allWalks()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "deleteAllFiles: allWalks() failed", t)
                return@launch
            }
            for (walk in walks) {
                val recordings = try {
                    walkRepository.voiceRecordingsFor(walk.id)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    android.util.Log.w(
                        TAG,
                        "deleteAllFiles: voiceRecordingsFor(${walk.id}) failed",
                        t,
                    )
                    continue
                }
                for (recording in recordings) {
                    try {
                        fileSystem.deleteFile(recording.fileRelativePath)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        android.util.Log.w(
                            TAG,
                            "deleteAllFiles: deleteFile failed for recording ${recording.id}",
                            t,
                        )
                    }
                    waveformCache.invalidate(recording.id)
                }
            }
            fileSystemVersion.value += 1L
        }
    }

    /**
     * Clear the existing transcription so the row shows "Transcribing..."
     * while WorkManager runs, then enqueue a transcription pass for
     * the recording's walk. The scheduler iterates pending rows
     * within the walk, so a per-recording API is unnecessary —
     * unaffected siblings are simply re-checked and skipped.
     *
     * Fails closed pre-Ready, and for a recording whose audio is gone,
     * whose transcript is the only copy: the swipe is disabled in the UI,
     * and this guard catches a stale-UI dispatch before the destructive
     * null write (U11 spec section 5).
     *
     * BEH-59 carry: the null write has nothing worth analyzing yet, so
     * [threadsAnalyzer] always removes any stale stored context here
     * (regardless of the toggle) — appended AFTER the existing state
     * updates and scheduler call so their ordering/timing is unchanged;
     * see [onTranscriptionEdit]'s KDoc for the off-main rationale.
     */
    fun onRetranscribe(recordingId: Long) {
        if (!retranscribeEnabled.value) return
        viewModelScope.launch {
            val recording = walkRepository.getVoiceRecording(recordingId) ?: return@launch
            val hasAudio = withContext(Dispatchers.IO) { fileSystem.fileExists(recording.fileRelativePath) }
            if (!hasAudio) return@launch
            walkRepository.updateVoiceRecording(
                recording.copy(transcription = null, wordsPerMinute = null),
            )
            // Marked AFTER the null write so the clearer can't drop the
            // id against a stale still-transcribed emission.
            _manualTranscribing.update { it + recordingId }
            transcriptionScheduler.scheduleForWalk(recording.walkId)
            analyzeOrForgetSafely(recording.uuid, null)
        }
    }

    fun onStartEditing(recordingId: Long) {
        editingRecordingId.value = recordingId
    }

    fun onStopEditing() {
        editingRecordingId.value = null
    }

    private companion object {
        const val TAG = "RecordingsListVM"
        /**
         * Delay in milliseconds between starting playback of an inactive
         * recording and seeking it. Mirrors iOS's
         * `DispatchQueue.main.asyncAfter(deadline: .now() + 0.1)`.
         */
        const val SEEK_AFTER_START_DELAY_MILLIS = 100L
    }
}
