// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.sounds

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.walktalkmeditate.pilgrim.domain.WalkState

/**
 * The meditation screen's mute (iOS `MeditationView.soundscapeLabel`).
 *
 * The screen and the voice guide run in the UI process and the soundscape
 * in `:tracker`, and Android can restart either one mid-sitting. So the
 * mute is kept in the settings both read (issue #255), and names its
 * sitting by when it began: it ends with that sitting, and one left behind
 * matches no other, so nothing has to clear it.
 */
interface SittingMuteRepository {

    /** The sitting whose soundscape is muted and whose voice guide is paused with it, or null. */
    val mutedSitting: StateFlow<Long?>

    suspend fun toggle(sittingStartedAt: Long)

    /** The walker picked another soundscape, which plays aloud, or none. */
    suspend fun unmute()

    /** For tests that don't mute. */
    object NoOp : SittingMuteRepository {
        override val mutedSitting: StateFlow<Long?> = MutableStateFlow(null)
        override suspend fun toggle(sittingStartedAt: Long) = Unit
        override suspend fun unmute() = Unit
    }
}

/** Whether this is the sitting that began at [startedAt]. */
fun WalkState.isSittingFrom(startedAt: Long?): Boolean =
    startedAt != null && (this as? WalkState.Meditating)?.meditationStartedAt == startedAt

@Singleton
class DataStoreSittingMuteRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @SoundsPreferencesScope private val scope: CoroutineScope,
) : SittingMuteRepository {

    override val mutedSitting: StateFlow<Long?> =
        dataStore.data
            .catch { t ->
                Log.w(TAG, "sitting mute read failed; emitting empty", t)
                emit(emptyPreferences())
            }
            .map { it[KEY_MUTED_SITTING] }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, null)

    override suspend fun toggle(sittingStartedAt: Long) = edit { prefs ->
        if (prefs[KEY_MUTED_SITTING] == sittingStartedAt) {
            prefs.remove(KEY_MUTED_SITTING)
        } else {
            prefs[KEY_MUTED_SITTING] = sittingStartedAt
        }
    }

    override suspend fun unmute() = edit { it.remove(KEY_MUTED_SITTING) }

    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        try {
            dataStore.edit { change(it) }
        } catch (e: IOException) {
            Log.w(TAG, "sitting mute not saved", e)
        }
    }

    private companion object {
        const val TAG = "SittingMute"
        val KEY_MUTED_SITTING = longPreferencesKey("mutedSoundscapeSitting")
    }
}
