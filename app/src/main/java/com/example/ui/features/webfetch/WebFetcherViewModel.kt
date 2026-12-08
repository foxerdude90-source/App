package com.example.ui.features.webfetch

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.comic.RenderReadinessStatus
import com.example.core.media.MediaStoreSaver
import com.example.core.webfetch.DiscoveredWebAsset
import com.example.core.webfetch.FetchedSourceFile
import com.example.core.webfetch.OfflinePageSnapshot
import com.example.core.webfetch.UniversalWebFetcherEngine
import com.example.core.webfetch.WebAssetCategory
import com.example.core.webfetch.WebFetchMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WebFetcherUiState(
    val mode: WebFetchMode = WebFetchMode.URL_CONTENT,
    val urlInput: String = "",
    val waitForRenderDetector: Boolean = true,
    val isFetching: Boolean = false,
    val progressStage: String = "",
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val renderStatus: RenderReadinessStatus? = null,
    // Mode 1: URL Content Assets
    val pageTitle: String = "",
    val assets: List<DiscoveredWebAsset> = emptyList(),
    val selectedCategory: WebAssetCategory = WebAssetCategory.ALL,
    val isDownloadingAssets: Boolean = false,
    // Mode 2 & 3: Manhwa Scroll & Whole Page Offline Vault
    val offlineVault: List<OfflinePageSnapshot> = emptyList(),
    val viewingSnapshot: OfflinePageSnapshot? = null,
    val isExportingSnapshot: Boolean = false,
    // Mode 4: Fetch Source Code
    val codeFiles: List<FetchedSourceFile> = emptyList(),
    val activeCodeFileIndex: Int = 0,
    val codeSearchQuery: String = "",
    // Feedback
    val statusBanner: String? = null,
    val errorMessage: String? = null,
) {
    val visibleAssets: List<DiscoveredWebAsset>
        get() = if (selectedCategory == WebAssetCategory.ALL) assets else assets.filter { it.category == selectedCategory }

    val selectedAssetCount: Int
        get() = assets.count { it.isSelected }

    val selectedImageAssetCount: Int
        get() = assets.count { it.isSelected && it.category == WebAssetCategory.IMAGE }

    val activeCodeFile: FetchedSourceFile?
        get() = codeFiles.getOrNull(activeCodeFileIndex)
}

class WebFetcherViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(WebFetcherUiState())
    val uiState: StateFlow<WebFetcherUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null

    init {
        refreshOfflineVault()
    }

    fun selectMode(mode: WebFetchMode) {
        _uiState.update { it.copy(mode = mode, errorMessage = null, statusBanner = null) }
        if (mode == WebFetchMode.WHOLE_PAGE || mode == WebFetchMode.MANHWA_SCROLL) {
            refreshOfflineVault()
        }
    }

    fun updateUrlInput(value: String) {
        _uiState.update { it.copy(urlInput = value, errorMessage = null) }
    }

    fun setWaitForRenderDetector(enabled: Boolean) {
        _uiState.update { it.copy(waitForRenderDetector = enabled) }
    }

    fun selectCategory(cat: WebAssetCategory) {
        _uiState.update { it.copy(selectedCategory = cat) }
    }

    fun toggleAssetSelected(assetId: String) {
        _uiState.update { st ->
            st.copy(assets = st.assets.map { if (it.id == assetId) it.copy(isSelected = !it.isSelected) else it })
        }
    }

    fun selectAllVisibleAssets(select: Boolean) {
        val visibleIds = _uiState.value.visibleAssets.map { it.id }.toSet()
        _uiState.update { st ->
            st.copy(assets = st.assets.map { if (it.id in visibleIds) it.copy(isSelected = select) else it })
        }
    }

    fun selectCodeFile(index: Int) {
        _uiState.update { it.copy(activeCodeFileIndex = index) }
    }

    fun updateCodeSearch(query: String) {
        _uiState.update { it.copy(codeSearchQuery = query) }
    }

    fun executeFetch() {
        val raw = _uiState.value.urlInput.trim()
        if (raw.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste a URL first.") }
            return
        }
        fetchJob?.cancel()
        val mode = _uiState.value.mode
        val useDetector = _uiState.value.waitForRenderDetector

        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetching = true,
                    progressStage = "Connecting...",
                    progressDone = 0,
                    progressTotal = 0,
                    renderStatus = null,
                    errorMessage = null,
                    statusBanner = null,
                    assets = if (mode == WebFetchMode.URL_CONTENT) emptyList() else it.assets,
                    codeFiles = if (mode == WebFetchMode.SOURCE_CODE) emptyList() else it.codeFiles,
                )
            }
            try {
                when (mode) {
                    WebFetchMode.URL_CONTENT -> {
                        val (title, assets) = UniversalWebFetcherEngine.fetchUrlContentAssets(
                            rawUrl = raw,
                            context = getApplication(),
                            waitForRenderDetector = useDetector,
                            onRenderStatus = { status ->
                                _uiState.update { st ->
                                    st.copy(
                                        renderStatus = status,
                                        progressStage = status.stage.label,
                                    )
                                }
                            },
                        )
                        _uiState.update {
                            it.copy(
                                isFetching = false,
                                renderStatus = null,
                                pageTitle = title,
                                assets = assets,
                                selectedCategory = WebAssetCategory.ALL,
                                statusBanner = if (assets.isEmpty()) "No downloadable assets detected on this URL." else "Found ${assets.size} downloadable asset(s) on \"$title\".",
                            )
                        }
                        com.example.core.assistant.AssistantWorkflowHub.onWebPageCrawled(
                            context = getApplication(),
                            url = raw,
                            pageTitle = title,
                            contentSnippet = assets.take(8).joinToString("\n") { "${it.category.label}: ${it.filename} (${it.url})" },
                            discoveredUrls = assets.map { it.url }.take(8),
                        )
                    }

                    WebFetchMode.MANHWA_SCROLL -> {
                        val snapshot = UniversalWebFetcherEngine.fetchManhwaScrollableOffline(
                            context = getApplication(),
                            rawUrl = raw,
                            waitForRenderDetector = useDetector,
                            onRenderStatus = { status ->
                                _uiState.update { st ->
                                    st.copy(
                                        renderStatus = status,
                                        progressStage = status.stage.label,
                                    )
                                }
                            },
                            onProgress = { stage, done, total ->
                                _uiState.update { st ->
                                    st.copy(progressStage = stage, progressDone = done, progressTotal = total)
                                }
                            },
                        )
                        refreshOfflineVault()
                        _uiState.update {
                            it.copy(
                                isFetching = false,
                                renderStatus = null,
                                statusBanner = "Saved Manhwa Scroll \"${snapshot.title}\" (${snapshot.imageFiles.size} verified HD panels). Tap Open Scroll or export .CBZ / .PDF / Merged HD!",
                            )
                        }
                        com.example.core.assistant.AssistantWorkflowHub.onWebPageCrawled(
                            context = getApplication(),
                            url = raw,
                            pageTitle = snapshot.title,
                            contentSnippet = "Saved ${snapshot.imageFiles.size} scroll panels offline.",
                            discoveredUrls = listOf(raw),
                        )
                    }

                    WebFetchMode.WHOLE_PAGE -> {
                        val snapshot = UniversalWebFetcherEngine.fetchWholePageOffline(
                            context = getApplication(),
                            rawUrl = raw,
                            waitForRenderDetector = useDetector,
                            onRenderStatus = { status ->
                                _uiState.update { st ->
                                    st.copy(
                                        renderStatus = status,
                                        progressStage = status.stage.label,
                                    )
                                }
                            },
                            onProgress = { stage, done, total ->
                                _uiState.update { st ->
                                    st.copy(progressStage = stage, progressDone = done, progressTotal = total)
                                }
                            },
                        )
                        refreshOfflineVault()
                        _uiState.update {
                            it.copy(
                                isFetching = false,
                                renderStatus = null,
                                statusBanner = "Saved rendered page \"${snapshot.title}\" (${snapshot.assetCount} local assets) into Offline Vault!",
                            )
                        }
                        com.example.core.assistant.AssistantWorkflowHub.onWebPageCrawled(
                            context = getApplication(),
                            url = raw,
                            pageTitle = snapshot.title,
                            contentSnippet = "Saved rendered offline webpage with ${snapshot.assetCount} local assets.",
                            discoveredUrls = listOf(raw),
                        )
                    }

                    WebFetchMode.SOURCE_CODE -> {
                        val (title, files) = UniversalWebFetcherEngine.fetchSourceCodeBundle(
                            rawUrl = raw,
                            context = getApplication(),
                            onRenderStatus = { status ->
                                _uiState.update { st ->
                                    st.copy(
                                        renderStatus = status,
                                        progressStage = status.stage.label,
                                    )
                                }
                            },
                        )
                        _uiState.update {
                            it.copy(
                                isFetching = false,
                                renderStatus = null,
                                pageTitle = title,
                                codeFiles = files,
                                activeCodeFileIndex = 0,
                                codeSearchQuery = "",
                                statusBanner = "Fetched ${files.size} source file(s) from \"$title\".",
                            )
                        }
                    }

                    WebFetchMode.AUTO_STEP -> {
                        _uiState.update { it.copy(isFetching = false, renderStatus = null) }
                    }
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isFetching = false,
                        renderStatus = null,
                        errorMessage = t.message ?: "Fetch failed.",
                    )
                }
            }
        }
    }

    fun downloadSelectedAssets(asZip: Boolean, mergeSplitPanels: Boolean = false) {
        val selected = _uiState.value.assets.filter { it.isSelected }
        if (selected.isEmpty() || _uiState.value.isDownloadingAssets) return
        val folderTitle = _uiState.value.pageTitle.ifBlank { "WebAssets" }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloadingAssets = true,
                    progressStage = if (mergeSplitPanels) "Downloading & seam-merging HD panels..." else "Downloading selected assets...",
                    progressDone = 0,
                    progressTotal = selected.size,
                    errorMessage = null,
                    statusBanner = null,
                )
            }
            try {
                val msg = UniversalWebFetcherEngine.downloadSelectedAssets(
                    context = getApplication(),
                    folderTitle = folderTitle,
                    assets = selected,
                    asZipArchive = asZip,
                    mergeSplitPanels = mergeSplitPanels,
                    onProgress = { d, t ->
                        _uiState.update { st -> st.copy(progressDone = d, progressTotal = t) }
                    },
                )
                _uiState.update { it.copy(isDownloadingAssets = false, statusBanner = msg) }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isDownloadingAssets = false, errorMessage = t.message ?: "Download failed.") }
            }
        }
    }

    fun refreshOfflineVault() {
        viewModelScope.launch {
            val list = UniversalWebFetcherEngine.loadOfflineVault(getApplication())
            _uiState.update { it.copy(offlineVault = list) }
        }
    }

    fun openSnapshotViewer(snapshot: OfflinePageSnapshot) {
        _uiState.update { it.copy(viewingSnapshot = snapshot) }
    }

    fun closeSnapshotViewer() {
        _uiState.update { it.copy(viewingSnapshot = null) }
    }

    fun exportSnapshotZip(snapshot: OfflinePageSnapshot) {
        if (_uiState.value.isExportingSnapshot) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingSnapshot = true, errorMessage = null, statusBanner = null) }
            try {
                val res = UniversalWebFetcherEngine.exportOfflineSnapshotAsZip(getApplication(), snapshot)
                _uiState.update { it.copy(isExportingSnapshot = false, statusBanner = "Exported offline page ZIP -> ${res.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isExportingSnapshot = false, errorMessage = "ZIP export failed: ${t.message}") }
            }
        }
    }

    fun exportSnapshotCbz(snapshot: OfflinePageSnapshot) {
        if (_uiState.value.isExportingSnapshot) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingSnapshot = true, errorMessage = null, statusBanner = null) }
            try {
                val res = UniversalWebFetcherEngine.exportSnapshotAsCbz(getApplication(), snapshot)
                _uiState.update { it.copy(isExportingSnapshot = false, statusBanner = "Exported .CBZ comic archive -> ${res.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isExportingSnapshot = false, errorMessage = "CBZ export failed: ${t.message}") }
            }
        }
    }

    fun exportSnapshotPdf(snapshot: OfflinePageSnapshot) {
        if (_uiState.value.isExportingSnapshot) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingSnapshot = true, errorMessage = null, statusBanner = null) }
            try {
                val res = UniversalWebFetcherEngine.exportSnapshotAsPdf(getApplication(), snapshot)
                _uiState.update { it.copy(isExportingSnapshot = false, statusBanner = "Exported .PDF comic book -> ${res.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isExportingSnapshot = false, errorMessage = "PDF export failed: ${t.message}") }
            }
        }
    }

    fun exportSnapshotMergedHd(snapshot: OfflinePageSnapshot) {
        if (_uiState.value.isExportingSnapshot) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingSnapshot = true, errorMessage = null, statusBanner = null) }
            try {
                val count = UniversalWebFetcherEngine.exportSnapshotMergedHdPanels(getApplication(), snapshot)
                _uiState.update {
                    it.copy(
                        isExportingSnapshot = false,
                        statusBanner = "Exported $count seam-merged HD manhwa page(s) (no half-cut faces!) into Downloads/Clipper/",
                    )
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isExportingSnapshot = false, errorMessage = "Merged HD export failed: ${t.message}") }
            }
        }
    }

    fun deleteSnapshot(snapshot: OfflinePageSnapshot) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { snapshot.snapshotDir.deleteRecursively() }
            refreshOfflineVault()
            _uiState.update { it.copy(statusBanner = "Deleted \"${snapshot.title}\" from Offline Vault.") }
        }
    }

    fun saveActiveCodeFileToDownloads() {
        val file = _uiState.value.activeCodeFile ?: return
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    MediaStoreSaver.saveTextToDownloads(
                        context = getApplication(),
                        content = file.content,
                        displayName = file.name,
                        mimeType = "text/plain",
                    )
                }
                _uiState.update { it.copy(statusBanner = "Saved ${file.name} -> ${saved.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "Save failed: ${t.message}") }
            }
        }
    }

    fun inspectUnlockedUrl(unlockedUrl: String) {
        _uiState.update {
            it.copy(
                urlInput = unlockedUrl,
                mode = WebFetchMode.URL_CONTENT,
                errorMessage = null,
                statusBanner = "Loaded unlocked URL — scanning downloadable assets...",
            )
        }
        executeFetch()
    }

    fun showStatus(msg: String) {
        _uiState.update { it.copy(statusBanner = msg) }
    }
}
