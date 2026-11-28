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
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LibraryMusic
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
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SongDownloaderScreen(
    viewModel: SongDownloaderViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val busy = state.isResolving || state.isDownloading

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
                .testTag("song_downloader_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Song Link Input Card
            item {
                StudioCard {
                    Text(
                        text = "Download Any Song by URL",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "Paste a track link from YouTube Music, Spotify, Apple Music, SoundCloud, Bandcamp, Deezer, Shazam, or social videos and save in MP3, M4A, FLAC, WAV, OPUS, or OGG.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::onUrlChanged,
                        label = { Text("Song Link (URL)") },
                        placeholder = { Text("https://music.youtube.com/watch?v=... or open.spotify.com/track/...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ClipperMagenta,
                            unfocusedBorderColor = StudioBorder,
                            focusedContainerColor = StudioSnow,
                            unfocusedContainerColor = StudioSnow,
                        ),
                        trailingIcon = {
                            if (state.urlInput.isBlank()) {
                                IconButton(
                                    onClick = {
                                        clipboard.getText()?.text?.trim()?.takeIf { it.isNotBlank() }?.let {
                                            viewModel.onUrlChanged(it)
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste song URL", tint = ClipperMagenta)
                                }
                            } else {
                                IconButton(onClick = { viewModel.onUrlChanged("") }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear URL")
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("song_downloader_url_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::fetchSongInfo,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("song_downloader_fetch_button"),
                        ) {
                            if (state.isResolving) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ClipperMagenta)
                            } else {
                                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isResolving) "Resolving..." else "Fetch Song")
                        }

                        Button(
                            onClick = {
                                if (state.isDownloading) viewModel.cancelActiveTask()
                                else viewModel.downloadSong()
                            },
                            enabled = !state.isResolving,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isDownloading) ClipperRose else ClipperMagenta,
                                contentColor = StudioWhite,
                            ),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("song_downloader_download_button"),
                        ) {
                            Icon(
                                imageVector = if (state.isDownloading) Icons.Outlined.Stop else Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isDownloading) "Cancel" else "Download Song")
                        }
                    }
                }
            }

            // Progress & Errors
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

            // 2. Resolved Song Card (Artwork, Artist, Album, Duration, Preview Button)
            state.resolvedTrack?.let { track ->
                item {
                    val isPlayingPreview = track.previewAudioUrl != null && state.playingPreviewUrl == track.previewAudioUrl
                    StudioCard(borderColor = ClipperMagenta.copy(alpha = 0.35f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ClipperMagentaSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!track.artworkUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = track.artworkUrl,
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(Icons.Outlined.Album, contentDescription = null, tint = ClipperMagenta, modifier = Modifier.size(32.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Surface(color = ClipperMagentaSoft, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        text = track.platform.badge,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = ClipperMagenta,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ClipperIndigo,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subParts = listOfNotNull(
                                    track.album,
                                    track.releaseYear,
                                    track.durationSec.takeIf { it > 0L }?.let { MediaStoreSaver.formatDurationMs(it * 1000L) },
                                )
                                if (subParts.isNotEmpty()) {
                                    Text(
                                        text = subParts.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            track.previewAudioUrl?.let { previewUrl ->
                                Surface(
                                    color = if (isPlayingPreview) ClipperRose else ClipperIndigo,
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    IconButton(
                                        onClick = { viewModel.togglePreviewUrlPlayback(previewUrl) },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .testTag("song_downloader_play_preview_button"),
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingPreview) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                            contentDescription = if (isPlayingPreview) "Stop preview" else "Play 30s preview",
                                            tint = StudioWhite,
                                        )
                                    }
                                }
                            }
                        }

                        if (track.sourceNote.isNotBlank()) {
                            Text(
                                text = track.sourceNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSlate,
                            )
                        }
                    }
                }
            }

            // 3. Supported Song Formats & Quality Selector
            item {
                StudioCard {
                    Text(
                        text = "Song Format",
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
                                accentColor = ClipperMagenta,
                                accentSoft = ClipperMagentaSoft,
                                tag = "song_downloader_format_${fmt.ext}",
                            )
                        }
                    }

                    HorizontalDivider(color = StudioBorder)

                    Text(
                        text = "Download Quality",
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
                                tag = "song_downloader_quality_${q.name.lowercase(Locale.US)}",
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
                            Text("Embed Album Cover & Song Tags", style = MaterialTheme.typography.bodyMedium, color = InkObsidian)
                            Text(
                                text = "Includes track metadata & album artwork inside compatible audio files",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                        Switch(
                            checked = state.embedArtworkAndTags,
                            onCheckedChange = { viewModel.toggleEmbedArtworkAndTags() },
                            colors = SwitchDefaults.colors(checkedThumbColor = StudioWhite, checkedTrackColor = ClipperMagenta),
                        )
                    }
                }
            }

            // 4. Saved Song Confirmation + Play Saved Button
            state.lastSaved?.let { saved ->
                item {
                    val isPlaying = state.playingSavedUri == saved.uri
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
                                Text("Saved ${saved.displayName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = InkObsidian)
                                Text(
                                    text = "${saved.locationLabel} • ${MediaStoreSaver.formatByteSize(saved.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = ClipperEmerald,
                                )
                            }
                            Button(
                                onClick = { viewModel.toggleSavedUriPlayback(saved.uri) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isPlaying) ClipperRose else ClipperIndigo,
                                    contentColor = StudioWhite,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("song_downloader_play_saved_button"),
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (isPlaying) "Stop" else "Play song",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isPlaying) "Stop" else "Play")
                            }
                        }
                    }
                }
            }

            // 5. Recent Song Downloads
            if (state.recentDownloads.isNotEmpty()) {
                item {
                    StudioCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.LibraryMusic, contentDescription = null, tint = ClipperMagenta, modifier = Modifier.size(19.dp))
                            Text(
                                text = "Downloaded Songs (${state.recentDownloads.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = InkObsidian,
                            )
                        }
                        state.recentDownloads.forEach { song ->
                            val isPlaying = state.playingSavedUri == song.uri
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.toggleSavedUriPlayback(song.uri) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ClipperMagentaSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!song.artworkUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = song.artworkUrl,
                                            contentDescription = song.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = ClipperMagenta, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, style = MaterialTheme.typography.titleSmall, color = InkObsidian, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${song.artist} • ${song.formatLabel} • ${MediaStoreSaver.formatByteSize(song.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { viewModel.toggleSavedUriPlayback(song.uri) }) {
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
