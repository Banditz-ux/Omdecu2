package com.example.faketimestampgallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.View
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

object VideoExporter {

    private val executor = Executors.newSingleThreadExecutor()

    private data class OverlaySnapshot(
        val bitmap: Bitmap,
        val destRect: Rect
    )

    fun exportOverlayVideo(
        context: Context,
        videoUri: Uri,
        overlayViews: List<View>,
        onProgress: (String) -> Unit,
        onFinished: (Boolean, String) -> Unit
    ) {
        executor.execute {
            val stamp = System.currentTimeMillis()
            val tempRawMp4 = File(context.cacheDir, "raw_overlay_$stamp.mp4")
            val tempFinalMp4 = File(context.cacheDir, "final_overlay_$stamp.mp4")

            var retriever: MediaMetadataRetriever? = null
            var encoder: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var pfd: ParcelFileDescriptor? = null
            var muxerStarted = false
            val snapshots = mutableListOf<OverlaySnapshot>()

            try {
                onProgress("Menyiapkan video...")

                retriever = MediaMetadataRetriever().apply {
                    setDataSource(context, videoUri)
                }

                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 1280
                val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 720
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0

                val isRotated90or270 = rotation == 90 || rotation == 270
                val orientedW = if (isRotated90or270) rawHeight else rawWidth
                val orientedH = if (isRotated90or270) rawWidth else rawHeight

                val maxDim = 960
                val scaleRatio = minOf(1f, maxDim.toFloat() / maxOf(orientedW, orientedH).coerceAtLeast(1).toFloat())
                val outW = (((orientedW * scaleRatio).toInt()) / 2) * 2
                val outH = (((orientedH * scaleRatio).toInt()) / 2) * 2

                if (outW < 16 || outH < 16) {
                    throw IllegalStateException("Resolusi video tidak valid (${rawWidth}x${rawHeight})")
                }

                val fps = 20
                val frameIntervalUs = 1_000_000L / fps
                val safeDurationMs = durationMs.coerceIn(500L, 120_000L)
                val totalFrames = ((safeDurationMs / 1000.0) * fps).toInt().coerceAtLeast(1)

                val mimeType = MediaFormat.MIMETYPE_VIDEO_AVC
                val format = MediaFormat.createVideoFormat(mimeType, outW, outH).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, 2_500_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                }

                encoder = MediaCodec.createEncoderByType(mimeType).apply {
                    configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                }
                val inputSurface = encoder.createInputSurface()
                encoder.start()

                muxer = MediaMuxer(tempRawMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

                snapshots.addAll(
                    captureOverlaySnapshotsAlignedToVideo(
                        context = context,
                        views = overlayViews,
                        outW = outW,
                        outH = outH,
                        videoAspect = orientedW.toFloat() / orientedH.coerceAtLeast(1).toFloat()
                    )
                )

                val bufferInfo = MediaCodec.BufferInfo()
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
                var lastValidFrame: Bitmap? = null

                for (frameIdx in 0 until totalFrames) {
                    val timeUs = frameIdx * frameIntervalUs
                    val decoded = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    if (decoded != null) {
                        lastValidFrame?.recycle()
                        lastValidFrame = decoded
                    }

                    val surfaceCanvas = inputSurface.lockCanvas(null)
                    try {
                        surfaceCanvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)
                        val frameToDraw = lastValidFrame
                        if (frameToDraw != null && !frameToDraw.isRecycled) {
                            drawAspectFit(surfaceCanvas, frameToDraw, outW, outH)
                        }
                        for (snap in snapshots) {
                            if (!snap.bitmap.isRecycled) {
                                surfaceCanvas.drawBitmap(snap.bitmap, null, snap.destRect, null)
                            }
                        }
                    } finally {
                        inputSurface.unlockCanvasAndPost(surfaceCanvas)
                    }

                    drainEncoder(encoder, muxer, bufferInfo, false, muxerStarted) {
                        muxerStarted = true
                    }

                    if (frameIdx % 8 == 0) {
                        val pct = ((frameIdx + 1) * 100) / totalFrames
                        onProgress("Render $pct%")
                    }
                }

                encoder.signalEndOfInputStream()
                drainEncoder(encoder, muxer, bufferInfo, true, muxerStarted) {
                    muxerStarted = true
                }

                lastValidFrame?.recycle()
                lastValidFrame = null

                encoder.stop()
                encoder.release()
                encoder = null
                inputSurface.release()

                if (muxerStarted) {
                    muxer.stop()
                }
                muxer.release()
                muxer = null

                retriever.release()
                retriever = null

                for (snap in snapshots) {
                    if (!snap.bitmap.isRecycled) snap.bitmap.recycle()
                }
                snapshots.clear()

                if (!tempRawMp4.exists() || tempRawMp4.length() == 0L) {
                    throw IllegalStateException("Hasil render video kosong")
                }

                onProgress("Menyimpan...")
                val hasAudio = muxAudioFromOriginal(context, videoUri, tempRawMp4, tempFinalMp4)
                val sourceToSave = if (hasAudio && tempFinalMp4.exists() && tempFinalMp4.length() > 0L) {
                    tempFinalMp4
                } else {
                    tempRawMp4
                }

                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "FakeTS_$stamp.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FakeTimestampGallery")
                }

                val outUri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Gagal membuat file di MediaStore")

                pfd = context.contentResolver.openFileDescriptor(outUri, "w")
                    ?: throw IllegalStateException("Gagal membuka akses tulis file")

                FileInputStream(sourceToSave).use { input ->
                    FileOutputStream(pfd.fileDescriptor).use { output ->
                        input.copyTo(output)
                    }
                }

