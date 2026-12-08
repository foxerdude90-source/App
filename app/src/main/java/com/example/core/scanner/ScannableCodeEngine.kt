package com.example.core.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class ScannableFormat(
    val label: String,
    val zxingFormat: BarcodeFormat,
    val is2D: Boolean,
    val hint: String,
) {
    QR_CODE("QR Code", BarcodeFormat.QR_CODE, true, "Any link, text, code, Wi-Fi, or contact"),
    CODE_128("Code 128", BarcodeFormat.CODE_128, false, "Any ASCII text, serial, SKU, or code"),
    AZTEC("Aztec", BarcodeFormat.AZTEC, true, "Compact 2D transit & ticket code"),
    PDF_417("PDF417", BarcodeFormat.PDF_417, true, "High-capacity 2D stacked ID/label code"),
    DATA_MATRIX("Data Matrix", BarcodeFormat.DATA_MATRIX, true, "Compact 2D asset & inventory tag"),
    EAN_13("EAN-13", BarcodeFormat.EAN_13, false, "12 or 13 digits (auto check digit)"),
    UPC_A("UPC-A", BarcodeFormat.UPC_A, false, "11 or 12 digits (auto check digit)"),
    CODE_39("Code 39", BarcodeFormat.CODE_39, false, "Uppercase A-Z, 0-9, -.$/+%"),
}

enum class ScannableContentType(val label: String) {
    LINK("URL / Link"),
    TEXT_OR_CODE("Text / Code"),
    WIFI("Wi-Fi"),
    CONTACT("Contact"),
    EMAIL("Email"),
    PHONE("Phone / SMS"),
    GEO("Location"),
}

enum class QrEcLevel(val label: String, val zxing: ErrorCorrectionLevel) {
    LOW("L (7%)", ErrorCorrectionLevel.L),
    MEDIUM("M (15%)", ErrorCorrectionLevel.M),
    QUARTILE("Q (25%)", ErrorCorrectionLevel.Q),
    HIGH("H (30%)", ErrorCorrectionLevel.H),
}

enum class ScannablePalette(
    val label: String,
    val foregroundArgb: Int,
    val backgroundArgb: Int,
) {
    CLASSIC("Classic", 0xFF0F172A.toInt(), 0xFFFFFFFF.toInt()),
    INDIGO("Indigo", 0xFF312E81.toInt(), 0xFFF8FAFC.toInt()),
    EMERALD("Emerald", 0xFF065F46.toInt(), 0xFFECFDF5.toInt()),
    CRIMSON("Crimson", 0xFF881337.toInt(), 0xFFFFF1F2.toInt()),
    MIDNIGHT("Dark Mode", 0xFFF8FAFC.toInt(), 0xFF0F172A.toInt()),
}

