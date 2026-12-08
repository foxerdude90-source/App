package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.assistant.AssistantWorkflowHub
import com.example.core.assistant.WorkflowEventSource
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioWhite

/**
 * Compact Right-Hand Copilot Strip rendered inside Media Downloader, Link Unshortener,
 * and Universal Web Fetcher whenever the user has Activated a real local ONNX model.
 */
@Composable
fun ActiveAssistantRightHandCard(
    pageSource: WorkflowEventSource,
    contextUrl: String = "",
    contextSummaryInput: String = "",
    onSendUrlToDownloader: ((String) -> Unit)? = null,
    onOpenAssistantSetup: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val hub by AssistantWorkflowHub.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    if (!hub.isActivated) {
        if (onOpenAssistantSetup != null) {
            Surface(
                color = StudioWhite,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("assistant_right_hand_inactive_${pageSource.name.lowercase()}"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(18.dp))
                        Column {
                            Text(
                                text = "Local AI Right-Hand Inactive",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "Download & Activate a real local ONNX model to automate this page",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenAssistantSetup,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("assistant_setup_shortcut_${pageSource.name.lowercase()}"),
                    ) {
                        Text("Setup", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        return
    }

    val pageEntry = hub.history.firstOrNull { it.source == pageSource } ?: hub.latestEntry

    Surface(
        color = ClipperEmeraldSoft.copy(alpha = 0.45f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("assistant_right_hand_active_${pageSource.name.lowercase()}"),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Bolt, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Right-Hand AI: ${hub.activeModelTitle}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (hub.isBusy) {
                    IconButton(onClick = { AssistantWorkflowHub.cancelActiveRun() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = ClipperRose, modifier = Modifier.size(18.dp))
                    }
                } else if (contextUrl.startsWith("http")) {
                    OutlinedButton(
                        onClick = {
                            if (contextSummaryInput.isNotBlank()) {
                                AssistantWorkflowHub.runDirectPrompt(
                                    context = context,
                                    prompt = "Analyze this ${pageSource.label} item and suggest the best next automated step:\n$contextSummaryInput",
                                    source = pageSource,
                                    title = "${pageSource.label}: ${contextUrl.take(36)}",
                                    sourceUrl = contextUrl,
                                    discoveredLinks = listOf(contextUrl),
                                )
                            } else {
                                AssistantWorkflowHub.runAutomatedCrawlAndAnalyze(
                                    context = context,
                                    url = contextUrl,
                                    userGoal = "Summarize this URL and identify downloadable media or useful links.",
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("assistant_right_hand_run_${pageSource.name.lowercase()}"),
                    ) {
                        Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Auto-Analyze", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (hub.isBusy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ClipperIndigo)
                    Text(
                        text = hub.busyStage.ifBlank { "Running local ONNX inference..." },
                        style = MaterialTheme.typography.labelSmall,
                        color = ClipperIndigo,
                    )
                }
                if (hub.livePartialOutput.isNotBlank()) {
                    Text(
                        text = hub.livePartialOutput,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkObsidian,
                    )
                }
            } else if (pageEntry != null) {
                Text(
                    text = pageEntry.outputText,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkObsidian,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${pageEntry.source.label} • ${pageEntry.elapsedMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = InkSlate,
                    )
                    if (pageEntry.extractedLinks.isNotEmpty() && onSendUrlToDownloader != null && pageSource != WorkflowEventSource.FETCHER) {
                        OutlinedButton(
                            onClick = { onSendUrlToDownloader(pageEntry.extractedLinks.first()) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Send to Fetcher", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            } else {
                Text(
                    text = "Active & standing by. Any download, unshortened URL, or crawl here will automatically run through ${hub.activeModelTitle}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                )
            }
        }
    }
}
