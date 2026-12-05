package com.example.core.pdfstudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * 100% Offline Document & PDF Studio Engine using native Android PdfRenderer & PdfDocument.
 * Supports Merge, Split, Compress, Reorder, Rotate, Extract Images, Annotate, Handwritten Sign,
 * and Scan/Convert (Images or Text -> multi-page A4 PDF).
 */
object PdfStudioEngine {

    private const val A4_WIDTH_PT = 595
    private const val A4_HEIGHT_PT = 842

    /**
     * Parses 1-based user page ranges such as "1-3, 5, 7-9" into sorted/ordered 0-based indices.
     */
    fun parsePageRanges(spec: String, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val trimmed = spec.trim()
        if (trimmed.isEmpty()) return (0 until totalPages).toList()

        val result = mutableListOf<Int>()
        trimmed.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
            if (part.contains('-')) {
                val bounds = part.split('-').mapNotNull { it.trim().toIntOrNull() }
                if (bounds.size == 2) {
                    val start = bounds[0].coerceIn(1, totalPages)
                    val end = bounds[1].coerceIn(1, totalPages)
                    if (start <= end) {
                        for (p in start..end) result += (p - 1)
                    } else {
                        for (p in start downTo end) result += (p - 1)
                    }
                }
            } else {
                part.toIntOrNull()?.let { p ->
                    if (p in 1..totalPages) result += (p - 1)
                }
            }
        }
        return result.distinct()
    }

    suspend fun inspectPdf(context: Context, uri: Uri): Pair<PdfDocumentRef, List<PdfPageItem>> = withContext(Dispatchers.IO) {
        val (name, size) = queryDisplayNameAndSize(context, uri)
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Cannot open selected PDF file.")
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = renderer.pageCount
                val pages = buildList {
                    for (i in 0 until count) {
                        val thumb = renderPageToBitmap(renderer, i, maxEdgePx = 320, rotationDegrees = 0)
                        add(PdfPageItem(id = "p_${i}_${System.nanoTime()}", originalIndex = i, rotationDegrees = 0, thumbnail = thumb))
                    }
                }
                PdfDocumentRef(uri = uri, displayName = name, sizeBytes = size, pageCount = count) to pages
            }
        }
    }

    suspend fun exportReorderedRotatedPdf(
        context: Context,
        sourceUri: Uri,
        pages: List<PdfPageItem>,
        outFile: File,
    ): Int = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Select at least one page to export." }
        val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r")
            ?: throw IllegalStateException("Unable to read source PDF.")
        val doc = PdfDocument()
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    pages.forEachIndexed { outIdx, spec ->
                        if (spec.originalIndex in 0 until renderer.pageCount) {
                            val bmp = renderPageToBitmap(renderer, spec.originalIndex, maxEdgePx = 1400, rotationDegrees = spec.rotationDegrees)
                            try {
                                val pageInfo = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, outIdx + 1).create()
                                val page = doc.startPage(pageInfo)
                                page.canvas.drawColor(Color.WHITE)
                                page.canvas.drawBitmap(bmp, 0f, 0f, null)
                                doc.finishPage(page)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            pages.size
        } finally {
            doc.close()
        }
    }

    suspend fun mergePdfs(
        context: Context,
        uris: List<Uri>,
        outFile: File,
    ): Int = withContext(Dispatchers.IO) {
        require(uris.size >= 2) { "Add at least 2 PDF files to merge." }
        val doc = PdfDocument()
        var pageNum = 0
        try {
            for (uri in uris) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: continue
                pfd.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            val bmp = renderPageToBitmap(renderer, i, maxEdgePx = 1350, rotationDegrees = 0)
                            try {
                                pageNum++
                                val info = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, pageNum).create()
                                val page = doc.startPage(info)
                                page.canvas.drawColor(Color.WHITE)
                                page.canvas.drawBitmap(bmp, 0f, 0f, null)
                                doc.finishPage(page)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            pageNum
        } finally {
            doc.close()
        }
    }

    suspend fun splitPdf(
        context: Context,
        sourceUri: Uri,
        zeroBasedIndices: List<Int>,
        outFile: File,
    ): Int = withContext(Dispatchers.IO) {
        require(zeroBasedIndices.isNotEmpty()) { "Page range matched 0 pages." }
        val specs = zeroBasedIndices.map { PdfPageItem(id = "split_$it", originalIndex = it, rotationDegrees = 0) }
        exportReorderedRotatedPdf(context, sourceUri, specs, outFile)
    }

    suspend fun compressPdf(
        context: Context,
        sourceUri: Uri,
        maxEdgePx: Int,
        jpegQuality: Int,
        outFile: File,
    ): Int = withContext(Dispatchers.IO) {
        val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r")
            ?: throw IllegalStateException("Cannot open PDF for compression.")
        val doc = PdfDocument()
        var count = 0
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    count = renderer.pageCount
                    for (i in 0 until count) {
                        val raw = renderPageToBitmap(renderer, i, maxEdgePx = maxEdgePx.coerceIn(500, 1400), rotationDegrees = 0)
                        val compressedBmp = try {
                            val baos = ByteArrayOutputStream()
                            raw.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 92), baos)
                            val bytes = baos.toByteArray()
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: raw
                        } finally {
                            raw.recycle()
                        }
                        try {
                            val info = PdfDocument.PageInfo.Builder(compressedBmp.width, compressedBmp.height, i + 1).create()
                            val page = doc.startPage(info)
                            page.canvas.drawColor(Color.WHITE)
                            page.canvas.drawBitmap(compressedBmp, 0f, 0f, null)
                            doc.finishPage(page)
                        } finally {
                            compressedBmp.recycle()
                        }
                    }
                }
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            count
        } finally {
            doc.close()
        }
    }

    suspend fun extractPagesToGalleryImages(
        context: Context,
        sourceUri: Uri,
        baseName: String,
        zeroBasedIndices: List<Int>,
    ): Int = withContext(Dispatchers.IO) {
        val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r")
            ?: throw IllegalStateException("Unable to read PDF.")
        var exported = 0
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val targets = if (zeroBasedIndices.isEmpty()) (0 until renderer.pageCount).toList() else zeroBasedIndices
                for (idx in targets) {
                    if (idx !in 0 until renderer.pageCount) continue
                    val bmp = renderPageToBitmap(renderer, idx, maxEdgePx = 1800, rotationDegrees = 0)
                    val temp = File(context.cacheDir, "pdf_extract_${idx}_${System.currentTimeMillis()}.png")
                    try {
                        FileOutputStream(temp).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
                        MediaStoreSaver.saveFileToGallery(
                            context = context,
                            sourceFile = temp,
                            displayName = "${baseName}_page_${idx + 1}.png",
                            mimeType = "image/png",
                            category = SaveCategory.IMAGE,
                        )
                        exported++
                    } finally {
                        bmp.recycle()
                        temp.delete()
                    }
                }
            }
        }
        exported
    }

    suspend fun burnAnnotationAndSignature(
        context: Context,
        sourceUri: Uri,
        config: PdfAnnotationConfig,
        outFile: File,
    ): Int = withContext(Dispatchers.IO) {
        val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r")
            ?: throw IllegalStateException("Cannot open PDF for annotation.")
        val doc = PdfDocument()
        var count = 0
        try {
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    count = renderer.pageCount
                    val targetPage = config.pageIndexZeroBased.coerceIn(0, (count - 1).coerceAtLeast(0))
                    for (i in 0 until count) {
                        val bmp = renderPageToBitmap(renderer, i, maxEdgePx = 1500, rotationDegrees = 0)
                        try {
                            val info = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, i + 1).create()
                            val page = doc.startPage(info)
                            val canvas = page.canvas
                            canvas.drawColor(Color.WHITE)
                            canvas.drawBitmap(bmp, 0f, 0f, null)

                            if (i == targetPage) {
                                // Burn text stamp annotation
                                if (config.stampText.isNotBlank()) {
                                    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.argb(220, 255, 249, 196)
                                        style = Paint.Style.FILL
                                    }
                                    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.rgb(79, 70, 229)
                                        style = Paint.Style.STROKE
                                        strokeWidth = 3f
                                    }
                                    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.rgb(15, 23, 42)
                                        textSize = (bmp.width * 0.032f).coerceIn(22f, 44f)
                                        isFakeBoldText = true
                                    }
                                    val x = bmp.width * config.stampXNorm.coerceIn(0.03f, 0.7f)
                                    val y = bmp.height * config.stampYNorm.coerceIn(0.06f, 0.9f)
                                    val textW = textPaint.measureText(config.stampText)
                                    val pad = 16f
                                    val rect = RectF(x - pad, y - textPaint.textSize - pad * 0.5f, x + textW + pad, y + pad * 0.6f)
                                    canvas.drawRoundRect(rect, 10f, 10f, boxPaint)
                                    canvas.drawRoundRect(rect, 10f, 10f, borderPaint)
                                    canvas.drawText(config.stampText, x, y, textPaint)
                                }

                                // Burn handwritten vector signature strokes
                                if (config.signatureStrokes.isNotEmpty()) {
                                    val sigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.rgb(15, 23, 82)
                                        style = Paint.Style.STROKE
                                        strokeWidth = (bmp.width * 0.0055f).coerceIn(3f, 7f)
                                        strokeCap = Paint.Cap.ROUND
                                        strokeJoin = Paint.Join.ROUND
                                    }
                                    val sigBoxW = bmp.width * 0.34f
                                    val sigBoxH = bmp.height * 0.14f
                                    val offsetX = if (config.signatureBottomRight) bmp.width * 0.60f else bmp.width * 0.06f
                                    val offsetY = bmp.height * 0.80f

                                    config.signatureStrokes.forEach { stroke ->
                                        if (stroke.size >= 2) {
                                            val path = Path()
                                            stroke.forEachIndexed { idx, pt ->
                                                val px = offsetX + pt.xNorm.coerceIn(0f, 1f) * sigBoxW
                                                val py = offsetY + pt.yNorm.coerceIn(0f, 1f) * sigBoxH
                                                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                            }
                                            canvas.drawPath(path, sigPaint)
                                        }
                                    }
                                }
                            }
                            doc.finishPage(page)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            count
        } finally {
            doc.close()
        }
    }

    /**
     * Converts scanned document photos / gallery images into a clean multi-page A4 PDF.
     */
    suspend fun convertImagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        outFile: File,
    ): Int = withContext(Dispatchers.IO) {
        require(imageUris.isNotEmpty()) { "Select at least one image to convert." }
        val doc = PdfDocument()
        var pageCount = 0
        try {
            imageUris.forEach { uri ->
                val bmp = decodeScaledBitmap(context, uri, maxEdge = 1600) ?: return@forEach
                try {
                    pageCount++
                    val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, pageCount).create()
                    val page = doc.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    val margin = 28f
                    val availW = A4_WIDTH_PT - margin * 2f
                    val availH = A4_HEIGHT_PT - margin * 2f
                    val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val left = (A4_WIDTH_PT - drawW) / 2f
                    val top = (A4_HEIGHT_PT - drawH) / 2f
                    canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
                    doc.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            pageCount
        } finally {
            doc.close()
        }
    }

    /**
     * Converts plain text / Markdown into a cleanly paginated multi-page A4 PDF.
     */
    fun convertTextToPdf(
        title: String,
        bodyText: String,
        outFile: File,
    ): Int {
        val doc = PdfDocument()
        val margin = 44f
        val maxWidth = A4_WIDTH_PT - margin * 2f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 18f
            isFakeBoldText = true
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 11.5f
        }

        val wrappedLines = mutableListOf<String>()
        bodyText.split('\n').forEach { paragraph ->
            if (paragraph.isBlank()) {
                wrappedLines += ""
            } else {
                var current = ""
                paragraph.split(' ').forEach { word ->
                    val candidate = if (current.isEmpty()) word else "$current $word"
                    if (bodyPaint.measureText(candidate) <= maxWidth) {
                        current = candidate
                    } else {
                        if (current.isNotEmpty()) wrappedLines += current
                        current = word
                    }
                }
                if (current.isNotEmpty()) wrappedLines += current
            }
        }
        if (wrappedLines.isEmpty()) wrappedLines += "(Empty document)"

        var pageNum = 0
        var lineIdx = 0
        try {
            while (lineIdx < wrappedLines.size) {
                pageNum++
                val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, pageNum).create()
                val page = doc.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                var y = margin + 16f
                if (pageNum == 1 && title.isNotBlank()) {
                    canvas.drawText(title.take(64), margin, y, titlePaint)
                    y += 28f
                }
                while (lineIdx < wrappedLines.size && y < A4_HEIGHT_PT - margin) {
                    canvas.drawText(wrappedLines[lineIdx], margin, y, bodyPaint)
                    y += 17f
                    lineIdx++
                }
                doc.finishPage(page)
            }
            FileOutputStream(outFile).use { doc.writeTo(it) }
            return pageNum
        } finally {
            doc.close()
        }
    }

    suspend fun savePdfToDocuments(
        context: Context,
        sourceFile: File,
        displayName: String,
    ): String = withContext(Dispatchers.IO) {
        val cleanName = if (displayName.endsWith(".pdf", true)) displayName else "$displayName.pdf"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/ClipperPDF")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return@withContext "Documents/ClipperPDF/$cleanName"
            }
        }
        val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir, "ClipperPDF")
        if (!fallbackDir.exists()) fallbackDir.mkdirs()
        val dest = File(fallbackDir, cleanName)
        sourceFile.copyTo(dest, overwrite = true)
        dest.absolutePath
    }

    private fun renderPageToBitmap(
        renderer: PdfRenderer,
        pageIndex: Int,
        maxEdgePx: Int,
        rotationDegrees: Int,
    ): Bitmap {
        renderer.openPage(pageIndex).use { page ->
            val longest = maxOf(page.width, page.height).coerceAtLeast(1)
            val scale = maxEdgePx.toFloat() / longest.toFloat()
            val w = (page.width * scale).toInt().coerceAtLeast(100)
            val h = (page.height * scale).toInt().coerceAtLeast(100)
            val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(base).drawColor(Color.WHITE)
            page.render(base, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val normRot = ((rotationDegrees % 360) + 360) % 360
            if (normRot == 0) return base
            val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
            val rotated = Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
            if (rotated !== base) base.recycle()
            return rotated
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxEdge * 2 || bounds.outHeight / sample > maxEdge * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document.pdf"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val s = c.getColumnIndex(OpenableColumns.SIZE)
                        if (n >= 0) c.getString(n)?.let { if (it.isNotBlank()) name = it }
                        if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                    }
                }
        }
        return name to size
    }
}
