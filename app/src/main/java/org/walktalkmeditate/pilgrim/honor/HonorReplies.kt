// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.honor

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.walktalkmeditate.pilgrim.data.entity.VoiceRecording
import org.walktalkmeditate.pilgrim.data.honor.WayStore
import org.walktalkmeditate.pilgrim.walk.honor.voiceOriginIndex

/** The sitting a card offers, as the meditation screen repeats it (iOS `SuggestedSitting`). */
data class SuggestedSitting(
    val minutes: Int,
    /** Worked out from an old share's route rather than recorded. */
    val isEstimate: Boolean = false,
    /** The dataset's own suggestion: nobody sat here to speak of. */
    val isStage: Boolean = false,
)

/** The voice a walk's next completed recording answers (iOS `pendingReplyOrigin`). */
data class PendingReply(
    val walkId: Long,
    val wayId: String,
    val momentId: String,
    /** The recording behind an own walk's voice, which its reply is filed under; null for any other moment. */
    val recordingPath: String? = null,
)

/**
 * "reply here" (parity spec D §7, A §21, correction 3), in the UI process:
 * the origin the card arms, and the mapping filed into the Ways store at
 * each place a recording is saved: the walker's stop, a focus-loss
 * interruption, and the walk-end auto-stop. iOS files from one listener on
 * its recording list, the newest recording, after the recording completes;
 * each insert site here files right after its row lands. Blocking: call on
 * an IO dispatcher.
 *
 * With the release flag off nothing arms an origin, so nothing is filed.
 */
@Singleton
class HonorReplies internal constructor(
    private val setReply: (wayId: String, originN: Int, relativePath: String, originPath: String?) -> Unit,
) {
    @Inject
    constructor(wayStore: WayStore) : this(setReply = wayStore::setReply)

    private val _pending = MutableStateFlow<PendingReply?>(null)
    val pending: StateFlow<PendingReply?> = _pending.asStateFlow()

    private val _filed = MutableStateFlow(0L)

    /** Counts the replies written into a Way's folder, so the card showing their voice reads its reply again. */
    val filed: StateFlow<Long> = _filed.asStateFlow()

    /** iOS `replyHere(to:)`'s first step. An ordinary take already recording becomes the reply (pilgrim-ios #99, matched). */
    fun arm(walkId: Long, wayId: String, momentId: String, recordingPath: String? = null) {
        _pending.value = PendingReply(walkId, wayId, momentId, recordingPath)
    }

    /** The recorder never started, so no completed recording will come to take the origin. */
    fun disarm(walkId: Long) {
        _pending.value?.takeIf { it.walkId == walkId }?.let { _pending.compareAndSet(it, null) }
    }

    /**
     * A discarded walk files no reply (iOS `cancel()`), and a take that kept
     * nothing answers nothing, or the walk's next plain take would be filed
     * as the answer (pilgrim-ios #99). One walk at a time can hold one.
     */
    fun clear() {
        _pending.value = null
    }

    /**
     * iOS `recordReplyIfPending`: files [recording] under the origin voice's
     * own `n`, or a stage's closing line's reserved −1 (pilgrimage-stage spec
     * P3 §13), clearing the origin first. A failed write is silent, as iOS's
     * `try?` is. No caller reaches here without a saved row.
     */
    fun fileIfPending(recording: VoiceRecording) {
        val origin = _pending.value ?: return
        if (origin.walkId != recording.walkId) return
        val n = voiceOriginIndex(origin.momentId) ?: return
        if (!_pending.compareAndSet(origin, null)) return
        try {
            setReply(origin.wayId, n, recording.fileRelativePath, origin.recordingPath)
            _filed.update { it + 1 }
        } catch (_: IOException) {
            // iOS `try?`: the reply's recording stays an ordinary walk recording.
        } catch (_: IllegalArgumentException) {
            // An id the store refuses can't name a folder to file into.
        }
    }

    companion object {
        /** Arms nothing it can file: for callers built outside Hilt with no Honor in play. */
        fun inert() = HonorReplies(setReply = { _, _, _, _ -> })
    }
}

/**
 * The minutes a card's "Sit?" offers the meditation screen's caption (iOS
 * `suggestedMeditationMinutes`, parity spec E §12). Only "Sit?" offers
 * them, so a sitting started from the sheet shows no caption; the offer is
 * for the first sitting that begins after it on the same walk, and is
 * withdrawn when any sitting ends, from the screen or the notification
 * (iOS `finalizeMeditation`, `ActiveWalkViewModel.swift:502-503@7c200bf`).
 */
@Singleton
class TheirSitting @Inject constructor() {

    data class Offer(val walkId: Long, val sitting: SuggestedSitting, val offeredAtMillis: Long)

    private val _offer = MutableStateFlow<Offer?>(null)
    val offer: StateFlow<Offer?> = _offer.asStateFlow()

    fun offer(walkId: Long, sitting: SuggestedSitting, nowMillis: Long) {
        _offer.value = Offer(walkId, sitting, nowMillis)
    }

    fun withdraw() {
        _offer.value = null
    }
}
