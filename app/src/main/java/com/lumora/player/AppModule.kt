package com.lumora.player

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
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
    fun provideCatalogStorage(cache: CatalogCache): CatalogStorage = LegacyCatalogStorage(cache)

    @Provides
    @Singleton
    fun provideLibraryStorage(store: Store): LibraryStorage = LegacyLibraryStorage(store)

    @Provides
    @Singleton
    fun provideDownloadsStorage(store: Store): DownloadsStorage = LegacyDownloadsStorage(store)
}
