// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.Application
import android.graphics.Canvas
import android.view.SurfaceHolder
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkWallSurfaceTest {
    private val calls = mutableListOf<String>()
    private val answers = mutableMapOf<String, () -> Any?>("lockHardwareCanvas" to { Canvas() }, "lockCanvas" to { Canvas() })
    private var frames = 0

    private val holder = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SurfaceHolder::class.java), InvocationHandler { _, method, _ ->
        calls += method.name
        answers[method.name]?.invoke()
    }) as SurfaceHolder
    private val surface = InkWallSurface { holder }

    private fun draw() = surface.draw { frames += 1 }

    @Test
    fun `it draws only while there is a surface`() {
        draw()
        surface.created()
        draw()
        surface.destroyed()
        draw()
        assertEquals(1, frames)
        assertEquals(listOf("lockHardwareCanvas", "unlockCanvasAndPost"), calls)
    }

    @Test
    fun `without the graphics chip it goes on, until there is another surface`() {
        answers["lockHardwareCanvas"] = { throw IllegalStateException("gone") }
        surface.created()
        draw()
        draw()
        assertEquals(2, frames)
        assertEquals(1, calls.count { it == "lockHardwareCanvas" })
        surface.created()
        draw()
        assertEquals(2, calls.count { it == "lockHardwareCanvas" })
    }

    @Test
    fun `a surface that goes away in between is no crash`() {
        answers["lockHardwareCanvas"] = { null }
        surface.created()
        draw()
        assertEquals(0, frames)
        answers["lockHardwareCanvas"] = { Canvas() }
        answers["unlockCanvasAndPost"] = { throw IllegalStateException("Surface has already been released") }
        draw()
        assertEquals(1, frames)
    }

    @Test
    fun `a canvas is given back whatever happens to the picture`() {
        surface.created()
        assertThrows(IllegalStateException::class.java) { surface.draw { error("no picture") } }
        assertEquals("unlockCanvasAndPost", calls.last())
    }
}
