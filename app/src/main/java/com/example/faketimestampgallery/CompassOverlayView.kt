package com.example.faketimestampgallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class CompassOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var azimuthDeg: Float = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 20, 20, 20)
        style = Paint.Style.FILL
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.FILL
    }

    private val southPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.LTGRAY
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun setAzimuth(degrees: Float) {
        azimuthDeg = ((degrees % 360f) + 360f) % 360f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 6f

        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)

        canvas.save()
        canvas.rotate(-azimuthDeg, cx, cy)

        val northPath = Path().apply {
            moveTo(cx, cy - radius * 0.72f)
            lineTo(cx - radius * 0.16f, cy)
            lineTo(cx + radius * 0.16f, cy)
            close()
        }
        canvas.drawPath(northPath, northPaint)

        val southPath = Path().apply {
            moveTo(cx, cy + radius * 0.72f)
            lineTo(cx - radius * 0.16f, cy)
            lineTo(cx + radius * 0.16f, cy)
            close()
        }
        canvas.drawPath(southPath, southPaint)

        canvas.drawText("U", cx, cy - radius * 0.76f, textPaint)
        canvas.restore()
    }
}
