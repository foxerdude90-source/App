package com.example.core.workspace

import java.util.UUID

enum class WorkspaceCategory(val label: String) {
    ALL("All"),
    DOWNLOADS("Downloads"),
    APKS("APKs"),
    PDFS("PDFs"),
    DOCUMENTS("Documents"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    ARCHIVES("Archives"),
    DUPLICATES("Duplicates"),
}

enum class WorkspaceSortOrder(val label: String) {
    LARGEST("Largest"),
    NEWEST("Newest"),
    NAME_ASC("Name A–Z"),
}

enum class BulkRenameCaseMode(val label: String) {
    KEEP("Keep Case"),
    LOWERCASE("lowercase"),
    UPPERCASE("UPPERCASE"),
    SNAKE_CASE("snake_case"),
}

data class WorkspaceFileItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val extension: String,
    val pathOrUri: String,
    val isSafUri: Boolean,
    val folderName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val category: WorkspaceCategory,
    val isDuplicate: Boolean = false,
    val sha256: String? = null,
)

data class BulkRenameRule(
    val prefix: String = "",
    val suffix: String = "",
    val findText: String = "",
    val replaceText: String = "",
    val addSequentialNumbers: Boolean = false,
    val startNumber: Int = 1,
    val caseMode: BulkRenameCaseMode = BulkRenameCaseMode.KEEP,
)

data class BulkRenamePreview(
    val fileId: String,
    val originalName: String,
    val newName: String,
    val changed: Boolean,
)

data class FileMetadataDetails(
    val file: WorkspaceFileItem,
    val sha256: String,
    val textPreview: String? = null,
    val archiveEntries: List<String> = emptyList(),
    val archiveTotalEntries: Int = 0,
    val pdfPageCount: Int? = null,
    val apkPackageInfo: String? = null,
)
