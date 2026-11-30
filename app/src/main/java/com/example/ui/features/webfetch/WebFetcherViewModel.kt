package com.example.ui.features.webfetch

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    val isFetching: Boolean = false,
    val progressStage: String = "",
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    // Mode 1: URL Content Assets
    val pageTitle: String = "",
    val assets: List<DiscoveredWebAsset> = emptyList(),
    val selectedCategory: WebAssetCategory = WebAssetCategory.ALL,
    val isDownloadingAssets: Boolean = false,
    // Mode 2: Whole Page Offline Vault
    val offlineVault: List<OfflinePageSnapshot> = emptyList(),
    val viewingSnapshot: OfflinePageSnapshot? = null,
    // Mode 3: Fetch Source Code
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
        if (mode == WebFetchMode.WHOLE_PAGE) {
            refreshOfflineVault()
        }
    }

    fun updateUrlInput(value: String) {
        _uiState.update { it.copy(urlInput = value, errorMessage = null) }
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

        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetching = true,
                    progressStage = "Connecting...",
                    progressDone = 0,
                    progressTotal = 0,
                    errorMessage = null,
                    statusBanner = null,
                )
            }
            try {
                when (mode) {
                    WebFetchMode.URL_CONTENT -> {
                        val (title, assets) = UniversalWebFetcherEngine.fetchUrlContentAssets(raw)
                        _uiState.update {
                            it.copy(
                                isFetching = false,
                                pageTitle = title,
                                assets = assets,
                                selectedCategory = WebAssetCategory.ALL,
                                statusBanner = if (assets.isEmpty()) "No downloadable assets detected on this URL." else "Found ${assets.size} downloadable asset(s) on \"$title\".",
                            )
                        }
                    }

                    WebFetchMode.WHOLE_PAGE -> {
                        val snapshot = UniversalWebFetcherEngine.fetchWholePageOffline(
                            context = getApplication(),
                            rawUrl = raw,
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
                                statusBanner = "Saved complete page \"${snapshot.title}\" (${snapshot.assetCount} local assets) into Offline Vault!",
                            )
                        }
                    }

                    WebFetchMode.SOURCE_CODE -> {
                        val (title, files) = UniversalWebFetcherEngine.fetchSourceCodeBundle(raw)
                        _uiState.update {
                            it.copy(
                                isFetching = false,
                                pageTitle = title,
                                codeFiles = files,
                                activeCodeFileIndex = 0,
                                codeSearchQuery = "",
                                statusBanner = "Fetched ${files.size} source file(s) from \"$title\".",
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isFetching = false,
                        errorMessage = t.message ?: "Fetch failed.",
                    )
                }
            }
        }
    }

    fun downloadSelectedAssets(asZip: Boolean) {
        val selected = _uiState.value.assets.filter { it.isSelected }
        if (selected.isEmpty() || _uiState.value.isDownloadingAssets) return
        val folderTitle = _uiState.value.pageTitle.ifBlank { "WebAssets" }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloadingAssets = true,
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
        viewModelScope.launch {
            try {
                val res = UniversalWebFetcherEngine.exportOfflineSnapshotAsZip(getApplication(), snapshot)
                _uiState.update { it.copy(statusBanner = "Exported offline page ZIP -> ${res.locationLabel}") }
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = "ZIP export failed: ${t.message}") }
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

    fun showStatus(msg: String) {
        _uiState.update { it.copy(statusBanner = msg) }
    }
}
