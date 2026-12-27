// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Pins the DataStore library's behavior, which every settings repository
 * leans on: a collector that starts while a write is under way must still
 * be told the new value. DataStore 1.2.1 raised its version number before
 * the file was written, so such a collector took the old value for the new
 * version and skipped the real one, keeping a stale setting until the next
 * write. It showed up as `VoiceGuideSelectionRepositoryTest` timing out
 * on CI now and then, a different test each time.
 */
class DataStoreReadDuringWriteTest {

    @get:Rule val folder = TemporaryFolder()

    @Test fun `a collector that starts during a write still gets the new value`() = runBlocking {
        val writeStarted = CountDownLatch(1)
        val letWriteFinish = CountDownLatch(1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = DataStoreFactory.create(
                serializer = PausingSerializer(writeStarted, letWriteFinish),
                scope = scope,
                produceFile = { folder.root.resolve("setting") },
            )
            val write = launch(Dispatchers.IO) { store.updateData { "new" } }
            writeStarted.await()

            val setting = store.data.stateIn(scope, SharingStarted.Eagerly, NOT_READ_YET)
            assertEquals("old", withTimeoutOrNull(WAIT_MS) { setting.first { it != NOT_READ_YET } })
            letWriteFinish.countDown()
            write.join()

            assertEquals("new", withTimeoutOrNull(WAIT_MS) { setting.first { it == "new" } })
        } finally {
            letWriteFinish.countDown()
            scope.cancel()
        }
    }

    private class PausingSerializer(
        private val writeStarted: CountDownLatch,
        private val letWriteFinish: CountDownLatch,
    ) : Serializer<String> {
        override val defaultValue = "old"

        override suspend fun readFrom(input: InputStream): String = input.readBytes().decodeToString()

        override suspend fun writeTo(t: String, output: OutputStream) {
            writeStarted.countDown()
            letWriteFinish.await()
            output.write(t.toByteArray())
        }
    }

    private companion object {
        const val NOT_READ_YET = "not read yet"
        const val WAIT_MS = 10_000L
    }
}
