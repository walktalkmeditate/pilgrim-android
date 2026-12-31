// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.service

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.writeWhole
import org.walktalkmeditate.pilgrim.core.ink.InkHomeLight
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScrollOrder
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Picture
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Pose
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkAccumulator
import org.walktalkmeditate.pilgrim.domain.WalkState

/** With Ink on, the notification of a walk shows its scene. With Ink off it is what it always was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WalkScrollTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val shelf by lazy { InkScrollShelf(folder.root.resolve("scroll")) }
    private val orders = mutableListOf<InkScrollOrder>()
    private val scroll by lazy { WalkScroll(shelf, order = { orders += it }, now = { Instant.parse("2026-06-20T12:00:00Z") }) }

    private val words = "Walking — 1.20 km"
    private val touch = PendingIntent.getActivity(context, 0, Intent("touch"), PendingIntent.FLAG_IMMUTABLE)
    private val actions = WalkNotificationActions(touch, touch, touch)
    private val lockScreen = NotificationCompat.Builder(context, "walk").setSmallIcon(R.drawable.ic_notification_stop).setContentTitle("Walk in progress").build()

    private fun walk(meters: Double = 100.0) =
        WalkAccumulator(walkId = 1, startedAt = WALK, distanceMeters = meters, lastLocation = LocationPoint(timestamp = 0, latitude = 43.0, longitude = 0.0))

    private fun update(meters: Double = 100.0) = WalkScroll.Update(walk(meters), isMeditating = false, isSpeaking = false, seek = null, honor = null, isDark = false)

    private fun notification(scene: WalkScene?): Notification =
        walkNotification(context, "walk", WalkState.Active(walk()), words, touch, actions, lockScreen, scene)

    /** Plain colors, because the painting is tested elsewhere. */
    private fun switchOn() {
        shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK))
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        for (kind in Kind.entries) shelf.scene(Picture(kind), InkPaper.LIGHT, InkHomeLight.NOON, WALK).writeWhole(png)
        for (pose in Pose.entries) shelf.pose(pose, InkPaper.LIGHT, isNight = false).writeWhole(png)
    }

    @Test
    fun `with Ink off there is no scene, and nothing is ordered or written`() = runBlocking {
        assertNull(scroll.scene(update()))
        assertEquals(emptyList<InkScrollOrder>(), orders)
        assertTrue(folder.root.list().orEmpty().isEmpty())
    }

    @Test
    fun `with Ink off the notification is what it was`() {
        val plain = notification(scene = null)
        // As it was built until 2.2.0, line by line.
        val before = NotificationCompat.Builder(context, "walk").setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle("Pilgrim").setContentText(words)
            .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true).setContentIntent(touch).setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(lockScreen).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .also { addWalkActionsForState(it, context, WalkState.Active(walk()), actions) }.build()
        assertEquals(told(before), told(plain))
        assertNull(plain.contentView)
        assertNull(plain.bigContentView)
    }

    private fun told(notification: Notification): Map<String, Any?> = notification.extras.keySet().filter { it != "android.appInfo" }.associateWith { key ->
        @Suppress("DEPRECATION") notification.extras.get(key).toString().substringBefore('@')
    } + mapOf(
        "flags" to notification.flags, "category" to notification.category, "visibility" to notification.visibility, "content" to notification.contentIntent,
        "public" to notification.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(), "actions" to notification.actions?.map { it.title.toString() to it.actionIntent }, "channel" to notification.channelId,
    )

    @Test
    fun `with Ink on the scene is under the same words, and the buttons stay`() = runBlocking {
        switchOn()
        val scene = checkNotNull(scroll.scene(update()))
        assertTrue("no larger than it is shown", scene.large.width <= 900 && scene.small.width <= 400)
        val shown = notification(scene)
        assertEquals(listOf("Waypoint", "Finish"), shown.actions.map { it.title.toString() })
        assertEquals(words, shown.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        for (views in listOf(shown.contentView, shown.bigContentView)) {
            val seen = seen(checkNotNull(views))
            assertEquals(words, seen.findViewById<TextView>(R.id.walk_scene_words).text.toString())
            assertNotNull(seen.findViewById<ImageView>(R.id.walk_scene_image).drawable)
        }
        assertEquals("a phone that hides private notifications shows what it shows today", told(lockScreen), told(shown.publicVersion))
        assertNull(shown.publicVersion.bigContentView)
    }

    private fun seen(views: RemoteViews) = views.apply(context, FrameLayout(context))

    @Test
    fun `the scene is only drawn again when it is different`() = runBlocking {
        switchOn()
        scroll.scene(update(100.0))
        // The first of these stands still, and so do the others.
        val standing = checkNotNull(scroll.scene(update(100.2)))
        assertSame(standing, scroll.scene(update(100.4)))
        assertNotSame(standing, scroll.scene(update(300.0)))
    }

    @Test
    fun `until it is painted there is none, and one that is broken costs nothing but the scene`() = runBlocking {
        shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK))
        assertNull(scroll.scene(update()))
        assertEquals(1, orders.size)
        val broken = WalkScroll(shelf, order = { error("no broadcast") }, now = { Instant.EPOCH })
        assertNull(broken.scene(update()))
    }

    @Test
    fun `with a picture in it there are fewer updates and never more`() {
        fun count(step: Double) = (0..1000).map { meters ->
            WalkTrackingService.notificationFingerprint(WalkState.Active(walk(meters.toDouble())), seekGlance = null, unitsOrdinal = 0, distanceStepMeters = step)
        }.distinct().size
        assertEquals(201, count(WalkTrackingService.DISTANCE_STEP_METERS))
        assertEquals(67, count(WalkTrackingService.SCROLL_STEP_METERS))
    }

    private companion object {
        const val WALK = 1_798_000_000_123L
    }
}
