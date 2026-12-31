// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.domain

/**
 * Cumulative paused and meditation durations computed by replaying a
 * walk's event log. Handles *dangling* open intervals — when a user
 * taps Finish from Meditating (or did during a pause, which versions
 * before 2.3.0 had), the reducer folds the ongoing interval into the
 * in-memory accumulator but does not persist a synthetic close event.
 * Pass `closeAt = walk.endTimestamp` for a finished walk (or any known
 * close point) to correctly account for those dangling intervals; pass
 * null while the walk is still open and the caller will fold ongoing
 * intervals from in-memory state.
 */
data class WalkEventTotals(
    val totalPausedMillis: Long,
    val totalMeditatedMillis: Long,
    val pendingPauseAt: Long? = null,
    val pendingMeditationAt: Long? = null,
)

/** A pause and the RESUMED that closed it, in epoch millis. */
data class ClosedPause(val start: Long, val end: Long)

/** The pauses in an event log: the [closed] ones, and when the one still open began, if any. */
data class PairedPauses(val closed: List<ClosedPause>, val openSince: Long?)

/**
 * The one rule for pairing pauses, over [events] in time order: a PAUSED
 * opens a pause and the next RESUMED closes it. A PAUSED while one is
 * already open, and a RESUMED while none is, change nothing.
 */
fun pairPauses(events: List<WalkEventLike>): PairedPauses {
    val closed = mutableListOf<ClosedPause>()
    var openSince: Long? = null
    for (event in events) {
        when (event.type) {
            WalkEventType.PAUSED -> if (openSince == null) openSince = event.timestamp
            WalkEventType.RESUMED -> openSince?.let {
                closed += ClosedPause(start = it, end = event.timestamp)
                openSince = null
            }
            else -> Unit
        }
    }
    return PairedPauses(closed, openSince)
}

/**
 * Replays the event list, pairing `PAUSED → RESUMED` ([pairPauses]) and
 * `MEDITATION_START → MEDITATION_END` into completed intervals. Any
 * open interval at the end is either closed at [closeAt] (for a
 * finished walk) or reported back via [WalkEventTotals.pendingPauseAt]
 * / [pendingMeditationAt] (for a still-open walk — the caller — the
 * [WalkController.restoreActiveWalk] path uses these to set the
 * next [WalkState]).
 */
fun replayWalkEventTotals(
    events: List<WalkEventLike>,
    closeAt: Long? = null,
): WalkEventTotals {
    val pauses = pairPauses(events)
    var paused = pauses.closed.sumOf { (it.end - it.start).coerceAtLeast(0) }
    var meditated = 0L
    var pendingMeditationAt: Long? = null
    for (event in events) {
        when (event.type) {
            WalkEventType.MEDITATION_START -> pendingMeditationAt = event.timestamp
            WalkEventType.MEDITATION_END -> pendingMeditationAt?.let {
                meditated += (event.timestamp - it).coerceAtLeast(0)
                pendingMeditationAt = null
            }
            // Pauses are paired above; the rest are point markers, not spans.
            WalkEventType.PAUSED,
            WalkEventType.RESUMED,
            WalkEventType.WAYPOINT_MARKED,
            WalkEventType.SEEK_MODE,
            WalkEventType.SEEK_ARRIVAL,
            WalkEventType.HONOR_MODE,
            WalkEventType.HONOR_ARRIVAL,
            WalkEventType.UNKNOWN,
            -> Unit
        }
    }
    if (closeAt != null) {
        pauses.openSince?.let { paused += (closeAt - it).coerceAtLeast(0) }
        pendingMeditationAt?.let { meditated += (closeAt - it).coerceAtLeast(0) }
        return WalkEventTotals(paused, meditated)
    }
    return WalkEventTotals(
        totalPausedMillis = paused,
        totalMeditatedMillis = meditated,
        pendingPauseAt = pauses.openSince,
        pendingMeditationAt = pendingMeditationAt,
    )
}

/**
 * Minimal shape needed by [replayWalkEventTotals] — keeps the pure
 * domain function independent of the Room entity class.
 */
interface WalkEventLike {
    val timestamp: Long
    val type: WalkEventType
}

/**
 * Re-derives a walk's [WalkMode] from its persisted event log. Walks
 * stay ordinary Room rows (no mode column); a seek or an honor walk is
 * recognized by the single SEEK_MODE or HONOR_MODE marker written at
 * start. Shared by both controllers' restore/derivation paths so the two
 * processes can never disagree about a walk's mode.
 *
 * [honorEnabled] is the release flag: with it off, an honor walk (an
 * imported iOS one, say) reads as Wander and keeps its events. The honor
 * marker is checked first, as iOS's practice model does
 * (`ActivityContext.swift:46-50@7c200bf`); a walk never carries both.
 */
fun walkModeFromEvents(events: List<WalkEventLike>, honorEnabled: Boolean): WalkMode = when {
    honorEnabled && events.any { it.type == WalkEventType.HONOR_MODE } -> WalkMode.Honor
    events.any { it.type == WalkEventType.SEEK_MODE } -> WalkMode.Seek
    else -> WalkMode.Wander
}
