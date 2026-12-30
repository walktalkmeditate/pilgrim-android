// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.updateAll
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.MainActivity
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment
import org.walktalkmeditate.pilgrim.core.ink.InkHomePicture
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkHomeSize
import org.walktalkmeditate.pilgrim.core.ink.InkHomeWindow

/**
 * The widget while it is a painting (`InkHomeView.swift` in
 * `Pilgrim/Scenes/Ink` on iPhone). There the system draws it as a view, with
 * a ring on the water and slow changes. A widget here is a still picture.
 *
 * @property words what TalkBack says.
 * @property lake where a touch opens the walk of another year, on its day. A
 * lantern is too small for a finger, so it is all of the water.
 */
internal class InkHomeShown(val image: Bitmap, val words: String, val lake: Lake?) {
    class Lake(val walk: String, val x: Dp, val y: Dp, val size: DpSize)
}

internal class InkHomeWidget(
    private val context: Context, private val keeper: InkHomeKeeper, private val hours: InkHomeHours, private val isSouthern: suspend () -> Boolean,
    private val now: () -> Instant = Instant::now,
) {
    /** What it looked like at the [change] it was drawn after, in every size the launcher may show it in. */
    class First(val change: Int, val count: Int, val shown: Map<DpSize, InkHomeShown?>)

    private val plain = InkHomeShelf.plain(context.assets)

    suspend fun first(id: GlanceId): First = withContext(Dispatchers.IO) {
        val change = keeper.changes.value
        // Whoever puts it on the home screen today sees the hours pass from now on.
        hours.next()
        val sizes = GlanceAppWidgetManager(context).getAppWidgetSizes(id).distinct()
        First(change, sizes.size, sizes.associateWith { draw(it, sizes.size) })
    }

    /** Null when there was no memory for it. */
    @Composable
    fun shown(first: First): InkHomeShown? {
        val size = LocalSize.current
        // A widget that has just been drawn stays under way for a while, and is not begun anew by another update.
        val change by (keeper.changes as Flow<Int>).collectAsState(first.change)
        val shown by produceState(first.shown[size] ?: first.shown.values.firstOrNull(), size, change) {
            if (change != first.change || size !in first.shown) value = draw(size, first.count)
        }
        return shown
    }

    /**
     * Their own land, or with Ink off and until theirs is painted the one that comes with the app.
     *
     * @param count how many pictures the launcher is given at once. Together they may not be larger than it allows.
     */
    suspend fun draw(size: DpSize, count: Int): InkHomeShown? = withContext(Dispatchers.Default) {
        try {
            val wide = size.width.value
            val high = size.height.value
            val own = keeper.home.note
            val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val home = InkHomeSize.of(wide, high)
            if (wide <= 0 || high <= 0) return@withContext null
            val isOwn = InkHomePicture(keeper.home, own, isDark).isReady(home)
            val note = if (isOwn) own else plain.note.copy(latitude = own.latitude, longitude = own.longitude, isSouthern = own.latitude?.let { it < 0 } ?: isSouthern(), walkingSince = own.walkingSince)
            val picture = InkHomePicture(if (isOwn) keeper.home else plain, note, isDark)
            val moment = InkHomeMoment.of(now(), note)
            val window = InkHomeWindow(home, high.toDouble() / wide, moment.walker)
            val screen = context.resources.displayMetrics
            val pixels = (wide * screen.density).roundToInt()
            val image = picture.paint(window, moment, pixels, bytes(screen.widthPixels, screen.heightPixels, count)) ?: return@withContext null
            InkHomeShown(image, words(moment), moment.lantern?.let { lake(it, window, wide / window.width, size) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "No memory for the picture", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Could not draw the picture", e)
            null
        }
    }

    /** As much of the water as is in the picture, and never too little for a finger. */
    private fun lake(walk: String, window: InkHomeWindow, scale: Double, size: DpSize): InkHomeShown.Lake {
        val lake = window.size.lake
        val left = ((lake.x - lake.width / 2 - window.left) * scale).dp.coerceIn(0.dp, size.width - TOUCH)
        val right = ((lake.x + lake.width / 2 - window.left) * scale).dp.coerceIn(left + TOUCH, size.width)
        val high = (lake.width * lake.tilt * scale).dp.coerceAtLeast(TOUCH)
        val top = ((lake.y - window.top) * scale).dp - high / 2
        return InkHomeShown.Lake(walk, left, top.coerceIn(0.dp, (size.height - high).coerceAtLeast(0.dp)), DpSize(right - left, high))
    }

    private fun words(moment: InkHomeMoment): String {
        val walker = context.getString(
            when (moment.walker) {
                InkHomeMoment.Walker.Away -> R.string.ink_home_away
                InkHomeMoment.Walker.Sitting -> R.string.ink_home_sitting
                is InkHomeMoment.Walker.Walking -> R.string.ink_home_walking
            },
        )
        return context.getString(if (moment.lantern == null) R.string.ink_home_words else R.string.ink_home_words_lantern, walker)
    }

    companion object {
        private const val TAG = "InkHomeWidget"

        /** Android allows one and a half screens for everything a widget brings along, and refuses the whole widget beyond that. */
        fun bytes(wide: Int, high: Int, count: Int): Int = (wide.toLong() * high * 4 / count.coerceAtLeast(1)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        fun of(context: Context): InkHomeWidget = access(context).inkHomeWidget()

        private fun access(context: Context) = EntryPointAccessors.fromApplication(context.applicationContext, InkHomeEntryPoint::class.java)

        /** The sizes that are on the home screen. */
        suspend fun placed(context: Context): Set<InkHomeSize> {
            val manager = GlanceAppWidgetManager(context)
            return manager.getGlanceIds(PilgrimWidget::class.java).flatMap { manager.getAppWidgetSizes(it) }
                .mapTo(HashSet()) { InkHomeSize.of(it.width.value, it.height.value) }
        }

        /** Up to 2.2 the widget wrote down the last walk's distance and time. Nobody would delete that with the walk any more. */
        fun forgetNumbers(context: Context) {
            File(context.filesDir, "datastore/widget_state.preferences_pb").delete()
        }

        /** Draws every widget again, and on the hour from now on. */
        suspend fun reload(context: Context, hours: InkHomeHours) {
            try {
                if (GlanceAppWidgetManager(context).getGlanceIds(PilgrimWidget::class.java).isEmpty()) return
                PilgrimWidget().updateAll(context)
                hours.next()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not draw the widget again", e)
            }
        }

        /** Between day and night the phone changes its paper, and the widget is told by nobody. */
        fun followPaper(application: Application, keeper: InkHomeKeeper, scope: CoroutineScope) {
            fun isDark(configuration: Configuration) = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            var before = isDark(application.resources.configuration)
            application.registerComponentCallbacks(object : ComponentCallbacks {
                override fun onConfigurationChanged(configuration: Configuration) {
                    if (isDark(configuration) == before) return
                    before = isDark(configuration)
                    scope.launch(Dispatchers.IO) { keeper.change() }
                }

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
            })
        }

        /** Asks the launcher to add the widget. False where it cannot be asked. */
        fun add(context: Context): Boolean {
            val manager = context.getSystemService<AppWidgetManager>() ?: return false
            return canAdd(context) && manager.requestPinAppWidget(ComponentName(context, PilgrimWidgetReceiver::class.java), null, null)
        }

        fun canAdd(context: Context): Boolean = context.getSystemService<AppWidgetManager>()?.isRequestPinAppWidgetSupported == true
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface InkHomeEntryPoint {
    fun inkHomeWidget(): InkHomeWidget
}

/** The painting covers the widget, whatever its shape. */
@Composable
internal fun InkHomeContent(shown: InkHomeShown) {
    val context = LocalContext.current
    Box(
        GlanceModifier.fillMaxSize().cornerRadius(12.dp).semantics { contentDescription = shown.words }
            .clickable(actionStartActivity(inkHomeIntent(context, walk = null))),
        contentAlignment = Alignment.TopStart,
    ) {
        Image(ImageProvider(shown.image), contentDescription = null, contentScale = ContentScale.Crop, modifier = GlanceModifier.fillMaxSize())
        shown.lake?.let { lake ->
            val label = context.getString(R.string.ink_home_open_lantern)
            Box(GlanceModifier.padding(start = lake.x, top = lake.y)) {
                Box(
                    GlanceModifier.size(lake.size.width, lake.size.height).semantics { contentDescription = label }
                        .clickable(actionStartActivity(inkHomeIntent(context, lake.walk))),
                ) {}
            }
        }
    }
}

private val TOUCH = 48.dp

/** To Path, or to the [walk] its lantern floats for. */
internal fun inkHomeIntent(context: Context, walk: String?): Intent = Intent(context, MainActivity::class.java).apply {
    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    putExtra(DeepLinkTarget.EXTRA_DEEP_LINK, if (walk == null) DeepLinkTarget.DEEP_LINK_PATH else DeepLinkTarget.DEEP_LINK_REMEMBERED)
    if (walk != null) putExtra(DeepLinkTarget.EXTRA_WALK_UUID, walk)
}
