package com.example.ui.features.voice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.media.MediaStoreSaver
import com.example.core.voice.CloneEmotionStyle
import com.example.core.voice.CloneLanguageCatalog
import com.example.core.voice.ModelPackStatus
import com.example.core.voice.OpenVoiceAccentPreset
import com.example.core.voice.Qwen3ParamSize
import com.example.core.voice.VoiceEngineBackend
import com.example.core.voice.VoiceGenerationParams
import com.example.core.voice.VoiceProfile
import com.example.ui.components.ChoicePill
import com.example.ui.components.StudioCard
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
fun OpenSourceModelsCard(
    modelPacks: List<ModelPackStatus>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onDownloadPack: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeletePack: (String) -> Unit,
) {
    val installedCount = modelPacks.count { it.isInstalled }
    StudioCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_models_header")
                .clickable(onClick = onToggleExpanded),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = ClipperIndigo,
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        text = "Open-Source Offline Models (GitHub)",
                        style = MaterialTheme.typography.titleSmall,
                        color = InkObsidian,
                    )
                    Text(
                        text = "Kokoro-82M & Piper VITS via sherpa-onnx • $installedCount/${modelPacks.size} installed",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "Collapse models" else "Expand models",
                tint = InkSlate,
            )
        }

        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                modelPacks.forEach { status ->
                    ModelPackRow(
                        status = status,
                        onDownload = { onDownloadPack(status.pack.id) },
                        onCancel = { onCancelDownload(status.pack.id) },
                        onDelete = { onDeletePack(status.pack.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPackRow(
    status: ModelPackStatus,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val pack = status.pack
    val accent = if (pack.backend == VoiceEngineBackend.KOKORO_LOCAL) ClipperIndigo else ClipperCyan
    val accentSoft = if (pack.backend == VoiceEngineBackend.KOKORO_LOCAL) ClipperIndigoSoft else ClipperCyanSoft

    Surface(
        color = StudioSnow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (status.isInstalled) 1.dp else 0.75.dp,
            color = if (status.isInstalled) ClipperEmerald.copy(alpha = 0.45f) else StudioBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${pack.repoName} • ${pack.license} • ~${pack.estimatedSizeMb} MB",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = InkSlate,
                    )
                }

                when {
                    status.isDownloading -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("voice_model_cancel_${pack.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Cancel download",
                                tint = ClipperRose,
                            )
                        }
                    }
                    status.isInstalled -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = "Installed",
                                tint = ClipperEmerald,
                                modifier = Modifier.size(18.dp),
                            )
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier.testTag("voice_model_delete_${pack.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete model pack",
                                    tint = InkMuted,
                                )
                            }
                        }
                    }
                    else -> {
                        Button(
                            onClick = onDownload,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = StudioWhite,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("voice_model_download_${pack.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Download", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            Text(
                text = pack.description,
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TelemetryChip(
                    label = "PCM",
                    value = "${pack.nativeSampleRateHz / 1000.0} kHz",
                    accentColor = accent,
                    containerColor = accentSoft,
                )
                if (status.isInstalled && status.installedSizeBytes > 0L) {
                    TelemetryChip(
                        label = "Installed",
                        value = MediaStoreSaver.formatByteSize(status.installedSizeBytes),
                        accentColor = ClipperEmerald,
                        containerColor = ClipperEmeraldSoft,
                    )
                }
            }

            if (status.isDownloading) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = status.statusText ?: "Downloading from GitHub...",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = accent,
                    )
                    LinearProgressIndicator(
                        progress = { status.downloadProgress.coerceIn(0.02f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = accent,
                        trackColor = accentSoft,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceCloningLlmControlsCard(
    params: VoiceGenerationParams,
    onSelectQwenParamSize: (Qwen3ParamSize) -> Unit,
    onToggleChatterboxTurbo: (Boolean) -> Unit,
    onSelectCloneEmotion: (CloneEmotionStyle) -> Unit,
    onSelectCloneLanguage: (String) -> Unit,
    onSelectOpenVoiceAccent: (OpenVoiceAccentPreset) -> Unit,
    onUpdateOpenVoiceRhythm: (Float) -> Unit,
) {
    StudioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = ClipperMagenta,
                modifier = Modifier.size(20.dp),
            )
            Column {
                Text(
                    text = "Open-Source Voice Cloning LLMs (Qwen3-TTS, Chatterbox Turbo, OpenVoice v2, CosyVoice 3)",
                    style = MaterialTheme.typography.titleSmall,
                    color = InkObsidian,
                )
                Text(
                    text = "Configure 1.7B/0.6B parameter size, 23-language cross-lingual cloning, emotional expression, accent & rhythm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                )
            }
        }

        // 1. Qwen3-TTS (Apache 2.0 • 1.7B & 0.6B • 3-second voice cloning • pip install -U qwen-tts)
        Text(
            text = "Qwen3-TTS Parameter Size (Apache 2.0 • 3s Clone • pip install -U qwen-tts)",
            style = MaterialTheme.typography.labelLarge,
            color = InkObsidian,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(Qwen3ParamSize.entries) { size ->
                ChoicePill(
                    text = "${size.label} (${size.vramHint})",
                    selected = params.qwenParamSize == size,
                    onClick = { onSelectQwenParamSize(size) },
                    accentColor = ClipperMagenta,
                    accentSoft = ClipperMagentaSoft,
                    tag = "voice_qwen_size_${size.paramTag}",
                )
            }
        }

        // 2. Chatterbox Turbo Emotional Expression Controls (MIT License • 23 Languages)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Chatterbox Turbo & OpenVoice Emotional Expression",
                style = MaterialTheme.typography.labelLarge,
                color = InkObsidian,
            )
            ChoicePill(
                text = if (params.chatterboxTurboMode) "Turbo Mode: ON" else "Standard Mode",
                selected = params.chatterboxTurboMode,
                onClick = { onToggleChatterboxTurbo(!params.chatterboxTurboMode) },
                accentColor = ClipperEmerald,
                accentSoft = ClipperEmeraldSoft,
                tag = "voice_chatterbox_turbo_pill",
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(CloneEmotionStyle.entries) { emo ->
                ChoicePill(
                    text = emo.label,
                    selected = params.cloneEmotion == emo,
                    onClick = { onSelectCloneEmotion(emo) },
                    accentColor = ClipperMagenta,
                    accentSoft = ClipperMagentaSoft,
                    tag = "voice_clone_emotion_${emo.apiTag}",
                )
            }
        }

        // 3. 23-Language Cross-Lingual Cloning Selector (Chatterbox / OpenVoice / CosyVoice 3 / Qwen3-TTS)
        Text(
            text = "Cross-Lingual Cloning Language (23 Languages)",
            style = MaterialTheme.typography.labelLarge,
            color = InkObsidian,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(CloneLanguageCatalog.languages23, key = { it.first }) { (code, name) ->
                ChoicePill(
                    text = "$name (${code.uppercase(Locale.US)})",
                    selected = params.cloneLanguageCode == code,
                    onClick = { onSelectCloneLanguage(code) },
                    accentColor = ClipperIndigo,
                    accentSoft = ClipperIndigoSoft,
                    tag = "voice_clone_lang_$code",
                )
            }
        }

        // 4. OpenVoice v2 (MyShell AI • MIT License) Accent & Rhythm Controls
        Text(
            text = "OpenVoice v2 Tone-Color Accent & Rhythm (MyShell AI • MIT)",
            style = MaterialTheme.typography.labelLarge,
            color = InkObsidian,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(OpenVoiceAccentPreset.entries) { acc ->
                ChoicePill(
                    text = acc.label,
                    selected = params.openVoiceAccent == acc,
                    onClick = { onSelectOpenVoiceAccent(acc) },
                    accentColor = ClipperCyan,
                    accentSoft = ClipperCyanSoft,
                    tag = "voice_openvoice_accent_${acc.apiTag.lowercase(Locale.US)}",
                )
            }
        }
        VoiceTuningSlider(
            label = "OpenVoice Rhythm Cadence",
            valueText = String.format(Locale.US, "%.2f×", params.openVoiceRhythm),
            value = params.openVoiceRhythm,
            range = 0.75f..1.35f,
            onValueChange = onUpdateOpenVoiceRhythm,
        )
    }
}

@Composable
fun SelfHostedCloneServerCard(
    qwen3ServerUrl: String,
    chatterboxServerUrl: String,
    openVoiceServerUrl: String,
    cosyVoiceServerUrl: String,
    xttsServerUrl: String,
    activeReferenceLabel: String?,
    onQwen3UrlChange: (String) -> Unit,
    onChatterboxUrlChange: (String) -> Unit,
    onOpenVoiceUrlChange: (String) -> Unit,
    onCosyVoiceUrlChange: (String) -> Unit,
    onXttsUrlChange: (String) -> Unit,
) {
    StudioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Dns,
                contentDescription = null,
                tint = ClipperMagenta,
                modifier = Modifier.size(20.dp),
            )
            Column {
                Text(
                    text = "Self-Hosted Clone Servers (Qwen3-TTS, Chatterbox, OpenVoice, CosyVoice 3, XTTS-v2)",
                    style = MaterialTheme.typography.titleSmall,
                    color = InkObsidian,
                )
                Text(
                    text = "Leave blank for instant On-Device Reference Matching, or enter your LAN/GPU server URL to stream uncompressed WAV.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                )
            }
        }

        OutlinedTextField(
            value = qwen3ServerUrl,
            onValueChange = onQwen3UrlChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_qwen3_server_url_input"),
            label = { Text("Qwen3-TTS Server URL (Qwen/Qwen3-TTS • 1.7B/0.6B)") },
            placeholder = { Text("http://192.168.1.50:8000 (blank = On-Device Match)", color = InkMuted) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClipperMagenta,
                unfocusedBorderColor = StudioBorder,
                focusedContainerColor = StudioSnow,
                unfocusedContainerColor = StudioSnow,
            ),
        )

        OutlinedTextField(
            value = chatterboxServerUrl,
            onValueChange = onChatterboxUrlChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_chatterbox_server_url_input"),
            label = { Text("Chatterbox Turbo Server URL (resemble-ai/chatterbox)") },
            placeholder = { Text("http://192.168.1.50:4123 (blank = On-Device Match)", color = InkMuted) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClipperMagenta,
                unfocusedBorderColor = StudioBorder,
                focusedContainerColor = StudioSnow,
                unfocusedContainerColor = StudioSnow,
            ),
        )

        OutlinedTextField(
            value = xttsServerUrl,
            onValueChange = onXttsUrlChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_xtts_server_url_input"),
            label = { Text("Coqui XTTS-v2 Server URL (coqui-ai/TTS)") },
            placeholder = { Text("http://192.168.1.50:8020 (blank = On-Device Match)", color = InkMuted) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClipperMagenta,
                unfocusedBorderColor = StudioBorder,
                focusedContainerColor = StudioSnow,
                unfocusedContainerColor = StudioSnow,
            ),
        )

        OutlinedTextField(
            value = openVoiceServerUrl,
            onValueChange = onOpenVoiceUrlChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_openvoice_server_url_input"),
            label = { Text("OpenVoice v2 Server URL (myshell-ai/OpenVoice)") },
            placeholder = { Text("http://192.168.1.50:7860 (blank = On-Device Match)", color = InkMuted) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClipperMagenta,
                unfocusedBorderColor = StudioBorder,
                focusedContainerColor = StudioSnow,
                unfocusedContainerColor = StudioSnow,
            ),
        )

        OutlinedTextField(
            value = cosyVoiceServerUrl,
            onValueChange = onCosyVoiceUrlChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_cosyvoice_server_url_input"),
            label = { Text("CosyVoice 3 Server URL (FunAudioLLM/CosyVoice)") },
            placeholder = { Text("http://192.168.1.50:50000 (blank = On-Device Match)", color = InkMuted) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClipperMagenta,
                unfocusedBorderColor = StudioBorder,
                focusedContainerColor = StudioSnow,
                unfocusedContainerColor = StudioSnow,
            ),
        )

        TelemetryChip(
            label = "Reference WAV",
            value = activeReferenceLabel ?: "Record mic or upload audio above",
            accentColor = if (activeReferenceLabel != null) ClipperEmerald else InkMuted,
            containerColor = if (activeReferenceLabel != null) ClipperEmeraldSoft else StudioSnow,
        )
    }
}