                onFinished(true, "Video tersimpan ke Galeri (Movies/FakeTimestampGallery)")
            } catch (e: Exception) {
                val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                onFinished(false, "Gagal ekspor video: $detail")
            } finally {
                try { pfd?.close() } catch (_: Exception) {}
                try {
                    if (muxerStarted) muxer?.stop()
                } catch (_: Exception) {}
                try { muxer?.release() } catch (_: Exception) {}
                try { encoder?.stop() } catch (_: Exception) {}
                try { encoder?.release() } catch (_: Exception) {}
                try { retriever?.release() } catch (_: Exception) {}
                for (snap in snapshots) {
                    try { if (!snap.bitmap.isRecycled) snap.bitmap.recycle() } catch (_: Exception) {}
                }
                tempRawMp4.delete()
                tempFinalMp4.delete()
            }
        }
    }

    private fun captureOverlaySnapshotsAlignedToVideo(
        context: Context,
        views: List<View>,
        outW: Int,
        outH: Int,
        videoAspect: Float
    ): List<OverlaySnapshot> {
        val result = mutableListOf<OverlaySnapshot>()
        val latch = CountDownLatch(1)

        Handler(Looper.getMainLooper()).post {
            try {
                for (v in views) {
                    if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0 || v.alpha <= 0.01f) {
                        continue
                    }
                    val parent = v.parent as? View ?: continue
                    val parentW = parent.width.coerceAtLeast(1).toFloat()
                    val parentH = parent.height.coerceAtLeast(1).toFloat()
                    val parentAspect = parentW / parentH

                    // Hitung area video aktual di dalam canvasContainer agar posisi teks/maps/kompas pas di video
                    val vidLeftPx: Float
                    val vidTopPx: Float
                    val vidWpx: Float
                    val vidHpx: Float
                    if (videoAspect > parentAspect) {
                        vidWpx = parentW
                        vidHpx = parentW / videoAspect
                        vidLeftPx = 0f
                        vidTopPx = (parentH - vidHpx) * 0.5f
                    } else {
                        vidHpx = parentH
                        vidWpx = parentH * videoAspect
                        vidLeftPx = (parentW - vidWpx) * 0.5f
                        vidTopPx = 0f
                    }

                    val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    v.draw(c)

                    val scaledW = ((v.width * v.scaleX / vidWpx) * outW).toInt().coerceAtLeast(1)
                    val scaledH = ((v.height * v.scaleY / vidHpx) * outH).toInt().coerceAtLeast(1)

                    val centerXInVideo = ((v.x + v.width * 0.5f - vidLeftPx) / vidWpx).coerceIn(0f, 1f)
                    val centerYInVideo = ((v.y + v.height * 0.5f - vidTopPx) / vidHpx).coerceIn(0f, 1f)

                    val left = ((centerXInVideo * outW) - scaledW * 0.5f).toInt().coerceIn(0, (outW - scaledW).coerceAtLeast(0))
                    val top = ((centerYInVideo * outH) - scaledH * 0.5f).toInt().coerceIn(0, (outH - scaledH).coerceAtLeast(0))

                    result.add(OverlaySnapshot(bmp, Rect(left, top, left + scaledW, top + scaledH)))
                }
            } finally {
                latch.countDown()
            }
        }
        latch.await()
        return result
    }

    private fun drawAspectFit(canvas: Canvas, src: Bitmap, dstW: Int, dstH: Int) {
        val srcRatio = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
        val dstRatio = dstW.toFloat() / dstH.coerceAtLeast(1).toFloat()

        val drawW: Int
        val drawH: Int
        if (srcRatio > dstRatio) {
            drawW = dstW
            drawH = (dstW / srcRatio).toInt().coerceAtLeast(1)
        } else {
            drawH = dstH
            drawW = (dstH * srcRatio).toInt().coerceAtLeast(1)
        }
        val left = (dstW - drawW) / 2
        val top = (dstH - drawH) / 2
        canvas.drawBitmap(src, null, Rect(left, top, left + drawW, top + drawH), null)
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        alreadyStarted: Boolean,
        onTrackAdded: () -> Unit
    ) {
        var started = alreadyStarted
        var videoTrack = if (started) 0 else -1
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!started) {
                        videoTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        started = true
                        onTrackAdded()
                    }
                }
                outIndex >= 0 -> {
                    val encodedData: ByteBuffer? = encoder.getOutputBuffer(outIndex)
                    if (encodedData != null && bufferInfo.size > 0 && started) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(videoTrack.coerceAtLeast(0), encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun muxAudioFromOriginal(
        context: Context,
        originalVideoUri: Uri,
        videoOnlyFile: File,
        outputFile: File
    ): Boolean {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            videoExtractor.setDataSource(videoOnlyFile.absolutePath)
            audioExtractor.setDataSource(context, originalVideoUri, null)

            var audioTrackSrc = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackSrc = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackSrc < 0 || audioFormat == null) return false

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            videoExtractor.selectTrack(0)
            val videoFormat = videoExtractor.getTrackFormat(0)
            val muxVideoTrack = muxer.addTrack(videoFormat)

            audioExtractor.selectTrack(audioTrackSrc)
            val muxAudioTrack = muxer.addTrack(audioFormat)

            muxer.start()

            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()

            while (true) {
                val size = videoExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = videoExtractor.sampleTime
                info.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(muxVideoTrack, buffer, info)
                videoExtractor.advance()
            }

            while (true) {
                val size = audioExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = audioExtractor.sampleTime
                info.flags = audioExtractor.sampleFlags
                muxer.writeSampleData(muxAudioTrack, buffer, info)
                audioExtractor.advance()
            }

            muxer.stop()
            true
        } catch (_: Exception) {
            false
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor.release() } catch (_: Exception) {}
        }
    }
}
