package com.watube.yard.helpers

import android.content.Context
import android.media.AudioManager
import android.util.Log
import androidx.core.content.getSystemService
import com.watube.yard.extensions.TAG

// region Player Gestures
/** The media volume of the device, in the steps Android itself counts in. */
class AudioHelper(context: Context) {
    private val audioManager = checkNotNull(context.getSystemService<AudioManager>())

    val volumeSteps = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)..
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    /**
     * Android may refuse a change (fixed volume, hearing protection, Do Not Disturb): read the
     * step again after setting it to know the one in force.
     */
    var volumeStep: Int
        get() = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        set(value) {
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
            } catch (e: SecurityException) {
                Log.w(TAG(), "Volume change refused by Do Not Disturb", e)
            }
        }
}
// endregion
