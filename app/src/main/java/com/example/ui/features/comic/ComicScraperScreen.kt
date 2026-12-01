package com.example.ui.features.comic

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Terminal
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.example.core.comic.ChapterEntry
import com.example.core.comic.ChapterSortOrder
import com.example.core.comic.ChapterStatus
import com.example.core.comic.CrawlMode
import com.example.core.comic.OfflineSeriesRecord
import com.example.core.media.MediaStoreSaver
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
fun ComicScraperScreen(
    viewModel: ComicScraperViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Full-screen zero-gap vertical strip reader when a chapter is open
    val activeReader = state.activeReaderSession
    if (activeReader != null) {
        SeamlessComicReader(
            session = activeReader,
            onJumpChapter = viewModel::jumpReaderChapter,
            onClose = viewModel::closeReader,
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
                .testTag("comic_scraper_screen_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top Switcher: Bot Crawler vs Offline Library
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ComicScraperTab.entries.forEach { tab ->
                        val selected = state.activeTab == tab
                        val countBadge = if (tab == ComicScraperTab.LIBRARY && state.offlineLibrary.isNotEmpty()) {
                            " (${state.offlineLibrary.size})"
                        } else ""
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .testTag("comic_tab_${tab.name.lowercase(Locale.US)}")
                                .clickable { viewModel.selectTab(tab) },
                            color = if (selected) ClipperMagenta else StudioWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (selected) ClipperMagenta else StudioBorder),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${tab.label}$countBadge",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) StudioWhite else InkObsidian,
                                )
                            }
                        }
                    }
                }
            }

            state.statusBanner?.let { msg ->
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
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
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

            when (state.activeTab) {
                ComicScraperTab.CRAWLER -> {
                    // Mode + URL Input + Bot Systems Card
                    item {
                        StudioCard {
                            Text(
                                text = "Comic / Manhwa & Site Ordered Bot Crawler",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = state.crawlMode.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CrawlMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = state.crawlMode == mode,
                                        onClick = { viewModel.selectCrawlMode(mode) },
                                        label = { Text(mode.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ClipperMagentaSoft,
                                            selectedLabelColor = ClipperMagenta,
                                        ),
                                        modifier = Modifier.testTag("comic_mode_${mode.name.lowercase(Locale.US)}"),
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = state.urlInput,
                                onValueChange = viewModel::updateUrlInput,
                                label = { Text("Paste series, chapter, or gallery URL (https://...)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("comic_url_input"),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (state.crawlMode != CrawlMode.SITE_PAGINATION_BOT) {
                                    Button(
                                        onClick = viewModel::scanSourceUrl,
                                        enabled = !state.isScanning && !state.isCrawling,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("comic_scan_url_button"),
                                    ) {
                                        if (state.isScanning) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StudioWhite)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Scanning...")
                                        } else {
                                            Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Discover Chapters")
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = viewModel::startBatchCrawl,
                                        enabled = !state.isCrawling,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta, contentColor = StudioWhite),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("comic_start_pagination_crawl_button"),
                                    ) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Start Multi-Page Bot (${state.settings.paginationMaxPages}p)")
                                    }
                                }
                            }
                        }
                    }

                    // Anti-Block Smart Pause, Reverse-Sort, JS WebView & Scoped Storage Settings
                    item {
                        StudioCard {
                            Text(
                                text = "Anti-Block, Ordering & Resume Systems",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )

                            // Smart Pause Delay Range (2-5s default per anti-block engineering!)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Smart Pause Between Chapters", style = MaterialTheme.typography.labelLarge, color = InkObsidian)
                                    Text(
                                        text = "${state.settings.minChapterDelaySec}s – ${state.settings.maxChapterDelaySec}s jitter",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                        color = ClipperMagenta,
                                    )
                                }
                                Text(
                                    text = "Downloads panels fast inside a chapter, then pauses between chapters so 100+ chapter crawls don't trigger blocks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                                Slider(
                                    value = state.settings.maxChapterDelaySec.toFloat(),
                                    onValueChange = { raw ->
                                        val maxSec = raw.toInt().coerceIn(2, 12)
                                        val minSec = (maxSec - 3).coerceAtLeast(1)
                                        viewModel.updateSettings {
                                            it.copy(minChapterDelaySec = minSec, maxChapterDelaySec = maxSec)
                                        }
                                    },
                                    valueRange = 2f..12f,
                                    steps = 9,
                                )
                            }

                            if (state.crawlMode == CrawlMode.SITE_PAGINATION_BOT) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Max Next-Pages to Follow", style = MaterialTheme.typography.labelLarge, color = InkObsidian)
                                    Text(
                                        text = "${state.settings.paginationMaxPages} pages",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                        color = ClipperIndigo,
                                    )
                                }
                                Slider(
                                    value = state.settings.paginationMaxPages.toFloat(),
                                    onValueChange = { v ->
                                        viewModel.updateSettings { it.copy(paginationMaxPages = v.toInt().coerceIn(2, 50)) }
                                    },
                                    valueRange = 2f..50f,
                                )
                            }

                            HorizontalDivider(color = StudioBorder)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Page Render Readiness Detector", style = MaterialTheme.typography.labelLarge, color = InkObsidian)
                                    Text("Waits until JS & lazy-load high-res panels fully render before downloading (blocks tiny character thumbnails)", style = MaterialTheme.typography.bodySmall, color = InkSlate)
                                }
                                Switch(
                                    checked = state.settings.useJsWebViewEngine,
                                    onCheckedChange = { enabled ->
                                        viewModel.updateSettings {
                                            it.copy(useJsWebViewEngine = enabled, waitForRenderDetector = enabled)
                                        }
                                    },
                                    modifier = Modifier.testTag("comic_js_webview_switch"),
                                )
                            }

                            OutlinedTextField(
                                value = state.settings.customCssSelector,
                                onValueChange = { sel ->
                                    viewModel.updateSettings { it.copy(customCssSelector = sel) }
                                },
                                label = { Text("Optional CSS Selector (e.g. #_imageList img, #readerarea img)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            // Architecture Guarantees Chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TechBadge("Render Detector ON", ClipperEmeraldSoft, ClipperEmerald)
                                TechBadge("HD Width Filter", ClipperMagentaSoft, ClipperMagenta)
                                TechBadge("CBZ + PDF + Merged", ClipperCyanSoft, ClipperCyan)
                                TechBadge("downloaded.txt Resume", ClipperIndigoSoft, ClipperIndigo)
                            }
                        }
                    }

                    // Live Render Readiness Detector Telemetry Banner
                    state.renderStatus?.let { rStatus ->
                        item {
                            StudioCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = rStatus.stage.label,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = if (rStatus.isReadyForDownload) ClipperEmerald else ClipperIndigo,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(
                                        color = if (rStatus.isReadyForDownload) ClipperEmeraldSoft else ClipperIndigoSoft,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Text(
                                            text = if (rStatus.isReadyForDownload) "READY" else "${rStatus.readinessPercent}%",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                            color = if (rStatus.isReadyForDownload) ClipperEmerald else ClipperIndigo,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { (rStatus.readinessPercent / 100f).coerceIn(0f, 1f) },
                                    color = if (rStatus.isReadyForDownload) ClipperEmerald else ClipperIndigo,
                                    trackColor = StudioSnow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                                Text(
                                    text = rStatus.detail,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = InkSlate,
                                )
                            }
                        }
                    }

                    // Active Crawl Telemetry & Pause / Stop Controls
                    if (state.isCrawling) {
                        item {
                            StudioCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (state.isPaused) "Crawler Paused" else "Crawling In Order...",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (state.isPaused) ClipperAmber else ClipperMagenta,
                                        )
                                        Text(
                                            text = state.currentChapterLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = InkObsidian,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "Ch ${state.chaptersCompleted}/${state.chaptersTotal}",
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                        color = ClipperIndigo,
                                    )
                                }

                                val chProg = if (state.chaptersTotal > 0) state.chaptersCompleted.toFloat() / state.chaptersTotal else 0f
                                LinearProgressIndicator(
                                    progress = { chProg.coerceIn(0f, 1f) },
                                    color = ClipperMagenta,
                                    trackColor = StudioSnow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )

                                if (state.panelsTotal > 0) {
                                    val panelProg = state.panelsCompleted.toFloat() / state.panelsTotal
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("Current Chapter Panels", style = MaterialTheme.typography.labelSmall, color = InkSlate)
                                        Text(
                                            "${state.panelsCompleted} / ${state.panelsTotal}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = ClipperCyan,
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { panelProg.coerceIn(0f, 1f) },
                                        color = ClipperCyan,
                                        trackColor = StudioSnow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                    )
                                }

                                if (state.smartPauseCountdownSec > 0.05f) {
                                    Surface(color = ClipperAmberSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "Anti-block smart pause: resuming next chapter in ${String.format(Locale.US, "%.1f", state.smartPauseCountdownSec)}s...",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = ClipperAmber,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = viewModel::togglePauseCrawl,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = if (state.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (state.isPaused) "Resume" else "Pause")
                                    }
                                    Button(
                                        onClick = viewModel::stopCrawl,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperRose, contentColor = StudioWhite),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Stop & Save Log")
                                    }
                                }
                            }
                        }
                    }

                    // Discovered Series Queue + Reverse Sort + Range Selector
                    state.discoveredSeries?.let { series ->
                        item {
                            StudioCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = series.seriesTitle,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = InkObsidian,
                                        )
                                        Text(
                                            text = "${series.chapters.size} chapter(s) • ${state.selectedChapterCount} selected",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = InkSlate,
                                        )
                                    }
                                    Button(
                                        onClick = viewModel::startBatchCrawl,
                                        enabled = !state.isCrawling && state.selectedChapterCount > 0,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta, contentColor = StudioWhite),
                                        modifier = Modifier.testTag("comic_start_crawl_button"),
                                    ) {
                                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Crawl (${state.selectedChapterCount})")
                                    }
                                }

                                // Sort Order Chips (Reverse-Sort Ch.1->Latest!)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Outlined.SwapVert, contentDescription = "Sort order", tint = InkSlate, modifier = Modifier.size(18.dp))
                                    ChapterSortOrder.entries.forEach { order ->
                                        FilterChip(
                                            selected = state.settings.sortOrder == order,
                                            onClick = { viewModel.updateSettings { it.copy(sortOrder = order) } },
                                            label = { Text(order.label) },
                                        )
                                    }
                                }

                                // Quick Selection & Range Controls
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { viewModel.selectAllChapters(selectOnlyUndownloaded = true) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp),
                                    ) { Text("Undownloaded", style = MaterialTheme.typography.labelSmall) }
                                    OutlinedButton(
                                        onClick = { viewModel.selectAllChapters(selectOnlyUndownloaded = false) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp),
                                    ) { Text("All", style = MaterialTheme.typography.labelSmall) }
                                    OutlinedButton(
                                        onClick = viewModel::clearChapterSelection,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp),
                                    ) { Text("None", style = MaterialTheme.typography.labelSmall) }
                                }

                                if (series.chapters.size > 3) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedTextField(
                                            value = state.rangeFromInput,
                                            onValueChange = viewModel::updateRangeFrom,
                                            label = { Text("From Ch") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedTextField(
                                            value = state.rangeToInput,
                                            onValueChange = viewModel::updateRangeTo,
                                            label = { Text("To Ch") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedButton(
                                            onClick = viewModel::applyChapterRangeSelection,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.height(52.dp),
                                        ) { Text("Pick") }
                                    }
                                }
                            }
                        }

                        items(series.chapters, key = { it.id }) { chapter ->
                            ChapterQueueRow(
                                chapter = chapter,
                                enabled = !state.isCrawling,
                                onToggle = { viewModel.toggleChapterSelection(chapter.id) },
                            )
                        }
                    }

                    // Bot Live Activity Console
                    if (state.crawlLogs.isNotEmpty()) {
                        item {
                            StudioCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Outlined.Terminal, contentDescription = null, tint = InkSlate, modifier = Modifier.size(18.dp))
                                    Text("Bot Activity Log", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
                                }
                                Surface(
                                    color = Color(0xFF11141C),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        state.crawlLogs.take(12).forEach { entry ->
                                            Text(
                                                text = "[${entry.timestamp}] ${entry.message}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                color = if (entry.isError) Color(0xFFFF7A90) else Color(0xFFD5E1F5),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                ComicScraperTab.LIBRARY -> {
                    if (state.offlineLibrary.isEmpty()) {
                        item {
                            StudioCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.AutoStories, contentDescription = null, tint = ClipperMagenta, modifier = Modifier.size(40.dp))
                                    Text("Offline Comic & Manhwa Library Empty", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
                                    Text(
                                        text = "Crawl a series or chapter in the Bot Crawler tab. Saved chapters appear here for instant zero-lag vertical strip reading and .CBZ export.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSlate,
                                    )
                                }
                            }
                        }
                    } else {
                        items(state.offlineLibrary, key = { it.seriesSlug }) { series ->
                            OfflineSeriesCard(
                                series = series,
                                onReadChapter = { chIdx -> viewModel.openReader(series, chIdx) },
                                onExportCbz = { ch -> viewModel.exportChapterCbz(series, ch) },
                                onExportPdf = { ch -> viewModel.exportChapterPdf(series, ch) },
                                onExportMerged = { ch -> viewModel.exportChapterMergedPanels(series, ch) },
                                onExportFolder = { ch -> viewModel.exportChapterFolder(series, ch) },
                                onDelete = { viewModel.deleteSeries(series) },
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun ChapterQueueRow(
    chapter: ChapterEntry,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val (statusBg, statusFg) = when (chapter.status) {
        ChapterStatus.DONE, ChapterStatus.SKIPPED_RESUME -> ClipperEmeraldSoft to ClipperEmerald
        ChapterStatus.CRAWLING -> ClipperMagentaSoft to ClipperMagenta
        ChapterStatus.FAILED -> ClipperRoseSoft to ClipperRose
        ChapterStatus.PENDING -> StudioSnow to InkSlate
    }

    Surface(
        color = StudioWhite,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = chapter.isSelected,
                onCheckedChange = if (enabled) { _ -> onToggle() } else null,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${chapter.orderIndex}. ${chapter.title}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${chapter.folderName}/" +
                        if (chapter.savedPageCount > 0) " • ${chapter.savedPageCount} panels" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = InkSlate,
                )
                chapter.errorDetail?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelSmall, color = ClipperRose, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                Text(
                    text = chapter.status.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = statusFg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun OfflineSeriesCard(
    series: OfflineSeriesRecord,
    onReadChapter: (Int) -> Unit,
    onExportCbz: (com.example.core.comic.OfflineChapterRecord) -> Unit,
    onExportPdf: (com.example.core.comic.OfflineChapterRecord) -> Unit,
    onExportMerged: (com.example.core.comic.OfflineChapterRecord) -> Unit,
    onExportFolder: (com.example.core.comic.OfflineChapterRecord) -> Unit,
    onDelete: () -> Unit,
) {
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 58.dp, height = 78.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioSnow),
                contentAlignment = Alignment.Center,
            ) {
                if (series.coverFile != null) {
                    AsyncImage(
                        model = series.coverFile,
                        contentDescription = series.seriesTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Outlined.AutoStories, contentDescription = null, tint = ClipperMagenta)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = series.seriesTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = InkObsidian,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${series.chapters.size} ch • ${series.totalPages} HD panels • ${MediaStoreSaver.formatByteSize(series.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = InkSlate,
                )
                Text(
                    text = "Resume log: ${series.downloadedManifestCount} chapters in downloaded.txt",
                    style = MaterialTheme.typography.labelSmall,
                    color = ClipperEmerald,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete series", tint = ClipperRose)
            }
        }

        HorizontalDivider(color = StudioBorder)

        series.chapters.forEachIndexed { idx, ch ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ch.displayTitle,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = InkObsidian,
                        )
                        Text(
                            text = "${ch.pageFiles.size} panels (${ch.pageFiles.firstOrNull()?.name ?: ""}..${ch.pageFiles.lastOrNull()?.name ?: ""})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkSlate,
                        )
                    }
                    Button(
                        onClick = { onReadChapter(idx) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta, contentColor = StudioWhite),
                        modifier = Modifier.testTag("comic_read_chapter_$idx"),
                    ) {
                        Text("Read Scroll", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = { onExportCbz(ch) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(".CBZ", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = { onExportPdf(ch) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(".PDF Book", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = { onExportMerged(ch) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Merged HD Pages", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = { onExportFolder(ch) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Raw Folder", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun TechBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold),
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
