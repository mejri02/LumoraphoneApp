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
 * Keeps the process alive while a video is playing, so audio and live streams do not get cut a few
 * minutes after the screen locks or the app is minimized. It owns no player: AppVM still does.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Lumora" }
        // startForeground must always run after startForegroundService(), even when stopping.
        try {
            val n = buildNotification(title)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIF_ID, n)
        } catch (_: Exception) {
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId) // a newer start (channel switch) keeps the service alive
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun buildNotification(title: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText("Playing in Lumora")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        // Media-style notification with play/pause controls when a session exists.
        session?.let {
            try {
                builder.setStyle(androidx.media3.session.MediaStyleNotificationHelper.MediaStyle(it))
            } catch (_: Exception) {
            }
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIF_ID = 4021
        private const val EXTRA_TITLE = "title"
        private const val ACTION_STOP = "com.lumora.player.STOP_PLAYBACK"
        private var running = false

        /** Set by AppVM while a video plays so the notification can show media controls. */
        @Volatile
        var session: androidx.media3.session.MediaSession? = null

        fun start(ctx: Context, title: String) {
            try {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, PlaybackService::class.java).putExtra(EXTRA_TITLE, title)
                )
                running = true
            } catch (_: Exception) {
                running = false
            }
        }

        fun stop(ctx: Context) {
            if (!running) return
            running = false
            try {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, PlaybackService::class.java).setAction(ACTION_STOP)
                )
            } catch (_: Exception) {
            }
        }
    }
}
