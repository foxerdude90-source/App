package com.example.core.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.FontRes
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import com.example.R
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.core.media.MediaStoreSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class AspectRatioPreset(
    val label: String,
    val width: Int,
    val height: Int,
) {
    VERTICAL_9_16("9:16 Reels", 1080, 1920),
    SQUARE_1_1("1:1 Square", 1080, 1080),
    PORTRAIT_4_5("4:5 Feed", 1080, 1350),
    LANDSCAPE_16_9("16:9 Wide", 1920, 1080),
}

enum class WatermarkPosition(val label: String, val shortLabel: String) {
    TOP_LEFT("Top Left", "TL"),
    TOP_CENTER("Top Center", "TC"),
    TOP_RIGHT("Top Right", "TR"),
    CENTER_LEFT("Mid Left", "ML"),
    CENTER("Center", "C"),
    CENTER_RIGHT("Mid Right", "MR"),
    BOTTOM_LEFT("Bottom Left", "BL"),
    BOTTOM_CENTER("Bottom Center", "BC"),
    BOTTOM_RIGHT("Bottom Right", "BR"),
}

enum class WatermarkMode(val label: String) {
    TEXT_ONLY("Text Only"),
    LOGO_ONLY("Logo Only"),
    LOGO_AND_TEXT("Logo + Text"),
}

enum class WatermarkStyle(val label: String, val description: String) {
    TRANSLUCENT_PILL("Translucent Pill", "Frosted glass badge"),
    SOLID_BADGE("Solid Badge", "Non-transparent opaque pill"),
    TRANSPARENT_GHOST("Transparent Text", "Translucent floating text"),
    SOLID_TEXT("Solid Text", "Non-transparent crisp text"),
    OUTLINE_HOLLOW("Hollow Outline", "Transparent fill, sharp stroke"),
    NEON_GLOW("Neon Glow", "Luminous radiant glow"),
    GLASS_BORDER("Glass Frame", "Frosted box + crisp border"),
    DIAGONAL_TILED("Diagonal Grid", "Full-frame repeating shield"),
}

enum class WatermarkFont(
    val label: String,
    @FontRes val fontResId: Int,
    val category: String,
) {
    PLUS_JAKARTA_SANS("Jakarta", R.font.plus_jakarta_sans, "Modern"),
    MONTSERRAT("Montserrat", R.font.montserrat, "Clean"),
    POPPINS("Poppins", R.font.poppins, "Geometric"),
    CINZEL("Cinzel", R.font.cinzel, "Luxury"),
    PLAYFAIR_DISPLAY("Playfair", R.font.playfair_display, "Editorial"),
    LORA("Lora", R.font.lora, "Serif"),
    BEBAS_NEUE("Bebas Neue", R.font.bebas_neue, "Cinema"),
    ANTON("Anton", R.font.anton, "Impact"),
    OSWALD("Oswald", R.font.oswald, "Tall"),
    ORBITRON("Orbitron", R.font.orbitron, "Cyber"),
    RIGHTEOUS("Righteous", R.font.righteous, "Retro"),
    PACIFICO("Pacifico", R.font.pacifico, "Script"),
    GREAT_VIBES("Great Vibes", R.font.great_vibes, "Calligraphy"),
    PERMANENT_MARKER("Marker", R.font.permanent_marker, "Brush"),
    BANGERS("Bangers", R.font.bangers, "Comic"),
    JETBRAINS_MONO("JetBrains", R.font.jetbrains_mono, "Mono"),
}

enum class WatermarkLogoShape(val label: String) {
    ORIGINAL("Original Alpha"),
    ROUNDED("Rounded"),
    CIRCLE("Circle"),
}

data class WatermarkColorOption(
    val name: String,
    val argb: Int,
)

val WatermarkTextColorPresets: List<WatermarkColorOption> = listOf(
    WatermarkColorOption("Pure White", 0xFFFFFFFF.toInt()),
    WatermarkColorOption("Obsidian", 0xFF0F172A.toInt()),
    WatermarkColorOption("Studio Gold", 0xFFFBBF24.toInt()),
    WatermarkColorOption("Electric Cyan", 0xFF22D3EE.toInt()),
    WatermarkColorOption("Coral Rose", 0xFFFB7185.toInt()),
    WatermarkColorOption("Indigo", 0xFF6366F1.toInt()),
    WatermarkColorOption("Mint Emerald", 0xFF34D399.toInt()),
    WatermarkColorOption("Violet", 0xFFC084FC.toInt()),
)

val WatermarkBadgeColorPresets: List<WatermarkColorOption> = listOf(
    WatermarkColorOption("Slate Dark", 0xFF0F172A.toInt()),
    WatermarkColorOption("Jet Black", 0xFF000000.toInt()),
    WatermarkColorOption("Pure White", 0xFFFFFFFF.toInt()),
    WatermarkColorOption("Deep Indigo", 0xFF312E81.toInt()),
    WatermarkColorOption("Crimson", 0xFF881337.toInt()),
    WatermarkColorOption("Forest", 0xFF064E3B.toInt()),
    WatermarkColorOption("Royal Gold", 0xFF78350F.toInt()),
)

