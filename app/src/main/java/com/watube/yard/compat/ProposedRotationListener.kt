package com.watube.yard.compat

import android.app.Activity
import android.os.Build
import androidx.annotation.RequiresApi
import java.util.function.IntConsumer

// region Fullscreen
/**
 * Tells how the device is held while the app keeps the screen in another orientation, without
 * reading any sensor: the system detects the rotation itself and only gives its result, one of
 * the `Surface.ROTATION_*` values. Before Android 13 nothing is reported.
 */
class ProposedRotationListener(
    private val activity: Activity,
    private val onRotation: (rotation: Int) -> Unit
) {
    private var consumer: IntConsumer? = null

    fun enable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) addListener()
    }

    fun disable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) removeListener()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun addListener() {
        if (consumer != null) return
        // a rotation already on its way when the listener is removed is dropped
        val newConsumer = IntConsumer { if (consumer != null) onRotation(it) }
        consumer = newConsumer
        activity.windowManager.addProposedRotationListener(activity.mainExecutor, newConsumer)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun removeListener() {
        consumer?.let { activity.windowManager.removeProposedRotationListener(it) }
        consumer = null
    }
}
// endregion
