package com.watube.yard.helpers

import kotlin.math.roundToInt

// region Player Gestures
/**
 * Turns the movement of a finger into volume steps of the device.
 *
 * The finger moves continuously while Android only knows a few steps (often 15): the position of
 * the finger is kept here, and what [move] returns is always the volume really in force.
 */
class VolumeSwipe(
    private val steps: IntRange,
    private val readStep: () -> Int,
    private val writeStep: (Int) -> Unit
) {
    private val range = (steps.last - steps.first).coerceAtLeast(1)
    private var position = 0f
    private var lastStep: Int? = null

    /** Forgets the finger: the next [move] starts from the volume of the device. */
    fun reset() {
        lastStep = null
    }

    /**
     * Moves the volume by [delta], a fraction of the whole range.
     *
     * @return the volume of the device after the move, from 0 to 100
     */
    fun move(delta: Float): Int {
        val current = readStep()
        // New gesture, or volume changed meanwhile by the buttons or another app
        if (current != lastStep) position = fractionOf(current)

        position = (position + delta).coerceIn(0f, 1f)
        val target = steps.first + (position * range).roundToInt()
        if (target != current) writeStep(target)

        val applied = if (target != current) readStep() else current
        if (applied != target) position = fractionOf(applied)
        lastStep = applied
        return (fractionOf(applied) * 100).roundToInt()
    }

    private fun fractionOf(step: Int) = (step - steps.first).toFloat() / range
}
// endregion