data class WatermarkConfig(
    val text: String = "@ClipperStudio",
    val mode: WatermarkMode = WatermarkMode.TEXT_ONLY,
    val position: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val style: WatermarkStyle = WatermarkStyle.TRANSLUCENT_PILL,
    val font: WatermarkFont = WatermarkFont.PLUS_JAKARTA_SANS,
    val isBold: Boolean = true,
    val isItalic: Boolean = false,
    val letterSpacingEm: Float = 0.02f,
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val badgeColorArgb: Int = 0xFF0F172A.toInt(),
    val opacity: Float = 0.82f,
    val scaleFactor: Float = 1.0f,
    val rotationDegrees: Float = 0f,
    val marginFraction: Float = 0.045f,
    val shadowEnabled: Boolean = true,
    val logoUriString: String? = null,
    val logoOpacity: Float = 0.88f,
    val logoScaleFactor: Float = 1.0f,
    val logoShape: WatermarkLogoShape = WatermarkLogoShape.ORIGINAL,
    val logoAutoTransparentBg: Boolean = false,
    val logoMonochromeWhite: Boolean = false,
    val pillBackdrop: Boolean = true,
)

data class ForensicTrackReport(
    val fileName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val videoMime: String,
    val resolution: String,
    val frameRate: String,
    val bitrateLabel: String,
    val colorInfo: String,
    val keyframeIntervalMs: Long,
    val keyframeCountSampled: Int,
    val audioMime: String,
    val audioSampleRateHz: Int,
    val audioChannels: Int,
    val hasLocationMetadata: Boolean,
    val rawTrackCount: Int,
)

/**
 * Hardware-accelerated & native MediaExtractor/MediaMuxer/Canvas engine powering
 * all 10 Pro Lab Studio features with zero mocks or placeholders.
 */
object ProStudioEngine {

