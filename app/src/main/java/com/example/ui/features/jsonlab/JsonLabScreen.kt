package com.example.ui.features.jsonlab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
fun JsonLabScreen(
    viewModel: JsonLabViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("json_lab_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("json_lab_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.DataObject, contentDescription = null, tint = ClipperIndigo)
                            Column {
                                Text(
                                    text = "JSON Lab (simdjson • jq • gron • json_repair)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = "Repair broken LLM JSON, query with jq pipes, flatten with gron, and tape-scan payloads.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        JsonLabMode.entries.forEach { mode ->
                            ChoicePill(
                                text = mode.label,
                                selected = state.activeMode == mode,
                                onClick = { viewModel.selectMode(mode) },
                                accentColor = ClipperIndigo,
                                accentSoft = ClipperIndigoSoft,
                                tag = "json_lab_mode_${mode.name.lowercase(Locale.US)}",
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.jsonInput,
                        onValueChange = viewModel::updateJsonInput,
                        label = { Text("JSON Payload (raw, broken, or valid)") },
                        minLines = 5,
                        maxLines = 10,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("json_lab_input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperIndigo,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                    )

                    when (state.activeMode) {
                        JsonLabMode.REPAIR -> {
                            Button(
                                onClick = { viewModel.runRepair(applyToInput = true) },
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald, contentColor = StudioWhite),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("json_lab_repair_button"),
                            ) {
                                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Repair & Pretty-Format JSON (json_repair)")
                            }
                        }

                        JsonLabMode.JQ -> {
                            OutlinedTextField(
                                value = state.jqExpression,
                                onValueChange = viewModel::updateJqExpression,
                                label = { Text("jq Filter Expression") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("json_lab_jq_input"),
                                shape = RoundedCornerShape(12.dp),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(
                                    ".",
                                    "keys",
                                    ".items[] | .name",
                                    ".items[] | select(.active == true) | .name",
                                    ".items | length",
                                ).forEach { preset ->
                                    ChoicePill(
                                        text = preset,
                                        selected = state.jqExpression == preset,
                                        onClick = { viewModel.updateJqExpression(preset) },
                                        accentColor = ClipperCyan,
                                        accentSoft = ClipperCyanSoft,
                                    )
                                }
                            }
                            Button(
                                onClick = viewModel::runJqQuery,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("json_lab_jq_run_button"),
                            ) {
                                Icon(Icons.Outlined.FilterAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Run jq Pipe Filter")
                            }
                        }

                        JsonLabMode.GRON -> {
                            OutlinedTextField(
                                value = state.gronFilter,
                                onValueChange = viewModel::updateGronFilter,
                                label = { Text("Grep filter substring (optional)") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = InkMuted) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("json_lab_gron_filter_input"),
                                shape = RoundedCornerShape(12.dp),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = viewModel::runGronFlatten,
                                    colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("json_lab_gron_button"),
                                ) {
                                    Text("Flatten (gron)")
                                }
                                OutlinedButton(
                                    onClick = viewModel::runUngronReconstruct,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, ClipperEmerald),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("json_lab_ungron_button"),
                                ) {
                                    Text("Rebuild (--ungron)", color = ClipperEmerald)
                                }
                            }
                        }

                        JsonLabMode.BENCHMARK -> {
                            Button(
                                onClick = viewModel::runFastParseBenchmark,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperAmber, contentColor = StudioWhite),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("json_lab_benchmark_button"),
                            ) {
                                Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Run Structural Tape Scan (simdjson / orjson)")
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
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                color = InkObsidian,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            if (state.fixesApplied.isNotEmpty()) {
                item {
                    StudioCard {
                        Text(
                            text = "json_repair Diagnostics",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        state.fixesApplied.forEach { fix ->
                            Text(
                                text = "• $fix",
                                style = MaterialTheme.typography.bodySmall,
                                color = ClipperEmerald,
                            )
                        }
                    }
                }
            }

            state.benchmark?.let { bench ->
                item {
                    StudioCard {
                        Text(
                            text = "Structural Tape Scanner Telemetry",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TelemetryChip("Bytes", "${bench.byteSize}", ClipperIndigo, ClipperIndigoSoft)
                            TelemetryChip("Tokens", "${bench.structuralTokens}", ClipperCyan, ClipperCyanSoft)
                            TelemetryChip("Max Depth", "${bench.maxDepth}", ClipperAmber, ClipperAmberSoft)
                            TelemetryChip("Objects", "${bench.objectCount}", ClipperEmerald, ClipperEmeraldSoft)
                            TelemetryChip("Arrays", "${bench.arrayCount}", ClipperIndigo, ClipperIndigoSoft)
                            TelemetryChip("Minified", "${bench.minifiedSize} B", ClipperCyan, ClipperCyanSoft)
                        }
                    }
                }
            }

            if (state.outputText.isNotBlank()) {
                item {
                    StudioCard(containerColor = InkObsidian, borderColor = InkObsidian) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Output",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                color = ClipperCyan,
                            )
                            OutlinedButton(
                                onClick = { clipboard.setText(AnnotatedString(state.outputText)) },
                                border = BorderStroke(1.dp, StudioWhite.copy(alpha = 0.25f)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("json_lab_copy_output_button"),
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = StudioWhite, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy", color = StudioWhite, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(
                            text = state.outputText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            color = StudioSnow,
                            modifier = Modifier.testTag("json_lab_output_text"),
                        )
                    }
                }
            }
        }
    }
}
