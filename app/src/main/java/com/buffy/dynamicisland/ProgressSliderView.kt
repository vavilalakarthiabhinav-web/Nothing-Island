package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/**
 * A thin iOS-style scrubber: a grey track, a white progress line and a round
 * white thumb. Dragging moves the thumb and reports the new position.
 */
class ProgressSliderView(context: Context) : View(context) {

    var fraction: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var onChanged: ((Float) -> Unit)? = null
    var onFinished: ((Float) -> Unit)? = null

    var dragging = false
        private set

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3A3A3C")
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val active = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val thumbR = dp(6f)
        track.strokeWidth = dp(3f)
        active.strokeWidth = dp(3f)

        val cy = height / 2f
        val left = thumbR
        val right = width - thumbR
        if (right <= left) return

        canvas.drawLine(left, cy, right, cy, track)
        val x = left + (right - left) * fraction
        if (x > left) canvas.drawLine(left, cy, x, cy, active)
        canvas.drawCircle(x, cy, thumbR, thumb)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                update(event.x, false)
                performClick()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                update(event.x, false)
                return true
            }
            MotionEvent.ACTION_UP -> {
                update(event.x, true)
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun update(x: Float, finish: Boolean) {
        val thumbR = dp(6f)
        val left = thumbR
        val right = width - thumbR
        if (right <= left) return
        fraction = (x - left) / (right - left)
        onChanged?.invoke(fraction)
        if (finish) onFinished?.invoke(fraction)
    }
}
