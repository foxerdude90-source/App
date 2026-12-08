package com.example.ui.features.audio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.NoiseAware
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.media.MediaStoreSaver
import com.example.ui.components.ChoicePill
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBanner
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
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow

@Composable
fun AudioStemDenoiseScreen(
    viewModel: AudioStemDenoiseViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.selectMediaUri(uri)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("audio_stem_denoise_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("audio_stem_denoise_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionHeader(
                    title = "Demucs Stems & DeepFilterNet",
                    subtitle = "Separate songs/videos into clean Vocals, Drums, Bass & Instrumental stems, or strip heavy background noise with DeepFilterNet.",
                    accentColor = ClipperCyan,
                )
            }

            // Mode Tabs + Media Picker
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AudioLabTab.entries.forEach { tab ->
                            ChoicePill(
                                text = tab.label,
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                modifier = Modifier.weight(1f),
                                accentColor = if (tab == AudioLabTab.DEMUCS_STEMS) ClipperIndigo else ClipperCyan,
                                accentSoft = if (tab == AudioLabTab.DEMUCS_STEMS) ClipperIndigoSoft else ClipperCyanSoft,
                                tag = "audio_lab_tab_${tab.name.lowercase()}",
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { mediaPicker.launch(arrayOf("audio/*", "video/*")) },
                        enabled = !state.isProcessing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audio_stem_pick_media_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StudioBorder),
                    ) {
                        Icon(Icons.Outlined.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (state.selectedFileName.isBlank()) "Pick Audio or Video Track" else "Loaded: ${state.selectedFileName}",
                            maxLines = 1,
                        )
                    }

                    if (state.decodedDurationMs > 0L) {
                        Text(
                            text = "Decoded %.1fs • %d Hz Stereo PCM ready".format(
                                state.decodedDurationMs / 1000f,
                                state.sampleRateHz,
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ClipperEmerald,
                        )
                    }
                }
            }

            // Active Engine Card
            if (state.activeTab == AudioLabTab.DEMUCS_STEMS) {
                item {
                    StudioCard {
                        Text("Demucs 4-Stem Separator", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Splits any song or video into Vocals, Drums, Bass, and Instrumental WAV stems directly on device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                        Button(
                            onClick = viewModel::runDemucsStemSeparation,
                            enabled = state.decodedDurationMs > 0L && !state.isProcessing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("demucs_separate_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                        ) {
                            Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Split Into 4 Stems (Vocals / Drums / Bass / Other)")
                        }

                        state.stems.forEach { stem ->
                            val isPlaying = state.playingPath == stem.wavFile.absolutePath
                            Surface(
                                color = StudioSnow,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, StudioBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stem.type.label, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "Peak %.1f dBFS • %.1fs WAV".format(stem.peakDb, stem.durationMs / 1000f),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = InkSlate,
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { viewModel.togglePlayWav(stem.wavFile) }) {
                                            Icon(
                                                imageVector = if (isPlaying) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                                contentDescription = "Play stem",
                                                tint = ClipperIndigo,
                                            )
                                        }
                                        IconButton(onClick = { viewModel.exportWavToMusic(stem.wavFile, stem.type.label) }) {
                                            Icon(Icons.Outlined.SaveAlt, contentDescription = "Save stem", tint = ClipperEmerald)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    StudioCard {
                        Text("DeepFilterNet Real-Time Voice Denoiser", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Strips fan hum, traffic roar, and heavy background hiss from voice recordings using STFT spectral suppression.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSlate,
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Noise Suppression Strength", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${(state.denoiseStrength * 100).toInt()}%",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                color = ClipperCyan,
                            )
                        }
                        Slider(
                            value = state.denoiseStrength,
                            onValueChange = viewModel::setDenoiseStrength,
                            valueRange = 0.15f..1.0f,
                        )
                        Button(
                            onClick = viewModel::runDeepFilterDenoise,
                            enabled = state.decodedDurationMs > 0L && !state.isProcessing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("deepfilter_denoise_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan),
                        ) {
                            Icon(Icons.Outlined.NoiseAware, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Strip Background Noise")
                        }

                        state.denoisedResult?.let { res ->
                            val isPlaying = state.playingPath == res.cleanedWavFile.absolutePath
                            Surface(
                                color = ClipperEmeraldSoft,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Cleaned Voice Track Ready", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "Noise Floor: %.1f dB -> %.1f dB (-%.1f dB reduction)".format(
                                                res.originalNoiseFloorDb,
                                                res.cleanedNoiseFloorDb,
                                                res.noiseReductionDb,
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = ClipperEmerald,
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { viewModel.togglePlayWav(res.cleanedWavFile) }) {
                                            Icon(if (isPlaying) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, contentDescription = "Play cleaned", tint = ClipperIndigo)
                                        }
                                        IconButton(onClick = { viewModel.exportWavToMusic(res.cleanedWavFile, "deepfilter_clean") }) {
                                            Icon(Icons.Outlined.SaveAlt, contentDescription = "Save cleaned", tint = ClipperEmerald)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Open-Source Demucs & DeepFilterNet3 ONNX Model Packs
            item {
                StudioCard {
                    Text("Open-Source ONNX Model Packs", style = MaterialTheme.typography.titleMedium)
                    state.modelStatuses.forEach { status ->
                        Surface(
                            color = StudioSnow,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (status.isInstalled) ClipperEmerald.copy(alpha = 0.4f) else StudioBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(status.spec.title, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${status.spec.libraryName} • ~${status.spec.approxSizeMb} MB • ${status.spec.license}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkSlate,
                                        )
                                    }
                                    if (status.isInstalled) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(18.dp))
                                            IconButton(onClick = { viewModel.deleteModel(status.spec.id) }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = InkSlate, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { viewModel.downloadModel(status.spec.id) },
                                            enabled = !status.isDownloading,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("audio_model_download_${status.spec.id}"),
                                        ) {
                                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(if (status.isDownloading) "${(status.downloadProgress * 100).toInt()}%" else "Download")
                                        }
                                    }
                                }
                                if (status.isDownloading) {
                                    LinearProgressIndicator(
                                        progress = { status.downloadProgress },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = ClipperMagenta,
                                    )
                                    Text(status.statusNote, style = MaterialTheme.typography.labelSmall, color = ClipperMagenta)
                                }
                            }
                        }
                    }
                }
            }

            if (state.isProcessing) {
                item {
                    StudioProgressBanner(
                        label = state.progressLabel.ifBlank { "Processing audio..." },
                        progress = state.progress,
                    )
                }
            }

            state.errorMessage?.let { err ->
                item {
                    StudioCard(containerColor = ClipperRoseSoft, borderColor = ClipperRose.copy(alpha = 0.35f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                            Text(err, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            state.savedResult?.let { saved ->
                item {
                    StudioCard(containerColor = ClipperEmeraldSoft, borderColor = ClipperEmerald.copy(alpha = 0.35f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald)
                            Column {
                                Text("Exported ${saved.displayName}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${saved.locationLabel} • ${MediaStoreSaver.formatByteSize(saved.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = ClipperEmerald,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
