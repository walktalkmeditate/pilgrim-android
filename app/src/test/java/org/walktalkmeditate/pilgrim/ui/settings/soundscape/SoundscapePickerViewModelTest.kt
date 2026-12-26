// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings.soundscape

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.audio.AudioAsset
import org.walktalkmeditate.pilgrim.data.audio.AudioAssetType
import org.walktalkmeditate.pilgrim.data.audio.AudioManifestService
import org.walktalkmeditate.pilgrim.data.audio.download.DownloadProgress
import org.walktalkmeditate.pilgrim.data.sounds.FakeSittingMuteRepository
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeCatalogRepository
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeDownloadScheduler
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeFileStore
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeSelectionRepository
import org.walktalkmeditate.pilgrim.data.soundscape.SoundscapeState
import org.walktalkmeditate.pilgrim.walk.WalkActionPublisher

/** A pick plays aloud, or stops the soundscape, so either lifts a muted sitting's mute (iOS `SoundscapePlayer.play` / `stop`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SoundscapePickerViewModelTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val sittingMute = FakeSittingMuteRepository(muted = SITTING, paused = SITTING)
    private val viewModel = SoundscapePickerViewModel(idleCatalog(), WalkActionPublisher(context), sittingMute)

    @After
    fun tearDown() = viewModel.viewModelScope.cancel()

    private fun tap(isSelected: Boolean) {
        viewModel.onRowTap(SoundscapeState.Downloaded(rain, isSelected = isSelected))
        shadowOf(context.mainLooper).idle()
    }

    @Test
    fun `picking a soundscape lifts its mute and not the guide's pause`() {
        tap(isSelected = false)

        assertNull(sittingMute.mutedSoundscape.value)
        assertEquals(SITTING, sittingMute.pausedGuide.value)
    }

    @Test
    fun `turning the soundscape off lifts its mute`() {
        tap(isSelected = true)

        assertNull(sittingMute.mutedSoundscape.value)
    }

    private val rain
        get() = AudioAsset(
            id = "rain", type = AudioAssetType.SOUNDSCAPE, name = "rain", displayName = "Rain",
            durationSec = 120.0, r2Key = "soundscape/rain.aac", fileSizeBytes = 128L,
        )

    /** Nothing loads: every scope it launches in has ended. */
    private fun idleCatalog(): SoundscapeCatalogRepository {
        val ended = CoroutineScope(Job().apply { cancel() })
        return SoundscapeCatalogRepository(
            manifestService = AudioManifestService(
                context = context,
                httpClient = OkHttpClient(),
                json = Json,
                scope = ended,
                manifestUrl = "http://localhost/manifest.json",
            ),
            fileStore = SoundscapeFileStore(context),
            selection = SoundscapeSelectionRepository(EmptyDataStore, ended),
            scheduler = NoDownloads,
            scope = ended,
        )
    }

    private object EmptyDataStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = transform(emptyPreferences())
    }

    private object NoDownloads : SoundscapeDownloadScheduler {
        override fun enqueue(assetId: String) = Unit
        override fun retry(assetId: String) = Unit
        override fun cancel(assetId: String) = Unit
        override fun observe(assetId: String): Flow<DownloadProgress?> = flowOf(null)
    }

    private companion object {
        const val SITTING = 1_000L
    }
}
