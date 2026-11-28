package com.example.ui.features.audio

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.media.AudioExportFormat
import com.example.core.media.AudioExportQuality
import com.example.core.media.MediaStoreSaver
import com.example.ui.components.AdaptiveBannerAdSlot
import com.example.ui.components.ChoicePill
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBanner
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
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundExtractorScreen(
    viewModel: SoundExtractorViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val busy = state.isInspecting || state.isExtracting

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
                .testTag("sound_extractor_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Video URL Input & Inspect Action
            item {
                StudioCard {
                    Text(
                        text = "Extract Full Sound from Any Online Video",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "Fetches the complete video stream from YouTube, Shorts, Reels, TikTok, X, Vimeo, or SoundCloud, strips video, and saves clean audio in your chosen format.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::onUrlChanged,
                        label = { Text("Online Video URL") },
                        placeholder = { Text("https://youtube.com/watch?v=... or Reels/TikTok URL") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperIndigo,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.urlInput.isBlank()) {
                                    IconButton(
                                        onClick = {
                                            clipboard.getText()?.text?.trim()?.takeIf { it.isNotBlank() }?.let {
                                                viewModel.onUrlChanged(it)
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste URL", tint = ClipperIndigo)
                                    }
                                } else {
                                    IconButton(onClick = { viewModel.onUrlChanged("") }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Clear URL")
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sound_extractor_url_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::inspectVideoAudio,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sound_extractor_inspect_button"),
                        ) {
                            if (state.isInspecting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ClipperIndigo)
                            } else {
                                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isInspecting) "Inspecting..." else "Inspect Audio")
                        }

                        Button(
                            onClick = {
                                if (state.isExtracting) viewModel.cancelActiveTask()
                                else viewModel.extractFullSound()
                            },
                            enabled = !state.isInspecting,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isExtracting) ClipperRose else ClipperEmerald,
                                contentColor = StudioWhite,
                            ),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("sound_extractor_extract_button"),
                        ) {
                            Icon(
                                imageVector = if (state.isExtracting) Icons.Outlined.Stop else Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isExtracting) "Cancel" else "Extract & Save")
                        }
                    }
                }
            }

            // Progress / Error / Saved Banners
            if (busy && state.statusLine.isNotBlank()) {
                item {
                    StudioProgressBanner(
                        label = state.statusLine,
                        progress = if (state.progressFraction >= 0f) state.progressFraction else 0.25f,
                    )
                }
            }

            state.errorMessage?.let { err ->
                item {
                    StudioCard(
                        containerColor = ClipperRoseSoft,
                        borderColor = ClipperRose.copy(alpha = 0.35f),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose, modifier = Modifier.size(18.dp))
                            Text(err, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                        }
                    }
                }
            }

            // 2. Inspected Video & Audio Stream Details Card
            state.inspectedMedia?.let { meta ->
                item {
                    val primaryStream = meta.detectedAudioStreams.firstOrNull()
                    StudioCard(borderColor = ClipperCyan.copy(alpha = 0.35f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ClipperCyanSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!meta.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = meta.thumbnailUrl,
                                        contentDescription = meta.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = ClipperCyan, modifier = Modifier.size(28.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = meta.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        meta.uploader,
                                        meta.extractorName,
                                        meta.durationSec.takeIf { it > 0L }?.let { MediaStoreSaver.formatDurationMs(it * 1000L) },
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TelemetryChip(
                                label = "Audio Track",
                                value = if (meta.hasAudioTrack) "Full Stream Ready" else "Missing",
                                accentColor = if (meta.hasAudioTrack) ClipperEmerald else ClipperRose,
                                containerColor = if (meta.hasAudioTrack) ClipperEmeraldSoft else ClipperRoseSoft,
                            )
                            primaryStream?.let { stream ->
                                if (stream.codec.isNotBlank()) {
                                    TelemetryChip("Source", stream.summaryLine(), ClipperIndigo, ClipperIndigoSoft)
                                }
                            }
                        }
                    }
                }
            }

            // 3. Output Audio Format & Bitrate Selector
            item {
                StudioCard {
                    Text(
                        text = "Output Sound Format",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AudioExportFormat.entries.forEach { fmt ->
                            ChoicePill(
                                text = "${fmt.label} • ${fmt.badge}",
                                selected = state.selectedFormat == fmt,
                                onClick = { viewModel.selectFormat(fmt) },
                                accentColor = ClipperIndigo,
                                accentSoft = ClipperIndigoSoft,
                                tag = "sound_extractor_format_${fmt.ext}",
                            )
                        }
                    }

                    HorizontalDivider(color = StudioBorder)

                    Text(
                        text = "Audio Bitrate & Quality",
                        style = MaterialTheme.typography.labelLarge,
                        color = InkSlate,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AudioExportQuality.entries.forEach { q ->
                            ChoicePill(
                                text = q.label,
                                selected = state.selectedQuality == q,
                                onClick = { viewModel.selectQuality(q) },
                                accentColor = ClipperCyan,
                                accentSoft = ClipperCyanSoft,
                                tag = "sound_extractor_quality_${q.name.lowercase(Locale.US)}",
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.toggleEmbedArtworkAndTags() }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Embed Title, Artist & Cover Art", style = MaterialTheme.typography.bodyMedium, color = InkObsidian)
                            Text(
                                text = if (state.selectedFormat.supportsMetadataEmbed) {
                                    "Writes ID3/cover tags cleanly into ${state.selectedFormat.label}"
                                } else {
                                    "Uncompressed WAV exports raw studio PCM without tags"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                        Switch(
                            checked = state.embedArtworkAndTags,
                            onCheckedChange = { viewModel.toggleEmbedArtworkAndTags() },
                            colors = SwitchDefaults.colors(checkedThumbColor = StudioWhite, checkedTrackColor = ClipperEmerald),
                        )
                    }
                }
            }

            // 4. Saved Result Card with Play/Pause Audio Check
            state.lastSaved?.let { saved ->
                item {
                    val isPlaying = state.playingUri == saved.uri
                    StudioCard(
                        containerColor = ClipperEmeraldSoft,
                        borderColor = ClipperEmerald.copy(alpha = 0.4f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(26.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Extracted ${saved.displayName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
                                Text(
                                    text = "${saved.locationLabel} • ${MediaStoreSaver.formatByteSize(saved.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = ClipperEmerald,
                                )
                            }
                            Button(
                                onClick = { viewModel.togglePlaySavedAudio(saved.uri) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isPlaying) ClipperRose else ClipperIndigo,
                                    contentColor = StudioWhite,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("sound_extractor_play_saved_button"),
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause audio" else "Play audio",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isPlaying) "Stop" else "Play")
                            }
                        }
                    }
                }
            }

            // 5. Recent Extractions Session List
            if (state.recentExtractions.isNotEmpty()) {
                item {
                    StudioCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(19.dp))
                            Text(
                                text = "Extracted Sounds (${state.recentExtractions.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = InkObsidian,
                            )
                        }
                        state.recentExtractions.forEach { rec ->
                            val isPlaying = state.playingUri == rec.uri
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.togglePlaySavedAudio(rec.uri) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ClipperAmberSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = ClipperAmber, modifier = Modifier.size(20.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.displayName, style = MaterialTheme.typography.titleSmall, color = InkObsidian, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${rec.formatLabel} • ${MediaStoreSaver.formatByteSize(rec.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = InkSlate,
                                    )
                                }
                                IconButton(onClick = { viewModel.togglePlaySavedAudio(rec.uri) }) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop" else "Play",
                                        tint = ClipperIndigo,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                AdaptiveBannerAdSlot(modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            }
        }
    }
}
