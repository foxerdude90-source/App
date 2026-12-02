package com.example.ui.features.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.media.MediaStoreSaver
import com.example.core.voice.AudioBitDepth
import com.example.core.voice.GithubVoiceModelCatalog
import com.example.core.voice.PhrasingStyle
import com.example.core.voice.StudioRoomPreset
import com.example.core.voice.VoiceCategory
import com.example.core.voice.VoiceEngineBackend
import com.example.core.voice.VoiceEngineFilter
import com.example.ui.components.ChoicePill
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBanner
import com.example.ui.components.TelemetryChip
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
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceScreen(
    viewModel: VoiceViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.cloneFromAudioUri(uri)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.startMicCloneRecording()
        }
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
                .widthIn(max = 740.dp)
                .testTag("voice_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionHeader(
                    title = stringResource(R.string.voice_title),
                    subtitle = stringResource(R.string.voice_subtitle),
                    accentColor = ClipperMagenta,
                )
            }

            // Neural Voice Library Card (Edge-TTS, Kokoro-82M, Piper VITS, XTTS-v2, Chatterbox, Cloned)
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Neural Voice Library (${state.voices.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        TelemetryChip(
                            label = state.selectedVoice.engine.shortLabel,
                            value = state.selectedVoice.name,
                            accentColor = ClipperMagenta,
                            containerColor = ClipperMagentaSoft,
                        )
                    }

                    // Engine Filter Row
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(VoiceEngineFilter.entries) { engineFilter ->
                            ChoicePill(
                                text = engineFilter.label,
                                selected = state.selectedEngineFilter == engineFilter,
                                onClick = { viewModel.selectEngineFilter(engineFilter) },
                                accentColor = ClipperIndigo,
                                accentSoft = ClipperIndigoSoft,
                                tag = "voice_engine_${engineFilter.name.lowercase(Locale.US)}",
                            )
                        }
                    }

                    // Voice Style / Category Row
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(VoiceCategory.entries) { cat ->
                            ChoicePill(
                                text = cat.label,
                                selected = state.selectedCategory == cat,
                                onClick = { viewModel.selectCategory(cat) },
                                accentColor = ClipperMagenta,
                                accentSoft = ClipperMagentaSoft,
                                tag = "voice_cat_${cat.name.lowercase(Locale.US)}",
                            )
                        }
                    }

                    val displayed = state.filteredVoices
                    if (displayed.isEmpty()) {
                        Text(
                            text = "No voices match this engine & category filter. Switch back to All or record a cloned voice below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(displayed, key = { it.id }) { voice ->
                                val isReady = when (voice.engine) {
                                    VoiceEngineBackend.KOKORO_LOCAL ->
                                        state.installedPackIds.contains(GithubVoiceModelCatalog.KOKORO_FP32_PACK_ID) ||
                                            state.installedPackIds.contains(GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID)
                                    VoiceEngineBackend.PIPER_LOCAL ->
                                        voice.modelPackId != null && state.installedPackIds.contains(voice.modelPackId)
                                    else -> true
                                }
                                VoiceProfileCard(
                                    voice = voice,
                                    selected = voice.id == state.selectedVoiceId,
                                    isLocalModelReady = isReady,
                                    onClick = { viewModel.selectVoice(voice.id) },
                                )
                            }
                        }
                    }

                    // Active Engine Quality & Uncompressed PCM Badge
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TelemetryChip(
                            label = "Engine",
                            value = state.selectedVoice.engine.badgeLabel,
                            accentColor = ClipperIndigo,
                            containerColor = ClipperIndigoSoft,
                        )
                        TelemetryChip(
                            label = "Output",
                            value = "${state.params.bitDepth.bitsPerSample}-bit PCM • 0% Compression",
                            accentColor = ClipperEmerald,
                            containerColor = ClipperEmeraldSoft,
                        )
                    }
                }
            }

            // Open-Source Offline Neural Models Manager (GitHub Releases: Kokoro-82M & Piper VITS)
            if (state.modelPacks.isNotEmpty()) {
                item {
                    OpenSourceModelsCard(
                        modelPacks = state.modelPacks,
                        expanded = state.showModelsDrawer,
                        onToggleExpanded = viewModel::toggleModelsDrawer,
                        onDownloadPack = viewModel::downloadModelPack,
                        onCancelDownload = viewModel::cancelModelPackDownload,
                        onDeletePack = viewModel::deleteModelPack,
                    )
                }
            }

            // Script Composer & Phrasing Card
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Script & Phrasing",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        Text(
                            text = "${state.scriptText.length} chars",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkSlate,
                        )
                    }

                    OutlinedTextField(
                        value = state.scriptText,
                        onValueChange = viewModel::updateScript,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_script_input"),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("Type or paste your narration script here...", color = InkMuted) },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperIndigo,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                    )

                    Text(
                        text = "Sentence Pause Cadence",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkSlate,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhrasingStyle.entries.forEach { style ->
                            ChoicePill(
                                text = style.label,
                                selected = state.params.phrasing == style,
                                onClick = { viewModel.selectPhrasing(style) },
                                tag = "voice_phrasing_${style.name.lowercase(Locale.US)}",
                            )
                        }
                    }
                }
            }

            // Generate Primary CTA Button (right below script for fast studio workflow!)
            if (state.isGenerating) {
                item {
                    StudioProgressBanner(
                        label = state.generationStatusLabel.ifBlank {
                            "Synthesizing ${state.selectedVoice.name} (uncompressed PCM)..."
                        },
                        progress = state.generationProgress,
                    )
                }
            }

            state.errorMessage?.let { err ->
                item {
                    StudioCard(
                        containerColor = ClipperRoseSoft,
                        borderColor = ClipperRose.copy(alpha = 0.30f),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                            Text(err, style = MaterialTheme.typography.bodyMedium, color = InkObsidian)
                        }
                    }
                }
            }

            item {
                val needsLocalDownload =
                    state.selectedVoice.engine.requiresModelDownload && !state.isSelectedVoiceReadyLocally
                Button(
                    onClick = viewModel::generateVoice,
                    enabled = !state.isGenerating && !state.isRecordingMic && state.scriptText.isNotBlank(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (needsLocalDownload) ClipperCyan else ClipperIndigo,
                        contentColor = StudioWhite,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("voice_generate_button"),
                ) {
                    Icon(
                        imageVector = if (needsLocalDownload) Icons.Outlined.CloudDownload else Icons.Outlined.RecordVoiceOver,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (needsLocalDownload) {
                            "Download ${state.selectedVoice.engine.shortLabel} Model Pack"
                        } else {
                            "Generate Uncompressed Voice (${state.selectedVoice.name})"
                        },
                    )
                }
            }

            // Generated Uncompressed Audio Waveform Player & WAV Export Card
            if (state.generatedWavFile != null && state.generatedWaveform.isNotEmpty()) {
                item {
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    color = ClipperIndigo,
                                    shape = CircleShape,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    IconButton(
                                        onClick = viewModel::togglePlayback,
                                        modifier = Modifier.testTag("voice_play_pause_button"),
                                    ) {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                                            tint = StudioWhite,
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "${state.selectedVoice.name} • ${state.generatedBitsPerSample}-bit PCM WAV",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkObsidian,
                                    )
                                    Text(
                                        text = "${MediaStoreSaver.formatDurationMs(state.generatedDurationMs)} • ${state.generatedSampleRateHz / 1000.0} kHz • Uncompressed",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = InkSlate,
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = viewModel::exportWavToDevice,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, StudioBorder),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("voice_save_wav_button"),
                            ) {
                                Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save WAV")
                            }
                        }

                        // Real 64-bar RMS Waveform Canvas
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(StudioSnow)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            val bars = state.generatedWaveform
                            if (bars.isEmpty()) return@Canvas
                            val slotW = size.width / bars.size
                            val barW = (slotW * 0.62f).coerceAtLeast(2f)
                            val playedCount = (bars.size * state.playbackProgress).toInt()
                            bars.forEachIndexed { idx, amp ->
                                val barH = (amp.coerceIn(0.08f, 1f) * size.height).coerceAtLeast(4f)
                                val top = (size.height - barH) / 2f
                                val x = idx * slotW + (slotW - barW) / 2f
                                drawRoundRect(
                                    color = if (idx <= playedCount && state.isPlaying) ClipperIndigo else ClipperIndigo.copy(alpha = 0.30f),
                                    topLeft = Offset(x, top),
                                    size = Size(barW, barH),
                                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                                )
                            }
                        }
                    }
                }
            }

            state.savedResult?.let { saved ->
                item {
                    StudioCard(
                        containerColor = ClipperEmeraldSoft,
                        borderColor = ClipperEmerald.copy(alpha = 0.35f),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald)
                            Column {
                                Text("Saved ${saved.displayName}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${saved.locationLabel} • ${MediaStoreSaver.formatByteSize(saved.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = ClipperEmerald,
                                )
                            }
                        }
                    }
                }
            }

            // Uncompressed PCM Quality & Voice Tuning Controls Card
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Uncompressed PCM & Voice Engineering",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        IconButton(
                            onClick = viewModel::resetControls,
                            modifier = Modifier.testTag("voice_reset_controls_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.action_reset),
                                tint = InkSlate,
                            )
                        }
                    }

                    Text(
                        text = "Uncompressed WAV Bit Depth (0% Lossy Compression)",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkSlate,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioBitDepth.entries.forEach { depth ->
                            ChoicePill(
                                text = depth.label,
                                selected = state.params.bitDepth == depth,
                                onClick = { viewModel.selectBitDepth(depth) },
                                accentColor = ClipperEmerald,
                                accentSoft = ClipperEmeraldSoft,
                                tag = "voice_bitdepth_${depth.bitsPerSample}",
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bit-Transparent Neural Pass-Through",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkObsidian,
                            )
                            Text(
                                text = "Zero dynamic compression, zero auto-EQ coloration — pure raw neural PCM.",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                        Switch(
                            checked = state.params.pureUncompressedMode,
                            onCheckedChange = viewModel::togglePureUncompressedMode,
                            modifier = Modifier.testTag("voice_pure_uncompressed_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = StudioWhite,
                                checkedTrackColor = ClipperEmerald,
                            ),
                        )
                    }

                    VoiceTuningSlider(
                        label = "Speed",
                        valueText = String.format(Locale.US, "%.2f×", state.params.speed),
                        value = state.params.speed,
                        range = 0.60f..1.60f,
                        onValueChange = viewModel::updateSpeed,
                    )
                    VoiceTuningSlider(
                        label = "Pitch Shift",
                        valueText = String.format(Locale.US, "%+.1f st", state.params.pitchSemitones),
                        value = state.params.pitchSemitones,
                        range = -6f..6f,
                        onValueChange = viewModel::updatePitch,
                    )
                    VoiceTuningSlider(
                        label = "Stability / Reliability",
                        valueText = "${(state.params.stability * 100f).roundToInt()}%",
                        value = state.params.stability,
                        range = 0f..1f,
                        onValueChange = viewModel::updateStability,
                    )
                    VoiceTuningSlider(
                        label = "Clarity EQ Trim (50% = Flat)",
                        valueText = "${(state.params.clarityBoost * 100f).roundToInt()}%",
                        value = state.params.clarityBoost,
                        range = 0f..1f,
                        onValueChange = viewModel::updateClarity,
                    )
                    VoiceTuningSlider(
                        label = "Expressive Style / Exaggeration",
                        valueText = "${(state.params.styleExaggeration * 100f).roundToInt()}%",
                        value = state.params.styleExaggeration,
                        range = 0f..1f,
                        onValueChange = viewModel::updateStyle,
                    )

                    Text(
                        text = "Studio Acoustics",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkSlate,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioRoomPreset.entries.forEach { room ->
                            ChoicePill(
                                text = room.label,
                                selected = state.params.roomPreset == room,
                                onClick = { viewModel.selectRoom(room) },
                                accentColor = ClipperCyan,
                                accentSoft = ClipperCyanSoft,
                                tag = "voice_room_${room.name.lowercase(Locale.US)}",
                            )
                        }
                    }
                }
            }

            // Real Voice Cloning Reference Capture Card (Mic + Audio Upload)
            item {
                StudioCard {
                    Column {
                        Text(
                            text = "Voice Reference & Acoustic Cloning",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkObsidian,
                        )
                        Text(
                            text = "Captures an uncompressed 24 kHz reference WAV for XTTS-v2/Chatterbox zero-shot cloning and extracts pitch/timbre for instant neural matching.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                    }

                    OutlinedTextField(
                        value = state.cloneNameInput,
                        onValueChange = viewModel::updateCloneName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_clone_name_input"),
                        placeholder = { Text("Voice name (e.g., My Studio Voice)", color = InkMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperMagenta,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                if (state.isRecordingMic) {
                                    viewModel.stopMicRecordingAndClone()
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        viewModel.startMicCloneRecording()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            enabled = !state.isAnalyzingClone && !state.isGenerating,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isRecordingMic) ClipperRose else ClipperMagenta,
                                contentColor = StudioWhite,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("voice_clone_mic_button"),
                        ) {
                            Icon(
                                imageVector = if (state.isRecordingMic) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isRecordingMic) "Stop (${state.micElapsedSec}s)" else "Record Mic")
                        }

                        OutlinedButton(
                            onClick = { audioFilePicker.launch(arrayOf("audio/*")) },
                            enabled = !state.isRecordingMic && !state.isAnalyzingClone && !state.isGenerating,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("voice_clone_upload_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AudioFile,
                                contentDescription = null,
                                tint = ClipperIndigo,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Upload Audio")
                        }
                    }

                    if (state.isRecordingMic) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Recording uncompressed 24 kHz PCM... speak naturally for 4–8 seconds then tap Stop.",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClipperRose,
                            )
                            LinearProgressIndicator(
                                progress = { state.micLevel.coerceIn(0.05f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = ClipperRose,
                                trackColor = ClipperRoseSoft,
                            )
                        }
                    }

                    if (state.isAnalyzingClone) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ClipperMagenta,
                            )
                            Text(
                                text = "Saving uncompressed reference WAV & extracting F0/timbre...",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                    }

                    state.lastCloneAnalysis?.let { dna ->
                        Surface(
                            color = ClipperMagentaSoft.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.75.dp, ClipperMagenta.copy(alpha = 0.25f)),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Voice Reference Saved • ${dna.voiceDescriptor}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ClipperMagenta,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    TelemetryChip("Pitch", "${dna.fundamentalHz.roundToInt()} Hz", ClipperMagenta, StudioWhite)
                                    TelemetryChip("Warmth", "${(dna.lowEnergyRatio * 100).roundToInt()}%", InkObsidian, StudioWhite)
                                    TelemetryChip("Presence", "${(dna.midEnergyRatio * 100).roundToInt()}%", InkObsidian, StudioWhite)
                                    TelemetryChip("Air", "${(dna.highEnergyRatio * 100).roundToInt()}%", InkObsidian, StudioWhite)
                                }
                            }
                        }
                    }
                }
            }

            // Open-Source Voice Cloning LLMs (Qwen3-TTS, Chatterbox Turbo, OpenVoice v2, CosyVoice 3)
            item {
                VoiceCloningLlmControlsCard(
                    params = state.params,
                    onSelectQwenParamSize = viewModel::selectQwenParamSize,
                    onToggleChatterboxTurbo = viewModel::setChatterboxTurboMode,
                    onSelectCloneEmotion = viewModel::selectCloneEmotion,
                    onSelectCloneLanguage = viewModel::selectCloneLanguage,
                    onSelectOpenVoiceAccent = viewModel::selectOpenVoiceAccent,
                    onUpdateOpenVoiceRhythm = viewModel::updateOpenVoiceRhythm,
                )
            }

            // Optional Self-Hosted GPU Cloning Server Endpoints
            item {
                SelfHostedCloneServerCard(
                    qwen3ServerUrl = state.qwen3ServerUrl,
                    chatterboxServerUrl = state.chatterboxServerUrl,
                    openVoiceServerUrl = state.openVoiceServerUrl,
                    cosyVoiceServerUrl = state.cosyVoiceServerUrl,
                    xttsServerUrl = state.xttsServerUrl,
                    activeReferenceLabel = state.activeReferenceLabel,
                    onQwen3UrlChange = viewModel::updateQwen3ServerUrl,
                    onChatterboxUrlChange = viewModel::updateChatterboxServerUrl,
                    onOpenVoiceUrlChange = viewModel::updateOpenVoiceServerUrl,
                    onCosyVoiceUrlChange = viewModel::updateCosyVoiceServerUrl,
                    onXttsUrlChange = viewModel::updateXttsServerUrl,
                )
            }
        }
    }
}
