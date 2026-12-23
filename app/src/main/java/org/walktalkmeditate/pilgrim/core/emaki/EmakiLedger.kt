// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What was decided when each moon ended, so that archiving a walk later never
 * turns its painting into a different one. Holds no route, place, date or text.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiLedger.swift:5-54@6b112a5`.
 *
 * @property entries by lunation index.
 */
@Serializable
internal data class EmakiLedger(val entries: Map<Int, Entry> = emptyMap()) {
    /**
     * @property visitorWalk the walk it came for.
     * @property walks in order of time. A walk that is not here was imported since, and the moon is decided again.
     * @property sun height of the month's sun in whole degrees. With the date of a walk, an exact one would tell where it was.
     * @property leftOut accents there was no room for. What a walk earns later, such as a mark, may still come in.
     * @property tree only for the scene of the great tree.
     * @property home the place walked most until then, by its number here, and [visits] how often.
     */
    @Serializable
    data class Entry(
        val scene: EmakiSceneKind,
        val visitor: EmakiVisitor? = null,
        val visitorWalk: String? = null,
        val walks: List<Seat>,
        val brush: Int,
        val sun: Double = 0.0,
        val isSouthern: Boolean = false,
        val leftOut: Set<EmakiAccent> = emptySet(),
        val tree: EmakiTree? = null,
        val rule: EmakiRule? = null,
        val meteors: Boolean = false,
        val home: Int? = null,
        val visits: Int = 0,
    ) {
        /** Whether every one of these walks was here when the moon was decided. */
        fun seatsAll(present: List<EmakiWalk>): Boolean {
            val seats = walks.associateBy { it.id }
            return present.all { walk ->
                val seat = seats[walk.id]
                seat != null && (walk.isReleased || seat.place != null)
            }
        }
    }

    /**
     * @property isDark it was after dark there.
     * @property place lakes are numbered from far to near. Null when it was archived before the moon ended.
     */
    @Serializable
    data class Seat(val id: String, val isDark: Boolean, val place: Int? = null)
}

/**
 * Keeps the ledger on disk. A missing or damaged file is the same as an empty
 * one: the moons are decided again.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiLedger.swift:57-77@6b112a5`.
 */
internal class EmakiLedgerFile(private val file: File) {
    fun read(): EmakiLedger = try {
        json.decodeFromString(EmakiLedger.serializer(), file.readText())
    } catch (_: IOException) {
        EmakiLedger()
    } catch (_: IllegalArgumentException) {
        EmakiLedger()
    }

    fun write(ledger: EmakiLedger) {
        val folder = checkNotNull(file.absoluteFile.parentFile)
        Files.createDirectories(folder.toPath())
        val temp = File.createTempFile(".${file.name}", ".tmp", folder)
        try {
            FileOutputStream(temp).use { out ->
                out.write(json.encodeToString(EmakiLedger.serializer(), ledger).toByteArray())
                out.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }

    fun delete() {
        Files.deleteIfExists(file.toPath())
    }

    companion object {
        const val NAME = "emaki-ledger.json"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
