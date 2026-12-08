package com.example.core.cutout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.pdf.PdfDocument
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CutoutBackdropCategory(val label: String) {
    ALL("All"),
    SOLIDS("Solids"),
    GRADIENTS("Gradients"),
    SPECIAL("Special"),
}

enum class CutoutAspectRatio(
    val id: String,
    val label: String,
    val ratio: Float?, // width / height, null for Original or Custom WxH
) {
    ORIGINAL("original", "Original", null),
    SQUARE_1_1("1_1", "1:1", 1f),
    PORTRAIT_4_5("4_5", "4:5", 4f / 5f),
    STORY_9_16("9_16", "9:16", 9f / 16f),
    WIDE_16_9("16_9", "16:9", 16f / 9f),
    CLASSIC_3_4("3_4", "3:4", 3f / 4f),
    LANDSCAPE_4_3("4_3", "4:3", 4f / 3f),
    BANNER_2_1("2_1", "2:1", 2f),
    CUSTOM_WH("custom", "Custom", null),
}

enum class CutoutResolutionPreset(
    val id: String,
    val label: String,
    val maxEdgePx: Int, // 0 = match source, -1 = custom exact WxH
) {
    SOURCE("source", "Source", 0),
    HD_1080("1080p", "1080p", 1080),
    QHD_1440("2k", "2K", 1440),
    UHD_4K("4k", "4K", 3840),
    CUSTOM_PX("custom", "Custom px", -1),
}

enum class CutoutFitMode(val id: String, val label: String) {
    CONTAIN("contain", "Fit Inside"),
    COVER("cover", "Fill Frame"),
    PADDED("padded", "Studio Margin"),
}

enum class CutoutExportFormat(
    val id: String,
    val label: String,
    val extension: String,
    val mimeType: String,
    val supportsAlpha: Boolean,
    val supportsQuality: Boolean,
) {
    PNG("png", "PNG", "png", "image/png", supportsAlpha = true, supportsQuality = false),
    JPG("jpg", "JPG", "jpg", "image/jpeg", supportsAlpha = false, supportsQuality = true),
    WEBP("webp", "WEBP", "webp", "image/webp", supportsAlpha = true, supportsQuality = true),
    WEBP_LOSSLESS("webp_lossless", "WEBP HD", "webp", "image/webp", supportsAlpha = true, supportsQuality = false),
    PDF("pdf", "PDF", "pdf", "application/pdf", supportsAlpha = false, supportsQuality = false),
}

data class CutoutExportConfig(
    val aspectRatio: CutoutAspectRatio = CutoutAspectRatio.ORIGINAL,
    val resolutionPreset: CutoutResolutionPreset = CutoutResolutionPreset.SOURCE,
    val customWidthPx: Int = 1080,
    val customHeightPx: Int = 1080,
    val fitMode: CutoutFitMode = CutoutFitMode.CONTAIN,
    val paddingFraction: Float = 0f,
    val exportFormat: CutoutExportFormat = CutoutExportFormat.PNG,
    val quality: Int = 92,
    val customColorArgb: Int = 0xFF6366F1.toInt(),
    val blurRadius: Int = 18,
)

object CutoutCanvasComposer {

    const val MIN_DIM_PX = 64
    const val MAX_DIM_PX = 4096

    /**
     * Deterministically computes the exact output pixel dimensions (width, height) from
     * source size + aspect ratio preset + resolution preset or custom WxH fields.
     */
    fun computeOutputDimensions(
        sourceW: Int,
        sourceH: Int,
        config: CutoutExportConfig,
    ): Pair<Int, Int> {
        val safeW = sourceW.coerceAtLeast(MIN_DIM_PX)
        val safeH = sourceH.coerceAtLeast(MIN_DIM_PX)

        if (config.aspectRatio == CutoutAspectRatio.CUSTOM_WH ||
            config.resolutionPreset == CutoutResolutionPreset.CUSTOM_PX
        ) {
            return config.customWidthPx.coerceIn(MIN_DIM_PX, MAX_DIM_PX) to
                config.customHeightPx.coerceIn(MIN_DIM_PX, MAX_DIM_PX)
        }

        val ratio = config.aspectRatio.ratio ?: (safeW.toFloat() / safeH.toFloat())
        val longEdge = when {
            config.resolutionPreset.maxEdgePx > 0 -> config.resolutionPreset.maxEdgePx
            else -> max(safeW, safeH)
        }.coerceIn(MIN_DIM_PX, MAX_DIM_PX)

        val outW: Int
        val outH: Int
        if (ratio >= 1f) {
            outW = longEdge
            outH = (longEdge / ratio).roundToInt().coerceIn(MIN_DIM_PX, MAX_DIM_PX)
        } else {
            outH = longEdge
            outW = (longEdge * ratio).roundToInt().coerceIn(MIN_DIM_PX, MAX_DIM_PX)
        }
        return outW to outH
    }

    /**
     * Parses a hex color string like "#FF5733" or "10B981" into an opaque ARGB Int.
     */
    fun parseHexColor(input: String): Int? {
        val cleaned = input.trim().removePrefix("#")
        return when (cleaned.length) {
            6 -> cleaned.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
            8 -> cleaned.toLongOrNull(16)?.toInt()
            else -> null
        }
    }

