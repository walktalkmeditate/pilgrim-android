// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.HemisphereStore
import org.walktalkmeditate.pilgrim.widget.InkHomeHours
import org.walktalkmeditate.pilgrim.widget.InkHomeWidget
import org.walktalkmeditate.pilgrim.widget.WidgetState
import org.walktalkmeditate.pilgrim.widget.WidgetStateRepository

@Module
@InstallIn(SingletonComponent::class)
internal object InkHomeModule {
    /** The widget has to find them for weeks, so not in the cache, and they show routes, so in no backup and on no other phone. */
    @Provides
    @Singleton
    fun provideShelf(@ApplicationContext context: Context) = InkHomeShelf(File(context.noBackupFilesDir, InkHomeShelf.FOLDER))

    @Provides
    @Singleton
    fun provideKeeper(@ApplicationContext context: Context, shelf: EmakiShelf, studio: EmakiStudio, hours: InkHomeHours, state: WidgetStateRepository) =
        InkHomeKeeper(
            shelf, studio, sizes = { InkHomeWidget.placed(context) }, reload = { InkHomeWidget.reload(context, hours) },
            isPlain = { state.stateFlow.first() == WidgetState.Empty },
        )

    /** One for the wallpaper and its preview, so that they read the walks once. */
    @Provides
    @Singleton
    fun provideWallKeeper(shelf: EmakiShelf, studio: EmakiStudio) = InkWallKeeper(shelf, studio)

    @Provides
    fun provideWidget(@ApplicationContext context: Context, keeper: InkHomeKeeper, hours: InkHomeHours, hemisphere: HemisphereStore) =
        InkHomeWidget(context, keeper, hours, isSouthern = { hemisphere.known() == Hemisphere.Southern })
}
