package com.example.core.gallerymemory

import android.net.Uri
import java.util.UUID

enum class MemoryCollection(val label: String) {
    ALL("All"),
    RECEIPTS("Receipts"),
    ADDRESSES("Addresses"),
    PRODUCTS("Products"),
    MESSAGES("Messages"),
    DATES("Dates & Events"),
    CODES_LINKS("Links & Codes"),
    NOTES("General Notes"),
}

data class DeviceGalleryPhoto(
    val uri: Uri,
    val displayName: String,
    val albumName: String,
    val sizeBytes: Long,
    val dateAddedMs: Long,
)

data class GalleryAlbumSummary(
    val albumName: String,
    val photoCount: Int,
)

data class DetectedEntities(
    val amounts: List<String> = emptyList(),
    val dates: List<String> = emptyList(),
    val addresses: List<String> = emptyList(),
    val urls: List<String> = emptyList(),
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val codes: List<String> = emptyList(),
) {
    val totalCount: Int
        get() = amounts.size + dates.size + addresses.size + urls.size + phones.size + emails.size + codes.size
}

data class IndexedImageMemory(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val displayName: String,
    val folderName: String,
    val sizeBytes: Long,
    val capturedAtMs: Long,
    val scannedAtMs: Long = System.currentTimeMillis(),
    val extractedText: String,
    val collections: List<MemoryCollection>,
    val entities: DetectedEntities,
)

data class MemorySearchHit(
    val memory: IndexedImageMemory,
    val score: Double,
    val matchedSnippet: String,
    val matchedTerms: List<String>,
)