    fun formatHexColor(argb: Int): String =
        String.format("#%06X", argb and 0x00FFFFFF)

    /**
     * Renders the full framed cutout bitmap with any backdrop style (transparent, solid,
     * multi-stop gradient, blurred original photo, custom hex color, or custom gallery photo),
     * aspect ratio, padding, and resolution.
     */
    fun renderFramedCutout(
        source: Bitmap,
        cleanForegroundSource: Bitmap,
        alphaMask: ByteArray,
        backgroundStyle: CutoutBackgroundStyle,
        config: CutoutExportConfig,
        customBackdropBitmap: Bitmap? = null,
        autoCropSubject: Boolean = false,
        maxPreviewEdge: Int? = null,
        flattenTransparencyToWhite: Boolean = false,
    ): Bitmap {
        val (fullW, fullH) = computeOutputDimensions(source.width, source.height, config)
        val targetW: Int
        val targetH: Int
        if (maxPreviewEdge != null && max(fullW, fullH) > maxPreviewEdge) {
            val scale = maxPreviewEdge.toFloat() / max(fullW, fullH).toFloat()
            targetW = (fullW * scale).roundToInt().coerceAtLeast(MIN_DIM_PX)
            targetH = (fullH * scale).roundToInt().coerceAtLeast(MIN_DIM_PX)
        } else {
            targetW = fullW
            targetH = fullH
        }

        // Build transparent foreground bitmap from clean source + mask
        val rawFg = BackgroundRemovalEngine.composeResultBitmap(
            source = cleanForegroundSource,
            alphaMask = alphaMask,
            backgroundStyle = CutoutBackgroundStyle.TRANSPARENT,
        )
        val fgBitmap = if (autoCropSubject) {
            val cropped = SubjectSegmentationEngine.autoCropToSubjectBounds(rawFg, alphaMask, paddingPx = 8)
            if (cropped !== rawFg && !rawFg.isRecycled) rawFg.recycle()
            cropped
        } else {
            rawFg
        }

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 1. Draw Backdrop
        when (backgroundStyle) {
            CutoutBackgroundStyle.TRANSPARENT -> {
                if (flattenTransparencyToWhite) {
                    canvas.drawColor(Color.WHITE)
                }
            }

            CutoutBackgroundStyle.CUSTOM_COLOR -> {
                canvas.drawColor(config.customColorArgb or (0xFF shl 24))
            }

            CutoutBackgroundStyle.BLURRED_ORIGINAL -> {
                val blurred = createBlurredBitmap(source, radius = config.blurRadius.coerceIn(4, 30))
                drawCenterCropBitmap(canvas, blurred, targetW, targetH, paint)
                if (!blurred.isRecycled) blurred.recycle()
            }

            CutoutBackgroundStyle.CUSTOM_PHOTO -> {
                if (customBackdropBitmap != null && !customBackdropBitmap.isRecycled) {
                    drawCenterCropBitmap(canvas, customBackdropBitmap, targetW, targetH, paint)
                } else {
                    canvas.drawColor(0xFFF1F5F9.toInt())
                }
            }

            else -> {
                if (backgroundStyle.secondaryColor != null) {
                    val colors = if (backgroundStyle.tertiaryColor != null) {
                        intArrayOf(
                            backgroundStyle.primaryColor,
                            backgroundStyle.secondaryColor,
                            backgroundStyle.tertiaryColor,
                        )
                    } else {
                        intArrayOf(backgroundStyle.primaryColor, backgroundStyle.secondaryColor)
                    }
                    val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f,
                            0f,
                            targetW.toFloat(),
                            targetH.toFloat(),
                            colors,
                            null,
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), gradPaint)
                } else {
                    canvas.drawColor(backgroundStyle.primaryColor)
                }
            }
        }

        // 2. Place foreground subject according to fitMode & paddingFraction
        val effectivePadding = when (config.fitMode) {
            CutoutFitMode.PADDED -> config.paddingFraction.coerceAtLeast(0.08f)
            else -> config.paddingFraction.coerceIn(0f, 0.25f)
        }
        val padX = targetW * effectivePadding
        val padY = targetH * effectivePadding
        val availW = (targetW - padX * 2f).coerceAtLeast(16f)
        val availH = (targetH - padY * 2f).coerceAtLeast(16f)

        val fgW = fgBitmap.width.toFloat().coerceAtLeast(1f)
        val fgH = fgBitmap.height.toFloat().coerceAtLeast(1f)
        val scale = when (config.fitMode) {
            CutoutFitMode.COVER -> max(availW / fgW, availH / fgH)
            CutoutFitMode.CONTAIN, CutoutFitMode.PADDED -> min(availW / fgW, availH / fgH)
        }
        val drawW = fgW * scale
        val drawH = fgH * scale
        val left = (targetW - drawW) / 2f
        val top = (targetH - drawH) / 2f
        val dstRect = RectF(left, top, left + drawW, top + drawH)

        canvas.drawBitmap(fgBitmap, null, dstRect, paint)
        if (!fgBitmap.isRecycled) fgBitmap.recycle()

        return out
    }

    /**
     * Fast separable RGB box-blur (2 passes approximates Gaussian bokeh) on a downscaled copy
     * so blurred backdrops run in <25ms on device without RenderScript deprecation issues.
     */
    fun createBlurredBitmap(source: Bitmap, radius: Int = 16): Bitmap {
        val workMax = 320
        val scale = if (max(source.width, source.height) > workMax) {
            workMax.toFloat() / max(source.width, source.height).toFloat()
        } else {
            1f
        }
        val w = (source.width * scale).roundToInt().coerceAtLeast(8)
        val h = (source.height * scale).roundToInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source && !small.isRecycled) small.recycle()

        val r = (radius * scale * 1.4f).roundToInt().coerceIn(2, 24)
        val temp = IntArray(w * h)
        val out = IntArray(w * h)

        repeat(2) { pass ->
            val src = if (pass == 0) pixels else out
            boxBlurHorizontal(src, temp, w, h, r)
            boxBlurVertical(temp, out, w, h, r)
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(out, 0, w, 0, 0, w, h)
        }
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val kernel = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (k in -r..r) {
                val px = src[row + k.coerceIn(0, w - 1)]
                sumR += (px ushr 16) and 0xFF
                sumG += (px ushr 8) and 0xFF
                sumB += px and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (0xFF shl 24) or ((sumR / kernel) shl 16) or ((sumG / kernel) shl 8) or (sumB / kernel)
                val remPx = src[row + (x - r).coerceIn(0, w - 1)]
                val addPx = src[row + (x + r + 1).coerceIn(0, w - 1)]
                sumR += ((addPx ushr 16) and 0xFF) - ((remPx ushr 16) and 0xFF)
                sumG += ((addPx ushr 8) and 0xFF) - ((remPx ushr 8) and 0xFF)
                sumB += (addPx and 0xFF) - (remPx and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val kernel = 2 * r + 1
        for (x in 0 until w) {
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (k in -r..r) {
                val px = src[k.coerceIn(0, h - 1) * w + x]
                sumR += (px ushr 16) and 0xFF
                sumG += (px ushr 8) and 0xFF
                sumB += px and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((sumR / kernel) shl 16) or ((sumG / kernel) shl 8) or (sumB / kernel)
                val remPx = src[(y - r).coerceIn(0, h - 1) * w + x]
                val addPx = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
                sumR += ((addPx ushr 16) and 0xFF) - ((remPx ushr 16) and 0xFF)
                sumG += ((addPx ushr 8) and 0xFF) - ((remPx ushr 8) and 0xFF)
                sumB += (addPx and 0xFF) - (remPx and 0xFF)
            }
        }
    }

    private fun drawCenterCropBitmap(
        canvas: Canvas,
        bmp: Bitmap,
        targetW: Int,
        targetH: Int,
        paint: Paint,
    ) {
        val srcW = bmp.width.toFloat().coerceAtLeast(1f)
        val srcH = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = max(targetW / srcW, targetH / srcH)
        val cropW = (targetW / scale).roundToInt().coerceAtMost(bmp.width)
        val cropH = (targetH / scale).roundToInt().coerceAtMost(bmp.height)
        val left = ((bmp.width - cropW) / 2).coerceAtLeast(0)
        val top = ((bmp.height - cropH) / 2).coerceAtLeast(0)
        val srcRect = Rect(left, top, left + cropW, top + cropH)
        val dstRect = Rect(0, 0, targetW, targetH)
        canvas.drawBitmap(bmp, srcRect, dstRect, paint)
    }

    /**
     * Encodes the rendered bitmap to a temporary file in PNG, JPG, WEBP, WEBP Lossless, or PDF.
     */
    fun encodeToTempFile(
        context: Context,
        bitmap: Bitmap,
        format: CutoutExportFormat,
        quality: Int,
    ): File {
        val safeQuality = quality.coerceIn(50, 100)
        val temp = File(context.cacheDir, "cutout_${System.currentTimeMillis()}.${format.extension}")
        when (format) {
            CutoutExportFormat.PNG -> {
                FileOutputStream(temp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
            }

            CutoutExportFormat.JPG -> {
                FileOutputStream(temp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, safeQuality, out)
                    out.flush()
                }
            }

            CutoutExportFormat.WEBP -> {
                val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                FileOutputStream(temp).use { out ->
                    bitmap.compress(fmt, safeQuality, out)
                    out.flush()
                }
            }

            CutoutExportFormat.WEBP_LOSSLESS -> {
                val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSLESS
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                FileOutputStream(temp).use { out ->
                    bitmap.compress(fmt, 100, out)
                    out.flush()
                }
            }

            CutoutExportFormat.PDF -> {
                val doc = PdfDocument()
                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, 1).create()
                    val page = doc.startPage(pageInfo)
                    page.canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    doc.finishPage(page)
                    FileOutputStream(temp).use { out ->
                        doc.writeTo(out)
                        out.flush()
                    }
                } finally {
                    doc.close()
                }
            }
        }
        return temp
    }
}
