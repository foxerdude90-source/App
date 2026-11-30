package com.example.ui.features.webfetch

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.WebAsset
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.media.MediaStoreSaver
import com.example.core.webfetch.DiscoveredWebAsset
import com.example.core.webfetch.OfflinePageSnapshot
import com.example.core.webfetch.WebAssetCategory
import com.example.core.webfetch.WebFetchMode
import com.example.ui.components.StudioCard
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperCyanSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperMagenta
import com.example.ui.theme.ClipperMagentaSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.ClipperRoseSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import java.util.Locale

@Composable
fun WebFetcherScreen(
    viewModel: WebFetcherViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    // Built-in Offline Rendered Page Viewer when user opens a saved snapshot
    val activeSnapshot = state.viewingSnapshot
    if (activeSnapshot != null) {
        OfflineSnapshotViewer(
            snapshot = activeSnapshot,
            onClose = viewModel::closeSnapshotViewer,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("web_fetcher_screen_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 3-Mode Selector: URL Content | Whole Page | Fetch Code
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WebFetchMode.entries.forEach { mode ->
                        val selected = state.mode == mode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .testTag("webfetch_mode_${mode.name.lowercase(Locale.US)}")
                                .clickable { viewModel.selectMode(mode) },
                            color = if (selected) ClipperCyan else StudioWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (selected) ClipperCyan else StudioBorder),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) StudioWhite else InkObsidian,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // URL Input Card
            item {
                StudioCard {
                    Text(
                        text = "Universal Web & Asset Fetcher",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = state.mode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::updateUrlInput,
                        label = { Text("Paste any URL (3D model page, manhwa/article, site, asset)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webfetch_url_input"),
                    )
                    Button(
                        onClick = viewModel::executeFetch,
                        enabled = !state.isFetching && !state.isDownloadingAssets,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan, contentColor = StudioWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("webfetch_execute_button"),
                    ) {
                        if (state.isFetching) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StudioWhite)
                            Spacer(Modifier.width(10.dp))
                            Text(state.progressStage.ifBlank { "Fetching..." })
                        } else {
                            Icon(
                                imageVector = when (state.mode) {
                                    WebFetchMode.URL_CONTENT -> Icons.Outlined.ViewInAr
                                    WebFetchMode.WHOLE_PAGE -> Icons.Outlined.WebAsset
                                    WebFetchMode.SOURCE_CODE -> Icons.Outlined.Code
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when (state.mode) {
                                    WebFetchMode.URL_CONTENT -> "Fetch URL Content & Assets"
                                    WebFetchMode.WHOLE_PAGE -> "Fetch & Save Whole Page Offline"
                                    WebFetchMode.SOURCE_CODE -> "Fetch Source Code (HTML/CSS/JS)"
                                }
                            )
                        }
                    }

                    if ((state.isFetching || state.isDownloadingAssets) && state.progressTotal > 0) {
                        LinearProgressIndicator(
                            progress = { (state.progressDone.toFloat() / state.progressTotal).coerceIn(0f, 1f) },
                            color = ClipperCyan,
                            trackColor = StudioSnow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        )
                    }
                }
            }

            state.statusBanner?.let { banner ->
                item {
                    Surface(
                        color = ClipperEmeraldSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(18.dp))
                            Text(banner, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                        }
                    }
                }
            }

            state.errorMessage?.let { err ->
                item {
                    Surface(
                        color = ClipperRoseSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ClipperRose.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose, modifier = Modifier.size(18.dp))
                            Text(err, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                        }
                    }
                }
            }

            when (state.mode) {
                WebFetchMode.URL_CONTENT -> {
                    if (state.assets.isNotEmpty()) {
                        item {
                            StudioCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = state.pageTitle.ifBlank { "Detected Assets" },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = InkObsidian,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${state.assets.size} total • ${state.selectedAssetCount} selected",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = InkSlate,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            onClick = { viewModel.selectAllVisibleAssets(true) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        ) { Text("All", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { viewModel.selectAllVisibleAssets(false) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        ) { Text("None", style = MaterialTheme.typography.labelSmall) }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    WebAssetCategory.entries.forEach { cat ->
                                        val count = if (cat == WebAssetCategory.ALL) state.assets.size else state.assets.count { it.category == cat }
                                        if (count > 0 || cat == WebAssetCategory.ALL) {
                                            FilterChip(
                                                selected = state.selectedCategory == cat,
                                                onClick = { viewModel.selectCategory(cat) },
                                                label = { Text("${cat.label} ($count)") },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = ClipperCyanSoft,
                                                    selectedLabelColor = ClipperCyan,
                                                ),
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = { viewModel.downloadSelectedAssets(asZip = false) },
                                        enabled = state.selectedAssetCount > 0 && !state.isDownloadingAssets,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("webfetch_save_folder_button"),
                                    ) {
                                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Save Folder (${state.selectedAssetCount})", maxLines = 1)
                                    }
                                    Button(
                                        onClick = { viewModel.downloadSelectedAssets(asZip = true) },
                                        enabled = state.selectedAssetCount > 0 && !state.isDownloadingAssets,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald, contentColor = StudioWhite),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("webfetch_export_zip_button"),
                                    ) {
                                        Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Export .ZIP", maxLines = 1)
                                    }
                                }
                            }
                        }

                        items(state.visibleAssets, key = { it.id }) { asset ->
                            AssetSelectionRow(
                                asset = asset,
                                onToggle = { viewModel.toggleAssetSelected(asset.id) },
                            )
                        }
                    }
                }

                WebFetchMode.WHOLE_PAGE -> {
                    item {
                        Text(
                            text = "Offline Rendered Page Vault (${state.offlineVault.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                    }
                    if (state.offlineVault.isEmpty()) {
                        item {
                            StudioCard {
                                Text(
                                    text = "No offline pages saved yet. Paste any URL above and tap \"Fetch & Save Whole Page Offline\" to download the full page + all images & styles for instant offline reading.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    } else {
                        items(state.offlineVault, key = { it.id }) { snap ->
                            OfflineSnapshotCard(
                                snapshot = snap,
                                onOpen = { viewModel.openSnapshotViewer(snap) },
                                onExportZip = { viewModel.exportSnapshotZip(snap) },
                                onDelete = { viewModel.deleteSnapshot(snap) },
                            )
                        }
                    }
                }

                WebFetchMode.SOURCE_CODE -> {
                    if (state.codeFiles.isNotEmpty()) {
                        item {
                            StudioCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    state.codeFiles.forEachIndexed { idx, file ->
                                        FilterChip(
                                            selected = state.activeCodeFileIndex == idx,
                                            onClick = { viewModel.selectCodeFile(idx) },
                                            label = { Text("${file.name} (${file.language})") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = ClipperIndigoSoft,
                                                selectedLabelColor = ClipperIndigo,
                                            ),
                                        )
                                    }
                                }

                                state.activeCodeFile?.let { activeFile ->
                                    OutlinedTextField(
                                        value = state.codeSearchQuery,
                                        onValueChange = viewModel::updateCodeSearch,
                                        label = { Text("Search inside ${activeFile.name} (${activeFile.lineCount} lines)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(activeFile.content))
                                                viewModel.showStatus("Copied ${activeFile.name} (${activeFile.content.length} chars).")
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Copy Code")
                                        }
                                        Button(
                                            onClick = viewModel::saveActiveCodeFileToDownloads,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Save File")
                                        }
                                    }

                                    val filteredLines = remember(activeFile.name, activeFile.content, state.codeSearchQuery) {
                                        val q = state.codeSearchQuery.trim()
                                        activeFile.content.lines()
                                            .mapIndexed { i, line -> (i + 1) to line }
                                            .let { all ->
                                                if (q.isBlank()) all.take(220)
                                                else all.filter { it.second.contains(q, ignoreCase = true) }.take(220)
                                            }
                                    }

                                    Surface(
                                        color = Color(0xFF10131C),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState())
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            filteredLines.forEach { (lineNum, lineText) ->
                                                Text(
                                                    text = "${String.format(Locale.US, "%4d", lineNum)} | $lineText",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                    color = Color(0xFFE0E8F9),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun AssetSelectionRow(
    asset: DiscoveredWebAsset,
    onToggle: () -> Unit,
) {
    val (bg, fg) = when (asset.category) {
        WebAssetCategory.MODEL_3D -> ClipperMagentaSoft to ClipperMagenta
        WebAssetCategory.VIDEO -> ClipperRoseSoft to ClipperRose
        WebAssetCategory.IMAGE -> ClipperCyanSoft to ClipperCyan
        WebAssetCategory.AUDIO -> ClipperEmeraldSoft to ClipperEmerald
        WebAssetCategory.ARCHIVE -> ClipperAmberSoft to ClipperAmber
        else -> ClipperIndigoSoft to ClipperIndigo
    }

    Surface(
        color = StudioWhite,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = asset.isSelected, onCheckedChange = { onToggle() })
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = asset.filename,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = asset.url,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = InkSlate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
                Text(
                    text = asset.extension.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                    color = fg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun OfflineSnapshotCard(
    snapshot: OfflinePageSnapshot,
    onOpen: () -> Unit,
    onExportZip: () -> Unit,
    onDelete: () -> Unit,
) {
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = snapshot.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = InkObsidian,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${snapshot.assetCount} local assets (${snapshot.imageFiles.size} images) • ${MediaStoreSaver.formatByteSize(snapshot.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = InkSlate,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete offline page", tint = ClipperRose)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onOpen,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan, contentColor = StudioWhite),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open Offline")
            }
            OutlinedButton(
                onClick = onExportZip,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export .ZIP")
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OfflineSnapshotViewer(
    snapshot: OfflinePageSnapshot,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onClose() }
    var imageStripMode by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow),
    ) {
        Surface(color = StudioWhite, shadowElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close viewer", tint = InkObsidian)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(snapshot.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = InkObsidian, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Offline Vault • ${snapshot.assetCount} local assets", style = MaterialTheme.typography.labelSmall, color = ClipperEmerald)
                }
                if (snapshot.imageFiles.isNotEmpty()) {
                    FilterChip(
                        selected = imageStripMode,
                        onClick = { imageStripMode = !imageStripMode },
                        label = { Text(if (imageStripMode) "Full Page" else "Strip (${snapshot.imageFiles.size})") },
                    )
                }
            }
        }
        HorizontalDivider(color = StudioBorder)

        if (imageStripMode && snapshot.imageFiles.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0C0E14)),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                itemsIndexed(snapshot.imageFiles, key = { _, f -> f.absolutePath }) { idx, imgFile ->
                    AsyncImage(
                        model = imgFile,
                        contentDescription = "Saved image ${idx + 1}",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = false
                        settings.allowFileAccess = true
                        settings.allowContentAccess = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                        loadUrl("file://${snapshot.indexHtmlFile.absolutePath}")
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
