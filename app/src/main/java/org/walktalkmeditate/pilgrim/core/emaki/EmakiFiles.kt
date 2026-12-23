// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The file holds all of [bytes] afterwards, or what it held before. */
internal fun File.writeWhole(bytes: ByteArray) {
    val folder = checkNotNull(absoluteFile.parentFile)
    Files.createDirectories(folder.toPath())
    val temp = File.createTempFile(".$name", ".tmp", folder)
    try {
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        Files.move(temp.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: IOException) {
        temp.delete()
        throw e
    }
}
