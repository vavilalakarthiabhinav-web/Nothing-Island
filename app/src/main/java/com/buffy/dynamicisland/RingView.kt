package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.FrameLayout

/**
 * A round ring behind its children. It can spin (charging) or show a fixed
 * fraction (battery level).
 */
class RingView(context: Context) : FrameLayout(context) {

    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var spinning: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var ringColor: Int = Color.parseColor("#30D158")
        set(value) {
            field = value
            arcPaint.color = value
            invalidate()
        }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#24FFFFFF")
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#30D158")
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
    }

    private val rect = RectF()

    init {
        setWillNotDraw(false)
        clipToOutline = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = dp(2f)
        rect.set(pad, pad, width - pad, height - pad)
        if (rect.width() <= 0f || rect.height() <= 0f) return

        canvas.drawOval(rect, trackPaint)

        if (spinning) {
            val angle = (System.currentTimeMillis() % 1400L) / 1400f * 360f
            canvas.drawArc(rect, angle, 90f, false, arcPaint)
            canvas.drawArc(rect, angle + 180f, 40f, false, arcPaint)
            if (isShown) postInvalidateOnAnimation()
        } else {
            canvas.drawArc(rect, -90f, 360f * progress, false, arcPaint)
        }
    }

    private fun dp(value: Float) = value * resources.displayMetrics.density
}
