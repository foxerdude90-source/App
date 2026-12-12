package com.example.ui.features.assistant

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.assistant.ActiveAssistantHubState
import com.example.core.assistant.AssistantWorkflowHub
import com.example.core.assistant.WorkflowEventSource
import com.example.core.models.InstalledModelStatus
import com.example.core.models.OpenSourceModelCategory
import com.example.core.models.OpenSourceModelHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LocalAssistantUiState(
    val models: List<InstalledModelStatus> = emptyList(),
    val hubState: ActiveAssistantHubState = ActiveAssistantHubState(),
    val promptInput: String = "",
    val crawlUrlInput: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class LocalAssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(LocalAssistantUiState())
    val uiState: StateFlow<LocalAssistantUiState> = _uiState.asStateFlow()

    private val downloadJobs = mutableMapOf<String, Job>()

    init {
        AssistantWorkflowHub.hydrate(application)
        refreshModels()
        viewModelScope.launch {
            AssistantWorkflowHub.state.collect { hub ->
                _uiState.update { it.copy(hubState = hub) }
            }
        }
    }

    fun refreshModels() {
        val ctx = getApplication<Application>()
        AssistantWorkflowHub.refreshActivationIntegrity(ctx)
        val statuses = OpenSourceModelHub.getStatuses(ctx, OpenSourceModelCategory.LOCAL_AI_ASSISTANT)
        _uiState.update { current ->
            val merged = statuses.map { fresh ->
                val prev = current.models.firstOrNull { it.spec.id == fresh.spec.id }
                if (prev != null && prev.isDownloading) {
                    fresh.copy(
                        isDownloading = true,
                        downloadProgress = prev.downloadProgress,
                        statusNote = prev.statusNote,
                    )
                } else {
                    fresh
                }
            }
            current.copy(models = merged)
        }
    }

    fun downloadModel(modelId: String) {
        val spec = OpenSourceModelHub.getSpec(modelId) ?: return
        if (downloadJobs[modelId]?.isActive == true) return
        val ctx = getApplication<Application>()

        downloadJobs[modelId] = viewModelScope.launch {
            _uiState.update { st ->
                st.copy(
                    errorMessage = null,
                    statusMessage = null,
                    models = st.models.map {
                        if (it.spec.id == modelId) {
                            it.copy(
                                isDownloading = true,
                                downloadProgress = 0.02f,
                                statusNote = "Connecting to ${spec.libraryName}...",
                            )
                        } else it
                    },
                )
            }
            try {
                OpenSourceModelHub.downloadModel(ctx, spec) { frac, note ->
                    _uiState.update { st ->
                        st.copy(
                            models = st.models.map {
                                if (it.spec.id == modelId) {
                                    it.copy(
                                        isDownloading = true,
                                        downloadProgress = frac,
                                        statusNote = note,
                                    )
                                } else it
                            },
                        )
                    }
                }
                val fresh = OpenSourceModelHub.getStatuses(ctx, OpenSourceModelCategory.LOCAL_AI_ASSISTANT)
                _uiState.update {
                    it.copy(
                        models = fresh,
                        statusMessage = "${spec.title} downloaded! Tap Activate to make it your app-wide right-hand assistant.",
                    )
                }
            } catch (ce: CancellationException) {
                refreshModels()
                throw ce
            } catch (t: Throwable) {
                val fresh = OpenSourceModelHub.getStatuses(ctx, OpenSourceModelCategory.LOCAL_AI_ASSISTANT)
                _uiState.update {
                    it.copy(
                        models = fresh,
                        errorMessage = t.message ?: "Download failed for ${spec.title}.",
                    )
                }
            } finally {
                downloadJobs.remove(modelId)
            }
        }
    }

    fun cancelDownload(modelId: String) {
        downloadJobs[modelId]?.cancel()
        downloadJobs.remove(modelId)
        _uiState.update { st ->
            st.copy(
                models = st.models.map {
                    if (it.spec.id == modelId) it.copy(isDownloading = false, downloadProgress = 0f, statusNote = "") else it
                },
                statusMessage = "Download cancelled.",
            )
        }
        refreshModels()
    }

    fun deleteModel(modelId: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            if (_uiState.value.hubState.activeModelId == modelId) {
                AssistantWorkflowHub.deactivateModel(ctx)
            }
            OpenSourceModelHub.deleteModel(ctx, modelId)
            refreshModels()
            _uiState.update { it.copy(statusMessage = "Removed local model weights from device.") }
        }
    }

    fun activateModel(modelId: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
            val result = AssistantWorkflowHub.activateModel(ctx, modelId)
            result.onSuccess { spec ->
                _uiState.update {
                    it.copy(
                        statusMessage = "${spec.title} is now ACTIVE across Downloader, Link Unshortener & Web Fetcher.",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Unable to activate local model.")
                }
            }
        }
    }

    fun deactivateModel() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            AssistantWorkflowHub.deactivateModel(ctx)
            _uiState.update { it.copy(statusMessage = "Local assistant deactivated and RAM released.") }
        }
    }

    fun setAutomationToggles(
        autoRouteByTask: Boolean = _uiState.value.hubState.autoRouteByTask,
        onDownload: Boolean = _uiState.value.hubState.autoTriggerOnDownload,
        onUnshorten: Boolean = _uiState.value.hubState.autoTriggerOnUnshorten,
        onWebCrawl: Boolean = _uiState.value.hubState.autoTriggerOnWebCrawl,
    ) {
        AssistantWorkflowHub.setAutomationToggles(
            context = getApplication(),
            autoRouteByTask = autoRouteByTask,
            onDownload = onDownload,
            onUnshorten = onUnshorten,
            onWebCrawl = onWebCrawl,
        )
    }

    fun updatePromptInput(value: String) {
        _uiState.update { it.copy(promptInput = value, errorMessage = null) }
    }

    fun updateCrawlUrlInput(value: String) {
        _uiState.update { it.copy(crawlUrlInput = value, errorMessage = null) }
    }

    fun runDirectPrompt() {
        val prompt = _uiState.value.promptInput.trim()
        if (prompt.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Type a task or question for your activated local model.") }
            return
        }
        AssistantWorkflowHub.runDirectPrompt(
            context = getApplication(),
            prompt = prompt,
            source = WorkflowEventSource.DIRECT_TASK,
            title = prompt.take(44),
        )
    }

    fun runAutomatedCrawlAndAnalyze() {
        val url = _uiState.value.crawlUrlInput.trim()
        if (url.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Paste a webpage URL to auto-crawl & analyze locally.") }
            return
        }
        val goal = _uiState.value.promptInput.trim()
        AssistantWorkflowHub.runAutomatedCrawlAndAnalyze(
            context = getApplication(),
            url = url,
            userGoal = goal,
        )
    }

    fun cancelInference() {
        AssistantWorkflowHub.cancelActiveRun()
    }

    fun clearNotices() {
        AssistantWorkflowHub.clearError()
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }
}
