// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.photo

import android.app.Application
import android.graphics.Bitmap
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.prompt.ImageLabelerClient
import org.walktalkmeditate.pilgrim.core.prompt.LabeledTag

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MlKitPhotoLabelerTest {

    @Test
    fun `it keeps only the labels the model is sure of, the surest first`() = runTest {
        val shared = object : ImageLabelerClient {
            override suspend fun label(bitmap: Bitmap) = listOf(
                LabeledTag("Fog", 0.3f),
                LabeledTag("Tree", 0.6f),
                LabeledTag("River", 0.9f),
                LabeledTag("Bridge", 0.59f),
            )
        }

        val seen = MlKitPhotoLabeler(shared).label(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))

        assertEquals(listOf("River", "Tree"), seen.map { it.text })
    }
}
