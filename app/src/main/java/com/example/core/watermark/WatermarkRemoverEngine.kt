package com.example.core.watermark

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class WatermarkMediaType(val label: String) {
    IMAGE("Image"),
    VIDEO("Video"),
}

enum class WatermarkRemovalMode(
    val label: String,
    val subtitle: String,
) {
    SMART_INPAINT(
        "Smart Inpaint",
        "PDE diffusion + donor texture transfer (best for photos & AI videos)",
    ),
    SEMI_TRANSPARENT(
        "Translucent De-Blend",
        "Reverse alpha-blend recovery (Gemini sparkle, Veo, Google Flow, TikTok)",
    ),
    EDGE_SMOOTH(
        "Edge Smooth",
        "Fast directional boundary fill (clean gradients, skies & anime)",
    ),
}

enum class AiWatermarkPreset(
    val label: String,
    val description: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val recommendedMode: WatermarkRemovalMode,
) {
    GEMINI_SPARKLE(
        label = "Gemini / Imagen",
        description = "Bottom-right AI sparkle icon",
        left = 0.87f,
        top = 0.87f,
        right = 0.99f,
        bottom = 0.99f,
        recommendedMode = WatermarkRemovalMode.SEMI_TRANSPARENT,
    ),
    GOOGLE_FLOW_VEO(
        label = "Google Flow / Veo",
        description = "Bottom-right Veo / Flow badge",
        left = 0.76f,
        top = 0.89f,
        right = 0.99f,
        bottom = 0.985f,
        recommendedMode = WatermarkRemovalMode.SMART_INPAINT,
    ),
    SORA_KLING(
        label = "Sora / Kling / Runway",
        description = "Bottom-right wide AI video tag",
        left = 0.72f,
        top = 0.87f,
        right = 0.99f,
        bottom = 0.985f,
        recommendedMode = WatermarkRemovalMode.SMART_INPAINT,
    ),
    TIKTOK_CORNER(
        label = "Top-Left / Social",
        description = "Upper-left handle watermark",
        left = 0.015f,
        top = 0.025f,
        right = 0.30f,
        bottom = 0.11f,
        recommendedMode = WatermarkRemovalMode.SEMI_TRANSPARENT,
    ),
    BOTTOM_LEFT_TAG(
        label = "Bottom-Left Tag",
        description = "Lower-left creator watermark",
        left = 0.015f,
        top = 0.88f,
        right = 0.32f,
        bottom = 0.98f,
        recommendedMode = WatermarkRemovalMode.SMART_INPAINT,
    ),
    BOTTOM_BANNER(
        label = "Bottom Strip",
        description = "Bottom-center watermark or credit",
        left = 0.22f,
        top = 0.89f,
        right = 0.78f,
        bottom = 0.985f,
        recommendedMode = WatermarkRemovalMode.SMART_INPAINT,
    ),
}

data class WatermarkRegion(
    val id: String = UUID.randomUUID().toString(),
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String = "Region",
) {
    val width: Float get() = (right - left).coerceAtLeast(MIN_SIZE)
    val height: Float get() = (bottom - top).coerceAtLeast(MIN_SIZE)

    fun clamped(): WatermarkRegion {
        val l = left.coerceIn(0f, 1f - MIN_SIZE)
        val t = top.coerceIn(0f, 1f - MIN_SIZE)
        val r = right.coerceIn(l + MIN_SIZE, 1f)
        val b = bottom.coerceIn(t + MIN_SIZE, 1f)
        return copy(left = l, top = t, right = r, bottom = b)
    }

    companion object {
        const val MIN_SIZE = 0.03f
    }
}

data class WatermarkMediaInfo(
    val uri: Uri,
    val displayName: String,
    val mediaType: WatermarkMediaType,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val sourceBitrateBps: Int = 0,
    val frameRate: Int = 30,
    val sizeBytes: Long = 0L,
)

/**
 * Real on-device Watermark Remover Engine for both Images and Videos.
 *
 * - Images: Full-resolution bit-exact reconstruction (pixels outside mask are untouched;
 *   inside mask uses SOR Laplace PDE + donor patch high-frequency texture synthesis or
 *   reverse alpha-blend recovery) exported as lossless PNG.
 * - Videos: Hardware OpenGL ES 2.0 Media3 [WatermarkRemovalGlEffect] locked to exact 1:1
 *   input resolution, untouched audio track, and >= 1.25x source bitrate for visually
 *   lossless output with zero codec errors.
 */
object WatermarkRemoverEngine {

    /**
     * Computes a visually lossless target video bitrate matching or exceeding source bitrate
     * while staying within safe hardware H.264/HEVC encoder limits.
     */
    fun computeLosslessTargetBitrate(
        width: Int,
        height: Int,
        sourceBitrateBps: Int,
        frameRate: Int = 30,
    ): Int {
        val pixels = width.coerceAtLeast(320).toLong() * height.coerceAtLeast(240).toLong()
        val fpsScale = (frameRate.coerceIn(24, 60) / 30.0)
        val resolutionFloor = when {
            pixels >= 3840L * 2160L -> (38_000_000 * fpsScale).roundToInt()
            pixels >= 2560L * 1440L -> (24_000_000 * fpsScale).roundToInt()
            pixels >= 1920L * 1080L -> (14_000_000 * fpsScale).roundToInt()
            pixels >= 1280L * 720L -> (9_000_000 * fpsScale).roundToInt()
            else -> (5_500_000 * fpsScale).roundToInt()
        }
        val boostedSource = if (sourceBitrateBps > 0) {
            (sourceBitrateBps * 1.25).roundToInt()
        } else {
            resolutionFloor
        }
        return max(resolutionFloor, boostedSource).coerceIn(4_000_000, 65_000_000)
    }

