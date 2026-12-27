// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `UnitTests/Emaki/EmakiSVGPathTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiSvgPathTest {
    private fun path(data: String): Path = checkNotNull(EmakiSvgPath.path(data))

    private fun Path.bounds() = RectF().also { computeBounds(it, true) }

    private fun Path.holds(x: Int, y: Int) = Region().also { it.setPath(this, Region(0, 0, 200, 200)) }.contains(x, y)

    @Test
    fun `lines and curves`() {
        val path = path("M10 20L30 20C30 40 10 40 10 20Z")
        assertEquals(10f, path.bounds().left, 0.001f)
        assertEquals(20f, path.bounds().width(), 0.001f)
        assertTrue(path.holds(20, 25))
    }

    @Test
    fun `a relative line starts where the last one ended`() {
        assertEquals(RectF(43f, 60f, 43f, 65f), path("M43 60l0 5").bounds())
    }

    @Test
    fun `a full circle hangs below its start`() {
        val path = path("M40 24A11 11 0 1 0 40.1 24Z")
        assertTrue(path.holds(40, 35))
        assertFalse(path.holds(40, 20))
        assertEquals(22f, path.bounds().height(), 0.3f)
    }

    @Test
    fun `broken data gives nothing`() {
        assertNull(EmakiSvgPath.path("M10"))
        assertNull(EmakiSvgPath.path("L10 10"))
        assertNull(EmakiSvgPath.path("M1 1X2 2"))
    }

    @Test
    fun `every animal can be read`() {
        for (animal in EmakiVisitor.entries.map { it.animal } + EmakiAnimal.HERON) {
            for (stroke in animal.strokes) assertNotNull(stroke.data, EmakiSvgPath.path(stroke.data))
        }
    }
}
