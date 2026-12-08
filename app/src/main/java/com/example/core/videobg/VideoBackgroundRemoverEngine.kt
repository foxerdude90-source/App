package com.example.core.videobg

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.example.core.cutout.BackgroundRemovalEngine
import com.example.core.cutout.CutoutCanvasComposer
import com.example.core.cutout.SubjectSegmentationEngine
import com.example.core.models.OpenSourceModelHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class VideoMattingBackend(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    BEN3_ONNX(
        id = "ben3_onnx",
        label = "BEN3 / BEN2 ONNX",
        subtitle = "Confidence-guided temporal neural matting via ONNX Runtime",
    ),
    MODNET_ONNX(
        id = "modnet_onnx",
        label = "MODNet Fast ONNX",
        subtitle = "Lightweight 7 MB neural portrait matting for high-speed video cutout",
    ),
    ON_DEVICE_TEMPORAL(
        id = "builtin_temporal",
        label = "Instant Temporal AI",
        subtitle = "Zero-download ML Kit Subject Segmentation + Motion-Adaptive Temporal Filter",
    ),
}

enum class VideoBgBackdrop(
    val id: String,
    val label: String,
    val primaryColor: Int,
    val secondaryColor: Int? = null,
) {
    CHROMA_GREEN("chroma_green", "Green Screen", 0xFF00FF00.toInt()),
    CHROMA_BLUE("chroma_blue", "Blue Screen", 0xFF0000FF.toInt()),
    BLURRED_BOKEH("blur_bokeh", "Cinematic Blur", 0xFF0F172A.toInt()),
    PURE_WHITE("pure_white", "Studio White", 0xFFFFFFFF.toInt()),
    OBSIDIAN("obsidian", "Obsidian", 0xFF0B1120.toInt()),
    SUNSET("sunset", "Sunset", 0xFFF97316.toInt(), 0xFFEC4899.toInt()),
    CYBER_NEON("cyber_neon", "Cyber Neon", 0xFF06B6D4.toInt(), 0xFF6366F1.toInt()),
    CUSTOM_HEX("custom_hex", "Custom Color", 0xFF4F46E5.toInt()),
    CUSTOM_IMAGE("custom_image", "Photo BG", 0xFF334155.toInt()),
}

data class VideoBgRemoveConfig(
    val backend: VideoMattingBackend = VideoMattingBackend.ON_DEVICE_TEMPORAL,
    val backdrop: VideoBgBackdrop = VideoBgBackdrop.CHROMA_GREEN,
    val temporalSmoothing: Float = 0.45f,
    val edgeFeatherPx: Int = 2,
    val blurRadius: Int = 18,
    val targetFps: Int = 24,
    val maxLongEdgePx: Int = 720,
    val customHexColor: Int = 0xFF4F46E5.toInt(),
    val preserveAudio: Boolean = true,
)

data class VideoBgRenderResult(
    val outputFile: File,
    val framesProcessed: Int,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val backendUsed: String,
)

/**
 * Real Temporal Video Background Removal Engine powered by:
 * - BEN3 / BEN2 ONNX (or MODNet ONNX) neural matting via Microsoft ONNX Runtime Android
 * - Motion-Adaptive Temporal Consistency Filter (eliminates inter-frame mask flicker without ghosting)
 * - Instant built-in ML Kit Subject Segmentation fallback when ONNX weights aren't downloaded yet
 * - Hardware Surface H.264 MediaCodec video encoding + lossless MediaMuxer audio passthrough
 */
object VideoBackgroundRemoverEngine {

