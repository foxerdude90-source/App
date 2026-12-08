package com.example.core.gallerymemory

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.min

/**
 * Pure on-device Screenshot & Gallery Knowledge Database Engine.
 * - Uses ML Kit Text Recognition (bundled offline model) to scan every selected image individually.
 * - Automatically extracts receipts, addresses, products, messages, dates, URLs, phones, emails, codes.
 * - Provides typo-tolerant full-text search across the personal gallery index.
 */
object GalleryOcrMemoryEngine {

    private val AMOUNT_REGEX = Regex("""(?:\$|€|£|₹|USD\s*|EUR\s*|INR\s*|Rs\.?\s*)\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?""", RegexOption.IGNORE_CASE)
    private val DATE_REGEX = Regex(
        """\b(?:\d{4}-\d{2}-\d{2}|\d{1,2}[/-]\d{1,2}[/-]\d{2,4}|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{1,2}(?:,?\s+\d{2,4})?|\d{1,2}\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*(?:\s+\d{2,4})?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ADDRESS_REGEX = Regex(
        """\b\d{1,5}\s+[A-Za-z0-9.\- ]{2,35}\s+(?:St|Street|Ave|Avenue|Rd|Road|Blvd|Boulevard|Ln|Lane|Dr|Drive|Way|Ct|Court|Pl|Place|Sector|Block|Nagar|Colony)\b[^\n]{0,35}""",
        RegexOption.IGNORE_CASE,
    )
    private val URL_REGEX = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val EMAIL_REGEX = Regex("""[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}""")
    private val PHONE_REGEX = Regex("""(?:\+?\d{1,3}[\s-]?)?(?:\(\d{3}\)|\d{3})[\s.-]?\d{3}[\s.-]?\d{4}""")
    private val CODE_REGEX = Regex("""\b(?:ORD|INV|TRK|SKU|REF|OTP|TXN|AWB|PNR)[-#:\s]?[A-Z0-9]{4,14}\b""", RegexOption.IGNORE_CASE)
    private val OTP_CONTEXT_REGEX = Regex("""(?i)\b(?:otp|verification\s+code|passcode|security\s+code|pin|coupon|promo(?:\s+code)?)\s*(?:is|:|#|-)?\s*([A-Z0-9][A-Z0-9-]{3,14})\b""")

    /**
     * Deterministically extracts structured entities and assigns smart collections from OCR text.
     */
    fun classifyAndExtract(ocrText: String): Pair<List<MemoryCollection>, DetectedEntities> {
        val text = ocrText.trim()
        if (text.isEmpty()) {
            return listOf(MemoryCollection.NOTES) to DetectedEntities()
        }

        val amounts = AMOUNT_REGEX.findAll(text).map { it.value.trim() }.distinct().take(10).toList()
        val dates = DATE_REGEX.findAll(text).map { it.value.trim() }.distinct().take(10).toList()
        val addresses = ADDRESS_REGEX.findAll(text).map { it.value.trim() }.distinct().take(6).toList()
        val urls = URL_REGEX.findAll(text).map { it.value.trim() }.distinct().take(8).toList()
        val emails = EMAIL_REGEX.findAll(text).map { it.value.trim() }.distinct().take(8).toList()
        val phones = PHONE_REGEX.findAll(text).map { it.value.trim() }.distinct().take(8).toList()
        val directCodes = CODE_REGEX.findAll(text).map { it.value.trim() }.filter { it.any(Char::isDigit) }
        val otpCodes = OTP_CONTEXT_REGEX.findAll(text).map { it.groupValues[1].trim() }.filter { it.any(Char::isDigit) }
        val codes = (directCodes + otpCodes).distinct().take(10).toList()

        val lower = text.lowercase(Locale.US)
        val collections = linkedSetOf<MemoryCollection>()

        val receiptSignals = listOf("receipt", "subtotal", "total", "tax", "gst", "vat", "invoice", "paid", "cashier", "change due", "order #", "transaction")
        if ((amounts.isNotEmpty() && receiptSignals.any { lower.contains(it) }) ||
            receiptSignals.count { lower.contains(it) } >= 2
        ) {
            collections += MemoryCollection.RECEIPTS
        }

        val addressSignals = listOf("zip", "postal", "pin code", "deliver to", "shipping address", "street", "avenue", "apt ", "suite ")
        if (addresses.isNotEmpty() || addressSignals.count { lower.contains(it) } >= 2) {
            collections += MemoryCollection.ADDRESSES
        }

        val productSignals = listOf("add to cart", "buy now", "in stock", "mrp", "wishlist", "free delivery", "rating", "reviews", "sku", "off", "specs", "model")
        if (productSignals.count { lower.contains(it) } >= 2 || (amounts.isNotEmpty() && productSignals.any { lower.contains(it) })) {
            collections += MemoryCollection.PRODUCTS
        }

        val chatTimeMatches = Regex("""\b\d{1,2}:\d{2}\s?(?:am|pm)?\b""", RegexOption.IGNORE_CASE).findAll(text).count()
        val messageSignals = listOf("delivered", "seen", "typing", "online", "replied to", "yesterday", "today", "message", "sent you", "unread")
        if (chatTimeMatches >= 2 || messageSignals.count { lower.contains(it) } >= 2) {
            collections += MemoryCollection.MESSAGES
        }

        val eventSignals = listOf("appointment", "meeting", "deadline", "flight", "boarding", "check-in", "ticket", "event", "calendar", "due date", "expires")
        if (dates.isNotEmpty() || eventSignals.any { lower.contains(it) }) {
            collections += MemoryCollection.DATES
        }

        if (urls.isNotEmpty() || codes.isNotEmpty() || emails.isNotEmpty()) {
            collections += MemoryCollection.CODES_LINKS
        }

        if (collections.isEmpty()) {
            collections += MemoryCollection.NOTES
        }

        return collections.toList() to DetectedEntities(
            amounts = amounts,
            dates = dates,
            addresses = addresses,
            urls = urls,
            phones = phones,
            emails = emails,
            codes = codes,
        )
    }

    /**
     * Collects image documents recursively from a user-granted SAF folder tree (e.g., Screenshots, DCIM).
     */
    suspend fun collectImagesFromTreeUri(
        context: Context,
        treeUri: Uri,
        maxImages: Int = 200,
    ): List<Triple<Uri, String, Long>> = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
        val results = mutableListOf<Triple<Uri, String, Long>>()
        val queue = ArrayDeque<Pair<DocumentFile, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty() && results.size < maxImages) {
            val (dir, depth) = queue.removeFirst()
            if (depth > 4) continue
            for (child in dir.listFiles()) {
                if (results.size >= maxImages) break
                if (child.isDirectory) {
                    val name = child.name.orEmpty()
                    if (!name.startsWith(".")) queue.add(child to depth + 1)
                } else if (child.isFile) {
                    val mime = child.type.orEmpty().lowercase(Locale.US)
                    val name = child.name.orEmpty()
                    val isImg = mime.startsWith("image/") ||
                        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) ||
                        name.endsWith(".png", true) || name.endsWith(".webp", true)
                    if (isImg) {
                        results += Triple(child.uri, name.ifBlank { "image.jpg" }, child.length())
                    }
                }
            }
        }
        results
    }

    /**
     * Automatically queries device gallery photos directly via MediaStore.Images without manual
     * folder picking once READ_MEDIA_IMAGES (API 33+) or READ_EXTERNAL_STORAGE (API <= 32) is granted.
     */
    suspend fun queryDeviceGalleryPhotos(
        context: Context,
        albumFilter: String? = null,
        maxImages: Int = 500,
    ): List<DeviceGalleryPhoto> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection += MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        }
        val selection = if (!albumFilter.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} = ?"
        } else {
            null
        }
        val selectionArgs = if (selection != null) arrayOf(albumFilter!!) else null

        val photos = mutableListOf<DeviceGalleryPhoto>()
        runCatching {
            context.contentResolver.query(
                collection,
                projection.toTypedArray(),
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                val dateIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val bucketIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }
                while (cursor.moveToNext() && photos.size < maxImages) {
                    if (idIdx < 0) break
                    val rowId = cursor.getLong(idIdx)
                    val uri = ContentUris.withAppendedId(collection, rowId)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val dateAdded = if (dateIdx >= 0 && !cursor.isNull(dateIdx)) cursor.getLong(dateIdx) * 1000L else System.currentTimeMillis()
                    val bucket = if (bucketIdx >= 0) cursor.getString(bucketIdx)?.takeIf { it.isNotBlank() } else null
                    val resolvedAlbum = bucket ?: "Gallery"
                    if (!albumFilter.isNullOrBlank() && selection == null && !resolvedAlbum.equals(albumFilter, ignoreCase = true)) {
                        continue
                    }
                    photos += DeviceGalleryPhoto(
                        uri = uri,
                        displayName = name ?: "IMG_$rowId.jpg",
                        albumName = resolvedAlbum,
                        sizeBytes = size,
                        dateAddedMs = dateAdded,
                    )
                }
            }
        }
        photos
    }

    fun summarizeAlbums(photos: List<DeviceGalleryPhoto>): List<GalleryAlbumSummary> =
        photos.groupBy { it.albumName }
            .map { (album, list) -> GalleryAlbumSummary(albumName = album, photoCount = list.size) }
            .sortedWith(
                compareByDescending<GalleryAlbumSummary> { it.albumName.equals("Screenshots", ignoreCase = true) }
                    .thenByDescending { it.photoCount },
            )

    fun buildOcrDigestReport(memories: List<IndexedImageMemory>): String = buildString {
        appendLine("# Clipper Gallery OCR & Visual Memory Digest")
        appendLine("Total indexed images: ${memories.size}")
        appendLine()
        memories.forEachIndexed { idx, mem ->
            appendLine("## ${idx + 1}. ${mem.displayName} (${mem.folderName})")
            appendLine("Collections: ${mem.collections.joinToString(", ") { it.label }}")
            if (mem.entities.amounts.isNotEmpty()) appendLine("Amounts: ${mem.entities.amounts.joinToString(", ")}")
            if (mem.entities.dates.isNotEmpty()) appendLine("Dates: ${mem.entities.dates.joinToString(", ")}")
            if (mem.entities.codes.isNotEmpty()) appendLine("Codes/OTPs: ${mem.entities.codes.joinToString(", ")}")
            if (mem.entities.phones.isNotEmpty()) appendLine("Phones: ${mem.entities.phones.joinToString(", ")}")
            if (mem.entities.emails.isNotEmpty()) appendLine("Emails: ${mem.entities.emails.joinToString(", ")}")
            if (mem.entities.urls.isNotEmpty()) appendLine("URLs: ${mem.entities.urls.joinToString(", ")}")
            if (mem.entities.addresses.isNotEmpty()) appendLine("Addresses: ${mem.entities.addresses.joinToString(" | ")}")
            appendLine()
            appendLine(mem.extractedText.ifBlank { "(No text detected)" })
            appendLine()
            appendLine("---")
            appendLine()
        }
    }

    /**
     * Scans a single image URI with on-device ML Kit OCR and produces an IndexedImageMemory.
     */
    suspend fun scanSingleImage(
        context: Context,
        uri: Uri,
        fallbackName: String? = null,
        folderName: String = "Gallery",
    ): IndexedImageMemory? = withContext(Dispatchers.IO) {
        var displayName = fallbackName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "screenshot.png"
        var sizeBytes = 0L
        var lastModified = System.currentTimeMillis()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0) cursor.getString(nIdx)?.let { if (it.isNotBlank()) displayName = it }
                    if (sIdx >= 0 && !cursor.isNull(sIdx)) sizeBytes = cursor.getLong(sIdx)
                }
            }
        }

        val bitmap = decodeScaledBitmap(context, uri, maxDimension = 1600) ?: return@withContext null
        val extractedText = try {
            runMlKitOcr(bitmap)
        } finally {
            bitmap.recycle()
        }

        val (collections, entities) = classifyAndExtract(extractedText)
        IndexedImageMemory(
            uriString = uri.toString(),
            displayName = displayName,
            folderName = folderName,
            sizeBytes = sizeBytes,
            capturedAtMs = lastModified,
            extractedText = extractedText,
            collections = collections,
            entities = entities,
        )
    }

    private suspend fun runMlKitOcr(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        return try {
            suspendCancellableCoroutine { cont ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(visionText.text.orEmpty().trim())
                    }
                    .addOnFailureListener { err ->
                        if (cont.isActive) cont.resumeWithException(err)
                    }
            }
        } finally {
            recognizer.close()
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (origW / sampleSize > maxDimension * 2 || origH / sampleSize > maxDimension * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    /**
     * Typo-tolerant memory search ("find something using words you remember").
     */
    fun searchMemory(
        items: List<IndexedImageMemory>,
        query: String,
        collectionFilter: MemoryCollection = MemoryCollection.ALL,
    ): List<MemorySearchHit> {
        val filtered = if (collectionFilter == MemoryCollection.ALL) {
            items
        } else {
            items.filter { collectionFilter in it.collections }
        }
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return filtered
                .sortedByDescending { it.scannedAtMs }
                .map { mem ->
                    MemorySearchHit(
                        memory = mem,
                        score = 1.0,
                        matchedSnippet = mem.extractedText.replace('\n', ' ').take(150)
                            .ifBlank { "(No text detected in image)" },
                        matchedTerms = emptyList(),
                    )
                }
        }

        val queryLower = trimmed.lowercase(Locale.US)
        val queryTokens = Regex("[a-zA-Z0-9$€£₹.@-]+").findAll(queryLower).map { it.value }.toList()
        if (queryTokens.isEmpty()) return emptyList()

        return filtered.mapNotNull { mem ->
            val searchable = buildString {
                append(mem.displayName).append('\n')
                append(mem.extractedText).append('\n')
                append(mem.entities.amounts.joinToString(" ")).append(' ')
                append(mem.entities.addresses.joinToString(" ")).append(' ')
                append(mem.entities.dates.joinToString(" ")).append(' ')
                append(mem.entities.codes.joinToString(" ")).append(' ')
                append(mem.collections.joinToString(" ") { it.label })
            }
            val lowerSearchable = searchable.lowercase(Locale.US)
            val docWords = Regex("[a-zA-Z0-9]+").findAll(lowerSearchable).map { it.value }.distinct().toList()

            var score = 0.0
            val matchedTerms = mutableListOf<String>()
            var firstHitIndex = -1

            if (queryLower.length >= 3 && lowerSearchable.contains(queryLower)) {
                score += 12.0
                firstHitIndex = mem.extractedText.lowercase(Locale.US).indexOf(queryLower)
            }

            for (token in queryTokens) {
                val exactIdx = lowerSearchable.indexOf(token)
                if (exactIdx >= 0) {
                    score += 5.0
                    matchedTerms += token
                    if (firstHitIndex < 0) {
                        val inOcr = mem.extractedText.lowercase(Locale.US).indexOf(token)
                        if (inOcr >= 0) firstHitIndex = inOcr
                    }
                } else if (token.length >= 4) {
                    // Fuzzy OCR tolerance (1 edit distance)
                    val fuzzy = docWords.firstOrNull { w ->
                        abs(w.length - token.length) <= 1 && levenshtein(w, token) <= 1
                    }
                    if (fuzzy != null) {
                        score += 2.8
                        matchedTerms += fuzzy
                        if (firstHitIndex < 0) {
                            val inOcr = mem.extractedText.lowercase(Locale.US).indexOf(fuzzy)
                            if (inOcr >= 0) firstHitIndex = inOcr
                        }
                    }
                }
            }

            if (score <= 0.0) return@mapNotNull null

            val raw = mem.extractedText.replace('\n', ' ').trim()
            val snippet = if (raw.isEmpty()) {
                mem.displayName
            } else {
                val start = (firstHitIndex - 45).coerceAtLeast(0)
                val end = ((if (firstHitIndex >= 0) firstHitIndex else 0) + 135).coerceAtMost(raw.length)
                (if (start > 0) "…" else "") + raw.substring(start, end) + (if (end < raw.length) "…" else "")
            }

            MemorySearchHit(
                memory = mem,
                score = score,
                matchedSnippet = snippet,
                matchedTerms = matchedTerms.distinct(),
            )
        }.sortedByDescending { it.score }
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        val dp = IntArray(n + 1) { it }
        for (i in 1..m) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..n) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[n]
    }

    // --- Local Persistence ---
    fun loadIndex(context: Context): List<IndexedImageMemory> {
        val file = File(ensureDir(context), "memory_index.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val colArr = o.optJSONArray("collections")
                    val cols = buildList {
                        if (colArr != null) {
                            for (c in 0 until colArr.length()) {
                                runCatching { MemoryCollection.valueOf(colArr.getString(c)) }.getOrNull()?.let { add(it) }
                            }
                        }
                    }.ifEmpty { listOf(MemoryCollection.NOTES) }
                    val entObj = o.optJSONObject("entities")
                    val entities = DetectedEntities(
                        amounts = entObj.stringList("amounts"),
                        dates = entObj.stringList("dates"),
                        addresses = entObj.stringList("addresses"),
                        urls = entObj.stringList("urls"),
                        phones = entObj.stringList("phones"),
                        emails = entObj.stringList("emails"),
                        codes = entObj.stringList("codes"),
                    )
                    add(
                        IndexedImageMemory(
                            id = o.optString("id"),
                            uriString = o.optString("uriString"),
                            displayName = o.optString("displayName"),
                            folderName = o.optString("folderName", "Gallery"),
                            sizeBytes = o.optLong("sizeBytes"),
                            capturedAtMs = o.optLong("capturedAtMs"),
                            scannedAtMs = o.optLong("scannedAtMs"),
                            extractedText = o.optString("extractedText"),
                            collections = cols,
                            entities = entities,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveIndex(context: Context, items: List<IndexedImageMemory>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("uriString", item.uriString)
                    put("displayName", item.displayName)
                    put("folderName", item.folderName)
                    put("sizeBytes", item.sizeBytes)
                    put("capturedAtMs", item.capturedAtMs)
                    put("scannedAtMs", item.scannedAtMs)
                    put("extractedText", item.extractedText)
                    put("collections", JSONArray(item.collections.map { it.name }))
                    put(
                        "entities",
                        JSONObject().apply {
                            put("amounts", JSONArray(item.entities.amounts))
                            put("dates", JSONArray(item.entities.dates))
                            put("addresses", JSONArray(item.entities.addresses))
                            put("urls", JSONArray(item.entities.urls))
                            put("phones", JSONArray(item.entities.phones))
                            put("emails", JSONArray(item.entities.emails))
                            put("codes", JSONArray(item.entities.codes))
                        },
                    )
                },
            )
        }
        File(ensureDir(context), "memory_index.json").writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun JSONObject?.stringList(key: String): List<String> {
        val arr = this?.optJSONArray(key) ?: return emptyList()
        return buildList { for (i in 0 until arr.length()) add(arr.getString(i)) }
    }

    private fun ensureDir(context: Context): File =
        File(context.filesDir, "gallery_memory").apply { if (!exists()) mkdirs() }
}
