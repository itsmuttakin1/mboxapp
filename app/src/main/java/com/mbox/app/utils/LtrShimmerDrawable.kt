package com.mbox.app.utils

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator

/**
 * Left-to-right animated skeleton shimmer placeholder drawable.
 */
class LtrShimmerDrawable : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderMatrix = Matrix()
    private var translateX = 0f

    private val animator = ValueAnimator.ofFloat(-1f, 2f).apply {
        duration = 1200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            val w = bounds.width().coerceAtLeast(1)
            translateX = (anim.animatedValue as Float) * w
            invalidateSelf()
        }
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        val w = bounds.width().coerceAtLeast(1).toFloat()
        paint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(
                Color.parseColor("#111936"),
                Color.parseColor("#1E2C54"),
                Color.parseColor("#111936")
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        if (!animator.isStarted) animator.start()
    }

    override fun draw(canvas: Canvas) {
        val shader = paint.shader ?: return
        shaderMatrix.setTranslate(translateX, 0f)
        shader.setLocalMatrix(shaderMatrix)
        canvas.drawRect(bounds, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
