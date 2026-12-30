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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedgerFile
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPainter
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPhotos
import org.walktalkmeditate.pilgrim.core.emaki.EmakiReader
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShelf
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.emaki.restsDuring
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.data.pilgrim.ArchivedWalkRegistry
import org.walktalkmeditate.pilgrim.data.practice.PracticePreferencesRepository
import org.walktalkmeditate.pilgrim.data.share.CachedShareStore
import org.walktalkmeditate.pilgrim.domain.isInProgress
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.HemisphereStore
import org.walktalkmeditate.pilgrim.service.WalkTrackingService
import org.walktalkmeditate.pilgrim.walk.WalkController

@Module
@InstallIn(SingletonComponent::class)
internal object EmakiModule {
    /** The pictures can be painted again, so they live where Android may clear them. The ledger cannot. */
    @Provides
    @Singleton
    fun provideShelf(@ApplicationContext context: Context, home: InkHomeShelf): EmakiShelf =
        EmakiShelf(File(context.cacheDir, EmakiShelf.FOLDER), EmakiLedgerFile(File(context.filesDir, EmakiLedgerFile.NAME)), home)

    @Provides
    @Singleton
    fun provideStudio(
        @ApplicationContext context: Context,
        shelf: EmakiShelf,
        reader: EmakiReader,
        archived: ArchivedWalkRegistry,
        practice: PracticePreferencesRepository,
        hemisphere: HemisphereStore,
        walkController: WalkController,
        shares: CachedShareStore,
    ): EmakiStudio {
        val photos = EmakiPhotos(context.contentResolver)
        return EmakiStudio(
            shelf,
            EmakiStudio.Sources(
                walks = reader::walks,
                archived = { archived.current().keys },
                wishes = {
                    EmakiWishes(
                        zodiac = practice.zodiacSystem.value.takeIf { practice.celestialAwarenessEnabled.value },
                        hemisphere = hemisphere.known(),
                    )
                },
                presence = photos::presence,
                colors = photos::colors,
                paint = EmakiPainter::painting,
                shared = { shares.observeAll().first().filterValues { !it.isExpiredAt() }.keys },
                resting = restsDuring(walkController.state.map { it.isInProgress }) { WalkTrackingService.isExpected(context) }
                    .stateIn(CoroutineScope(Dispatchers.Default), SharingStarted.Eagerly, walkController.state.value.isInProgress),
            ),
        )
    }
}
