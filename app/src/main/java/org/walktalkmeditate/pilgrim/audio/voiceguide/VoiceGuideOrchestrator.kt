// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.audio.voiceguide

import android.util.Log
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.audio.TalkRecordingActive
import org.walktalkmeditate.pilgrim.data.sounds.SittingMuteRepository
import org.walktalkmeditate.pilgrim.data.sounds.SoundsPreferencesRepository
import org.walktalkmeditate.pilgrim.data.sounds.isSittingFrom
import org.walktalkmeditate.pilgrim.data.voice.VoicePreferencesRepository
import org.walktalkmeditate.pilgrim.data.voiceguide.PromptDensity
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuideFileStore
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuideManifestService
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuidePack
import org.walktalkmeditate.pilgrim.data.voiceguide.VoiceGuidePrompt
import org.walktalkmeditate.pilgrim.domain.Clock
import org.walktalkmeditate.pilgrim.domain.WalkState

/**
 * Stage 10-D: meditation-guide gate is hardcoded ON pending a future MeditationView
 * parity stage that adds both the per-session UI toggle and the DataStore-backed
 * `meditationGuideEnabled` preference. iOS toggles this only inside the meditation
 * options sheet (not in Settings).
 */
private const val MEDITATION_GUIDE_ALWAYS_ENABLED = true

/**
 * App-scoped coordinator that observes the walk-state flow and
 * drives [VoiceGuideScheduler] + [VoiceGuidePlayer] on state
 * transitions. Takes `StateFlow<WalkState>` + `StateFlow<String?>`
 * (selected pack id) via dedicated qualifiers rather than the
 * full `WalkController` + `VoiceGuideSelectionRepository` so tests
 * can inject `MutableStateFlow`s directly. Matches the
 * `MeditationBellObserver` (Stage 5-B) + `VoiceGuideDownloadObserver`
 * (Stage 5-D) pattern — [start] once from `PilgrimApp.onCreate`,
 * subscription lives for the app process.
 *
 * Per-session lifecycle:
 *  - `Active` (and eligible pack downloaded): spawn walk-context
 *    scheduler coroutine. If arriving from `Meditating`, seed a
 *    random 10–15 min post-meditation silence window so the walk
 *    guide doesn't resume mid-breath.
 *  - `Meditating`: cancel walk job, spawn meditation-context
 *    scheduler coroutine (if pack has meditation prompts).
 *  - `Paused` / `Idle` / `Finished`: cancel both, stop player.
 *
 * Each scheduler coroutine runs a 30-second tick loop that feeds
 * decisions to the player. The player's `onFinished` callback
 * closes the loop by advancing the scheduler's play history.
 *
 * MVP behavior notes (deferred deltas from iOS):
 *  - The player's `onFinished` fires on ALL completion paths
 *    including aborts (stop, focus loss, decode error). The
 *    orchestrator's `{ sched.markPlayed(prompt.id) }` lambda
 *    therefore marks prompts played even when cut off mid-stream.
 *    Net effect: the scheduler moves on to a different prompt
 *    next tick rather than replaying the interrupted one — user
 *    hears variety instead of repeats. iOS distinguishes the two.
 *  - The scheduler's `isRecordingVoice` guard reads the
 *    `@TalkRecordingActive` flow (recorder-level
 *    `VoiceRecorder.isRecording`, added with seek U9) so no new
 *    prompt is scheduled while a talk is being captured; the
 *    OS-level audio-focus loss still stops any in-flight prompt via
 *    `AUDIOFOCUS_LOSS_TRANSIENT`.
 *  - Deselecting the pack mid-session doesn't abort the current
 *    scheduler (`eligiblePackOrNull` is checked once per session).
 *    Pack-switch mid-session is out of scope per Stage 5-E design.
 */
