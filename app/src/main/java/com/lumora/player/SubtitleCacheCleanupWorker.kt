package com.lumora.player

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Removes only subtitle files created by PlayerScreen in the app cache.
 * Cache files are temporary; user-imported subtitles are copied here and can be
 * selected again from their original location when needed.
 */
class SubtitleCacheCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        val cache = applicationContext.cacheDir
        val staleSubtitles = cache.listFiles { file ->
            file.isFile &&
                file.name.startsWith("subtitle_") &&
                (file.extension.equals("srt", true) || file.extension.equals("vtt", true)) &&
                file.lastModified() < cutoff
        } ?: return Result.success()

        staleSubtitles.forEach { file ->
            if (isStopped) return Result.success()
            runCatching { file.delete() }
        }
        return Result.success()
    }
}
