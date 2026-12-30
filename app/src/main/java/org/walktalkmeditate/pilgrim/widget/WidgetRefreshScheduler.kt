// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules a one-shot refresh of the home-screen widget. Called from
 * `WalkViewModel.finishWalk` so the widget reflects the just-completed
 * walk within the success-criteria 1-minute budget.
 */
interface WidgetRefreshScheduler {
    fun scheduleRefresh()

    /**
     * Enqueue a one-shot refresh at the next local midnight + a small
     * jitter buffer so the relative-date label transitions from
     * "Today" → "Yesterday" promptly and the empty-state mantra
     * rotates daily. The refresh worker re-schedules this on each
     * run so the chain is self-perpetuating across multi-day spans.
     *
     * Manifest-registered `ACTION_DATE_CHANGED` / `ACTION_TIME_SET`
     * BroadcastReceivers do NOT fire on API 26+ apps (implicit-
     * broadcast blocklist), so we use WorkManager instead. Persists
     * across reboots via WorkManager's database-backed queue.
     */
    fun scheduleMidnightRefresh()
}

@Singleton
class WorkManagerWidgetRefreshScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : WidgetRefreshScheduler {

    override fun scheduleRefresh() {
        // Stage 2-F lesson: pairing setExpedited with
        // setRequiresBatteryNotLow crashes at WorkRequest.build() —
        // expedited is only allowed alongside network or storage
        // constraints. Storage-not-low only (Worker reads Room).
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        // KEEP + unique work name so back-to-back finishWalks coalesce —
        // the worker reads "most recent finished walk" itself, no
        // per-walk input data, so dedup is correct (latest walk wins
        // either way).
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    override fun scheduleMidnightRefresh() = scheduleMidnightRefresh(ZonedDateTime.now())

    internal fun scheduleMidnightRefresh(now: ZonedDateTime) {
        val day = now.toLocalDate().plusDays(1)
        // The buffer makes sure that the date has rolled over.
        val midnight = day.atStartOfDay(now.zone).plusMinutes(MIDNIGHT_JITTER_MINUTES)
        val delayMs = Duration.between(now, midnight).toMillis().coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder().setRequiresStorageNotLow(true).build(),
            )
            .build()
        // Each midnight has a name of its own, and KEEP. Under one name
        // the worker, which asks for the next midnight first, took its own
        // place and was cancelled, and a process that started after
        // midnight put tomorrow in the place of the run that was due.
        WorkManager.getInstance(context).enqueueUniqueWork(
            midnightWorkName(day),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "widget_refresh"

        fun midnightWorkName(day: LocalDate): String = "widget_refresh_midnight_$day"
        private const val MIDNIGHT_JITTER_MINUTES = 1L
    }
}
