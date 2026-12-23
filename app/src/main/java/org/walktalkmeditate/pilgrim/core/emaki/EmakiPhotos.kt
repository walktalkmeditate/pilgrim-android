// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.min

/**
 * Reads flower colors from photos kept with a walk. Call it off the main thread.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiPhotoLibrary.swift:5-47@6b112a5`. A
 * walk that came from an iPhone names its photos in a way Android cannot
 * open, so those stay [Presence.HIDDEN].
 */
internal class EmakiPhotos(private val resolver: ContentResolver) {
    enum class Presence {
        HERE,
        DELETED,

        /** The walker does not let the app see it. It may still be there. */
        HIDDEN,
    }

    fun presence(photo: String): Presence {
        val uri = contentUri(photo) ?: return Presence.HIDDEN
        return try {
            val file = resolver.openFileDescriptor(uri, "r") ?: return Presence.HIDDEN
            file.close()
            Presence.HERE
        } catch (_: FileNotFoundException) {
            Presence.DELETED
        } catch (e: IOException) {
            hidden(e)
        } catch (e: RuntimeException) {
            // Without the permission it is a SecurityException, and a provider may throw anything else.
            hidden(e)
        }
    }

    private fun hidden(e: Exception): Presence {
        Log.d(TAG, "A photo cannot be read", e)
        return Presence.HIDDEN
    }

    /** Null when the photo cannot be read or has no color. */
    fun colors(photo: String): List<List<Double>>? {
        val uri = contentUri(photo) ?: return null
        return try {
            small(uri)?.let(EmakiPhotoColors::of)
        } catch (e: IOException) {
            Log.d(TAG, "A photo cannot be read", e)
            null
        } catch (e: RuntimeException) {
            Log.d(TAG, "A photo cannot be read", e)
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun contentUri(photo: String): Uri? = photo.toUri().takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }

    private fun small(uri: Uri): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        val side = min(options.outWidth, options.outHeight)
        if (side <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = Integer.highestOneBit((side / SIDE).coerceAtLeast(1))
        options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private companion object {
        const val TAG = "EmakiPhotos"
        const val SIDE = 112
    }
}
