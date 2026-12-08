package com.example.ui.features.workflow

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.workflow.TemporalFirecrawlEngine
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
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.ClipperRoseSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun WorkflowEngineScreen(
    viewModel: WorkflowEngineViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("workflow_engine_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("workflow_engine_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                StudioCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = ClipperIndigo)
                        Column {
                            Text(
                                text = "Temporal Durable Workflows & Firecrawl",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "Extract web pages into clean LLM-ready Markdown and execute crash-safe checkpointed pipelines with retries.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::updateUrlInput,
                        label = { Text("Target Webpage URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("workflow_firecrawl_url_input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperIndigo,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                    )

                    OutlinedTextField(
                        value = state.firecrawlEndpoint,
                        onValueChange = viewModel::updateFirecrawlEndpoint,
                        label = { Text("Optional Self-Hosted Firecrawl URL (e.g. http://192.168.1.5:3002)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::runQuickFirecrawlScrape,
                            enabled = !state.isRunning && state.urlInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ClipperAmber),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("workflow_firecrawl_scrape_button"),
                        ) {
                            Icon(Icons.Outlined.LocalFireDepartment, contentDescription = null, tint = ClipperAmber, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Firecrawl MD", color = InkObsidian, maxLines = 1)
                        }

                        Button(
                            onClick = viewModel::runNewDurableWorkflow,
                            enabled = !state.isRunning && state.urlInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("workflow_run_durable_button"),
                        ) {
                            if (state.isRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = StudioWhite)
                                Spacer(Modifier.width(6.dp))
                                Text("Running...")
                            } else {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Run Temporal Pipeline", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    state.statusBanner?.let { banner ->
                        Surface(
                            color = ClipperEmeraldSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = banner,
                                style = MaterialTheme.typography.labelMedium,
                                color = InkObsidian,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    state.errorMessage?.let { err ->
                        Surface(
                            color = ClipperRoseSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = ClipperRose,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            state.activeWorkflow?.let { wf ->
                item {
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Active Checkpoint • ${wf.workflowId}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = wf.targetUrl,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = InkSlate,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TelemetryChip(
                                label = "Steps",
                                value = "${wf.completedCount}/${wf.steps.size}",
                                accentColor = if (wf.isComplete) ClipperEmerald else ClipperAmber,
                                containerColor = if (wf.isComplete) ClipperEmeraldSoft else ClipperAmberSoft,
                            )
                        }

                        wf.steps.forEach { step ->
                            val (statusColor, statusBg, statusIcon) = when (step.status) {
                                TemporalFirecrawlEngine.StepStatus.COMPLETED -> Triple(ClipperEmerald, ClipperEmeraldSoft, Icons.Outlined.CheckCircle)
                                TemporalFirecrawlEngine.StepStatus.FAILED -> Triple(ClipperRose, ClipperRoseSoft, Icons.Outlined.ErrorOutline)
                                TemporalFirecrawlEngine.StepStatus.RUNNING,
                                TemporalFirecrawlEngine.StepStatus.RETRYING -> Triple(ClipperAmber, ClipperAmberSoft, Icons.Outlined.Replay)
                                TemporalFirecrawlEngine.StepStatus.PENDING -> Triple(InkSlate, StudioSnow, Icons.Outlined.Schedule)
                            }
                            Surface(
                                color = statusBg.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(0.75.dp, statusColor.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = step.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = InkObsidian,
                                        )
                                        val detail = step.errorMessage ?: step.outputSummary.ifBlank { step.status.name }
                                        Text(
                                            text = "${step.status.name} (attempt ${step.attempts}/${step.maxRetries}) • $detail",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = InkSlate,
                                        )
                                    }
                                }
                            }
                        }

                        if (!wf.isComplete) {
                            OutlinedButton(
                                onClick = { viewModel.resumeWorkflow(wf) },
                                enabled = !state.isRunning,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, ClipperEmerald),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .testTag("workflow_resume_button"),
                            ) {
                                Icon(Icons.Outlined.Replay, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Resume From Last Durable Checkpoint", color = ClipperEmerald)
                            }
                        }

                        if (wf.markdownOutput.isNotBlank()) {
                            Surface(
                                color = InkObsidian,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Extracted Markdown Preview",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                            color = ClipperCyan,
                                        )
                                        IconButton(
                                            onClick = { clipboard.setText(AnnotatedString(wf.markdownOutput)) },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Markdown", tint = StudioWhite, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Text(
                                        text = wf.markdownOutput.take(1200),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                        color = StudioSnow,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            state.quickScrapeResult?.let { scrape ->
                item {
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Firecrawl Markdown Output",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            TelemetryChip("Words", "${scrape.wordCount}", ClipperAmber, ClipperAmberSoft)
                        }
                        Text(
                            text = scrape.markdown.take(1400),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            color = InkSlate,
                        )
                    }
                }
            }

            if (state.savedWorkflows.isNotEmpty()) {
                item {
                    StudioCard {
                        Text(
                            text = "Persisted Temporal Checkpoints (${state.savedWorkflows.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        state.savedWorkflows.forEach { wf ->
                            Surface(
                                color = if (wf.workflowId == state.activeWorkflow?.workflowId) ClipperIndigoSoft else StudioSnow,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(0.75.dp, StudioBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.selectWorkflow(wf) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${wf.workflowId} • ${wf.completedCount}/${wf.steps.size} steps",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                            color = InkObsidian,
                                        )
                                        Text(
                                            text = wf.targetUrl,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkSlate,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = { viewModel.deleteWorkflow(wf.workflowId) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete workflow", tint = ClipperRose)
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
