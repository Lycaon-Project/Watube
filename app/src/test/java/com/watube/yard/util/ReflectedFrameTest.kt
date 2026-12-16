package com.watube.yard.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// region Video Player
class ReflectedFrameTest {
    private val size = ReflectedFrame.WIDTH * ReflectedFrame.HEIGHT

    private fun plain(color: Long) = IntArray(size) { color.toInt() }

    private fun green(color: Int) = color shr 8 and 0xFF

    @Test
    fun `a dark grey picture is reflected as it is`() {
        assertTrue(ReflectedFrame.of(plain(0xFF404040)).all { green(it) in 0x3F..0x40 })
    }

    @Test
    fun `a white picture is held down`() {
        assertTrue(ReflectedFrame.of(plain(0xFFFFFFFF)).all { green(it) in 148..150 })
    }

    @Test
    fun `each side of the picture keeps its own colour`() {
        val half = IntArray(size) {
            if (it % ReflectedFrame.WIDTH < ReflectedFrame.WIDTH / 2) 0xFF800000.toInt() else 0xFF000080.toInt()
        }
        val row = ReflectedFrame.of(half).take(ReflectedFrame.WIDTH)
        assertTrue(row.first() shr 16 and 0xFF > 0x70 && row.first() and 0xFF == 0)
        assertTrue(row.last() and 0xFF > 0x70 && row.last() shr 16 and 0xFF == 0)
    }

    @Test
    fun `the light moves by steps, then rests`() {
        var shown = plain(0xFF000000)
        val target = plain(0xFF646464)
        assertEquals(20, green(ReflectedFrame.step(shown, target, 0.2f)!![0]))
        repeat(60) { shown = ReflectedFrame.step(shown, target, 0.2f) ?: shown }
        assertNull(ReflectedFrame.step(shown, target, 0.2f))
        assertTrue(green(shown[0]) in 80..100)
        assertNotNull(ReflectedFrame.step(shown, plain(0xFF000000), 0.2f))
    }
}
// endregion