    /**
     * Pure CPU full-resolution watermark remover matching our GPU shader architecture,
     * upgraded with multi-iteration SOR Laplace PDE diffusion + donor texture transfer.
     *
     * Guarantee: Every pixel strictly outside [regions] is bit-for-bit identical to [source].
     */
    fun removeWatermarkFromBitmap(
        source: Bitmap,
        regions: List<WatermarkRegion>,
        mode: WatermarkRemovalMode = WatermarkRemovalMode.SMART_INPAINT,
        featherStrength: Float = 0.012f,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val outPixels = srcPixels.copyOf()

        if (regions.isEmpty() || w < 4 || h < 4) {
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(outPixels, 0, w, 0, 0, w, h)
            }
        }

        val clampedFeather = featherStrength.coerceIn(0.002f, 0.04f)
        for (rawRegion in regions) {
            val region = rawRegion.clamped()
            val x0 = (region.left * w).roundToInt().coerceIn(0, w - 1)
            val y0 = (region.top * h).roundToInt().coerceIn(0, h - 1)
            val x1 = (region.right * w).roundToInt().coerceIn(x0 + 1, w)
            val y1 = (region.bottom * h).roundToInt().coerceIn(y0 + 1, h)
            inpaintSingleBoxInPlace(
                pixels = outPixels,
                imgW = w,
                imgH = h,
                x0 = x0,
                y0 = y0,
                x1 = x1,
                y1 = y1,
                mode = mode,
                featherStrength = clampedFeather,
            )
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, w, 0, 0, w, h)
        }
    }

    private fun inpaintSingleBoxInPlace(
        pixels: IntArray,
        imgW: Int,
        imgH: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        mode: WatermarkRemovalMode,
        featherStrength: Float,
    ) {
        val bw = (x1 - x0).coerceAtLeast(1)
        val bh = (y1 - y0).coerceAtLeast(1)
        val pad = max(2, min(5, min(bw, bh) / 10))

        val sxL = (x0 - pad).coerceAtLeast(0)
        val sxR = (x1 + pad - 1).coerceAtMost(imgW - 1)
        val syT = (y0 - pad).coerceAtLeast(0)
        val syB = (y1 + pad - 1).coerceAtMost(imgH - 1)

        val hasL = x0 >= 2
        val hasR = x1 <= imgW - 2
        val hasT = y0 >= 2
        val hasB = y1 <= imgH - 2

        val availL = if (hasL) 1f else 0f
        val availR = if (hasR) 1f else 0f
        val availT = if (hasT) 1f else 0f
        val availB = if (hasB) 1f else 0f

        // 1. Pre-sample 3-tap median clean boundary strips to reject logo anti-alias halos
        val leftR = FloatArray(bh)
        val leftG = FloatArray(bh)
        val leftB = FloatArray(bh)
        val rightR = FloatArray(bh)
        val rightG = FloatArray(bh)
        val rightB = FloatArray(bh)
        for (dy in 0 until bh) {
            val y = y0 + dy
            val cL = sampleMedian3Vertical(pixels, imgW, imgH, sxL, y)
            leftR[dy] = ((cL ushr 16) and 0xFF).toFloat()
            leftG[dy] = ((cL ushr 8) and 0xFF).toFloat()
            leftB[dy] = (cL and 0xFF).toFloat()

            val cR = sampleMedian3Vertical(pixels, imgW, imgH, sxR, y)
            rightR[dy] = ((cR ushr 16) and 0xFF).toFloat()
            rightG[dy] = ((cR ushr 8) and 0xFF).toFloat()
            rightB[dy] = (cR and 0xFF).toFloat()
        }

        val topR = FloatArray(bw)
        val topG = FloatArray(bw)
        val topB = FloatArray(bw)
        val botR = FloatArray(bw)
        val botG = FloatArray(bw)
        val botB = FloatArray(bw)
        for (dx in 0 until bw) {
            val x = x0 + dx
            val cT = sampleMedian3Horizontal(pixels, imgW, imgH, x, syT)
            topR[dx] = ((cT ushr 16) and 0xFF).toFloat()
            topG[dx] = ((cT ushr 8) and 0xFF).toFloat()
            topB[dx] = (cT and 0xFF).toFloat()

            val cB = sampleMedian3Horizontal(pixels, imgW, imgH, x, syB)
            botR[dx] = ((cB ushr 16) and 0xFF).toFloat()
            botG[dx] = ((cB ushr 8) and 0xFF).toFloat()
            botB[dx] = (cB and 0xFF).toFloat()
        }

        val cTL = pixels[syT * imgW + sxL]
        val cTR = pixels[syT * imgW + sxR]
        val cBL = pixels[syB * imgW + sxL]
        val cBR = pixels[syB * imgW + sxR]
        val tlR = ((cTL ushr 16) and 0xFF).toFloat()
        val tlG = ((cTL ushr 8) and 0xFF).toFloat()
        val tlB = (cTL and 0xFF).toFloat()
        val trR = ((cTR ushr 16) and 0xFF).toFloat()
        val trG = ((cTR ushr 8) and 0xFF).toFloat()
        val trB = (cTR and 0xFF).toFloat()
        val blR = ((cBL ushr 16) and 0xFF).toFloat()
        val blG = ((cBL ushr 8) and 0xFF).toFloat()
        val blB = (cBL and 0xFF).toFloat()
        val brR = ((cBR ushr 16) and 0xFF).toFloat()
        val brG = ((cBR ushr 8) and 0xFF).toFloat()
        val brB = (cBR and 0xFF).toFloat()

        // 2. Initialize interior grid with Edge-Adaptive Harmonic + Coons Patch estimate
        val gridR = FloatArray(bw * bh)
        val gridG = FloatArray(bw * bh)
        val gridB = FloatArray(bw * bh)
        val allSidesAvailable = hasL && hasR && hasT && hasB

        for (dy in 0 until bh) {
            val v = (dy + 0.5f) / bh.toFloat()
            val dT = max(v, 0.025f)
            val dB = max(1f - v, 0.025f)
            val rowOff = dy * bw
            for (dx in 0 until bw) {
                val u = (dx + 0.5f) / bw.toFloat()
                val dL = max(u, 0.025f)
                val dR = max(1f - u, 0.025f)

                val diffH = (abs(leftR[dy] - rightR[dy]) + abs(leftG[dy] - rightG[dy]) + abs(leftB[dy] - rightB[dy])) / 765f
                val diffV = (abs(topR[dx] - botR[dx]) + abs(topG[dx] - botG[dx]) + abs(topB[dx] - botB[dx])) / 765f
                val cohH = 1f / (0.04f + diffH * 3f)
                val cohV = 1f / (0.04f + diffV * 3f)

                val wL = (availL * cohH) / (dL * dL)
                val wR = (availR * cohH) / (dR * dR)
                val wT = (availT * cohV) / (dT * dT)
                val wB = (availB * cohV) / (dB * dB)
                val wTL = (availL * availT * 0.45f) / (dL * dL + dT * dT)
                val wTR = (availR * availT * 0.45f) / (dR * dR + dT * dT)
                val wBL = (availL * availB * 0.45f) / (dL * dL + dB * dB)
                val wBR = (availR * availB * 0.45f) / (dR * dR + dB * dB)
                val wSum = (wL + wR + wT + wB + wTL + wTR + wBL + wBR).coerceAtLeast(1e-4f)

                var r = (leftR[dy] * wL + rightR[dy] * wR + topR[dx] * wT + botR[dx] * wB +
                    tlR * wTL + trR * wTR + blR * wBL + brR * wBR) / wSum
                var g = (leftG[dy] * wL + rightG[dy] * wR + topG[dx] * wT + botG[dx] * wB +
                    tlG * wTL + trG * wTR + blG * wBL + brG * wBR) / wSum
                var b = (leftB[dy] * wL + rightB[dy] * wR + topB[dx] * wT + botB[dx] * wB +
                    tlB * wTL + trB * wTR + blB * wBL + brB * wBR) / wSum

                if (allSidesAvailable) {
                    val cR = (leftR[dy] * (1f - u) + rightR[dy] * u) +
                        (topR[dx] * (1f - v) + botR[dx] * v) -
                        ((tlR * (1f - u) + trR * u) * (1f - v) + (blR * (1f - u) + brR * u) * v)
                    val cG = (leftG[dy] * (1f - u) + rightG[dy] * u) +
                        (topG[dx] * (1f - v) + botG[dx] * v) -
                        ((tlG * (1f - u) + trG * u) * (1f - v) + (blG * (1f - u) + brG * u) * v)
                    val cB = (leftB[dy] * (1f - u) + rightB[dy] * u) +
                        (topB[dx] * (1f - v) + botB[dx] * v) -
                        ((tlB * (1f - u) + trB * u) * (1f - v) + (blB * (1f - u) + brB * u) * v)
                    r = r * 0.58f + cR.coerceIn(0f, 255f) * 0.42f
                    g = g * 0.58f + cG.coerceIn(0f, 255f) * 0.42f
                    b = b * 0.58f + cB.coerceIn(0f, 255f) * 0.42f
                }

                gridR[rowOff + dx] = r.coerceIn(0f, 255f)
                gridG[rowOff + dx] = g.coerceIn(0f, 255f)
                gridB[rowOff + dx] = b.coerceIn(0f, 255f)
            }
        }

        // 3. Successive Over-Relaxation (SOR) Laplace PDE solver for C² harmonic smoothness
        val iterations = when {
            bw * bh <= 25_000 -> 36
            bw * bh <= 120_000 -> 24
            else -> 14
        }
        val omega = 1.55f
        for (iter in 0 until iterations) {
            for (dy in 0 until bh) {
                val rowOff = dy * bw
                for (dx in 0 until bw) {
                    var sumR = 0f
                    var sumG = 0f
                    var sumB = 0f
                    var count = 0f

                    if (dx > 0) {
                        val idx = rowOff + dx - 1
                        sumR += gridR[idx]; sumG += gridG[idx]; sumB += gridB[idx]; count += 1f
                    } else if (hasL) {
                        sumR += leftR[dy]; sumG += leftG[dy]; sumB += leftB[dy]; count += 1f
                    }
                    if (dx < bw - 1) {
                        val idx = rowOff + dx + 1
                        sumR += gridR[idx]; sumG += gridG[idx]; sumB += gridB[idx]; count += 1f
                    } else if (hasR) {
                        sumR += rightR[dy]; sumG += rightG[dy]; sumB += rightB[dy]; count += 1f
                    }
                    if (dy > 0) {
                        val idx = (dy - 1) * bw + dx
                        sumR += gridR[idx]; sumG += gridG[idx]; sumB += gridB[idx]; count += 1f
                    } else if (hasT) {
                        sumR += topR[dx]; sumG += topG[dx]; sumB += topB[dx]; count += 1f
                    }
                    if (dy < bh - 1) {
                        val idx = (dy + 1) * bw + dx
                        sumR += gridR[idx]; sumG += gridG[idx]; sumB += gridB[idx]; count += 1f
                    } else if (hasB) {
                        sumR += botR[dx]; sumG += botG[dx]; sumB += botB[dx]; count += 1f
                    }

                    if (count > 0f) {
                        val idx = rowOff + dx
                        val avgR = sumR / count
                        val avgG = sumG / count
                        val avgB = sumB / count
                        gridR[idx] = (gridR[idx] + omega * (avgR - gridR[idx])).coerceIn(0f, 255f)
                        gridG[idx] = (gridG[idx] + omega * (avgG - gridG[idx])).coerceIn(0f, 255f)
                        gridB[idx] = (gridB[idx] + omega * (avgB - gridB[idx])).coerceIn(0f, 255f)
                    }
                }
            }
        }

        // 4. Donor patch coordinates for high-frequency micro-texture transfer (SMART_INPAINT)
        val donorOriginX: Int
        val donorOriginY: Int
        if (hasT && y0 - bh - pad >= 1) {
            donorOriginX = x0
            donorOriginY = y0 - bh - pad
        } else if (hasB && y1 + bh + pad < imgH - 1) {
            donorOriginX = x0
            donorOriginY = y1 + pad
        } else if (hasL && x0 - bw - pad >= 1) {
            donorOriginX = x0 - bw - pad
            donorOriginY = y0
        } else if (hasR && x1 + bw + pad < imgW - 1) {
            donorOriginX = x1 + pad
            donorOriginY = y0
        } else {
            donorOriginX = -1
            donorOriginY = -1
        }

        val featherPxX = max(2f, imgW * featherStrength).coerceAtMost(bw * 0.35f)
        val featherPxY = max(2f, imgH * featherStrength).coerceAtMost(bh * 0.35f)

        // 5. Final reconstruction pass (mode refinement + Hermite feathering)
        for (dy in 0 until bh) {
            val y = y0 + dy
            val imgRow = y * imgW
            val boxRow = dy * bw
            val distT = if (hasT) (dy + 0.5f) else featherPxY
            val distB = if (hasB) (bh - dy - 0.5f) else featherPxY
            val maskY = smoothstep(0f, featherPxY, distT) * smoothstep(0f, featherPxY, distB)

            for (dx in 0 until bw) {
                val x = x0 + dx
                val distL = if (hasL) (dx + 0.5f) else featherPxX
                val distR = if (hasR) (bw - dx - 0.5f) else featherPxX
                val maskX = smoothstep(0f, featherPxX, distL) * smoothstep(0f, featherPxX, distR)
                val blend = (maskX * maskY).coerceIn(0f, 1f)

                val orig = pixels[imgRow + x]
                val origA = (orig ushr 24) and 0xFF
                val origR = ((orig ushr 16) and 0xFF).toFloat()
                val origG = ((orig ushr 8) and 0xFF).toFloat()
                val origB = (orig and 0xFF).toFloat()

                var recR = gridR[boxRow + dx]
                var recG = gridG[boxRow + dx]
                var recB = gridB[boxRow + dx]

                when (mode) {
                    WatermarkRemovalMode.SMART_INPAINT -> {
                        if (donorOriginX >= 0 && donorOriginY >= 0) {
                            // Mirror along seam so texture frequency stays continuous
                            val sampleX = (donorOriginX + dx).coerceIn(1, imgW - 2)
                            val sampleY = (donorOriginY + (bh - 1 - dy)).coerceIn(1, imgH - 2)
                            val dCenter = pixels[sampleY * imgW + sampleX]
                            val dLeft = pixels[sampleY * imgW + (sampleX - 1)]
                            val dRight = pixels[sampleY * imgW + (sampleX + 1)]
                            val dUp = pixels[(sampleY - 1) * imgW + sampleX]
                            val dDown = pixels[(sampleY + 1) * imgW + sampleX]

                            val meanR = (((dLeft ushr 16) and 0xFF) + ((dRight ushr 16) and 0xFF) +
                                ((dUp ushr 16) and 0xFF) + ((dDown ushr 16) and 0xFF)) * 0.25f
                            val meanG = (((dLeft ushr 8) and 0xFF) + ((dRight ushr 8) and 0xFF) +
                                ((dUp ushr 8) and 0xFF) + ((dDown ushr 8) and 0xFF)) * 0.25f
                            val meanB = ((dLeft and 0xFF) + (dRight and 0xFF) +
                                (dUp and 0xFF) + (dDown and 0xFF)) * 0.25f

                            val hfR = (((dCenter ushr 16) and 0xFF) - meanR).coerceIn(-34f, 34f)
                            val hfG = (((dCenter ushr 8) and 0xFF) - meanG).coerceIn(-34f, 34f)
                            val hfB = ((dCenter and 0xFF) - meanB).coerceIn(-34f, 34f)

                            recR = (recR + hfR * 0.85f).coerceIn(0f, 255f)
                            recG = (recG + hfG * 0.85f).coerceIn(0f, 255f)
                            recB = (recB + hfB * 0.85f).coerceIn(0f, 255f)
                        }
                    }

                    WatermarkRemovalMode.SEMI_TRANSPARENT -> {
                        val lumOrig = (0.299f * origR + 0.587f * origG + 0.114f * origB) / 255f
                        val lumBase = (0.299f * recR + 0.587f * recG + 0.114f * recB) / 255f
                        val alphaEst = ((lumOrig - lumBase) / max(1f - lumBase, 0.18f)).coerceIn(0f, 0.92f)
                        if (alphaEst in 0.05f..0.68f) {
                            val inv = 1f / max(1f - alphaEst, 0.25f)
                            val deR = ((origR - alphaEst * 255f) * inv).coerceIn(0f, 255f)
                            val deG = ((origG - alphaEst * 255f) * inv).coerceIn(0f, 255f)
                            val deB = ((origB - alphaEst * 255f) * inv).coerceIn(0f, 255f)
                            val wFill = smoothstep(0.28f, 0.68f, alphaEst)
                            recR = deR * (1f - wFill) + recR * wFill
                            recG = deG * (1f - wFill) + recG * wFill
                            recB = deB * (1f - wFill) + recB * wFill
                        } else if (alphaEst < 0.05f) {
                            val colorDelta = hypot(
                                hypot((origR - recR) / 255f, (origG - recG) / 255f),
                                (origB - recB) / 255f,
                            )
                            val wFill = smoothstep(0.06f, 0.20f, colorDelta)
                            recR = origR * (1f - wFill) + recR * wFill
                            recG = origG * (1f - wFill) + recG * wFill
                            recB = origB * (1f - wFill) + recB * wFill
                        }
                    }

                    WatermarkRemovalMode.EDGE_SMOOTH -> Unit
                }

                val finalR = (origR * (1f - blend) + recR * blend).roundToInt().coerceIn(0, 255)
                val finalG = (origG * (1f - blend) + recG * blend).roundToInt().coerceIn(0, 255)
                val finalB = (origB * (1f - blend) + recB * blend).roundToInt().coerceIn(0, 255)
                pixels[imgRow + x] = Color.argb(origA, finalR, finalG, finalB)
            }
        }
    }

    /**
     * Real computer-vision corner watermark detector.
     *
     * Analyzes candidate corner zones across one or more frames:
     * - Single image: measures Sobel gradient density + luminance anomaly relative to clean outer ring.
     * - Video (multiple frames): multiplies spatial gradient contrast by temporal staticness
     *   (static watermarks have near-zero frame-to-frame variance while scene motion behind them changes).
     */
    fun detectWatermarkRegions(frames: List<Bitmap>): List<WatermarkRegion> {
        val valid = frames.filter { !it.isRecycled && it.width >= 32 && it.height >= 32 }
        if (valid.isEmpty()) return listOf(presetToRegion(AiWatermarkPreset.GEMINI_SPARKLE))

        val primary = valid.first()
        val w = primary.width
        val h = primary.height
        val primaryPixels = IntArray(w * h)
        primary.getPixels(primaryPixels, 0, w, 0, 0, w, h)

        val secondaryPixelsList = valid.drop(1).mapNotNull { bmp ->
            if (bmp.width == w && bmp.height == h) {
                IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
            } else {
                null
            }
        }

        val candidates = listOf(
            AiWatermarkPreset.GEMINI_SPARKLE,
            AiWatermarkPreset.GOOGLE_FLOW_VEO,
            AiWatermarkPreset.SORA_KLING,
            AiWatermarkPreset.BOTTOM_LEFT_TAG,
            AiWatermarkPreset.TIKTOK_CORNER,
            AiWatermarkPreset.BOTTOM_BANNER,
        )

        var bestPreset = AiWatermarkPreset.GOOGLE_FLOW_VEO
        var bestScore = -1f

        for (preset in candidates) {
            val x0 = (preset.left * w).roundToInt().coerceIn(2, w - 4)
            val y0 = (preset.top * h).roundToInt().coerceIn(2, h - 4)
            val x1 = (preset.right * w).roundToInt().coerceIn(x0 + 2, w - 2)
            val y1 = (preset.bottom * h).roundToInt().coerceIn(y0 + 2, h - 2)

            // Sample clean collar luminance around box
            var ringLumSum = 0.0
            var ringCount = 0
            val ringY = (y0 - 4).coerceAtLeast(1)
            for (x in x0 until x1 step max(1, (x1 - x0) / 16)) {
                ringLumSum += pixelLuma(primaryPixels[ringY * w + x])
                ringCount++
            }
            val ringX = if (x0 > 6) x0 - 4 else (x1 + 4).coerceAtMost(w - 2)
            for (y in y0 until y1 step max(1, (y1 - y0) / 12)) {
                ringLumSum += pixelLuma(primaryPixels[y * w + ringX])
                ringCount++
            }
            val ringMeanLuma = if (ringCount > 0) (ringLumSum / ringCount).toFloat() else 0.5f

            val stepX = max(1, (x1 - x0) / 20)
            val stepY = max(1, (y1 - y0) / 16)
            var edgeEnergy = 0f
            var contrastOutliers = 0f
            var temporalStaticSum = 0f
            var samples = 0

            for (y in y0 until y1 step stepY) {
                for (x in x0 until x1 step stepX) {
                    val lC = pixelLuma(primaryPixels[y * w + x])
                    val lL = pixelLuma(primaryPixels[y * w + (x - 1).coerceAtLeast(0)])
                    val lR = pixelLuma(primaryPixels[y * w + (x + 1).coerceAtMost(w - 1)])
                    val lU = pixelLuma(primaryPixels[(y - 1).coerceAtLeast(0) * w + x])
                    val lD = pixelLuma(primaryPixels[(y + 1).coerceAtMost(h - 1) * w + x])
                    val grad = abs(lR - lL) + abs(lD - lU)
                    edgeEnergy += grad

                    val deltaFromRing = abs(lC - ringMeanLuma)
                    if (deltaFromRing > 0.14f) {
                        contrastOutliers += deltaFromRing
                    }

                    if (secondaryPixelsList.isNotEmpty()) {
                        var tDiff = 0f
                        for (sec in secondaryPixelsList) {
                            tDiff += abs(lC - pixelLuma(sec[y * w + x]))
                        }
                        val avgTDiff = tDiff / secondaryPixelsList.size
                        // Static high-edge pixels across frames strongly indicate an overlay watermark
                        temporalStaticSum += grad / (0.04f + avgTDiff * 4f)
                    }
                    samples++
                }
            }

            if (samples > 0) {
                val meanEdge = edgeEnergy / samples
                val meanOutlier = contrastOutliers / samples
                val temporalBoost = if (secondaryPixelsList.isNotEmpty()) {
                    (temporalStaticSum / samples) * 0.45f
                } else {
                    0f
                }
                // Slight prior preference for bottom-right AI watermarks when tied
                val cornerPrior = if (preset == AiWatermarkPreset.GEMINI_SPARKLE || preset == AiWatermarkPreset.GOOGLE_FLOW_VEO) {
                    0.015f
                } else {
                    0f
                }
                val totalScore = meanEdge * 0.60f + meanOutlier * 0.90f + temporalBoost + cornerPrior
                if (totalScore > bestScore) {
                    bestScore = totalScore
                    bestPreset = preset
                }
            }
        }

        return listOf(
            WatermarkRegion(
                left = bestPreset.left,
                top = bestPreset.top,
                right = bestPreset.right,
                bottom = bestPreset.bottom,
                label = "Auto: ${bestPreset.label}",
            ),
        )
    }

    fun presetToRegion(preset: AiWatermarkPreset): WatermarkRegion = WatermarkRegion(
        left = preset.left,
        top = preset.top,
        right = preset.right,
        bottom = preset.bottom,
        label = preset.label,
    )

    suspend fun inspectMediaUri(context: Context, uri: Uri): WatermarkMediaInfo = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        var displayName = "clipper_media"
        var sizeBytes = 0L
        runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (nIdx >= 0) displayName = c.getString(nIdx) ?: displayName
                    if (sIdx >= 0 && !c.isNull(sIdx)) sizeBytes = c.getLong(sIdx)
                }
            }
        }

        val isVideo = mime.startsWith("video/", ignoreCase = true) ||
            displayName.lowercase().let {
                it.endsWith(".mp4") || it.endsWith(".mov") || it.endsWith(".mkv") || it.endsWith(".webm")
            }

        if (isVideo) {
            var width = 1080
            var height = 1920
            var durationMs = 0L
            var bitrateBps = 0
            var fps = 30
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                val rawW = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
                val rawH = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
                val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) {
                    width = rawH
                    height = rawW
                } else {
                    width = rawW
                    height = rawH
                }
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                bitrateBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            } finally {
                runCatching { mmr.release() }
            }

            // Probe exact track frame rate & bitrate via MediaExtractor
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val trackMime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (trackMime.startsWith("video/")) {
                        if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(24, 120)
                        }
                        if (bitrateBps <= 0 && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            bitrateBps = fmt.getInteger(MediaFormat.KEY_BIT_RATE)
                        }
                        break
                    }
                }
            } catch (_: Throwable) {
                // Keep MMR fallback metadata
            } finally {
                runCatching { extractor.release() }
            }

            if (bitrateBps <= 0 && sizeBytes > 0L && durationMs > 500L) {
                bitrateBps = ((sizeBytes * 8_000L) / durationMs).toInt().coerceAtLeast(2_000_000)
            }

            WatermarkMediaInfo(
                uri = uri,
                displayName = displayName,
                mediaType = WatermarkMediaType.VIDEO,
                width = width,
                height = height,
                durationMs = durationMs,
                sourceBitrateBps = bitrateBps,
                frameRate = fps,
                sizeBytes = sizeBytes,
            )
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val exifRotation = readExifRotationDegrees(context, uri)
            val rawW = opts.outWidth.coerceAtLeast(1)
            val rawH = opts.outHeight.coerceAtLeast(1)
            val (w, h) = if (exifRotation == 90 || exifRotation == 270) rawH to rawW else rawW to rawH
            WatermarkMediaInfo(
                uri = uri,
                displayName = displayName,
                mediaType = WatermarkMediaType.IMAGE,
                width = w,
                height = h,
                sizeBytes = sizeBytes,
            )
        }
    }

    suspend fun extractPreviewFrame(
        context: Context,
        info: WatermarkMediaInfo,
        positionMs: Long = 0L,
        maxDimension: Int = 1080,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (info.mediaType == WatermarkMediaType.IMAGE) {
            decodeOrientedBitmap(context, info.uri, maxDimension = maxDimension)
        } else {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, info.uri)
                val targetUs = positionMs.coerceIn(0L, info.durationMs.coerceAtLeast(0L)) * 1000L
                val raw = mmr.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                raw?.let { scaleDownIfNeeded(it, maxDimension) }
            } finally {
                runCatching { mmr.release() }
            }
        }
    }

    suspend fun extractMultiFramesForDetection(
        context: Context,
        info: WatermarkMediaInfo,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        if (info.mediaType == WatermarkMediaType.IMAGE) {
            listOfNotNull(decodeOrientedBitmap(context, info.uri, maxDimension = 720))
        } else {
            val mmr = MediaMetadataRetriever()
            val frames = mutableListOf<Bitmap>()
            try {
                mmr.setDataSource(context, info.uri)
                val durUs = (info.durationMs.coerceAtLeast(1000L)) * 1000L
                val fractions = listOf(0.08, 0.35, 0.65, 0.90)
                for (f in fractions) {
                    val bmp = mmr.getFrameAtTime((durUs * f).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) {
                        frames.add(scaleDownIfNeeded(bmp, 640))
                    }
                }
            } finally {
                runCatching { mmr.release() }
            }
            frames
        }
    }

    /**
     * Lossless full-resolution Image watermark removal & export to Gallery (`Pictures/Clipper`).
     */
    suspend fun exportCleanImageToGallery(
        context: Context,
        info: WatermarkMediaInfo,
        regions: List<WatermarkRegion>,
        mode: WatermarkRemovalMode,
        featherStrength: Float,
        onProgress: (Float, String) -> Unit,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        onProgress(0.12f, "Decoding full-resolution original image...")
        val fullBitmap = decodeOrientedBitmap(context, info.uri, maxDimension = 0)
            ?: error("Unable to decode original image.")

        try {
            onProgress(0.38f, "Removing watermark (bit-exact outside mask)...")
            val cleaned = removeWatermarkFromBitmap(
                source = fullBitmap,
                regions = regions,
                mode = mode,
                featherStrength = featherStrength,
            )
            try {
                onProgress(0.82f, "Encoding lossless PNG to Gallery...")
                val workDir = File(context.cacheDir, "wm_remover").apply { mkdirs() }
                val baseName = info.displayName.substringBeforeLast('.').ifBlank { "clipper_image" }
                val outFile = File(workDir, "${baseName}_clean_${System.currentTimeMillis()}.png")
                FileOutputStream(outFile).use { fos ->
                    check(cleaned.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                        "PNG compression failed."
                    }
                }
                val saved = MediaStoreSaver.saveFileToGallery(
                    context = context,
                    sourceFile = outFile,
                    displayName = "${baseName}_clean.png",
                    mimeType = "image/png",
                    category = SaveCategory.IMAGE,
                )
                outFile.delete()
                onProgress(1f, "Saved lossless clean image!")
                saved
            } finally {
                if (!cleaned.isRecycled && cleaned !== fullBitmap) cleaned.recycle()
            }
        } finally {
            if (!fullBitmap.isRecycled) fullBitmap.recycle()
        }
    }

    /**
     * Full-resolution, source-matched high-bitrate GPU video watermark removal using Media3
     * [Transformer] + [WatermarkRemovalGlEffect], saving clean MP4 directly to Gallery.
     */
    @OptIn(UnstableApi::class)
    suspend fun exportCleanVideoToGallery(
        context: Context,
        info: WatermarkMediaInfo,
        regions: List<WatermarkRegion>,
        mode: WatermarkRemovalMode,
        featherStrength: Float,
        onProgress: (Float, String) -> Unit,
    ): SavedMediaResult {
        val workDir = File(context.cacheDir, "wm_remover").apply { mkdirs() }
        val baseName = info.displayName.substringBeforeLast('.').ifBlank { "clipper_video" }
        val outFile = File(workDir, "${baseName}_clean_${System.currentTimeMillis()}.mp4")
        val targetBitrate = computeLosslessTargetBitrate(
            width = info.width,
            height = info.height,
            sourceBitrateBps = info.sourceBitrateBps,
            frameRate = info.frameRate,
        )

        onProgress(0.05f, "Preparing ${info.width}×${info.height} GPU watermark remover (${targetBitrate / 1_000_000} Mbps)...")

        val glEffect = WatermarkRemovalGlEffect(
            regions = regions,
            mode = mode,
            featherStrength = featherStrength,
        )
        val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(info.uri))
            .setEffects(Effects(emptyList(), listOf(glEffect)))
            .build()

        // Attempt 1: High-bitrate source-matched visually lossless H.264 render with original audio untouched
        var lastError: Throwable? = null
        try {
            runMedia3Export(
                context = context,
                editedItem = editedItem,
                outputFile = outFile,
                targetBitrate = targetBitrate,
                useSafeFallback = false,
                onProgress = { pct ->
                    onProgress(
                        0.08f + pct * 0.84f,
                        "Removing watermark at ${info.width}×${info.height} (${(pct * 100f).roundToInt()}%)...",
                    )
                },
            )
        } catch (firstErr: Throwable) {
            lastError = firstErr
            if (outFile.exists()) outFile.delete()
            // Attempt 2: Hardware-safe fallback (handles strict encoders or HDR tone-mapping automatically)
            onProgress(0.10f, "Adapting hardware video encoder profile...")
            runMedia3Export(
                context = context,
                editedItem = editedItem,
                outputFile = outFile,
                targetBitrate = targetBitrate,
                useSafeFallback = true,
                onProgress = { pct ->
                    onProgress(
                        0.10f + pct * 0.82f,
                        "Removing watermark cleanly (${(pct * 100f).roundToInt()}%)...",
                    )
                },
            )
            lastError = null
        }

        if (lastError != null || !outFile.exists() || outFile.length() <= 0L) {
            error(lastError?.message ?: "Clean video export produced an empty file.")
        }

        onProgress(0.95f, "Saving clean video to Gallery...")
        return withContext(Dispatchers.IO) {
            try {
                val saved = MediaStoreSaver.saveFileToGallery(
                    context = context,
                    sourceFile = outFile,
                    displayName = "${baseName}_clean.mp4",
                    mimeType = "video/mp4",
                    category = SaveCategory.VIDEO,
                )
                onProgress(1f, "Clean video saved to Gallery!")
                saved
            } finally {
                outFile.delete()
            }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runMedia3Export(
        context: Context,
        editedItem: EditedMediaItem,
        outputFile: File,
        targetBitrate: Int,
        useSafeFallback: Boolean,
        onProgress: (Float) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val builder = Transformer.Builder(context.applicationContext)
                .setVideoMimeType(MimeTypes.VIDEO_H264)

            if (!useSafeFallback) {
                val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(targetBitrate)
                            .build(),
                    )
                    .setEnableFallback(true)
                    .build()
                builder.setEncoderFactory(encoderFactory)
            }

            val progressHolder = ProgressHolder()
            var pollRunnable: Runnable? = null

            val transformer = builder.addListener(
                object : Transformer.Listener {
                    override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                        pollRunnable?.let { mainHandler.removeCallbacks(it) }
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        pollRunnable?.let { mainHandler.removeCallbacks(it) }
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                },
            ).build()

            pollRunnable = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress((progressHolder.progress / 100f).coerceIn(0f, 1f))
                    }
                    mainHandler.postDelayed(this, 180L)
                }
            }

            cont.invokeOnCancellation {
                mainHandler.post {
                    pollRunnable?.let { mainHandler.removeCallbacks(it) }
                    runCatching { transformer.cancel() }
                }
            }

            try {
                transformer.start(editedItem, outputFile.absolutePath)
                mainHandler.postDelayed(pollRunnable, 180L)
            } catch (t: Throwable) {
                pollRunnable?.let { mainHandler.removeCallbacks(it) }
                if (cont.isActive) cont.resumeWithException(t)
            }
        }
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val resolver = context.contentResolver
        val rotation = readExifRotationDegrees(context, uri)

        val opts = BitmapFactory.Options()
        if (maxDimension > 0) {
            opts.inJustDecodeBounds = true
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            val maxSide = max(opts.outWidth, opts.outHeight)
            var sampleSize = 1
            while (maxSide / (sampleSize * 2) >= maxDimension) {
                sampleSize *= 2
            }
            opts.inJustDecodeBounds = false
            opts.inSampleSize = sampleSize
        }
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888

        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val rotated = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (r !== decoded) decoded.recycle()
            r
        } else {
            decoded
        }
        return if (maxDimension > 0) scaleDownIfNeeded(rotated, maxDimension) else rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun readExifRotationDegrees(context: Context, uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun sampleMedian3Vertical(pixels: IntArray, w: Int, h: Int, x: Int, y: Int): Int {
        val cx = x.coerceIn(0, w - 1)
        val c0 = pixels[(y - 2).coerceIn(0, h - 1) * w + cx]
        val c1 = pixels[y.coerceIn(0, h - 1) * w + cx]
        val c2 = pixels[(y + 2).coerceIn(0, h - 1) * w + cx]
        return medianColor(c0, c1, c2)
    }

    private fun sampleMedian3Horizontal(pixels: IntArray, w: Int, h: Int, x: Int, y: Int): Int {
        val cy = y.coerceIn(0, h - 1) * w
        val c0 = pixels[cy + (x - 2).coerceIn(0, w - 1)]
        val c1 = pixels[cy + x.coerceIn(0, w - 1)]
        val c2 = pixels[cy + (x + 2).coerceIn(0, w - 1)]
        return medianColor(c0, c1, c2)
    }

    private fun medianColor(a: Int, b: Int, c: Int): Int {
        val r = median3Int((a ushr 16) and 0xFF, (b ushr 16) and 0xFF, (c ushr 16) and 0xFF)
        val g = median3Int((a ushr 8) and 0xFF, (b ushr 8) and 0xFF, (c ushr 8) and 0xFF)
        val bl = median3Int(a and 0xFF, b and 0xFF, c and 0xFF)
        return Color.argb(255, r, g, bl)
    }

    private fun median3Int(a: Int, b: Int, c: Int): Int = max(min(a, b), min(max(a, b), c))

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun pixelLuma(color: Int): Float {
        val r = ((color ushr 16) and 0xFF) / 255f
        val g = ((color ushr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }
}
