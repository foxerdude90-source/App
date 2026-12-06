package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.llm.LocalOllamaClient
import com.example.core.llm.OllamaPullProgress
import com.example.core.llm.OllamaServerStatus
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperCyan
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
import kotlinx.coroutines.launch

/**
 * Reusable Local Ollama Server & Model Manager card shared between
 * **Auto-Step Crawler** and **Local Personal Assistant**.
 *
 * Lets users:
 *  1. Start local Ollama server (launches Termux + copies 1-line `ollama serve` command).
 *  2. Check server status (`GET /api/tags`) and discover installed local models.
 *  3. Download (pull) lightweight open-source models (`POST /api/pull`) with live progress.
 *  4. Pick which local model to run (strictly loopback/LAN — zero cloud API keys).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalOllamaManagerCard(
    endpoint: String,
    selectedModel: String,
    onEndpointChange: (String) -> Unit,
    onModelSelected: (String) -> Unit,
    onServerStatusChanged: ((OllamaServerStatus) -> Unit)? = null,
    testTagPrefix: String = "ollama",
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var serverStatus by remember { mutableStateOf<OllamaServerStatus?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var modelToPull by remember { mutableStateOf(selectedModel.ifBlank { "qwen2.5:0.5b" }) }
    var pullProgress by remember { mutableStateOf<OllamaPullProgress?>(null) }
    var isPulling by remember { mutableStateOf(false) }
    var helperMessage by remember { mutableStateOf<String?>(null) }

    fun runCheckServer() {
        if (isChecking) return
        scope.launch {
            isChecking = true
            val st = LocalOllamaClient.checkServer(endpoint)
            serverStatus = st
            onServerStatusChanged?.invoke(st)
            if (st.models.isNotEmpty() && st.models.none { it.name == selectedModel }) {
                onModelSelected(st.models.first().name)
            }
            isChecking = false
        }
    }

    fun runPullModel(modelTag: String) {
        if (isPulling) return
        val clean = modelTag.trim()
        if (clean.isBlank()) return
        scope.launch {
            isPulling = true
            pullProgress = OllamaPullProgress(clean, "Connecting to local Ollama...")
            val finalState = LocalOllamaClient.pullModel(endpoint, clean) { prog ->
                pullProgress = prog
            }
            isPulling = false
            if (finalState.error == null) {
                onModelSelected(clean)
                runCheckServer()
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StudioSnow,
        border = BorderStroke(
            1.dp,
            if (serverStatus?.isOnline == true) ClipperEmerald.copy(alpha = 0.45f) else StudioBorder,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    Icon(Icons.Outlined.Memory, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Local Ollama Server & Models",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                }
                val isOnline = serverStatus?.isOnline == true
                Surface(
                    color = if (isOnline) ClipperEmeraldSoft else ClipperAmberSoft,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = if (isOnline) "ONLINE" else "OFFLINE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (isOnline) ClipperEmerald else ClipperAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            OutlinedTextField(
                value = endpoint,
                onValueChange = onEndpointChange,
                label = { Text("Local Ollama Endpoint (127.0.0.1:11434 or LAN)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_endpoint_input"),
            )

            // Start Server (Termux) + Check Server Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(LocalOllamaClient.TERMUX_START_COMMAND))
                        val (_, msg) = LocalOllamaClient.launchLocalOllamaHostApp(context)
                        helperMessage = msg
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("${testTagPrefix}_start_server_button"),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start Server", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { runCheckServer() },
                    enabled = !isChecking,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ClipperEmerald),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("${testTagPrefix}_check_server_button"),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isChecking) "Checking..." else "Check Server",
                        color = ClipperEmerald,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            // 1-Tap Copy Start Command & Optional Termux Link
            Surface(
                color = StudioWhite,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(0.75.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "On-Device Termux / Local Ollama Command:",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = InkSlate,
                    )
                    Text(
                        text = LocalOllamaClient.TERMUX_START_COMMAND,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = InkObsidian,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(LocalOllamaClient.TERMUX_START_COMMAND))
                                helperMessage = "Copied Termux Ollama start command to clipboard."
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy Cmd", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { LocalOllamaClient.openTermuxDownloadPage(context) },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Get Termux", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Installed Models (or Recommended Models) Picker
            val installedNames = serverStatus?.models?.map { it.name }.orEmpty()
            val selectableModels = (installedNames + LocalOllamaClient.recommendedLightweightModels.map { it.first }).distinct()
            Text(
                text = if (installedNames.isNotEmpty()) "Installed & Recommended Local Models" else "Recommended Lightweight Models",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = InkObsidian,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                selectableModels.forEach { m ->
                    val isInstalled = m in installedNames
                    FilterChip(
                        selected = selectedModel == m,
                        onClick = {
                            onModelSelected(m)
                            modelToPull = m
                        },
                        label = {
                            Text(if (isInstalled) "✓ $m" else m, style = MaterialTheme.typography.labelSmall)
                        },
                    )
                }
            }

            // Download / Pull Model Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = modelToPull,
                    onValueChange = { modelToPull = it },
                    label = { Text("Model tag to download") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${testTagPrefix}_pull_model_input"),
                )
                Button(
                    onClick = { runPullModel(modelToPull) },
                    enabled = !isPulling && modelToPull.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan, contentColor = StudioWhite),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("${testTagPrefix}_pull_model_button"),
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPulling) "Pulling..." else "Pull", maxLines = 1)
                }
            }

            pullProgress?.let { prog ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isPulling) {
                        if (prog.totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { prog.fraction },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = ClipperCyan,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp), color = ClipperCyan)
                        }
                    }
                    val pctText = if (prog.totalBytes > 0L) " (${(prog.fraction * 100).toInt()}%)" else ""
                    Text(
                        text = "${prog.model}: ${prog.status}$pctText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = if (prog.error != null) ClipperRose else ClipperEmerald,
                    )
                }
            }

            val statusLine = helperMessage ?: serverStatus?.message
            if (!statusLine.isNullOrBlank()) {
                Surface(
                    color = if (serverStatus?.isOnline == true) ClipperEmeraldSoft else ClipperIndigoSoft,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = InkObsidian,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}
