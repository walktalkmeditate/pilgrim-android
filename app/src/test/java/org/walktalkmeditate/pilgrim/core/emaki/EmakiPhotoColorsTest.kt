// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `UnitTests/Emaki/EmakiPhotoColorsTests.swift:5@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiPhotoColorsTest {
    /** Bands of color from top to bottom, each with its share of the height. */
    private fun photo(vararg bands: Pair<Float, Int>, width: Int = 280, height: Int = 280): Bitmap {
        val photo = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(photo)
        var y = 0f
        for ((share, color) in bands) {
            canvas.drawRect(0f, y, width.toFloat(), y + share * height, Paint().apply { this.color = color })
            y += share * height
        }
        return photo
    }

    private val meadow = arrayOf(0.8f to Color.rgb(77, 153, 64), 0.2f to Color.rgb(217, 51, 51))

    @Test
    fun `a small red flower in a large meadow comes first`() {
        val colors = checkNotNull(EmakiPhotoColors.of(photo(*meadow)))
        assertEquals(2, colors.size)
        assertTrue("$colors", colors[0][0] > 200 && colors[0][1] < 80)
    }

    @Test
    fun `a gray photo has no colors`() = assertNull(EmakiPhotoColors.of(photo(1f to Color.GRAY)))

    @Test
    fun `a photo smaller than the sheet still has its color`() {
        assertEquals(listOf(listOf(217.0, 51.0, 51.0)), EmakiPhotoColors.of(photo(1f to Color.rgb(217, 51, 51), width = 9, height = 5)))
    }

    @Test
    fun `a large photo is read through the content resolver`() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        val uri = "content://photos/1"
        val bytes = ByteArrayOutputStream().also { photo(*meadow, width = 1200, height = 900).compress(Bitmap.CompressFormat.PNG, 100, it) }
        shadowOf(resolver).registerInputStreamSupplier(android.net.Uri.parse(uri)) { ByteArrayInputStream(bytes.toByteArray()) }
        val colors = checkNotNull(EmakiPhotos(resolver).colors(uri))
        assertTrue("$colors", colors[0][0] > 200 && colors[0][1] < 80)
    }

    /** The name of a photo that came with a walk from an iPhone. */
    @Test
    fun `a photo that is no content of this phone is hidden, not deleted`() {
        val photos = EmakiPhotos(ApplicationProvider.getApplicationContext<Application>().contentResolver)
        val name = "00000000-0000-0000-0000-000000000000/L0/001"
        assertEquals(EmakiPhotos.Presence.HIDDEN, photos.presence(name))
        assertNull(photos.colors(name))
    }
}
