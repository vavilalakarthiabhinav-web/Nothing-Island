package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/** A moving row of bars that looks like a live call waveform. */
class WaveformView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#30D158")
        style = Paint.Style.FILL
    }

    private val phases = floatArrayOf(0.2f, 1.4f, 2.6f, 3.4f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bars = phases.size
        val gap = w * 0.16f
        val barW = (w - gap * (bars - 1)) / bars
        val radius = barW / 2f
        val time = System.currentTimeMillis() / 1000f

        for (i in 0 until bars) {
            val level = 0.25f + 0.75f * abs(sin(time * 2.6f + phases[i]))
            val barH = (h * level).coerceAtLeast(barW)
            val left = i * (barW + gap) + gap * 0.5f
            val top = (h - barH) / 2f
            canvas.drawRoundRect(left, top, left + barW, top + barH, radius, radius, paint)
        }
        postInvalidateOnAnimation()
    }
}
