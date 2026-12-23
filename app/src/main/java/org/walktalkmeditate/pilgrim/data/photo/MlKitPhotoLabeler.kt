// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.photo

import android.graphics.Bitmap
import javax.inject.Inject
import javax.inject.Singleton
import org.walktalkmeditate.pilgrim.core.prompt.ImageLabelerClient

/**
 * [PhotoLabeler] on the app's one labeler, which it shares with the prompts
 * ([org.walktalkmeditate.pilgrim.core.prompt.MlKitImageLabelerClient] says
 * why there is only one).
 *
 * Confidence threshold 0.6 balances the bundled model's noise floor
 * (~0.5) against losing legitimate weak-but-correct labels (~0.7).
 * Adjust only with a downstream-consumer reason.
 */
@Singleton
class MlKitPhotoLabeler @Inject constructor(private val labeler: ImageLabelerClient) : PhotoLabeler {

    override suspend fun label(bitmap: Bitmap): List<LabeledResult> = labeler.label(bitmap)
        .filter { it.confidence >= CONFIDENCE_THRESHOLD }
        .map { LabeledResult(text = it.text, confidence = it.confidence.toDouble()) }
        .sortedByDescending { it.confidence }

    companion object {
        const val CONFIDENCE_THRESHOLD: Float = 0.6f
    }
}