    /**
     * Motion-Adaptive Temporal Alpha Filter:
     * For each pixel i, computes frame-to-frame luminance motion delta |Y_t(i) - Y_{t-1}(i)|.
     * Static regions receive strong temporal smoothing (eliminates flicker); rapidly moving
     * regions decay temporal inertia exponentially via exp(-|ΔY| / sigma) to prevent ghosting.
     */
    fun blendTemporalAlpha(
        currentAlpha: ByteArray,
        previousAlpha: ByteArray?,
        currentLuma: ByteArray,
        previousLuma: ByteArray?,
        smoothingStrength: Float,
    ): ByteArray {
        val lambda = smoothingStrength.coerceIn(0f, 0.85f)
        if (previousAlpha == null || previousLuma == null || lambda <= 0.01f ||
            previousAlpha.size != currentAlpha.size || previousLuma.size != currentLuma.size
        ) {
            return currentAlpha.copyOf()
        }
        val out = ByteArray(currentAlpha.size)
        val motionSigma = 26f
        for (i in currentAlpha.indices) {
            val curA = currentAlpha[i].toInt() and 0xFF
            val prevA = previousAlpha[i].toInt() and 0xFF
            val curY = currentLuma[i].toInt() and 0xFF
            val prevY = previousLuma[i].toInt() and 0xFF
            val motionDelta = abs(curY - prevY).toFloat()
            // Motion-adaptive temporal weight
            val adaptiveWeight = lambda * exp(-motionDelta / motionSigma)
            val blended = (curA * (1f - adaptiveWeight) + prevA * adaptiveWeight).roundToInt().coerceIn(0, 255)
            out[i] = blended.toByte()
        }
        return out
    }

