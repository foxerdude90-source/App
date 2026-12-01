package com.example.ui.features.comic

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.comic.ChapterEntry
import com.example.core.comic.ChapterSortOrder
import com.example.core.comic.ChapterStatus
import com.example.core.comic.ComicCrawlerEngine
import com.example.core.comic.CrawlLogEntry
import com.example.core.comic.CrawlMode
import com.example.core.comic.CrawlerSettings
import com.example.core.comic.DiscoveredSeries
import com.example.core.comic.OfflineChapterRecord
import com.example.core.comic.OfflineSeriesRecord
import com.example.core.comic.RenderReadinessStatus
import com.example.core.comic.ScrapedPanelImage
import com.example.core.comic.VisualMeasuredImage
import com.example.core.comic.WebViewDomExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

enum class ComicScraperTab(val label: String) {
    CRAWLER("Bot Crawler"),
    LIBRARY("Offline Library"),
}

data class ReaderSession(
    val series: OfflineSeriesRecord,
    val chapterIndex: Int,
) {
    val currentChapter: OfflineChapterRecord?
        get() = series.chapters.getOrNull(chapterIndex)
}

data class ComicScraperUiState(
    val activeTab: ComicScraperTab = ComicScraperTab.CRAWLER,
    val crawlMode: CrawlMode = CrawlMode.SERIES_CHAPTERS,
    val urlInput: String = "",
    val settings: CrawlerSettings = CrawlerSettings(),
    // Discovery
    val isScanning: Boolean = false,
    val renderStatus: RenderReadinessStatus? = null,
    val discoveredSeries: DiscoveredSeries? = null,
    val rangeFromInput: String = "",
    val rangeToInput: String = "",
    // Active Crawl Telemetry
    val isCrawling: Boolean = false,
    val isPaused: Boolean = false,
    val currentChapterLabel: String = "",
    val chaptersCompleted: Int = 0,
    val chaptersTotal: Int = 0,
    val panelsCompleted: Int = 0,
    val panelsTotal: Int = 0,
    val smartPauseCountdownSec: Float = 0f,
    val crawlLogs: List<CrawlLogEntry> = emptyList(),
    // Offline Library & Seamless Vertical Reader
    val offlineLibrary: List<OfflineSeriesRecord> = emptyList(),
    val activeReaderSession: ReaderSession? = null,
    // Feedback
    val statusBanner: String? = null,
    val errorMessage: String? = null,
) {
    val selectedChapterCount: Int
        get() = discoveredSeries?.chapters?.count { it.isSelected } ?: 0
}

class ComicScraperViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(ComicScraperUiState())
    val uiState: StateFlow<ComicScraperUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var crawlJob: Job? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    init {
        refreshOfflineLibrary()
    }

    fun selectTab(tab: ComicScraperTab) {
        _uiState.update { it.copy(activeTab = tab, statusBanner = null, errorMessage = null) }
        if (tab == ComicScraperTab.LIBRARY) {
            refreshOfflineLibrary()
        }
    }

    fun selectCrawlMode(mode: CrawlMode) {
        _uiState.update { it.copy(crawlMode = mode, errorMessage = null, statusBanner = null) }
    }

    fun updateUrlInput(value: String) {
        _uiState.update { it.copy(urlInput = value, errorMessage = null) }
    }

    fun updateRangeFrom(value: String) {
        _uiState.update { it.copy(rangeFromInput = value.filter { ch -> ch.isDigit() || ch == '.' }) }
    }

    fun updateRangeTo(value: String) {
        _uiState.update { it.copy(rangeToInput = value.filter { ch -> ch.isDigit() || ch == '.' }) }
    }

    fun updateSettings(transform: (CrawlerSettings) -> CrawlerSettings) {
        val updated = transform(_uiState.value.settings)
        _uiState.update { state ->
            val resorted = state.discoveredSeries?.let { series ->
                if (updated.sortOrder != state.settings.sortOrder) {
                    series.copy(chapters = ComicCrawlerEngine.resortChapters(series.chapters, updated.sortOrder))
                } else {
                    series
                }
            }
            state.copy(settings = updated, discoveredSeries = resorted)
        }
    }

    fun toggleChapterSelection(chapterId: String) {
        _uiState.update { state ->
            val series = state.discoveredSeries ?: return@update state
            val updated = series.chapters.map { ch ->
                if (ch.id == chapterId) ch.copy(isSelected = !ch.isSelected) else ch
            }
            state.copy(discoveredSeries = series.copy(chapters = updated))
        }
    }

    fun selectAllChapters(selectOnlyUndownloaded: Boolean) {
        _uiState.update { state ->
            val series = state.discoveredSeries ?: return@update state
            val updated = series.chapters.map { ch ->
                ch.copy(isSelected = if (selectOnlyUndownloaded) !ch.isAlreadyDownloaded else true)
            }
            state.copy(discoveredSeries = series.copy(chapters = updated))
        }
    }

    fun clearChapterSelection() {
        _uiState.update { state ->
            val series = state.discoveredSeries ?: return@update state
            val updated = series.chapters.map { it.copy(isSelected = false) }
            state.copy(discoveredSeries = series.copy(chapters = updated))
        }
    }

    fun applyChapterRangeSelection() {
        val from = _uiState.value.rangeFromInput.toDoubleOrNull()
        val to = _uiState.value.rangeToInput.toDoubleOrNull()
        if (from == null && to == null) return
        val minVal = from ?: Double.MIN_VALUE
        val maxVal = to ?: Double.MAX_VALUE
        _uiState.update { state ->
            val series = state.discoveredSeries ?: return@update state
            val updated = series.chapters.map { ch ->
                val value = ch.chapterNumber ?: ch.orderIndex.toDouble()
                ch.copy(isSelected = value in minVal..maxVal)
            }
            state.copy(
                discoveredSeries = series.copy(chapters = updated),
                statusBanner = "Selected ${updated.count { it.isSelected }} chapters in range.",
            )
        }
    }

    fun scanSourceUrl() {
        val raw = _uiState.value.urlInput.trim()
        if (raw.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste a series, chapter, or gallery URL first.") }
            return
        }
        scanJob?.cancel()
        val mode = _uiState.value.crawlMode
        val settings = _uiState.value.settings

        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanning = true,
                    errorMessage = null,
                    statusBanner = null,
                )
            }
            appendLog("Scanning URL with Render Readiness Detector (${mode.label})...")
            try {
                val url = ComicCrawlerEngine.normalizeUrl(raw)
                val (finalUrl, html, _) = fetchPageHtml(url, referer = null, settings = settings)
                _uiState.update { it.copy(renderStatus = null) }

                // Check existing downloaded.txt resume state if this series was crawled before
                val initialProbe = ComicCrawlerEngine.discoverSeriesFromHtml(
                    html = html,
                    baseUrl = finalUrl,
                    sortOrder = settings.sortOrder,
                )
                val seriesDir = ComicCrawlerEngine.getSeriesDir(getApplication(), initialProbe.seriesSlug)
                val alreadyMap = withContext(Dispatchers.IO) {
                    ComicCrawlerEngine.readCompletedChapterUrls(seriesDir)
                }
                val discovered = ComicCrawlerEngine.discoverSeriesFromHtml(
                    html = html,
                    baseUrl = finalUrl,
                    sortOrder = settings.sortOrder,
                    alreadyDownloadedMap = alreadyMap,
                )

                val finalSeries = if (mode == CrawlMode.SINGLE_PAGE_STRIP || discovered.chapters.isEmpty()) {
                    val singleDone = alreadyMap[finalUrl]
                    val singleEntry = ChapterEntry(
                        id = "single_${finalUrl.hashCode()}",
                        title = "${discovered.seriesTitle} (Page Strip)",
                        url = finalUrl,
                        chapterNumber = 1.0,
                        orderIndex = 1,
                        folderName = singleDone?.first?.ifBlank { "Chapter_0001" } ?: "Chapter_0001",
                        isSelected = true,
                        isAlreadyDownloaded = singleDone != null,
                        savedPageCount = singleDone?.second ?: discovered.directPageImageCount,
                        status = if (singleDone != null) ChapterStatus.SKIPPED_RESUME else ChapterStatus.PENDING,
                    )
                    discovered.copy(chapters = listOf(singleEntry))
                } else {
                    discovered
                }

                val resumeCount = finalSeries.chapters.count { it.isAlreadyDownloaded }
                appendLog(
                    "Found \"${finalSeries.seriesTitle}\": ${finalSeries.chapters.size} chapter(s)" +
                        if (resumeCount > 0) " ($resumeCount already logged in downloaded.txt — will auto-resume)." else "."
                )

                _uiState.update {
                    it.copy(
                        isScanning = false,
                        discoveredSeries = finalSeries,
                        statusBanner = if (resumeCount > 0) {
                            "Resume log found: $resumeCount completed chapters skipped automatically."
                        } else {
                            "Ready to crawl ${finalSeries.chapters.size} chapter(s) in order."
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                appendLog("Scan failed: ${t.message}", isError = true)
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        errorMessage = t.message ?: "Could not scan URL.",
                    )
                }
            }
        }
    }

    fun startBatchCrawl() {
        if (_uiState.value.isCrawling) return
        val mode = _uiState.value.crawlMode
        val settings = _uiState.value.settings
        val series = _uiState.value.discoveredSeries

        if (mode == CrawlMode.SITE_PAGINATION_BOT) {
            startPaginationBotCrawl(settings)
            return
        }

        if (series == null) {
            _uiState.update { it.copy(errorMessage = "Scan a URL first so chapters/images can be queued.") }
            return
        }
        val selected = series.chapters.filter { it.isSelected }
        if (selected.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Select at least one chapter to crawl.") }
            return
        }

        crawlJob?.cancel()
        crawlJob = viewModelScope.launch {
            val seriesDir = ComicCrawlerEngine.getSeriesDir(getApplication(), series.seriesSlug)
            withContext(Dispatchers.IO) {
                ComicCrawlerEngine.writeSeriesMetadata(
                    seriesDir = seriesDir,
                    seriesTitle = series.seriesTitle,
                    sourceUrl = series.sourceUrl,
                    coverImageUrl = series.coverImageUrl,
                )
            }
            val resumeMap = withContext(Dispatchers.IO) {
                ComicCrawlerEngine.readCompletedChapterUrls(seriesDir)
            }

            _uiState.update {
                it.copy(
                    isCrawling = true,
                    isPaused = false,
                    chaptersCompleted = 0,
                    chaptersTotal = selected.size,
                    panelsCompleted = 0,
                    panelsTotal = 0,
                    smartPauseCountdownSec = 0f,
                    errorMessage = null,
                    statusBanner = null,
                )
            }
            appendLog("Bot started: ${selected.size} chapter(s) queued -> ${seriesDir.name}/")

            var completedCounter = 0
            try {
                for ((idx, chapter) in selected.withIndex()) {
                    waitWhilePaused()

                    // Resume check against downloaded.txt!
                    if (resumeMap.containsKey(chapter.url) && chapter.isAlreadyDownloaded) {
                        val chDir = File(seriesDir, chapter.folderName)
                        val existingCount = chDir.listFiles()?.count { it.isFile && it.length() > 0L } ?: 0
                        if (existingCount > 0) {
                            completedCounter++
                            updateChapterStatus(chapter.id, ChapterStatus.SKIPPED_RESUME, existingCount, null)
                            _uiState.update { it.copy(chaptersCompleted = completedCounter) }
                            appendLog("Skipped ${chapter.folderName} (already logged in downloaded.txt: $existingCount pages).")
                            continue
                        }
                    }

                    updateChapterStatus(chapter.id, ChapterStatus.CRAWLING, 0, null)
                    _uiState.update {
                        it.copy(
                            currentChapterLabel = "${chapter.title} (${idx + 1}/${selected.size})",
                            panelsCompleted = 0,
                            panelsTotal = 0,
                            smartPauseCountdownSec = 0f,
                        )
                    }

                    try {
                        val (resolvedUrl, html, measuredImgs) = fetchPageHtml(
                            url = chapter.url,
                            referer = series.sourceUrl,
                            settings = settings,
                        )
                        val domPanels = ComicCrawlerEngine.extractOrderedPanelImagesFromHtml(
                            html = html,
                            pageUrl = resolvedUrl,
                            customCssSelector = settings.customCssSelector,
                        )
                        val measuredPanels = if (measuredImgs.isNotEmpty()) {
                            ComicCrawlerEngine.filterMeasuredPanelsByDominantWidth(
                                measured = measuredImgs,
                                pageUrl = resolvedUrl,
                                minWidthPx = settings.minPanelWidthPx,
                            )
                        } else {
                            emptyList()
                        }
                        val panels = when {
                            settings.customCssSelector.isNotBlank() && domPanels.isNotEmpty() -> domPanels
                            measuredPanels.size >= 2 -> measuredPanels
                            domPanels.isNotEmpty() -> domPanels
                            else -> measuredPanels
                        }
                        _uiState.update { it.copy(renderStatus = null) }

                        if (panels.isEmpty()) {
                            throw IllegalStateException("0 panel images detected (try enabling JS WebView Render Engine or a CSS selector).")
                        }

                        appendLog("${chapter.folderName}: ${panels.size} ordered panels detected. Downloading 001..${String.format(Locale.US, "%03d", panels.size)}...")
                        _uiState.update { it.copy(panelsTotal = panels.size, panelsCompleted = 0) }

                        val chapterDir = File(seriesDir, chapter.folderName)
                        val savedCount = ComicCrawlerEngine.downloadChapterPanels(
                            chapterDir = chapterDir,
                            panels = panels,
                            settings = settings,
                            onPanelProgress = { done, total ->
                                _uiState.update { st -> st.copy(panelsCompleted = done, panelsTotal = total) }
                            },
                        )

                        if (savedCount == 0) {
                            throw IllegalStateException("Panels were blocked or below min size threshold.")
                        }

                        withContext(Dispatchers.IO) {
                            ComicCrawlerEngine.appendCompletedChapter(
                                seriesDir = seriesDir,
                                chapterUrl = chapter.url,
                                folderName = chapter.folderName,
                                pageCount = savedCount,
                            )
                        }

                        completedCounter++
                        updateChapterStatus(chapter.id, ChapterStatus.DONE, savedCount, null)
                        _uiState.update { it.copy(chaptersCompleted = completedCounter) }
                        appendLog("Saved ${chapter.folderName}: $savedCount panels logged to downloaded.txt.")
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        updateChapterStatus(chapter.id, ChapterStatus.FAILED, 0, t.message)
                        appendLog("Error on ${chapter.title}: ${t.message}", isError = true)
                    }

                    // Anti-block smart pause (2–5s randomized jitter) between chapters
                    if (idx < selected.lastIndex) {
                        val minSec = settings.minChapterDelaySec.coerceIn(1, 15)
                        val maxSec = settings.maxChapterDelaySec.coerceAtLeast(minSec).coerceAtMost(20)
                        val delayMs = if (maxSec > minSec) {
                            Random.nextLong(minSec * 1000L, maxSec * 1000L + 1L)
                        } else {
                            minSec * 1000L
                        }
                        appendLog("Smart pause: ${String.format(Locale.US, "%.1f", delayMs / 1000f)}s before next chapter (anti-block throttle)...")
                        var remaining = delayMs
                        while (remaining > 0L) {
                            waitWhilePaused()
                            _uiState.update { it.copy(smartPauseCountdownSec = remaining / 1000f) }
                            val step = minOf(200L, remaining)
                            delay(step)
                            remaining -= step
                        }
                        _uiState.update { it.copy(smartPauseCountdownSec = 0f) }
                    }
                }

                refreshOfflineLibrary()
                _uiState.update {
                    it.copy(
                        isCrawling = false,
                        isPaused = false,
                        smartPauseCountdownSec = 0f,
                        statusBanner = "Finished crawling $completedCounter/${selected.size} chapter(s). Open Offline Library to read seamlessly!",
                    )
                }
            } catch (ce: CancellationException) {
                refreshOfflineLibrary()
                appendLog("Crawl stopped. Progress saved in downloaded.txt for instant resume.")
                _uiState.update {
                    it.copy(
                        isCrawling = false,
                        isPaused = false,
                        smartPauseCountdownSec = 0f,
                        statusBanner = "Stopped safely — completed chapters logged in downloaded.txt for resume.",
                    )
                }
            }
        }
    }

    private fun startPaginationBotCrawl(settings: CrawlerSettings) {
        val raw = _uiState.value.urlInput.trim()
        if (raw.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste the starting page URL first.") }
            return
        }
        crawlJob?.cancel()
        crawlJob = viewModelScope.launch {
            val maxPages = settings.paginationMaxPages.coerceIn(1, 100)
            _uiState.update {
                it.copy(
                    isCrawling = true,
                    isPaused = false,
                    chaptersCompleted = 0,
                    chaptersTotal = maxPages,
                    panelsCompleted = 0,
                    panelsTotal = 0,
                    errorMessage = null,
                    statusBanner = null,
                )
            }
            try {
                var currentUrl: String? = ComicCrawlerEngine.normalizeUrl(raw)
                val visited = mutableSetOf<String>()
                var seriesDir: File? = null
                var pageIndex = 0

                while (currentUrl != null && pageIndex < maxPages && visited.add(currentUrl)) {
                    waitWhilePaused()
                    pageIndex++
                    _uiState.update { it.copy(currentChapterLabel = "Site Page $pageIndex / $maxPages") }

                    val (resolvedUrl, html, measuredImgs) = fetchPageHtml(currentUrl, referer = null, settings = settings)
                    if (seriesDir == null) {
                        val probe = ComicCrawlerEngine.discoverSeriesFromHtml(html, resolvedUrl)
                        seriesDir = ComicCrawlerEngine.getSeriesDir(getApplication(), probe.seriesSlug)
                        withContext(Dispatchers.IO) {
                            ComicCrawlerEngine.writeSeriesMetadata(seriesDir!!, probe.seriesTitle, resolvedUrl, probe.coverImageUrl)
                        }
                    }

                    val folderName = ComicCrawlerEngine.formatChapterFolderName(pageIndex.toDouble(), pageIndex)
                    val measuredPanels = ComicCrawlerEngine.filterMeasuredPanelsByDominantWidth(
                        measured = measuredImgs,
                        pageUrl = resolvedUrl,
                        minWidthPx = settings.minPanelWidthPx,
                    )
                    val panels = if (measuredPanels.size >= 2 && settings.customCssSelector.isBlank()) {
                        measuredPanels
                    } else {
                        ComicCrawlerEngine.extractOrderedPanelImagesFromHtml(html, resolvedUrl, settings.customCssSelector)
                            .ifEmpty { measuredPanels }
                    }
                    _uiState.update { it.copy(renderStatus = null) }

                    appendLog("Page $pageIndex: Found ${panels.size} ordered image(s).")
                    val savedCount = ComicCrawlerEngine.downloadChapterPanels(
                        chapterDir = File(seriesDir!!, folderName),
                        panels = panels,
                        settings = settings,
                        onPanelProgress = { d, t -> _uiState.update { it.copy(panelsCompleted = d, panelsTotal = t) } },
                    )
                    if (savedCount > 0) {
                        withContext(Dispatchers.IO) {
                            ComicCrawlerEngine.appendCompletedChapter(seriesDir!!, resolvedUrl, folderName, savedCount)
                        }
                    }
                    _uiState.update { it.copy(chaptersCompleted = pageIndex) }

                    val nextUrl = ComicCrawlerEngine.discoverNextPageUrl(html, resolvedUrl)
                    if (nextUrl == null) {
                        appendLog("No Next Page link detected after page $pageIndex — pagination crawl complete.")
                        break
                    }
                    appendLog("Following Next Page -> $nextUrl")
                    currentUrl = nextUrl
                    val delayMs = Random.nextLong(settings.minChapterDelaySec * 1000L, settings.maxChapterDelaySec.coerceAtLeast(settings.minChapterDelaySec) * 1000L + 1L)
                    delay(delayMs)
                }

                refreshOfflineLibrary()
                _uiState.update {
                    it.copy(
                        isCrawling = false,
                        statusBanner = "Site Bot crawled $pageIndex page(s) in order into Offline Library.",
                    )
                }
            } catch (ce: CancellationException) {
                refreshOfflineLibrary()
                _uiState.update { it.copy(isCrawling = false, statusBanner = "Pagination crawl stopped safely.") }
            } catch (t: Throwable) {
                appendLog("Pagination bot error: ${t.message}", isError = true)
                _uiState.update { it.copy(isCrawling = false, errorMessage = t.message ?: "Crawl failed.") }
            }
        }
    }

    fun togglePauseCrawl() {
        if (!_uiState.value.isCrawling) return
        val next = !_uiState.value.isPaused
        _uiState.update { it.copy(isPaused = next) }
        appendLog(if (next) "Bot paused by user." else "Bot resumed.")
    }

    fun stopCrawl() {
        crawlJob?.cancel()
    }

    fun refreshOfflineLibrary() {
        viewModelScope.launch {
            val list = ComicCrawlerEngine.loadOfflineLibrary(getApplication())
            _uiState.update { it.copy(offlineLibrary = list) }
        }
    }

    fun openReader(series: OfflineSeriesRecord, chapterIndex: Int = 0) {
        val safeIdx = chapterIndex.coerceIn(0, (series.chapters.size - 1).coerceAtLeast(0))
        _uiState.update {
            it.copy(activeReaderSession = ReaderSession(series = series, chapterIndex = safeIdx))
        }
    }

    fun jumpReaderChapter(newIndex: Int) {
        _uiState.update { state ->
            val session = state.activeReaderSession ?: return@update state
            if (newIndex !in session.series.chapters.indices) return@update state
            state.copy(activeReaderSession = session.copy(chapterIndex = newIndex))
        }
    }

    fun closeReader() {
        _uiState.update { it.copy(activeReaderSession = null) }
    }

    fun exportChapterCbz(series: OfflineSeriesRecord, chapter: OfflineChapterRecord) {
        viewModelScope.launch {
            try {
                val res = ComicCrawlerEngine.exportChapterAsCbz(getApplication(), series.seriesSlug, chapter)
                _uiState.update { it.copy(statusBanner = "Exported CBZ comic archive -> ${res.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "CBZ export failed: ${t.message}") }
            }
        }
    }

    fun exportChapterPdf(series: OfflineSeriesRecord, chapter: OfflineChapterRecord) {
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(statusBanner = "Building vertical manhwa PDF for ${chapter.displayTitle}...") }
                val res = ComicCrawlerEngine.exportChapterAsPdf(getApplication(), series.seriesSlug, chapter)
                _uiState.update { it.copy(statusBanner = "Exported PDF book -> ${res.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "PDF export failed: ${t.message}") }
            }
        }
    }

    fun exportChapterMergedPanels(series: OfflineSeriesRecord, chapter: OfflineChapterRecord) {
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(statusBanner = "Seam-merging split panels into full HD pages...") }
                val count = ComicCrawlerEngine.exportMergedManhwaPanelsToDownloads(getApplication(), series.seriesSlug, chapter)
                _uiState.update {
                    it.copy(
                        statusBanner = "Saved $count seam-merged HD manhwa pages (no half-cut faces!) -> Downloads/Clipper/${series.seriesSlug.take(24)}_${chapter.folderName}_Merged/",
                    )
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "Merged export failed: ${t.message}") }
            }
        }
    }

    fun exportChapterFolder(series: OfflineSeriesRecord, chapter: OfflineChapterRecord) {
        viewModelScope.launch {
            try {
                val count = ComicCrawlerEngine.exportChapterFolderToDownloads(getApplication(), series.seriesSlug, chapter)
                _uiState.update { it.copy(statusBanner = "Exported $count ordered images -> Downloads/Clipper/${series.seriesSlug.take(28)}_${chapter.folderName}/") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "Folder export failed: ${t.message}") }
            }
        }
    }

    fun deleteSeries(series: OfflineSeriesRecord) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ComicCrawlerEngine.deleteOfflineSeries(series.seriesDir)
            }
            refreshOfflineLibrary()
            _uiState.update { it.copy(statusBanner = "Deleted offline series \"${series.seriesTitle}\".") }
        }
    }

    private suspend fun fetchPageHtml(
        url: String,
        referer: String?,
        settings: CrawlerSettings,
    ): Triple<String, String, List<VisualMeasuredImage>> {
        if (settings.useJsWebViewEngine || settings.waitForRenderDetector) {
            appendLog("Render Detector: loading & waiting for full panel hydration on $url...")
            val rendered = WebViewDomExtractor.renderAndExtract(
                context = getApplication(),
                url = url,
                timeoutMs = 32_000L,
                onStatusUpdate = { status ->
                    _uiState.update { it.copy(renderStatus = status) }
                },
            )
            if (rendered != null && rendered.renderedHtml.isNotBlank()) {
                appendLog("Render Detector READY: ${rendered.finalStatus.loadedHighResImages} high-res panels verified.")
                return Triple(rendered.finalUrl, rendered.renderedHtml, rendered.measuredImages)
            }
            appendLog("Render Detector timeout — falling back to direct HTTP fetch.")
        }
        val (finalUrl, html) = ComicCrawlerEngine.fetchHtmlWithRetry(url, referer, settings.maxRetries)
        return Triple(finalUrl, html, emptyList())
    }

    private suspend fun waitWhilePaused() {
        while (_uiState.value.isPaused) {
            delay(250L)
        }
    }

    private fun updateChapterStatus(id: String, status: ChapterStatus, pages: Int, error: String?) {
        _uiState.update { state ->
            val series = state.discoveredSeries ?: return@update state
            val updated = series.chapters.map { ch ->
                if (ch.id == id) {
                    ch.copy(
                        status = status,
                        savedPageCount = if (pages > 0) pages else ch.savedPageCount,
                        isAlreadyDownloaded = status == ChapterStatus.DONE || status == ChapterStatus.SKIPPED_RESUME || ch.isAlreadyDownloaded,
                        errorDetail = error,
                    )
                } else {
                    ch
                }
            }
            state.copy(discoveredSeries = series.copy(chapters = updated))
        }
    }

    private fun appendLog(message: String, isError: Boolean = false) {
        val ts = timeFmt.format(Date())
        _uiState.update { state ->
            val next = (listOf(CrawlLogEntry(ts, message, isError)) + state.crawlLogs).take(60)
            state.copy(crawlLogs = next)
        }
    }
}
