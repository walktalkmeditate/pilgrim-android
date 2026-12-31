// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.walktalkmeditate.pilgrim.core.ink.InkHomeLight
import org.walktalkmeditate.pilgrim.core.ink.InkScrollBrush
import org.walktalkmeditate.pilgrim.core.ink.InkScrollOrder
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.core.ink.InkTile

/**
 * `:tracker` asks the app's own process to paint scenes for its notification.
 * One canvas takes tens of megabytes, and a process that records a walk
 * should stay small and do nothing else. The system starts the app's process
 * to deliver this, as it does for the watchdog every few minutes.
 *
 * Only an app-internal, explicit broadcast reaches it (not exported).
 */
@AndroidEntryPoint
class InkScrollReceiver : BroadcastReceiver() {

    @Inject internal lateinit var brush: InkScrollBrush

    override fun onReceive(context: Context, intent: Intent) {
        val order = orderFrom(intent) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(HOLD_PROCESS_MS) { brush.order(order).join() } ?: Log.w(TAG, "still painting; letting go of the process")
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        private const val TAG = "InkScrollReceiver"

        /**
         * The next broadcast to this process waits behind this one, and that
         * may be the end of the walk. What is not painted by then goes on for
         * as long as the process does, and is asked for again.
         */
        const val HOLD_PROCESS_MS = 10_000L
        private const val EXTRA_WALK = "walk"
        private const val EXTRA_LIGHT = "light"
        private const val EXTRA_SOUTHERN = "southern"
        private const val EXTRA_KINDS = "kinds"
        private const val EXTRA_MISTY = "misty"

        fun ask(context: Context, order: InkScrollOrder) = context.sendBroadcast(intent(context, order))

        fun intent(context: Context, order: InkScrollOrder): Intent = Intent(context, InkScrollReceiver::class.java).apply {
            putExtra(EXTRA_WALK, order.walk)
            putExtra(EXTRA_LIGHT, order.light.name)
            order.isSouthern?.let { putExtra(EXTRA_SOUTHERN, it) }
            putExtra(EXTRA_KINDS, order.pictures.map { it.kind.name }.toTypedArray())
            putExtra(EXTRA_MISTY, order.pictures.map { it.isMisty }.toBooleanArray())
        }

        fun orderFrom(intent: Intent): InkScrollOrder? {
            val light = InkHomeLight.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_LIGHT) } ?: return null
            val misty = intent.getBooleanArrayExtra(EXTRA_MISTY) ?: return null
            val kinds = intent.getStringArrayExtra(EXTRA_KINDS).orEmpty().map { name -> InkTile.Kind.entries.firstOrNull { it.name == name } ?: return null }
            if (kinds.isEmpty() || kinds.size != misty.size) return null
            return InkScrollOrder(
                walk = intent.getLongExtra(EXTRA_WALK, 0), light = light, isSouthern = if (intent.hasExtra(EXTRA_SOUTHERN)) intent.getBooleanExtra(EXTRA_SOUTHERN, false) else null,
                pictures = kinds.zip(misty.toList(), InkScrollShelf::Picture),
            )
        }
    }
}
