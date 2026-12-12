package com.example.ui.features.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.media.MediaStoreSaver
import com.example.core.models.InstalledModelStatus
import com.example.ui.components.StudioCard
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperCyanSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.ClipperRoseSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun LocalAssistantScreen(
    viewModel: LocalAssistantViewModel,
    onSendUrlToDownloader: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hub = state.hubState

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("local_assistant_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("local_assistant_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Active Local Model Status & App-Wide Automation Triggers
            item {
                StudioCard(
                    containerColor = if (hub.isActivated) ClipperEmeraldSoft.copy(alpha = 0.55f) else StudioWhite,
                    borderColor = if (hub.isActivated) ClipperEmerald.copy(alpha = 0.45f) else StudioBorder,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (hub.isActivated) Icons.Outlined.Bolt else Icons.Outlined.Memory,
                                contentDescription = null,
                                tint = if (hub.isActivated) ClipperEmerald else ClipperIndigo,
                                modifier = Modifier.size(24.dp),
                            )
                            Column {
                                Text(
                                    text = if (hub.isActivated) "Active Local AI Right-Hand" else "No Local Model Activated",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = hub.activeModelTitle
                                        ?: "Download any real ONNX model below and tap Activate to automate Downloader, Unshortener & Web Fetcher.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }

                        if (hub.isActivated) {
                            OutlinedButton(
                                onClick = viewModel::deactivateModel,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("assistant_deactivate_button"),
                            ) {
                                Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Off")
                            }
                        }
                    }

                    // Internal Self-Healing JSON Badge + Anti-Loop Runtime Badge
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = ClipperIndigoSoft,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "ONNX SPECIALISTS • ANTI-LOOP 3-GRAM",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = ClipperIndigo,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        Surface(
                            color = ClipperCyanSoft,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "AUTO JSON: ON (${hub.jsonRepairsCount})",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = ClipperCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }

                    if (hub.isActivated) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AutomationToggleRow(
                                label = "Smart Auto-Route to best installed specialist (Math, Code, Web Summary)",
                                checked = hub.autoRouteByTask,
                                onToggle = { viewModel.setAutomationToggles(autoRouteByTask = it) },
                                tag = "assistant_toggle_autoroute",
                            )
                            AutomationToggleRow(
                                label = "Auto-assist after Media Downloader saves",
                                checked = hub.autoTriggerOnDownload,
                                onToggle = { viewModel.setAutomationToggles(onDownload = it) },
                                tag = "assistant_toggle_download",
                            )
                            AutomationToggleRow(
                                label = "Auto-analyze Link Unshortener & Bypass results",
                                checked = hub.autoTriggerOnUnshorten,
                                onToggle = { viewModel.setAutomationToggles(onUnshorten = it) },
                                tag = "assistant_toggle_unshorten",
                            )
                            AutomationToggleRow(
                                label = "Auto-summarize Universal Web Fetcher crawls",
                                checked = hub.autoTriggerOnWebCrawl,
                                onToggle = { viewModel.setAutomationToggles(onWebCrawl = it) },
                                tag = "assistant_toggle_webcrawl",
                            )
                        }
                    }
                }
            }

            // Status / Error Banner
            val bannerError = state.errorMessage ?: hub.lastError
            if (!bannerError.isNullOrBlank()) {
                item {
                    StudioCard(
                        containerColor = ClipperRoseSoft,
                        borderColor = ClipperRose.copy(alpha = 0.35f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                                Text(bannerError, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                            }
                            IconButton(onClick = viewModel::clearNotices) {
                                Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = InkSlate)
                            }
                        }
                    }
                }
            }

            state.statusMessage?.let { msg ->
                item {
                    StudioCard(
                        containerColor = ClipperEmeraldSoft,
                        borderColor = ClipperEmerald.copy(alpha = 0.35f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald)
                                Text(msg, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                            }
                            IconButton(onClick = viewModel::clearNotices) {
                                Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = InkSlate)
                            }
                        }
                    }
                }
            }

            // 2. Downloadable Strong Task-Specific Local ONNX Specialists
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Task-Specific Local ONNX Specialists",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "Strong Qwen2.5, DeepSeek-R1 & DistilBART models — download one or more and tap Activate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                }
            }

            items(state.models, key = { it.spec.id }) { status ->
                LocalOnnxModelCard(
                    status = status,
                    isActive = hub.activeModelId == status.spec.id,
                    isActivatingBusy = hub.isBusy && hub.busyStage.contains(status.spec.title),
                    onDownload = { viewModel.downloadModel(status.spec.id) },
                    onCancelDownload = { viewModel.cancelDownload(status.spec.id) },
                    onActivate = { viewModel.activateModel(status.spec.id) },
                    onDeactivate = viewModel::deactivateModel,
                    onDelete = { viewModel.deleteModel(status.spec.id) },
                )
            }

            // 3. Direct Local Model Prompt & Crash-Safe Automated Web Crawl Runner
            item {
                StudioCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = ClipperIndigo)
                        Text(
                            text = "Run Activated Model & Auto-Crawl",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                    }
                    Text(
                        text = if (hub.isActivated) {
                            "Ask ${hub.activeModelTitle} directly, or paste any webpage URL to crawl with crash-safe checkpoints + internal JSON auto-repair."
                        } else {
                            "Download and Activate one of the real ONNX models above to run live on-device inference here and across every screen."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    OutlinedTextField(
                        value = state.promptInput,
                        onValueChange = viewModel::updatePromptInput,
                        label = { Text("Task or Question for Local Model") },
                        placeholder = { Text("e.g., Summarize this page and list all video/download links") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_prompt_input"),
                    )

                    OutlinedTextField(
                        value = state.crawlUrlInput,
                        onValueChange = viewModel::updateCrawlUrlInput,
                        label = { Text("Optional URL for Automated Web Crawl") },
                        placeholder = { Text("https://example.com/article-or-media-page") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_crawl_url_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = viewModel::runDirectPrompt,
                            enabled = hub.isActivated && !hub.isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("assistant_run_prompt_button"),
                        ) {
                            Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Run Local AI")
                        }
                        OutlinedButton(
                            onClick = viewModel::runAutomatedCrawlAndAnalyze,
                            enabled = hub.isActivated && !hub.isBusy && state.crawlUrlInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("assistant_run_crawl_button"),
                        ) {
                            Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Crawl + AI")
                        }
                    }

                    if (hub.isBusy) {
                        Surface(
                            color = ClipperIndigoSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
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
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = ClipperIndigo,
                                        )
                                        Text(
                                            text = hub.busyStage.ifBlank { "Generating locally..." },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ClipperIndigo,
                                        )
                                    }
                                    IconButton(onClick = viewModel::cancelInference, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = ClipperRose)
                                    }
                                }
                                if (hub.livePartialOutput.isNotBlank()) {
                                    Text(
                                        text = hub.livePartialOutput,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkObsidian,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Recent Right-Hand Automation Feed
            if (hub.history.isNotEmpty()) {
                item {
                    Text(
                        text = "Recent Automated Workflow Outputs",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                }
                items(hub.history, key = { it.id }) { entry ->
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = InkObsidian,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(color = ClipperAmberSoft, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = entry.source.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ClipperAmber,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = entry.outputText,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkObsidian,
                        )
                        Text(
                            text = "${entry.modelTitle} • ${entry.elapsedMs} ms • %.1f tok/s".format(entry.tokensPerSec),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkSlate,
                        )
                        if (entry.extractedLinks.isNotEmpty() && onSendUrlToDownloader != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                entry.extractedLinks.take(2).forEach { link ->
                                    OutlinedButton(
                                        onClick = { onSendUrlToDownloader(link) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Fetch Link",
                                            style = MaterialTheme.typography.labelSmall,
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
}

@Composable
private fun LocalOnnxModelCard(
    status: InstalledModelStatus,
    isActive: Boolean,
    isActivatingBusy: Boolean,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onDelete: () -> Unit,
) {
    val spec = status.spec
    Surface(
        color = if (isActive) ClipperEmeraldSoft.copy(alpha = 0.35f) else StudioWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) ClipperEmerald else if (status.isInstalled) ClipperIndigo.copy(alpha = 0.4f) else StudioBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("assistant_model_card_${spec.id}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = spec.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                    }
                    Text(
                        text = "${spec.libraryName} • ~${spec.approxSizeMb} MB • ${spec.license}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = InkSlate,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (spec.taskRole.badge.isNotBlank()) {
                            Surface(
                                color = ClipperCyanSoft,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = spec.taskRole.badge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = ClipperCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (spec.strengthsTag.isNotBlank()) {
                            Surface(
                                color = if (isActive) ClipperEmeraldSoft else ClipperIndigoSoft,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = if (isActive) "ACTIVE RIGHT-HAND" else spec.strengthsTag,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isActive) ClipperEmerald else ClipperIndigo,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = spec.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
            )

            if (status.isDownloading) {
                LinearProgressIndicator(
                    progress = { status.downloadProgress },
                    modifier = Modifier.fillMaxWidth(),
                    color = ClipperIndigo,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = status.statusNote.ifBlank { "Downloading..." },
                        style = MaterialTheme.typography.labelSmall,
                        color = ClipperIndigo,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = onCancelDownload,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text("Cancel", style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else if (status.isInstalled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Installed (${MediaStoreSaver.formatByteSize(status.installedSizeBytes)})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = ClipperEmerald,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("assistant_delete_${spec.id}"),
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete model", tint = InkSlate)
                        }
                        if (isActive) {
                            OutlinedButton(
                                onClick = onDeactivate,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("assistant_deactivate_${spec.id}"),
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Active")
                            }
                        } else {
                            Button(
                                onClick = onActivate,
                                enabled = !isActivatingBusy,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
                                modifier = Modifier.testTag("assistant_activate_${spec.id}"),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isActivatingBusy) "Loading..." else "Activate")
                            }
                        }
                    }
                }
            } else {
                Button(
                    onClick = onDownload,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("assistant_download_${spec.id}"),
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Download Real ONNX Model (~${spec.approxSizeMb} MB)")
                }
            }
        }
    }
}

@Composable
private fun AutomationToggleRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = InkObsidian,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag(tag),
        )
    }
}
