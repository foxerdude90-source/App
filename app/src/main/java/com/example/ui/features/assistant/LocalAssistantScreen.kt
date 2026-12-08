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
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.assistant.ActionApprovalStatus
import com.example.core.assistant.AssistantMessage
import com.example.core.assistant.AssistantNote
import com.example.core.assistant.DeviceFolderEntry
import com.example.core.assistant.IndexedLocalDocument
import com.example.core.assistant.LocalLlmBackend
import com.example.core.llm.OllamaServerStatus
import com.example.core.storage.DevicePermissionsHelper
import com.example.ui.components.LocalOllamaManagerCard
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun LocalAssistantScreen(
    viewModel: LocalAssistantViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshDeviceFileAccess()
    }
    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshDeviceFileAccess()
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importLocalDocuments(uris)
    }
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) viewModel.connectDeviceFolder(treeUri)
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
                onApprove = viewModel::approveAction,
                onReject = viewModel::rejectAction,
                modifier = Modifier.weight(1f),
            )

            AssistantTab.FILES -> AssistantFilesPane(
                state = state,
                onRequestStoragePermission = {
                    if (DevicePermissionsHelper.supportsAllFilesAccessSettings() && !state.hasAllFilesAccess) {
                        allFilesSettingsLauncher.launch(DevicePermissionsHelper.createAllFilesAccessIntent(context))
                    } else {
                        mediaPermissionLauncher.launch(DevicePermissionsHelper.requiredAllMediaPermissions())
                    }
                },
                onAutoRefreshFiles = viewModel::refreshDeviceFileAccess,
                onIndexAllDiscovered = viewModel::indexAllDiscoveredDeviceFiles,
                onConnectFolder = { folderPicker.launch(null) },
                onPickFiles = {
                    filePicker.launch(arrayOf("text/*", "application/json", "application/xml", "*/*"))
                },
                onOpenConnectedFolder = { uri, name -> viewModel.openFolderInBrowser(uri, name, pushToStack = false) },
                onDisconnectFolder = viewModel::disconnectDeviceFolder,
                onBrowserUp = viewModel::navigateBrowserUp,
                onFetchBrowserEntry = viewModel::fetchFileFromBrowser,
                onIndexCurrentFolder = viewModel::indexAllFilesInCurrentFolder,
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
                onOllamaStatusChanged = viewModel::applyOllamaServerStatus,
                onDownloadGguf = viewModel::downloadLlamaCppGgufModel,
                onOpenClawGoalChange = viewModel::updateOpenClawGoal,
                onRunOpenClaw = viewModel::runOpenClawAutonomousTask,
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
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("assistant_chat_list"),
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
    onRequestStoragePermission: () -> Unit,
    onAutoRefreshFiles: () -> Unit,
    onIndexAllDiscovered: () -> Unit,
    onConnectFolder: () -> Unit,
    onPickFiles: () -> Unit,
    onOpenConnectedFolder: (String, String) -> Unit,
    onDisconnectFolder: (String) -> Unit,
    onBrowserUp: () -> Unit,
    onFetchBrowserEntry: (DeviceFolderEntry) -> Unit,
    onIndexCurrentFolder: () -> Unit,
    onSummarize: (IndexedLocalDocument) -> Unit,
    onRemoveDoc: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Device File Manager Access & Verification Card
        item {
            val hasAccess = state.hasAllFilesAccess || state.hasMediaPermission || state.connectedFolders.isNotEmpty()
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, if (hasAccess) ClipperEmerald.copy(alpha = 0.45f) else StudioBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("assistant_file_manager_card"),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = null,
                                tint = if (hasAccess) ClipperEmerald else ClipperAmber,
                            )
                            Column {
                                Text(
                                    text = "Device File Manager Access",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = if (state.hasAllFilesAccess) {
                                        "All Files Access active • ${state.discoveredDeviceFiles.size} device file(s) auto-detected"
                                    } else if (hasAccess) {
                                        "Active • ${state.discoveredDeviceFiles.size} auto-detected · ${state.connectedFolders.size} custom folder(s)"
                                    } else {
                                        "Allow storage permission to automatically fetch Downloads & Documents without manual picking"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                        Surface(
                            color = if (hasAccess) ClipperEmeraldSoft else ClipperAmberSoft,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = if (hasAccess) "ACTIVE" else "ALLOW",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hasAccess) ClipperEmerald else ClipperAmber,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Button(
                        onClick = if (state.hasAllFilesAccess) onAutoRefreshFiles else onRequestStoragePermission,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.hasAllFilesAccess) ClipperEmerald else ClipperIndigo,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_allow_storage_button"),
                    ) {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.hasAllFilesAccess) "Refresh Auto-Fetched Device Files" else "Allow Storage & Auto-Fetch Files",
                            maxLines = 1,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onConnectFolder,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assistant_connect_folder_button"),
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Browse Folder", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onPickFiles,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assistant_select_files_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Pick Files", maxLines = 1)
                        }
                    }

                    if (state.connectedFolders.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.connectedFolders.forEach { folder ->
                                val selected = state.browsingFolderUri == folder.uriString
                                FilterChip(
                                    selected = selected,
                                    onClick = { onOpenConnectedFolder(folder.uriString, folder.displayName) },
                                    label = { Text(folder.displayName, maxLines = 1) },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Disconnect ${folder.displayName}",
                                            modifier = Modifier
                                                .size(15.dp)
                                                .clickable { onDisconnectFolder(folder.uriString) },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Auto-Discovered Device Files (Downloads / Documents)
        if (state.discoveredDeviceFiles.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Fetched Device Files (${state.discoveredDeviceFiles.size})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Downloads & Documents ready for offline search & summary",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSlate,
                                )
                            }
                            OutlinedButton(
                                onClick = onIndexAllDiscovered,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("Index All", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        state.discoveredDeviceFiles.take(12).forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StudioSnow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onFetchBrowserEntry(entry) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Filled.Description, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = InkObsidian,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${(entry.sizeBytes / 1024L).coerceAtLeast(1)} KB • ${entry.mimeType}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkMuted,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onFetchBrowserEntry(entry) },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("Fetch", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Interactive Device Folder Browser (when a connected folder is open)
        if (state.browsingFolderUri != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(onClick = onBrowserUp, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up folder", tint = ClipperIndigo)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.browsingFolderName.ifBlank { "Device Folder" },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${state.browserEntries.size} item(s) • Tap folder to open or Fetch to index",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSlate,
                                )
                            }
                            OutlinedButton(
                                onClick = onIndexCurrentFolder,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("Index Docs", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        if (state.browserEntries.isEmpty()) {
                            Text(
                                text = "This folder is empty.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkMuted,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        } else {
                            state.browserEntries.take(25).forEach { entry ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = StudioSnow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onFetchBrowserEntry(entry) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                                            contentDescription = null,
                                            tint = if (entry.isDirectory) ClipperAmber else ClipperIndigo,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.name,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = InkObsidian,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = if (entry.isDirectory) "Folder • Tap to open" else "${(entry.sizeBytes / 1024L).coerceAtLeast(1)} KB • ${entry.mimeType}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = InkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (!entry.isDirectory) {
                                            OutlinedButton(
                                                onClick = { onFetchBrowserEntry(entry) },
                                                shape = RoundedCornerShape(8.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            ) {
                                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Fetch", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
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
    onOllamaStatusChanged: (OllamaServerStatus) -> Unit,
    onDownloadGguf: () -> Unit,
    onOpenClawGoalChange: (String) -> Unit,
    onRunOpenClaw: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cfg = state.llmConfig
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("assistant_local_ai_lazy_column"),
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
                            "Local AI Engines (llama.cpp • vLLM • Ollama)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    Text(
                        "Deterministic offline tools handle search, math, summarization, and note organization with zero hallucinations. Connect local Ollama, llama.cpp (GGUF), or vLLM serving endpoints below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    LocalLlmBackend.entries.forEach { backend ->
                        FilterChip(
                            selected = cfg.backend == backend,
                            onClick = { onSelectBackend(backend) },
                            label = { Text(backend.label) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("assistant_backend_${backend.name.lowercase()}"),
                        )
                    }

                    if (cfg.backend == LocalLlmBackend.LLAMA_CPP_LOCAL || cfg.backend == LocalLlmBackend.VLLM_LOCAL) {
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
                            Text("Test ${cfg.backend.label.substringBefore(' ')} Connection")
                        }
                    }

                    // llama.cpp Quantized GGUF Weight Pack Downloader
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioSnow,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "llama.cpp Quantized GGUF Pack (Qwen2.5-0.5B Q4_K_M)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = if (state.ggufInstalled) {
                                    "Installed locally on-device (~397 MB GGUF ready for llama.cpp serving)."
                                } else {
                                    "Download official open-source Qwen2.5-0.5B-Instruct Q4_K_M GGUF weights locally."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                            if (state.ggufDownloading) {
                                LinearProgressIndicator(
                                    progress = { state.ggufDownloadProgress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = ClipperIndigo,
                                )
                            }
                            OutlinedButton(
                                onClick = onDownloadGguf,
                                enabled = !state.ggufDownloading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("assistant_download_gguf_button"),
                            ) {
                                Text(if (state.ggufInstalled) "Re-Download GGUF Weights" else "Download Qwen2.5 GGUF (llama.cpp)")
                            }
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

        // OpenClaw Autonomous Multi-Step Local Task Agent Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = ClipperIndigo)
                        Text(
                            text = "OpenClaw Autonomous Local Agent",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                    }
                    Text(
                        text = "Plans and runs multi-step cross-tool tasks (local file search -> TF-IDF synthesis -> organized note commit) 100% offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                    OutlinedTextField(
                        value = state.openClawGoalInput,
                        onValueChange = onOpenClawGoalChange,
                        label = { Text("Autonomous goal (e.g. Audit project invoices & save brief)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_openclaw_goal_input"),
                    )
                    Button(
                        onClick = onRunOpenClaw,
                        enabled = !state.isBusy && state.openClawGoalInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_openclaw_run_button"),
                    ) {
                        Text("Run OpenClaw Multi-Step Task")
                    }
                    if (state.openClawSteps.isNotEmpty()) {
                        state.openClawSteps.forEach { step ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (step.completed) Color(0xFFECFDF5) else StudioSnow,
                                border = BorderStroke(0.75.dp, StudioBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${if (step.completed) "✓" else "…"} Step ${step.index} [${step.toolName}]: ${step.title}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = InkObsidian,
                                    )
                                    if (step.output.isNotBlank()) {
                                        Text(
                                            text = step.output,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = InkSlate,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full Local Ollama Server Control & Model Downloader Card
        item {
            LocalOllamaManagerCard(
                endpoint = cfg.endpointUrl.ifBlank { "http://127.0.0.1:11434" },
                selectedModel = cfg.selectedModel,
                onEndpointChange = onEndpointChange,
                onModelSelected = onSelectModel,
                onServerStatusChanged = onOllamaStatusChanged,
                testTagPrefix = "assistant_ollama",
            )
        }
    }
}

