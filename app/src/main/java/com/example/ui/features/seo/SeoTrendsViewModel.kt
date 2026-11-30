package com.example.ui.features.seo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.MediaStoreSaver
import com.example.core.seo.KeywordResearchReport
import com.example.core.seo.KeywordSortMode
import com.example.core.seo.SearchIntent
import com.example.core.seo.SeoKeywordMetric
import com.example.core.seo.SeoRegion
import com.example.core.seo.SeoTrendsEngine
import com.example.core.seo.TrendingTopicItem
import com.example.core.seo.UrlSeoAuditReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SeoTab(val label: String) {
    TRENDS("Live Trends"),
    KEYWORDS("Keyword Finder"),
    AUDIT("URL SEO Audit"),
}

data class SeoTrendsUiState(
    val activeTab: SeoTab = SeoTab.TRENDS,
    val selectedRegion: SeoRegion = SeoRegion.US,
    // Live Trends
    val isLoadingTrends: Boolean = false,
    val trends: List<TrendingTopicItem> = emptyList(),
    val selectedTrendSourceFilter: String = "All",
    val trendsError: String? = null,
    // Keyword Research
    val seedInput: String = "",
    val deepExpandEnabled: Boolean = true,
    val isResearchingKeywords: Boolean = false,
    val keywordReport: KeywordResearchReport? = null,
    val selectedIntentFilter: SearchIntent? = null,
    val sortMode: KeywordSortMode = KeywordSortMode.OPPORTUNITY,
    val keywordError: String? = null,
    // URL Audit
    val auditUrlInput: String = "",
    val isAuditingUrl: Boolean = false,
    val auditReport: UrlSeoAuditReport? = null,
    val auditError: String? = null,
    // Export / Status feedback
    val statusBanner: String? = null,
) {
    val filteredTrends: List<TrendingTopicItem>
        get() = if (selectedTrendSourceFilter == "All") {
            trends
        } else {
            trends.filter { it.source == selectedTrendSourceFilter }
        }

    val filteredSortedKeywords: List<SeoKeywordMetric>
        get() {
            val base = keywordReport?.keywords ?: return emptyList()
            val filtered = if (selectedIntentFilter == null) {
                base
            } else {
                base.filter { it.intent == selectedIntentFilter }
            }
            return when (sortMode) {
                KeywordSortMode.OPPORTUNITY -> filtered.sortedWith(
                    compareByDescending<SeoKeywordMetric> { it.opportunityScore }
                        .thenByDescending { it.demandScore }
                )
                KeywordSortMode.DEMAND -> filtered.sortedByDescending { it.demandScore }
                KeywordSortMode.LOW_DIFFICULTY -> filtered.sortedWith(
                    compareBy<SeoKeywordMetric> { it.difficultyScore }
                        .thenByDescending { it.demandScore }
                )
                KeywordSortMode.LONG_TAIL -> filtered.sortedWith(
                    compareByDescending<SeoKeywordMetric> { it.wordCount }
                        .thenByDescending { it.opportunityScore }
                )
            }
        }
}

class SeoTrendsViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SeoTrendsUiState())
    val uiState: StateFlow<SeoTrendsUiState> = _uiState.asStateFlow()

    private var trendsJob: Job? = null
    private var keywordsJob: Job? = null
    private var auditJob: Job? = null

    init {
        loadLiveTrends()
    }

    fun selectTab(tab: SeoTab) {
        _uiState.update { it.copy(activeTab = tab, statusBanner = null) }
    }

    fun selectRegion(region: SeoRegion) {
        if (_uiState.value.selectedRegion == region) return
        _uiState.update { it.copy(selectedRegion = region) }
        loadLiveTrends()
    }

    fun setTrendSourceFilter(source: String) {
        _uiState.update { it.copy(selectedTrendSourceFilter = source) }
    }

    fun loadLiveTrends() {
        trendsJob?.cancel()
        val region = _uiState.value.selectedRegion
        trendsJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTrends = true, trendsError = null) }
            try {
                val results = SeoTrendsEngine.fetchLiveTrends(region)
                _uiState.update {
                    it.copy(
                        isLoadingTrends = false,
                        trends = results,
                        trendsError = if (results.isEmpty()) "No live trends returned for ${region.label}. Check internet connection and retry." else null,
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoadingTrends = false,
                        trendsError = t.message ?: "Failed to fetch live trends.",
                    )
                }
            }
        }
    }

    fun updateSeedInput(value: String) {
        _uiState.update { it.copy(seedInput = value, keywordError = null) }
    }

    fun setDeepExpand(enabled: Boolean) {
        _uiState.update { it.copy(deepExpandEnabled = enabled) }
    }

    fun setIntentFilter(intent: SearchIntent?) {
        _uiState.update { it.copy(selectedIntentFilter = intent) }
    }

    fun setSortMode(mode: KeywordSortMode) {
        _uiState.update { it.copy(sortMode = mode) }
    }

    fun inspectTopicAsKeyword(topicTitle: String) {
        _uiState.update {
            it.copy(
                activeTab = SeoTab.KEYWORDS,
                seedInput = topicTitle,
                keywordError = null,
                statusBanner = null,
            )
        }
        runKeywordResearch(overrideSeed = topicTitle)
    }

    fun runKeywordResearch(overrideSeed: String? = null) {
        val seed = (overrideSeed ?: _uiState.value.seedInput).trim()
        if (seed.isBlank()) {
            _uiState.update { it.copy(keywordError = "Enter a topic or seed keyword first.") }
            return
        }
        keywordsJob?.cancel()
        val region = _uiState.value.selectedRegion
        val deepExpand = _uiState.value.deepExpandEnabled
        val liveTrendTitles = _uiState.value.trends.map { it.title }

        keywordsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isResearchingKeywords = true,
                    keywordError = null,
                    statusBanner = null,
                )
            }
            try {
                val report = SeoTrendsEngine.researchKeywords(
                    seed = seed,
                    region = region,
                    deepExpand = deepExpand,
                    liveTrendTitles = liveTrendTitles,
                )
                _uiState.update {
                    it.copy(
                        isResearchingKeywords = false,
                        keywordReport = report,
                        selectedIntentFilter = null,
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isResearchingKeywords = false,
                        keywordError = t.message ?: "Keyword search failed.",
                    )
                }
            }
        }
    }

    fun updateAuditUrlInput(value: String) {
        _uiState.update { it.copy(auditUrlInput = value, auditError = null) }
    }

    fun runUrlSeoAudit() {
        val rawUrl = _uiState.value.auditUrlInput.trim()
        if (rawUrl.isBlank()) {
            _uiState.update { it.copy(auditError = "Paste a website URL to run an SEO audit.") }
            return
        }
        auditJob?.cancel()
        auditJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAuditingUrl = true,
                    auditError = null,
                    statusBanner = null,
                )
            }
            try {
                val report = SeoTrendsEngine.auditWebpageSeo(rawUrl)
                _uiState.update {
                    it.copy(
                        isAuditingUrl = false,
                        auditReport = report,
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAuditingUrl = false,
                        auditError = t.message ?: "Could not fetch or parse URL.",
                    )
                }
            }
        }
    }

    fun exportKeywordsCsv() {
        val report = _uiState.value.keywordReport ?: return
        viewModelScope.launch {
            try {
                val csv = SeoTrendsEngine.exportKeywordsCsv(report)
                val safeSlug = MediaStoreSaver.sanitizeFileName(report.seed).take(32)
                val saved = withContext(Dispatchers.IO) {
                    MediaStoreSaver.saveTextToDownloads(
                        context = getApplication(),
                        content = csv,
                        displayName = "seo_keywords_${safeSlug}_${System.currentTimeMillis()}.csv",
                        mimeType = "text/csv",
                    )
                }
                _uiState.update {
                    it.copy(statusBanner = "Exported ${report.keywords.size} keywords to ${saved.locationLabel}")
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(statusBanner = "CSV export failed: ${t.message}")
                }
            }
        }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
    }
}
