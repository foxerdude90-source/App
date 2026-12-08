package com.example.core.storage

import android.net.Uri
import java.util.Locale
import java.util.UUID

enum class StorageCategory(val label: String) {
    VIDEO("Videos"),
    IMAGE("Photos"),
    AUDIO("Audio"),
    DOCUMENT("Documents & PDFs"),
    APK("APKs"),
    ARCHIVE("Archives"),
    CACHE("Cache & Temp"),
    OTHER("Other Files"),
}

data class ScannedFileEntry(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val pathOrUri: String,
    val isSafUri: Boolean,
    val folderLabel: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val category: StorageCategory,
    val isHidden: Boolean = name.startsWith("."),
    val sha256: String? = null,
    val isMediaStoreUri: Boolean = false,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val dHash: Long? = null,
) {
    val pixelArea: Long
        get() = widthPx.toLong() * heightPx.toLong()
}

data class DuplicateFileGroup(
    val sha256: String,
    val sizeBytes: Long,
    val files: List<ScannedFileEntry>,
) {
    val reclaimableBytes: Long
        get() = sizeBytes * (files.size - 1).coerceAtLeast(0)
}

data class SimilarPhotoGroup(
    val id: String,
    val similarityPercent: Int,
    val files: List<ScannedFileEntry>,
) {
    val reclaimableBytes: Long
        get() = files.drop(1).sumOf { it.sizeBytes }
}

data class SafeCleanupResult(
    val deletedCount: Int,
    val reclaimedBytes: Long,
    val pendingMediaStoreDeleteUris: List<Uri> = emptyList(),
)

data class StorageVolumeStats(
    val totalBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val appCacheBytes: Long = 0L,
    val appFilesBytes: Long = 0L,
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class StorageTrendSnapshot(
    val timestampMs: Long,
    val usedBytes: Long,
    val totalBytes: Long,
    val scannedBytes: Long,
)

data class StorageForensicReport(
    val volume: StorageVolumeStats = StorageVolumeStats(),
    val categoryTotals: Map<StorageCategory, Long> = emptyMap(),
    val allFiles: List<ScannedFileEntry> = emptyList(),
    val largeFiles: List<ScannedFileEntry> = emptyList(),
    val oldUnusedFiles: List<ScannedFileEntry> = emptyList(),
    val duplicateGroups: List<DuplicateFileGroup> = emptyList(),
    val similarPhotoGroups: List<SimilarPhotoGroup> = emptyList(),
    val apkAndJunkFiles: List<ScannedFileEntry> = emptyList(),
    val scannedTotalBytes: Long = 0L,
    val totalReclaimableDuplicateBytes: Long = 0L,
    val totalReclaimableSimilarBytes: Long = 0L,
    val mediaStoreFileCount: Int = 0,
)

fun formatByteSize(bytes: Long): String {
    val absVal = bytes.coerceAtLeast(0L).toDouble()
    return when {
        absVal >= 1024.0 * 1024.0 * 1024.0 -> String.format(Locale.US, "%.2f GB", absVal / (1024.0 * 1024.0 * 1024.0))
        absVal >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f MB", absVal / (1024.0 * 1024.0))
        absVal >= 1024.0 -> String.format(Locale.US, "%.1f KB", absVal / 1024.0)
        else -> "$bytes B"
    }
}