@Composable
fun VoiceProfileCard(
    voice: VoiceProfile,
    selected: Boolean,
    isLocalModelReady: Boolean,
    onClick: () -> Unit,
) {
    val engineAccent: Color = when (voice.engine) {
        VoiceEngineBackend.KOKORO_LOCAL -> ClipperIndigo
        VoiceEngineBackend.PIPER_LOCAL -> ClipperCyan
        VoiceEngineBackend.EDGE_NEURAL -> ClipperEmerald
        VoiceEngineBackend.SELF_HOSTED_QWEN3_TTS,
        VoiceEngineBackend.SELF_HOSTED_CHATTERBOX,
        VoiceEngineBackend.SELF_HOSTED_OPENVOICE,
        VoiceEngineBackend.SELF_HOSTED_COSYVOICE3,
        VoiceEngineBackend.SELF_HOSTED_XTTS -> ClipperMagenta
        VoiceEngineBackend.SYSTEM_HD -> InkSlate
    }

    Surface(
        modifier = Modifier
            .width(178.dp)
            .clip(RoundedCornerShape(16.dp))
            .testTag("voice_card_${voice.id}")
            .clickable(onClick = onClick),
        color = if (selected) ClipperIndigoSoft else StudioSnow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 0.75.dp,
            color = if (selected) ClipperIndigo else StudioBorder,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = voice.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) ClipperIndigo else InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = if (voice.isCloned) ClipperMagenta else engineAccent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = voice.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val statusSuffix = if (voice.engine.requiresModelDownload && !isLocalModelReady) {
                " • GET MODEL"
            } else {
                " • ${voice.targetF0Hz.roundToInt()} Hz"
            }
            Text(
                text = "${voice.engine.shortLabel.uppercase(Locale.US)}$statusSuffix",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = if (voice.engine.requiresModelDownload && !isLocalModelReady) ClipperRose else engineAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun VoiceTuningSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = ClipperIndigo,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = ClipperIndigo,
                activeTrackColor = ClipperIndigo,
                inactiveTrackColor = StudioBorder,
            ),
        )
    }
}
