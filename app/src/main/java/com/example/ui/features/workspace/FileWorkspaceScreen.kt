package com.example.ui.features.workspace

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.storage.formatByteSize
import com.example.core.workspace.BulkRenameCaseMode
import com.example.core.workspace.FileMetadataDetails
import com.example.core.workspace.WorkspaceCategory
import com.example.core.workspace.WorkspaceFileItem
import com.example.core.workspace.WorkspaceSortOrder
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import java.io.File

@Composable
fun FileWorkspaceScreen(
    viewModel: FileWorkspaceViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.connectFolder(uri)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("file_workspace_screen"),
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header & Folder Connector
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Filled.Workspaces, contentDescription = null, tint = ClipperIndigo)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Intelligent File Workspace",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = state.statusBanner ?: "Downloads, APKs, PDFs, Media, Archives & Duplicates",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                            IconButton(onClick = viewModel::refreshWorkspace) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Rescan workspace", tint = ClipperIndigo)
                            }
                        }

                        Button(
                            onClick = { folderPicker.launch(null) },
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("workspace_connect_folder_button"),
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Connect Folder (Downloads, Documents, APKs, Media)")
                        }

                        if (state.connectedFolders.isNotEmpty()) {
                            Text(
                                text = "Linked: ${state.connectedFolders.joinToString(", ") { it.second }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClipperEmerald,
                            )
                        }
                        if (state.isScanning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                    }
                }
            }

            // Advanced Search & Sort Row
            item {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::updateSearch,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search files") },
                    placeholder = { Text("Search filename, extension (.apk, .pdf, .zip), or folder...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("workspace_search_input"),
                )
            }

            // Category Filter Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WorkspaceCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = state.selectedCategory == cat,
                            onClick = { viewModel.selectCategory(cat) },
                            label = { Text(cat.label) },
                            modifier = Modifier.testTag("workspace_cat_${cat.name.lowercase()}"),
                        )
                    }
                }
            }

            // Sort Chips
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkspaceSortOrder.entries.forEach { sort ->
                        FilterChip(
                            selected = state.sortOrder == sort,
                            onClick = { viewModel.selectSortOrder(sort) },
                            label = { Text("Sort: ${sort.label}") },
                        )
                    }
                }
            }

            if (state.visibleFiles.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No matching files in this view. Tap Connect Folder above to link your Downloads, Documents, or Media directories for bulk renaming, duplicate detection, and deep metadata inspection.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(state.visibleFiles, key = { it.id }) { file ->
                    WorkspaceFileRow(
                        file = file,
                        selected = file.id in state.selectedFileIds,
                        onToggleSelect = { viewModel.toggleSelectFile(file.id) },
                        onInspect = { viewModel.inspectFile(file) },
                    )
                }
            }
        }

        // Bulk Rename Action Bar
        if (state.selectedFileIds.isNotEmpty()) {
            Surface(
                color = StudioWhite,
                border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${state.selectedFileIds.size} selected",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Button(
                        onClick = viewModel::openBulkRenameDialog,
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                        modifier = Modifier.testTag("workspace_bulk_rename_button"),
                    ) {
                        Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bulk Rename")
                    }
                }
            }
        }
    }

    if (state.showBulkRenameDialog) {
        BulkRenameDialog(
            state = state,
            onUpdateRule = viewModel::updateBulkRule,
            onConfirm = viewModel::applyBulkRename,
            onDismiss = viewModel::closeBulkRenameDialog,
        )
    }

    state.inspectedMetadata?.let { details ->
        MetadataInspectorDialog(
            details = details,
            onDismiss = viewModel::closeInspector,
        )
    }
}

@Composable
private fun WorkspaceFileRow(
    file: WorkspaceFileItem,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onInspect: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, if (file.isDuplicate) ClipperAmber.copy(alpha = 0.5f) else StudioBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${file.category.label} · ${file.folderName} · ${formatByteSize(file.sizeBytes)}${if (file.isDuplicate) " · DUPLICATE" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (file.isDuplicate) ClipperAmber else InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onInspect) {
                Icon(Icons.Filled.Info, contentDescription = "Inspect metadata", tint = ClipperIndigo)
            }
        }
    }
}

@Composable
private fun BulkRenameDialog(
    state: FileWorkspaceUiState,
    onUpdateRule: ((com.example.core.workspace.BulkRenameRule) -> com.example.core.workspace.BulkRenameRule) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val rule = state.bulkRule
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bulk Rename (${state.selectedFileIds.size} files)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rule.prefix,
                        onValueChange = { v -> onUpdateRule { it.copy(prefix = v) } },
                        label = { Text("Prefix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = rule.suffix,
                        onValueChange = { v -> onUpdateRule { it.copy(suffix = v) } },
                        label = { Text("Suffix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rule.findText,
                        onValueChange = { v -> onUpdateRule { it.copy(findText = v) } },
                        label = { Text("Find") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = rule.replaceText,
                        onValueChange = { v -> onUpdateRule { it.copy(replaceText = v) } },
                        label = { Text("Replace") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Sequential numbers (_001, _002…)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = rule.addSequentialNumbers,
                        onCheckedChange = { c -> onUpdateRule { it.copy(addSequentialNumbers = c) } },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BulkRenameCaseMode.entries.forEach { mode ->
                        FilterChip(
                            selected = rule.caseMode == mode,
                            onClick = { onUpdateRule { it.copy(caseMode = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }
                Text("Live Preview:", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                state.bulkPreviews.take(4).forEach { p ->
                    Text(
                        text = "${p.originalName} → ${p.newName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (p.changed) ClipperIndigo else InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Apply Rename", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun MetadataInspectorDialog(
    details: FileMetadataDetails,
    onDismiss: () -> Unit,
) {
    val f = details.file
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (f.category == WorkspaceCategory.PHOTOS) {
                    AsyncImage(
                        model = if (f.isSafUri) Uri.parse(f.pathOrUri) else File(f.pathOrUri),
                        contentDescription = f.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF1F5F9)),
                    )
                }
                Text("Category: ${f.category.label}  •  Size: ${formatByteSize(f.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                Text("Folder: ${f.folderName}  •  MIME: ${f.mimeType}", style = MaterialTheme.typography.bodySmall)
                Text("SHA-256: ${details.sha256.take(32)}…", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                details.pdfPageCount?.let { pages ->
                    Text("PDF Pages: $pages", style = MaterialTheme.typography.bodySmall, color = ClipperIndigo)
                }
                details.apkPackageInfo?.let { apk ->
                    Text("APK Package: $apk", style = MaterialTheme.typography.bodySmall, color = ClipperEmerald)
                }
                if (details.archiveTotalEntries > 0) {
                    Text(
                        text = "Archive contains ${details.archiveTotalEntries} entries:\n${details.archiveEntries.joinToString("\n")}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                details.textPreview?.let { snippet ->
                    Surface(shape = RoundedCornerShape(8.dp), color = StudioSnow, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = snippet.take(400),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
