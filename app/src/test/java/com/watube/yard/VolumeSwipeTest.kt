package com.watube.yard

import com.watube.yard.helpers.VolumeSwipe
import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeSwipeTest {
    private var device = 5
    private var writes = 0
    private var refuseAbove = Int.MAX_VALUE

    private val swipe = VolumeSwipe(0..15, { device }) { step ->
        writes++
        if (step <= refuseAbove) device = step
    }

    @Test
    fun `shows the step of the device and not the position of the finger`() {
        assertEquals(33, swipe.move(0.01f))
        assertEquals(5, device)
        assertEquals(0, writes)
    }

    @Test
    fun `small moves add up to a step`() {
        repeat(4) { swipe.move(0.01f) }
        assertEquals(6, device)
        assertEquals(1, writes)
    }

    @Test
    fun `every step can be reached both ways`() {
        device = 0
        val up = (1..15).map { swipe.move(1 / 15f); device }
        val down = (1..15).map { swipe.move(-1 / 15f); device }
        assertEquals((1..15).toList(), up)
        assertEquals((14 downTo 0).toList(), down)
    }

    @Test
    fun `follows the volume buttons during the gesture`() {
        swipe.move(0.01f)
        device = 12
        assertEquals(80, swipe.move(0.01f))
        assertEquals(12, device)
    }

    @Test
    fun `stays on the volume in force when Android refuses the change`() {
        refuseAbove = 5
        assertEquals(33, swipe.move(0.5f))
        // The finger did not run away: going down answers at once
        assertEquals(27, swipe.move(-1 / 15f))
    }

    @Test
    fun `ends are zero and one hundred`() {
        assertEquals(100, swipe.move(2f))
        assertEquals(0, swipe.move(-2f))
    }

    @Test
    fun `a new gesture starts from the volume of the device`() {
        swipe.move(0.03f)
        swipe.reset()
        swipe.move(0.01f)
        assertEquals(5, device)
    }
}
