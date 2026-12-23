// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.pilgrim.builder

import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimArchivedWalk
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimManifest
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimModification
import org.walktalkmeditate.pilgrim.data.pilgrim.PilgrimWalk
import org.walktalkmeditate.pilgrim.data.units.UnitSystem

/** `.pilgrim` files as another program would write them. */
object PackageBytes {
    /** What an iPhone or the web editor writes when only archived walks are in it. */
    fun of(json: Json, archived: List<PilgrimArchivedWalk>): ByteArray {
        val manifest = PilgrimPackageConverter.buildManifest(
            appVersion = "2.2.0",
            walkCount = 0,
            distanceUnits = UnitSystem.Metric,
            celestialAwareness = false,
            zodiacSystem = "tropical",
            beginWithIntention = false,
            exportInstant = Instant.EPOCH,
        ).copy(archived = archived)
        return zip(mapOf("manifest.json" to json.encodeToString(PilgrimManifest.serializer(), manifest).toByteArray()))
    }

    /** [file] as the web editor saves it once something in it was changed. */
    fun edited(json: Json, file: File, edit: (PilgrimWalk) -> PilgrimWalk): ByteArray = ZipFile(file).use { source ->
        zip(
            source.entries().toList().associate { entry ->
                val bytes = source.getInputStream(entry).readBytes()
                entry.name to when {
                    entry.name == "manifest.json" -> {
                        val manifest = json.decodeFromString(PilgrimManifest.serializer(), bytes.decodeToString())
                        val changed = manifest.copy(modifications = listOf(PilgrimModification(op = "edit_intention")))
                        json.encodeToString(PilgrimManifest.serializer(), changed).toByteArray()
                    }
                    entry.name.startsWith("walks/") -> {
                        val walk = json.decodeFromString(PilgrimWalk.serializer(), bytes.decodeToString())
                        json.encodeToString(PilgrimWalk.serializer(), edit(walk)).toByteArray()
                    }
                    else -> bytes
                }
            },
        )
    }

    private fun zip(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
