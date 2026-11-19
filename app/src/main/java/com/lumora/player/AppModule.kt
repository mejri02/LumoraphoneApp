package com.lumora.player

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * Hilt bindings for the existing process-wide services.
 *
 * The app still uses the legacy singleton APIs during this migration. Keeping these bindings in
 * one module lets the repositories introduced in Phase 7c depend on the same implementations
 * without creating a second HTTP client, Store, or catalog cache.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = Net.client

    @Provides
    @Singleton
    fun provideStore(): Store = Store

    @Provides
    @Singleton
    fun provideCatalogCache(): CatalogCache = CatalogCache

    @Provides
    @Singleton
    fun provideTvLink(): TvLink = TvLink

    @Provides
    @Singleton
    fun provideSettingsStorage(store: Store): SettingsStorage = LegacySettingsStorage(store)

    @Provides
    @Singleton
    fun provideSourcesStorage(store: Store): SourcesStorage = LegacySourcesStorage(store)

    @Provides
    @Singleton
    fun provideCatalogDatabase(@ApplicationContext context: Context): CatalogDatabase =
        Room.databaseBuilder(context, CatalogDatabase::class.java, "catalog.db").build()

    @Provides
    @Singleton
    fun provideCatalogStorage(database: CatalogDatabase, cache: CatalogCache): CatalogStorage =
        RoomCatalogStorage(database, cache)

    @Provides
    @Singleton
    fun provideLibraryStorage(store: Store): LibraryStorage = LegacyLibraryStorage(store)

    @Provides
    @Singleton
    fun provideDownloadsStorage(store: Store): DownloadsStorage = LegacyDownloadsStorage(store)
}
