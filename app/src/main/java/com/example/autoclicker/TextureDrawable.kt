package com.example.autoclicker

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** Decorative dark gradient with dot grid, subtle lines and a soft teal glow. */
class TextureDrawable(private val density: Float) : Drawable() {

    private val bgPaint = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, 2400f,
            intArrayOf(Color.rgb(20, 22, 30), Color.rgb(10, 11, 16), Color.rgb(14, 24, 20)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(24, 255, 255, 255)
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(14, 255, 255, 255)
        strokeWidth = 1f * density
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 520f * density,
            intArrayOf(Color.argb(58, 38, 166, 154), Color.argb(26, 102, 187, 106), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawRect(b, bgPaint)

        val dotStep = (28f * density).toInt().coerceAtLeast(8)
        var y = b.top + dotStep
        while (y < b.bottom) {
            var x = b.left + dotStep
            while (x < b.right) {
                canvas.drawCircle(x.toFloat(), y.toFloat(), 1.2f * density, dotPaint)
                x += dotStep
            }
            y += dotStep
        }

        val lineStep = (56f * density).toInt().coerceAtLeast(16)
        var ly = b.top + lineStep
        while (ly < b.bottom) {
            canvas.drawLine(b.left.toFloat(), ly.toFloat(), b.right.toFloat(), ly.toFloat(), linePaint)
            ly += lineStep
        }

        canvas.save()
        canvas.translate(b.width().toFloat() * 0.8f, b.height().toFloat() * 0.12f)
        canvas.drawCircle(0f, 0f, 520f * density, glowPaint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        // Always drawn fully opaque; kept for Drawable contract.
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        // Not needed.
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
