// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `UnitTests/Emaki/EmakiPrintTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiPrintTest {
    private fun image(isFinished: Boolean) =
        EmakiPrint(ApplicationProvider.getApplicationContext()).image(samplePainting(), "Beaver Moon", isFinished)

    @Test
    fun `the seal comes only when the moon has ended`() {
        for (isFinished in listOf(true, false)) {
            val image = image(isFinished)
            assertEquals(1120 to 1710, image.width to image.height)
            val color = image.getPixel(1120 - 60 - 68, 1710 - 75 + 30)
            assertEquals(isFinished, Color.red(color) > 130 && Color.green(color) < 100)
        }
    }

    @Test
    fun `the name stands under the painting`() {
        val image = image(isFinished = false)
        val words = (60 until 300).sumOf { x -> (1580 until 1690).count { y -> Color.red(image.getPixel(x, y)) < 120 } }
        assertEquals(true, words > 100)
    }
}
