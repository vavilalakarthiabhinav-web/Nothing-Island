package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/** Three small bars that bounce while music plays. */
class EqualizerView(context: Context) : View(context) {

    var active: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#30D158")
        style = Paint.Style.FILL
    }

    private val phases = floatArrayOf(0f, 1.9f, 3.7f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bars = 3
        val gap = w * 0.22f
        val barW = (w - gap * (bars - 1)) / bars
        val radius = barW / 2f
        val time = System.currentTimeMillis() / 1000f

        for (i in 0 until bars) {
            val level = if (active) {
                0.35f + 0.65f * abs(sin(time * 3.1f + phases[i]))
            } else {
                0.3f + 0.15f * i
            }
            val barH = (h * level).coerceAtLeast(barW)
            val left = i * (barW + gap)
            val top = (h - barH) / 2f
            val bottom = top + barH
            canvas.drawRoundRect(left, top, left + barW, bottom, radius, radius, paint)
        }

        if (active) postInvalidateOnAnimation()
    }
}
