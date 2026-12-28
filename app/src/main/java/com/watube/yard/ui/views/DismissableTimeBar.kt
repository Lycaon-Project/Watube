package com.watube.yard.ui.views

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.TimeBar
import androidx.media3.ui.TimeBar.OnScrubListener
import com.watube.yard.R
import com.watube.yard.extensions.dpToPx
import com.watube.yard.helpers.ThemeHelper
import com.watube.yard.util.liveDelayMs
import kotlin.math.abs

// region Video Player
@UnstableApi
open class DismissableTimeBar(
    context: Context,
    attributeSet: AttributeSet? = null
): DefaultTimeBar(context, attributeSet) {
    var exoPlayer: Player? = null

    /**
     * A live stream has no progress: the bar is full, in the live color, as long as playback
     * follows the live, and only shows a place in the stream once the user went back.
     */
    var isLive = false
        set(value) {
            if (field == value) return
            field = value
            val color = if (value) {
                context.getColor(R.color.watube_live)
            } else {
                ThemeHelper.getThemeColor(context, androidx.appcompat.R.attr.colorPrimary)
            }
            setPlayedColor(color)
            setScrubberColor(color)
        }
    private var shownDurationMs = 0L

    private val listeners = mutableListOf<OnScrubListener>()

    // Drag-only seeking state
    private var initialX: Float = 0f
    private var initialY: Float = 0f
    private var shouldPlayerSeek: Boolean = true
    private var waitingForDrag: Boolean = false
    private var dragStarted: Boolean = false
    private val touchSlopPx: Int = ViewConfiguration.get(context).scaledTouchSlop

    init {
        super.addListener(object : OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, position: Long) {
                listeners.forEach { it.onScrubStart(timeBar, position) }
            }

            override fun onScrubMove(timeBar: TimeBar, position: Long) {
                listeners.forEach { it.onScrubMove(timeBar, position) }
            }

            override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                listeners.forEach { it.onScrubStop(timeBar, position, canceled) }

                if (canceled) return
                if (!shouldPlayerSeek) return
                exoPlayer?.let {
                    it.seekTo(position)
                    // dropped at the end of the bar: the live itself, not its last second
                    if (isLive && it.liveDelayMs(position) == 0L) it.seekToDefaultPosition()
                }
            }
        })
    }

    override fun setDuration(duration: Long) {
        // a live one cannot go back in has no duration, and the bar would stay empty
        shownDurationMs = if (isLive && duration <= 0) 1 else duration
        super.setDuration(shownDurationMs)
    }

    override fun setPosition(position: Long) {
        val followsLive = isLive && exoPlayer?.liveDelayMs() == 0L
        super.setPosition(if (followsLive) shownDurationMs else position)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialX = event.x
                initialY = event.y
                waitingForDrag = true
                dragStarted = false
                // Consume without forwarding to prevent tap-to-seek or thumb jump
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (waitingForDrag) {
                    // make sure that the user dragged at least touchSlopPx pixels
                    // which is the minimum amount to trigger a drag event
                    val dx = abs(event.x - initialX)
                    val dy = abs(event.y - initialY)
                    if (dx > touchSlopPx || dy > touchSlopPx) {
                        // Begin scrubbing now by synthesizing a DOWN at the current progress X
                        val fakeDown = MotionEvent.obtain(event).apply {
                            action = MotionEvent.ACTION_DOWN
                            setLocation(event.x, event.y)
                        }
                        super.onTouchEvent(fakeDown)
                        fakeDown.recycle()

                        waitingForDrag = false
                        dragStarted = true
                    } else {
                        // Still not considered a drag; consume
                        return true
                    }
                }

                // Forward MOVE only after we've started dragging, with relative X
                if (dragStarted) {
                    return super.onTouchEvent(event)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // If we started a drag, forward the terminal event to finish scrubbing
                if (dragStarted) {
                    waitingForDrag = false
                    dragStarted = false
                    shouldPlayerSeek =
                        event.y > TOUCH_SEEK_LIMIT_ABOVE.dpToPx() &&
                                event.y < TOUCH_SEEK_LIMIT_BELOW.dpToPx()

                    return super.onTouchEvent(event)
                }

                // It's a tap without drag: do nothing (prevent seek and thumb jump)
                waitingForDrag = false
                dragStarted = false
                // Optionally report click for accessibility without side effects
                performClick()
                return true
            }
        }

        return super.onTouchEvent(event)
    }

    /**
     * DO NOT CALL THIS METHOD DIRECTLY. Use [addSeekBarListener] instead!
     */
    @Deprecated("Use addSeekBarListener instead")
    override fun addListener(listener: OnScrubListener) {
        // do nothing, see below on how listeners should be set
    }

    /**
     * DO NOT CALL THIS METHOD DIRECTLY. Use [removeSeekBarListener] instead!
     */
    @Deprecated("Use removeSeekBarListener instead")
    override fun removeListener(listener: OnScrubListener) {
        // do nothing
    }

    /**
     * Wrapper to circumvent adding the listener created by [PlayerControlView]
     */
    fun addSeekBarListener(listener: OnScrubListener) {
        listeners.add(listener)
    }

    /**
     * Wrapper to circumvent removing the listener created by [PlayerControlView]
     */
    fun removeSeekBarListener(listener: OnScrubListener) {
        listeners.remove(listener)
    }

    fun setPlayer(player: Player) {
        this.exoPlayer = player
    }

    companion object {
        private const val TOUCH_SEEK_LIMIT_ABOVE = -70f
        private const val TOUCH_SEEK_LIMIT_BELOW = 200f
    }
}
// endregion
