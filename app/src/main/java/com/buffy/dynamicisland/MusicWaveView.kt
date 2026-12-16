package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/**
 * Six thin Spotify-green bars. They move with independent waves while music
 * plays and slowly shrink to flat dots when it pauses.
 */
class MusicWaveView(context: Context) : View(context) {

    var playing: Boolean = true
        set(value) {
            field = value
            if (value) postInvalidateOnAnimation()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1DB954")
        style = Paint.Style.FILL
    }

    private val phases = floatArrayOf(0.0f, 1.1f, 2.3f, 3.4f, 4.2f, 5.3f)
    private val speeds = floatArrayOf(3.4f, 2.8f, 4.1f, 3.0f, 3.8f, 2.6f)

    private var level = 1f
    private var lastFrame = System.currentTimeMillis()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val dt = ((now - lastFrame).coerceIn(0L, 64L)) / 1000f
        lastFrame = now

        // Move the level smoothly to the target.
        val target = if (playing) 1f else 0.08f
        val step = 6f * dt
        level = if (level < target) (level + step).coerceAtMost(target)
        else (level - step).coerceAtLeast(target)

        val bars = phases.size
        val barW = dp(2.2f)
        val gap = dp(2.6f)
        val total = bars * barW + (bars - 1) * gap
        val startX = (w - total) / 2f
        val time = now / 1000f

        for (i in 0 until bars) {
            val wave = 0.5f + 0.5f * sin(time * speeds[i] + phases[i])
            val mix = (0.62f * abs(sin(time * 1.3f + phases[i])) + 0.38f * wave)
            val barH = (barW + (h - barW) * mix * level).coerceIn(barW, h)
            val left = startX + i * (barW + gap)
            val top = (h - barH) / 2f
            canvas.drawRoundRect(left, top, left + barW, top + barH, barW / 2f, barW / 2f, paint)
        }

        postInvalidateOnAnimation()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
