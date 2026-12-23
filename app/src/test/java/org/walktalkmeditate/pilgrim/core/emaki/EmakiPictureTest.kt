// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every case iOS paints, held to the pictures iOS is held to
 * (`UnitTests/Emaki/EmakiPictureTests.swift:8@6b112a5`).
 *
 * The limits come from measurement. Matching pictures average 0.001 to 0.002
 * apart and two different scenes about 0.16. Do not raise a limit to make a
 * case pass: look at the picture first, in `build/emaki/`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiPictureTest {
    @Test
    fun `every painting matches its reference`() {
        val wrong = EmakiFixtures.names.mapNotNull { name ->
            val started = System.nanoTime()
            val painting = checkNotNull(EmakiPainter.paint(EmakiFixtures.composition(name))) { name }
            val seconds = (System.nanoTime() - started) / 1e9
            val result = EmakiPictureComparison(painting, EmakiFixtures.reference(name))
            println("EMAKI %s mean %.4f worst %.3f in %.2fs".format(name, result.meanDifference, result.worstDifference, seconds))
            val isWrong = result.meanDifference > MEAN_LIMIT || result.worstDifference > WORST_LIMIT
            if (isWrong || System.getenv("EMAKI_KEEP") != null) keep(name, painting)
            painting.recycle()
            "%s mean %.4f worst %.3f".format(name, result.meanDifference, result.worstDifference).takeIf { isWrong }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun keep(name: String, painting: Bitmap) {
        val folder = File("build/emaki").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { painting.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val MEAN_LIMIT = 0.006
        const val WORST_LIMIT = 0.12
    }
}