    fun computeFrameLuma(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val luma = ByteArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = ((77 * r + 150 * g + 29 * b) ushr 8).coerceIn(0, 255).toByte()
        }
        return luma
    }

    /**
     * Runs real ONNX neural foreground matting (BEN3/BEN2 or MODNet) via Microsoft ONNX Runtime.
     * Automatically inspects input tensor shape [1, 3, H, W], normalizes RGB, runs inference,
     * and bilinearly scales the matte back to [frame.width] x [frame.height].
     */
    fun inferOnnxAlphaMask(
        env: OrtEnvironment,
        session: OrtSession,
        frame: Bitmap,
    ): ByteArray {
        val inputName = session.inputNames.first()
        val tensorInfo = session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo
        val shape = tensorInfo?.shape
        val modelH = shape?.getOrNull(2)?.toInt()?.takeIf { it in 128..1024 } ?: 512
        val modelW = shape?.getOrNull(3)?.toInt()?.takeIf { it in 128..1024 } ?: 512

        val resized = Bitmap.createScaledBitmap(frame, modelW, modelH, true)
        val pixels = IntArray(modelW * modelH)
        resized.getPixels(pixels, 0, modelW, 0, 0, modelW, modelH)
        if (resized !== frame && !resized.isRecycled) resized.recycle()

        // NCHW float32 normalized with ImageNet stats
        val planeSize = modelW * modelH
        val floatData = FloatArray(3 * planeSize)
        val meanR = 0.485f
        val meanG = 0.456f
        val meanB = 0.406f
        val stdR = 0.229f
        val stdG = 0.224f
        val stdB = 0.225f
        for (i in 0 until planeSize) {
            val c = pixels[i]
            floatData[i] = (((c ushr 16) and 0xFF) / 255f - meanR) / stdR
            floatData[planeSize + i] = (((c ushr 8) and 0xFF) / 255f - meanG) / stdG
            floatData[2 * planeSize + i] = ((c and 0xFF) / 255f - meanB) / stdB
        }

        val inputTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(floatData),
            longArrayOf(1L, 3L, modelH.toLong(), modelW.toLong()),
        )
        inputTensor.use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val outVal = result[0] as OnnxTensor
                val outShape = outVal.info.shape
                val outH = outShape.getOrNull(outShape.size - 2)?.toInt()?.coerceAtLeast(1) ?: modelH
                val outW = outShape.getOrNull(outShape.size - 1)?.toInt()?.coerceAtLeast(1) ?: modelW
                val rawBuf = outVal.floatBuffer
                val rawAlpha = FloatArray(outW * outH)
                rawBuf.get(rawAlpha, 0, min(rawAlpha.size, rawBuf.remaining()))

                // Normalize logits vs probabilities automatically
                var minV = Float.POSITIVE_INFINITY
                var maxV = Float.NEGATIVE_INFINITY
                for (v in rawAlpha) {
                    if (v < minV) minV = v
                    if (v > maxV) maxV = v
                }
                val looksLikeLogits = minV < -0.1f || maxV > 1.15f
                val smallMask = ByteArray(outW * outH)
                for (i in rawAlpha.indices) {
                    val prob = if (looksLikeLogits) {
                        1f / (1f + exp(-rawAlpha[i].coerceIn(-12f, 12f)))
                    } else {
                        rawAlpha[i].coerceIn(0f, 1f)
                    }
                    smallMask[i] = (prob * 255f).roundToInt().coerceIn(0, 255).toByte()
                }
                return resizeMaskBilinear(smallMask, outW, outH, frame.width, frame.height)
            }
        }
    }

    fun resizeMaskBilinear(
        src: ByteArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): ByteArray {
        if (srcW == dstW && srcH == dstH) return src
        val out = ByteArray(dstW * dstH)
        val scaleX = srcW.toFloat() / dstW.toFloat()
        val scaleY = srcH.toFloat() / dstH.toFloat()
        for (y in 0 until dstH) {
            val fy = (y + 0.5f) * scaleY - 0.5f
            val y0 = fy.toInt().coerceIn(0, srcH - 1)
            val y1 = (y0 + 1).coerceIn(0, srcH - 1)
            val wy = (fy - y0).coerceIn(0f, 1f)
            val row0 = y0 * srcW
            val row1 = y1 * srcW
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val fx = (x + 0.5f) * scaleX - 0.5f
                val x0 = fx.toInt().coerceIn(0, srcW - 1)
                val x1 = (x0 + 1).coerceIn(0, srcW - 1)
                val wx = (fx - x0).coerceIn(0f, 1f)
                val a00 = src[row0 + x0].toInt() and 0xFF
                val a10 = src[row0 + x1].toInt() and 0xFF
                val a01 = src[row1 + x0].toInt() and 0xFF
                val a11 = src[row1 + x1].toInt() and 0xFF
                val top = a00 + (a10 - a00) * wx
                val bot = a01 + (a11 - a01) * wx
                out[dstRow + x] = (top + (bot - top) * wy).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    /**
     * Composites a video frame + alpha mask onto the chosen video backdrop (Green Screen, Blur Bokeh,
     * Gradient, Solid, Custom Hex, or Custom Photo).
     */
    fun compositeFrame(
        frame: Bitmap,
        alphaMask: ByteArray,
        config: VideoBgRemoveConfig,
        customBackdropBitmap: Bitmap? = null,
    ): Bitmap {
        val w = frame.width
        val h = frame.height
        val feathered = if (config.edgeFeatherPx > 0) {
            BackgroundRemovalEngine.featherMask(alphaMask, w, h, config.edgeFeatherPx)
        } else {
            alphaMask
        }

        val bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bg)
        when (config.backdrop) {
            VideoBgBackdrop.BLURRED_BOKEH -> {
                val blurred = CutoutCanvasComposer.createBlurredBitmap(frame, radius = config.blurRadius.coerceIn(6, 28))
                canvas.drawBitmap(blurred, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                if (!blurred.isRecycled) blurred.recycle()
            }

            VideoBgBackdrop.CUSTOM_IMAGE -> {
                if (customBackdropBitmap != null && !customBackdropBitmap.isRecycled) {
                    canvas.drawBitmap(customBackdropBitmap, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                } else {
                    canvas.drawColor(Color.GREEN)
                }
            }

            VideoBgBackdrop.CUSTOM_HEX -> {
                canvas.drawColor(config.customHexColor or (0xFF shl 24))
            }

            else -> {
                val sec = config.backdrop.secondaryColor
                if (sec != null) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f,
                            0f,
                            w.toFloat(),
                            h.toFloat(),
                            intArrayOf(config.backdrop.primaryColor, sec),
                            null,
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                } else {
                    canvas.drawColor(config.backdrop.primaryColor)
                }
            }
        }

        val fgPixels = IntArray(w * h)
        val bgPixels = IntArray(w * h)
        frame.getPixels(fgPixels, 0, w, 0, 0, w, h)
        bg.getPixels(bgPixels, 0, w, 0, 0, w, h)

        for (i in fgPixels.indices) {
            val a = feathered[i].toInt() and 0xFF
            if (a >= 253) {
                bgPixels[i] = fgPixels[i] or (0xFF shl 24)
            } else if (a > 2) {
                val invA = 255 - a
                val fg = fgPixels[i]
                val b = bgPixels[i]
                val r = (((fg ushr 16) and 0xFF) * a + ((b ushr 16) and 0xFF) * invA) / 255
                val g = (((fg ushr 8) and 0xFF) * a + ((b ushr 8) and 0xFF) * invA) / 255
                val bl = ((fg and 0xFF) * a + (b and 0xFF) * invA) / 255
                bgPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
        bg.setPixels(bgPixels, 0, w, 0, 0, w, h)
        return bg
    }

    /**
     * Previews background removal on a single video timestamp (used for live scrubbing).
     */
    suspend fun previewFrameAtTime(
        context: Context,
        videoUri: Uri,
        timeMs: Long,
        config: VideoBgRemoveConfig,
        customBackdropBitmap: Bitmap? = null,
    ): Pair<Bitmap, Bitmap> = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        val rawFrame = try {
            retriever.setDataSource(context, videoUri)
            retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
                ?: error("Could not decode video frame.")
        } finally {
            runCatching { retriever.release() }
        }
        val scaled = scaleToAlignedDimensions(rawFrame, config.maxLongEdgePx.coerceAtMost(640))
        if (scaled !== rawFrame && !rawFrame.isRecycled) rawFrame.recycle()

        val mask = computeSingleMask(context, scaled, config.backend).first
        val matted = compositeFrame(scaled, mask, config, customBackdropBitmap)
        scaled to matted
    }

    /**
     * Full Video Background Removal Pipeline:
     * Decodes frames -> runs BEN3/MODNet ONNX or ML Kit Temporal Matting -> motion-adaptive temporal filter ->
     * composites over selected backdrop -> hardware H.264 MediaCodec Surface encoding -> lossless audio MediaMuxer.
     */
    suspend fun renderVideoBackgroundRemoved(
        context: Context,
        videoUri: Uri,
        outputFile: File,
        config: VideoBgRemoveConfig,
        customBackdropBitmap: Bitmap? = null,
        onProgress: (Float, String) -> Unit,
    ): VideoBgRenderResult = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        var ortEnv: OrtEnvironment? = null
        var ortSession: OrtSession? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            retriever.setDataSource(context, videoUri)
            val durationMs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5_000L)
                .coerceAtLeast(500L)
            val sampleFrame = retriever.getFrameAtTime(0L) ?: error("Could not decode first frame of video.")
            val alignedFirst = scaleToAlignedDimensions(sampleFrame, config.maxLongEdgePx)
            val outW = alignedFirst.width
            val outH = alignedFirst.height
            if (alignedFirst !== sampleFrame && !sampleFrame.isRecycled) sampleFrame.recycle()
            if (!alignedFirst.isRecycled) alignedFirst.recycle()

            // Try to initialize BEN3 or MODNet ONNX Runtime session if selected & installed
            var backendUsedLabel = "Instant Temporal AI (ML Kit + Motion-Adaptive Filter)"
            val modelId = when (config.backend) {
                VideoMattingBackend.BEN3_ONNX -> OpenSourceModelHub.ID_BEN3_MATTING_ONNX
                VideoMattingBackend.MODNET_ONNX -> OpenSourceModelHub.ID_MODNET_VIDEO_ONNX
                VideoMattingBackend.ON_DEVICE_TEMPORAL -> null
            }
            if (modelId != null && OpenSourceModelHub.isInstalled(context, modelId)) {
                val spec = OpenSourceModelHub.getSpec(modelId)!!
                val modelFile = OpenSourceModelHub.getModelTarget(context, spec)
                onProgress(0.03f, "Initializing ${spec.title} on ONNX Runtime...")
                ortEnv = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                }
                ortSession = ortEnv.createSession(modelFile.absolutePath, opts)
                backendUsedLabel = "${spec.title} (ONNX Runtime + Temporal Filter)"
            }

            val fps = config.targetFps.coerceIn(10, 30)
            val frameIntervalUs = 1_000_000L / fps
            val totalFrames = ((durationMs * fps) / 1000L).toInt().coerceIn(1, 30 * 120)

            // Configure H.264 hardware Surface encoder
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (outW * outH * 6).coerceIn(2_000_000, 12_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            // Probe original audio track so we can mux it cleanly after video finishes
            var audioExtractor: MediaExtractor? = null
            var audioTrackSrcIdx = -1
            var audioTrackFormat: MediaFormat? = null
            if (config.preserveAudio) {
                val ext = MediaExtractor()
                runCatching {
                    ext.setDataSource(context, videoUri, null)
                    for (i in 0 until ext.trackCount) {
                        val tf = ext.getTrackFormat(i)
                        val mime = tf.getString(MediaFormat.KEY_MIME) ?: ""
                        if (mime.startsWith("audio/")) {
                            audioTrackSrcIdx = i
                            audioTrackFormat = tf
                            break
                        }
                    }
                    if (audioTrackSrcIdx >= 0) {
                        ext.selectTrack(audioTrackSrcIdx)
                        audioExtractor = ext
                    } else {
                        ext.release()
                    }
                }.onFailure { ext.release() }
            }

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            val bufferInfo = MediaCodec.BufferInfo()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder!!.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder!!.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }

                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxVideoTrack = muxer!!.addTrack(encoder!!.outputFormat)
                            if (audioTrackFormat != null) {
                                muxAudioTrack = runCatching { muxer!!.addTrack(audioTrackFormat!!) }.getOrDefault(-1)
                            }
                            muxer!!.start()
                            muxerStarted = true
                        }

                        outIdx >= 0 -> {
                            val encoded = encoder!!.getOutputBuffer(outIdx)
                            if (encoded != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                muxer!!.writeSampleData(muxVideoTrack, encoded, bufferInfo)
                            }
                            encoder!!.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            var prevAlpha: ByteArray? = null
            var prevLuma: ByteArray? = null
            val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)

            for (fIdx in 0 until totalFrames) {
                val ptsUs = fIdx * frameIntervalUs
                val progress = 0.05f + 0.85f * (fIdx.toFloat() / totalFrames.toFloat())
                onProgress(progress, "Matting frame ${fIdx + 1}/$totalFrames ($backendUsedLabel)...")

                val raw = retriever.getFrameAtTime(ptsUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(ptsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val scaled = Bitmap.createScaledBitmap(raw, outW, outH, true)
                if (scaled !== raw && !raw.isRecycled) raw.recycle()

                val rawAlpha = if (ortEnv != null && ortSession != null) {
                    inferOnnxAlphaMask(ortEnv, ortSession, scaled)
                } else {
                    SubjectSegmentationEngine.detectAnySubject(scaled).combinedMask
                }
                val luma = computeFrameLuma(scaled)
                val temporalAlpha = blendTemporalAlpha(
                    currentAlpha = rawAlpha,
                    previousAlpha = prevAlpha,
                    currentLuma = luma,
                    previousLuma = prevLuma,
                    smoothingStrength = config.temporalSmoothing,
                )
                prevAlpha = temporalAlpha
                prevLuma = luma

                val composited = compositeFrame(scaled, temporalAlpha, config, customBackdropBitmap)
                if (!scaled.isRecycled) scaled.recycle()

                val surfCanvas = inputSurface.lockCanvas(null)
                try {
                    surfCanvas.drawBitmap(composited, 0f, 0f, drawPaint)
                } finally {
                    inputSurface.unlockCanvasAndPost(surfCanvas)
                }
                if (!composited.isRecycled) composited.recycle()

                drainEncoder(endOfStream = false)
            }

            onProgress(0.92f, "Finalizing H.264 stream & muxing audio...")
            drainEncoder(endOfStream = true)

            // Copy original audio samples intact
            if (muxerStarted && muxAudioTrack >= 0 && audioExtractor != null) {
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    val sampleSize = audioExtractor!!.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = audioExtractor!!.sampleTime.coerceAtLeast(0L)
                    audioInfo.flags = audioExtractor!!.sampleFlags
                    muxer!!.writeSampleData(muxAudioTrack, audioBuf, audioInfo)
                    audioExtractor!!.advance()
                }
            }
            runCatching { audioExtractor?.release() }

            onProgress(1f, "Video background removal complete!")
            VideoBgRenderResult(
                outputFile = outputFile,
                framesProcessed = totalFrames,
                width = outW,
                height = outH,
                durationMs = durationMs,
                backendUsed = backendUsedLabel,
            )
        } finally {
            runCatching { ortSession?.close() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { retriever.release() }
        }
    }

    private suspend fun computeSingleMask(
        context: Context,
        frame: Bitmap,
        backend: VideoMattingBackend,
    ): Pair<ByteArray, String> {
        val modelId = when (backend) {
            VideoMattingBackend.BEN3_ONNX -> OpenSourceModelHub.ID_BEN3_MATTING_ONNX
            VideoMattingBackend.MODNET_ONNX -> OpenSourceModelHub.ID_MODNET_VIDEO_ONNX
            VideoMattingBackend.ON_DEVICE_TEMPORAL -> null
        }
        if (modelId != null && OpenSourceModelHub.isInstalled(context, modelId)) {
            val spec = OpenSourceModelHub.getSpec(modelId)!!
            val modelFile = OpenSourceModelHub.getModelTarget(context, spec)
            val env = OrtEnvironment.getEnvironment()
            env.createSession(modelFile.absolutePath, OrtSession.SessionOptions()).use { session ->
                return inferOnnxAlphaMask(env, session, frame) to spec.title
            }
        }
        return SubjectSegmentationEngine.detectAnySubject(frame).combinedMask to "Instant Temporal AI"
    }

    private fun scaleToAlignedDimensions(src: Bitmap, maxLongEdge: Int): Bitmap {
        val longEdge = max(src.width, src.height).coerceAtLeast(1)
        val scale = if (longEdge > maxLongEdge) maxLongEdge.toFloat() / longEdge.toFloat() else 1f
        val w = (((src.width * scale).roundToInt() / 16) * 16).coerceAtLeast(160)
        val h = (((src.height * scale).roundToInt() / 16) * 16).coerceAtLeast(160)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    /**
     * Exact ready-to-run Video Background Remover CLI & BEN3 Python scripts for desktop GPU acceleration.
     */
    fun buildCliCommand(fileName: String, transparentMov: Boolean = false): String {
        val safeName = fileName.ifBlank { "input.mp4" }
        return if (transparentMov) {
            "pip install backgroundremover\nbackgroundremover -i \"$safeName\" -tv -o \"${safeName.substringBeforeLast('.')}_transparent.mov\""
        } else {
            "pip install backgroundremover\nbackgroundremover -i \"$safeName\" -tg -o \"${safeName.substringBeforeLast('.')}_greenscreen.mp4\""
        }
    }

    fun buildBen3PythonScript(fileName: String): String {
        val safeName = fileName.ifBlank { "input.mp4" }
        return """
            # BEN3 / BEN2 Temporal Video Matting (PramaLLC)
            # pip install torch torchvision ben2 opencv-python
            import torch
            from ben2 import BEN_Base
            device = torch.device('cuda' if torch.cuda.is_available() else 'cpu')
            model = BEN_Base.from_pretrained('PramaLLC/BEN2').to(device).eval()
            model.segment_video(
                video_path="$safeName",
                output_path=".",
                fps=0,
                refine_foreground=True,
                batch=2,
                print_frames_processed=True,
                webm=False,
                rgb_value=(0, 255, 0),
            )
        """.trimIndent()
    }
}
