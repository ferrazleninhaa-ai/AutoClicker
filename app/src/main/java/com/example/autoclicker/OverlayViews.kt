package com.example.autoclicker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

object Neon {
    val BG = Color.parseColor("#070A12")
    val CARD = Color.parseColor("#111726")
    val CARD2 = Color.parseColor("#0B1020")
    val CYAN = Color.parseColor("#00E5FF")
    val MAGENTA = Color.parseColor("#FF2BD6")
    val GREEN = Color.parseColor("#39FF88")
    val RED = Color.parseColor("#FF4D6D")
    val AMBER = Color.parseColor("#FFC857")
    val TEXT = Color.parseColor("#E8F7FF")
    val MUTED = Color.parseColor("#8494B3")
    val STROKE = Color.argb(120, 0, 229, 255)

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun card(
        ctx: Context,
        fill: Int = CARD,
        stroke: Int = STROKE,
        radiusDp: Float = 16f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = ctx.resources.displayMetrics.density * radiusDp
        colors = intArrayOf(fill, CARD2)
        orientation = GradientDrawable.Orientation.TL_BR
        setStroke(dp(ctx, 1f), stroke)
    }

    fun pill(ctx: Context, fillTop: Int, fillBottom: Int, radiusDp: Float = 14f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.resources.displayMetrics.density * radiusDp
            colors = intArrayOf(fillTop, fillBottom)
            orientation = GradientDrawable.Orientation.TL_BR
            setStroke(dp(ctx, 1f), Color.argb(150, 255, 255, 255))
        }

    fun oval(ctx: Context, top: Int, bottom: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        colors = intArrayOf(top, bottom)
        orientation = GradientDrawable.Orientation.TL_BR
        setStroke(dp(ctx, 1f), Color.argb(130, 255, 255, 255))
    }
}

class TargetView(context: Context) : View(context) {
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(42, 0, 229, 255)
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(40, 255, 77, 109)
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Neon.RED
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 2f).toFloat()
    }
    private val cyanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 0, 229, 255)
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 1.5f).toFloat()
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 2f).toFloat()
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Neon.CYAN
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = width / 2f - Neon.dp(context, 5f)
        canvas.drawCircle(cx, cy, radius + Neon.dp(context, 5f), glowPaint)
        canvas.drawCircle(cx, cy, radius, fillPaint)
        canvas.drawCircle(cx, cy, radius, cyanPaint)
        canvas.drawCircle(cx, cy, radius * 0.86f, ringPaint)
        canvas.drawCircle(cx, cy, radius * 0.52f, cyanPaint)
        val gap = Neon.dp(context, 11f).toFloat()
        canvas.drawLine(cx - gap, cy, cx + gap, cy, crossPaint)
        canvas.drawLine(cx, cy - gap, cx, cy + gap, crossPaint)
        canvas.drawCircle(cx, cy, Neon.dp(context, 2.2f).toFloat(), dotPaint)
    }
}

class DrawCaptureView(context: Context) : View(context) {
    val strokes = mutableListOf<MutableList<Pt>>()
    private var current: MutableList<Pt>? = null
    var onChanged: (() -> Unit)? = null

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Neon.CYAN
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 4f).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 0, 229, 255)
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 9f).toFloat()
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.argb(125, 4, 6, 14))
        for (stroke in strokes) {
            if (stroke.size < 2) continue
            val p = Path()
            p.moveTo(stroke[0].x.toFloat(), stroke[0].y.toFloat())
            for (i in 1 until stroke.size) p.lineTo(stroke[i].x.toFloat(), stroke[i].y.toFloat())
            canvas.drawPath(p, glowPaint)
            canvas.drawPath(p, strokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                current = mutableListOf(Pt(event.x.toInt(), event.y.toInt()))
                strokes.add(current!!)
                onChanged?.invoke()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val list = current
                if (list != null) {
                    val last = list[list.size - 1]
                    val x = event.x.toInt()
                    val y = event.y.toInt()
                    if (hypot((x - last.x).toDouble(), (y - last.y).toDouble()) >= 4.0) {
                        list.add(Pt(x, y))
                        onChanged?.invoke()
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                current = null
                onChanged?.invoke()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun allPoints(): List<Pt> = strokes.flatten().take(1200)
}

class MacroCaptureView(context: Context) : View(context) {
    val strokes = mutableListOf<RecStroke>()
    private var current: MutableList<Pt>? = null
    private var downTime = 0L
    private var pendingDelay = 0L
    private var lastEndTime = -1L
    var onChanged: (() -> Unit)? = null

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Neon.MAGENTA
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 4f).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 255, 43, 214)
        style = Paint.Style.FILL
    }
    private val tapRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Neon.MAGENTA
        style = Paint.Style.STROKE
        strokeWidth = Neon.dp(context, 2f).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.argb(115, 8, 4, 16))
        for (s in strokes) {
            if (s.points.size == 1) {
                val p = s.points[0]
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), Neon.dp(context, 18f).toFloat(), tapPaint)
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), Neon.dp(context, 24f).toFloat(), tapRing)
            } else if (s.points.size > 1) {
                val path = Path()
                path.moveTo(s.points[0].x.toFloat(), s.points[0].y.toFloat())
                for (i in 1 until s.points.size) {
                    path.lineTo(s.points[i].x.toFloat(), s.points[i].y.toFloat())
                }
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val now = SystemClock.uptimeMillis()
                pendingDelay = if (lastEndTime < 0) 0L else (now - lastEndTime).coerceAtLeast(0L)
                downTime = now
                current = mutableListOf(Pt(event.x.toInt(), event.y.toInt()))
                onChanged?.invoke()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val list = current
                if (list != null) {
                    val last = list[list.size - 1]
                    val x = event.x.toInt()
                    val y = event.y.toInt()
                    if (hypot((x - last.x).toDouble(), (y - last.y).toDouble()) >= 5.0) {
                        list.add(Pt(x, y))
                        onChanged?.invoke()
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val list = current
                current = null
                if (list != null && list.isNotEmpty()) {
                    val now = SystemClock.uptimeMillis()
                    val duration = (now - downTime).coerceAtLeast(1L)
                    strokes.add(RecStroke(list.toList().take(1200), pendingDelay, duration))
                    lastEndTime = now
                    onChanged?.invoke()
                }
                invalidate()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
