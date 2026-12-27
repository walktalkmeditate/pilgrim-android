// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.voice

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Canonical path resolver for voice recording files. Stage 10-D introduced this
 * helper to centralize what was previously scattered across `ExoPlayerVoicePlaybackController`,
 * `WhisperEngine`, and `TranscriptionRunner`. Per Stage 5-D memory: delete operations
 * MUST drive their path computation through the SAME function the write path used.
 *
 * Callers pass the entity's `fileRelativePath` (e.g., `"recordings/<walkUuid>/<recUuid>.wav"`).
 */
@Singleton
class VoiceRecordingFileSystem @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Canonical root directory for all voice recordings on disk:
     * `filesDir/recordings/`. Mirrors [OrphanRecordingSweeper.RECORDINGS_DIR]
     * so the sweep + export paths agree on what counts as "the recordings tree".
     */
    fun rootDir(): File = File(context.filesDir, RECORDINGS_DIR)

    fun absolutePath(relativePath: String): File =
        File(context.filesDir, relativePath)

    /**
     * Whether there is audio at [relativePath]. An imported recording has none and an empty path,
     * which resolves to filesDir itself, so a directory doesn't count.
     */
    fun fileExists(relativePath: String): Boolean =
        absolutePath(relativePath).isFile

    fun fileSizeBytes(relativePath: String): Long =
        if (fileExists(relativePath)) absolutePath(relativePath).length() else 0L

    suspend fun deleteFile(relativePath: String): Boolean = withContext(Dispatchers.IO) {
        fileExists(relativePath) && absolutePath(relativePath).delete()
    }

    private companion object {
        const val RECORDINGS_DIR = "recordings"
    }
}
