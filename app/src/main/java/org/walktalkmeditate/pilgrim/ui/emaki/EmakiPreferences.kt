// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** iOS `UserPreferences.emakiHasScrolledBack`. */
internal class EmakiPreferences @Inject constructor(private val dataStore: DataStore<Preferences>) {
    /** Whether the walker has found the older moons. */
    val hasScrolledBack: Flow<Boolean> = dataStore.data
        .catch { e ->
            if (e !is IOException) throw e
            Log.w(TAG, "Could not read", e)
            emit(emptyPreferences())
        }
        .map { it[KEY] ?: false }

    suspend fun scrolledBack() {
        try {
            dataStore.edit { it[KEY] = true }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write", e)
        }
    }

    private companion object {
        const val TAG = "EmakiPreferences"
        val KEY = booleanPreferencesKey("emakiHasScrolledBack")
    }
}
