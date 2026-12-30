// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper

/** Draws the painted widget again when the next hour begins, or as soon after it as the phone is awake. */
internal class InkHomeHours @Inject constructor(@param:ApplicationContext private val context: Context) {
    /**
     * Each hour has a name of its own. Asked twice it is still one, and a
     * worker that asks for the next hour does not take the place of itself.
     */
    fun next(now: Instant = Instant.now()) {
        val hour = now.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS)
        val request = OneTimeWorkRequestBuilder<InkHomeHourWorker>()
            .setInitialDelay(Duration.between(now, hour).toMillis() + LATE, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(name(hour), ExistingWorkPolicy.KEEP, request)
    }

    companion object {
        /** Surely in the new hour. */
        private const val LATE = 5_000L

        fun name(hour: Instant): String = "ink_home_${hour.epochSecond / 3600}"
    }
}

/** With Ink off, or once the last widget is gone, no hour follows. */
@HiltWorker
internal class InkHomeHourWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val keeper: InkHomeKeeper,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        keeper.change()
        return Result.success()
    }
}