data class DecodedScanResult(
    val rawText: String,
    val formatName: String,
    val detectedKind: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class ScannableHistoryEntry(
    val id: String,
    val mode: String, // "CREATED" or "SCANNED"
    val formatName: String,
    val payload: String,
    val label: String,
    val timestampMs: Long,
)

/**
 * Pure ISO-standard QR & Barcode Encoder/Decoder powered by ZXing Core.
 * Produces 100% real, camera-scannable matrices and decodes both live CameraX YUV frames and gallery images.
 */
object ScannableCodeEngine {

    fun buildLinkPayload(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.contains("://")) trimmed else "https://$trimmed"
    }

    fun buildWifiPayload(ssid: String, password: String, security: String = "WPA", hidden: Boolean = false): String {
        val cleanSsid = escapeWifiField(ssid.trim())
        if (cleanSsid.isEmpty()) return ""
        val cleanPass = escapeWifiField(password)
        val sec = security.uppercase().ifBlank { "WPA" }
        return buildString {
            append("WIFI:T:").append(sec).append(";S:").append(cleanSsid).append(';')
            if (sec != "NOPASS" && cleanPass.isNotEmpty()) {
                append("P:").append(cleanPass).append(';')
            }
            if (hidden) append("H:true;")
            append(';')
        }
    }

    fun buildVCardPayload(name: String, phone: String, email: String, org: String): String {
        val cleanName = name.trim()
        if (cleanName.isEmpty() && phone.isBlank() && email.isBlank()) return ""
        return buildString {
            appendLine("BEGIN:VCARD")
            appendLine("VERSION:3.0")
            if (cleanName.isNotEmpty()) appendLine("FN:$cleanName")
            if (org.isNotBlank()) appendLine("ORG:${org.trim()}")
            if (phone.isNotBlank()) appendLine("TEL;TYPE=CELL:${phone.trim()}")
            if (email.isNotBlank()) appendLine("EMAIL:${email.trim()}")
            append("END:VCARD")
        }
    }

    fun buildEmailPayload(to: String, subject: String, body: String): String {
        val cleanTo = to.trim()
        if (cleanTo.isEmpty()) return ""
        val params = buildList {
            if (subject.isNotBlank()) add("subject=${URLEncoder.encode(subject.trim(), "UTF-8")}")
            if (body.isNotBlank()) add("body=${URLEncoder.encode(body.trim(), "UTF-8")}")
        }
        return if (params.isEmpty()) "mailto:$cleanTo" else "mailto:$cleanTo?${params.joinToString("&")}"
    }

    fun buildPhoneOrSmsPayload(phone: String, smsBody: String): String {
        val clean = phone.trim()
        if (clean.isEmpty()) return ""
        return if (smsBody.isBlank()) "tel:$clean" else "SMSTO:$clean:${smsBody.trim()}"
    }

    fun buildGeoPayload(lat: String, lng: String): String {
        val la = lat.trim().toDoubleOrNull() ?: return ""
        val lo = lng.trim().toDoubleOrNull() ?: return ""
        return "geo:$la,$lo"
    }

    /**
     * Normalizes & validates 12-or-13 digit EAN-13 payloads by computing the exact ISO mod-10 check digit.
     */
    fun normalizeEan13(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        require(digits.length == 12 || digits.length == 13) {
            "EAN-13 requires 12 digits (check digit auto-added) or 13 digits."
        }
        val body = digits.substring(0, 12)
        val sum = body.mapIndexed { idx, ch ->
            val d = ch - '0'
            if (idx % 2 == 0) d else d * 3
        }.sum()
        val check = (10 - (sum % 10)) % 10
        if (digits.length == 13) {
            require((digits[12] - '0') == check) {
                "Invalid EAN-13 check digit (expected $check for prefix $body)."
            }
        }
        return "$body$check"
    }

    /**
     * Normalizes & validates 11-or-12 digit UPC-A payloads by computing the exact mod-10 check digit.
     */
    fun normalizeUpcA(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        require(digits.length == 11 || digits.length == 12) {
            "UPC-A requires 11 digits (check digit auto-added) or 12 digits."
        }
        val body = digits.substring(0, 11)
        val sum = body.mapIndexed { idx, ch ->
            val d = ch - '0'
            if (idx % 2 == 0) d * 3 else d
        }.sum()
        val check = (10 - (sum % 10)) % 10
        if (digits.length == 12) {
            require((digits[11] - '0') == check) {
                "Invalid UPC-A check digit (expected $check for prefix $body)."
            }
        }
        return "$body$check"
    }

    fun preparePayloadForFormat(rawPayload: String, format: ScannableFormat): String {
        val trimmed = rawPayload.trim()
        require(trimmed.isNotEmpty()) { "Enter a link, text, or code to convert." }
        return when (format) {
            ScannableFormat.EAN_13 -> normalizeEan13(trimmed)
            ScannableFormat.UPC_A -> normalizeUpcA(trimmed)
            ScannableFormat.CODE_39 -> {
                val upper = trimmed.uppercase()
                require(upper.all { it in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. \$/+%" }) {
                    "Code 39 supports A-Z, 0-9, space, and -.$/+%"
                }
                upper
            }
            ScannableFormat.CODE_128 -> {
                require(trimmed.all { it.code in 32..126 }) {
                    "Code 128 supports printable ASCII characters (use QR Code for emojis or Unicode)."
                }
                trimmed
            }
            else -> trimmed
        }
    }

    /**
     * Pure JVM-safe BitMatrix encoder (works in unit tests without Android Bitmap!).
     */
    fun encodeToMatrix(
        rawPayload: String,
        format: ScannableFormat,
        ecLevel: QrEcLevel = QrEcLevel.MEDIUM,
        widthPx: Int = 512,
        heightPx: Int = if (format.is2D) 512 else 220,
    ): BitMatrix {
        val normalized = preparePayloadForFormat(rawPayload, format)
        val hints = mutableMapOf<EncodeHintType, Any>(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to if (format.is2D) 2 else 12,
        )
        if (format == ScannableFormat.QR_CODE) {
            hints[EncodeHintType.ERROR_CORRECTION] = ecLevel.zxing
        }
        return MultiFormatWriter().encode(normalized, format.zxingFormat, widthPx, heightPx, hints)
    }

    /**
     * Renders a crisp, pixel-sharp scannable Bitmap with quiet zone and optional bottom caption card.
     */
    fun renderScannableBitmap(
        rawPayload: String,
        format: ScannableFormat,
        ecLevel: QrEcLevel = QrEcLevel.MEDIUM,
        palette: ScannablePalette = ScannablePalette.CLASSIC,
        outputSizePx: Int = 1024,
        caption: String = "",
    ): Bitmap {
        val safeW = outputSizePx.coerceIn(256, 2048)
        val codeH = if (format.is2D) safeW else (safeW * 0.42f).toInt().coerceAtLeast(180)
        val matrix = encodeToMatrix(rawPayload, format, ecLevel, safeW, codeH)

        val mw = matrix.width
        val mh = matrix.height
        val pixels = IntArray(mw * mh)
        for (y in 0 until mh) {
            val rowOffset = y * mw
            for (x in 0 until mw) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) palette.foregroundArgb else palette.backgroundArgb
            }
        }
        val rawBmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        rawBmp.setPixels(pixels, 0, mw, 0, 0, mw, mh)

        val cleanCaption = caption.trim()
        if (cleanCaption.isEmpty()) return rawBmp

        // Composite clean quiet padding + caption footer for printable/shareable scannable cards
        val pad = (safeW * 0.06f).toInt().coerceAtLeast(20)
        val footerH = (safeW * 0.12f).toInt().coerceAtLeast(48)
        val totalW = mw + pad * 2
        val totalH = mh + pad * 2 + footerH
        val card = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        canvas.drawColor(palette.backgroundArgb)
        canvas.drawBitmap(rawBmp, pad.toFloat(), pad.toFloat(), null)
        rawBmp.recycle()

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.foregroundArgb
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = (footerH * 0.44f).coerceIn(18f, 64f)
        }
        val displayCaption = if (cleanCaption.length > 36) cleanCaption.take(35) + "…" else cleanCaption
        canvas.drawText(
            displayCaption,
            totalW / 2f,
            mh + pad + footerH * 0.68f,
            textPaint,
        )
        return card
    }

    /**
     * WCAG relative luminance contrast ratio between foreground & background (scanners need >= 3.5).
     */
    fun computeContrastRatio(fgArgb: Int, bgArgb: Int): Double {
        fun relLum(argb: Int): Double {
            fun ch(c: Int): Double {
                val s = c / 255.0
                return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
            }
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
        }
        val l1 = relLum(fgArgb)
        val l2 = relLum(bgArgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /**
     * Decodes any QR code or 1D/2D barcode from an Android Bitmap (works on generated codes & gallery photos).
     */
    fun decodeFromBitmap(bitmap: Bitmap): DecodedScanResult? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return decodeFromRgbPixels(pixels, w, h)
    }

    fun decodeFromRgbPixels(pixels: IntArray, width: Int, height: Int): DecodedScanResult? {
        val reader = createMultiFormatReader()
        val source = RGBLuminanceSource(width, height, pixels)
        val primary = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        }.getOrNull()
        val result = primary ?: runCatching {
            // Try inverted polarity (supports light-on-dark QR codes too!)
            reader.reset()
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert())))
        }.getOrNull() ?: return null

        return DecodedScanResult(
            rawText = result.text.orEmpty(),
            formatName = result.barcodeFormat.name,
            detectedKind = classifyPayloadKind(result.text.orEmpty()),
        )
    }

    /**
     * Fast direct Y-plane decoder for live CameraX ImageAnalysis frames (zero RGB conversion overhead).
     */
    fun decodeYuvLumaPlane(yBytes: ByteArray, width: Int, height: Int): DecodedScanResult? {
        if (yBytes.size < width * height) return null
        val reader = createMultiFormatReader()
        val source = PlanarYUVLuminanceSource(yBytes, width, height, 0, 0, width, height, false)
        val res = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        }.getOrNull() ?: runCatching {
            reader.reset()
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert())))
        }.getOrNull() ?: return null

        return DecodedScanResult(
            rawText = res.text.orEmpty(),
            formatName = res.barcodeFormat.name,
            detectedKind = classifyPayloadKind(res.text.orEmpty()),
        )
    }

    fun decodeFromImageUri(context: Context, uri: Uri): DecodedScanResult? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        return try {
            decodeFromBitmap(bmp)
        } finally {
            bmp.recycle()
        }
    }

    fun classifyPayloadKind(raw: String): String = when {
        raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> "URL Link"
        raw.startsWith("WIFI:", ignoreCase = true) -> "Wi-Fi Network"
        raw.startsWith("BEGIN:VCARD", ignoreCase = true) -> "Contact Card"
        raw.startsWith("mailto:", ignoreCase = true) -> "Email"
        raw.startsWith("tel:", ignoreCase = true) -> "Phone Number"
        raw.startsWith("SMSTO:", ignoreCase = true) || raw.startsWith("sms:", ignoreCase = true) -> "SMS Message"
        raw.startsWith("geo:", ignoreCase = true) -> "GPS Location"
        raw.all { it.isDigit() } && raw.length in 8..14 -> "Product Barcode"
        else -> "Text / Code"
    }

    private fun createMultiFormatReader(): MultiFormatReader {
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE,
                BarcodeFormat.CODE_128,
                BarcodeFormat.CODE_39,
                BarcodeFormat.EAN_13,
                BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A,
                BarcodeFormat.UPC_E,
                BarcodeFormat.AZTEC,
                BarcodeFormat.PDF_417,
                BarcodeFormat.DATA_MATRIX,
            ),
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        return MultiFormatReader().apply { setHints(hints) }
    }

    private fun escapeWifiField(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")
}
