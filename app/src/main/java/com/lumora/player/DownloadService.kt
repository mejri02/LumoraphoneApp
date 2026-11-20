package com.lumora.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint

/**
 * Keeps the process alive while files are downloading, so a download is not killed a minute after
 * the screen locks or the app is minimized. It owns no download: AppVM still does the work.
 */
@AndroidEntryPoint
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val count = intent?.getIntExtra(EXTRA_COUNT, 1) ?: 1
        try {
            val n = buildNotification(count)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIF_ID, n)
        } catch (_: Exception) {
            shown = -1
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        shown = -1
        super.onDestroy()
    }

    private fun buildNotification(count: Int): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (count == 1) "Downloading 1 file" else "Downloading $count files")
            .setContentText("Lumora")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 4022
        private const val EXTRA_COUNT = "count"
        private var shown = -1

        /** Call regularly with the number of running downloads; starts/updates/stops the service as needed. */
        fun sync(ctx: Context, active: Int) {
            if (active == shown) return
            try {
                if (active > 0) {
                    ContextCompat.startForegroundService(
                        ctx, Intent(ctx, DownloadService::class.java).putExtra(EXTRA_COUNT, active)
                    )
                } else if (shown > 0) {
                    ctx.stopService(Intent(ctx, DownloadService::class.java))
                }
                shown = active
            } catch (_: Exception) {
                // Retry on the next sync instead of believing a notification service was started.
                shown = -1
            }
        }
    }
}
