package com.example.ui.features.videobg

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.media.MediaStoreSaver
import com.example.core.videobg.VideoBackgroundRemoverEngine
import com.example.core.videobg.VideoBgBackdrop
import com.example.core.videobg.VideoMattingBackend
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
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoBgRemoverScreen(
    viewModel: VideoBgRemoverViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.selectVideoUri(uri)
    }

    val photoBackdropPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.selectCustomBackdropPhoto(uri)
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("video_bg_remover_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("video_bg_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionHeader(
                    title = "Video Background Remover (BEN3)",
                    subtitle = "BEN3 / MODNet ONNX temporal video matting, motion-adaptive flicker suppression, green screen & Video Background Remover CLI.",
                    accentColor = ClipperMagenta,
                )
            }

            // Live Frame Preview & Video Picker
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            enabled = !state.isProcessing,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.testTag("video_bg_pick_video_button"),
                        ) {
                            Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.sourceVideo == null) "Pick Video" else "Swap Video")
                        }

                        if (state.mattedFrame != null) {
                            OutlinedButton(
                                onClick = viewModel::toggleShowOriginal,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, if (state.showOriginalOverlay) ClipperIndigo else StudioBorder),
                                modifier = Modifier.testTag("video_bg_compare_button"),
                            ) {
                                Icon(Icons.Outlined.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (state.showOriginalOverlay) "Original" else "Matted")
                            }
                        }
                    }

                    val frameToShow = if (state.showOriginalOverlay) state.originalFrame else state.mattedFrame
                    if (frameToShow == null) {
                        Surface(
                            color = StudioSnow,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clickable {
                                    videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(Icons.Outlined.MovieFilter, contentDescription = null, tint = ClipperMagenta, modifier = Modifier.size(40.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Select Video for BEN3 Matting", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Temporal alpha consistency • Zero-flicker edges • Audio preserved",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio((frameToShow.width.toFloat() / frameToShow.height.coerceAtLeast(1)).coerceIn(0.6f, 1.85f))
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, StudioBorder, RoundedCornerShape(16.dp))
                                .background(Color(0xFF0F172A)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                bitmap = frameToShow.asImageBitmap(),
                                contentDescription = "Video matting preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (state.isPreviewing) {
                                CircularProgressIndicator(color = StudioWhite)
                            }
                        }
                    }

                    state.sourceVideo?.let { video ->
                        val durSec = (video.durationMs / 1000f).coerceAtLeast(0.1f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Preview Frame", style = MaterialTheme.typography.labelMedium, color = InkSlate)
                            Text(
                                "%.1fs / %.1fs • %dx%d".format(state.previewTimeMs / 1000f, durSec, video.width, video.height),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = ClipperIndigo,
                            )
                        }
                        Slider(
                            value = state.previewTimeMs.toFloat(),
                            onValueChange = { viewModel.scrubPreviewTime(it.toLong()) },
                            valueRange = 0f..video.durationMs.coerceAtLeast(100L).toFloat(),
                        )
                    }
                }
            }

            // BEN3 & MODNet Open-Source Matting Models Downloader
            item {
                StudioCard {
                    Text("Open-Source Temporal Matting Engine", style = MaterialTheme.typography.titleMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VideoMattingBackend.entries.forEach { backend ->
                            ChoicePill(
                                text = backend.label,
                                selected = state.config.backend == backend,
                                onClick = { viewModel.selectBackend(backend) },
                                accentColor = ClipperMagenta,
                                accentSoft = ClipperMagentaSoft,
                                tag = "video_bg_backend_${backend.id}",
                            )
                        }
                    }
                    Text(
                        text = state.config.backend.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    state.modelStatuses.forEach { status ->
                        Surface(
                            color = StudioSnow,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (status.isInstalled) ClipperEmerald.copy(alpha = 0.4f) else StudioBorder),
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
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete model", tint = InkSlate, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { viewModel.downloadModel(status.spec.id) },
                                            enabled = !status.isDownloading,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("video_bg_download_${status.spec.id}"),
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

            // Video Backdrop Replacement & Temporal Tuning
            item {
                StudioCard {
                    Text("Backdrop & Temporal Consistency", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        VideoBgBackdrop.entries.forEach { bg ->
                            val selected = state.config.backdrop == bg
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .testTag("video_bg_backdrop_${bg.id}")
                                    .clickable {
                                        if (bg == VideoBgBackdrop.CUSTOM_IMAGE && state.customBackdropBitmap == null) {
                                            photoBackdropPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        } else {
                                            viewModel.selectBackdrop(bg)
                                        }
                                    }
                                    .padding(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (bg.secondaryColor != null) {
                                                Brush.linearGradient(listOf(Color(bg.primaryColor), Color(bg.secondaryColor)))
                                            } else {
                                                Brush.linearGradient(listOf(Color(bg.primaryColor), Color(bg.primaryColor)))
                                            }
                                        )
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) ClipperIndigo else StudioBorder,
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (bg == VideoBgBackdrop.CUSTOM_IMAGE) {
                                        Icon(Icons.Outlined.Image, contentDescription = null, tint = StudioWhite, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = bg.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) ClipperIndigo else InkSlate,
                                )
                            }
                        }
                    }

                    if (state.config.backdrop == VideoBgBackdrop.CUSTOM_HEX) {
                        OutlinedTextField(
                            value = state.customHexInput,
                            onValueChange = viewModel::setCustomHex,
                            label = { Text("Custom Backdrop Hex (#RRGGBB)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Temporal Anti-Flicker Smoothing", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "${(state.config.temporalSmoothing * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                            color = ClipperMagenta,
                        )
                    }
                    Slider(
                        value = state.config.temporalSmoothing,
                        onValueChange = viewModel::setTemporalSmoothing,
                        valueRange = 0f..0.85f,
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Edge Feathering", style = MaterialTheme.typography.labelLarge)
                        Text("${state.config.edgeFeatherPx} px", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
                    }
                    Slider(
                        value = state.config.edgeFeatherPx.toFloat(),
                        onValueChange = { viewModel.setEdgeFeather(it.toInt()) },
                        valueRange = 0f..6f,
                        steps = 5,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Target Render FPS", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15, 24, 30).forEach { fps ->
                                ChoicePill(
                                    text = "${fps}fps",
                                    selected = state.config.targetFps == fps,
                                    onClick = { viewModel.setTargetFps(fps) },
                                    accentColor = ClipperCyan,
                                    accentSoft = ClipperCyanSoft,
                                    tag = "video_bg_fps_$fps",
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Preserve Original Audio Track", style = MaterialTheme.typography.labelLarge)
                        Switch(
                            checked = state.config.preserveAudio,
                            onCheckedChange = { viewModel.togglePreserveAudio() },
                        )
                    }

                    Button(
                        onClick = viewModel::renderAndExportVideo,
                        enabled = state.sourceVideo != null && !state.isProcessing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("video_bg_export_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta),
                    ) {
                        Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Render Background-Removed MP4")
                    }
                }
            }

            if (state.isProcessing) {
                item {
                    StudioProgressBanner(
                        label = state.progressLabel.ifBlank { "Rendering temporal matte..." },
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
                                Text("Saved ${saved.displayName}", style = MaterialTheme.typography.titleSmall)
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

            // Video Background Remover CLI & BEN3 Python Runner Card
            item {
                val fileName = state.sourceVideo?.fileName ?: "input.mp4"
                StudioCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Terminal, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(20.dp))
                        Text("Video Background Remover CLI & BEN3 Script", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Run full 4K GPU batching on desktop with the open-source Video Background Remover CLI or PramaLLC BEN3 Python pipeline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                copyToClipboard(
                                    "Video BG Remover CLI",
                                    VideoBackgroundRemoverEngine.buildCliCommand(fileName, transparentMov = false),
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("video_bg_copy_cli_button"),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy CLI")
                        }
                        OutlinedButton(
                            onClick = {
                                copyToClipboard(
                                    "BEN3 Python Script",
                                    VideoBackgroundRemoverEngine.buildBen3PythonScript(fileName),
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("video_bg_copy_ben3_button"),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy BEN3 .py")
                        }
                    }
                }
            }
        }
    }
}
