package com.example.ui.features.storage

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VerifiedUser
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.storage.DevicePermissionsHelper
import com.example.core.storage.ScannedFileEntry
import com.example.core.storage.StorageCategory
import com.example.core.storage.StorageTrendSnapshot
import com.example.core.storage.formatByteSize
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
fun StorageForensicsScreen(
    viewModel: StorageForensicsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionsResult()
    }

    val allFilesSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onPermissionsResult()
    }

    val mediaDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        viewModel.onMediaStoreDeleteCompleted(res.resultCode == Activity.RESULT_OK)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.addFolderToInvestigate(uri)
    }

    // Automatically launch native Android 11+ MediaStore delete confirmation when needed
    LaunchedEffect(state.pendingMediaStoreDeleteUris) {
        val pending = state.pendingMediaStoreDeleteUris
        if (pending.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, pending)
                mediaDeleteLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
            }.onFailure {
                viewModel.onMediaStoreDeleteCompleted(false)
            }
        }
    }

    val vol = state.report.volume

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("storage_forensics_screen"),
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Storage & Media Runtime Permission Verification Card
            item {
                val hasAutoAccess = state.hasAllFilesAccess || state.hasMediaPermission
                val hasAnyAccess = hasAutoAccess || state.connectedFolders.isNotEmpty()
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioWhite,
                    border = BorderStroke(
                        1.dp,
                        if (hasAnyAccess) ClipperEmerald.copy(alpha = 0.5f) else ClipperAmber.copy(alpha = 0.55f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("storage_verification_card"),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    tint = if (hasAnyAccess) ClipperEmerald else ClipperAmber,
                                )
                                Text(
                                    text = "Device Storage & Media Permissions",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                            }
                            Surface(
                                color = if (hasAnyAccess) ClipperEmeraldSoft else ClipperAmberSoft,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = when {
                                        state.hasAllFilesAccess -> "ALL FILES"
                                        state.hasMediaPermission -> "MEDIA AUTO"
                                        state.connectedFolders.isNotEmpty() -> "FOLDERS (${state.connectedFolders.size})"
                                        else -> "ALLOW ACCESS"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (hasAnyAccess) ClipperEmerald else ClipperAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        Text(
                            text = when {
                                state.hasAllFilesAccess ->
                                    "Full device storage access active. Automatically scanning Photos, Videos, Audio, Downloads, Documents, APKs, exact SHA-256 duplicates, and similar photos."
                                state.hasMediaPermission ->
                                    "Automatic MediaStore scan active (${state.report.mediaStoreFileCount} media files fetched). Grant All Files Access for full Downloads, APKs & hidden-file forensics."
                                else ->
                                    "Allow Photos, Videos & Audio permission so Clipper automatically scans your whole device for duplicates, similar photos, large files, and APKs without picking folders manually."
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
                                    if (!state.hasMediaPermission) {
                                        mediaPermissionLauncher.launch(DevicePermissionsHelper.requiredAllMediaPermissions())
                                    } else if (DevicePermissionsHelper.supportsAllFilesAccessSettings() && !state.hasAllFilesAccess) {
                                        allFilesSettingsLauncher.launch(DevicePermissionsHelper.createAllFilesAccessIntent(context))
                                    } else {
                                        viewModel.runFullScan()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (hasAutoAccess) ClipperEmerald else ClipperIndigo,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("storage_verify_access_button"),
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        !state.hasMediaPermission -> "Allow Media & Auto-Scan"
                                        DevicePermissionsHelper.supportsAllFilesAccessSettings() && !state.hasAllFilesAccess -> "Enable All Files Access"
                                        else -> "Re-Scan Device Storage"
                                    },
                                    maxLines = 1,
                                )
                            }
                            if (DevicePermissionsHelper.supportsAllFilesAccessSettings() && !state.hasAllFilesAccess && !state.hasMediaPermission) {
                                OutlinedButton(
                                    onClick = {
                                        allFilesSettingsLauncher.launch(DevicePermissionsHelper.createAllFilesAccessIntent(context))
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("storage_all_files_button"),
                                ) {
                                    Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("All Files", maxLines = 1)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { viewModel.refreshPersistedPermissions(triggerScan = true) },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh scan", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Refresh", maxLines = 1)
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
                                        onClick = { viewModel.runFullScan() },
                                        label = { Text(name, maxLines = 1) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Revoke $name",
                                                modifier = Modifier
                                                    .size(15.dp)
                                                    .clickable { viewModel.disconnectFolder(uri) },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Volume Overview & Action Controls
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Storage, contentDescription = null, tint = ClipperIndigo)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Internal Storage Forensics",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "${formatByteSize(vol.usedBytes)} used of ${formatByteSize(vol.totalBytes)} (${formatByteSize(vol.availableBytes)} free)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                            IconButton(onClick = viewModel::runFullScan) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Rescan storage", tint = ClipperIndigo)
                            }
                        }

                        LinearProgressIndicator(
                            progress = { vol.usedFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp),
                            color = if (vol.usedFraction > 0.85f) ClipperRose else ClipperIndigo,
                            trackColor = ClipperIndigoSoft,
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { folderPicker.launch(null) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("storage_add_folder_button"),
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Folder", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = viewModel::purgeAppCache,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("storage_purge_cache_button"),
                            ) {
                                Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cache (${formatByteSize(vol.appCacheBytes)})", maxLines = 1)
                            }
                        }

                        if (state.isScanning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                        }
                        state.statusBanner?.let { banner ->
                            Text(banner, style = MaterialTheme.typography.labelSmall, color = ClipperIndigo)
                        }
                    }
                }
            }

            // Investigation Mode Tabs
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StorageTab.entries.forEach { tab ->
                        val countSuffix = when (tab) {
                            StorageTab.DUPLICATES -> {
                                val total = state.report.duplicateGroups.size + state.report.similarPhotoGroups.size
                                if (total > 0) " ($total)" else ""
                            }
                            StorageTab.LARGE -> if (state.report.largeFiles.isNotEmpty()) " (${state.report.largeFiles.size})" else ""
                            StorageTab.APKS_JUNK -> if (state.report.apkAndJunkFiles.isNotEmpty()) " (${state.report.apkAndJunkFiles.size})" else ""
                            StorageTab.UNUSED -> if (state.report.oldUnusedFiles.isNotEmpty()) " (${state.report.oldUnusedFiles.size})" else ""
                            StorageTab.OVERVIEW -> ""
                        }
                        FilterChip(
                            selected = state.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            label = { Text("${tab.label}$countSuffix") },
                            modifier = Modifier.testTag("storage_tab_${tab.name.lowercase()}"),
                        )
                    }
                }
            }

            when (state.activeTab) {
                StorageTab.OVERVIEW -> {
                    item {
                        StorageTrendCard(snapshots = state.trendSnapshots)
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = StudioWhite,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Scanned Storage Breakdown (${formatByteSize(state.report.scannedTotalBytes)})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                val maxCat = state.report.categoryTotals.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                                StorageCategory.entries.forEach { cat ->
                                    val bytes = state.report.categoryTotals[cat] ?: 0L
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(cat.label, style = MaterialTheme.typography.labelMedium, color = InkObsidian)
                                            Text(formatByteSize(bytes), style = MaterialTheme.typography.labelMedium, color = InkSlate)
                                        }
                                        LinearProgressIndicator(
                                            progress = { (bytes.toFloat() / maxCat.toFloat()).coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp),
                                            color = ClipperIndigo,
                                            trackColor = StudioSnow,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                StorageTab.DUPLICATES -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = state.duplicateSubMode == DuplicateSubMode.EXACT,
                                onClick = { viewModel.selectDuplicateSubMode(DuplicateSubMode.EXACT) },
                                label = { Text("Exact SHA-256 (${state.report.duplicateGroups.size})") },
                                modifier = Modifier.testTag("storage_dup_mode_exact"),
                            )
                            FilterChip(
                                selected = state.duplicateSubMode == DuplicateSubMode.SIMILAR_PHOTOS,
                                onClick = { viewModel.selectDuplicateSubMode(DuplicateSubMode.SIMILAR_PHOTOS) },
                                label = { Text("Similar Photos (${state.report.similarPhotoGroups.size})") },
                                modifier = Modifier.testTag("storage_dup_mode_similar"),
                            )
                        }
                    }

                    val reclaimable = if (state.duplicateSubMode == DuplicateSubMode.EXACT) {
                        state.report.totalReclaimableDuplicateBytes
                    } else {
                        state.report.totalReclaimableSimilarBytes
                    }
                    val hasGroups = if (state.duplicateSubMode == DuplicateSubMode.EXACT) {
                        state.report.duplicateGroups.isNotEmpty()
                    } else {
                        state.report.similarPhotoGroups.isNotEmpty()
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Reclaimable: ${formatByteSize(reclaimable)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ClipperAmber,
                            )
                            if (hasGroups) {
                                OutlinedButton(
                                    onClick = viewModel::selectAllExtraDuplicates,
                                    modifier = Modifier.testTag("storage_smart_select_dupes_button"),
                                ) {
                                    Text("Smart Select Extras")
                                }
                            }
                        }
                    }

                    if (state.duplicateSubMode == DuplicateSubMode.EXACT) {
                        if (state.report.duplicateGroups.isEmpty()) {
                            item {
                                EmptyStorageCard("No exact SHA-256 duplicates detected. Tap Allow Media & Auto-Scan above to inspect all device photos, videos, audio, and Downloads.")
                            }
                        } else {
                            state.report.duplicateGroups.forEach { group ->
                                item(key = "dup_${group.sha256}") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = StudioWhite,
                                        border = BorderStroke(1.dp, ClipperAmber.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "${group.files.size} Identical Copies • ${formatByteSize(group.sizeBytes)} each",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = InkObsidian,
                                            )
                                            Text(
                                                text = "SHA-256: ${group.sha256.take(20)}…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = InkMuted,
                                            )
                                            group.files.forEachIndexed { idx, file ->
                                                SelectableForensicFileRow(
                                                    entry = file,
                                                    selected = file.id in state.selectedIdsForCleanup,
                                                    badge = if (idx == 0) "Keep Best" else "Exact Copy",
                                                    showThumb = file.category == StorageCategory.IMAGE,
                                                    onToggle = { viewModel.toggleSelectForCleanup(file.id) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        if (state.report.similarPhotoGroups.isEmpty()) {
                            item {
                                EmptyStorageCard("No visually similar burst/re-saved photos found (64-bit perceptual dHash). Allow Media access above to scan your entire camera roll & screenshots.")
                            }
                        } else {
                            state.report.similarPhotoGroups.forEach { group ->
                                item(key = group.id) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = StudioWhite,
                                        border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.4f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "${group.files.size} Similar Photos • ~${group.similarityPercent}% visual match",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = InkObsidian,
                                            )
                                            group.files.forEachIndexed { idx, file ->
                                                val resLabel = if (file.widthPx > 0 && file.heightPx > 0) {
                                                    "${file.widthPx}×${file.heightPx}"
                                                } else null
                                                val badgeText = listOfNotNull(
                                                    if (idx == 0) "Keep Best" else "Similar",
                                                    resLabel,
                                                ).joinToString(" • ")
                                                SelectableForensicFileRow(
                                                    entry = file,
                                                    selected = file.id in state.selectedIdsForCleanup,
                                                    badge = badgeText,
                                                    showThumb = true,
                                                    onToggle = { viewModel.toggleSelectForCleanup(file.id) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                StorageTab.LARGE -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 5, 25, 50).forEach { mb ->
                                FilterChip(
                                    selected = state.largeThresholdMb == mb,
                                    onClick = { viewModel.setLargeThresholdMb(mb) },
                                    label = { Text(">= $mb MB") },
                                )
                            }
                        }
                    }
                    if (state.report.largeFiles.isEmpty()) {
                        item {
                            EmptyStorageCard("No files >= ${state.largeThresholdMb} MB found. Allow Media or All Files access above to inspect Videos & Downloads.")
                        }
                    } else {
                        items(state.report.largeFiles, key = { it.id }) { file ->
                            SelectableForensicFileRow(
                                entry = file,
                                selected = file.id in state.selectedIdsForCleanup,
                                showThumb = file.category == StorageCategory.IMAGE,
                                onToggle = { viewModel.toggleSelectForCleanup(file.id) },
                            )
                        }
                    }
                }

                StorageTab.APKS_JUNK -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val totalJunk = state.report.apkAndJunkFiles.sumOf { it.sizeBytes }
                            Text(
                                text = "APKs, Temp & Empty Files: ${formatByteSize(totalJunk)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ClipperIndigo,
                            )
                            if (state.report.apkAndJunkFiles.isNotEmpty()) {
                                OutlinedButton(onClick = viewModel::selectAllApksAndJunk) {
                                    Text("Select All")
                                }
                            }
                        }
                    }
                    if (state.report.apkAndJunkFiles.isEmpty()) {
                        item {
                            EmptyStorageCard("No leftover APK installers, temp logs, or 0-byte empty files found.")
                        }
                    } else {
                        items(state.report.apkAndJunkFiles, key = { it.id }) { file ->
                            SelectableForensicFileRow(
                                entry = file,
                                selected = file.id in state.selectedIdsForCleanup,
                                badge = if (file.sizeBytes == 0L) "Empty 0 B" else file.category.label,
                                onToggle = { viewModel.toggleSelectForCleanup(file.id) },
                            )
                        }
                    }
                }

                StorageTab.UNUSED -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(30, 90, 180).forEach { days ->
                                FilterChip(
                                    selected = state.unusedDaysThreshold == days,
                                    onClick = { viewModel.setUnusedDaysThreshold(days) },
                                    label = { Text("> $days days old") },
                                )
                            }
                        }
                    }
                    if (state.report.oldUnusedFiles.isEmpty()) {
                        item {
                            EmptyStorageCard("No files older than ${state.unusedDaysThreshold} days found in scanned locations.")
                        }
                    } else {
                        items(state.report.oldUnusedFiles, key = { it.id }) { file ->
                            SelectableForensicFileRow(
                                entry = file,
                                selected = file.id in state.selectedIdsForCleanup,
                                showThumb = file.category == StorageCategory.IMAGE,
                                onToggle = { viewModel.toggleSelectForCleanup(file.id) },
                            )
                        }
                    }
                }
            }
        }

        // Safe Cleanup Action Bar (Appears when files are checked)
        if (state.selectedIdsForCleanup.isNotEmpty()) {
            Surface(
                color = StudioWhite,
                border = BorderStroke(1.dp, ClipperRose.copy(alpha = 0.4f)),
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
                        text = "${state.selectedIdsForCleanup.size} file(s) selected",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Button(
                        onClick = { viewModel.requestCleanupConfirmation(true) },
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperRose),
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Safe Cleanup")
                    }
                }
            }
        }
    }

    if (state.showConfirmDeleteDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.requestCleanupConfirmation(false) },
            title = { Text("Confirm Safe Cleanup") },
            text = {
                Text("Permanently delete ${state.selectedIdsForCleanup.size} selected file(s)? Protected Clipper databases and Vault records are never touched.")
            },
            confirmButton = {
                TextButton(onClick = viewModel::executeConfirmedCleanup) {
                    Text("Delete Permanently", color = ClipperRose, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.requestCleanupConfirmation(false) }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StorageTrendCard(snapshots: List<StorageTrendSnapshot>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Storage Usage Trend (${snapshots.size} snapshot${if (snapshots.size == 1) "" else "s"})",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = InkObsidian,
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(StudioSnow, RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                if (snapshots.isEmpty()) return@Canvas
                val values = snapshots.map {
                    if (it.totalBytes > 0L) (it.usedBytes.toFloat() / it.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                }
                val minV = (values.minOrNull() ?: 0f) - 0.05f
                val maxV = (values.maxOrNull() ?: 1f) + 0.05f
                val span = (maxV - minV).coerceAtLeast(0.05f)
                val stepX = if (values.size > 1) size.width / (values.size - 1) else size.width

                val path = Path()
                values.forEachIndexed { idx, v ->
                    val x = if (values.size == 1) size.width / 2f else idx * stepX
                    val y = size.height - ((v - minV) / span) * size.height
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                if (values.size > 1) {
                    drawPath(path = path, color = ClipperIndigo, style = Stroke(width = 5f, cap = StrokeCap.Round))
                }
                values.forEachIndexed { idx, v ->
                    val x = if (values.size == 1) size.width / 2f else idx * stepX
                    val y = size.height - ((v - minV) / span) * size.height
                    drawCircle(color = ClipperIndigo, radius = 7f, center = Offset(x, y))
                }
            }
        }
    }
}

@Composable
private fun SelectableForensicFileRow(
    entry: ScannedFileEntry,
    selected: Boolean,
    badge: String? = null,
    showThumb: Boolean = false,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            if (showThumb && (entry.isMediaStoreUri || entry.isSafUri)) {
                AsyncImage(
                    model = Uri.parse(entry.pathOrUri),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFE2E8F0)),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entry.folderLabel} · ${entry.category.label}${if (entry.isHidden) " · Hidden" else ""}${if (badge != null) " · $badge" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = formatByteSize(entry.sizeBytes),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = ClipperIndigo,
            )
        }
    }
}

@Composable
private fun EmptyStorageCard(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = InkSlate,
            modifier = Modifier.padding(16.dp),
        )
    }
}
