package com.watube.yard.ui.views

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.annotation.ColorInt
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.content.getSystemService
import androidx.core.graphics.withClip
import com.watube.yard.R
import com.watube.yard.ui.extensions.preferDefaultFrameRate
import com.watube.yard.ui.extensions.preferLowFrameRate
import com.watube.yard.util.ReflectedFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

// region Video Player
/**
 * Ground of the whole player page, status bar included: a pane of dark glass in which the video
 * is reflected, above and under itself, fading with the distance. The reflection follows the
 * picture as it plays ([follow]), slowly, like the lights behind a television.
 *
 * The glass is the mini player's (its light, [SheetGloss.light]), as dark as the theme asks: the
 * black theme keeps the least light of all and ends in pure black, its pixels off ([Tone]).
 *
 * It is the background of [player]. While the player collapses, the zone above and behind the
 * video fades out at once, to uncover the screen under it, and the [panels] (the details under
 * the video, the list beside it) keep their ground until they are gone. Docked, it draws nothing.
 */
class PlayerAmbience(
    private val player: MotionLayout,
    private val video: View,
    private val panels: List<View>,
    @param:ColorInt private val page: Int,
    night: Boolean
) : Drawable() {
    /**
     * The glass in each theme: share of the page tone over the reflection, [near] the video and
     * [far] from it, and strength of the mini player's [light]. The secondary texts stay at
     * 4.5:1 or more whatever the video shows.
     */
    private enum class Tone(val near: Float, val far: Float, val light: Float) {
        DAY(near = 0.90f, far = 0.95f, light = 1f),
        NIGHT(near = 0.90f, far = 1f, light = 0.12f),
        BLACK(near = 0.92f, far = 1f, light = 0.08f)
    }

    private val tone = when {
        page == Color.BLACK -> Tone.BLACK
        night -> Tone.NIGHT
        else -> Tone.DAY
    }

    /** The page tone, at night far darker than the rest of the app: the glass of a dark room. */
    @ColorInt
    private val glass = if (night) ColorUtils.blendARGB(page, Color.BLACK, NIGHT_DEPTH) else page

    private val sheenHeight = player.resources.getDimension(R.dimen.watube_sheet_gloss_height)
    private val plain = Paint().apply { color = page }
    private val reflection = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veil = Paint()
    private val sheen = Paint().apply { alpha = (tone.light * OPAQUE).toInt() }
    private val matrix = Matrix()

    /** Where the video sits in the open page: the reflection does not move while it collapses. */
    private val place = Rect()

    private var target: IntArray? = null
    private var shown: IntArray? = null

    /** Drawn in turn: one is never written while the last frame still uses it. */
    private val bitmaps by lazy { Array(2) { createBitmap(ReflectedFrame.WIDTH, ReflectedFrame.HEIGHT) } }
    private var shader: BitmapShader? = null
    private var turn = 0

    /** The glass of the last sheet opened over the page: it moves with the page's. */
    private var sheet: Drawable? = null

    /** Reflects a still [picture], until the video shows its own. */
    fun reflect(picture: Bitmap) {
        target = ReflectedFrame.of(picture)
    }

    /**
     * Keeps the reflection up with the video: a tiny copy of [playing] (the surface, while its
     * picture moves) every half second, reached in small steps. Each step
     * redraws the page, hence their small number; a still picture costs nothing.
     *
     * Battery: a picture that stopped changing, or the battery saver, spaces the copies out, and
     * the steps leave a 90 / 120 Hz display at a low rate ([onPageMoved] gives it back).
     */
    suspend fun follow(playing: () -> SurfaceView?) {
        val copy = createBitmap(ReflectedFrame.WIDTH, ReflectedFrame.HEIGHT)
        val pixels = IntArray(ReflectedFrame.WIDTH * ReflectedFrame.HEIGHT)
        val power = player.context.getSystemService<PowerManager>()
        while (true) {
            if (player.progress == 0f && player.isShown) {
                val surface = playing()
                if (surface != null && surface.copyTo(copy)) {
                    target = withContext(Dispatchers.Default) {
                        copy.getPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
                        ReflectedFrame.of(pixels)
                    }
                }
                player.preferLowFrameRate()
                var moved = false
                repeat(STEPS_PER_COPY) {
                    if (step()) moved = true
                    delay(STEP_MS)
                }
                if (!moved || power?.isPowerSaveMode == true) delay(REST_MS)
            } else {
                delay(STEP_MS * STEPS_PER_COPY)
            }
        }
    }

    /** The page starts to collapse or to open: it moves at the full rate of the display. */
    fun onPageMoved() {
        player.preferDefaultFrameRate()
        invalidateSelf()
    }

    /** Whether the reflection visibly changed. */
    private fun step(): Boolean {
        val to = target ?: return false
        val from = shown ?: IntArray(to.size) { glass }
        val next = ReflectedFrame.step(from, to, STEP_SHARE) ?: return false
        shown = next
        turn = 1 - turn
        val bitmap = bitmaps[turn]
        bitmap.setPixels(next, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        shader = BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        invalidateSelf()
        sheet?.invalidateSelf()
        return true
    }

    private suspend fun SurfaceView.copyTo(bitmap: Bitmap): Boolean {
        if (width <= 0 || height <= 0 || !holder.surface.isValid) return false
        return suspendCancellableCoroutine { continuation ->
            PixelCopy.request(this, bitmap, { continuation.resume(it == PixelCopy.SUCCESS) }, mainHandler)
        }
    }

    override fun draw(canvas: Canvas) {
        val progress = player.progress
        if (progress >= 1f) return
        if (progress == 0f) settle()

        val covered = 1f - (progress * UNCOVER_SPEED).coerceAtMost(1f)
        if (covered > 0f) {
            val layer = if (covered < 1f) {
                canvas.saveLayerAlpha(0f, 0f, bounds.width().toFloat(), video.bottom.toFloat(), (covered * OPAQUE).toInt())
            } else {
                canvas.save()
            }
            canvas.clipRect(0, 0, bounds.width(), video.bottom)
            drawGround(canvas)
            canvas.restoreToCount(layer)
        }
        panels.forEach { canvas.withClip(it.left, it.top, it.right, it.bottom) { drawGround(this) } }
    }

    /** Takes the place of the video in the open page, and lays the light out around it. */
    private fun settle() {
        if (place.left == video.left && place.top == video.top &&
            place.right == video.right && place.bottom == video.bottom
        ) {
            return
        }
        place.set(video.left, video.top, video.right, video.bottom)
        val start = place.bottom.toFloat()
        veil.shader = veilFrom(start, bounds.bottom.toFloat())
        sheen.shader = SheetGloss.light(start, start + sheenHeight)
    }

    private fun veilFrom(start: Float, end: Float) = LinearGradient(
        0f, start, 0f, maxOf(end, start + 1f),
        withAlpha(tone.near), withAlpha(tone.far), Shader.TileMode.CLAMP
    )

    private fun withAlpha(share: Float) = ColorUtils.setAlphaComponent(glass, (share * OPAQUE).toInt())

    private fun drawGround(canvas: Canvas) {
        canvas.drawRect(bounds, plain)
        if (shader == null || place.isEmpty) return

        // above its lower edge the video is mirrored as it is, under it drawn out on the page
        canvas.withClip(0, 0, bounds.width(), place.bottom) {
            drawReflection(this, bounds, place, 1f)
            drawRect(bounds, veil)
        }
        canvas.withClip(0, place.bottom, bounds.width(), bounds.height()) {
            drawReflection(this, bounds, place, STRETCH)
            drawRect(bounds, veil)
            drawRect(bounds, sheen)
        }
    }

    /**
     * Fills [area] with the picture laid on the lower edge of [seat], as wide as it and [stretch]
     * times as high; the shader mirrors it all around.
     */
    private fun drawReflection(canvas: Canvas, area: Rect, seat: Rect, stretch: Float) {
        val picture = shader ?: return
        val scaleY = seat.height() * stretch / ReflectedFrame.HEIGHT
        matrix.setScale(seat.width() / ReflectedFrame.WIDTH.toFloat(), scaleY)
        matrix.postTranslate(seat.left.toFloat(), seat.bottom - ReflectedFrame.HEIGHT * scaleY)
        picture.setLocalMatrix(matrix)
        reflection.shader = picture
        canvas.drawRect(area, reflection)
    }

    /** The same living glass for a sheet opened over the page; null while the page is not open. */
    fun sheetPane(): Drawable? =
        if (player.progress == 0f) SheetPane().also { sheet = it } else null

    /** The sheet stands under the video as the page does: the reflection starts at its top. */
    private inner class SheetPane : Drawable() {
        private val veil = Paint()
        private val sheen = Paint(this@PlayerAmbience.sheen)
        private val seat = Rect()

        override fun onBoundsChange(bounds: Rect) {
            val top = bounds.top.toFloat()
            val height = bounds.width() * ReflectedFrame.HEIGHT / ReflectedFrame.WIDTH
            seat.set(bounds.left, bounds.top - height, bounds.right, bounds.top)
            veil.shader = veilFrom(top, bounds.bottom.toFloat())
            sheen.shader = SheetGloss.light(top, top + sheenHeight)
        }

        override fun draw(canvas: Canvas) {
            canvas.drawRect(bounds, plain)
            if (shader == null) return
            drawReflection(canvas, bounds, seat, STRETCH)
            canvas.drawRect(bounds, veil)
            canvas.drawRect(bounds, sheen)
        }

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val NIGHT_DEPTH = 0.6f
        val mainHandler = Handler(Looper.getMainLooper())

        /** The reflection under the video is drawn out, as on a floor seen from the side. */
        const val STRETCH = 1.6f

        const val STEP_MS = 250L
        const val STEPS_PER_COPY = 2
        const val STEP_SHARE = 0.4f

        /** Added between two copies while nothing changes. */
        const val REST_MS = 500L
        const val OPAQUE = 255

        /** The zone above the video is uncovered over the first quarter of the collapse. */
        const val UNCOVER_SPEED = 4f
    }
}
// endregion
