// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkWallMotion
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.data.appearance.AppearancePreferencesRepository
import org.walktalkmeditate.pilgrim.ui.design.isMotionReduced
import org.walktalkmeditate.pilgrim.ui.ink.papers

/**
 * Path behind the icons. Only hands on what Android says: [InkWallScreen]
 * decides. There is one engine for each surface, and the one in the preview is
 * there beside the one on the home screen.
 *
 * It lives in the app's own process, because only there it hears of a walk
 * that is forgotten before its picture could be seen again.
 */
@AndroidEntryPoint
class InkWallpaperService : WallpaperService() {
    @Inject internal lateinit var keeper: InkWallKeeper
    @Inject internal lateinit var repository: WalkRepository
    @Inject internal lateinit var appearance: AppearancePreferencesRepository

    private val isDark = MutableStateFlow(false)

    override fun onCreate() {
        super.onCreate()
        isDark.value = isDark(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isDark.value = isDark(newConfig)
    }

    private fun isDark(configuration: Configuration) = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun sources() = InkWallScreen.Sources(
        papers = combine(appearance.appearanceMode, isDark) { mode, isDark -> papers(mode).let { (light, dark) -> if (isDark) dark else light } },
        walking = repository.observeActiveWalk().map { walk -> walk?.startTimestamp?.let(Instant::ofEpochMilli) },
        // A walk that is on writes to the same table twice a minute.
        walks = repository.observeAllWalks().map { walks -> walks.filter { it.endTimestamp != null } },
    )

    override fun onCreateEngine(): Engine = InkEngine()

    private inner class InkEngine : Engine(), InkWallScreen.Glass, Choreographer.FrameCallback {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val screen = InkWallScreen(keeper, sources(), scope, this, clock = { SystemClock.uptimeMillis() / 1000.0 })
        private val keyguard = getSystemService<KeyguardManager>()
        private val power = getSystemService<PowerManager>()
        private val surface = InkWallSurface { surfaceHolder }
        private var isListening = false

        /** The screen was off, or locked, when it was last hidden. */
        private var hasSlept = false

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
                Intent.ACTION_USER_PRESENT -> screen.unlock()
                Intent.ACTION_POWER_CONNECTED -> screen.plug(true)
                Intent.ACTION_POWER_DISCONNECTED -> screen.plug(false)
                else -> screen.still(isStill())
            }
        }

        // The surface

        override fun onSurfaceCreated(holder: SurfaceHolder) = surface.created()

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = screen.resize(width, height)

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            come()
            screen.frame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) = surface.destroyed()

        override fun onVisibilityChanged(visible: Boolean) {
            if (visible) {
                listen()
                screen.show(isLocked(), hasSlept, behind(), isStill(), isPlugged(), isPreview)
            } else {
                hasSlept = power?.isInteractive == false || isLocked()
                screen.hide()
                deafen()
            }
        }

        override fun onDestroy() {
            deafen()
            screen.close()
            scope.cancel()
            super.onDestroy()
        }

        // Signs. Phones differ in which of them they give, so each one is reason enough to look whether the phone is still locked.

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float, xPixelOffset: Int, yPixelOffset: Int) {
            come()
            screen.offset(xOffset)
        }

        override fun onZoomChanged(zoom: Float) = come()

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            come()
            when (action) {
                WallpaperManager.COMMAND_TAP -> screen.touch(x.toFloat(), y.toFloat())
                GOING_AWAY -> screen.unlock()
                APPEARING -> if (isLocked()) screen.lock()
            }
            return null
        }

        override fun onWallpaperFlagsChanged(which: Int) = screen.move(behind())

        private fun come() {
            if (screen.isWaiting && !isLocked()) screen.unlock()
        }

        private fun isLocked() = keyguard?.isKeyguardLocked == true

        /** On Android 14 and later an engine knows. Before that, a lock screen with a picture of its own hides this one. */
        private fun behind(): InkWallMotion.Behind = when {
            isPreview -> InkWallMotion.Behind.BOTH
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> behind(wallpaperFlags)
            (getSystemService<WallpaperManager>()?.getWallpaperId(WallpaperManager.FLAG_LOCK) ?: -1) >= 0 -> InkWallMotion.Behind.HOME
            else -> InkWallMotion.Behind.BOTH
        }

        private fun isStill() = power?.isPowerSaveMode == true || isMotionReduced(this@InkWallpaperService)

        private fun isPlugged() = ContextCompat.registerReceiver(this@InkWallpaperService, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0).let { it != null && it != 0 }

        private fun listen() {
            if (isListening) return
            isListening = true
            val signs = IntentFilter(Intent.ACTION_USER_PRESENT).apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            ContextCompat.registerReceiver(this@InkWallpaperService, receiver, signs, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        private fun deafen() {
            if (!isListening) return
            isListening = false
            unregisterReceiver(receiver)
        }

        // Frames

        override fun ask(millis: Long) = Choreographer.getInstance().postFrameCallbackDelayed(this, millis)
        override fun rest() = Choreographer.getInstance().removeFrameCallback(this)
        override fun doFrame(frameTimeNanos: Long) = screen.frame()
        override fun colorsChanged() = notifyColorsChanged()
        override fun onComputeColors(): WallpaperColors? = screen.colors

        override fun draw(picture: (Canvas) -> Unit) = surface.draw(picture)
    }

    internal companion object {
        /** Sent by many phones and promised by none (`WallpaperManager.COMMAND_KEYGUARD_GOING_AWAY` and `COMMAND_KEYGUARD_APPEARING`, both hidden). */
        private const val GOING_AWAY = "android.wallpaper.keyguardgoingaway"
        private const val APPEARING = "android.wallpaper.keyguardappearing"

        fun behind(flags: Int): InkWallMotion.Behind = when (flags and (WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)) {
            WallpaperManager.FLAG_SYSTEM -> InkWallMotion.Behind.HOME
            WallpaperManager.FLAG_LOCK -> InkWallMotion.Behind.LOCK
            else -> InkWallMotion.Behind.BOTH
        }
    }
}
