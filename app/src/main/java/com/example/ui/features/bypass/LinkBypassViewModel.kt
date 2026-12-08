package com.example.ui.features.bypass

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.bypass.AdTrackerBlocklist
import com.example.core.bypass.BypassStackMode
import com.example.core.bypass.ExportScriptStack
import com.example.core.bypass.LinkBypassEngine
import com.example.core.bypass.LinkBypassResult
import com.example.core.bypass.StealthScrapeEngines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LinkBypassUiState(
    val urlInput: String = "",
    val stackMode: BypassStackMode = BypassStackMode.AUTO_HYBRID,
    val blockAdsAndTrackers: Boolean = true,
    val blockHeavyMedia: Boolean = true,
    val camoufoxStealthShield: Boolean = true,
    val headlessTimeoutSec: Int = 10,
    val isRunning: Boolean = false,
    val liveStatus: String = "",
    val result: LinkBypassResult? = null,
    val history: List<LinkBypassResult> = emptyList(),
    val errorMessage: String? = null,
    val selectedExportStack: ExportScriptStack = ExportScriptStack.PLAYWRIGHT_JS,
    val showCodeExporter: Boolean = false,
    // Next-Gen Stealth Panel (Scrapling + Camoufox + Crawlee)
    val showStealthLab: Boolean = false,
    val scraplingSelectorInput: String = ".price-tag",
    val scraplingResultSummary: String? = null,
    val crawleeUrlsInput: String = "",
    val crawleeProxiesInput: String = "",
    val crawleeRunning: Boolean = false,
    val crawleeResults: List<StealthScrapeEngines.CrawlQueueItemResult> = emptyList(),
) {
    val exportedScriptCode: String
        get() = AdTrackerBlocklist.generateExportScript(
            targetUrl = urlInput.ifBlank { result?.originalUrl.orEmpty() },
            stack = selectedExportStack,
        )

    val stealthStackCode: String
        get() = StealthScrapeEngines.buildNextGenStealthScript(
            targetUrl = urlInput.ifBlank { result?.originalUrl.orEmpty() },
        )
}

class LinkBypassViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(LinkBypassUiState())
    val uiState: StateFlow<LinkBypassUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun onUrlChanged(value: String) {
        _uiState.update { it.copy(urlInput = value, errorMessage = null) }
    }

    fun clearUrl() {
        _uiState.update { it.copy(urlInput = "", errorMessage = null) }
    }

    fun selectStackMode(mode: BypassStackMode) {
        _uiState.update { it.copy(stackMode = mode) }
    }

    fun toggleBlockAds(enabled: Boolean) {
        _uiState.update { it.copy(blockAdsAndTrackers = enabled) }
    }

    fun toggleBlockHeavyMedia(enabled: Boolean) {
        _uiState.update { it.copy(blockHeavyMedia = enabled) }
    }

    fun toggleCamoufoxShield(enabled: Boolean) {
        _uiState.update { it.copy(camoufoxStealthShield = enabled) }
    }

    fun toggleStealthLab() {
        _uiState.update { it.copy(showStealthLab = !it.showStealthLab) }
    }

    fun updateScraplingSelector(selector: String) {
        _uiState.update { it.copy(scraplingSelectorInput = selector) }
    }

    fun updateCrawleeUrls(raw: String) {
        _uiState.update { it.copy(crawleeUrlsInput = raw) }
    }

    fun updateCrawleeProxies(raw: String) {
        _uiState.update { it.copy(crawleeProxiesInput = raw) }
    }

    fun runScraplingSelfHealTest() {
        val selector = _uiState.value.scraplingSelectorInput.trim().ifEmpty { ".price-tag" }
        val originalHtml = """
            <html><body><main><section class="card">
              <span class="price-tag" data-currency="USD">$49.99 Special Offer</span>
            </section></main></body></html>
        """.trimIndent()
        val redesignedHtml = """
            <html><body><main><div class="new-v2-wrapper">
              <span class="obf-x91a" data-currency="USD">$49.99 Special Offer</span>
            </div></main></body></html>
        """.trimIndent()
        val fp = StealthScrapeEngines.captureElementFingerprint(originalHtml, selector)
            ?: StealthScrapeEngines.captureElementFingerprint(originalHtml, ".price-tag")
        val match = fp?.let { StealthScrapeEngines.findAdaptiveElement(redesignedHtml, it) }
        _uiState.update {
            it.copy(
                scraplingResultSummary = match?.let { m ->
                    "${m.explanation} Extracted: \"${m.extractedText}\""
                } ?: "No matching element found for '$selector'."
            )
        }
    }

    fun runCrawleeBatchQueue() {
        val st = _uiState.value
        val urls = st.crawleeUrlsInput.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOfNotNull(st.urlInput.trim().takeIf { it.isNotEmpty() }) }
        if (urls.isEmpty() || st.crawleeRunning) return

        viewModelScope.launch {
            _uiState.update { it.copy(crawleeRunning = true, crawleeResults = emptyList()) }
            val results = StealthScrapeEngines.runCrawleeQueue(
                urls = urls,
                proxyListRaw = st.crawleeProxiesInput,
                useCamoufoxUserAgent = st.camoufoxStealthShield,
            ) { done, total, item ->
                _uiState.update { s ->
                    s.copy(
                        liveStatus = "Crawlee queue $done/$total • ${item.proxyUsed} • HTTP ${item.statusCode}",
                        crawleeResults = s.crawleeResults + item,
                    )
                }
            }
            _uiState.update { it.copy(crawleeRunning = false, crawleeResults = results, liveStatus = "") }
        }
    }

    fun setHeadlessTimeoutSec(seconds: Int) {
        _uiState.update { it.copy(headlessTimeoutSec = seconds.coerceIn(4, 20)) }
    }

    fun toggleCodeExporter() {
        _uiState.update { it.copy(showCodeExporter = !it.showCodeExporter) }
    }

    fun selectExportStack(stack: ExportScriptStack) {
        _uiState.update { it.copy(selectedExportStack = stack) }
    }

    fun cancelBypass() {
        activeJob?.cancel()
        _uiState.update { it.copy(isRunning = false, liveStatus = "") }
    }

    fun runBypass() {
        val current = _uiState.value
        val trimmed = current.urlInput.trim()
        if (trimmed.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste a shortened or redirect URL first.") }
            return
        }

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    liveStatus = "Initializing ${current.stackMode.label}${if (current.camoufoxStealthShield) " + Camoufox Stealth" else ""}...",
                    errorMessage = null,
                    result = null,
                )
            }
            try {
                val res = LinkBypassEngine.bypassLink(
                    context = getApplication(),
                    rawUrl = trimmed,
                    stackMode = current.stackMode,
                    blockAdsAndTrackers = current.blockAdsAndTrackers,
                    blockHeavyMedia = current.blockHeavyMedia,
                    headlessTimeoutSec = current.headlessTimeoutSec,
                    onStatusUpdate = { status ->
                        _uiState.update { it.copy(liveStatus = status) }
                    },
                )
                _uiState.update { state ->
                    val updatedHistory = (listOf(res) + state.history)
                        .distinctBy { it.originalUrl }
                        .take(10)
                    state.copy(
                        isRunning = false,
                        liveStatus = "",
                        result = res,
                        history = updatedHistory,
                    )
                }
                com.example.core.assistant.AssistantWorkflowHub.onLinkUnshortened(
                    context = getApplication(),
                    originalUrl = res.originalUrl,
                    resolvedUrl = res.cleanFinalUrl,
                    hopCount = res.hops.size,
                    extraLinks = res.signals.map { it.extractedUrl }.filter { it.startsWith("http") }.distinct().take(5),
                )
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isRunning = false, liveStatus = "") }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        liveStatus = "",
                        errorMessage = e.message ?: "Unable to resolve link.",
                    )
                }
            }
        }
    }

    fun loadHistoryItem(item: LinkBypassResult) {
        _uiState.update {
            it.copy(
                urlInput = item.originalUrl,
                result = item,
                errorMessage = null,
            )
        }
    }
}

