package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Draws a bitmap as a filled circle. Shows a grey circle when empty. */
class AvatarView(context: Context) : View(context) {

    private var bitmap: Bitmap? = null
    private var shader: BitmapShader? = null
    private var matrix: Matrix? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2C2C2E")
        style = Paint.Style.FILL
    }

    private val image = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun setAvatar(value: Bitmap?) {
        bitmap = value
        shader = value?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { s -> image.shader = s }
        }
        matrix = Matrix()
        if (value == null) image.shader = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) / 2f
        canvas.drawCircle(cx, cy, radius, fill)

        val source = bitmap ?: return
        val scale = max(width.toFloat() / source.width, height.toFloat() / source.height)
        val scaleMatrix = matrix ?: return
        scaleMatrix.setScale(scale, scale)
        // Keep the image centered when the sides do not match.
        scaleMatrix.postTranslate(
            (width - source.width * scale) / 2f,
            (height - source.height * scale) / 2f
        )
        shader?.setLocalMatrix(scaleMatrix)
        canvas.drawCircle(cx, cy, radius, image)
    }
}
