package com.example.core.workspace

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.core.storage.StorageForensicsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Unified Intelligent File Workspace Engine:
 * - Indexes Downloads, APKs, PDFs, Documents, Photos, Videos, Archives & Duplicate Files
 * - Multi-facet search, category/size/extension filter & sort
 * - Exact SHA-256 duplicate tagging
 * - Bulk Rename engine with live dry-run preview & safe filename sanitization
 * - Deep metadata inspector (SHA-256, text preview, ZIP/APK contents, PDF page count)
 */
object FileWorkspaceEngine {

    fun classifyCategory(fileName: String, folderName: String): WorkspaceCategory {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "apk", "apks", "xapk", "aab" -> WorkspaceCategory.APKS
            "pdf" -> WorkspaceCategory.PDFS
            "doc", "docx", "txt", "md", "csv", "xls", "xlsx", "ppt", "pptx", "json", "xml", "rtf", "log" -> WorkspaceCategory.DOCUMENTS
            "jpg", "jpeg", "png", "webp", "heic", "gif", "bmp", "svg" -> WorkspaceCategory.PHOTOS
            "mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v" -> WorkspaceCategory.VIDEOS
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz" -> WorkspaceCategory.ARCHIVES
            else -> if (folderName.contains("download", ignoreCase = true)) WorkspaceCategory.DOWNLOADS else WorkspaceCategory.DOCUMENTS
        }
    }

    suspend fun scanWorkspace(
        context: Context,
        safTreeUris: List<Uri>,
    ): List<WorkspaceFileItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<WorkspaceFileItem>()

        // 1. Scan app-accessible media/export/documents folders
        val localDirs = listOfNotNull(
            context.getExternalFilesDir(null)?.let { it to "App Workspace" },
            context.cacheDir to "Cache",
        )
        localDirs.forEach { (dir, label) ->
            dir.walkTopDown().maxDepth(4).filter { it.isFile }.take(600).forEach { f ->
                val ext = f.extension.lowercase(Locale.US)
                items += WorkspaceFileItem(
                    name = f.name,
                    extension = ext,
                    pathOrUri = f.absolutePath,
                    isSafUri = false,
                    folderName = f.parentFile?.name ?: label,
                    sizeBytes = f.length(),
                    lastModifiedMs = f.lastModified(),
                    mimeType = guessMime(ext),
                    category = classifyCategory(f.name, f.parentFile?.name ?: label),
                )
            }
        }

        // 2. Scan user-granted SAF folders (Downloads, Documents, APKs, etc.)
        safTreeUris.forEach { treeUri ->
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@forEach
            val rootName = root.name ?: "Downloads"
            val queue = ArrayDeque<Pair<DocumentFile, Int>>()
            queue.add(root to 0)
            while (queue.isNotEmpty() && items.size < 2000) {
                val (dir, depth) = queue.removeFirst()
                if (depth > 4) continue
                for (child in dir.listFiles()) {
                    if (items.size >= 2000) break
                    if (child.isDirectory) {
                        queue.add(child to depth + 1)
                    } else if (child.isFile) {
                        val name = child.name ?: "file"
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                        items += WorkspaceFileItem(
                            name = name,
                            extension = ext,
                            pathOrUri = child.uri.toString(),
                            isSafUri = true,
                            folderName = dir.name ?: rootName,
                            sizeBytes = child.length(),
                            lastModifiedMs = child.lastModified(),
                            mimeType = child.type ?: guessMime(ext),
                            category = classifyCategory(name, dir.name ?: rootName),
                        )
                    }
                }
            }
        }

        // 3. Tag exact SHA-256 duplicates (pre-filtered by identical size > 0)
        markExactDuplicates(items) { item ->
            if (item.isSafUri) {
                runCatching { context.contentResolver.openInputStream(Uri.parse(item.pathOrUri)) }.getOrNull()
            } else {
                val f = File(item.pathOrUri)
                if (f.exists() && f.isFile) runCatching { f.inputStream() }.getOrNull() else null
            }
        }
    }

    /**
     * Pure exact SHA-256 duplicate tagging (unit-testable directly).
     */
    fun markExactDuplicates(
        items: List<WorkspaceFileItem>,
        streamProvider: (WorkspaceFileItem) -> java.io.InputStream?,
    ): List<WorkspaceFileItem> {
        val bySize = items.filter { it.sizeBytes > 0L }.groupBy { it.sizeBytes }
        val hashById = mutableMapOf<String, String>()
        val duplicateHashes = mutableSetOf<String>()

        for ((_, group) in bySize) {
            if (group.size < 2) continue
            val counts = mutableMapOf<String, Int>()
            for (item in group) {
                val hash = item.sha256 ?: streamProvider(item)?.use { StorageForensicsEngine.computeSha256(it) } ?: continue
                hashById[item.id] = hash
                counts[hash] = (counts[hash] ?: 0) + 1
            }
            counts.filterValues { it >= 2 }.keys.forEach { duplicateHashes += it }
        }

        return items.map { item ->
            val h = hashById[item.id] ?: item.sha256
            item.copy(sha256 = h, isDuplicate = h != null && h in duplicateHashes)
        }
    }

    /**
     * Pure multi-facet search, category filter, minimum size filter, and sorting.
     */
    fun filterAndSort(
        items: List<WorkspaceFileItem>,
        query: String,
        category: WorkspaceCategory,
        minSizeBytes: Long,
        sortOrder: WorkspaceSortOrder,
    ): List<WorkspaceFileItem> {
        val q = query.trim().lowercase(Locale.US)
        val filtered = items.filter { item ->
            val catOk = when (category) {
                WorkspaceCategory.ALL -> true
                WorkspaceCategory.DUPLICATES -> item.isDuplicate
                WorkspaceCategory.DOWNLOADS -> item.category == WorkspaceCategory.DOWNLOADS ||
                    item.folderName.contains("download", ignoreCase = true)
                else -> item.category == category
            }
            val sizeOk = item.sizeBytes >= minSizeBytes
            val queryOk = q.isEmpty() ||
                item.name.lowercase(Locale.US).contains(q) ||
                item.extension.lowercase(Locale.US).contains(q) ||
                item.folderName.lowercase(Locale.US).contains(q)
            catOk && sizeOk && queryOk
        }
        return when (sortOrder) {
            WorkspaceSortOrder.LARGEST -> filtered.sortedByDescending { it.sizeBytes }
            WorkspaceSortOrder.NEWEST -> filtered.sortedByDescending { it.lastModifiedMs }
            WorkspaceSortOrder.NAME_ASC -> filtered.sortedBy { it.name.lowercase(Locale.US) }
        }
    }

    /**
     * Pure dry-run Bulk Rename preview generator with strict filename sanitization.
     */
    fun previewBulkRename(
        targets: List<WorkspaceFileItem>,
        rule: BulkRenameRule,
    ): List<BulkRenamePreview> {
        return targets.mapIndexed { idx, file ->
            val hasExt = file.name.contains('.') && !file.name.startsWith('.')
            val baseOrig = if (hasExt) file.name.substringBeforeLast('.') else file.name
            val ext = if (hasExt) "." + file.name.substringAfterLast('.') else ""

            var transformed = baseOrig
            if (rule.findText.isNotEmpty()) {
                transformed = transformed.replace(rule.findText, rule.replaceText, ignoreCase = false)
            }
            transformed = when (rule.caseMode) {
                BulkRenameCaseMode.KEEP -> transformed
                BulkRenameCaseMode.LOWERCASE -> transformed.lowercase(Locale.US)
                BulkRenameCaseMode.UPPERCASE -> transformed.uppercase(Locale.US)
                BulkRenameCaseMode.SNAKE_CASE -> transformed
                    .trim()
                    .replace(Regex("[^a-zA-Z0-9]+"), "_")
                    .trim('_')
                    .lowercase(Locale.US)
            }
            val numberSuffix = if (rule.addSequentialNumbers) {
                String.format(Locale.US, "_%03d", rule.startNumber + idx)
            } else ""

            val combinedBase = sanitizeFilenameSegment(rule.prefix + transformed + rule.suffix + numberSuffix)
                .ifBlank { baseOrig }
            val finalName = combinedBase + ext

            BulkRenamePreview(
                fileId = file.id,
                originalName = file.name,
                newName = finalName,
                changed = finalName != file.name,
            )
        }
    }

    /**
     * Applies bulk rename safely to selected SAF DocumentFiles or local app files.
     */
    suspend fun executeBulkRename(
        context: Context,
        targets: List<WorkspaceFileItem>,
        rule: BulkRenameRule,
    ): Int = withContext(Dispatchers.IO) {
        val previews = previewBulkRename(targets, rule).associateBy { it.fileId }
        var renamedCount = 0
        for (file in targets) {
            val preview = previews[file.id] ?: continue
            if (!preview.changed) continue
            val ok = if (file.isSafUri) {
                runCatching {
                    DocumentFile.fromSingleUri(context, Uri.parse(file.pathOrUri))?.renameTo(preview.newName) == true
                }.getOrDefault(false)
            } else {
                val src = File(file.pathOrUri).canonicalFile
                val parent = src.parentFile ?: continue
                val dest = File(parent, preview.newName).canonicalFile
                if (dest.parentFile?.canonicalPath == parent.canonicalPath && !dest.exists()) {
                    src.renameTo(dest)
                } else false
            }
            if (ok) renamedCount++
        }
        renamedCount
    }

    /**
     * Deep metadata inspector: real SHA-256, text snippet, ZIP/APK archive listing, PDF page count.
     */
    suspend fun inspectFileMetadata(
        context: Context,
        file: WorkspaceFileItem,
    ): FileMetadataDetails = withContext(Dispatchers.IO) {
        val openStream: () -> java.io.InputStream? = {
            if (file.isSafUri) runCatching { context.contentResolver.openInputStream(Uri.parse(file.pathOrUri)) }.getOrNull()
            else File(file.pathOrUri).takeIf { it.exists() && it.isFile }?.inputStream()
        }

        val sha256 = file.sha256 ?: openStream()?.use { StorageForensicsEngine.computeSha256(it) } ?: "Unavailable"

        // Text preview for code/docs
        val textPreview = if (file.extension in setOf("txt", "md", "json", "xml", "csv", "log", "kt", "java", "py", "js", "html", "css")) {
            openStream()?.use { stream ->
                val buf = ByteArray(2048)
                val n = stream.read(buf)
                if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim() else null
            }
        } else null

        // ZIP / APK archive entries inspection
        var archiveEntries = emptyList<String>()
        var archiveCount = 0
        if (file.extension in setOf("zip", "apk", "jar", "docx", "xlsx", "pptx")) {
            runCatching {
                openStream()?.use { raw ->
                    ZipInputStream(raw).use { zis ->
                        val collected = mutableListOf<String>()
                        while (true) {
                            val entry = zis.nextEntry ?: break
                            archiveCount++
                            if (collected.size < 12) collected += entry.name
                            zis.closeEntry()
                        }
                        archiveEntries = collected
                    }
                }
            }
        }

        // PDF page count inspection
        var pdfPages: Int? = null
        if (file.extension == "pdf") {
            runCatching {
                val pfd = if (file.isSafUri) {
                    context.contentResolver.openFileDescriptor(Uri.parse(file.pathOrUri), "r")
                } else {
                    android.os.ParcelFileDescriptor.open(File(file.pathOrUri), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                }
                pfd?.use { fd ->
                    PdfRenderer(fd).use { renderer -> pdfPages = renderer.pageCount }
                }
            }
        }

        // Local APK package metadata
        var apkInfo: String? = null
        if (file.extension == "apk" && !file.isSafUri) {
            runCatching {
                @Suppress("DEPRECATION")
                val pkgInfo = context.packageManager.getPackageArchiveInfo(file.pathOrUri, PackageManager.GET_META_DATA)
                if (pkgInfo != null) {
                    apkInfo = "${pkgInfo.packageName} • v${pkgInfo.versionName ?: "?"}"
                }
            }
        }

        FileMetadataDetails(
            file = file,
            sha256 = sha256,
            textPreview = textPreview,
            archiveEntries = archiveEntries,
            archiveTotalEntries = archiveCount,
            pdfPageCount = pdfPages,
            apkPackageInfo = apkInfo,
        )
    }

    private fun sanitizeFilenameSegment(raw: String): String =
        raw.replace(Regex("[/\\\\:*?\"<>|]"), "_")
            .replace("..", "_")
            .trim()

    private fun guessMime(ext: String): String = when (ext) {
        "pdf" -> "application/pdf"
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "mp4" -> "video/mp4"
        "txt", "md", "log" -> "text/plain"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }
}
