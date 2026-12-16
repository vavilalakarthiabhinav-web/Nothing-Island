package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.sin

/**
 * Two earbuds. With [dotMatrix] on, it draws the same shape as a grid of
 * dots, like the Nothing / CMF monochrome look.
 */
class EarbudsView(context: Context) : View(context) {

    var dotMatrix: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pulse = 0.82f + 0.18f * sin(System.currentTimeMillis() / 420f)
        val stemW = w * 0.26f
        val budR = w * 0.17f
        val cx1 = w * 0.32f
        val cx2 = w * 0.68f

        if (dotMatrix) {
            val step = w / 12f
            val dot = step * 0.30f
            var y = step / 2f
            while (y < h) {
                var x = step / 2f
                while (x < w) {
                    val inLeft = inBud(x, y, cx1, h, budR, stemW)
                    val inRight = inBud(x, y, cx2, h, budR, stemW)
                    if (inLeft || inRight) {
                        paint.alpha = if ((x + y) % (step * 2f) < step) 210 else 130
                        canvas.drawCircle(x, y, dot * pulse, paint)
                    }
                    x += step
                }
                y += step
            }
        } else {
            paint.alpha = (255 * pulse).toInt().coerceIn(0, 255)
            drawBud(canvas, cx1, h, budR, stemW)
            drawBud(canvas, cx2, h, budR, stemW)
        }
        postInvalidateOnAnimation()
    }

    private fun inBud(x: Float, y: Float, cx: Float, h: Float, budR: Float, stemW: Float): Boolean {
        val headCy = h * 0.30f
        val head = (x - cx) * (x - cx) + (y - headCy) * (y - headCy) <= budR * budR
        val stem = kotlin.math.abs(x - cx) <= stemW / 2f && y in (headCy + budR * 0.4f)..(h * 0.92f)
        return head || stem
    }

    private fun drawBud(canvas: Canvas, cx: Float, h: Float, budR: Float, stemW: Float) {
        canvas.drawCircle(cx, h * 0.30f, budR, paint)
        val left = cx - stemW / 2f
        val right = cx + stemW / 2f
        val top = h * 0.30f + budR * 0.4f
        val bottom = h * 0.92f
        canvas.drawRoundRect(left, top, right, bottom, stemW / 2f, stemW / 2f, paint)
    }
}
