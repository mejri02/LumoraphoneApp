package com.lumora.player

import android.app.Application
import android.content.Context
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import okio.Path.Companion.toOkioPath
import timber.log.Timber

@HiltAndroidApp
class LumoraApp : Application(), SingletonImageLoader.Factory {
    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        // Store.init only schedules startup here; DataStore, fallback reads, and migration continue
        // off the main thread. Anything that depends on Store waits for ready below.
        Store.init(this)
        CatalogCache.init(this)
        scheduleSubtitleCacheCleanup()
        startupScope.launch {
            Store.ready.filter { it }.first()
            TvLink.init()
        }
    }

    private fun scheduleSubtitleCacheCleanup() {
        val request = PeriodicWorkRequestBuilder<SubtitleCacheCleanupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "lumora_subtitle_cache_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    override fun newImageLoader(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .crossfade(true)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .components(
                ComponentRegistry.Builder()
                    .add(OkHttpNetworkFetcherFactory(callFactory = { Net.client }))
                    .build()
            )
            .build()
}
