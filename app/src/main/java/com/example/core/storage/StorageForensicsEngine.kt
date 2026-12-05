package com.example.core.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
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
 * Forensic Storage Investigation Engine:
 * - True StatFs volume telemetry
 * - Recursive scanner for app-accessible storage + user-granted SAF folders (Downloads, Media, etc.)
 * - Exact SHA-256 duplicate detection (size pre-grouped for O(n) speed)
 * - Hidden large file & old unused file discovery
 * - Persisted storage trend snapshots & safe confirmed cleanup controls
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
    ): StorageForensicReport = withContext(Dispatchers.IO) {
        val volume = readVolumeStats(context)
        val entries = mutableListOf<ScannedFileEntry>()

        // 1. Scan app-accessible local storage directories
        val localRoots = listOfNotNull(
            context.cacheDir to ("App Cache" to true),
            context.externalCacheDir?.let { it to ("External Cache" to true) },
            context.getExternalFilesDir(null)?.let { it to ("App Media & Exports" to false) },
            context.filesDir to ("App Data" to false),
        )
        localRoots.forEach { (dir, meta) ->
            collectLocalFiles(dir, meta.first, meta.second, entries, maxEntries = 1500)
        }

        // 2. Scan user-granted SAF folders (Downloads, Documents, Pictures, etc.)
        safTreeUris.forEach { treeUri ->
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root != null && root.exists()) {
                val rootName = root.name ?: "Selected Folder"
                collectSafFiles(root, rootName, entries, maxEntries = 2000)
            }
        }

        // 3. Exact SHA-256 Duplicate Detection (only hash files sharing identical non-zero byte size)
        val duplicates = findExactDuplicates(entries) { entry ->
            if (entry.isSafUri) {
                runCatching { context.contentResolver.openInputStream(Uri.parse(entry.pathOrUri)) }.getOrNull()
            } else {
                val f = File(entry.pathOrUri)
                if (f.exists() && f.isFile) runCatching { f.inputStream() }.getOrNull() else null
            }
        }

        val now = System.currentTimeMillis()
        val report = buildReport(
            volume = volume,
            entries = entries,
            duplicates = duplicates,
            largeThresholdBytes = largeThresholdBytes,
            unusedCutoffMs = now - unusedAgeDays * 86_400_000L,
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
        val scannedTotal = entries.sumOf { it.sizeBytes }
        val reclaimableDupes = duplicates.sumOf { it.reclaimableBytes }

        return StorageForensicReport(
            volume = volume,
            categoryTotals = categoryTotals,
            allFiles = entries.sortedByDescending { it.sizeBytes },
            largeFiles = largeFiles,
            oldUnusedFiles = oldUnused,
            duplicateGroups = duplicates.sortedByDescending { it.reclaimableBytes },
            scannedTotalBytes = scannedTotal,
            totalReclaimableDuplicateBytes = reclaimableDupes,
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
                        files = dupes.sortedByDescending { it.lastModifiedMs },
                    )
                }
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
     * Safely deletes confirmed files (strictly confined to app cache/externalFiles or user-granted SAF URIs).
     * Never deletes internal app vault/assistant databases.
     */
    suspend fun safelyDeleteEntries(
        context: Context,
        entries: List<ScannedFileEntry>,
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val protectedDirs = listOf("personal_vault", "local_assistant", "gallery_memory", "notification_inbox")
        var deletedCount = 0
        var reclaimedBytes = 0L

        val allowedLocalRoots = listOfNotNull(
            context.cacheDir.canonicalFile,
            context.externalCacheDir?.canonicalFile,
            context.getExternalFilesDir(null)?.canonicalFile,
        )

        for (entry in entries) {
            val ok = if (entry.isSafUri) {
                runCatching {
                    val doc = DocumentFile.fromSingleUri(context, Uri.parse(entry.pathOrUri))
                    doc != null && doc.delete()
                }.getOrDefault(false)
            } else {
                val file = File(entry.pathOrUri).canonicalFile
                val insideAllowed = allowedLocalRoots.any { root ->
                    file.path.startsWith(root.path + File.separator)
                }
                val isProtected = protectedDirs.any { file.path.contains(File.separator + it + File.separator) }
                if (insideAllowed && !isProtected && file.exists() && file.isFile) {
                    file.delete()
                } else {
                    false
                }
            }
            if (ok) {
                deletedCount++
                reclaimedBytes += entry.sizeBytes
            }
        }
        deletedCount to reclaimedBytes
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

    private fun collectLocalFiles(
        root: File,
        folderLabel: String,
        isCache: Boolean,
        out: MutableList<ScannedFileEntry>,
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
                    stack.add(child)
                } else if (child.isFile) {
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
                    out += ScannedFileEntry(
                        name = name,
                        pathOrUri = child.uri.toString(),
                        isSafUri = true,
                        folderLabel = folderLabel,
                        sizeBytes = child.length(),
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
