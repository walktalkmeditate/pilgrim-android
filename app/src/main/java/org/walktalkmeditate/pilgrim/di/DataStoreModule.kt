// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {

    internal const val DATASTORE_NAME = "pilgrim_prefs"
    internal const val GEO_CACHE_NAME = "geo_cache"

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = multiProcessPreferences(context, CoroutineScope(Dispatchers.IO + SupervisorJob()))

    /** Both processes fetch into this store, and both post the stones and whispers queued in it. */
    @Provides
    @Singleton
    @GeoCacheDataStore
    fun provideGeoCacheDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> =
        multiProcessPreferences(context, CoroutineScope(Dispatchers.IO + SupervisorJob()), GEO_CACHE_NAME)

    /**
     * The UI writes these settings and `:tracker` plays by them. A
     * single-process store never tells the other process about a write, so
     * `:tracker` kept the values it first read (issue #255).
     */
    internal fun multiProcessPreferences(
        context: Context,
        scope: CoroutineScope,
        name: String = DATASTORE_NAME,
    ): DataStore<Preferences> =
        MultiProcessDataStoreFactory.create(
            serializer = PreferencesFileSerializer,
            scope = scope,
            produceFile = { context.preferencesDataStoreFile(name) },
        )
}

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class GeoCacheDataStore
