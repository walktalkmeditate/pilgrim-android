// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Instant

/** Writes what never changes about a walk as plain numbers, and reads it back. Its route is most of it. */
internal object EmakiRoutes {
    fun write(walk: EmakiWalk, file: DataOutputStream) {
        file.writeUTF(walk.id)
        file.time(walk.start)
        file.time(walk.end)
        file.writeDouble(walk.km)
        file.writeDouble(walk.climb)
        file.writeBoolean(walk.latitude != null && walk.longitude != null)
        if (walk.latitude != null && walk.longitude != null) {
            file.writeDouble(walk.latitude)
            file.writeDouble(walk.longitude)
        }
        file.writeBoolean(walk.line != null)
        val line = walk.line ?: return
        file.numbers(line.route.flatten())
        file.numbers(line.dwell)
        file.writeBoolean(line.profile != null)
        line.profile?.let { file.numbers(it) }
        line.trail.write(file)
    }

    fun read(file: DataInputStream): EmakiWalk {
        val walk = EmakiWalk(
            id = file.readUTF(), start = file.time(), end = file.time(),
            km = file.readDouble(), climb = file.readDouble(),
        )
        val isPlaced = file.readBoolean()
        val latitude = if (isPlaced) file.readDouble() else null
        val longitude = if (isPlaced) file.readDouble() else null
        val line = if (file.readBoolean()) {
            EmakiLine(
                route = file.numbers().chunked(2), dwell = file.numbers(), profile = if (file.readBoolean()) file.numbers() else null,
                trail = EmakiTrail.read(file),
            )
        } else {
            null
        }
        return walk.copy(latitude = latitude, longitude = longitude, line = line)
    }

    private fun DataOutputStream.time(time: Instant) {
        writeLong(time.epochSecond)
        writeInt(time.nano)
    }

    private fun DataInputStream.time(): Instant = Instant.ofEpochSecond(readLong(), readInt().toLong())

    private fun DataOutputStream.numbers(numbers: List<Double>) {
        writeInt(numbers.size)
        numbers.forEach(::writeDouble)
    }

    private fun DataInputStream.numbers(): List<Double> = List(readInt()) { readDouble() }
}
