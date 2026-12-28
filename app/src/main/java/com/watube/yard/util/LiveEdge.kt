package com.watube.yard.util

import androidx.media3.common.Player
import androidx.media3.common.Timeline

// region Live Streams
/**
 * Where playback stands in a live stream. Its "duration" is only the part one can go back to,
 * which slides forward: what matters is the delay behind the live, not a progress.
 */
object LiveEdge {
    /** Playback drifts by a few segments around the live without having left it. */
    private const val TOLERANCE_MS = 15_000L

    /** The delay of [positionMs] behind [livePositionMs], 0 when it is the live. */
    fun delayMs(positionMs: Long, livePositionMs: Long): Long =
        (livePositionMs - positionMs).takeIf { it > TOLERANCE_MS } ?: 0
}

/** The delay of [positionMs] behind the live of the stream being played, 0 at the live. */
fun Player.liveDelayMs(positionMs: Long = currentPosition): Long {
    val timeline = currentTimeline
    if (timeline.isEmpty) return 0
    val live = timeline.getWindow(currentMediaItemIndex, Timeline.Window()).defaultPositionMs
    return LiveEdge.delayMs(positionMs, live)
}

/** Plays the live from now, wherever playback stands in the stream. */
fun Player.returnToLive() {
    seekToDefaultPosition()
    play()
}
// endregion
