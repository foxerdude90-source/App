package com.example.ui.features.gallerymemory

import android.content.Intent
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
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
import com.example.core.storage.DevicePermissionsHelper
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
    val context = LocalContext.current

    val photoPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPhotoPermissionResult(autoScanIfGranted = true)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.scanPickedImages(uris)
    }

    val quickSingleOcrPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.scanSinglePhotoAndInspect(uri)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) viewModel.scanGalleryFolder(treeUri)
    }

    val albumFilterOptions = remember(state.discoveredAlbums, state.indexedMemories) {
        val fromGallery = state.discoveredAlbums.map { it.albumName }
        val fromIndex = state.indexedMemories.map { it.folderName }
        listOf("All") + (fromGallery + fromIndex).distinct().filter { it.isNotBlank() }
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
            // Automatic Gallery & Photos Runtime Permission Card
            item {
                val hasAutoAccess = state.hasPhotoPermission
                val hasVerified = hasAutoAccess || state.connectedFolders.isNotEmpty()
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
                                    text = "Photos & Gallery Auto-Access",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                            }
                            Surface(
                                color = if (hasVerified) ClipperEmeraldSoft else ClipperAmberSoft,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = when {
                                        hasAutoAccess -> "AUTO (${state.deviceGalleryPhotos.size})"
                                        state.connectedFolders.isNotEmpty() -> "FOLDERS (${state.connectedFolders.size})"
                                        else -> "ALLOW PHOTOS"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (hasVerified) ClipperEmerald else ClipperAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        Text(
                            text = if (hasAutoAccess) {
                                "Gallery Photos permission granted! Auto-detected ${state.deviceGalleryPhotos.size} photo(s) across ${state.discoveredAlbums.size} album(s). Tap Scan Screenshots or Scan All Gallery to extract searchable text offline."
                            } else {
                                "Allow Photos permission so Clipper automatically fetches your Screenshots, Camera, and Gallery albums for on-device ML Kit OCR — no manual folder picking needed."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    if (!hasAutoAccess) {
                                        photoPermissionLauncher.launch(DevicePermissionsHelper.requiredPhotoPermissions())
                                    } else {
                                        viewModel.autoScanScreenshots()
                                    }
                                },
                                enabled = !state.isScanning,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (hasAutoAccess) ClipperEmerald else ClipperIndigo,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gallery_verify_access_button"),
                            ) {
                                Icon(
                                    imageVector = if (hasAutoAccess) Icons.Filled.AutoAwesome else Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (hasAutoAccess) "Auto-Scan Screenshots" else "Allow Photos & Auto-Scan",
                                    maxLines = 1,
                                )
                            }
                            if (hasAutoAccess) {
                                OutlinedButton(
                                    onClick = { viewModel.autoScanDeviceGallery(albumName = null, maxToScan = 150) },
                                    enabled = !state.isScanning,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("gallery_rescan_verified_button"),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Scan All", maxLines = 1)
                                }
                            }
                        }

                        // Auto-fetched Gallery Albums Row (Tap any album to OCR scan that album directly)
                        if (state.discoveredAlbums.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                state.discoveredAlbums.take(10).forEach { album ->
                                    FilterChip(
                                        selected = state.selectedAlbumFilter.equals(album.albumName, ignoreCase = true),
                                        onClick = {
                                            viewModel.selectAlbumFilter(album.albumName)
                                            viewModel.autoScanDeviceGallery(albumName = album.albumName, maxToScan = 100)
                                        },
                                        label = { Text("${album.albumName} (${album.photoCount})", maxLines = 1) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // OCR Engine Tools Card (Quick 1-Photo OCR, Pick Multiple, Folder Fallback, Export Digest)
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
                                    text = "Searchable Visual Memory & OCR",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "On-device ML Kit OCR • ${state.indexedMemories.size} images indexed offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                            if (state.indexedMemories.isNotEmpty()) {
                                IconButton(
                                    onClick = viewModel::exportOcrDigest,
                                    modifier = Modifier.testTag("gallery_export_ocr_button"),
                                ) {
                                    Icon(Icons.Filled.Download, contentDescription = "Export OCR digest", tint = ClipperIndigo)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    quickSingleOcrPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gallery_quick_ocr_button"),
                            ) {
                                Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Quick OCR", maxLines = 1)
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
                                Text("Pick Batch", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { folderPicker.launch(null) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.testTag("gallery_memory_scan_folder_button"),
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = "Scan custom folder", modifier = Modifier.size(18.dp))
                            }
                        }

                        if (state.isScanning) {
                            val progress = if (state.scanTotal > 0) state.scanCurrent.toFloat() / state.scanTotal.toFloat() else 0f
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (state.scanTotal > 0) {
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = state.scanStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ClipperIndigo,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    TextButton(
                                        onClick = viewModel::stopCurrentScan,
                                        modifier = Modifier.testTag("gallery_stop_scan_button"),
                                    ) {
                                        Icon(Icons.Filled.Stop, contentDescription = null, tint = ClipperRose, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Stop", color = ClipperRose)
                                    }
                                }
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
                    placeholder = { Text("Search any word, OTP, price, address, or phone in your photos...") },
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

            // Album Filter Row (when multiple albums exist)
            if (albumFilterOptions.size > 2) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        albumFilterOptions.forEach { album ->
                            FilterChip(
                                selected = state.selectedAlbumFilter == album,
                                onClick = { viewModel.selectAlbumFilter(album) },
                                label = { Text(album) },
                            )
                        }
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
                                text = "Tap Allow Photos & Auto-Scan above to fetch your Screenshots & Gallery automatically with on-device ML Kit OCR, or use Quick OCR to extract text, OTPs, receipts, phone numbers, and links from any single photo.",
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
            onShareText = { text ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, mem.displayName)
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share Extracted OCR Text"))
            },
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
                    text = "${mem.folderName} • ${mem.collections.joinToString(" · ") { it.label }}",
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
                        mem.entities.phones.firstOrNull()?.let { add("Phone: $it") }
                        mem.entities.emails.firstOrNull()?.let { add("Email: $it") }
                    }.take(3)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoryDetailDialog(
    memory: IndexedImageMemory,
    onDismiss: () -> Unit,
    onCopyText: (String) -> Unit,
    onShareText: (String) -> Unit,
) {
    val copyableEntities = remember(memory) {
        buildList {
            memory.entities.codes.forEach { add("Code" to it) }
            memory.entities.amounts.forEach { add("Amount" to it) }
            memory.entities.dates.forEach { add("Date" to it) }
            memory.entities.phones.forEach { add("Phone" to it) }
            memory.entities.emails.forEach { add("Email" to it) }
            memory.entities.urls.forEach { add("Link" to it) }
            memory.entities.addresses.forEach { add("Address" to it) }
        }
    }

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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                    text = "${memory.folderName} • ${memory.collections.joinToString(", ") { it.label }}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = ClipperIndigo,
                )
                if (copyableEntities.isNotEmpty()) {
                    Text(
                        text = "Detected Entities (Tap to Copy)",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkSlate,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        copyableEntities.take(12).forEach { (kind, value) ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ClipperEmeraldSoft,
                                border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
                                modifier = Modifier.clickable { onCopyText(value) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy $kind", tint = ClipperEmerald, modifier = Modifier.size(12.dp))
                                    Text(
                                        text = "$kind: $value",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkObsidian,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = memory.extractedText.ifBlank { "(No text found in this image)" },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkObsidian,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onShareText(memory.extractedText) }) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share")
                }
                TextButton(onClick = { onCopyText(memory.extractedText) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy OCR")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
