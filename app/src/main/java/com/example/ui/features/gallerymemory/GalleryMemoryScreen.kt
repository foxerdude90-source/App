package com.example.ui.features.gallerymemory

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.gallerymemory.IndexedImageMemory
import com.example.core.gallerymemory.MemoryCollection
import com.example.core.gallerymemory.MemorySearchHit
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
fun GalleryMemoryScreen(
    viewModel: GalleryMemoryViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.scanPickedImages(uris)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) viewModel.scanGalleryFolder(treeUri)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("gallery_memory_screen"),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Gallery & Photos Access Verification Card
            item {
                val hasVerified = state.connectedFolders.isNotEmpty()
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioWhite,
                    border = BorderStroke(
                        1.dp,
                        if (hasVerified) ClipperEmerald.copy(alpha = 0.5f) else ClipperAmber.copy(alpha = 0.55f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gallery_verification_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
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
                                    tint = if (hasVerified) ClipperEmerald else ClipperAmber,
                                )
                                Text(
                                    text = "Photos & Gallery Access Verification",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                            }
                            Surface(
                                color = if (hasVerified) ClipperEmeraldSoft else ClipperAmberSoft,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = if (hasVerified) "VERIFIED (${state.connectedFolders.size})" else "VERIFY PHOTOS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (hasVerified) ClipperEmerald else ClipperAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        Text(
                            text = if (hasVerified) {
                                "Verified gallery folders persist across restarts. Tap Re-Scan All anytime to OCR-index new screenshots & photos offline."
                            } else {
                                "Grant folder access to DCIM, Pictures, or Screenshots to scan all photos automatically on-device, or use Pick Images below for single picks."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { folderPicker.launch(null) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (hasVerified) ClipperEmerald else ClipperIndigo,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gallery_verify_access_button"),
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (hasVerified) "Add Photo Folder" else "Verify Photo Folder",
                                    maxLines = 1,
                                )
                            }
                            if (hasVerified) {
                                OutlinedButton(
                                    onClick = viewModel::rescanAllVerifiedFolders,
                                    enabled = !state.isScanning,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("gallery_rescan_verified_button"),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Re-Scan", maxLines = 1)
                                }
                            }
                        }

                        if (state.connectedFolders.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                state.connectedFolders.forEach { (uri, name) ->
                                    FilterChip(
                                        selected = true,
                                        onClick = { viewModel.scanGalleryFolder(uri) },
                                        label = { Text(name, maxLines = 1) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Disconnect $name",
                                                modifier = Modifier
                                                    .size(15.dp)
                                                    .clickable { viewModel.disconnectGalleryFolder(uri) },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Header Card with Gallery Folder & Photo Picker OCR Triggers
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ClipperIndigoSoft,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.DocumentScanner, contentDescription = null, tint = ClipperIndigo)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Searchable Visual Memory",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "On-device ML Kit OCR • ${state.indexedMemories.size} images indexed offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { folderPicker.launch(null) },
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gallery_memory_scan_folder_button"),
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Folder", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gallery_memory_pick_photos_button"),
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Images", maxLines = 1)
                            }
                        }

                        if (state.isScanning) {
                            val progress = if (state.scanTotal > 0) state.scanCurrent.toFloat() / state.scanTotal.toFloat() else 0f
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (state.scanTotal > 0) {
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                                }
                                Text(state.scanStatus, style = MaterialTheme.typography.labelSmall, color = ClipperIndigo)
                            }
                        } else if (state.scanStatus.isNotBlank()) {
                            Text(state.scanStatus, style = MaterialTheme.typography.labelSmall, color = ClipperEmerald)
                        }
                    }
                }
            }

            // Full-Text Memory Search Field
            item {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search memory") },
                    placeholder = { Text("Search any word you remember (receipt, address, chat, price)...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gallery_memory_search_input"),
                )
            }

            // Auto-Organized Collections Filter Row
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MemoryCollection.entries.forEach { collection ->
                        val count = if (collection == MemoryCollection.ALL) {
                            state.indexedMemories.size
                        } else {
                            state.indexedMemories.count { collection in it.collections }
                        }
                        FilterChip(
                            selected = state.selectedCollection == collection,
                            onClick = { viewModel.selectCollection(collection) },
                            label = { Text("${collection.label} ($count)") },
                            modifier = Modifier.testTag("gallery_collection_${collection.name.lowercase()}"),
                        )
                    }
                }
            }

            if (state.searchResults.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (state.indexedMemories.isEmpty()) {
                                    "Your searchable visual memory is empty"
                                } else {
                                    "No images matched \"${state.searchQuery}\""
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "Tap Scan Folder to grant access to your Screenshots or DCIM folder (or Pick Images) — Clipper scans each image individually on-device using ML Kit OCR and classifies Receipts, Addresses, Products, Messages, and Dates automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                    }
                }
            } else {
                items(state.searchResults, key = { it.memory.id }) { hit ->
                    MemoryHitCard(
                        hit = hit,
                        onClick = { viewModel.inspectMemory(hit.memory) },
                        onDelete = { viewModel.deleteMemoryItem(hit.memory.id) },
                    )
                }
            }
        }
    }

    state.inspectedMemory?.let { mem ->
        MemoryDetailDialog(
            memory = mem,
            onDismiss = { viewModel.inspectMemory(null) },
            onCopyText = { text -> clipboard.setText(AnnotatedString(text)) },
        )
    }
}

@Composable
private fun MemoryHitCard(
    hit: MemorySearchHit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val mem = hit.memory
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AsyncImage(
                model = Uri.parse(mem.uriString),
                contentDescription = mem.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFE2E8F0)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = mem.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove from index", tint = ClipperRose, modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    text = mem.collections.joinToString(" · ") { it.label },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ClipperIndigo,
                )
                Text(
                    text = hit.matchedSnippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (mem.entities.totalCount > 0) {
                    val badges = buildList {
                        mem.entities.amounts.firstOrNull()?.let { add("Amount: $it") }
                        mem.entities.dates.firstOrNull()?.let { add("Date: $it") }
                        mem.entities.codes.firstOrNull()?.let { add("Code: $it") }
                    }
                    if (badges.isNotEmpty()) {
                        Text(
                            text = badges.joinToString("  •  "),
                            style = MaterialTheme.typography.labelSmall,
                            color = ClipperEmerald,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryDetailDialog(
    memory: IndexedImageMemory,
    onDismiss: () -> Unit,
    onCopyText: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = memory.displayName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AsyncImage(
                    model = Uri.parse(memory.uriString),
                    contentDescription = memory.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF1F5F9)),
                )
                Text(
                    text = "Collections: ${memory.collections.joinToString(", ") { it.label }}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = ClipperIndigo,
                )
                if (memory.entities.amounts.isNotEmpty()) {
                    Text("Amounts: ${memory.entities.amounts.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                }
                if (memory.entities.dates.isNotEmpty()) {
                    Text("Dates: ${memory.entities.dates.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                }
                if (memory.entities.addresses.isNotEmpty()) {
                    Text("Addresses: ${memory.entities.addresses.joinToString(" | ")}", style = MaterialTheme.typography.bodySmall)
                }
                if (memory.entities.urls.isNotEmpty()) {
                    Text("Links: ${memory.entities.urls.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = memory.extractedText.ifBlank { "(No text found in this image)" },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkObsidian,
                    maxLines = 10,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCopyText(memory.extractedText) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy OCR")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
