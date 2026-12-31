// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.di

import android.content.Context
import android.content.res.Configuration
import android.os.PowerManager
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkScrollBrush
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.data.WalkRepository
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.HemisphereStore
import org.walktalkmeditate.pilgrim.walk.InkHomecoming
import org.walktalkmeditate.pilgrim.walk.WalkFinalizationScope
import org.walktalkmeditate.pilgrim.widget.InkHomeHours
import org.walktalkmeditate.pilgrim.widget.InkHomeWidget

@Module
@InstallIn(SingletonComponent::class)
internal object InkHomeModule {
    /** The widget has to find them for weeks, so not in the cache, and they show routes, so in no backup and on no other phone. */
    @Provides
    @Singleton
    fun provideShelf(@ApplicationContext context: Context) = InkHomeShelf(File(context.noBackupFilesDir, InkHomeShelf.FOLDER))

    @Provides
    @Singleton
    fun provideKeeper(@ApplicationContext context: Context, shelf: EmakiShelf, studio: EmakiStudio, hours: InkHomeHours) =
        InkHomeKeeper(shelf, studio, sizes = { InkHomeWidget.placed(context) }, reload = { InkHomeWidget.reload(context, hours) })

    /** One for the wallpaper and its preview, so that they read the walks once. */
    @Provides
    @Singleton
    fun provideWallKeeper(shelf: EmakiShelf, studio: EmakiStudio) = InkWallKeeper(shelf, studio)

    /** Both processes have one, on the same folder: the app paints, and `:tracker` shows. In no backup and on no other phone. */
    @Provides
    @Singleton
    fun provideScrollShelf(@ApplicationContext context: Context) = InkScrollShelf(File(context.noBackupFilesDir, InkScrollShelf.FOLDER))

    @Provides
    @Singleton
    fun provideScrollBrush(@ApplicationContext context: Context, shelf: InkScrollShelf, @WalkFinalizationScope scope: CoroutineScope, hemisphere: HemisphereStore) =
        InkScrollBrush(
            shelf, scope,
            isSaving = {
                context.getSystemService<PowerManager>()?.isPowerSaveMode == true && !ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            },
            isDark = { context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES },
            isSouthern = { hemisphere.known() == Hemisphere.Southern },
        )

    @Provides
    @Singleton
    fun provideHomecoming(@ApplicationContext context: Context, repository: WalkRepository, shelf: InkScrollShelf) = InkHomecoming(context, repository, shelf)

    @Provides
    fun provideWidget(@ApplicationContext context: Context, keeper: InkHomeKeeper, hours: InkHomeHours, hemisphere: HemisphereStore) =
        InkHomeWidget(context, keeper, hours, isSouthern = { hemisphere.known() == Hemisphere.Southern })
}
