package com.watube.yard.util

import android.graphics.Bitmap
import androidx.core.graphics.scale
import kotlin.math.abs

// region Video Player
/**
 * A picture of the video made ready for its reflection on the player page
 * ([com.watube.yard.ui.views.PlayerAmbience]): tiny, blurred, its colours a little richer and its
 * lights held down, so that a white scene never washes the texts of the page out.
 *
 * Small enough (2 304 pixels) to be worked out on the CPU in about a millisecond.
 */
object ReflectedFrame {
    const val WIDTH = 64
    const val HEIGHT = 36

    private const val RADIUS = 3
    private const val PASSES = 3
    private const val SATURATION = 1.3f

    /** Brightest grey of a reflection. */
    private const val MAX_LIGHT = 150f

    /** Smallest change worth a redraw: the glass over the reflection lets a tenth of it through. */
    private const val VISIBLE = 4

    /** The pixels of [picture], its middle cropped to 16:9, ready to be reflected. */
    fun of(picture: Bitmap): IntArray {
        val pixels = IntArray(WIDTH * HEIGHT)
        val height = minOf(picture.height, picture.width * HEIGHT / WIDTH).coerceAtLeast(1)
        Bitmap.createBitmap(picture, 0, (picture.height - height) / 2, picture.width, height)
            .scale(WIDTH, HEIGHT)
            .getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        return of(pixels)
    }

    fun of(pixels: IntArray): IntArray = blur(pixels).also { frame ->
        for (i in frame.indices) frame[i] = tone(frame[i])
    }

    /** [from] brought closer to [to] by [share]; null once no pixel would visibly change. */
    fun step(from: IntArray, to: IntArray, share: Float): IntArray? {
        var moved = false
        val next = IntArray(from.size) { i ->
            fun channel(shift: Int): Int {
                val start = from[i] shr shift and 0xFF
                val delta = (((to[i] shr shift and 0xFF) - start) * share).toInt()
                if (abs(delta) >= VISIBLE) moved = true
                return start + delta
            }
            rgb(channel(16), channel(8), channel(0))
        }
        return next.takeIf { moved }
    }

    private fun tone(color: Int): Int {
        val red = color shr 16 and 0xFF
        val green = color shr 8 and 0xFF
        val blue = color and 0xFF
        val grey = 0.213f * red + 0.715f * green + 0.072f * blue
        val dim = if (grey > MAX_LIGHT) MAX_LIGHT / grey else 1f
        fun rich(value: Int) = ((grey + (value - grey) * SATURATION) * dim).toInt().coerceIn(0, 255)
        return rgb(rich(red), rich(green), rich(blue))
    }

    /** Three box blurs in a row, close to a Gaussian one; the edges repeat their last pixel. */
    private fun blur(pixels: IntArray): IntArray = (1..PASSES).fold(pixels) { image, _ ->
        val rows = blurLines(image, lines = HEIGHT, length = WIDTH, lineStep = WIDTH, step = 1)
        blurLines(rows, lines = WIDTH, length = HEIGHT, lineStep = 1, step = WIDTH)
    }

    private fun blurLines(source: IntArray, lines: Int, length: Int, lineStep: Int, step: Int): IntArray {
        val result = IntArray(source.size)
        val window = 2 * RADIUS + 1
        for (line in 0 until lines) {
            val start = line * lineStep
            for (i in 0 until length) {
                var red = 0
                var green = 0
                var blue = 0
                for (offset in -RADIUS..RADIUS) {
                    val color = source[start + (i + offset).coerceIn(0, length - 1) * step]
                    red += color shr 16 and 0xFF
                    green += color shr 8 and 0xFF
                    blue += color and 0xFF
                }
                result[start + i * step] = rgb(red / window, green / window, blue / window)
            }
        }
        return result
    }

    private fun rgb(red: Int, green: Int, blue: Int) = 0xFF shl 24 or (red shl 16) or (green shl 8) or blue
}
// endregion
