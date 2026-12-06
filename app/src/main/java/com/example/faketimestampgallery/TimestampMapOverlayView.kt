package com.example.faketimestampgallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class TimestampMapOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var lat: Double = -6.4061
    private var lng: Double = 107.4629
    private var streetLabel: String = "Jl. Kampung Baru Timur"
    private var subLabel: String = "Cikampek"

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F2ED")
        style = Paint.Style.FILL
    }

    private val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E9E6DF")
        style = Paint.Style.FILL
    }

    private val minorRoadOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D5D2CA")
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }

    private val minorRoadFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
    }

    private val majorRoadOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8A93A")
        style = Paint.Style.STROKE
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }

    private val majorRoadFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FCE08B")
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }

    private val roadLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A4D52")
        textSize = 18f
    }

    private val areaLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3C4043")
        textSize = 21f
        isFakeBoldText = true
    }

    private val pinShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38000000")
        style = Paint.Style.FILL
    }

    private val pinBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E32619")
        style = Paint.Style.FILL
    }

    private val pinBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A8180E")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        strokeJoin = Paint.Join.ROUND
    }

    private val pinHolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9C160D")
        style = Paint.Style.FILL
    }

    private val googleLogoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4285F4")
        textSize = 22f
        isFakeBoldText = true
    }

    fun setLocation(lat: Double, lng: Double, street: String? = null, area: String? = null) {
        this.lat = lat
        this.lng = lng
        if (!street.isNullOrBlank()) streetLabel = street
        if (!area.isNullOrBlank()) subLabel = area
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Peta bergeser mengikuti perubahan koordinat secara berkelanjutan
        val rawOffsetX = ((lng - 107.4629) * 3500.0).toFloat()
        val rawOffsetY = ((-lat - 6.4061) * 3500.0).toFloat()
        val offsetX = (rawOffsetX % (w * 0.6f)).let { if (it > w * 0.3f) it - w * 0.6f else if (it < -w * 0.3f) it + w * 0.6f else it }
        val offsetY = (rawOffsetY % (h * 0.6f)).let { if (it > h * 0.3f) it - h * 0.6f else if (it < -h * 0.3f) it + h * 0.6f else it }

        canvas.save()
        canvas.translate(offsetX, offsetY)

        canvas.drawRect(RectF(w * 0.12f, h * 0.14f, w * 0.42f, h * 0.36f), blockPaint)
        canvas.drawRect(RectF(w * 0.56f, h * 0.22f, w * 0.88f, h * 0.52f), blockPaint)
        canvas.drawRect(RectF(w * 0.16f, h * 0.58f, w * 0.46f, h * 0.82f), blockPaint)

        drawRoad(canvas, w * 0.08f, h * 0.65f, w * 0.62f, h * 0.32f, minorRoadOutlinePaint, minorRoadFillPaint)
        drawRoad(canvas, w * 0.55f, h * 0.18f, w * 0.44f, h * 0.88f, minorRoadOutlinePaint, minorRoadFillPaint)
        drawRoad(canvas, w * 0.05f, h * 0.28f, w * 0.48f, h * 0.44f, minorRoadOutlinePaint, minorRoadFillPaint)

        drawRoad(canvas, w * 0.0f, h * 0.72f, w * 0.95f, h * 0.92f, majorRoadOutlinePaint, majorRoadFillPaint)
        drawRoad(canvas, w * 0.72f, h * 0.0f, w * 0.84f, h * 1.0f, majorRoadOutlinePaint, majorRoadFillPaint)

        canvas.save()
        canvas.rotate(-24f, w * 0.24f, h * 0.50f)
        canvas.drawText(streetLabel, w * 0.12f, h * 0.50f, roadLabelPaint)
        canvas.restore()

        canvas.drawText(subLabel, w * 0.24f, h * 0.68f, areaLabelPaint)

        canvas.save()
        canvas.rotate(14f, w * 0.36f, h * 0.84f)
        canvas.drawText("Jl. Raya Pantura", w * 0.22f, h * 0.84f, roadLabelPaint)
        canvas.restore()

        canvas.restore()

        // Pin merah bentuk tetesan air seperti contoh gambar
        val cx = w * 0.50f
        val cy = h * 0.48f
        val r = min(w, h) * 0.11f
        val tipY = cy + r * 2.05f

        canvas.drawOval(
            RectF(cx - r * 0.55f, tipY - r * 0.14f, cx + r * 0.55f, tipY + r * 0.22f),
            pinShadowPaint
        )

        val dropPath = Path().apply {
            // Setengah lingkaran atas
            addArc(RectF(cx - r, cy - r, cx + r, cy + r), 165f, 210f)
            // Sisi kanan melengkung ke ujung tetesan bawah
            cubicTo(
                cx + r * 0.96f, cy + r * 1.15f,
                cx + r * 0.22f, cy + r * 1.65f,
                cx, tipY
            )
            // Sisi kiri melengkung kembali ke pangkal kubah
            cubicTo(
                cx - r * 0.22f, cy + r * 1.65f,
                cx - r * 0.96f, cy + r * 1.15f,
                cx - r * 0.965f, cy + r * 0.258f
            )
            close()
        }

        canvas.drawPath(dropPath, pinBodyPaint)
        canvas.drawPath(dropPath, pinBorderPaint)
        canvas.drawCircle(cx, cy - r * 0.05f, r * 0.36f, pinHolePaint)

        canvas.drawText("Google", 12f, h - 12f, googleLogoPaint)
    }

    private fun drawRoad(
        canvas: Canvas,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        outlinePaint: Paint,
        fillPaint: Paint
    ) {
        canvas.drawLine(x1, y1, x2, y2, outlinePaint)
        canvas.drawLine(x1, y1, x2, y2, fillPaint)
    }
}
