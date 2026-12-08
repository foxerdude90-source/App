package com.example.ui.features.bypass

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.bypass.BypassStackMode
import com.example.core.bypass.ExportScriptStack
import com.example.core.bypass.LinkBypassResult
import com.example.core.i18n.tr
import com.example.ui.components.AutoStepRunnerPanel
import com.example.ui.components.ChoicePill
import com.example.ui.components.StudioCard
import com.example.ui.components.TelemetryChip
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
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkBypassScreen(
    viewModel: LinkBypassViewModel,
    onSendToDownloader: ((String) -> Unit)? = null,
    onOpenLocalAssistant: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 740.dp)
                .testTag("link_bypass_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                com.example.ui.components.ActiveAssistantRightHandCard(
                    pageSource = com.example.core.assistant.WorkflowEventSource.LINK_BYPASS,
                    contextUrl = state.result?.cleanFinalUrl ?: state.urlInput.trim(),
                    contextSummaryInput = state.result?.let { res ->
                        "Original: ${res.originalUrl}\nResolved: ${res.cleanFinalUrl}\nHops: ${res.hops.size}"
                    } ?: "",
                    onSendUrlToDownloader = onSendToDownloader,
                    onOpenAssistantSetup = onOpenLocalAssistant,
                )
            }

            // 1. Shortened URL Input & Stack Engine Selector Card
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Shortened / Redirect URL",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        TelemetryChip(
                            label = "Engine",
                            value = state.stackMode.badge,
                            accentColor = ClipperEmerald,
                            containerColor = ClipperEmeraldSoft,
                        )
                    }

                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::onUrlChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("link_bypass_url_input"),
                        placeholder = {
                            Text("Paste shortened URL (bit.ly, t.co, tinyurl, ad-wall...)", color = InkMuted)
                        },
                        leadingIcon = {
                            Icon(Icons.Outlined.Link, contentDescription = null, tint = ClipperEmerald)
                        },
                        trailingIcon = {
                            if (state.urlInput.isNotEmpty()) {
                                IconButton(onClick = viewModel::clearUrl) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Clear", tint = InkSlate)
                                }
                            } else {
                                IconButton(
                                    onClick = { clipboard.getText()?.text?.let(viewModel::onUrlChanged) },
                                    modifier = Modifier.testTag("link_bypass_paste_button"),
                                ) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = tr("Paste"), tint = ClipperIndigo)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { if (!state.isRunning) viewModel.runBypass() },
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperEmerald,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                    )

                    Text(
                        text = "Choose Bypass Stack",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkSlate,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        BypassStackMode.entries.forEach { mode ->
                            ChoicePill(
                                text = mode.label,
                                selected = state.stackMode == mode,
                                onClick = { viewModel.selectStackMode(mode) },
                                accentColor = if (mode == BypassStackMode.AUTO_STEP_CRAWLER) ClipperMagenta else ClipperEmerald,
                                accentSoft = if (mode == BypassStackMode.AUTO_STEP_CRAWLER) ClipperMagentaSoft else ClipperEmeraldSoft,
                                tag = "link_bypass_mode_${mode.name.lowercase(Locale.US)}",
                            )
                        }
                    }

                    Text(
                        text = state.stackMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    if (state.stackMode != BypassStackMode.AUTO_STEP_CRAWLER) {
                        // Intercept & Block Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Intercept & Block Ad Networks / Pop-ups",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Blocks 55+ ad & tracker domains inside Headless Chromium so pages settle fast.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                            Switch(
                                checked = state.blockAdsAndTrackers,
                                onCheckedChange = viewModel::toggleBlockAds,
                                modifier = Modifier.testTag("link_bypass_adblock_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = StudioWhite,
                                    checkedTrackColor = ClipperEmerald,
                                ),
                            )
                        }

                        if (state.stackMode != BypassStackMode.FAST_HTTP_SCRAPER) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "JS Countdown Wait Window",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = InkObsidian,
                                    )
                                    Text(
                                        text = "${state.headlessTimeoutSec}s max",
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                        color = ClipperCyan,
                                    )
                                }
                                Slider(
                                    value = state.headlessTimeoutSec.toFloat(),
                                    onValueChange = { viewModel.setHeadlessTimeoutSec(it.toInt()) },
                                    valueRange = 4f..20f,
                                    steps = 15,
                                    colors = SliderDefaults.colors(
                                        thumbColor = ClipperCyan,
                                        activeTrackColor = ClipperCyan,
                                    ),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = viewModel::runBypass,
                                enabled = !state.isRunning && state.urlInput.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ClipperEmerald,
                                    contentColor = StudioWhite,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("link_bypass_run_button"),
                            ) {
                                if (state.isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = StudioWhite,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Resolving...", maxLines = 1)
                                } else {
                                    Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(19.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(tr("Bypass & Extract Clean URL"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            if (state.isRunning) {
                                OutlinedButton(
                                    onClick = viewModel::cancelBypass,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, ClipperRose),
                                    modifier = Modifier.height(52.dp),
                                ) {
                                    Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = ClipperRose)
                                }
                            }
                        }

                        if (state.liveStatus.isNotBlank()) {
                            Surface(
                                color = ClipperCyanSoft.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = state.liveStatus,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = InkObsidian,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (state.stackMode == BypassStackMode.AUTO_STEP_CRAWLER) {
                item {
                    AutoStepRunnerPanel(
                        urlInput = state.urlInput,
                        testTagPrefix = "bypass_auto_step",
                        onSendToDownloader = onSendToDownloader,
                    )
                }
            }

            state.errorMessage?.let { err ->
                item {
                    StudioCard(
                        containerColor = ClipperRoseSoft,
                        borderColor = ClipperRose.copy(alpha = 0.35f),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                            Text(err, style = MaterialTheme.typography.bodyMedium, color = InkObsidian)
                        }
                    }
                }
            }

            // 2. Extracted Clean Direct URL Output Card
            state.result?.let { result ->
                item {
                    BypassCleanOutputCard(
                        result = result,
                        onCopy = {
                            clipboard.setText(AnnotatedString(result.cleanFinalUrl))
                        },
                        onOpenBrowser = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(result.cleanFinalUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        onSendToDownloader = onSendToDownloader?.let { cb ->
                            { cb(result.cleanFinalUrl) }
                        },
                    )
                }

                // 3. Redirect Hop Chain & Intercepted Signals Card
                item {
                    BypassTelemetryBreakdownCard(result = result)
                }
            }

            // 3.5. Next-Gen Scraping & Stealth Lab (Scrapling • Camoufox • Crawlee)
            item {
                StudioCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = viewModel::toggleStealthLab)
                            .testTag("link_bypass_stealth_lab_header"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = ClipperMagenta, modifier = Modifier.size(20.dp))
                            Column {
                                Text(
                                    text = "Next-Gen Stealth (Scrapling • Camoufox • Crawlee)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Self-healing DOM selectors, anti-bot fingerprint spoofing & proxy-rotating crawl queue.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (state.showStealthLab) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = "Toggle stealth lab",
                            tint = InkSlate,
                        )
                    }

                    if (state.showStealthLab) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Camoufox Fingerprint Shield",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Spoofs WebGL vendor, Canvas noise, navigator.webdriver & Firefox 132 UA.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                            Switch(
                                checked = state.camoufoxStealthShield,
                                onCheckedChange = viewModel::toggleCamoufoxShield,
                                modifier = Modifier.testTag("link_bypass_camoufox_switch"),
                            )
                        }

                        OutlinedTextField(
                            value = state.scraplingSelectorInput,
                            onValueChange = viewModel::updateScraplingSelector,
                            label = { Text("Scrapling Adaptive CSS Selector") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("link_bypass_scrapling_input"),
                            shape = RoundedCornerShape(12.dp),
                        )

                        OutlinedButton(
                            onClick = viewModel::runScraplingSelfHealTest,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ClipperMagenta),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("link_bypass_scrapling_test_button"),
                        ) {
                            Text("Test Scrapling Self-Healing DOM Match", color = ClipperMagenta)
                        }

                        state.scraplingResultSummary?.let { summary ->
                            Surface(
                                color = ClipperEmeraldSoft,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = summary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = InkObsidian,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.crawleeUrlsInput,
                            onValueChange = viewModel::updateCrawleeUrls,
                            label = { Text("Crawlee Request Queue (one URL per line)") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("link_bypass_crawlee_urls_input"),
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = state.crawleeProxiesInput,
                            onValueChange = viewModel::updateCrawleeProxies,
                            label = { Text("Proxy Rotation List (host:port per line, optional)") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = viewModel::runCrawleeBatchQueue,
                                enabled = !state.crawleeRunning,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta, contentColor = StudioWhite),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("link_bypass_crawlee_run_button"),
                            ) {
                                Text(if (state.crawleeRunning) "Crawling..." else "Run Crawlee Queue")
                            }
                            OutlinedButton(
                                onClick = { clipboard.setText(AnnotatedString(state.stealthStackCode)) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, StudioBorder),
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy Py")
                            }
                        }

                        if (state.crawleeResults.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.crawleeResults.forEach { item ->
                                    Surface(
                                        color = StudioSnow,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(0.75.dp, StudioBorder),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "[${item.proxyUsed}] HTTP ${item.statusCode} • ${item.latencyMs}ms • ${item.error ?: item.title}\n${item.url}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = InkObsidian,
                                            modifier = Modifier.padding(8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Developer Stack Code Exporter (Playwright / Puppeteer / Python BS4 / Node Cheerio)
            item {
                StudioCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = viewModel::toggleCodeExporter)
                            .testTag("link_bypass_code_exporter_header"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Code, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(20.dp))
                            Column {
                                Text(
                                    text = "Stack Automation Script Exporter",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Playwright • Puppeteer • Python (requests+BS4) • Node (axios+cheerio)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (state.showCodeExporter) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = "Toggle code exporter",
                            tint = InkSlate,
                        )
                    }

                    if (state.showCodeExporter) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(ExportScriptStack.entries) { stack ->
                                ChoicePill(
                                    text = stack.label,
                                    selected = state.selectedExportStack == stack,
                                    onClick = { viewModel.selectExportStack(stack) },
                                    accentColor = ClipperIndigo,
                                    accentSoft = ClipperIndigoSoft,
                                    tag = "link_bypass_export_${stack.name.lowercase(Locale.US)}",
                                )
                            }
                        }

                        Surface(
                            color = InkObsidian,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${state.selectedExportStack.label} • ${state.selectedExportStack.languageTag}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = ClipperCyan,
                                    )
                                    Surface(
                                        color = StudioWhite.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                clipboard.setText(AnnotatedString(state.exportedScriptCode))
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = tr("Copy"), tint = StudioWhite, modifier = Modifier.size(13.dp))
                                            Text(tr("Copy"), style = MaterialTheme.typography.labelSmall, color = StudioWhite)
                                        }
                                    }
                                }

                                Text(
                                    text = state.exportedScriptCode,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = StudioSnow,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BypassCleanOutputCard(
    result: LinkBypassResult,
    onCopy: () -> Unit,
    onOpenBrowser: () -> Unit,
    onSendToDownloader: (() -> Unit)?,
) {
    StudioCard(
        containerColor = ClipperEmeraldSoft.copy(alpha = 0.55f),
        borderColor = ClipperEmerald.copy(alpha = 0.40f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(20.dp))
                Text(
                    text = tr("Clean Direct URL"),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = InkObsidian,
                )
            }
            Text(
                text = "${result.totalLatencyMs} ms",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = ClipperEmerald,
            )
        }

        Surface(
            color = StudioWhite,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("link_bypass_clean_url_box"),
        ) {
            Text(
                text = result.cleanFinalUrl,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Medium,
                ),
                color = InkObsidian,
                modifier = Modifier.padding(12.dp),
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TelemetryChip("Hops", "${result.hops.size}", ClipperIndigo, StudioWhite)
            TelemetryChip("Signals", "${result.signals.size}", ClipperCyan, StudioWhite)
            TelemetryChip("Ads Blocked", "${result.blockedRequestCount}", ClipperRose, StudioWhite)
            if (result.strippedTrackingParams.isNotEmpty()) {
                TelemetryChip("Trackers Stripped", "${result.strippedTrackingParams.size}", ClipperAmber, StudioWhite)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onCopy,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .testTag("link_bypass_copy_button"),
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(tr("Copy URL"), maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenBrowser,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(tr("Open Link"), maxLines = 1)
            }
        }

        if (onSendToDownloader != null) {
            Button(
                onClick = onSendToDownloader,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClipperIndigo,
                    contentColor = StudioWhite,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("link_bypass_send_downloader_button"),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(tr("Send to Downloader"))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BypassTelemetryBreakdownCard(
    result: LinkBypassResult,
) {
    StudioCard {
        Text(
            text = "Network Inspection & Redirect Chain",
            style = MaterialTheme.typography.titleSmall,
            color = InkObsidian,
        )
        Text(
            text = result.summary,
            style = MaterialTheme.typography.bodySmall,
            color = InkSlate,
        )

        if (result.hops.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                result.hops.forEach { hop ->
                    Surface(
                        color = StudioSnow,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.75.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Hop #${hop.index} • HTTP ${hop.statusCode}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (hop.statusCode in 300..399) ClipperAmber else ClipperEmerald,
                                )
                                Text(
                                    text = "${hop.latencyMs} ms",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = InkSlate,
                                )
                            }
                            Text(
                                text = hop.url,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                color = InkObsidian,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (hop.note.isNotBlank()) {
                                Text(
                                    text = hop.note,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (result.signals.isNotEmpty()) {
            Text(
                text = "Extracted Signals (XHR / DOM / Base64 / Script)",
                style = MaterialTheme.typography.labelLarge,
                color = InkObsidian,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                result.signals.take(10).forEach { sig ->
                    Surface(
                        color = ClipperMagentaSoft.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.75.dp, ClipperMagenta.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "${sig.source.label} • ${sig.detail}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = ClipperMagenta,
                            )
                            Text(
                                text = sig.extractedUrl,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                color = InkObsidian,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (result.blockedDomains.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Security, contentDescription = null, tint = ClipperRose, modifier = Modifier.size(16.dp))
                Text(
                    text = "Blocked Ad / Tracker Domains (${result.blockedDomains.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = ClipperRose,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                result.blockedDomains.forEach { domain ->
                    Surface(
                        color = ClipperRoseSoft,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = domain,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ClipperRose,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
