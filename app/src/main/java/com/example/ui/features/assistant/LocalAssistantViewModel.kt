package com.example.ui.features.assistant

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.assistant.ActionApprovalStatus
import com.example.core.assistant.AssistantActionType
import com.example.core.assistant.AssistantMessage
import com.example.core.assistant.AssistantNote
import com.example.core.assistant.DocumentSummaryResult
import com.example.core.assistant.IndexedLocalDocument
import com.example.core.assistant.LocalAssistantEngine
import com.example.core.assistant.LocalLlmBackend
import com.example.core.assistant.LocalLlmConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AssistantTab(val label: String) {
    ASSISTANT("Assistant"),
    FILES("Files"),
    NOTES("Notes"),
    LOCAL_AI("Local Engine"),
}

data class LocalAssistantUiState(
    val activeTab: AssistantTab = AssistantTab.ASSISTANT,
    val promptInput: String = "",
    val messages: List<AssistantMessage> = listOf(
        AssistantMessage(
            isUser = false,
            text = "Private Local Assistant ready. Everything runs 100% on-device — search selected files, summarize documents, organize notes, run math/unit calculations, and approve actions before they run.",
            engineTag = "Deterministic Local",
        ),
    ),
    val documents: List<IndexedLocalDocument> = emptyList(),
    val notes: List<AssistantNote> = emptyList(),
    val selectedNoteTagFilter: String = "All",
    val activeSummary: DocumentSummaryResult? = null,
    val llmConfig: LocalLlmConfig = LocalLlmConfig(),
    val isBusy: Boolean = false,
    val statusBanner: String? = null,
)

class LocalAssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(LocalAssistantUiState())
    val uiState: StateFlow<LocalAssistantUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val notes = LocalAssistantEngine.loadNotes(ctx)
            val docs = LocalAssistantEngine.loadDocuments(ctx)
            _uiState.update { it.copy(notes = notes, documents = docs) }
        }
    }

    fun selectTab(tab: AssistantTab) = _uiState.update { it.copy(activeTab = tab, statusBanner = null) }
    fun updatePrompt(value: String) = _uiState.update { it.copy(promptInput = value) }
    fun selectTagFilter(tag: String) = _uiState.update { it.copy(selectedNoteTagFilter = tag) }

    fun sendPrompt(overridePrompt: String? = null) {
        val text = (overridePrompt ?: _uiState.value.promptInput).trim()
        if (text.isEmpty() || _uiState.value.isBusy) return
        val userMsg = AssistantMessage(isUser = true, text = text)
        _uiState.update {
            it.copy(
                promptInput = if (overridePrompt == null) "" else it.promptInput,
                messages = it.messages + userMsg,
                isBusy = true,
                statusBanner = null,
            )
        }

        viewModelScope.launch {
            val snapshot = _uiState.value
            val deterministicReply = withContext(Dispatchers.Default) {
                LocalAssistantEngine.processDeterministicCommand(text, snapshot.documents, snapshot.notes)
            }

            // If user explicitly enabled a reachable local Ollama/llama.cpp server and deterministic
            // didn't produce a direct math/action result, augment with the local model.
            val finalReply = if (
                snapshot.llmConfig.backend != LocalLlmBackend.DETERMINISTIC_ONLY &&
                snapshot.llmConfig.isReachable &&
                deterministicReply.proposedAction == null &&
                deterministicReply.engineTag == "Deterministic Local"
            ) {
                val topContext = LocalAssistantEngine
                    .searchDocumentsAndNotes(text, snapshot.documents, snapshot.notes)
                    .take(3)
                    .joinToString("\n---\n") { "[${it.sourceTitle}]: ${it.snippet}" }
                val llmText = LocalAssistantEngine.queryLocalLlmIfReachable(snapshot.llmConfig, text, topContext)
                if (llmText != null) {
                    AssistantMessage(
                        isUser = false,
                        text = llmText,
                        engineTag = "${snapshot.llmConfig.selectedModel} (Local)",
                    )
                } else {
                    deterministicReply
                }
            } else {
                deterministicReply
            }

            _uiState.update {
                it.copy(
                    messages = it.messages + finalReply,
                    isBusy = false,
                )
            }
        }
    }

    fun approveAction(messageId: String) {
        val msg = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
        val action = msg.proposedAction ?: return
        if (action.status != ActionApprovalStatus.PENDING) return

        viewModelScope.launch {
            val ctx = getApplication<Application>()
            var feedback = ""
            when (action.type) {
                AssistantActionType.CREATE_NOTE,
                AssistantActionType.SUMMARIZE_DOCUMENT -> {
                    val newNote = AssistantNote(
                        title = action.payloadTitle.ifBlank { "Assistant Note" },
                        body = action.payloadBody,
                        tags = action.payloadTags.ifEmpty {
                            LocalAssistantEngine.suggestTagsForNote(action.payloadTitle, action.payloadBody)
                        },
                    )
                    val updated = listOf(newNote) + _uiState.value.notes
                    withContext(Dispatchers.IO) { LocalAssistantEngine.saveNotes(ctx, updated) }
                    _uiState.update { it.copy(notes = updated) }
                    feedback = "Approved & saved note \"${newNote.title}\"."
                }

                AssistantActionType.AUTO_TAG_NOTES -> {
                    val reorganized = _uiState.value.notes.map { note ->
                        val suggested = LocalAssistantEngine.suggestTagsForNote(note.title, note.body)
                        note.copy(tags = (note.tags + suggested).distinct())
                    }
                    withContext(Dispatchers.IO) { LocalAssistantEngine.saveNotes(ctx, reorganized) }
                    _uiState.update { it.copy(notes = reorganized) }
                    feedback = "Organized and tagged ${reorganized.size} local notes."
                }

                AssistantActionType.EXPORT_NOTES_REPORT -> {
                    val file = withContext(Dispatchers.IO) {
                        LocalAssistantEngine.exportNotesMarkdown(ctx, _uiState.value.notes)
                    }
                    feedback = "Exported offline report to ${file.name}."
                }

                AssistantActionType.CLEAR_CHAT -> {
                    _uiState.update { it.copy(messages = emptyList()) }
                    feedback = "Conversation history cleared."
                }
            }

            _uiState.update { state ->
                state.copy(
                    messages = state.messages.map { m ->
                        if (m.id == messageId && m.proposedAction != null) {
                            m.copy(proposedAction = m.proposedAction.copy(status = ActionApprovalStatus.APPROVED))
                        } else m
                    },
                    statusBanner = feedback,
                )
            }
        }
    }

    fun rejectAction(messageId: String) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages.map { m ->
                    if (m.id == messageId && m.proposedAction != null) {
                        m.copy(proposedAction = m.proposedAction.copy(status = ActionApprovalStatus.REJECTED))
                    } else m
                },
                statusBanner = "Action cancelled — no changes made.",
            )
        }
    }

    fun importLocalDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusBanner = "Indexing ${uris.size} local file(s)...") }
            val ctx = getApplication<Application>()
            val imported = uris.mapNotNull { uri ->
                runCatching { LocalAssistantEngine.readLocalDocument(ctx, uri) }.getOrNull()
            }
            val merged = (imported + _uiState.value.documents).distinctBy { it.uriString }
            withContext(Dispatchers.IO) { LocalAssistantEngine.saveDocuments(ctx, merged) }
            _uiState.update {
                it.copy(
                    documents = merged,
                    isBusy = false,
                    statusBanner = "Indexed ${imported.size} file(s) locally for offline search & summary.",
                )
            }
        }
    }

    fun removeDocument(docId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.documents.filterNot { it.id == docId }
            withContext(Dispatchers.IO) { LocalAssistantEngine.saveDocuments(getApplication(), updated) }
            _uiState.update { it.copy(documents = updated) }
        }
    }

    fun summarizeSelectedDocument(doc: IndexedLocalDocument) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                LocalAssistantEngine.summarizeDocument(doc.displayName, doc.extractedText, maxBullets = 5)
            }
            _uiState.update { it.copy(activeSummary = result) }
        }
    }

    fun addManualNote(title: String, body: String, tagsRaw: String) {
        val cleanTitle = title.trim().ifEmpty { "Untitled Note" }
        val cleanBody = body.trim()
        if (cleanBody.isEmpty()) return
        val manualTags = tagsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val finalTags = (manualTags + LocalAssistantEngine.suggestTagsForNote(cleanTitle, cleanBody)).distinct()
        val note = AssistantNote(title = cleanTitle, body = cleanBody, tags = finalTags)
        viewModelScope.launch {
            val updated = listOf(note) + _uiState.value.notes
            withContext(Dispatchers.IO) { LocalAssistantEngine.saveNotes(getApplication(), updated) }
            _uiState.update { it.copy(notes = updated, statusBanner = "Saved local note \"$cleanTitle\".") }
        }
    }

    fun togglePinNote(noteId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.notes.map {
                if (it.id == noteId) it.copy(pinned = !it.pinned) else it
            }.sortedByDescending { it.pinned }
            withContext(Dispatchers.IO) { LocalAssistantEngine.saveNotes(getApplication(), updated) }
            _uiState.update { it.copy(notes = updated) }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.notes.filterNot { it.id == noteId }
            withContext(Dispatchers.IO) { LocalAssistantEngine.saveNotes(getApplication(), updated) }
            _uiState.update { it.copy(notes = updated) }
        }
    }

    fun selectLlmBackend(backend: LocalLlmBackend) {
        _uiState.update {
            it.copy(
                llmConfig = it.llmConfig.copy(
                    backend = backend,
                    endpointUrl = if (backend.defaultEndpoint.isNotEmpty()) backend.defaultEndpoint else it.llmConfig.endpointUrl,
                    isReachable = false,
                    statusDetail = if (backend == LocalLlmBackend.DETERMINISTIC_ONLY) {
                        "100% on-device deterministic mode active. No cloud calls."
                    } else {
                        "Tap Test Connection to probe your local ${backend.label}."
                    },
                ),
            )
        }
    }

    fun updateLlmEndpoint(url: String) {
        _uiState.update { it.copy(llmConfig = it.llmConfig.copy(endpointUrl = url)) }
    }

    fun selectLlmModel(model: String) {
        _uiState.update { it.copy(llmConfig = it.llmConfig.copy(selectedModel = model)) }
    }

    fun probeLocalServer() {
        val current = _uiState.value.llmConfig
        if (current.backend == LocalLlmBackend.DETERMINISTIC_ONLY) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val allowed = LocalAssistantEngine.isAllowedLocalEndpoint(current.endpointUrl)
            if (!allowed) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        llmConfig = it.llmConfig.copy(
                            isReachable = false,
                            statusDetail = "Blocked: Only local loopback (127.0.0.1/localhost) or LAN IPs are permitted.",
                        ),
                    )
                }
                return@launch
            }
            val (ok, models) = LocalAssistantEngine.probeLocalLlmServer(current)
            _uiState.update { state ->
                val mergedModels = if (models.isNotEmpty()) models else state.llmConfig.discoveredModels
                state.copy(
                    isBusy = false,
                    llmConfig = state.llmConfig.copy(
                        isReachable = ok,
                        discoveredModels = mergedModels,
                        selectedModel = models.firstOrNull() ?: state.llmConfig.selectedModel,
                        statusDetail = if (ok) {
                            "Connected locally (${models.size} local model(s) ready)."
                        } else {
                            "Local server not running at ${current.endpointUrl}. Deterministic offline tools remain active."
                        },
                    ),
                )
            }
        }
    }
}
