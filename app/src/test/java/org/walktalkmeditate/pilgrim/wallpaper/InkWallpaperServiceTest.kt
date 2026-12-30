// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.Application
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.data.PilgrimDatabase
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.appearance.FakeAppearancePreferencesRepository

/** The engine as Android calls it. It has no surface here, so nothing is drawn. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkWallpaperServiceTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, PilgrimDatabase::class.java).allowMainThreadQueries().build()
    private lateinit var fakes: EmakiStudioFakes
    private lateinit var engine: WallpaperService.Engine

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        engine = engine(isPreview = false)
    }

    private fun engine(isPreview: Boolean): WallpaperService.Engine {
        // Without its own onCreate, which wants the whole app.
        val service = Robolectric.buildService(InkWallpaperService::class.java).get()
        service.keeper = InkWallKeeper(fakes.shelf, fakes.studio())
        service.appearance = FakeAppearancePreferencesRepository()
        service.repository = WalkRepository(
            database = db, walkDao = db.walkDao(), routeDao = db.routeDataSampleDao(), altitudeDao = db.altitudeSampleDao(), walkEventDao = db.walkEventDao(),
            activityIntervalDao = db.activityIntervalDao(), waypointDao = db.waypointDao(), voiceRecordingDao = db.voiceRecordingDao(), walkPhotoDao = db.walkPhotoDao(),
        )
        val made = service.onCreateEngine()
        // What Android puts behind it, as far as an engine asks for it.
        val type = Class.forName("android.service.wallpaper.WallpaperService\$IWallpaperEngineWrapper")
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
        val wrapper = unsafe.allocateInstance(type)
        ReflectionHelpers.setField(wrapper, "mIsPreview", isPreview)
        ReflectionHelpers.setField(wrapper, "mWhich", WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
        ReflectionHelpers.setField(WallpaperService.Engine::class.java, made, "mIWallpaperEngine", wrapper)
        return made
    }

    @After
    fun tearDown() {
        engine.onDestroy()
        fakes.rest()
        db.close()
    }

    private val screen get() = ReflectionHelpers.getField<InkWallScreen>(engine, "screen")
    private fun listening() = shadowOf(context).registeredReceivers.count { it.intentFilter.hasAction(Intent.ACTION_USER_PRESENT) }

    private fun send(action: String) {
        context.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun lock(isLocked: Boolean) = shadowOf(context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).setKeyguardLocked(isLocked)

    @Test
    fun `it listens only while it is seen`() {
        assertEquals(0, listening())
        engine.onVisibilityChanged(true)
        engine.onVisibilityChanged(true)
        assertEquals(1, listening())
        engine.onVisibilityChanged(false)
        engine.onVisibilityChanged(false)
        assertEquals(0, listening())
        engine.onVisibilityChanged(true)
        engine.onDestroy()
        assertEquals(0, listening())
    }

    @Test
    fun `each of the ways a phone says that it is open is enough`() {
        val signs = listOf<Pair<String, () -> Unit>>(
            "somebody is present" to { send(Intent.ACTION_USER_PRESENT) },
            "the lock is going" to { engine.onCommand("android.wallpaper.keyguardgoingaway", 0, 0, 0, null, false) },
            "a page turns" to { lock(false); engine.onOffsetsChanged(0.5f, 0f, 1f, 1f, 0, 0) },
            "a touch" to { lock(false); engine.onCommand(WallpaperManager.COMMAND_TAP, 5, 5, 0, null, false) },
            "the home screen comes nearer" to { lock(false); engine.onZoomChanged(0.5f) },
            "it is seen again" to { lock(false); engine.onVisibilityChanged(false); engine.onVisibilityChanged(true) },
        )
        for ((name, sign) in signs) {
            lock(true)
            engine.onVisibilityChanged(true)
            assertEquals(name, true, screen.isWaiting)
            engine.onOffsetsChanged(0.4f, 0f, 1f, 1f, 0, 0)
            assertEquals("$name, and before that nobody came in", true, screen.isWaiting)
            sign()
            assertEquals(name, false, screen.isWaiting)
            engine.onVisibilityChanged(false)
        }
    }

    @Test
    fun `it is locked again only when the phone is`() {
        lock(false)
        engine.onVisibilityChanged(true)
        engine.onCommand("android.wallpaper.keyguardappearing", 0, 0, 0, null, false)
        assertEquals(false, screen.isWaiting)
        lock(true)
        engine.onCommand("android.wallpaper.keyguardappearing", 0, 0, 0, null, false)
        assertEquals(true, screen.isWaiting)
    }

    @Test
    fun `whoever is choosing it does not wait for a lock`() {
        lock(true)
        engine.onDestroy()
        engine = engine(isPreview = true)
        engine.onVisibilityChanged(true)
        assertEquals(false, screen.isWaiting)
    }

    @Test
    fun `power, a surface without size and one that is gone are no trouble`() {
        assertNull(engine.onComputeColors())
        engine.onVisibilityChanged(true)
        send(Intent.ACTION_POWER_CONNECTED)
        send(Intent.ACTION_POWER_DISCONNECTED)
        send(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        engine.onSurfaceChanged(engine.surfaceHolder, 0, 0, 0)
        engine.onSurfaceChanged(engine.surfaceHolder, 0, 90, 198)
        engine.onSurfaceDestroyed(engine.surfaceHolder)
        engine.onSurfaceRedrawNeeded(engine.surfaceHolder)
        engine.onWallpaperFlagsChanged(WallpaperManager.FLAG_SYSTEM)
        shadowOf(Looper.getMainLooper()).idle()
    }
}
