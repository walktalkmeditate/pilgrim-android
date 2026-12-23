// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.prompt

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/**
 * The app's only image labeler, on ML Kit's bundled 447-class model.
 *
 * There must never be a second one. `getClient` starts loading the model at
 * once, on a thread of its own, and when two load at the same moment ML Kit
 * aborts the process ("AnalyticsReceiver was already registered for
 * namespace"). The goshuin seals used to have their own, and opening a walk
 * with new photos could start both.
 *
 * The prompt context wants the top 8 weak-or-strong tags above 0.3 to feed
 * scene context to the LLM. The seals want one strong label per photo, so
 * [org.walktalkmeditate.pilgrim.data.photo.MlKitPhotoLabeler] asks here and
 * drops the weak ones.
 *
 * Concurrent `process` calls aren't safe per ML Kit docs, so the
 * [Mutex] serializes them.
 */
@Singleton
class MlKitImageLabelerClient @Inject constructor() : ImageLabelerClient {

    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(CONFIDENCE_THRESHOLD)
            .build(),
    )
    private val mutex = Mutex()

    override suspend fun label(bitmap: Bitmap): List<LabeledTag> = mutex.withLock {
        val image = InputImage.fromBitmap(bitmap, /* rotationDegrees = */ 0)
        labeler.process(image).await()
            .map { LabeledTag(text = it.text, confidence = it.confidence) }
    }

    private companion object {
        const val CONFIDENCE_THRESHOLD: Float = 0.3f
    }
}