    // 1. Filmstrip thumbnail extraction for Precision Trimmer
    suspend fun extractFilmstripThumbnails(
        context: Context,
        videoUri: Uri,
        durationMs: Long,
        count: Int = 8,
    ): List<Bitmap> = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        val result = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, videoUri)
            val safeDur = durationMs.coerceAtLeast(1000L)
            for (i in 0 until count) {
                val timeUs = ((safeDur * i) / max(1, count - 1)) * 1000L
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val thumb = Bitmap.createScaledBitmap(raw, 120, 90, true)
                    if (thumb !== raw) raw.recycle()
                    result.add(thumb)
                }
            }
        } catch (_: Exception) {
            // Return whatever frames decoded cleanly
        } finally {
            retriever.release()
        }
        result
    }

    // 1. Precision Video Trimmer
    @OptIn(UnstableApi::class)
    suspend fun trimVideo(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit,
    ): File {
        val clippedItem = MediaItem.Builder()
            .setUri(inputUri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs.coerceAtLeast(0L))
                    .setEndPositionMs(endMs.coerceAtLeast(startMs + 250L))
                    .build()
            )
            .build()
        val edited = EditedMediaItem.Builder(clippedItem).build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build(),
            onProgress = onProgress,
        )
    }

    // 2. Speed Ramp & Slow-Mo / Time-Lapse
    @OptIn(UnstableApi::class)
    suspend fun changeVideoSpeed(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        speed: Float,
        preservePitch: Boolean,
        muteAudio: Boolean,
        onProgress: (Float) -> Unit,
    ): File {
        val clampedSpeed = speed.coerceIn(0.25f, 4.0f)
        val audioProcessors = mutableListOf<AudioProcessor>()
        if (!muteAudio) {
            val sonic = SonicAudioProcessor().apply {
                setSpeed(clampedSpeed)
                setPitch(if (preservePitch) 1.0f else clampedSpeed.coerceIn(0.5f, 2.0f))
            }
            audioProcessors.add(sonic)
        }
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
            .setRemoveAudio(muteAudio)
            .setEffects(Effects(audioProcessors, listOf(SpeedChangeEffect(clampedSpeed))))
            .build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build(),
            onProgress = onProgress,
        )
    }

    // 3. GPU Cinematic LUT & Color Grader
    @OptIn(UnstableApi::class)
    suspend fun exportColorGradedVideo(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        params: ColorGradeParams,
        onProgress: (Float) -> Unit,
    ): File {
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
            .setEffects(Effects(emptyList(), listOf(ColorGradeGlEffect(params))))
            .build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build(),
            onProgress = onProgress,
        )
    }

    // 4. Multi-Clip Video Merger / Stitcher
    @OptIn(UnstableApi::class)
    suspend fun mergeVideos(
        context: Context,
        clipUris: List<Uri>,
        outputFile: File,
        normalizeTo1080p: Boolean,
        onProgress: (Float) -> Unit,
    ): File {
        require(clipUris.size >= 2) { "Select at least 2 videos to merge." }
        val videoEffects: List<Effect> = if (normalizeTo1080p) {
            listOf(Presentation.createForHeight(1080))
        } else {
            emptyList()
        }
        val items = clipUris.map { uri ->
            EditedMediaItem.Builder(MediaItem.fromUri(uri))
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
        }
        val sequence = EditedMediaItemSequence.Builder(items).build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(sequence).build(),
            onProgress = onProgress,
        )
    }

    // 5. Social Aspect Ratio Reframer & Rotate/Flip
    @OptIn(UnstableApi::class)
    suspend fun reframeAndTransformVideo(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        aspectPreset: AspectRatioPreset,
        cropToFill: Boolean,
        rotationDegrees: Float,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        onProgress: (Float) -> Unit,
    ): File {
        val effects = mutableListOf<Effect>()
        val scaleX = if (flipHorizontal) -1f else 1f
        val scaleY = if (flipVertical) -1f else 1f
        if (rotationDegrees != 0f || flipHorizontal || flipVertical) {
            effects.add(
                ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees(rotationDegrees)
                    .setScale(scaleX, scaleY)
                    .build()
            )
        }
        val layoutMode = if (cropToFill) {
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        } else {
            Presentation.LAYOUT_SCALE_TO_FIT
        }
        effects.add(
            Presentation.createForWidthAndHeight(
                aspectPreset.width,
                aspectPreset.height,
                layoutMode,
            )
        )
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
            .setEffects(Effects(emptyList(), effects))
            .build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build(),
            onProgress = onProgress,
        )
    }

    // 6. Custom Brand Watermark Burner (Fonts, Transparent/Solid Styles & Transparent Logo Support)
    @OptIn(UnstableApi::class)
    suspend fun burnWatermarkIntoVideo(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        videoWidth: Int,
        videoHeight: Int,
        config: WatermarkConfig,
        onProgress: (Float) -> Unit,
    ): File {
        val canvasW = videoWidth.takeIf { it > 0 } ?: 1080
        val canvasH = videoHeight.takeIf { it > 0 } ?: 1920
        val preparedLogo = if (config.mode != WatermarkMode.TEXT_ONLY && !config.logoUriString.isNullOrBlank()) {
            loadPreparedLogoBitmap(context, Uri.parse(config.logoUriString), config)
        } else {
            null
        }
        val stampBitmap = renderWatermarkBitmap(
            width = canvasW,
            height = canvasH,
            config = config,
            context = context,
            logoBitmap = preparedLogo,
        )
        val overlay = object : BitmapOverlay() {
            override fun getBitmap(presentationTimeUs: Long): Bitmap = stampBitmap
        }
        return try {
            val edited = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
                .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(overlay)))))
                .build()
            runComposition(
                context = context,
                outputFile = outputFile,
                composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build(),
                onProgress = onProgress,
            )
        } finally {
            if (!stampBitmap.isRecycled) stampBitmap.recycle()
            if (preparedLogo != null && !preparedLogo.isRecycled) preparedLogo.recycle()
        }
    }

    /**
     * Decodes a user-selected logo image (PNG with native alpha, WebP, or JPG) and optionally
     * knocks out solid corner-connected backgrounds into true transparency, applies monochrome
     * white studio tinting, and clips to Original / Rounded / Circle.
     */
    suspend fun loadPreparedLogoBitmap(
        context: Context,
        logoUri: Uri,
        config: WatermarkConfig,
        maxDimensionPx: Int = 512,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val raw = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(logoUri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val maxRaw = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxRaw / (sample * 2) >= maxDimensionPx) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(logoUri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        val argb = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, true).also { raw.recycle() }
        val maxSide = max(argb.width, argb.height)
        val scaled = if (maxSide > maxDimensionPx) {
            val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
            val nw = (argb.width * ratio).roundToInt().coerceAtLeast(1)
            val nh = (argb.height * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(argb, nw, nh, true).also { if (it !== argb) argb.recycle() }
        } else {
            argb
        }
        processLogoTransparencyAndShape(
            source = scaled,
            autoTransparentBg = config.logoAutoTransparentBg,
            monochromeWhite = config.logoMonochromeWhite,
            shape = config.logoShape,
        ).also { processed ->
            if (processed !== scaled && !scaled.isRecycled) scaled.recycle()
        }
    }

    /**
     * Pure pixel-level transparent logo processor:
     * 1. Corner-seeded BFS background knock-out with feathered RGB distance matte (removes solid
     *    white, off-white, or black studio backgrounds without eroding inner foreground details).
     * 2. Optional pure-white monochrome stamp tint preserving original alpha channel.
     * 3. Optional Rounded / Circle alpha clipping.
     */
    fun processLogoTransparencyAndShape(
        source: Bitmap,
        autoTransparentBg: Boolean,
        monochromeWhite: Boolean,
        shape: WatermarkLogoShape,
    ): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val working = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        if (autoTransparentBg && w >= 4 && h >= 4) {
            val cornerIndices = intArrayOf(0, w - 1, (h - 1) * w, h * w - 1)
            var opaqueCorners = 0
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (idx in cornerIndices) {
                val c = pixels[idx]
                if (Color.alpha(c) > 200) {
                    opaqueCorners++
                    rSum += Color.red(c)
                    gSum += Color.green(c)
                    bSum += Color.blue(c)
                }
            }
            if (opaqueCorners >= 2) {
                val bgR = rSum / opaqueCorners
                val bgG = gSum / opaqueCorners
                val bgB = bSum / opaqueCorners
                val hardThresholdSq = 36 * 36 * 3
                val featherThresholdSq = 68 * 68 * 3
                val visited = BooleanArray(w * h)
                val queue = IntArray(w * h)
                var qHead = 0
                var qTail = 0

                fun enqueueIfBg(index: Int) {
                    if (visited[index]) return
                    val c = pixels[index]
                    val a = Color.alpha(c)
                    if (a < 24) {
                        visited[index] = true
                        queue[qTail++] = index
                        return
                    }
                    val dr = Color.red(c) - bgR
                    val dg = Color.green(c) - bgG
                    val db = Color.blue(c) - bgB
                    val distSq = dr * dr + dg * dg + db * db
                    if (distSq <= featherThresholdSq) {
                        visited[index] = true
                        if (distSq <= hardThresholdSq) {
                            pixels[index] = Color.argb(0, Color.red(c), Color.green(c), Color.blue(c))
                            queue[qTail++] = index
                        } else {
                            val t = (distSq - hardThresholdSq).toFloat() / (featherThresholdSq - hardThresholdSq).toFloat()
                            val newA = (a * t.coerceIn(0f, 1f)).roundToInt()
                            pixels[index] = Color.argb(newA, Color.red(c), Color.green(c), Color.blue(c))
                        }
                    }
                }

                for (x in 0 until w) {
                    enqueueIfBg(x)
                    enqueueIfBg((h - 1) * w + x)
                }
                for (y in 0 until h) {
                    enqueueIfBg(y * w)
                    enqueueIfBg(y * w + (w - 1))
                }
                while (qHead < qTail) {
                    val cur = queue[qHead++]
                    val cx = cur % w
                    val cy = cur / w
                    if (cx > 0) enqueueIfBg(cur - 1)
                    if (cx < w - 1) enqueueIfBg(cur + 1)
                    if (cy > 0) enqueueIfBg(cur - w)
                    if (cy < h - 1) enqueueIfBg(cur + w)
                }
            }
        }

        working.setPixels(pixels, 0, w, 0, 0, w, h)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (monochromeWhite) {
                colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            }
        }
        val clipPath = Path()
        when (shape) {
            WatermarkLogoShape.ORIGINAL -> Unit
            WatermarkLogoShape.ROUNDED -> {
                val radius = min(w, h) * 0.22f
                clipPath.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, Path.Direction.CW)
                canvas.clipPath(clipPath)
            }
            WatermarkLogoShape.CIRCLE -> {
                val r = min(w, h) * 0.5f
                clipPath.addCircle(w * 0.5f, h * 0.5f, r, Path.Direction.CW)
                canvas.clipPath(clipPath)
            }
        }
        canvas.drawBitmap(working, 0f, 0f, drawPaint)
        working.recycle()
        return out
    }

    private fun resolveWatermarkTypeface(context: Context?, config: WatermarkConfig): Typeface {
        val styleBits = when {
            config.isBold && config.isItalic -> Typeface.BOLD_ITALIC
            config.isBold -> Typeface.BOLD
            config.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val base = if (context != null) {
            try {
                ResourcesCompat.getFont(context, config.font.fontResId)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        } ?: Typeface.SANS_SERIF
        return Typeface.create(base, styleBits)
    }

    fun renderWatermarkBitmap(
        width: Int,
        height: Int,
        config: WatermarkConfig,
        context: Context? = null,
        logoBitmap: Bitmap? = null,
    ): Bitmap {
        val safeW = width.coerceAtLeast(64)
        val safeH = height.coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val effectiveStyle = if (!config.pillBackdrop && config.style == WatermarkStyle.TRANSLUCENT_PILL) {
            WatermarkStyle.TRANSPARENT_GHOST
        } else {
            config.style
        }

        val showText = config.mode != WatermarkMode.LOGO_ONLY
        val showLogo = config.mode != WatermarkMode.TEXT_ONLY && logoBitmap != null && !logoBitmap.isRecycled
        val label = config.text.trim().ifEmpty { if (showLogo) "" else "Clipper" }

        val minEdge = min(safeW, safeH).toFloat()
        val textSizePx = (minEdge * 0.044f * config.scaleFactor.coerceIn(0.5f, 2.4f)).coerceIn(18f, 180f)
        val baseAlpha = (config.opacity.coerceIn(0.10f, 1.0f) * 255f).roundToInt().coerceIn(25, 255)
        val textAlpha = when (effectiveStyle) {
            WatermarkStyle.SOLID_TEXT, WatermarkStyle.SOLID_BADGE -> 255
            WatermarkStyle.TRANSPARENT_GHOST -> (baseAlpha * 0.62f).roundToInt().coerceIn(22, 230)
            WatermarkStyle.DIAGONAL_TILED -> (baseAlpha * 0.34f).roundToInt().coerceIn(20, 170)
            else -> baseAlpha
        }
        val textR = Color.red(config.textColorArgb)
        val textG = Color.green(config.textColorArgb)
        val textB = Color.blue(config.textColorArgb)
        val badgeR = Color.red(config.badgeColorArgb)
        val badgeG = Color.green(config.badgeColorArgb)
        val badgeB = Color.blue(config.badgeColorArgb)

        val tf = resolveWatermarkTypeface(context, config)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(textAlpha, textR, textG, textB)
            textSize = textSizePx
            typeface = tf
            letterSpacing = config.letterSpacingEm.coerceIn(-0.04f, 0.35f)
            if (effectiveStyle == WatermarkStyle.OUTLINE_HOLLOW) {
                style = Paint.Style.STROKE
                strokeWidth = (textSizePx * 0.065f).coerceIn(1.5f, 6.5f)
                strokeJoin = Paint.Join.ROUND
            } else {
                style = Paint.Style.FILL
            }
            if (config.shadowEnabled && effectiveStyle != WatermarkStyle.NEON_GLOW && effectiveStyle != WatermarkStyle.DIAGONAL_TILED) {
                val shadowAlpha = (textAlpha * 0.72f).roundToInt().coerceIn(20, 210)
                setShadowLayer(textSizePx * 0.14f, 0f, textSizePx * 0.06f, Color.argb(shadowAlpha, 0, 0, 0))
            }
        }

        val fm = textPaint.fontMetrics
        val textW = if (showText && label.isNotEmpty()) textPaint.measureText(label) else 0f
        val textH = if (showText && label.isNotEmpty()) (fm.descent - fm.ascent) else 0f

        val logoTargetH = if (showLogo) {
            val baseLogo = if (config.mode == WatermarkMode.LOGO_ONLY) {
                minEdge * 0.15f * config.logoScaleFactor.coerceIn(0.45f, 2.2f)
            } else {
                (textH * 1.18f * config.logoScaleFactor.coerceIn(0.55f, 1.9f)).coerceAtLeast(minEdge * 0.045f)
            }
            baseLogo.coerceIn(24f, minEdge * 0.42f)
        } else {
            0f
        }
        val logoAspect = if (showLogo && logoBitmap != null && logoBitmap.height > 0) {
            logoBitmap.width.toFloat() / logoBitmap.height.toFloat()
        } else {
            1f
        }
        val logoTargetW = (logoTargetH * logoAspect).coerceIn(0f, safeW * 0.55f)
        val gapPx = if (showLogo && showText && label.isNotEmpty()) (textSizePx * 0.34f) else 0f

        val contentW = logoTargetW + gapPx + textW
        val contentH = max(logoTargetH, textH).coerceAtLeast(20f)
        val hasBox = effectiveStyle == WatermarkStyle.TRANSLUCENT_PILL ||
            effectiveStyle == WatermarkStyle.SOLID_BADGE ||
            effectiveStyle == WatermarkStyle.GLASS_BORDER
        val padX = if (hasBox) max(textSizePx * 0.52f, contentH * 0.36f) else textSizePx * 0.14f
        val padY = if (hasBox) max(textSizePx * 0.28f, contentH * 0.20f) else textSizePx * 0.10f
        val boxW = contentW + padX * 2f
        val boxH = contentH + padY * 2f

        val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            val effLogoOpacity = if (effectiveStyle == WatermarkStyle.DIAGONAL_TILED) {
                config.logoOpacity.coerceIn(0.10f, 1.0f) * 0.38f
            } else {
                config.logoOpacity.coerceIn(0.10f, 1.0f)
            }
            alpha = (effLogoOpacity * 255f).roundToInt().coerceIn(20, 255)
        }

        fun drawWatermarkUnitAt(originX: Float, originY: Float) {
            val rect = RectF(originX, originY, originX + boxW, originY + boxH)
            when (effectiveStyle) {
                WatermarkStyle.TRANSLUCENT_PILL -> {
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb((baseAlpha * 0.50f).roundToInt().coerceIn(24, 210), badgeR, badgeG, badgeB)
                    }
                    canvas.drawRoundRect(rect, boxH * 0.44f, boxH * 0.44f, bgPaint)
                }
                WatermarkStyle.SOLID_BADGE -> {
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(255, badgeR, badgeG, badgeB)
                    }
                    canvas.drawRoundRect(rect, boxH * 0.44f, boxH * 0.44f, bgPaint)
                }
                WatermarkStyle.GLASS_BORDER -> {
                    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb((baseAlpha * 0.24f).roundToInt().coerceIn(18, 120), badgeR, badgeG, badgeB)
                    }
                    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = (minEdge * 0.0028f).coerceIn(1.5f, 4f)
                        color = Color.argb((baseAlpha * 0.78f).roundToInt().coerceIn(40, 235), textR, textG, textB)
                    }
                    canvas.drawRoundRect(rect, boxH * 0.28f, boxH * 0.28f, fillPaint)
                    canvas.drawRoundRect(rect, boxH * 0.28f, boxH * 0.28f, strokePaint)
                }
                else -> Unit
            }

            var cursorX = originX + padX
            if (showLogo && logoBitmap != null) {
                val logoTop = originY + padY + (contentH - logoTargetH) * 0.5f
                val dst = RectF(cursorX, logoTop, cursorX + logoTargetW, logoTop + logoTargetH)
                canvas.drawBitmap(logoBitmap, null, dst, logoPaint)
                cursorX += logoTargetW + gapPx
            }

            if (showText && label.isNotEmpty()) {
                val baselineY = originY + padY + (contentH - textH) * 0.5f - fm.ascent
                if (effectiveStyle == WatermarkStyle.NEON_GLOW) {
                    val glowOuter = Paint(textPaint).apply {
                        clearShadowLayer()
                        color = Color.argb((textAlpha * 0.35f).roundToInt().coerceIn(25, 140), textR, textG, textB)
                        style = Paint.Style.STROKE
                        strokeWidth = (textSizePx * 0.18f).coerceIn(3f, 16f)
                        strokeJoin = Paint.Join.ROUND
                    }
                    val glowInner = Paint(textPaint).apply {
                        clearShadowLayer()
                        color = Color.argb((textAlpha * 0.62f).roundToInt().coerceIn(45, 190), textR, textG, textB)
                        style = Paint.Style.STROKE
                        strokeWidth = (textSizePx * 0.08f).coerceIn(1.5f, 8f)
                        strokeJoin = Paint.Join.ROUND
                    }
                    val coreWhite = Paint(textPaint).apply {
                        clearShadowLayer()
                        color = Color.argb(textAlpha, 255, 255, 255)
                        style = Paint.Style.FILL
                    }
                    canvas.drawText(label, cursorX, baselineY, glowOuter)
                    canvas.drawText(label, cursorX, baselineY, glowInner)
                    canvas.drawText(label, cursorX, baselineY, coreWhite)
                } else {
                    canvas.drawText(label, cursorX, baselineY, textPaint)
                }
            }
        }

        if (effectiveStyle == WatermarkStyle.DIAGONAL_TILED) {
            val angle = if (kotlin.math.abs(config.rotationDegrees) > 1f) config.rotationDegrees else -28f
            val stepX = (boxW * 1.48f).coerceAtLeast(minEdge * 0.34f)
            val stepY = (boxH * 2.85f).coerceAtLeast(minEdge * 0.22f)
            val diag = kotlin.math.hypot(safeW.toDouble(), safeH.toDouble()).toFloat()
            canvas.save()
            canvas.rotate(angle, safeW * 0.5f, safeH * 0.5f)
            var row = 0
            var y = -diag * 0.35f
            while (y < safeH + diag * 0.35f) {
                val stagger = if (row % 2 == 1) stepX * 0.5f else 0f
                var x = -diag * 0.35f + stagger
                while (x < safeW + diag * 0.35f) {
                    drawWatermarkUnitAt(x, y)
                    x += stepX
                }
                y += stepY
                row++
            }
            canvas.restore()
            return bmp
        }

        val margin = minEdge * config.marginFraction.coerceIn(0.015f, 0.14f)
        val left = when (config.position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.CENTER_LEFT, WatermarkPosition.BOTTOM_LEFT -> margin
            WatermarkPosition.TOP_CENTER, WatermarkPosition.CENTER, WatermarkPosition.BOTTOM_CENTER -> (safeW - boxW) * 0.5f
            WatermarkPosition.TOP_RIGHT, WatermarkPosition.CENTER_RIGHT, WatermarkPosition.BOTTOM_RIGHT -> safeW - margin - boxW
        }.coerceIn(4f, (safeW - boxW - 4f).coerceAtLeast(4f))

        val top = when (config.position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_CENTER, WatermarkPosition.TOP_RIGHT -> margin
            WatermarkPosition.CENTER_LEFT, WatermarkPosition.CENTER, WatermarkPosition.CENTER_RIGHT -> (safeH - boxH) * 0.5f
            WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_CENTER, WatermarkPosition.BOTTOM_RIGHT -> safeH - margin - boxH
        }.coerceIn(4f, (safeH - boxH - 4f).coerceAtLeast(4f))

        canvas.save()
        if (kotlin.math.abs(config.rotationDegrees) > 0.25f) {
            canvas.rotate(config.rotationDegrees, left + boxW * 0.5f, top + boxH * 0.5f)
        }
        drawWatermarkUnitAt(left, top)
        canvas.restore()
        return bmp
    }

    // 7. Pro Audio DSP Booster, Limiter & Fade
    @OptIn(UnstableApi::class)
    suspend fun processVideoAudioDsp(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        config: AudioDspConfig,
        onProgress: (Float) -> Unit,
    ): File {
        val processors = if (config.muteAudio) emptyList() else listOf(ProAudioDspProcessor(config))
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
            .setRemoveAudio(config.muteAudio)
            .setEffects(Effects(processors, emptyList()))
            .build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build(),
            onProgress = onProgress,
        )
    }

    // 8A. Exact-Millisecond Still Frame Grabber
    suspend fun extractFrameAtMs(
        context: Context,
        videoUri: Uri,
        positionMs: Long,
    ): Bitmap? = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, videoUri)
            retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    // 8B. High-Res Timestamped Storyboard Contact Sheet Grid (3x3 or 4x4)
    suspend fun generateContactSheet(
        context: Context,
        videoUri: Uri,
        durationMs: Long,
        gridSize: Int = 3,
    ): Bitmap = withContext(Dispatchers.Default) {
        val cols = gridSize.coerceIn(2, 4)
        val rows = cols
        val totalCells = cols * rows
        val cellW = 480
        val cellH = 270
        val gap = 12
        val headerH = 68
        val sheetW = cols * cellW + (cols + 1) * gap
        val sheetH = headerH + rows * cellH + (rows + 1) * gap

        val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(15, 23, 42))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            "Clipper Storyboard • ${cols}×${rows} Contact Sheet (${MediaStoreSaver.formatDurationMs(durationMs)})",
            gap.toFloat(),
            44f,
            titlePaint,
        )

        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(185, 15, 23, 42) }
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.MONOSPACE
        }

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, videoUri)
            val safeDur = durationMs.coerceAtLeast(1000L)
            for (idx in 0 until totalCells) {
                val r = idx / cols
                val c = idx % cols
                val timeMs = (safeDur * idx) / max(1, totalCells - 1)
                val frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val left = gap + c * (cellW + gap)
                val top = headerH + gap + r * (cellH + gap)
                val dstRect = RectF(left.toFloat(), top.toFloat(), (left + cellW).toFloat(), (top + cellH).toFloat())
                if (frame != null) {
                    canvas.drawBitmap(frame, null, dstRect, null)
                    frame.recycle()
                }
                val ts = MediaStoreSaver.formatDurationMs(timeMs)
                val tw = badgeText.measureText(ts)
                canvas.drawRoundRect(
                    RectF(left + 10f, top + cellH - 36f, left + 26f + tw, top + cellH - 8f),
                    8f,
                    8f,
                    badgeBg,
                )
                canvas.drawText(ts, left + 18f, top + cellH - 15f, badgeText)
            }
        } finally {
            retriever.release()
        }
        sheet
    }

    // 9. Seamless Video Looper / Repeater
    @OptIn(UnstableApi::class)
    suspend fun createLoopedVideo(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        repeatCount: Int,
        speed: Float,
        muteAudio: Boolean,
        onProgress: (Float) -> Unit,
    ): File {
        val count = repeatCount.coerceIn(2, 5)
        val clampedSpeed = speed.coerceIn(0.5f, 3.0f)
        val items = List(count) {
            val videoEffects: List<Effect> = if (clampedSpeed != 1.0f) {
                listOf(SpeedChangeEffect(clampedSpeed))
            } else {
                emptyList()
            }
            val audioProcessors: List<AudioProcessor> = if (!muteAudio && clampedSpeed != 1.0f) {
                listOf(SonicAudioProcessor().apply { setSpeed(clampedSpeed) })
            } else {
                emptyList()
            }
            EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
                .setRemoveAudio(muteAudio)
                .setEffects(Effects(audioProcessors, videoEffects))
                .build()
        }
        val sequence = EditedMediaItemSequence.Builder(items).build()
        return runComposition(
            context = context,
            outputFile = outputFile,
            composition = Composition.Builder(sequence).build(),
            onProgress = onProgress,
        )
    }

    // 10A. Deep Forensic Media Stream Inspector
    suspend fun inspectMediaForensics(
        context: Context,
        videoUri: Uri,
        fileName: String,
        sizeBytes: Long,
    ): ForensicTrackReport = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        val retriever = MediaMetadataRetriever()
        var videoMime = "None"
        var width = 0
        var height = 0
        var fps = 0f
        var bitrateBps = 0L
        var durationMs = 0L
        var colorInfo = "Standard SDR"
        var audioMime = "None"
        var sampleRate = 0
        var channels = 0
        var hasLocation = false
        var keyframeIntervalMs = 0L
        var keyframeCount = 0
        var trackCount = 0

        try {
            retriever.setDataSource(context, videoUri)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            hasLocation = !retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION).isNullOrBlank()
        } catch (_: Exception) {
            // Keep partial
        } finally {
            retriever.release()
        }

        try {
            extractor.setDataSource(context, videoUri, null)
            trackCount = extractor.trackCount
            var videoTrackIndex = -1
            for (i in 0 until trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrackIndex == -1) {
                    videoTrackIndex = i
                    videoMime = mime
                    if (fmt.containsKey(MediaFormat.KEY_WIDTH)) width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                    if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fps = try {
                            fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                        } catch (_: Exception) {
                            fmt.getFloat(MediaFormat.KEY_FRAME_RATE)
                        }
                    }
                    val std = if (fmt.containsKey(MediaFormat.KEY_COLOR_STANDARD)) fmt.getInteger(MediaFormat.KEY_COLOR_STANDARD) else -1
                    val transfer = if (fmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) fmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else -1
                    colorInfo = describeColorSpace(std, transfer)
                } else if (mime.startsWith("audio/") && audioMime == "None") {
                    audioMime = mime
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }

            // Measure real GOP / keyframe interval by scanning sync frames in the first 300 packets
            if (videoTrackIndex >= 0) {
                extractor.selectTrack(videoTrackIndex)
                var prevSyncUs = -1L
                var deltaSumUs = 0L
                var deltaCount = 0
                var scanned = 0
                while (scanned < 400) {
                    val sampleTime = extractor.sampleTime
                    if (sampleTime < 0L) break
                    val flags = extractor.sampleFlags
                    if ((flags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        keyframeCount++
                        if (prevSyncUs >= 0L && sampleTime > prevSyncUs) {
                            deltaSumUs += (sampleTime - prevSyncUs)
                            deltaCount++
                        }
                        prevSyncUs = sampleTime
                    }
                    if (!extractor.advance()) break
                    scanned++
                }
                if (deltaCount > 0) {
                    keyframeIntervalMs = (deltaSumUs / deltaCount) / 1000L
                }
            }
        } catch (_: Exception) {
            // Keep extracted metadata
        } finally {
            extractor.release()
        }

        ForensicTrackReport(
            fileName = fileName,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            videoMime = videoMime,
            resolution = if (width > 0 && height > 0) "${width}×${height}" else "Unknown",
            frameRate = if (fps > 0f) String.format(java.util.Locale.US, "%.2f fps", fps) else "Variable",
            bitrateLabel = if (bitrateBps > 0L) String.format(java.util.Locale.US, "%.2f Mbps", bitrateBps / 1_000_000f) else "Unknown",
            colorInfo = colorInfo,
            keyframeIntervalMs = keyframeIntervalMs,
            keyframeCountSampled = keyframeCount,
            audioMime = audioMime,
            audioSampleRateHz = sampleRate,
            audioChannels = channels,
            hasLocationMetadata = hasLocation,
            rawTrackCount = trackCount,
        )
    }

    // 10B. Lossless Privacy Metadata Stripper (clean container remux dropping GPS/EXIF/camera atoms)
    suspend fun stripMetadataLosslessRemux(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (outputFile.exists()) outputFile.delete()
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, inputUri, null)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = LinkedHashMap<Int, Int>()
            var maxDurationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    val dstIdx = muxer.addTrack(fmt)
                    trackMap[i] = dstIdx
                    extractor.selectTrack(i)
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        maxDurationUs = max(maxDurationUs, fmt.getLong(MediaFormat.KEY_DURATION))
                    }
                }
            }
            require(trackMap.isNotEmpty()) { "No compatible video or audio tracks found to remux." }

            // Preserve orientation rotation hint if present (without copying GPS/location metadata!)
            val retriever = MediaMetadataRetriever()
            val rotation = try {
                retriever.setDataSource(context, inputUri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            } catch (_: Exception) {
                0
            } finally {
                retriever.release()
            }
            if (rotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(rotation)
            }

            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val srcTrack = extractor.sampleTrackIndex
                if (srcTrack < 0) break
                val dstTrack = trackMap[srcTrack]
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (dstTrack != null) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstTrack, buffer, info)
                    if (maxDurationUs > 0L) {
                        onProgress((info.presentationTimeUs.toFloat() / maxDurationUs.toFloat()).coerceIn(0f, 0.99f))
                    }
                }
                extractor.advance()
            }
            onProgress(1f)
            outputFile
        } finally {
            try {
                muxer?.stop()
                muxer?.release()
            } catch (_: Exception) {
                // Ignore
            }
            extractor.release()
        }
    }

    private fun describeColorSpace(standard: Int, transfer: Int): String {
        val stdLabel = when (standard) {
            MediaFormat.COLOR_STANDARD_BT709 -> "BT.709 HD"
            MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020 UHD"
            MediaFormat.COLOR_STANDARD_BT601_NTSC, MediaFormat.COLOR_STANDARD_BT601_PAL -> "BT.601 SD"
            else -> "Standard SDR"
        }
        val trLabel = when (transfer) {
            MediaFormat.COLOR_TRANSFER_HLG -> "HLG HDR"
            MediaFormat.COLOR_TRANSFER_ST2084 -> "PQ HDR10"
            MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
            else -> ""
        }
        return if (trLabel.isNotEmpty()) "$stdLabel ($trLabel)" else stdLabel
    }

    @OptIn(UnstableApi::class)
    private suspend fun runComposition(
        context: Context,
        outputFile: File,
        composition: Composition,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.Main) {
        if (outputFile.exists()) outputFile.delete()
        outputFile.parentFile?.mkdirs()

        suspendCancellableCoroutine { continuation ->
            val handler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var finished = false
            var transformerRef: Transformer? = null

            val pollRunnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    val t = transformerRef ?: return
                    val state = t.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.99f))
                    }
                    handler.postDelayed(this, 100L)
                }
            }

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    handler.removeCallbacks(pollRunnable)
                    onProgress(1f)
                    if (continuation.isActive) continuation.resume(outputFile)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    finished = true
                    handler.removeCallbacks(pollRunnable)
                    if (continuation.isActive) continuation.resumeWithException(exportException)
                }
            }

            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(listener)
                .build()
            transformerRef = transformer

            continuation.invokeOnCancellation {
                finished = true
                handler.removeCallbacks(pollRunnable)
                handler.post { transformer.cancel() }
            }

            try {
                transformer.start(composition, outputFile.absolutePath)
                handler.postDelayed(pollRunnable, 100L)
            } catch (t: Throwable) {
                finished = true
                handler.removeCallbacks(pollRunnable)
                if (continuation.isActive) continuation.resumeWithException(t)
            }
        }
    }
}
