package com.example.faketimestampgallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.min

class TimestampMapOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var lat: Double = -6.4061
    private var lng: Double = 107.4629
    private var streetLabel: String = "Jl. Kampung Baru Timur"
    private var subLabel: String = "Cikampek"

    private val pinBitmap: Bitmap? by lazy { loadPinBitmapFromAssets() }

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

    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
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

    private fun loadPinBitmapFromAssets(): Bitmap? {
        return try {
            context.assets.open("pin_marker.png").use { stream ->
                val raw = BitmapFactory.decodeStream(stream) ?: return null
                val mutable = raw.copy(Bitmap.Config.ARGB_8888, true)
                if (mutable != raw) raw.recycle()

                // Crop area tengah tempat pin merah berada lalu hapus warna latar terang/krem di sekitarnya
                val cropLeft = (mutable.width * 0.08f).toInt().coerceAtLeast(0)
                val cropTop = (mutable.height * 0.16f).toInt().coerceAtLeast(0)
                val cropW = (mutable.width * 0.84f).toInt().coerceAtLeast(1).coerceAtMost(mutable.width - cropLeft)
                val cropH = (mutable.height * 0.78f).toInt().coerceAtLeast(1).coerceAtMost(mutable.height - cropTop)

                val cropped = Bitmap.createBitmap(mutable, cropLeft, cropTop, cropW, cropH)
                if (cropped != mutable) mutable.recycle()

                val pixels = IntArray(cropW * cropH)
                cropped.getPixels(pixels, 0, cropW, 0, 0, cropW, cropH)

                for (i in pixels.indices) {
                    val c = pixels[i]
                    val r = Color.red(c)
                    val g = Color.green(c)
                    val b = Color.blue(c)
                    // Jika bukan nuansa merah pin, jadikan transparan
                    val isReddish = r > 125 && (r - g) > 45 && (r - b) > 45
                    if (!isReddish) {
                        val brightness = (r + g + b) / 3
                        if (brightness > 140 || abs(r - g) < 35) {
                            pixels[i] = Color.TRANSPARENT
                        }
                    }
                }

                cropped.setPixels(pixels, 0, cropW, 0, 0, cropW, cropH)
                cropped
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val rawOffsetX = ((lng - 107.4629) * 3500.0).toFloat()
        val rawOffsetY = ((-lat - 6.4061) * 3500.0).toFloat()
        val offsetX = (rawOffsetX % (w * 0.6f)).let {
            if (it > w * 0.3f) it - w * 0.6f else if (it < -w * 0.3f) it + w * 0.6f else it
        }
        val offsetY = (rawOffsetY % (h * 0.6f)).let {
            if (it > h * 0.3f) it - h * 0.6f else if (it < -h * 0.3f) it + h * 0.6f else it
        }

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

        // Gambar pin dari aset pin_marker.png tepat di tengah peta
        val pin = pinBitmap
        if (pin != null && !pin.isRecycled) {
            val pinH = min(w, h) * 0.44f
            val aspect = pin.width.toFloat() / pin.height.coerceAtLeast(1).toFloat()
            val pinW = pinH * aspect
            val left = (w - pinW) * 0.5f
            val top = (h - pinH) * 0.46f
            canvas.drawBitmap(pin, null, RectF(left, top, left + pinW, top + pinH), pinPaint)
        }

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
