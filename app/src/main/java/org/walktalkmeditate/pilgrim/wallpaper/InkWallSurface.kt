// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.graphics.Canvas
import android.util.Log
import android.view.SurfaceHolder

/** What the wallpaper is drawn on. It may be gone at any moment, in the middle of a frame too, and then the frame is lost and nothing else. */
internal class InkWallSurface(private val holder: () -> SurfaceHolder) {
    private var isThere = false
    private var isHardware = true

    fun created() {
        isThere = true
        isHardware = true
    }

    fun destroyed() {
        isThere = false
    }

    fun draw(picture: (Canvas) -> Unit) {
        if (!isThere) return
        val canvas = canvas() ?: return
        try {
            picture(canvas)
        } finally {
            try {
                holder().unlockCanvasAndPost(canvas)
            } catch (e: RuntimeException) {
                Log.w(TAG, "The surface went away", e)
            }
        }
    }

    private fun canvas(): Canvas? {
        if (isHardware) {
            try {
                return holder().lockHardwareCanvas()
            } catch (e: RuntimeException) {
                Log.w(TAG, "No canvas from the graphics chip", e)
                // Until there is another surface it is drawn without.
                isHardware = false
            }
        }
        return try {
            holder().lockCanvas()
        } catch (e: RuntimeException) {
            Log.w(TAG, "No canvas", e)
            null
        }
    }

    private companion object { const val TAG = "InkWallpaper" }
}