@Singleton
class VoiceGuideOrchestrator @Inject constructor(
    @VoiceGuideObservedWalkState
    private val walkState: StateFlow<@JvmSuppressWildcards WalkState>,
    @VoiceGuideSelectedPackId
    private val selectedPackId: StateFlow<@JvmSuppressWildcards String?>,
    private val manifestService: VoiceGuideManifestService,
    private val fileStore: VoiceGuideFileStore,
    private val player: VoiceGuidePlayer,
    private val clock: Clock,
    private val soundsPreferences: SoundsPreferencesRepository,
    private val voicePreferences: VoicePreferencesRepository,
    private val progressRepository: VoiceGuideProgressRepository,
    @VoiceGuidePlaybackScope private val scope: CoroutineScope,
    // Kotlin default keeps the many positional test constructions
    // source-compatible; Hilt ignores defaults and always injects the
    // @TalkRecordingActive binding in production.
    @TalkRecordingActive
    private val talkRecordingActive: StateFlow<@JvmSuppressWildcards Boolean> =
        MutableStateFlow(false),
    // Same default reasoning as above; production always injects the UI's
    // gate publisher, which sends nothing with the release flag off.
    private val promptGate: VoiceGuidePromptGate = VoiceGuidePromptGate {},
    // Same default reasoning again.
    private val sittingMute: SittingMuteRepository = SittingMuteRepository.NoOp,
) : VoiceGuidePauseController {
    private val _isPaused = MutableStateFlow(false)

    private val promptLock = Any()
    private var promptCount = 0L

    /** The prompt the player holds; 0 with none. */
    private var currentPrompt = 0L
    private val _promptSounding = MutableStateFlow(false)

    /**
     * iOS parity `VoiceGuidePlayer.isPlaying` as a level: true from just
     * before a prompt is handed to the player until it ends by any path,
     * and unbroken when one prompt replaces another (iOS re-checks
     * `isPlaying` on every end signal, `WayVoicePlayer.swift:184-190@7c200bf`).
     * [promptGate] hears each change first, so the walk audio gate leaves
     * for `:tracker` before the player starts the prompt (parity spec C §3).
     */
    val promptSounding: StateFlow<Boolean> = _promptSounding.asStateFlow()

    /**
     * iOS parity `VoiceGuideManagement.isPaused` — true when the user
     * has tapped the in-walk play/pause control to suspend the guide.
     * Drives the ActiveWalk audio-indicator icon (play vs pause).
     */
    override val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _activePackName = MutableStateFlow<String?>(null)

    /**
     * iOS parity `VoiceGuideManagement.packName` — the name of the
     * pack whose scheduler is currently running, or null when no
     * guide is active. The ActiveWalk control is only shown when this
     * is non-null. Set when a walk scheduler spawns; cleared when the
     * walk/meditation jobs are cancelled (Paused / Idle / Finished /
     * master-toggle-off).
     */
    override val activePackName: StateFlow<String?> = _activePackName.asStateFlow()

    fun start() {
        scope.launch { observe() }
        scope.launch {
            combine(walkState, sittingMute.mutedSitting) { state, sitting -> state.isSittingFrom(sitting) }
                .distinctUntilChanged()
                .collect { muted -> if (muted) safeStopPlayer() }
        }
    }

    /**
     * The walker's pause, or the mute of the sitting now on (iOS gives
     * sittings their own `MeditationGuideManagement.pauseGuide()`).
     */
    private fun isHeld(): Boolean =
        _isPaused.value || walkState.value.isSittingFrom(sittingMute.mutedSitting.value)

    /**
     * iOS parity `VoiceGuideManagement.pauseGuide()` — suspend the
     * guide. Sets the pause flag (so no new prompt is scheduled — the
     * scheduler's own `decide(isPaused = true)` returns null and the
     * per-tick gate in [playOrSkip] short-circuits) and stops any
     * in-flight prompt so the audio cuts immediately on tap.
     */
    override fun pause() {
        _isPaused.value = true
        safeStopPlayer()
    }

    /** iOS parity `VoiceGuideManagement.resumeGuide()`. */
    override fun resume() {
        _isPaused.value = false
    }

    private suspend fun observe() {
        var walkJob: Job? = null
        var meditationJob: Job? = null
        var exitingMeditation = false

        // Stage 10-B master sounds toggle + Stage 10-D voiceGuide toggle:
        // combine walkState with both flags so flipping either toggle
        // mid-walk cancels any active scheduler loop and prevents new
        // spawns while muted. `enabled = soundsOk && voiceOk` — the
        // master sounds toggle remains a "panic mute" that silences
        // everything; the voiceGuide toggle is the iOS-parity per-card
        // switch.
        combine(
            walkState,
            soundsPreferences.soundsEnabled,
            voicePreferences.voiceGuideEnabled,
        ) { state, soundsOk, voiceOk ->
            Triple(state, soundsOk, voiceOk)
        }.collect { (state, soundsOk, voiceOk) ->
            val enabled = soundsOk && voiceOk
            when (state) {
                is WalkState.Active -> {
                    meditationJob?.cancel(); meditationJob = null
                    if (!enabled) {
                        // Master toggle is OFF — cancel any in-flight
                        // walk scheduler and stop the player. Preserve
                        // `exitingMeditation` so that re-enabling
                        // mid-walk (after a Meditating exit) still
                        // honors the post-meditation silence window.
                        walkJob?.cancel(); walkJob = null
                        _activePackName.value = null
                        safeStopPlayer()
                        return@collect
                    }
                    // `walkJob?.isActive != true` catches three cases:
                    // (1) null — first-ever spawn, (2) cancelled, and
                    // CRITICAL (3) completed-but-not-null. Plain
                    // `== null` misses (3): if the eligible-pack check
                    // returns null (pack not yet downloaded, no
                    // selection, etc.), `runSchedulerLoop` returns
                    // normally and `walkJob` stays referencing a
                    // completed Job. Without the `isActive` check,
                    // no new scheduler would spawn for the rest of
                    // the walk even after a pack becomes eligible
                    // (e.g., download completes + auto-selects).
                    if (walkJob?.isActive != true) {
                        val pack = eligiblePackOrNullSync()
                        if (pack != null) {
                            // Only clear `exitingMeditation` (and
                            // consume the silence window) when we
                            // actually spawn with an eligible pack.
                            // If the pack is briefly ineligible here
                            // (e.g., transient FS state), a subsequent
                            // Active emission — fired on every GPS
                            // sample — re-attempts the spawn with the
                            // silence buffer still armed.
                            val silenceSec =
                                if (exitingMeditation) randomPostMeditationSilenceSec() else 0
                            exitingMeditation = false
                            // Do NOT reset `_isPaused` here. The walk-end
                            // branch (Idle/Finished/Paused, below) already
                            // clears it so a fresh walk starts un-paused
                            // (iOS `stopGuiding` parity). Resetting on every
                            // Active spawn ALSO fired on a Meditating → Active
                            // resume, force-resuming a guide the user had
                            // manually paused (AF24). `_isPaused` is only ever
                            // set by the user — meditation cancels the walk
                            // job, it never pauses — so a pause surviving into
                            // this spawn is a user pause to preserve.
                            _activePackName.value = pack.name
                            walkJob = scope.launch {
                                try {
                                    runSchedulerLoop(
                                        pack = pack,
                                        ctx = VoiceGuideScheduler.SchedulerContext.Walk,
                                        postMedSilenceSec = silenceSec,
                                    )
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    Log.w(TAG, "walk scheduler loop failed", t)
                                }
                            }
                        }
                    }
                }
                is WalkState.Meditating -> {
                    walkJob?.cancel(); walkJob = null
                    if (!enabled || !MEDITATION_GUIDE_ALWAYS_ENABLED) {
                        // Master toggle is OFF — cancel any in-flight
                        // meditation scheduler and stop the player.
                        // Do NOT arm `exitingMeditation` here: if the
                        // user keeps sounds OFF for the entire session,
                        // no meditation prompts ever played, so there's
                        // no rationale for a post-meditation silence
                        // window when sounds are re-enabled. The flag
                        // is only armed when a meditation scheduler
                        // actually spawned (see below).
                        meditationJob?.cancel(); meditationJob = null
                        _activePackName.value = null
                        safeStopPlayer()
                        return@collect
                    }
                    if (meditationJob?.isActive != true) {
                        val pack = eligiblePackOrNullSync()
                        // Only spawn when BOTH pack-is-eligible AND
                        // pack-has-meditation-prompts. Otherwise
                        // treat as a silent meditation session.
                        if (pack != null && pack.meditationPrompts != null &&
                            pack.meditationScheduling != null) {
                            // Arm `exitingMeditation` ONLY now that we
                            // know a real meditation scheduler is about
                            // to run. The Active branch's silence
                            // window only makes sense if the user
                            // actually heard prompts during the
                            // session.
                            exitingMeditation = true
                            _activePackName.value = pack.name
                            meditationJob = scope.launch {
                                try {
                                    runSchedulerLoop(
                                        pack = pack,
                                        ctx = VoiceGuideScheduler.SchedulerContext.Meditation,
                                    )
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    Log.w(TAG, "meditation scheduler loop failed", t)
                                }
                            }
                        }
                    }
                }
                is WalkState.Paused,
                WalkState.Idle,
                is WalkState.Finished -> {
                    walkJob?.cancel(); walkJob = null
                    meditationJob?.cancel(); meditationJob = null
                    exitingMeditation = false
                    // iOS parity `VoiceGuideManagement.stopGuiding`:
                    // clear the active-pack name (hides the ActiveWalk
                    // control) and reset the pause flag so the next
                    // walk's guide starts un-paused.
                    _activePackName.value = null
                    _isPaused.value = false
                    safeStopPlayer()
                    // Deliberately NO clear() on Finished/Idle — iOS
                    // parity: the played-prompt set persists per pack
                    // across walks (`VoiceGuideManagement.persistHistory`),
                    // so walk N + 1 with the same pack opens with a fresh
                    // prompt instead of replaying seq=1 every time.
                    // Cycle-when-exhausted is handled inside the scheduler
                    // (`nextPrompt` clears `played` in memory and the
                    // next `save` shrinks the persisted snapshot to match).
                }
            }
        }
    }

    private suspend fun runSchedulerLoop(
        pack: VoiceGuidePack,
        ctx: VoiceGuideScheduler.SchedulerContext,
        postMedSilenceSec: Int = 0,
    ) {
        val (prompts: List<VoiceGuidePrompt>, density: PromptDensity) = when (ctx) {
            VoiceGuideScheduler.SchedulerContext.Walk ->
                pack.prompts to pack.scheduling
            VoiceGuideScheduler.SchedulerContext.Meditation -> {
                // Caller-side eligibility check already verified these
                // are non-null, but pass the check again as a defense
                // for future callers that skip the observer's guard.
                val medPrompts = pack.meditationPrompts ?: return
                val medDensity = pack.meditationScheduling ?: return
                medPrompts to medDensity
            }
        }
        // Walk-context only: restore the persisted per-pack played-set
        // so each walk with this pack picks up where the prior walk
        // left off (iOS parity — see VoiceGuideProgressRepository's
        // class doc). Meditation context stays per-session (short
        // window, iOS-parity fresh start each time).
        val initialPlayed = if (ctx == VoiceGuideScheduler.SchedulerContext.Walk) {
            val restored = progressRepository.load(pack.id)
            Log.i(TAG, "scheduler loaded pack=${pack.id} restored=${restored.size} ids=$restored")
            restored
        } else {
            emptySet()
        }
        val sched = VoiceGuideScheduler(ctx, prompts, density, clock, initialPlayed)
        sched.start()
        if (postMedSilenceSec > 0) sched.setPostMeditationSilence(postMedSilenceSec)

        try {
            while (currentCoroutineContext().isActive) {
                // iOS parity `VoiceGuideManagement.pauseGuide` →
                // `scheduler.pause()`: while paused the scheduler
                // schedules nothing. `decide(isPaused = true)` already
                // returns null (VoiceGuideScheduler.decide:121), so no
                // new prompt starts while the user has the guide
                // paused. The in-flight prompt was stopped by
                // `pause()`'s `safeStopPlayer()`.
                val prompt = sched.decide(
                    isPaused = isHeld(),
                    isRecordingVoice = talkRecordingActive.value,
                )
                if (prompt != null) {
                    playOrSkip(
                        prompt = prompt,
                        sched = sched,
                        persistPackId = if (ctx == VoiceGuideScheduler.SchedulerContext.Walk) pack.id else null,
                    )
                }
                delay(TICK_INTERVAL_MS)
            }
        } finally {
            safeStopPlayer()
        }
    }

    private fun playOrSkip(
        prompt: VoiceGuidePrompt,
        sched: VoiceGuideScheduler,
        persistPackId: String?,
    ) {
        // Final defensive gate-check immediately before `player.play()`.
        // The combine-driven cancellation in `observe()` covers the
        // common case (toggle OFF → walkJob/meditationJob.cancel +
        // safeStopPlayer) but a 1-frame race exists between
        // `delay(TICK_INTERVAL_MS)` resuming and this synchronous block
        // running. Without this line, a rapid OFF→ON→OFF in that
        // micro-window could let a prompt fire before the cancellation
        // lands. Reading `.value` on the Eagerly StateFlow is
        // non-suspend and current. Mirrors SoundscapeOrchestrator.attemptPlay.
        if (!soundsPreferences.soundsEnabled.value || !voicePreferences.voiceGuideEnabled.value) return
        // Same 1-frame race as above, for the user pause path: a
        // `pause()` landing between the `decide()` non-null return and
        // this synchronous block must not let the prompt fire.
        if (isHeld()) return
        // Filesystem read here is a few `exists + length` syscalls —
        // cheap, and the orchestrator scope is `Dispatchers.Default`
        // (CPU pool), not Main, so there's no ANR risk. Avoiding a
        // `withContext(Dispatchers.IO)` hop keeps the tick loop
        // test-advanceable via `StandardTestDispatcher`.
        val file = fileStore.fileForPrompt(prompt.r2Key)
        if (!file.exists() || file.length() == 0L) {
            // Pack gone or file deleted mid-session. Skip without
            // marking played; orchestrator-level cancellation takes
            // care of the whole-pack removal case.
            Log.w(TAG, "prompt file missing: ${prompt.r2Key}")
            return
        }
        sched.markPlaybackStarted()
        // `player.play` is non-suspend and returns immediately after
        // posting to the main handler — it can't throw CE from the
        // coroutine (cancellation lands at the `delay()` in the outer
        // loop) and any main-thread exception inside the post would
        // never propagate here. No try/catch needed.
        // Walk-context plays persist the scheduler's full played-set
        // snapshot keyed by pack id (iOS parity). Snapshot semantics
        // matter because the scheduler can shrink `played` to empty on
        // a cycle event; persisting the snapshot after every play keeps
        // the stored set in lockstep. Meditation plays stay per-session
        // (persistPackId is null for meditation context).
        Log.i(TAG, "play start prompt=${prompt.id} persistPackId=$persistPackId")
        val promptToken = promptStarting()
        player.play(file) {
            Log.i(TAG, "play onCompletion prompt=${prompt.id} persistPackId=$persistPackId")
            promptEnded(promptToken)
            sched.markPlayed(prompt.id)
            if (persistPackId != null) {
                val snapshot = sched.playedSnapshot()
                scope.launch {
                    try {
                        progressRepository.save(persistPackId, snapshot)
                        Log.i(TAG, "persisted pack=$persistPackId played=${snapshot.size}")
                    } catch (t: Throwable) {
                        Log.w(TAG, "voice-guide progress persist failed", t)
                    }
                }
            }
        }
        // A pause that landed since the check above may have stopped the
        // player before this prompt reached it.
        if (isHeld()) safeStopPlayer()
    }

    /**
     * Raises the level for the prompt about to be handed to the player. A
     * replacing prompt keeps it up: the player ends the one it replaces
     * after this call, and that end no longer names the current prompt.
     */
    private fun promptStarting(): Long = synchronized(promptLock) {
        val token = ++promptCount
        val wasSounding = currentPrompt != 0L
        currentPrompt = token
        if (!wasSounding) {
            _promptSounding.value = true
            promptGate.onPromptLevel(true)
        }
        token
    }

    private fun promptEnded(token: Long) = synchronized(promptLock) {
        if (currentPrompt != token) return@synchronized
        currentPrompt = 0L
        _promptSounding.value = false
        promptGate.onPromptLevel(false)
    }

    /**
     * Non-suspend eligibility check called from the observer's
     * collect lambda. Returns the pack only if it's selected, present
     * in the manifest, and fully downloaded. If the manifest's
     * initial load hasn't completed yet (true race on a fresh cold
     * start followed immediately by a walk — improbable given the
     * UI onboarding flow), `manifestService.pack(id)` returns null
     * and we treat the pack as ineligible. The next `Active`
     * emission (GPS sample a second or two later) retries.
     *
     * Keeping this non-suspend avoids a subtle `StateFlow` conflation
     * risk: a suspend call inside `walkState.collect { }` could miss
     * intermediate state transitions (e.g., `Active → Meditating →
     * Active` while we're awaiting a Deferred). Observer state
     * (walkJob/meditationJob/exitingMeditation) depends on seeing
     * every transition.
     *
     * `selectedPackId.value` assumes the upstream `stateIn(
     * WhileSubscribed)` flow has captured the persisted DataStore
     * value. Safe in production because `VoiceGuideDownloadObserver`
     * keeps `packStates` (→ `selectedPackId`) subscribed for the app
     * process lifetime.
     */
    private fun eligiblePackOrNullSync(): VoiceGuidePack? {
        val packId = selectedPackId.value ?: return null
        val pack = manifestService.pack(id = packId) ?: return null
        // Filesystem read on Default is fine — a couple of `exists +
        // length` syscalls, not Main-thread, no ANR risk.
        return if (fileStore.isPackDownloaded(pack)) pack else null
    }

    private fun safeStopPlayer() {
        try {
            player.stop()
        } catch (t: Throwable) {
            Log.w(TAG, "player.stop failed", t)
        }
    }

    private fun randomPostMeditationSilenceSec(): Int =
        Random.Default.nextInt(POST_MED_SILENCE_MIN_SEC, POST_MED_SILENCE_MAX_SEC + 1)

    private companion object {
        const val TAG = "VoiceGuideOrch"
        const val TICK_INTERVAL_MS = 30_000L
        const val POST_MED_SILENCE_MIN_SEC = 10 * 60 // 10 minutes
        const val POST_MED_SILENCE_MAX_SEC = 15 * 60 // 15 minutes
    }
}
