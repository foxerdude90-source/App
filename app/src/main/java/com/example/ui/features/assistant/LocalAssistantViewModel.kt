package com.example.ui.features.assistant

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.assistant.ActionApprovalStatus
import com.example.core.assistant.AssistantActionType
import com.example.core.assistant.AssistantMessage
import com.example.core.assistant.AssistantNote
import com.example.core.assistant.ConnectedDeviceFolder
import com.example.core.assistant.DeviceFolderEntry
import com.example.core.assistant.DocumentSummaryResult
import com.example.core.assistant.IndexedLocalDocument
import com.example.core.assistant.LocalAssistantEngine
import com.example.core.assistant.LocalLlmBackend
import com.example.core.assistant.LocalLlmConfig
import com.example.core.assistant.OpenClawTaskStep
import com.example.core.llm.OllamaServerStatus
import com.example.core.models.OpenSourceModelHub
import com.example.core.storage.DevicePermissionsHelper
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
    val messages: List<AssistantMessage> = emptyList(),
    val documents: List<IndexedLocalDocument> = emptyList(),
    val connectedFolders: List<ConnectedDeviceFolder> = emptyList(),
    val discoveredDeviceFiles: List<DeviceFolderEntry> = emptyList(),
    val hasMediaPermission: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
    val browsingFolderUri: String? = null,
    val browsingFolderName: String = "",
    val folderNavStack: List<Pair<String, String>> = emptyList(),
    val browserEntries: List<DeviceFolderEntry> = emptyList(),
    val notes: List<AssistantNote> = emptyList(),
    val selectedNoteTagFilter: String = "All",
    val activeSummary: DocumentSummaryResult? = null,
    val llmConfig: LocalLlmConfig = LocalLlmConfig(),
    val ggufInstalled: Boolean = false,
    val ggufDownloading: Boolean = false,
    val ggufDownloadProgress: Float = 0f,
    val openClawGoalInput: String = "",
    val openClawSteps: List<OpenClawTaskStep> = emptyList(),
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
            val folders = LocalAssistantEngine.listConnectedSafFolders(ctx)
            val mediaPerm = DevicePermissionsHelper.hasMediaReadPermission(ctx)
            val allFiles = DevicePermissionsHelper.hasAllFilesAccess()
            val discovered = LocalAssistantEngine.discoverDeviceDocuments(ctx, maxFiles = 35)
            val ggufReady = OpenSourceModelHub.isInstalled(ctx, OpenSourceModelHub.ID_LLAMACPP_QWEN_05B)
            _uiState.update {
                it.copy(
                    notes = notes,
                    documents = docs,
                    connectedFolders = folders,
                    discoveredDeviceFiles = discovered,
                    hasMediaPermission = mediaPerm,
                    hasAllFilesAccess = allFiles,
                    ggufInstalled = ggufReady,
                )
            }
        }
    }

    fun refreshDeviceFileAccess() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val mediaPerm = DevicePermissionsHelper.hasMediaReadPermission(ctx)
            val allFiles = DevicePermissionsHelper.hasAllFilesAccess()
            val folders = LocalAssistantEngine.listConnectedSafFolders(ctx)
            val discovered = LocalAssistantEngine.discoverDeviceDocuments(ctx, maxFiles = 40)
            _uiState.update {
                it.copy(
                    hasMediaPermission = mediaPerm,
                    hasAllFilesAccess = allFiles,
                    connectedFolders = folders,
                    discoveredDeviceFiles = discovered,
                    statusBanner = if (discovered.isNotEmpty()) {
                        "Auto-discovered ${discovered.size} readable device file(s)."
                    } else if (mediaPerm || allFiles) {
                        "Storage permission active — ready to fetch device files."
                    } else {
                        it.statusBanner
                    },
                )
            }
        }
    }

    fun indexAllDiscoveredDeviceFiles() {
        val entries = _uiState.value.discoveredDeviceFiles.take(25)
        if (entries.isEmpty()) return
        importLocalDocuments(entries.map { Uri.parse(it.uriString) })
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

    fun connectDeviceFolder(treeUri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }.onFailure {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val folderName = runCatching { DocumentFile.fromTreeUri(ctx, treeUri)?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Device Folder"

        viewModelScope.launch {
            val refreshed = withContext(Dispatchers.IO) { LocalAssistantEngine.listConnectedSafFolders(ctx) }
            val merged = (refreshed + ConnectedDeviceFolder(treeUri.toString(), folderName)).distinctBy { it.uriString }
            _uiState.update {
                it.copy(
                    connectedFolders = merged,
                    folderNavStack = emptyList(),
                    statusBanner = "Connected device folder \"$folderName\" — browse & fetch files below.",
                )
            }
            openFolderInBrowser(treeUri.toString(), folderName, pushToStack = false)
        }
    }

    fun openFolderInBrowser(uriString: String, folderName: String, pushToStack: Boolean = true) {
        viewModelScope.launch {
            val prevUri = _uiState.value.browsingFolderUri
            val prevName = _uiState.value.browsingFolderName
            _uiState.update { it.copy(isBusy = true) }
            val entries = LocalAssistantEngine.browseSafDirectory(getApplication(), Uri.parse(uriString))
            _uiState.update { state ->
                val nextStack = if (pushToStack && prevUri != null && prevUri != uriString) {
                    state.folderNavStack + (prevUri to prevName)
                } else {
                    state.folderNavStack
                }
                state.copy(
                    isBusy = false,
                    browsingFolderUri = uriString,
                    browsingFolderName = folderName,
                    folderNavStack = nextStack,
                    browserEntries = entries,
                )
            }
        }
    }

    fun navigateBrowserUp() {
        val stack = _uiState.value.folderNavStack
        if (stack.isEmpty()) {
            _uiState.update {
                it.copy(browsingFolderUri = null, browsingFolderName = "", browserEntries = emptyList())
            }
            return
        }
        val (parentUri, parentName) = stack.last()
        _uiState.update { it.copy(folderNavStack = stack.dropLast(1)) }
        openFolderInBrowser(parentUri, parentName, pushToStack = false)
    }

    fun fetchFileFromBrowser(entry: DeviceFolderEntry) {
        if (entry.isDirectory) {
            openFolderInBrowser(entry.uriString, entry.name, pushToStack = true)
            return
        }
        importLocalDocuments(listOf(Uri.parse(entry.uriString)))
    }

    fun indexAllFilesInCurrentFolder() {
        val activeUri = _uiState.value.browsingFolderUri ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusBanner = "Scanning text/doc files inside ${_uiState.value.browsingFolderName}...") }
            val uris = LocalAssistantEngine.collectIndexableFilesInFolder(getApplication(), Uri.parse(activeUri), maxFiles = 30)
            if (uris.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusBanner = "No text/code/doc files found in ${_uiState.value.browsingFolderName}. Tap any individual file to fetch it.",
                    )
                }
            } else {
                importLocalDocuments(uris)
            }
        }
    }

    fun disconnectDeviceFolder(uriString: String) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        _uiState.update { state ->
            val remaining = state.connectedFolders.filterNot { it.uriString == uriString }
            val clearedBrowser = state.browsingFolderUri == uriString
            state.copy(
                connectedFolders = remaining,
                browsingFolderUri = if (clearedBrowser) null else state.browsingFolderUri,
                browsingFolderName = if (clearedBrowser) "" else state.browsingFolderName,
                browserEntries = if (clearedBrowser) emptyList() else state.browserEntries,
                folderNavStack = if (clearedBrowser) emptyList() else state.folderNavStack,
                statusBanner = "Disconnected device folder access.",
            )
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

    fun applyOllamaServerStatus(status: OllamaServerStatus) {
        val modelNames = status.models.map { it.name }
        _uiState.update { state ->
            val merged = if (modelNames.isNotEmpty()) modelNames else state.llmConfig.discoveredModels
            state.copy(
                llmConfig = state.llmConfig.copy(
                    backend = if (status.isOnline) LocalLlmBackend.OLLAMA_LOCAL else state.llmConfig.backend,
                    endpointUrl = status.endpoint.ifBlank { state.llmConfig.endpointUrl },
                    isReachable = status.isOnline,
                    discoveredModels = merged,
                    selectedModel = modelNames.firstOrNull() ?: state.llmConfig.selectedModel,
                    statusDetail = status.message,
                ),
            )
        }
    }

    fun downloadLlamaCppGgufModel() {
        if (_uiState.value.ggufDownloading) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    ggufDownloading = true,
                    ggufDownloadProgress = 0.02f,
                    statusBanner = "Downloading Qwen2.5-0.5B Q4_K_M GGUF weights for llama.cpp...",
                )
            }
            val spec = OpenSourceModelHub.getSpec(OpenSourceModelHub.ID_LLAMACPP_QWEN_05B)
            val result = if (spec != null) {
                runCatching {
                    OpenSourceModelHub.downloadModel(
                        context = getApplication(),
                        spec = spec,
                    ) { progress, detail ->
                        _uiState.update {
                            it.copy(
                                ggufDownloadProgress = progress,
                                statusBanner = detail,
                            )
                        }
                    }
                }
            } else {
                Result.failure(IllegalStateException("GGUF model spec not found."))
            }
            _uiState.update {
                it.copy(
                    ggufDownloading = false,
                    ggufInstalled = result.isSuccess,
                    ggufDownloadProgress = if (result.isSuccess) 1f else 0f,
                    statusBanner = result.fold(
                        onSuccess = { file -> "GGUF ready locally: ${file.name} (${file.length() / (1024 * 1024)} MB)" },
                        onFailure = { err -> "GGUF download failed: ${err.message}" },
                    ),
                )
            }
        }
    }

    fun updateOpenClawGoal(goal: String) {
        _uiState.update { it.copy(openClawGoalInput = goal) }
    }

    /**
     * OpenClaw autonomous multi-step local task planner & executor:
     * Decomposes a high-level goal into deterministic on-device tool steps (search -> summarize/organize -> save note).
     */
    fun runOpenClawAutonomousTask() {
        val goal = _uiState.value.openClawGoalInput.trim()
        if (goal.isEmpty() || _uiState.value.isBusy) return

        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val initialSteps = listOf(
                OpenClawTaskStep(1, "Search indexed files & notes for \"$goal\"", "local_search"),
                OpenClawTaskStep(2, "Synthesize structured key findings", "tfidf_extractor"),
                OpenClawTaskStep(3, "Commit organized OpenClaw summary note", "notes_writer"),
            )
            _uiState.update {
                it.copy(
                    isBusy = true,
                    openClawSteps = initialSteps,
                    statusBanner = "OpenClaw agent executing 3 local tool steps...",
                )
            }

            val snapshot = _uiState.value
            val matches = withContext(Dispatchers.Default) {
                LocalAssistantEngine.searchDocumentsAndNotes(goal, snapshot.documents, snapshot.notes)
            }
            val step1Out = if (matches.isEmpty()) {
                "0 direct file hits; using prompt context directly."
            } else {
                "Matched ${matches.size} local source(s): ${matches.take(3).joinToString { it.sourceTitle }}"
            }
            _uiState.update { st ->
                st.copy(
                    openClawSteps = st.openClawSteps.map {
                        if (it.index == 1) it.copy(completed = true, output = step1Out) else it
                    },
                )
            }

            val synthesisBody = withContext(Dispatchers.Default) {
                val combined = matches.take(3).joinToString("\n") { "${it.sourceTitle}: ${it.snippet}" }
                if (combined.isNotBlank()) {
                    val sum = LocalAssistantEngine.summarizeDocument(goal, combined, maxBullets = 4)
                    sum.bulletPoints.joinToString("\n• ", prefix = "• ")
                } else {
                    "• Goal logged: $goal\n• Indexed files available: ${snapshot.documents.size}\n• Local notes available: ${snapshot.notes.size}"
                }
            }
            _uiState.update { st ->
                st.copy(
                    openClawSteps = st.openClawSteps.map {
                        if (it.index == 2) it.copy(completed = true, output = synthesisBody.take(160)) else it
                    },
                )
            }

            val newNote = AssistantNote(
                title = "OpenClaw: ${goal.take(36)}",
                body = synthesisBody,
                tags = (listOf("openclaw") + LocalAssistantEngine.suggestTagsForNote(goal, synthesisBody)).distinct(),
            )
            val updatedNotes = listOf(newNote) + _uiState.value.notes
            withContext(Dispatchers.IO) { LocalAssistantEngine.saveNotes(ctx, updatedNotes) }

            _uiState.update { st ->
                st.copy(
                    isBusy = false,
                    notes = updatedNotes,
                    openClawSteps = st.openClawSteps.map {
                        if (it.index == 3) it.copy(completed = true, output = "Saved note \"${newNote.title}\"") else it
                    },
                    statusBanner = "OpenClaw completed 3/3 autonomous steps locally.",
                )
            }
        }
    }
}

