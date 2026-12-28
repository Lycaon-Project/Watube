package com.watube.yard.ui.views

import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isGone
import androidx.core.view.isVisible
import com.watube.yard.R
import com.watube.yard.helpers.AudioHelper
import com.watube.yard.helpers.VolumeSwipe

// region Player Gestures
/** The volume indicator of a player, shown while a finger swipes. */
class VolumeControl(
    audioHelper: AudioHelper,
    private val container: View,
    private val bar: ProgressBar,
    private val icon: ImageView,
    private val label: TextView
) {
    private val swipe = VolumeSwipe(
        audioHelper.volumeSteps,
        { audioHelper.volumeStep },
        { audioHelper.volumeStep = it }
    )

    /** Moves the volume by [delta], a fraction of the whole range, and shows the result. */
    fun move(delta: Float) {
        val percent = swipe.move(delta)
        bar.progress = percent * bar.max / 100
        label.text = percent.toString()
        icon.setImageResource(if (percent == 0) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
        container.isVisible = true
    }

    fun hide() {
        container.isGone = true
        swipe.reset()
    }
}
// endregion
