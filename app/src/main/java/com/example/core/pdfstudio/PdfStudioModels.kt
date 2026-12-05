package com.example.core.pdfstudio

import android.graphics.Bitmap
import android.net.Uri

enum class PdfStudioMode(val label: String) {
    ORGANIZE_ROTATE("Reorder & Rotate"),
    MERGE("Merge PDFs"),
    SPLIT("Split"),
    COMPRESS("Compress"),
    ANNOTATE_SIGN("Annotate & Sign"),
    EXTRACT_IMAGES("Extract Images"),
    SCAN_CONVERT("Scan & Convert"),
}

data class PdfPageItem(
    val id: String,
    val originalIndex: Int,
    val rotationDegrees: Int = 0,
    val thumbnail: Bitmap? = null,
)

data class PdfDocumentRef(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val pageCount: Int,
)

data class SignaturePoint(
    val xNorm: Float,
    val yNorm: Float,
)

data class PdfAnnotationConfig(
    val pageIndexZeroBased: Int = 0,
    val stampText: String = "",
    val stampXNorm: Float = 0.08f,
    val stampYNorm: Float = 0.12f,
    val signatureStrokes: List<List<SignaturePoint>> = emptyList(),
    val signatureBottomRight: Boolean = true,
)

data class PdfExportResult(
    val displayName: String,
    val savedLocation: String,
    val pageCount: Int,
    val outputBytes: Long,
    val originalBytes: Long = 0L,
    val detail: String,
)
