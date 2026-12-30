// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** iOS `UserPreferences.inkEnabled`. */
internal class InkPreferences @Inject constructor(private val dataStore: DataStore<Preferences>) {
    /** Paints the Journal from the walker's own walks. The screen as it was stays behind it. */
    val isOn: Flow<Boolean> = dataStore.data
        .catch { e ->
            if (e !is IOException) throw e
            Log.w(TAG, "Could not read", e)
            emit(emptyPreferences())
        }
        .map { it[KEY] ?: false }
        .distinctUntilChanged()

    /** The Journal invites to Ink once. */
    suspend fun isInvited(): Boolean = try {
        dataStore.data.first()[INVITED] ?: false
    } catch (e: IOException) {
        Log.w(TAG, "Could not read", e)
        true
    }

    suspend fun invited() {
        try {
            dataStore.edit { it[INVITED] = true }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write", e)
        }
    }

    /** At most three times ever somebody is told that the walker can be held, and never again once they were sent off. */
    suspend fun mayHint(): Boolean = try {
        var isWelcome = false
        dataStore.edit {
            val told = it[HINTS] ?: 0
            isWelcome = it[STROLLED] != true && told < 3
            if (isWelcome) it[HINTS] = told + 1
        }
        isWelcome
    } catch (e: IOException) {
        Log.w(TAG, "Could not write", e)
        false
    }

    suspend fun strolled() {
        try {
            dataStore.edit { it[STROLLED] = true }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write", e)
        }
    }

    suspend fun set(isOn: Boolean) {
        try {
            dataStore.edit {
                it[KEY] = isOn
                // Who has found it needs no invitation.
                it[INVITED] = true
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write", e)
        }
    }

    private companion object {
        const val TAG = "InkPreferences"
        val KEY = booleanPreferencesKey("inkEnabled")
        val INVITED = booleanPreferencesKey("inkInvited")
        val STROLLED = booleanPreferencesKey("inkStrolled")
        val HINTS = intPreferencesKey("inkStrollHints")
    }
}

/** The switch in Settings, and whoever follows it. Null until it has been read. */
@HiltViewModel
class InkSwitchViewModel @Inject internal constructor(private val preferences: InkPreferences) : ViewModel() {
    val isOn: StateFlow<Boolean?> = preferences.isOn.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun set(isOn: Boolean) {
        viewModelScope.launch { preferences.set(isOn) }
    }
}
