package com.example.ui.features.seo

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
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.seo.KeywordResearchReport
import com.example.core.seo.KeywordSortMode
import com.example.core.seo.SearchIntent
import com.example.core.seo.SeoKeywordMetric
import com.example.core.seo.SeoRegion
import com.example.core.seo.TrendingTopicItem
import com.example.core.seo.UrlSeoAuditReport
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
fun SeoTrendsScreen(
    viewModel: SeoTrendsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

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
                .testTag("seo_trends_screen_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Mode Switcher Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SeoTab.entries.forEach { tab ->
                        val selected = state.activeTab == tab
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .testTag("seo_tab_${tab.name.lowercase(Locale.US)}")
                                .clickable { viewModel.selectTab(tab) },
                            color = if (selected) ClipperIndigo else StudioWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (selected) ClipperIndigo else StudioBorder),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                Text(
                                    text = tab.label,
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

            // Region selector strip (relevant to Trends & Keywords)
            if (state.activeTab != SeoTab.AUDIT) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Public,
                            contentDescription = "Region",
                            tint = InkSlate,
                            modifier = Modifier.size(18.dp),
                        )
                        SeoRegion.entries.forEach { region ->
                            FilterChip(
                                selected = state.selectedRegion == region,
                                onClick = { viewModel.selectRegion(region) },
                                label = { Text("${region.code} • ${region.label}", maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ClipperIndigoSoft,
                                    selectedLabelColor = ClipperIndigo,
                                ),
                                modifier = Modifier.testTag("seo_region_${region.code.lowercase(Locale.US)}"),
                            )
                        }
                    }
                }
            }

            // Status / Copy / Export Banner
            state.statusBanner?.let { banner ->
                item {
                    Surface(
                        color = ClipperEmeraldSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(18.dp))
                            Text(
                                text = banner,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkObsidian,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            when (state.activeTab) {
                SeoTab.TRENDS -> {
                    item {
                        StudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Live Trending Radar (${state.selectedRegion.label})",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = InkObsidian,
                                    )
                                    Text(
                                        text = "Real-time Google Trends RSS + Wikipedia Top Views + Tech/HN. Tap any trend to mine SEO keywords.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSlate,
                                    )
                                }
                                IconButton(
                                    onClick = viewModel::loadLiveTrends,
                                    enabled = !state.isLoadingTrends,
                                    modifier = Modifier.testTag("seo_refresh_trends_button"),
                                ) {
                                    if (state.isLoadingTrends) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = ClipperIndigo)
                                    } else {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh live trends", tint = ClipperIndigo)
                                    }
                                }
                            }

                            val sources = listOf("All", "Google Trends", "Wikipedia Top", "Tech / HN")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                sources.forEach { src ->
                                    FilterChip(
                                        selected = state.selectedTrendSourceFilter == src,
                                        onClick = { viewModel.setTrendSourceFilter(src) },
                                        label = { Text(src) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ClipperCyanSoft,
                                            selectedLabelColor = ClipperCyan,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    state.trendsError?.let { err ->
                        item {
                            SeoErrorBanner(err)
                        }
                    }

                    if (state.isLoadingTrends && state.trends.isEmpty()) {
                        item {
                            StudioCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = ClipperIndigo)
                                    Text("Fetching live Google Trends, Wikipedia pageviews & tech spikes...", style = MaterialTheme.typography.bodyMedium, color = InkSlate)
                                }
                            }
                        }
                    } else {
                        itemsIndexed(state.filteredTrends, key = { idx, item -> "${item.source}_${item.title}_$idx" }) { index, topic ->
                            TrendingTopicCard(
                                rank = index + 1,
                                topic = topic,
                                onMineKeywords = { viewModel.inspectTopicAsKeyword(topic.title) },
                            )
                        }
                    }
                }

                SeoTab.KEYWORDS -> {
                    item {
                        StudioCard {
                            Text(
                                text = "Multi-Engine SEO Keyword Miner",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "Queries live Google Search, YouTube, DuckDuckGo & Wikipedia suggest feeds and scores Opportunity, Demand, Competition & Search Intent.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                            OutlinedTextField(
                                value = state.seedInput,
                                onValueChange = viewModel::updateSeedInput,
                                label = { Text("Seed keyword or topic (e.g. blender 3d, manhwa, video editing)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("seo_seed_keyword_input"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Deep A–Z & Question Expansion", style = MaterialTheme.typography.labelLarge, color = InkObsidian)
                                    Text("Queries how-to, best, vs, 2026 & alphabet long-tails", style = MaterialTheme.typography.bodySmall, color = InkSlate)
                                }
                                Switch(
                                    checked = state.deepExpandEnabled,
                                    onCheckedChange = viewModel::setDeepExpand,
                                    modifier = Modifier.testTag("seo_deep_expand_switch"),
                                )
                            }
                            Button(
                                onClick = { viewModel.runKeywordResearch() },
                                enabled = !state.isResearchingKeywords,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("seo_find_keywords_button"),
                            ) {
                                if (state.isResearchingKeywords) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StudioWhite)
                                    Spacer(Modifier.width(10.dp))
                                    Text("Mining Live Suggest Feeds...")
                                } else {
                                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Find SEO Keywords & Scores")
                                }
                            }
                        }
                    }

                    state.keywordError?.let { err ->
                        item { SeoErrorBanner(err) }
                    }

                    state.keywordReport?.let { report ->
                        item {
                            KeywordSummaryAndPackCard(
                                report = report,
                                onCopyAll = {
                                    val text = report.keywords.joinToString("\n") { it.keyword }
                                    clipboard.setText(AnnotatedString(text))
                                    viewModel.showStatus("Copied ${report.keywords.size} keywords to clipboard.")
                                },
                                onCopyYouTubeTags = {
                                    clipboard.setText(AnnotatedString(report.seoPack.youtubeTags))
                                    viewModel.showStatus("Copied YouTube SEO tags (${report.seoPack.youtubeTags.length}/500 chars).")
                                },
                                onCopyHashtags = {
                                    clipboard.setText(AnnotatedString(report.seoPack.hashtags.joinToString(" ")))
                                    viewModel.showStatus("Copied ${report.seoPack.hashtags.size} hashtags.")
                                },
                                onExportCsv = viewModel::exportKeywordsCsv,
                            )
                        }

                        if (report.clusters.isNotEmpty()) {
                            item {
                                StudioCard {
                                    Text(
                                        text = "Topic Clusters (${report.clusters.size})",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = InkObsidian,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        report.clusters.forEach { cluster ->
                                            Surface(
                                                color = ClipperIndigoSoft,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.clickable {
                                                    viewModel.inspectTopicAsKeyword("${report.seed} ${cluster.rootTerm}")
                                                },
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                                    Text(
                                                        text = cluster.rootTerm,
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                        color = ClipperIndigo,
                                                    )
                                                    Text(
                                                        text = "${cluster.keywordCount} kw • Opp ${cluster.avgOpportunity}",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                        color = InkSlate,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Filter by Intent + Sort Mode
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilterChip(
                                        selected = state.selectedIntentFilter == null,
                                        onClick = { viewModel.setIntentFilter(null) },
                                        label = { Text("All (${report.keywords.size})") },
                                    )
                                    SearchIntent.entries.forEach { intent ->
                                        val cnt = report.keywords.count { it.intent == intent }
                                        FilterChip(
                                            selected = state.selectedIntentFilter == intent,
                                            onClick = { viewModel.setIntentFilter(intent) },
                                            label = { Text("${intent.label} ($cnt)") },
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    KeywordSortMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = state.sortMode == mode,
                                            onClick = { viewModel.setSortMode(mode) },
                                            label = { Text(mode.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = ClipperEmeraldSoft,
                                                selectedLabelColor = ClipperEmerald,
                                            ),
                                        )
                                    }
                                }
                            }
                        }

                        items(state.filteredSortedKeywords, key = { it.keyword }) { metric ->
                            KeywordMetricRow(
                                metric = metric,
                                onCopy = {
                                    clipboard.setText(AnnotatedString(metric.keyword))
                                    viewModel.showStatus("Copied \"${metric.keyword}\"")
                                },
                                onExpand = { viewModel.inspectTopicAsKeyword(metric.keyword) },
                            )
                        }
                    }
                }

                SeoTab.AUDIT -> {
                    item {
                        StudioCard {
                            Text(
                                text = "Competitor & Page On-Page SEO Auditor",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "Inspects live HTML5 <title>, meta description, H1–H3 structure, canonical, OpenGraph, JSON-LD schema, alt-text coverage & TF-IDF keyword density.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                            OutlinedTextField(
                                value = state.auditUrlInput,
                                onValueChange = viewModel::updateAuditUrlInput,
                                label = { Text("Paste webpage URL (https://example.com/article)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("seo_audit_url_input"),
                            )
                            Button(
                                onClick = viewModel::runUrlSeoAudit,
                                enabled = !state.isAuditingUrl,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan, contentColor = StudioWhite),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("seo_run_audit_button"),
                            ) {
                                if (state.isAuditingUrl) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StudioWhite)
                                    Spacer(Modifier.width(10.dp))
                                    Text("Inspecting Live DOM...")
                                } else {
                                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Audit On-Page SEO")
                                }
                            }
                        }
                    }

                    state.auditError?.let { err ->
                        item { SeoErrorBanner(err) }
                    }

                    state.auditReport?.let { audit ->
                        item {
                            UrlAuditReportView(
                                report = audit,
                                onResearchTerm = { term -> viewModel.inspectTopicAsKeyword(term) },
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
private fun TrendingTopicCard(
    rank: Int,
    topic: TrendingTopicItem,
    onMineKeywords: () -> Unit,
) {
    val (badgeBg, badgeFg) = when (topic.source) {
        "Google Trends" -> ClipperEmeraldSoft to ClipperEmerald
        "Wikipedia Top" -> ClipperCyanSoft to ClipperCyan
        else -> ClipperAmberSoft to ClipperAmber
    }
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = badgeFg,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = topic.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = InkObsidian,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = topic.source,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = topic.trafficLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = InkSlate,
                    )
                }
                if (topic.newsHeadline.isNotBlank()) {
                    Text(
                        text = topic.newsHeadline,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            OutlinedButton(
                onClick = onMineKeywords,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.TrendingUp, contentDescription = "Mine keywords", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("SEO", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun KeywordSummaryAndPackCard(
    report: KeywordResearchReport,
    onCopyAll: () -> Unit,
    onCopyYouTubeTags: () -> Unit,
    onCopyHashtags: () -> Unit,
    onExportCsv: () -> Unit,
) {
    val avgOpp = if (report.keywords.isEmpty()) 0 else report.keywords.map { it.opportunityScore }.average().toInt()
    val goldenCount = report.keywords.count { it.opportunityScore >= 65 && it.difficultyScore <= 50 }

    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${report.keywords.size} Live Keywords Found",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = InkObsidian,
                )
                Text(
                    text = "Sources: ${report.sourcesQueried.joinToString(", ")} • ${report.elapsedMs}ms",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = InkSlate,
                )
            }
            Surface(color = ClipperEmeraldSoft, shape = RoundedCornerShape(10.dp)) {
                Text(
                    text = "Avg Opp $avgOpp • $goldenCount Gold",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                    color = ClipperEmerald,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }

        HorizontalDivider(color = StudioBorder)

        Text("Ready-to-Use SEO Meta & Tag Pack", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
        Text("Title: ${report.seoPack.metaTitle}", style = MaterialTheme.typography.bodySmall, color = InkObsidian)
        Text("Description: ${report.seoPack.metaDescription}", style = MaterialTheme.typography.bodySmall, color = InkSlate)
        if (report.seoPack.hashtags.isNotEmpty()) {
            Text(
                text = report.seoPack.hashtags.joinToString(" "),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = ClipperIndigo,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onCopyAll, shape = RoundedCornerShape(12.dp), modifier = Modifier.testTag("seo_copy_all_button")) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy All")
            }
            OutlinedButton(onClick = onCopyYouTubeTags, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Outlined.Tag, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("YT Tags")
            }
            OutlinedButton(onClick = onCopyHashtags, shape = RoundedCornerShape(12.dp)) {
                Text("# Hashtags")
            }
            Button(
                onClick = onExportCsv,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald, contentColor = StudioWhite),
                modifier = Modifier.testTag("seo_export_csv_button"),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export CSV")
            }
        }
    }
}

@Composable
private fun KeywordMetricRow(
    metric: SeoKeywordMetric,
    onCopy: () -> Unit,
    onExpand: () -> Unit,
) {
    val (intentBg, intentFg) = when (metric.intent) {
        SearchIntent.INFORMATIONAL -> ClipperCyanSoft to ClipperCyan
        SearchIntent.COMMERCIAL -> ClipperAmberSoft to ClipperAmber
        SearchIntent.TRANSACTIONAL -> ClipperEmeraldSoft to ClipperEmerald
        SearchIntent.NAVIGATIONAL -> ClipperMagentaSoft to ClipperMagenta
    }
    val oppColor = when {
        metric.opportunityScore >= 68 -> ClipperEmerald
        metric.opportunityScore >= 45 -> ClipperAmber
        else -> ClipperRose
    }

    Surface(
        color = StudioWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = metric.keyword,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(color = intentBg, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = metric.intent.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = intentFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        if (metric.isTrendingBoost) {
                            Surface(color = ClipperRoseSoft, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = "TRENDING",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                                    color = ClipperRose,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = metric.sources.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onCopy) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy keyword", tint = InkSlate, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onExpand) {
                    Icon(Icons.Outlined.Search, contentDescription = "Expand keyword", tint = ClipperIndigo, modifier = Modifier.size(18.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ScorePill("Opportunity", metric.opportunityScore, oppColor, Modifier.weight(1f))
                ScorePill("Demand", metric.demandScore, ClipperIndigo, Modifier.weight(1f))
                ScorePill("Difficulty", metric.difficultyScore, if (metric.difficultyScore <= 45) ClipperEmerald else ClipperAmber, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ScorePill(label: String, value: Int, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = InkSlate)
            Text("$value", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold), color = color)
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            color = color,
            trackColor = StudioSnow,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp)),
        )
    }
}

@Composable
private fun UrlAuditReportView(
    report: UrlSeoAuditReport,
    onResearchTerm: (String) -> Unit,
) {
    val scoreColor = when {
        report.healthScore >= 75 -> ClipperEmerald
        report.healthScore >= 50 -> ClipperAmber
        else -> ClipperRose
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("On-Page SEO Health Score", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
                    Text(report.finalUrl, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = InkSlate, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(color = scoreColor.copy(alpha = 0.14f), shape = RoundedCornerShape(14.dp)) {
                    Text(
                        text = "${report.healthScore}/100",
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                        color = scoreColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Text("Title (${report.titleLength} chars): ${report.title.ifBlank { "Missing" }}", style = MaterialTheme.typography.bodySmall, color = InkObsidian)
            Text("Meta Desc (${report.metaDescriptionLength} chars): ${report.metaDescription.ifBlank { "Missing" }}", style = MaterialTheme.typography.bodySmall, color = InkSlate)
            Text(
                text = "Words: ${report.wordCount} • H1: ${report.h1Tags.size} • H2: ${report.h2Count} • Images w/ Alt: ${report.imagesWithAlt}/${report.imageCount} • Links: ${report.internalLinks} int / ${report.externalLinks} ext",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = InkSlate,
            )
        }

        if (report.issues.isNotEmpty() || report.wins.isNotEmpty()) {
            StudioCard {
                if (report.issues.isNotEmpty()) {
                    Text("Issues to Fix (${report.issues.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = ClipperRose)
                    report.issues.forEach { issue ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = ClipperRose, modifier = Modifier.size(16.dp))
                            Text(issue, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                        }
                    }
                }
                if (report.wins.isNotEmpty()) {
                    Text("Passed Checks (${report.wins.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = ClipperEmerald)
                    report.wins.forEach { win ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.Verified, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(16.dp))
                            Text(win, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                        }
                    }
                }
            }
        }

        if (report.topTerms.isNotEmpty()) {
            StudioCard {
                Text("Top Detected Keywords (Tap to Mine)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
                report.topTerms.forEach { tf ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onResearchTerm(tf.term) }
                            .padding(vertical = 4.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tf.term, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = InkObsidian)
                        Text(
                            text = "${tf.count}× (${String.format(Locale.US, "%.2f", tf.densityPercent)}%)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ClipperIndigo,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeoErrorBanner(message: String) {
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
            Text(message, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
        }
    }
}
