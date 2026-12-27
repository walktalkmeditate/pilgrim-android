// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.ui.etegami.EtegamiSealBitmapRenderer

/** Seals laid over iOS's own pictures of the same walks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SealPictureTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cases = SealReference.load().cases

    private fun drawn(spec: SealSpec): Bitmap {
        val page = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        page.eraseColor(SealReference.PAPER.toArgb())
        val seal = EtegamiSealBitmapRenderer.renderToBitmap(spec, spec.ink, 512, context)
        Canvas(page).drawBitmap(seal, 0f, 0f, null)
        return page
    }

    private fun ios(name: String): Bitmap =
        javaClass.getResourceAsStream("/seal/ref-$name.png").use { BitmapFactory.decodeStream(it) }

    /** Darkness summed over 8 px tiles, so neither platform's edge smoothing counts. */
    private fun tiles(picture: Bitmap): DoubleArray {
        val pixels = IntArray(512 * 512).also { picture.getPixels(it, 0, 512, 0, 0, 512, 512) }
        fun light(p: Int) = ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255)) / 3.0
        val paper = light(pixels[0])
        val out = DoubleArray(64 * 64)
        pixels.forEachIndexed { i, p -> out[i / 512 / 8 * 64 + i % 512 / 8] += paper - light(p) }
        return out
    }

    /** Share of the ink that is out of place: 0 is the same picture, 2 shares nothing. */
    private fun apart(a: Bitmap, b: Bitmap): Double {
        val (x, y) = tiles(a) to tiles(b)
        return x.indices.sumOf { abs(x[it] - y[it]) } / y.sum()
    }

    @Test fun `each seal is the picture iOS draws`() {
        cases.forEach { case ->
            val picture = drawn(case.spec())
            System.getProperty("sealPictures")?.let { folder ->
                File(folder, "android-${case.name}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val own = apart(picture, ios(case.name))
            println("seal ${case.name}: $own")
            assertTrue("${case.name} is $own from iOS's picture", own < 0.15)
            cases.filter { it.name != case.name }.forEach { other ->
                assertTrue("${case.name} is not ${other.name}", apart(picture, ios(other.name)) > 0.3)
            }
        }
    }

    @Test fun `rain, snow and wind mark the seal, and a clear or foggy sky does not`() {
        val dry = cases.first().spec().copy(weather = null)
        fun same(weather: String?) = drawn(dry.copy(weather = weather)).sameAs(drawn(dry))
        listOf("lightRain", "heavyRain", "thunderstorm", "snow", "wind").forEach { assertFalse(it, same(it)) }
        listOf("clear", "partlyCloudy", "overcast", "fog", "haze", "").forEach { assertTrue(it, same(it)) }
    }

    @Test fun `a seal keeps its proportions at any size`() {
        val spec = cases.first().spec()
        val small = EtegamiSealBitmapRenderer.renderToBitmap(spec, spec.ink, 128, context)
        val large = EtegamiSealBitmapRenderer.renderToBitmap(spec, spec.ink, 1024, context)
        fun reach(b: Bitmap): Float {
            val row = b.height / 2
            return (0 until b.width).first { b.getPixel(it, row) ushr 24 > 60 } / b.width.toFloat()
        }
        assertEquals(reach(large), reach(small), 0.01f)
    }
}
