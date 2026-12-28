package com.watube.yard.ui.base

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.watube.yard.helpers.ScreenPrivacy
import com.watube.yard.ui.extensions.keepFullscreenBars

// region Privacy
/**
 * The app's dialog builder: a [MaterialAlertDialogBuilder] whose dialogs follow the "Block
 * screenshots" setting, whether they are shown directly or hosted by a dialog fragment
 * (show() goes through create()), and leave the system bars as the fullscreen player has them.
 */
class SecureAlertDialogBuilder(context: Context) : MaterialAlertDialogBuilder(context) {
    private val host = context as? Activity

    override fun create(): AlertDialog = super.create().also { dialog ->
        dialog.window?.let {
            ScreenPrivacy.applyTo(it)
            it.keepFullscreenBars(host)
        }
    }
}
// endregion
