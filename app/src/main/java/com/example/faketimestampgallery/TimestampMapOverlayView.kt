package com.example.faketimestampgallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.tan

class TimestampMapOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var lat: Double = -6.4061
    private var lng: Double = 107.4629
    private var zoom: Int = 16
    private var streetLabel: String = "Blok A7 no.63c"
    private var subLabel: String = "Kosambi Karawang"

    private val pinBitmap: Bitmap? by lazy { loadPinBitmapFromAssets() }
    private val tileCache = ConcurrentHashMap<String, Bitmap>()
    private val loadingKeys = ConcurrentHashMap<String, Boolean>()
    private val diskCacheDir = File(context.cacheDir, "osm_tiles_v4").apply {
        File(context.cacheDir, "map_tiles").deleteRecursively()
        File(context.cacheDir, "osm_tiles_v2").deleteRecursively()
        File(context.cacheDir, "osm_tiles_v3").deleteRecursively()
        mkdirs()
    }
    private val tileExecutor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1EFEA")
        style = Paint.Style.FILL
    }

    private val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E5E1D8")
        style = Paint.Style.FILL
    }

    private val parkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8EAD2")
        style = Paint.Style.FILL
    }

    private val minorRoadBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CFCAC0")
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
    }

    private val minorRoadFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }

    private val majorRoadBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D59B2D")
        style = Paint.Style.STROKE
        strokeWidth = 13f
        strokeCap = Paint.Cap.ROUND
    }

    private val majorRoadFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FCE08B")
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EBFFFFFF")
        style = Paint.Style.FILL
    }

    private val roadNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3C4043")
        textSize = 15f
        isFakeBoldText = true
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#202124")
        textSize = 17f
        isFakeBoldText = true
    }

    private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3C4043")
        textSize = 14f
        isFakeBoldText = true
    }

    private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }

    private val mapBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4285F4")
        textSize = 20f
        isFakeBoldText = true
    }

    fun setLocation(lat: Double, lng: Double, street: String? = null, area: String? = null) {
        this.lat = lat.coerceIn(-85.0511, 85.0511)
        this.lng = ((lng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        if (!street.isNullOrBlank()) streetLabel = street
        if (!area.isNullOrBlank()) subLabel = area
        invalidate()
    }

    private fun loadPinBitmapFromAssets(): Bitmap? {
        return try {
            context.assets.open("pin_marker.png").use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun lonToTileX(lonDeg: Double, z: Int): Double {
        return ((lonDeg + 180.0) / 360.0) * (1 shl z)
    }

    private fun latToTileY(latDeg: Double, z: Int): Double {
        val latRad = Math.toRadians(latDeg)
        return (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * (1 shl z)
    }

    private fun fetchTileAsync(z: Int, x: Int, y: Int, key: String) {
        if (loadingKeys.putIfAbsent(key, true) != null) return
        tileExecutor.execute {
            try {
                val diskFile = File(diskCacheDir, "${z}_${x}_${y}.png")
                if (diskFile.exists() && diskFile.length() > 0L) {
                    val bmp = BitmapFactory.decodeFile(diskFile.absolutePath)
                    if (bmp != null) {
                        tileCache[key] = bmp
                        mainHandler.post { invalidate() }
                        return@execute
                    } else {
                        diskFile.delete()
                    }
                }

                val urlStr = "https://tile.openstreetmap.org/$z/$x/$y.png"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) FakeTimestampApp/1.0")
                }

                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    conn.inputStream.use { input ->
                        val bytes = input.readBytes()
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            diskFile.writeBytes(bytes)
                            tileCache[key] = bmp
                            mainHandler.post { invalidate() }
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {
            } finally {
                loadingKeys.remove(key)
            }
        }
    }

    private fun drawProceduralStreetMap(canvas: Canvas, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Offset bergeser mengikuti koordinat lat/lng secara nyata
        val shiftX = ((lng - 107.4629) * 4200.0).toFloat()
        val shiftY = ((-lat - 6.4061) * 4200.0).toFloat()

        val cellW = 140f
        val cellH = 140f
        val ox = ((shiftX % cellW) + cellW) % cellW - cellW
        val oy = ((shiftY % cellH) + cellH) % cellH - cellH

        canvas.save()
        canvas.translate(ox, oy)

        // Blok bangunan & taman kecil di sela jalan
        var gx = -cellW
        var colIdx = 0
        while (gx < w + cellW * 2f) {
            var gy = -cellH
            var rowIdx = 0
            while (gy < h + cellH * 2f) {
                val pad = 12f
                val box = RectF(gx + pad, gy + pad, gx + cellW - pad, gy + cellH - pad)
                if ((colIdx + rowIdx) % 5 == 0) {
                    canvas.drawRoundRect(box, 10f, 10f, parkPaint)
                } else {
                    canvas.drawRoundRect(box, 8f, 8f, blockPaint)
                }
                gy += cellH
                rowIdx++
            }
            gx += cellW
            colIdx++
        }

        // Jalan lingkungan (putih dengan garis tepi)
        gx = -cellW
        while (gx < w + cellW * 2f) {
            canvas.drawLine(gx, -cellH, gx, h + cellH * 2f, minorRoadBorderPaint)
            canvas.drawLine(gx, -cellH, gx, h + cellH * 2f, minorRoadFillPaint)
            gx += cellW
        }

        gy = -cellH
        while (gy < h + cellH * 2f) {
            canvas.drawLine(-cellW, gy, w + cellW * 2f, gy, minorRoadBorderPaint)
            canvas.drawLine(-cellW, gy, w + cellW * 2f, gy, minorRoadFillPaint)
            gy += cellH
        }

        // Jalan utama (kuning keemasan) yang ikut bergeser sesuai koordinat
        val majorHorizY = h * 0.68f + (shiftY % (h * 0.5f)) - (h * 0.25f)
        val majorVertX = w * 0.72f + (shiftX % (w * 0.5f)) - (w * 0.25f)

        canvas.drawLine(-cellW, majorHorizY, w + cellW * 2f, majorHorizY, majorRoadBorderPaint)
        canvas.drawLine(-cellW, majorHorizY, w + cellW * 2f, majorHorizY, majorRoadFillPaint)

        canvas.drawLine(majorVertX, -cellH, majorVertX, h + cellH * 2f, majorRoadBorderPaint)
        canvas.drawLine(majorVertX, -cellH, majorVertX, h + cellH * 2f, majorRoadFillPaint)

        // Tulisan nama jalan di atas garis jalan utama
        val roadText = streetLabel.take(24)
        if (roadText.isNotBlank()) {
            canvas.drawText(roadText, 16f, (majorHorizY - 8f).coerceIn(48f, h - 24f), roadNamePaint)
        }

        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Selalu gambar peta jalan & blok agar tidak pernah kosong
        drawProceduralStreetMap(canvas, w, h)

        // Coba timpa dengan tile peta asli bila berhasil diunduh
        val tileSize = 256f
        val centerTileX = lonToTileX(lng, zoom)
        val centerTileY = latToTileY(lat, zoom)
        val centerGridX = floor(centerTileX).toInt()
        val centerGridY = floor(centerTileY).toInt()

        val offsetX = (w * 0.5f) - ((centerTileX - centerGridX) * tileSize).toFloat()
        val offsetY = (h * 0.5f) - ((centerTileY - centerGridY) * tileSize).toFloat()

        val maxTiles = 1 shl zoom
        val minTx = floor((0f - offsetX) / tileSize).toInt()
        val maxTx = floor((w - offsetX) / tileSize).toInt()
        val minTy = floor((0f - offsetY) / tileSize).toInt()
        val maxTy = floor((h - offsetY) / tileSize).toInt()

        for (tx in minTx..maxTx) {
            val wrappedX = ((tx % maxTiles) + maxTiles) % maxTiles
            for (ty in minTy..maxTy) {
                if (ty < 0 || ty >= maxTiles) continue
                val key = "${zoom}_${wrappedX}_${ty}"
                val cached = tileCache[key]
                val left = offsetX + tx * tileSize
                val top = offsetY + ty * tileSize
                val dst = RectF(left, top, left + tileSize, top + tileSize)

                if (cached != null && !cached.isRecycled) {
                    canvas.drawBitmap(cached, null, dst, tilePaint)
                } else {
                    fetchTileAsync(zoom, wrappedX, ty, key)
                }
            }
        }

        // Pin merah penanda koordinat tepat di tengah peta
        val pin = pinBitmap
        if (pin != null && !pin.isRecycled) {
            val pinH = min(w, h) * 0.42f
            val aspect = pin.width.toFloat() / pin.height.coerceAtLeast(1).toFloat()
            val pinW = pinH * aspect
            val left = (w - pinW) * 0.5f
            val top = (h - pinH) * 0.46f
            canvas.drawBitmap(pin, null, RectF(left, top, left + pinW, top + pinH), tilePaint)
        }

        // Badge alamat/wilayah & jalan di pojok peta
        val areaShort = subLabel.take(26)
        val streetShort = streetLabel.take(28)
        if (areaShort.isNotBlank()) {
            val textW = labelPaint.measureText(areaShort).coerceAtMost(w - 24f)
            canvas.drawRoundRect(
                RectF(10f, 10f, 18f + textW, 34f),
                6f,
                6f,
                badgeBgPaint
            )
            canvas.drawText(areaShort, 14f, 28f, labelPaint)
        }
        if (streetShort.isNotBlank()) {
            val textW = subLabelPaint.measureText(streetShort).coerceAtMost(w - 24f)
            canvas.drawRoundRect(
                RectF(10f, 38f, 18f + textW, 58f),
                6f,
                6f,
                badgeBgPaint
            )
            canvas.drawText(streetShort, 14f, 52f, subLabelPaint)
        }

        canvas.drawText("Map", 12f, h - 12f, mapBadgePaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        tileExecutor.shutdownNow()
    }
}
