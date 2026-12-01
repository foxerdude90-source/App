package com.example.core.comic

import java.io.File

enum class CrawlMode(val label: String, val hint: String) {
    SERIES_CHAPTERS(
        label = "Series Chapters",
        hint = "Paste a manhwa/comic series page — discovers all chapters, reverse-sorts Ch.1→N & batch crawls in order",
    ),
    SINGLE_PAGE_STRIP(
        label = "Single Chapter / Page",
        hint = "Paste one chapter or gallery page — extracts every panel image in exact top-to-bottom order",
    ),
    SITE_PAGINATION_BOT(
        label = "Multi-Page Site Bot",
        hint = "Paste page 1 — follows Next Page / Next Chapter links automatically up to your page limit",
    ),
}

enum class ChapterSortOrder(val label: String) {
    ASCENDING_CH1_FIRST("Ch. 1 → Latest (Reverse-Sorted)"),
    DESCENDING_LATEST_FIRST("Latest → Ch. 1"),
    DOM_ORIGINAL("Original Page Order"),
}

enum class ChapterStatus(val label: String) {
    PENDING("Queued"),
    SKIPPED_RESUME("Resumed (Done)"),
    CRAWLING("Crawling..."),
    DONE("Saved"),
    FAILED("Failed"),
}

data class ChapterEntry(
    val id: String,
    val title: String,
    val url: String,
    val chapterNumber: Double?,
    val orderIndex: Int,
    val folderName: String,
    val isSelected: Boolean = true,
    val isAlreadyDownloaded: Boolean = false,
    val savedPageCount: Int = 0,
    val status: ChapterStatus = ChapterStatus.PENDING,
    val errorDetail: String? = null,
)

data class DiscoveredSeries(
    val seriesTitle: String,
    val seriesSlug: String,
    val sourceUrl: String,
    val coverImageUrl: String?,
    val chapters: List<ChapterEntry>,
    val directPageImageCount: Int = 0,
)

data class ScrapedPanelImage(
    val orderIndex: Int,
    val url: String,
    val refererUrl: String,
    val extension: String,
)

enum class ComicExportFormat(val label: String, val extension: String) {
    SEAMLESS_READER("Offline Reader", "vault"),
    CBZ_ARCHIVE("CBZ Comic Book", "cbz"),
    PDF_BOOK("PDF Manhwa Book", "pdf"),
    MERGED_GALLERY("Merged HD Panels", "jpg"),
    RAW_ORDERED_FOLDER("Raw Ordered Folder", "dir"),
}

data class CrawlerSettings(
    val minChapterDelaySec: Int = 2,
    val maxChapterDelaySec: Int = 5,
    val pageConcurrency: Int = 2,
    val maxRetries: Int = 3,
    val minImageBytes: Int = 8_000,
    val minPanelWidthPx: Int = 300,
    val sortOrder: ChapterSortOrder = ChapterSortOrder.ASCENDING_CH1_FIRST,
    val useJsWebViewEngine: Boolean = true,
    val waitForRenderDetector: Boolean = true,
    val customCssSelector: String = "",
    val paginationMaxPages: Int = 10,
)

data class CrawlLogEntry(
    val timestamp: String,
    val message: String,
    val isError: Boolean = false,
)

data class OfflineChapterRecord(
    val folderName: String,
    val displayTitle: String,
    val chapterDir: File,
    val pageFiles: List<File>,
    val sourceUrl: String = "",
    val sizeBytes: Long = 0L,
)

data class OfflineSeriesRecord(
    val seriesTitle: String,
    val seriesSlug: String,
    val seriesDir: File,
    val sourceUrl: String,
    val coverFile: File?,
    val chapters: List<OfflineChapterRecord>,
    val totalPages: Int,
    val totalBytes: Long,
    val downloadedManifestCount: Int,
)
