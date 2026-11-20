package com.lumora.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: AppVM by viewModels()

    /** Pause / close buttons inside the picture-in-picture window. */
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (!Store.ready.value) return
            val appVm = vmOrNull() ?: return
            when (i?.getStringExtra("cmd")) {
                "toggle" -> appVm.togglePlay()
                "close" -> appVm.closeDetail()
            }
        }
    }

    private fun vmOrNull(): AppVM? = if (Store.ready.value) vm else null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Timber.e(e, "Uncaught exception on thread %s", t.name)
            try {
                java.io.File(filesDir, "crash.log").writeText(
                    java.util.Date().toString() + " [" + t.name + "]\n" + e.stackTraceToString()
                )
            } catch (_: Throwable) {
            }
            prevHandler?.uncaughtException(t, e)
        }
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(PIP_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val storeReady by Store.ready.collectAsStateWithLifecycle()
            val appVm = if (storeReady) hiltViewModel<AppVM>() else null
            val accent = Color(appVm?.accentInt() ?: 0xFFE5173F.toInt())
            val spec = themeAt(appVm?.themeIdx ?: 0, accent)
            var splashDone by rememberSaveable { mutableStateOf(false) }
            // Status/navigation bar icons must follow the theme brightness, not the system setting.
            // During the dark splash every icon stays light, including while Store is loading.
            val view = LocalView.current
            SideEffect {
                val c = WindowCompat.getInsetsController(window, view)
                val splashVisible = !storeReady || !splashDone
                c.isAppearanceLightStatusBars = if (splashVisible) false else spec.isLight
                c.isAppearanceLightNavigationBars = if (splashVisible) false else spec.isLight
            }
            CompositionLocalProvider(
                LocalThemeSpec provides spec,
                LocalWallpaperDimming provides (appVm?.backgroundDimming ?: 40) / 100f
            ) {
                MaterialTheme(colorScheme = spec.scheme, shapes = spec.shapes, typography = LumoraTypography) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize()) {
                            appVm?.let { Root(it) }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = !storeReady || !splashDone,
                                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(380))
                            ) {
                                SplashScreen { splashDone = true }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(pipReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (Store.ready.value) TvLink.resume()
    }

    /** Android 13+ hides the "playing" notification unless allowed; ask once, the first time a video starts. */
    fun askNotificationPermissionOnce() {
        if (!Store.ready.value) return
        if (Build.VERSION.SDK_INT < 33 || Store.getBool("askedNotif", false)) return
        Store.putBool("askedNotif", true)
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4021)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Intent delivery can race Application/Store startup on a cold launch. There is currently
        // no intent-specific action to process, but do not touch the ViewModel before readiness.
        if (!Store.ready.value) return
        setIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters picture-in-picture on its own (see pipParams); older versions are handled here.
        val appVm = vmOrNull() ?: return
        if (appVm.playing != null && Build.VERSION.SDK_INT in 26..30) enterPip()
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT < 26) return
        val p = pipParams() ?: return
        try {
            enterPictureInPictureMode(p)
        } catch (_: Exception) {
        }
    }

    fun refreshPip() {
        if (Build.VERSION.SDK_INT < 26) return
        val p = pipParams() ?: return
        try {
            setPictureInPictureParams(p)
        } catch (_: Exception) {
        }
    }

    private fun pipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        val appVm = vmOrNull() ?: return null
        val playing = appVm.isPlaying
        val pauseIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val actions = listOf(
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, pauseIcon),
                if (playing) "Pause" else "Play", "Play or pause",
                PendingIntent.getBroadcast(
                    this, 1, Intent(PIP_ACTION).setPackage(packageName).putExtra("cmd", "toggle"),
                    PendingIntent.FLAG_IMMUTABLE
                )
            ),
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "Close", "Close",
                PendingIntent.getBroadcast(
                    this, 2, Intent(PIP_ACTION).setPackage(packageName).putExtra("cmd", "close"),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
        )
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setActions(actions)
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(appVm.playing != null)
        return b.build()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vmOrNull()?.pip = isInPictureInPictureMode
    }

    override fun onStop() {
        if (Store.ready.value) Store.flushBlocking()
        super.onStop()
    }

    companion object {
        const val PIP_ACTION = "com.lumora.player.PIP_CONTROL"
    }
}
