package com.example.ui.features.webfetch

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.ViewDay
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.example.core.comic.RenderReadinessStatus
import com.example.core.media.MediaStoreSaver
import com.example.core.webfetch.DiscoveredWebAsset
import com.example.core.webfetch.OfflinePageSnapshot
import com.example.core.webfetch.WebAssetCategory
import com.example.core.webfetch.WebFetchMode
import com.example.ui.components.AutoStepRunnerPanel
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
    onSendToDownloader: ((String) -> Unit)? = null,
    onOpenLocalAssistant: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    // Built-in Offline Rendered Page & Manhwa Scroll Viewer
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
            item {
                com.example.ui.components.ActiveAssistantRightHandCard(
                    pageSource = com.example.core.assistant.WorkflowEventSource.WEB_FETCHER,
                    contextUrl = state.urlInput.trim(),
                    contextSummaryInput = if (state.assets.isNotEmpty()) {
                        "Page: ${state.pageTitle}\nAssets found (${state.assets.size}): " +
                            state.assets.take(6).joinToString(", ") { it.filename }
                    } else "",
                    onSendUrlToDownloader = onSendToDownloader,
                    onOpenAssistantSetup = onOpenLocalAssistant,
                )
            }

            // 5-Mode Selector (2x2 clean grid + full-width Auto-Step Automation mode)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebFetchMode.entries.chunked(2).forEach { rowModes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowModes.forEach { mode ->
                                val selected = state.mode == mode
                                val accent = when (mode) {
                                    WebFetchMode.MANHWA_SCROLL -> ClipperMagenta
                                    WebFetchMode.AUTO_STEP -> ClipperIndigo
                                    else -> ClipperCyan
                                }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .testTag("webfetch_mode_${mode.name.lowercase(Locale.US)}")
                                        .clickable { viewModel.selectMode(mode) },
                                    color = if (selected) accent else StudioWhite,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, if (selected) accent else StudioBorder),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                    ) {
                                        Icon(
                                            imageVector = when (mode) {
                                                WebFetchMode.URL_CONTENT -> Icons.Outlined.ViewInAr
                                                WebFetchMode.MANHWA_SCROLL -> Icons.Outlined.AutoStories
                                                WebFetchMode.WHOLE_PAGE -> Icons.Outlined.WebAsset
                                                WebFetchMode.SOURCE_CODE -> Icons.Outlined.Code
                                                WebFetchMode.AUTO_STEP -> Icons.Outlined.AutoAwesome
                                            },
                                            contentDescription = null,
                                            tint = if (selected) StudioWhite else accent,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (mode == WebFetchMode.AUTO_STEP) "Auto-Step Wall Automation (Free)" else mode.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (selected) StudioWhite else InkObsidian,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // URL Input + Render Detector Card
            item {
                val activeAccent = when (state.mode) {
                    WebFetchMode.MANHWA_SCROLL -> ClipperMagenta
                    WebFetchMode.AUTO_STEP -> ClipperIndigo
                    else -> ClipperCyan
                }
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
                        label = {
                            Text(
                                when (state.mode) {
                                    WebFetchMode.MANHWA_SCROLL -> "Paste manhwa / webtoon chapter URL"
                                    WebFetchMode.WHOLE_PAGE -> "Paste webpage URL to save completely offline"
                                    WebFetchMode.SOURCE_CODE -> "Paste URL to inspect HTML / CSS / JS"
                                    WebFetchMode.AUTO_STEP -> "Paste ad-walled, countdown, or multi-step URL"
                                    WebFetchMode.URL_CONTENT -> "Paste any URL (3D model, manhwa, media, archive)"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webfetch_url_input"),
                    )

                    if (state.mode == WebFetchMode.MANHWA_SCROLL || state.mode == WebFetchMode.WHOLE_PAGE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Page Render Readiness Detector",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Scrolls & waits until JS and lazy images fully render before saving (prevents blank white pages)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                            Switch(
                                checked = state.waitForRenderDetector,
                                onCheckedChange = viewModel::setWaitForRenderDetector,
                                modifier = Modifier.testTag("webfetch_render_detector_switch"),
                            )
                        }
                    }

                    if (state.mode != WebFetchMode.AUTO_STEP) {
                        Button(
                            onClick = viewModel::executeFetch,
                            enabled = !state.isFetching && !state.isDownloadingAssets && !state.isExportingSnapshot,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = activeAccent, contentColor = StudioWhite),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("webfetch_execute_button"),
                        ) {
                            if (state.isFetching) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StudioWhite)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = state.progressStage.ifBlank { "Fetching..." },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Icon(
                                    imageVector = when (state.mode) {
                                        WebFetchMode.URL_CONTENT -> Icons.Outlined.ViewInAr
                                        WebFetchMode.MANHWA_SCROLL -> Icons.Outlined.AutoStories
                                        WebFetchMode.WHOLE_PAGE -> Icons.Outlined.WebAsset
                                        WebFetchMode.SOURCE_CODE -> Icons.Outlined.Code
                                        WebFetchMode.AUTO_STEP -> Icons.Outlined.AutoAwesome
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    when (state.mode) {
                                        WebFetchMode.URL_CONTENT -> "Fetch URL Content & Assets"
                                        WebFetchMode.MANHWA_SCROLL -> "Fetch & Save Manhwa Scrollable"
                                        WebFetchMode.WHOLE_PAGE -> "Fetch & Save Whole Page Offline"
                                        WebFetchMode.SOURCE_CODE -> "Fetch Source Code (HTML/CSS/JS)"
                                        WebFetchMode.AUTO_STEP -> "Start Auto-Step Automation"
                                    }
                                )
                            }
                        }
                    }

                    // Live Page Render Readiness Detector telemetry card
                    state.renderStatus?.let { rStatus ->
                        RenderReadinessStatusCard(status = rStatus)
                    }

                    if ((state.isFetching || state.isDownloadingAssets) && state.progressTotal > 0 && state.renderStatus == null) {
                        LinearProgressIndicator(
                            progress = { (state.progressDone.toFloat() / state.progressTotal).coerceIn(0f, 1f) },
                            color = activeAccent,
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
                                        onClick = { viewModel.downloadSelectedAssets(asZip = false, mergeSplitPanels = false) },
                                        enabled = state.selectedAssetCount > 0 && !state.isDownloadingAssets,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("webfetch_save_folder_button"),
                                    ) {
                                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Save Folder (${state.selectedAssetCount})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Button(
                                        onClick = { viewModel.downloadSelectedAssets(asZip = true, mergeSplitPanels = false) },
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

                                if (state.selectedImageAssetCount >= 2) {
                                    Button(
                                        onClick = { viewModel.downloadSelectedAssets(asZip = false, mergeSplitPanels = true) },
                                        enabled = !state.isDownloadingAssets,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta, contentColor = StudioWhite),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("webfetch_merge_hd_strips_button"),
                                    ) {
                                        Icon(Icons.Outlined.ViewDay, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Merge Split Panels -> Seamless HD Pages (${state.selectedImageAssetCount} imgs)", maxLines = 1, overflow = TextOverflow.Ellipsis)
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

                WebFetchMode.MANHWA_SCROLL, WebFetchMode.WHOLE_PAGE -> {
                    item {
                        Text(
                            text = if (state.mode == WebFetchMode.MANHWA_SCROLL) {
                                "Offline Manhwa & Rendered Vault (${state.offlineVault.size})"
                            } else {
                                "Offline Rendered Page Vault (${state.offlineVault.size})"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                    }
                    if (state.offlineVault.isEmpty()) {
                        item {
                            StudioCard {
                                Text(
                                    text = if (state.mode == WebFetchMode.MANHWA_SCROLL) {
                                        "No offline manhwa saved yet. Paste a manhwa/webtoon URL above and tap \"Fetch & Save Manhwa Scrollable\" — the Render Detector waits until all HD panels finish loading, removes thumbnails, and saves a zero-gap scrollable reader + CBZ / PDF / Merged HD exports."
                                    } else {
                                        "No offline pages saved yet. Paste any URL above and tap \"Fetch & Save Whole Page Offline\" to wait for full render and download the complete page + all local images & styles."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    } else {
                        items(state.offlineVault, key = { it.id }) { snap ->
                            OfflineSnapshotCard(
                                snapshot = snap,
                                isExporting = state.isExportingSnapshot,
                                onOpen = { viewModel.openSnapshotViewer(snap) },
                                onExportZip = { viewModel.exportSnapshotZip(snap) },
                                onExportCbz = { viewModel.exportSnapshotCbz(snap) },
                                onExportPdf = { viewModel.exportSnapshotPdf(snap) },
                                onExportMergedHd = { viewModel.exportSnapshotMergedHd(snap) },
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

                WebFetchMode.AUTO_STEP -> {
                    item {
                        AutoStepRunnerPanel(
                            urlInput = state.urlInput,
                            testTagPrefix = "webfetch_auto_step",
                            onSendToDownloader = onSendToDownloader,
                            onInspectUnlockedUrl = viewModel::inspectUnlockedUrl,
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun RenderReadinessStatusCard(status: RenderReadinessStatus) {
    val badgeBg = if (status.isReadyForDownload) ClipperEmeraldSoft else ClipperCyanSoft
    val badgeFg = if (status.isReadyForDownload) ClipperEmerald else ClipperCyan
    Surface(
        color = StudioSnow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("webfetch_render_detector_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Radar, contentDescription = null, tint = badgeFg, modifier = Modifier.size(16.dp))
                    Text(
                        text = status.stage.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = if (status.isReadyForDownload) "READY" else "${status.readinessPercent}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            LinearProgressIndicator(
                progress = { (status.readinessPercent / 100f).coerceIn(0f, 1f) },
                color = badgeFg,
                trackColor = StudioWhite,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
            Text(
                text = status.detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = InkSlate,
            )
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
    isExporting: Boolean,
    onOpen: () -> Unit,
    onExportZip: () -> Unit,
    onExportCbz: () -> Unit,
    onExportPdf: () -> Unit,
    onExportMergedHd: () -> Unit,
    onDelete: () -> Unit,
) {
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (snapshot.isManhwaScroll) {
                        Surface(color = ClipperMagentaSoft, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = "MANHWA SCROLL",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                color = ClipperMagenta,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = snapshot.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${snapshot.imageFiles.size} HD panels • ${snapshot.assetCount} local assets • ${MediaStoreSaver.formatByteSize(snapshot.totalBytes)}",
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (snapshot.isManhwaScroll) ClipperMagenta else ClipperCyan,
                    contentColor = StudioWhite,
                ),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (snapshot.isManhwaScroll) Icons.Outlined.AutoStories else Icons.Outlined.Language,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (snapshot.isManhwaScroll) "Open Scroll" else "Open Offline")
            }
            OutlinedButton(
                onClick = onExportZip,
                enabled = !isExporting,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export .ZIP")
            }
        }

        if (snapshot.imageFiles.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = onExportCbz,
                    enabled = !isExporting,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(".CBZ", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onExportPdf,
                    enabled = !isExporting,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(".PDF Book", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onExportMergedHd,
                    enabled = !isExporting,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.ViewDay, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Merged HD Pages", style = MaterialTheme.typography.labelSmall)
                }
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
    val context = LocalContext.current
    var imageStripMode by remember(snapshot.id) { mutableStateOf(snapshot.isManhwaScroll) }
    var zoomScale by remember(snapshot.id) { mutableFloatStateOf(1f) }
    var panX by remember(snapshot.id) { mutableFloatStateOf(0f) }

    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 3f)
        zoomScale = nextScale
        panX = if (nextScale > 1.02f) {
            (panX + offsetChange.x).coerceIn(-600f * (nextScale - 1f), 600f * (nextScale - 1f))
        } else {
            0f
        }
    }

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
                    Text(
                        snapshot.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (imageStripMode) {
                            "Manhwa Scroll • ${snapshot.imageFiles.size} HD panels (double-tap zoom)"
                        } else {
                            "Offline Vault • ${snapshot.assetCount} local assets"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ClipperEmerald,
                    )
                }
                if (snapshot.imageFiles.isNotEmpty()) {
                    FilterChip(
                        selected = imageStripMode,
                        onClick = {
                            imageStripMode = !imageStripMode
                            zoomScale = 1f
                            panX = 0f
                        },
                        label = { Text(if (imageStripMode) "Full HTML" else "Scroll (${snapshot.imageFiles.size})") },
                    )
                }
            }
        }
        HorizontalDivider(color = StudioBorder)

        if (imageStripMode && snapshot.imageFiles.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0B0F))
                    .transformable(state = transformState, lockRotationOnZoomPan = true)
                    .graphicsLayer(
                        scaleX = zoomScale,
                        scaleY = zoomScale,
                        translationX = panX,
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (zoomScale > 1.2f) {
                                    zoomScale = 1f
                                    panX = 0f
                                } else {
                                    zoomScale = 2f
                                }
                            },
                        )
                    },
                verticalArrangement = Arrangement.spacedBy(0.dp),
                contentPadding = PaddingValues(0.dp),
            ) {
                itemsIndexed(snapshot.imageFiles, key = { _, f -> f.absolutePath }) { idx, imgFile ->
                    AsyncImage(
                        model = remember(imgFile.absolutePath) {
                            ImageRequest.Builder(context)
                                .data(imgFile)
                                .size(Size.ORIGINAL)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = "Saved panel ${idx + 1}",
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
