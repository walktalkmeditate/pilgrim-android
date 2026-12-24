// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.di

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `pilgrim_prefs` and `geo_cache` are shared by the UI and `:tracker` processes. One JVM can't hold
 * two processes, so this pins the files: what an earlier version saved is still there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DataStoreModuleTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val soundscape = stringPreferencesKey("soundscape")
    private val sounds = booleanPreferencesKey("sounds")

    private suspend fun <T> withStore(
        create: (CoroutineScope) -> DataStore<Preferences>,
        block: suspend (DataStore<Preferences>) -> T,
    ): T {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        return try {
            block(create(scope))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    private val singleProcess: (CoroutineScope) -> DataStore<Preferences> = { scope ->
        PreferenceDataStoreFactory.create(scope = scope) {
            context.preferencesDataStoreFile(DataStoreModule.DATASTORE_NAME)
        }
    }

    @Test
    fun `settings saved by an earlier version are kept`() = runBlocking {
        withStore(singleProcess) { store ->
            store.edit {
                it[soundscape] = "rain"
                it[sounds] = false
            }
        }

        val read = withStore({ DataStoreModule.multiProcessPreferences(context, it) }) { it.data.first() }

        assertEquals("rain", read[soundscape])
        assertEquals(false, read[sounds])
    }

    @Test
    fun `stones queued by an earlier version are kept`() = runBlocking {
        val pending = stringPreferencesKey("pendingPlacements")
        withStore({ scope ->
            PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile("geo_cache") }
        }) { store -> store.edit { it[pending] = "[]" } }

        val read = withStore({
            DataStoreModule.multiProcessPreferences(context, it, DataStoreModule.GEO_CACHE_NAME)
        }) { it.data.first() }

        assertEquals("[]", read[pending])
    }

    @Test
    fun `a saved change is read back`() = runBlocking {
        withStore({ DataStoreModule.multiProcessPreferences(context, it) }) { store ->
            store.edit { it[soundscape] = "rain" }
            store.edit { it[soundscape] = "river" }
            assertEquals("river", store.data.first()[soundscape])
        }
    }
}
