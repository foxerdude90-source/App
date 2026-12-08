package com.example.ui.features.workflow

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.workflow.TemporalFirecrawlEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WorkflowEngineUiState(
    val urlInput: String = "https://example.com",
    val firecrawlEndpoint: String = "",
    val isRunning: Boolean = false,
    val quickScrapeResult: TemporalFirecrawlEngine.FirecrawlScrapeResult? = null,
    val activeWorkflow: TemporalFirecrawlEngine.DurableWorkflow? = null,
    val savedWorkflows: List<TemporalFirecrawlEngine.DurableWorkflow> = emptyList(),
    val statusBanner: String? = null,
    val errorMessage: String? = null,
)

class WorkflowEngineViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(WorkflowEngineUiState())
    val uiState: StateFlow<WorkflowEngineUiState> = _uiState.asStateFlow()

    init {
        refreshSavedWorkflows()
    }

    fun updateUrlInput(value: String) {
        _uiState.update { it.copy(urlInput = value, errorMessage = null) }
    }

    fun updateFirecrawlEndpoint(value: String) {
        _uiState.update { it.copy(firecrawlEndpoint = value) }
    }

    fun refreshSavedWorkflows() {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = TemporalFirecrawlEngine.loadAllWorkflows(getApplication())
            _uiState.update {
                it.copy(
                    savedWorkflows = loaded,
                    activeWorkflow = it.activeWorkflow ?: loaded.firstOrNull(),
                )
            }
        }
    }

    fun runQuickFirecrawlScrape() {
        val current = _uiState.value
        if (current.urlInput.isBlank() || current.isRunning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunning = true, errorMessage = null, statusBanner = "Firecrawl extracting clean Markdown...") }
            runCatching {
                TemporalFirecrawlEngine.firecrawlUrlToMarkdown(current.urlInput, current.firecrawlEndpoint)
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        quickScrapeResult = result,
                        statusBanner = "Extracted ${result.wordCount} words & ${result.links.size} links via ${result.engineUsed}.",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = err.message ?: "Unable to scrape URL.",
                        statusBanner = null,
                    )
                }
            }
        }
    }

    fun runNewDurableWorkflow() {
        val current = _uiState.value
        if (current.urlInput.isBlank() || current.isRunning) return
        val wf = TemporalFirecrawlEngine.createDefaultWorkflow(current.urlInput)
        executeWorkflow(wf)
    }

    fun resumeWorkflow(workflow: TemporalFirecrawlEngine.DurableWorkflow) {
        if (_uiState.value.isRunning) return
        executeWorkflow(workflow)
    }

    fun selectWorkflow(workflow: TemporalFirecrawlEngine.DurableWorkflow) {
        _uiState.update { it.copy(activeWorkflow = workflow) }
    }

    fun deleteWorkflow(workflowId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            TemporalFirecrawlEngine.deleteWorkflow(getApplication(), workflowId)
            val remaining = TemporalFirecrawlEngine.loadAllWorkflows(getApplication())
            _uiState.update {
                it.copy(
                    savedWorkflows = remaining,
                    activeWorkflow = if (it.activeWorkflow?.workflowId == workflowId) remaining.firstOrNull() else it.activeWorkflow,
                    statusBanner = "Deleted workflow checkpoint $workflowId.",
                )
            }
        }
    }

    private fun executeWorkflow(workflow: TemporalFirecrawlEngine.DurableWorkflow) {
        val endpoint = _uiState.value.firecrawlEndpoint
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    activeWorkflow = workflow,
                    errorMessage = null,
                    statusBanner = "Running Temporal durable workflow ${workflow.workflowId}...",
                )
            }
            val finished = TemporalFirecrawlEngine.executeOrResumeWorkflow(
                context = getApplication(),
                initialWorkflow = workflow,
                selfHostedFirecrawlEndpoint = endpoint,
                onCheckpoint = { updated ->
                    _uiState.update { st ->
                        val others = st.savedWorkflows.filterNot { it.workflowId == updated.workflowId }
                        st.copy(
                            activeWorkflow = updated,
                            savedWorkflows = listOf(updated) + others,
                        )
                    }
                },
            )
            _uiState.update {
                it.copy(
                    isRunning = false,
                    activeWorkflow = finished,
                    statusBanner = if (finished.isComplete) {
                        "Workflow ${finished.workflowId} completed (${finished.completedCount}/${finished.steps.size} steps committed)."
                    } else {
                        "Workflow paused/failed at checkpoint — tap Resume to continue safely from last step."
                    },
                )
            }
        }
    }
}
