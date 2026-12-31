// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.writeWhole
import org.walktalkmeditate.pilgrim.core.ink.InkHomeLight
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScroll
import org.walktalkmeditate.pilgrim.core.ink.InkScrollOrder
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Picture
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Pose
import org.walktalkmeditate.pilgrim.core.ink.InkTile
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.widget.DeepLinkTarget

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkHomecomingTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java).allowMainThreadQueries().build()
    private val repository = WalkRepository(
        database = db, walkDao = db.walkDao(), routeDao = db.routeDataSampleDao(), altitudeDao = db.altitudeSampleDao(), walkEventDao = db.walkEventDao(),
        activityIntervalDao = db.activityIntervalDao(), waypointDao = db.waypointDao(), voiceRecordingDao = db.voiceRecordingDao(), walkPhotoDao = db.walkPhotoDao(),
    )
    private val shelf by lazy { InkScrollShelf(folder.root.resolve("scroll")) }
    private val homecoming by lazy { InkHomecoming(context, repository, shelf) }
    private val shown: Notification? get() = shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(InkHomecoming.NOTIFICATION_ID)

    @Before
    fun setUp() {
        shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.LIGHT))
        // Plain colors, because the painting is tested elsewhere.
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        shelf.scene(Picture(Kind.HOME), InkPaper.LIGHT, InkHomeLight.NOON, BEGAN).writeWhole(png)
        for (pose in Pose.entries) shelf.pose(pose, InkPaper.LIGHT, isNight = false).writeWhole(png)
        shelf.keep(InkScrollShelf.Kept(BEGAN, isImperial = false, InkScroll.Kept(InkTile(turn = 4, scene = InkTile.Scene(Kind.PINES), light = InkHomeLight.DAY))))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun walk(end: Long? = BEGAN + 3_731_000): Long = db.walkDao().insert(Walk(startTimestamp = BEGAN, endTimestamp = end, distanceMeters = 5_200.0))

    @Test
    fun `a walk that is saved comes home`() = runBlocking {
        val id = walk()
        homecoming.arrive(id)

        val home = checkNotNull(shown)
        assertEquals("Home", home.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("1:02:11 · 5.20 km", home.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("it goes by itself", 30 * 60_000L, home.timeoutAfter)
        assertEquals("it can be swept away, and goes with a touch", Notification.FLAG_AUTO_CANCEL, home.flags and (Notification.FLAG_AUTO_CANCEL or Notification.FLAG_ONGOING_EVENT))
        assertEquals("a locked screen that hides says no more than that", null, home.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertNull(home.publicVersion.contentView)
        assertNotNull(home.bigContentView)
        assertEquals(DeepLinkTarget.WalkSummary(id), DeepLinkTarget.parse(shadowOf(home.contentIntent).savedIntent))
    }

    @Test
    fun `without Ink, without a picture, and for a walk that goes on or is gone there is none`() = runBlocking {
        val id = walk()
        homecoming.arrive(id + 1)
        shelf.scene(Picture(Kind.HOME), InkPaper.LIGHT, InkHomeLight.NOON, BEGAN).delete()
        homecoming.arrive(id)
        shelf.hide()
        homecoming.arrive(id)
        assertNull(shown)
    }

    @Test
    fun `a walk that is not over does not come home`() = runBlocking {
        homecoming.arrive(walk(end = null))
        assertNull(shown)
    }

    @Test
    fun `it goes with another walk, with one that is forgotten, and with Ink`() = runBlocking {
        val isWalking = MutableStateFlow(false)
        val forgotten = MutableStateFlow(3)
        val isInk = MutableStateFlow(true)
        val following = launch(Dispatchers.Unconfined) { homecoming.follow(isWalking, forgotten, isInk) }
        val id = walk()
        for (change in listOf({ isWalking.value = true }, { forgotten.value = 4 }, { isInk.value = false })) {
            homecoming.arrive(id)
            assertNotNull(shown)
            change()
            assertNull(shown)
        }
        following.cancel()
    }

    @Test
    fun `pictures go a while after the walk, whether it was saved or thrown away`() = runTest(UnconfinedTestDispatcher()) {
        val isWalking = MutableStateFlow(true)
        val following = launch { homecoming.follow(isWalking, MutableStateFlow(0), MutableStateFlow(true)) }
        advanceTimeBy(InkHomecoming.LINGER_MS * 2)
        assertNotNull("not during it", shelf.kept(BEGAN))
        isWalking.value = false
        advanceTimeBy(InkHomecoming.LINGER_MS / 2)
        assertNotNull("not before it has come home", shelf.kept(BEGAN))
        advanceTimeBy(InkHomecoming.LINGER_MS)
        assertNull(shelf.kept(BEGAN))
        assertFalse(shelf.scene(Picture(Kind.HOME), InkPaper.LIGHT, InkHomeLight.NOON, BEGAN).exists())
        assertTrue("the figures stay", shelf.pose(Pose.GREETING, InkPaper.LIGHT, isNight = false).exists())
        following.cancel()
    }

    // What `:tracker` asks for

    @Test
    fun `an order arrives as it was sent`() {
        for (isSouthern in listOf(null, true, false)) {
            val order = InkScrollOrder(BEGAN, InkHomeLight.DUSK, isSouthern, listOf(Picture(Kind.WATER), Picture(Kind.CLEARING, isMisty = true)))
            assertEquals(order, InkScrollReceiver.orderFrom(InkScrollReceiver.intent(context, order)))
        }
        assertNull(InkScrollReceiver.orderFrom(android.content.Intent()))
    }

    @Test
    fun `the painting is done in the app's own process, and only this app can ask for it`() {
        val info = context.packageManager.getReceiverInfo(android.content.ComponentName(context, InkScrollReceiver::class.java), 0)
        assertEquals(context.packageName, info.processName)
        assertFalse(info.exported)
        assertTrue("whoever tells of a finished walk waits behind it", InkScrollReceiver.HOLD_PROCESS_MS <= 10_000)
    }

    private companion object {
        const val BEGAN = 1_798_000_000_000L
    }
}
