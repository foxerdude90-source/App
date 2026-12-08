package com.example.core.storage

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Forensic Storage Investigation & Duplicate Finder Engine:
 * - True StatFs volume telemetry
 * - Automatic MediaStore scanner (Photos, Videos, Audio, Downloads) when runtime media permission is granted
 * - Full shared storage scanner (Downloads, Documents, DCIM, Pictures, Movies, Music) when All Files Access is granted
 * - Optional SAF folder scanner + app storage scanner
 * - Exact SHA-256 duplicate detection (size pre-grouped for O(n) speed)
 * - Perceptual 64-bit dHash Similar Photo detection (detects burst, resized & re-compressed copies)
 * - APK installers, empty/temp junk, hidden large files, & old unused file discovery
 * - Safe confirmed cleanup with Android 11+ MediaStore.createDeleteRequest support
 */
object StorageForensicsEngine {

    fun classifyFileCategory(fileName: String, isCachePath: Boolean = false): StorageCategory {
        if (isCachePath) return StorageCategory.CACHE
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v" -> StorageCategory.VIDEO
            "jpg", "jpeg", "png", "webp", "heic", "gif", "bmp", "svg" -> StorageCategory.IMAGE
            "mp3", "wav", "m4a", "flac", "ogg", "aac", "opus" -> StorageCategory.AUDIO
            "pdf", "doc", "docx", "txt", "md", "csv", "xls", "xlsx", "ppt", "pptx", "json", "xml" -> StorageCategory.DOCUMENT
            "apk", "apks", "xapk", "aab" -> StorageCategory.APK
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz" -> StorageCategory.ARCHIVE
            "tmp", "cache", "bak", "log" -> StorageCategory.CACHE
            else -> StorageCategory.OTHER
        }
    }

    fun readVolumeStats(context: Context): StorageVolumeStats {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val avail = stat.availableBytes
        val used = (total - avail).coerceAtLeast(0L)
        val cacheBytes = dirSizeBytes(context.cacheDir) + (context.externalCacheDir?.let { dirSizeBytes(it) } ?: 0L)
        val filesBytes = dirSizeBytes(context.filesDir) + (context.getExternalFilesDir(null)?.let { dirSizeBytes(it) } ?: 0L)
        return StorageVolumeStats(
            totalBytes = total,
            availableBytes = avail,
            usedBytes = used,
            appCacheBytes = cacheBytes,
            appFilesBytes = filesBytes,
        )
    }

    suspend fun runForensicScan(
        context: Context,
        safTreeUris: List<Uri>,
        largeThresholdBytes: Long = 5L * 1024L * 1024L,
        unusedAgeDays: Int = 30,
        scanSimilarPhotos: Boolean = true,
    ): StorageForensicReport = withContext(Dispatchers.IO) {
        val volume = readVolumeStats(context)
        val entries = mutableListOf<ScannedFileEntry>()
        val seenKeys = hashSetOf<String>()

        // 1. Scan app-accessible local storage directories
        val localRoots = listOfNotNull(
            context.cacheDir to ("App Cache" to true),
            context.externalCacheDir?.let { it to ("External Cache" to true) },
            context.getExternalFilesDir(null)?.let { it to ("App Media & Exports" to false) },
            context.filesDir to ("App Data" to false),
        )
        localRoots.forEach { (dir, meta) ->
            collectLocalFiles(dir, meta.first, meta.second, entries, seenKeys, maxEntries = 1000)
        }

        // 2. Automatically scan device MediaStore (Photos, Videos, Audio, Downloads) when runtime permission granted
        var mediaStoreCount = 0
        if (DevicePermissionsHelper.hasMediaReadPermission(context)) {
            val before = entries.size
            collectMediaStoreFiles(context, entries, seenKeys, maxPerCollection = 1200)
            mediaStoreCount = (entries.size - before).coerceAtLeast(0)
        }

        // 3. Automatically scan public device storage directories when All Files Access is granted
        if (DevicePermissionsHelper.hasAllFilesAccess()) {
            collectSharedStorageDirectories(entries, seenKeys, maxEntries = 2000)
        }

        // 4. Scan user-granted SAF folders (Downloads, Documents, Pictures, etc.)
        safTreeUris.forEach { treeUri ->
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root != null && root.exists()) {
                val rootName = root.name ?: "Selected Folder"
                collectSafFiles(root, rootName, entries, seenKeys, maxEntries = 2000)
            }
        }

        // 5. Exact SHA-256 Duplicate Detection (only hash files sharing identical non-zero byte size)
        val duplicates = findExactDuplicates(entries) { entry ->
            openEntryStream(context, entry)
        }

        // 6. Perceptual 64-bit dHash Similar Photo Detection (excluding exact SHA-256 duplicates)
        val exactDuplicateIds = duplicates.flatMap { grp -> grp.files.map { it.id } }.toSet()
        val similarPhotos = if (scanSimilarPhotos) {
            val candidatePhotos = entries
                .filter { it.category == StorageCategory.IMAGE && it.sizeBytes > 2_048L && it.id !in exactDuplicateIds }
                .take(260)
            findSimilarPhotoGroups(candidatePhotos, maxHammingDistance = 6) { entry ->
                computeEntryPhotoDHash(context, entry)
            }
        } else {
            emptyList()
        }

        val now = System.currentTimeMillis()
        val report = buildReport(
            volume = volume,
            entries = entries,
            duplicates = duplicates,
            largeThresholdBytes = largeThresholdBytes,
            unusedCutoffMs = now - unusedAgeDays * 86_400_000L,
            similarPhotoGroups = similarPhotos,
            mediaStoreFileCount = mediaStoreCount,
        )

        recordTrendSnapshot(
            context = context,
            snapshot = StorageTrendSnapshot(
                timestampMs = now,
                usedBytes = volume.usedBytes,
                totalBytes = volume.totalBytes,
                scannedBytes = report.scannedTotalBytes,
            ),
        )
        report
    }

    /**
     * Pure deterministic report builder (also called directly by unit tests).
     */
    fun buildReport(
        volume: StorageVolumeStats,
        entries: List<ScannedFileEntry>,
        duplicates: List<DuplicateFileGroup>,
        largeThresholdBytes: Long,
        unusedCutoffMs: Long,
        similarPhotoGroups: List<SimilarPhotoGroup> = emptyList(),
        mediaStoreFileCount: Int = 0,
    ): StorageForensicReport {
        val categoryTotals = StorageCategory.entries.associateWith { cat ->
            entries.filter { it.category == cat }.sumOf { it.sizeBytes }
        }
        val largeFiles = entries
            .filter { it.sizeBytes >= largeThresholdBytes }
            .sortedByDescending { it.sizeBytes }
        val oldUnused = entries
            .filter { it.lastModifiedMs in 1L..unusedCutoffMs }
            .sortedBy { it.lastModifiedMs }
        val apkAndJunk = entries
            .filter {
                it.category == StorageCategory.APK ||
                    it.category == StorageCategory.CACHE ||
                    it.sizeBytes == 0L
            }
            .sortedByDescending { it.sizeBytes }
        val scannedTotal = entries.sumOf { it.sizeBytes }
        val reclaimableDupes = duplicates.sumOf { it.reclaimableBytes }
        val reclaimableSimilar = similarPhotoGroups.sumOf { it.reclaimableBytes }

        return StorageForensicReport(
            volume = volume,
            categoryTotals = categoryTotals,
            allFiles = entries.sortedByDescending { it.sizeBytes },
            largeFiles = largeFiles,
            oldUnusedFiles = oldUnused,
            duplicateGroups = duplicates.sortedByDescending { it.reclaimableBytes },
            similarPhotoGroups = similarPhotoGroups.sortedByDescending { it.reclaimableBytes },
            apkAndJunkFiles = apkAndJunk,
            scannedTotalBytes = scannedTotal,
            totalReclaimableDuplicateBytes = reclaimableDupes,
            totalReclaimableSimilarBytes = reclaimableSimilar,
            mediaStoreFileCount = mediaStoreFileCount,
        )
    }

    /**
     * Pure exact SHA-256 duplicate finder (pre-filtered by identical size > 0).
     */
    fun findExactDuplicates(
        entries: List<ScannedFileEntry>,
        streamProvider: (ScannedFileEntry) -> InputStream?,
    ): List<DuplicateFileGroup> {
        val bySize = entries.filter { it.sizeBytes > 0L }.groupBy { it.sizeBytes }
        val groups = mutableListOf<DuplicateFileGroup>()
        for ((size, sameSizeFiles) in bySize) {
            if (sameSizeFiles.size < 2) continue
            val byHash = mutableMapOf<String, MutableList<ScannedFileEntry>>()
            for (file in sameSizeFiles) {
                val hash = file.sha256 ?: streamProvider(file)?.use { computeSha256(it) } ?: continue
                byHash.getOrPut(hash) { mutableListOf() }.add(file.copy(sha256 = hash))
            }
            for ((hash, dupes) in byHash) {
                if (dupes.size >= 2) {
                    groups += DuplicateFileGroup(
                        sha256 = hash,
                        sizeBytes = size,
                        files = dupes.sortedWith(
                            compareByDescending<ScannedFileEntry> { it.pixelArea }
                                .thenByDescending { it.lastModifiedMs },
                        ),
                    )
                }
            }
        }
        return groups.sortedByDescending { it.reclaimableBytes }
    }

    /**
     * Computes a 64-bit Perceptual Difference Hash (dHash) for any Bitmap.
     * Invariant to resolution scaling, minor JPEG re-compression, and brightness drift.
     */
    fun computePhotoDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        val pixels = IntArray(9 * 8)
        scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
        if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()

        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val rowOff = y * 9
            for (x in 0 until 8) {
                val left = luma(pixels[rowOff + x])
                val right = luma(pixels[rowOff + x + 1])
                if (left > right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance(hashA: Long, hashB: Long): Int =
        java.lang.Long.bitCount(hashA xor hashB)

    /**
     * Clusters visually near-duplicate photos using 64-bit dHash Hamming distance <= [maxHammingDistance].
     * Always sorts the highest-resolution / largest original photo first ("Keep Best").
     */
    fun findSimilarPhotoGroups(
        photoEntries: List<ScannedFileEntry>,
        maxHammingDistance: Int = 6,
        dHashProvider: (ScannedFileEntry) -> Long?,
    ): List<SimilarPhotoGroup> {
        val hashed = photoEntries.mapNotNull { entry ->
            val h = entry.dHash ?: dHashProvider(entry) ?: return@mapNotNull null
            entry.copy(dHash = h)
        }
        if (hashed.size < 2) return emptyList()

        val visited = BooleanArray(hashed.size)
        val groups = mutableListOf<SimilarPhotoGroup>()

        for (i in hashed.indices) {
            if (visited[i]) continue
            val seed = hashed[i]
            val seedHash = seed.dHash ?: continue
            val cluster = mutableListOf(seed)
            var worstDist = 0
            visited[i] = true

            for (j in i + 1 until hashed.size) {
                if (visited[j]) continue
                val other = hashed[j]
                val otherHash = other.dHash ?: continue
                val dist = hammingDistance(seedHash, otherHash)
                if (dist <= maxHammingDistance) {
                    visited[j] = true
                    cluster += other
                    if (dist > worstDist) worstDist = dist
                }
            }

            if (cluster.size >= 2) {
                val sorted = cluster.sortedWith(
                    compareByDescending<ScannedFileEntry> { it.pixelArea }
                        .thenByDescending { it.sizeBytes }
                        .thenBy { it.lastModifiedMs },
                )
                val similarityPct = (((64 - worstDist) / 64.0) * 100.0).toInt().coerceIn(75, 99)
                groups += SimilarPhotoGroup(
                    id = "sim_${seedHash.toULong().toString(16)}_${sorted.size}",
                    similarityPercent = similarityPct,
                    files = sorted,
                )
            }
        }
        return groups.sortedByDescending { it.reclaimableBytes }
    }

    fun computeSha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Safely deletes confirmed files across app cache/files, user-granted SAF URIs,
     * shared storage (when All Files Access is granted), and MediaStore URIs.
     * On Android 11+ (API 30+), MediaStore items owned by other apps are returned in
     * [SafeCleanupResult.pendingMediaStoreDeleteUris] so the UI can invoke the native
     * `MediaStore.createDeleteRequest` system confirmation dialog.
     */
    suspend fun safelyDeleteEntriesDetailed(
        context: Context,
        entries: List<ScannedFileEntry>,
    ): SafeCleanupResult = withContext(Dispatchers.IO) {
        val protectedDirs = listOf("personal_vault", "local_assistant", "gallery_memory", "notification_inbox")
        var deletedCount = 0
        var reclaimedBytes = 0L
        val pendingMediaStore = mutableListOf<Uri>()

        val allowedLocalRoots = buildList {
            add(context.cacheDir.canonicalFile)
            context.externalCacheDir?.canonicalFile?.let { add(it) }
            context.getExternalFilesDir(null)?.canonicalFile?.let { add(it) }
            if (DevicePermissionsHelper.hasAllFilesAccess()) {
                runCatching { Environment.getExternalStorageDirectory().canonicalFile }.getOrNull()?.let { add(it) }
            }
        }

        for (entry in entries) {
            when {
                entry.isMediaStoreUri -> {
                    val uri = Uri.parse(entry.pathOrUri)
                    val deletedDirectly = runCatching {
                        context.contentResolver.delete(uri, null, null) > 0
                    }.getOrDefault(false)
                    if (deletedDirectly) {
                        deletedCount++
                        reclaimedBytes += entry.sizeBytes
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        pendingMediaStore += uri
                    }
                }

                entry.isSafUri -> {
                    val ok = runCatching {
                        val doc = DocumentFile.fromSingleUri(context, Uri.parse(entry.pathOrUri))
                        doc != null && doc.delete()
                    }.getOrDefault(false)
                    if (ok) {
                        deletedCount++
                        reclaimedBytes += entry.sizeBytes
                    }
                }

                else -> {
                    val file = File(entry.pathOrUri).canonicalFile
                    val insideAllowed = allowedLocalRoots.any { root ->
                        file.path.startsWith(root.path + File.separator)
                    }
                    val isProtected = protectedDirs.any { file.path.contains(File.separator + it + File.separator) }
                    if (insideAllowed && !isProtected && file.exists() && file.isFile && file.delete()) {
                        deletedCount++
                        reclaimedBytes += entry.sizeBytes
                    }
                }
            }
        }
        SafeCleanupResult(
            deletedCount = deletedCount,
            reclaimedBytes = reclaimedBytes,
            pendingMediaStoreDeleteUris = pendingMediaStore,
        )
    }

    suspend fun safelyDeleteEntries(
        context: Context,
        entries: List<ScannedFileEntry>,
    ): Pair<Int, Long> {
        val res = safelyDeleteEntriesDetailed(context, entries)
        return res.deletedCount to res.reclaimedBytes
    }

    suspend fun purgeAppCaches(context: Context): Long = withContext(Dispatchers.IO) {
        var reclaimed = 0L
        listOfNotNull(context.cacheDir, context.externalCacheDir).forEach { root ->
            root.walkBottomUp().forEach { f ->
                if (f != root && f.isFile) {
                    val len = f.length()
                    if (f.delete()) reclaimed += len
                }
            }
        }
        reclaimed
    }

    fun loadTrendSnapshots(context: Context): List<StorageTrendSnapshot> {
        val file = File(ensureDir(context), "trends.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        StorageTrendSnapshot(
                            timestampMs = o.optLong("timestampMs"),
                            usedBytes = o.optLong("usedBytes"),
                            totalBytes = o.optLong("totalBytes"),
                            scannedBytes = o.optLong("scannedBytes"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordTrendSnapshot(context: Context, snapshot: StorageTrendSnapshot): List<StorageTrendSnapshot> {
        val existing = loadTrendSnapshots(context)
        val updated = (existing + snapshot).takeLast(24)
        val arr = JSONArray()
        updated.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("timestampMs", s.timestampMs)
                    put("usedBytes", s.usedBytes)
                    put("totalBytes", s.totalBytes)
                    put("scannedBytes", s.scannedBytes)
                },
            )
        }
        File(ensureDir(context), "trends.json").writeText(arr.toString(), Charsets.UTF_8)
        return updated
    }

    private fun openEntryStream(context: Context, entry: ScannedFileEntry): InputStream? =
        if (entry.isSafUri || entry.isMediaStoreUri) {
            runCatching { context.contentResolver.openInputStream(Uri.parse(entry.pathOrUri)) }.getOrNull()
        } else {
            val f = File(entry.pathOrUri)
            if (f.exists() && f.isFile) runCatching { f.inputStream() }.getOrNull() else null
        }

    private fun computeEntryPhotoDHash(context: Context, entry: ScannedFileEntry): Long? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openEntryStream(context, entry)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while (w / sample > 96 || h / sample > 96) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = openEntryStream(context, entry)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            ?: return null
        return try {
            computePhotoDHash(bmp)
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    private fun luma(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    private fun collectMediaStoreFiles(
        context: Context,
        out: MutableList<ScannedFileEntry>,
        seenKeys: MutableSet<String>,
        maxPerCollection: Int,
    ) {
        queryMediaCollection(
            context = context,
            collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            defaultCategory = StorageCategory.IMAGE,
            includeDimensions = true,
            out = out,
            seenKeys = seenKeys,
            maxItems = maxPerCollection,
        )
        queryMediaCollection(
            context = context,
            collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            defaultCategory = StorageCategory.VIDEO,
            includeDimensions = true,
            out = out,
            seenKeys = seenKeys,
            maxItems = maxPerCollection,
        )
        queryMediaCollection(
            context = context,
            collectionUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            defaultCategory = StorageCategory.AUDIO,
            includeDimensions = false,
            out = out,
            seenKeys = seenKeys,
            maxItems = maxPerCollection,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaCollection(
                context = context,
                collectionUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                defaultCategory = null,
                includeDimensions = false,
                out = out,
                seenKeys = seenKeys,
                maxItems = maxPerCollection,
            )
        }
    }

    private fun queryMediaCollection(
        context: Context,
        collectionUri: Uri,
        defaultCategory: StorageCategory?,
        includeDimensions: Boolean,
        out: MutableList<ScannedFileEntry>,
        seenKeys: MutableSet<String>,
        maxItems: Int,
    ) {
        val cols = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cols += MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
        }
        if (includeDimensions) {
            cols += MediaStore.MediaColumns.WIDTH
            cols += MediaStore.MediaColumns.HEIGHT
        }
        runCatching {
            context.contentResolver.query(
                collectionUri,
                cols.toTypedArray(),
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val bucketIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }
                val wIdx = if (includeDimensions) cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH) else -1
                val hIdx = if (includeDimensions) cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT) else -1

                var added = 0
                while (cursor.moveToNext() && added < maxItems) {
                    if (idIdx < 0 || nameIdx < 0) break
                    val rowId = cursor.getLong(idIdx)
                    val name = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: continue
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modMs = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) * 1000L else 0L
                    val bucket = if (bucketIdx >= 0) cursor.getString(bucketIdx)?.takeIf { it.isNotBlank() } else null
                    val width = if (wIdx >= 0 && !cursor.isNull(wIdx)) cursor.getInt(wIdx) else 0
                    val height = if (hIdx >= 0 && !cursor.isNull(hIdx)) cursor.getInt(hIdx) else 0

                    val contentUri = ContentUris.withAppendedId(collectionUri, rowId)
                    val dedupKey = "${name.lowercase(Locale.US)}:$size:${bucket.orEmpty().lowercase(Locale.US)}"
                    if (!seenKeys.add(dedupKey)) continue

                    out += ScannedFileEntry(
                        name = name,
                        pathOrUri = contentUri.toString(),
                        isSafUri = false,
                        folderLabel = bucket ?: defaultCategory?.label ?: "Device Storage",
                        sizeBytes = size,
                        lastModifiedMs = modMs,
                        category = defaultCategory ?: classifyFileCategory(name, isCachePath = false),
                        isMediaStoreUri = true,
                        widthPx = width,
                        heightPx = height,
                    )
                    added++
                }
            }
        }
    }

    private fun collectSharedStorageDirectories(
        out: MutableList<ScannedFileEntry>,
        seenKeys: MutableSet<String>,
        maxEntries: Int,
    ) {
        val publicDirs = listOf(
            Environment.DIRECTORY_DOWNLOADS to "Downloads",
            Environment.DIRECTORY_DOCUMENTS to "Documents",
            Environment.DIRECTORY_DCIM to "DCIM",
            Environment.DIRECTORY_PICTURES to "Pictures",
            Environment.DIRECTORY_MOVIES to "Movies",
            Environment.DIRECTORY_MUSIC to "Music",
        )
        publicDirs.forEach { (envType, label) ->
            val dir = runCatching { Environment.getExternalStoragePublicDirectory(envType) }.getOrNull()
            if (dir != null && dir.exists() && dir.canRead()) {
                collectLocalFiles(dir, label, isCache = false, out = out, seenKeys = seenKeys, maxEntries = out.size + maxEntries)
            }
        }
    }

    private fun collectLocalFiles(
        root: File,
        folderLabel: String,
        isCache: Boolean,
        out: MutableList<ScannedFileEntry>,
        seenKeys: MutableSet<String>,
        maxEntries: Int,
    ) {
        if (!root.exists()) return
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty() && out.size < maxEntries) {
            val cur = stack.removeLast()
            val children = cur.listFiles() ?: continue
            for (child in children) {
                if (out.size >= maxEntries) break
                if (child.isDirectory) {
                    if (child.name != "Android") stack.add(child)
                } else if (child.isFile) {
                    val parentLabel = child.parentFile?.name?.takeIf { it.isNotBlank() } ?: folderLabel
                    val dedupKey = "${child.name.lowercase(Locale.US)}:${child.length()}:${parentLabel.lowercase(Locale.US)}"
                    if (!seenKeys.add(dedupKey)) continue
                    out += ScannedFileEntry(
                        name = child.name,
                        pathOrUri = child.absolutePath,
                        isSafUri = false,
                        folderLabel = folderLabel,
                        sizeBytes = child.length(),
                        lastModifiedMs = child.lastModified(),
                        category = classifyFileCategory(child.name, isCache),
                    )
                }
            }
        }
    }

    private fun collectSafFiles(
        root: DocumentFile,
        folderLabel: String,
        out: MutableList<ScannedFileEntry>,
        seenKeys: MutableSet<String>,
        maxEntries: Int,
    ) {
        val queue = ArrayDeque<Pair<DocumentFile, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty() && out.size < maxEntries) {
            val (dir, depth) = queue.removeFirst()
            if (depth > 5) continue
            for (child in dir.listFiles()) {
                if (out.size >= maxEntries) break
                if (child.isDirectory) {
                    queue.add(child to depth + 1)
                } else if (child.isFile) {
                    val name = child.name ?: "unknown"
                    val len = child.length()
                    val dedupKey = "${name.lowercase(Locale.US)}:$len:${folderLabel.lowercase(Locale.US)}"
                    if (!seenKeys.add(dedupKey)) continue
                    out += ScannedFileEntry(
                        name = name,
                        pathOrUri = child.uri.toString(),
                        isSafUri = true,
                        folderLabel = folderLabel,
                        sizeBytes = len,
                        lastModifiedMs = child.lastModified(),
                        category = classifyFileCategory(name, isCachePath = false),
                    )
                }
            }
        }
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun ensureDir(context: Context): File =
        File(context.filesDir, "storage_forensics").apply { if (!exists()) mkdirs() }
}
