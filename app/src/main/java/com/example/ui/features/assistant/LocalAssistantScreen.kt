package com.example.ui.features.assistant

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.assistant.ActionApprovalStatus
import com.example.core.assistant.AssistantMessage
import com.example.core.assistant.AssistantNote
import com.example.core.assistant.IndexedLocalDocument
import com.example.core.assistant.LocalLlmBackend
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun LocalAssistantScreen(
    viewModel: LocalAssistantViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importLocalDocuments(uris)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("local_assistant_screen"),
    ) {
        // Privacy & Mode Banner
        Surface(
            color = StudioWhite,
            border = BorderStroke(1.dp, StudioBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFECFDF5),
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "Offline private assistant",
                            tint = ClipperEmerald,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Zero-Cloud Private Assistant",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "${state.documents.size} local files · ${state.notes.size} notes · Deterministic offline tools",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                }
            }
        }

        // Sub-navigation tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AssistantTab.entries.forEach { tab ->
                FilterChip(
                    selected = state.activeTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    label = { Text(tab.label) },
                    modifier = Modifier.testTag("assistant_tab_${tab.name.lowercase()}"),
                )
            }
        }

        if (state.isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                color = ClipperIndigo,
            )
        }

        state.statusBanner?.let { msg ->
            Surface(
                color = ClipperIndigoSoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = ClipperIndigo,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        when (state.activeTab) {
            AssistantTab.ASSISTANT -> AssistantChatPane(
                state = state,
                onPromptChange = viewModel::updatePrompt,
                onSend = { viewModel.sendPrompt() },
                onQuickCommand = { viewModel.sendPrompt(it) },
                onApprove = viewModel::approveAction,
                onReject = viewModel::rejectAction,
                modifier = Modifier.weight(1f),
            )

            AssistantTab.FILES -> AssistantFilesPane(
                state = state,
                onPickFiles = {
                    filePicker.launch(arrayOf("text/*", "application/json", "application/xml", "*/*"))
                },
                onSummarize = viewModel::summarizeSelectedDocument,
                onRemoveDoc = viewModel::removeDocument,
                modifier = Modifier.weight(1f),
            )

            AssistantTab.NOTES -> AssistantNotesPane(
                state = state,
                onSelectTag = viewModel::selectTagFilter,
                onAddNote = viewModel::addManualNote,
                onTogglePin = viewModel::togglePinNote,
                onDeleteNote = viewModel::deleteNote,
                modifier = Modifier.weight(1f),
            )

            AssistantTab.LOCAL_AI -> AssistantLocalModelPane(
                state = state,
                onSelectBackend = viewModel::selectLlmBackend,
                onEndpointChange = viewModel::updateLlmEndpoint,
                onSelectModel = viewModel::selectLlmModel,
                onProbe = viewModel::probeLocalServer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AssistantChatPane(
    state: LocalAssistantUiState,
    onPromptChange: (String) -> Unit,
    onSend: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Quick deterministic command pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "15% of 2480" to Icons.Filled.Calculate,
                "42 km to mi" to Icons.Filled.Calculate,
                "Summarize" to Icons.Filled.Summarize,
                "Organize notes" to Icons.Filled.NoteAlt,
            ).forEach { (cmd, icon) ->
                OutlinedButton(
                    onClick = { onQuickCommand(cmd) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(cmd, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.messages, key = { it.id }) { msg ->
                AssistantMessageCard(
                    message = msg,
                    onApprove = { onApprove(msg.id) },
                    onReject = { onReject(msg.id) },
                )
            }
        }

        // Bottom prompt composer
        Surface(
            color = StudioWhite,
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.promptInput,
                    onValueChange = onPromptChange,
                    placeholder = { Text("Search files, calculate, summarize, or create note...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("assistant_prompt_input"),
                )
                Button(
                    onClick = onSend,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("assistant_send_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command")
                }
            }
        }
    }
}

@Composable
private fun AssistantMessageCard(
    message: AssistantMessage,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    val bgColor = if (message.isUser) ClipperIndigo else StudioWhite
    val fgColor = if (message.isUser) Color.White else InkObsidian
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = if (message.isUser) null else BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!message.isUser) {
                Text(
                    text = message.engineTag,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = ClipperIndigo,
                )
            }
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = fgColor,
            )

            // Search matches preview
            if (message.searchMatches.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.searchMatches.forEach { m ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StudioSnow,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${if (m.isNote) "Note" else "File"} • ${m.sourceTitle}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = m.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    }
                }
            }

            // User-approved action card
            message.proposedAction?.let { action ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "User Approval Required: ${action.title}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        Text(
                            text = action.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                        when (action.status) {
                            ActionApprovalStatus.PENDING -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onApprove,
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
                                        modifier = Modifier.testTag("assistant_approve_action_button"),
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Approve & Run")
                                    }
                                    OutlinedButton(onClick = onReject) {
                                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Decline")
                                    }
                                }
                            }
                            ActionApprovalStatus.APPROVED -> {
                                Text(
                                    text = "✓ Approved & executed locally",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = ClipperEmerald,
                                )
                            }
                            ActionApprovalStatus.REJECTED -> {
                                Text(
                                    text = "✕ Declined by user",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ClipperRose,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantFilesPane(
    state: LocalAssistantUiState,
    onPickFiles: () -> Unit,
    onSummarize: (IndexedLocalDocument) -> Unit,
    onRemoveDoc: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Button(
                onClick = onPickFiles,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("assistant_select_files_button"),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Select Local Files to Index (TXT, MD, CSV, JSON, HTML)")
            }
        }

        state.activeSummary?.let { summary ->
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFEEF2FF),
                    border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Offline Summary: ${summary.documentName}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = ClipperIndigo,
                        )
                        Text(
                            text = "${summary.originalWordCount} words · ~${summary.estimatedReadSeconds}s read",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                        )
                        summary.bulletPoints.forEachIndexed { idx, line ->
                            Text(
                                text = "${idx + 1}. $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkObsidian,
                            )
                        }
                        if (summary.keywords.isNotEmpty()) {
                            Text(
                                text = "Keywords: ${summary.keywords.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = ClipperIndigo,
                            )
                        }
                    }
                }
            }
        }

        if (state.documents.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("No files indexed yet", style = MaterialTheme.typography.titleSmall, color = InkObsidian)
                        Text(
                            "Pick any local text, Markdown, CSV, JSON, or HTML document. Your files never leave your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                    }
                }
            }
        } else {
            items(state.documents, key = { it.id }) { doc ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Description, contentDescription = null, tint = ClipperIndigo)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(doc.displayName, style = MaterialTheme.typography.titleSmall, color = InkObsidian)
                            Text(
                                "${doc.wordCount} words · ${(doc.sizeBytes / 1024L).coerceAtLeast(1)} KB",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted,
                            )
                        }
                        OutlinedButton(onClick = { onSummarize(doc) }) {
                            Text("Summarize")
                        }
                        IconButton(onClick = { onRemoveDoc(doc.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove file", tint = ClipperRose)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantNotesPane(
    state: LocalAssistantUiState,
    onSelectTag: (String) -> Unit,
    onAddNote: (String, String, String) -> Unit,
    onTogglePin: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var tagsInput by remember { mutableStateOf("") }
    val allTags = remember(state.notes) {
        listOf("All") + state.notes.flatMap { it.tags }.distinct().sorted()
    }
    val visibleNotes = remember(state.notes, state.selectedNoteTagFilter) {
        if (state.selectedNoteTagFilter == "All") state.notes
        else state.notes.filter { state.selectedNoteTagFilter in it.tags }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("New Local Note", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("Note content") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = tagsInput,
                        onValueChange = { tagsInput = it },
                        label = { Text("Optional comma tags (auto-tags added automatically)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (body.isNotBlank()) {
                                onAddNote(title, body, tagsInput)
                                title = ""
                                body = ""
                                tagsInput = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Save Note Locally")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                allTags.forEach { tag ->
                    FilterChip(
                        selected = state.selectedNoteTagFilter == tag,
                        onClick = { onSelectTag(tag) },
                        label = { Text(tag) },
                    )
                }
            }
        }

        items(visibleNotes, key = { it.id }) { note ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, if (note.pinned) ClipperIndigo else StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = note.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onTogglePin(note.id) }) {
                            Icon(
                                imageVector = if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                contentDescription = "Pin note",
                                tint = if (note.pinned) ClipperIndigo else InkMuted,
                            )
                        }
                        IconButton(onClick = { onDeleteNote(note.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete note", tint = ClipperRose)
                        }
                    }
                    Text(note.body, style = MaterialTheme.typography.bodySmall, color = InkSlate)
                    if (note.tags.isNotEmpty()) {
                        Text(
                            text = note.tags.joinToString("  ") { "#$it" },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ClipperIndigo,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantLocalModelPane(
    state: LocalAssistantUiState,
    onSelectBackend: (LocalLlmBackend) -> Unit,
    onEndpointChange: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onProbe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cfg = state.llmConfig
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Memory, contentDescription = null, tint = ClipperIndigo)
                        Text(
                            "Offline Engine & Optional Local LLM",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    Text(
                        "Deterministic offline tools handle search, math, summarization, and note organization with zero hallucinations. Optionally connect a local open-source model server (Ollama / llama.cpp on localhost or LAN).",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    LocalLlmBackend.entries.forEach { backend ->
                        FilterChip(
                            selected = cfg.backend == backend,
                            onClick = { onSelectBackend(backend) },
                            label = { Text(backend.label) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (cfg.backend != LocalLlmBackend.DETERMINISTIC_ONLY) {
                        OutlinedTextField(
                            value = cfg.endpointUrl,
                            onValueChange = onEndpointChange,
                            label = { Text("Local Server Endpoint (loopback / LAN only)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            cfg.discoveredModels.forEach { model ->
                                FilterChip(
                                    selected = cfg.selectedModel == model,
                                    onClick = { onSelectModel(model) },
                                    label = { Text(model) },
                                )
                            }
                        }
                        Button(
                            onClick = onProbe,
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Test Local Model Connection")
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (cfg.isReachable || cfg.backend == LocalLlmBackend.DETERMINISTIC_ONLY) Color(0xFFECFDF5) else Color(0xFFFFFBEB),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = cfg.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkObsidian,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}
