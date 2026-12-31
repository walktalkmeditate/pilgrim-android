// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.service

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkScrollKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkScrollOrder
import org.walktalkmeditate.pilgrim.core.ink.InkScrollPicture
import org.walktalkmeditate.pilgrim.core.ink.InkScrollScene
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.domain.WalkAccumulator
import org.walktalkmeditate.pilgrim.domain.seek.SeekGlanceState
import org.walktalkmeditate.pilgrim.walk.honor.HonorGlanceState

/**
 * The scene for the notification of the walk that is on, with Ink on. It lives
 * beside the recording, so it may take its time but never the walk's: whatever
 * fails here is told to nobody, and the notification is the one without it.
 */
internal class WalkScroll(
    private val shelf: InkScrollShelf, private val order: (InkScrollOrder) -> Unit,
    dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1), private val now: () -> Instant = Instant::now,
    private val lastPlace: () -> InkHomeKeeper.Place? = { null },
) {
    data class Update(
        val walk: WalkAccumulator, val isMeditating: Boolean, val isSpeaking: Boolean, val seek: SeekGlanceState?, val honor: HonorGlanceState?,
        val isDark: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    // Both only ever touched on the dispatcher, which does one thing at a time.
    private var keeper: InkScrollKeeper? = null
    private var last: Pair<InkScrollPicture, WalkScene>? = null

    val isOn: Boolean get() = shelf.isOn

    /** What [update] looks like. Null with Ink off, until there is a picture, and when it takes too long. */
    suspend fun scene(update: Update): WalkScene? {
        if (!isOn) return null
        return withTimeoutOrNull(PATIENCE_MS) {
            scope.async {
                try {
                    draw(update)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w(TAG, "no scene for the notification", t)
                    null
                }
            }.await()
        }
    }

    private fun draw(update: Update): WalkScene? {
        val walk = update.walk
        val keeper = keeper?.takeIf { it.walk == walk.startedAt } ?: InkScrollKeeper(walk.startedAt, walk.mode, shelf, order, now, lastPlace = lastPlace).also { keeper = it }
        val tile = keeper.next(walk.distanceMeters, update.isMeditating, update.isSpeaking, update.seek, update.honor, walk.lastLocation)
        val picture = InkScrollPicture.of(tile, keeper.walk, shelf, update.isDark) ?: return null
        last?.let { (seen, scene) -> if (seen == picture) return scene }
        return WalkScene.of(picture, shelf)?.also { last = picture to it }
    }

    fun stop() = scope.cancel()

    private companion object {
        const val TAG = "WalkScroll"
        const val PATIENCE_MS = 3_000L
    }
}

/** The same picture twice, because Android sends every bitmap as it is, and folded up there is hardly room for it. */
internal class WalkScene(val large: Bitmap, val small: Bitmap) {
    companion object {
        private const val WIDE = 900
        private const val SMALL = 300

        fun of(picture: InkScrollPicture, shelf: InkScrollShelf): WalkScene? = picture.paint(shelf, WIDE)?.let {
            WalkScene(it, Bitmap.createScaledBitmap(it, SMALL, SMALL * InkScrollScene.TALL / 1000, true))
        }
    }
}

/**
 * Puts the scene under the one line of [words], in the frame of the system
 * with its header and its buttons. `BigPictureStyle` shows a wide picture
 * whole as well, but only unfolded: folded up it cuts a square out of the
 * middle, or shows none.
 */
internal fun NotificationCompat.Builder.setWalkScene(context: Context, words: CharSequence, scene: WalkScene): NotificationCompat.Builder {
    fun views(layout: Int, image: Bitmap) = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.walk_scene_words, words)
        setImageViewBitmap(R.id.walk_scene_image, image)
    }
    return setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCustomContentView(views(R.layout.walk_scene_folded, scene.small))
        .setCustomBigContentView(views(R.layout.walk_scene, scene.large))
}
