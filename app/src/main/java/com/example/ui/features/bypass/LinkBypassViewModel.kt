package com.example.ui.features.bypass

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.bypass.AdTrackerBlocklist
import com.example.core.bypass.BypassStackMode
import com.example.core.bypass.ExportScriptStack
import com.example.core.bypass.LinkBypassEngine
import com.example.core.bypass.LinkBypassResult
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
    val headlessTimeoutSec: Int = 10,
    val isRunning: Boolean = false,
    val liveStatus: String = "",
    val result: LinkBypassResult? = null,
    val history: List<LinkBypassResult> = emptyList(),
    val errorMessage: String? = null,
    val selectedExportStack: ExportScriptStack = ExportScriptStack.PLAYWRIGHT_JS,
    val showCodeExporter: Boolean = false,
) {
    val exportedScriptCode: String
        get() = AdTrackerBlocklist.generateExportScript(
            targetUrl = urlInput.ifBlank { result?.originalUrl.orEmpty() },
            stack = selectedExportStack,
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
                    liveStatus = "Initializing ${current.stackMode.label}...",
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
