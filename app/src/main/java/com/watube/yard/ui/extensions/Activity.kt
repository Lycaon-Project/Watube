package com.watube.yard.ui.extensions

import android.app.Activity
import android.view.Window
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type.InsetsType
import androidx.core.view.WindowInsetsControllerCompat
import com.watube.yard.ui.activities.AbstractPlayerHostActivity

// region Fullscreen
fun Window.toggleSystemBars(@InsetsType types: Int, showBars: Boolean) {
    WindowCompat.getInsetsController(this, decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showBars) {
            show(types)
        } else {
            hide(types)
        }
    }
}

/**
 * Over the fullscreen player a dialog is a window of its own, and the focused window decides on
 * the system bars. Showing the same bars as the player does, it changes no inset by opening or
 * closing: otherwise the player and the dialog are both laid out again in the middle of the
 * opening animation. To be called on the window of a dialog of [host] before it is shown.
 */
fun Window.keepFullscreenBars(host: Activity?) {
    (host as? AbstractPlayerHostActivity)?.runOnPlayerFragment {
        fullscreenInsets()?.let { insets ->
            listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())
                .forEach { toggleSystemBars(it, showBars = insets.isVisible(it)) }
        }
        true
    }
}
// endregion
