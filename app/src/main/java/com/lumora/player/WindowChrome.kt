package com.lumora.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Unwraps ContextWrappers so a themed/wrapped context never crashes an `as Activity` cast. */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Sets the requested orientation only when it actually changes (avoids redundant relayouts). */
internal fun orientationChange(
    current: Int,
    requested: Int,
): Int? =
    requested.takeUnless { it == current }

fun Activity.setOrientationIfNeeded(mode: Int) {
    orientationChange(requestedOrientation, mode)?.let { requestedOrientation = it }
}

fun Activity.lockFullscreenOrientation() =
    setOrientationIfNeeded(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)

fun Activity.restorePortraitOrientation() =
    setOrientationIfNeeded(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)

/** Snapshot of the window state that immersive mode changes, so it can be restored exactly. */
class ImmersiveState(
    private val activity: Activity,
) {
    private val window = activity.window
    private val controller = WindowCompat.getInsetsController(window, window.decorView)
    private val previousBackground = window.decorView.background
    private val previousCutoutMode =
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode else null

    fun enter() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun exit() {
        controller.show(WindowInsetsCompat.Type.systemBars())
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(previousBackground)
        if (previousCutoutMode != null && Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = previousCutoutMode }
        }
    }
}
