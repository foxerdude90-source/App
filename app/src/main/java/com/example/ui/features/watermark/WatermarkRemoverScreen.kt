package com.example.ui.features.watermark

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.i18n.tr
import com.example.core.media.MediaStoreSaver
import com.example.core.watermark.AiWatermarkPreset
import com.example.core.watermark.WatermarkMediaType
import com.example.core.watermark.WatermarkRegion
import com.example.core.watermark.WatermarkRemovalGlEffect
import com.example.core.watermark.WatermarkRemovalMode
import com.example.core.watermark.WatermarkRemoverEngine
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
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class BoxDragHandle {
    MOVE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatermarkRemoverScreen(
    viewModel: WatermarkRemoverViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.loadMedia(uri)
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.loadMedia(uri)
    }

    val selectedRegion = remember(state.regions, state.selectedRegionId) {
        state.regions.firstOrNull { it.id == state.selectedRegionId } ?: state.regions.firstOrNull()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("watermark_remover_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("watermark_remover_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Media Upload Card (Zero-Permission Photo Picker for Videos & Images)
            item {
                StudioCard(
                    containerColor = StudioWhite,
                    borderColor = ClipperEmerald.copy(alpha = 0.28f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ClipperEmeraldSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoFixHigh,
                                    contentDescription = null,
                                    tint = ClipperEmerald,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("AI & Video Watermark Remover"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = tr("Cleanly removes Gemini, Google Flow, Veo, Sora, Kling & custom watermarks at 100% original resolution."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSlate,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                                )
                            },
                            enabled = !state.isProcessing,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ClipperIndigo,
                                contentColor = StudioWhite,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wm_remover_pick_video_button"),
                        ) {
                            Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Upload Video"), maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            enabled = !state.isProcessing,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.2.dp, ClipperEmerald.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wm_remover_pick_image_button"),
                        ) {
                            Icon(Icons.Outlined.Image, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Upload Image"), color = ClipperEmerald, maxLines = 1)
                        }
                    }

                    if (state.isLoadingMedia) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ClipperIndigo)
                            Text("Loading full-resolution media stream...", style = MaterialTheme.typography.bodySmall, color = InkSlate)
                        }
                    }

                    state.mediaInfo?.let { info ->
                        val targetMbps = if (info.mediaType == WatermarkMediaType.VIDEO) {
                            WatermarkRemoverEngine.computeLosslessTargetBitrate(
                                width = info.width,
                                height = info.height,
                                sourceBitrateBps = info.sourceBitrateBps,
                                frameRate = info.frameRate,
                            ) / 1_000_000
                        } else {
                            0
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TelemetryChip(
                                label = info.mediaType.label,
                                value = "${info.width}×${info.height}",
                                accentColor = ClipperIndigo,
                                containerColor = ClipperIndigoSoft,
                            )
                            TelemetryChip(
                                label = "Quality Lock",
                                value = if (info.mediaType == WatermarkMediaType.VIDEO) {
                                    "1:1 Native • ${targetMbps} Mbps + Original Audio"
                                } else {
                                    "1:1 Lossless PNG • Bit-Exact Outside Mask"
                                },
                                accentColor = ClipperEmerald,
                                containerColor = ClipperEmeraldSoft,
                            )
                        }
                    }
                }
            }

            // 2. Interactive Live Preview & Touch Drag/Resize Watermark Canvas
            if (state.originalPreviewFrame != null) {
                item {
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("Interactive Watermark Mask"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                Text(
                                    text = tr("Drag box to move • Drag corners to resize over watermark"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSlate,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { viewModel.setShowCleanedPreview(!state.showCleanedPreview) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("wm_remover_toggle_preview_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Visibility,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = if (state.showCleanedPreview) ClipperEmerald else InkSlate,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (state.showCleanedPreview) "After" else "Before",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (state.showCleanedPreview) ClipperEmerald else InkObsidian,
                                    )
                                }
                            }
                        }

                        InteractiveWatermarkCanvas(
                            originalBitmap = state.originalPreviewFrame!!,
                            cleanedBitmap = state.cleanedPreviewFrame,
                            regions = state.regions,
                            selectedRegionId = state.selectedRegionId,
                            compareSplitFraction = state.compareSplitFraction,
                            onSelectRegion = viewModel::selectRegion,
                            onUpdateRegion = viewModel::updateRegion,
                        )

                        // Before / After Wipe Comparison Slider
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.Compare, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(16.dp))
                            Text("Before", style = MaterialTheme.typography.labelSmall, color = InkSlate)
                            Slider(
                                value = state.compareSplitFraction,
                                onValueChange = viewModel::setCompareSplitFraction,
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = ClipperEmerald,
                                    activeTrackColor = ClipperEmerald,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("wm_remover_compare_slider"),
                            )
                            Text("Clean", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = ClipperEmerald)
                        }

                        // Video frame timestamp scrubber
                        val media = state.mediaInfo
                        if (media != null && media.mediaType == WatermarkMediaType.VIDEO && media.durationMs > 0L) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Preview Frame Position", style = MaterialTheme.typography.labelSmall, color = InkSlate)
                                    Text(
                                        text = "${formatSeconds(state.videoPreviewPositionMs)} / ${formatSeconds(media.durationMs)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = ClipperIndigo,
                                    )
                                }
                                Slider(
                                    value = state.videoPreviewPositionMs.toFloat(),
                                    onValueChange = { viewModel.scrubVideoPreview(it.toLong()) },
                                    valueRange = 0f..media.durationMs.toFloat().coerceAtLeast(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = ClipperIndigo,
                                        activeTrackColor = ClipperIndigo,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            // 3. 1-Tap AI Watermark Presets & Auto-Detect
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("AI Watermark Presets & Auto-Detect"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        Button(
                            onClick = viewModel::autoDetectWatermark,
                            enabled = state.originalPreviewFrame != null && !state.isDetecting && !state.isProcessing,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan, contentColor = StudioWhite),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("wm_remover_auto_detect_button"),
                        ) {
                            if (state.isDetecting) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = StudioWhite)
                                Spacer(Modifier.width(6.dp))
                                Text("Scanning...", style = MaterialTheme.typography.labelSmall)
                            } else {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Auto-Detect", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AiWatermarkPreset.entries.forEach { preset ->
                            ChoicePill(
                                text = preset.label,
                                selected = state.activePreset == preset,
                                onClick = { viewModel.applyPreset(preset) },
                                tag = "wm_preset_${preset.name.lowercase()}",
                            )
                        }
                    }

                    state.detectionNote?.let { note ->
                        Surface(
                            color = ClipperCyanSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkObsidian,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            // 4. Multi-Region Manager & Fine-Tune Controls
            item {
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Watermark Boxes (${state.regions.size}/${WatermarkRemovalGlEffect.MAX_SHADER_BOXES})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        OutlinedButton(
                            onClick = viewModel::addExtraRegion,
                            enabled = state.regions.size < WatermarkRemovalGlEffect.MAX_SHADER_BOXES && !state.isProcessing,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("wm_remover_add_region_button"),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Box", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.regions.forEachIndexed { index, region ->
                            val isSelected = region.id == selectedRegion?.id
                            Surface(
                                color = if (isSelected) ClipperIndigoSoft else StudioSnow,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) ClipperIndigo else StudioBorder,
                                ),
                                onClick = { viewModel.selectRegion(region.id) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "${index + 1}. ${region.label}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isSelected) ClipperIndigo else InkObsidian,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (state.regions.size > 1) {
                                        IconButton(
                                            onClick = { viewModel.removeRegion(region.id) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "Remove box",
                                                tint = ClipperRose,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Fine-tune sliders for the active box
                    selectedRegion?.let { active ->
                        val boxW = active.width
                        val boxH = active.height
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CompactSliderRow(
                                label = "Left X (${(active.left * 100).roundToInt()}%)",
                                value = active.left,
                                range = 0f..(1f - boxW).coerceAtLeast(0.01f),
                                onValueChange = { newL ->
                                    viewModel.updateRegion(active.copy(left = newL, right = (newL + boxW).coerceAtMost(1f)))
                                },
                            )
                            CompactSliderRow(
                                label = "Top Y (${(active.top * 100).roundToInt()}%)",
                                value = active.top,
                                range = 0f..(1f - boxH).coerceAtLeast(0.01f),
                                onValueChange = { newT ->
                                    viewModel.updateRegion(active.copy(top = newT, bottom = (newT + boxH).coerceAtMost(1f)))
                                },
                            )
                            CompactSliderRow(
                                label = "Width (${(boxW * 100).roundToInt()}%)",
                                value = boxW,
                                range = WatermarkRegion.MIN_SIZE..(1f - active.left).coerceAtLeast(WatermarkRegion.MIN_SIZE),
                                onValueChange = { newW ->
                                    viewModel.updateRegion(active.copy(right = (active.left + newW).coerceAtMost(1f)))
                                },
                            )
                            CompactSliderRow(
                                label = "Height (${(boxH * 100).roundToInt()}%)",
                                value = boxH,
                                range = WatermarkRegion.MIN_SIZE..(1f - active.top).coerceAtLeast(WatermarkRegion.MIN_SIZE),
                                onValueChange = { newH ->
                                    viewModel.updateRegion(active.copy(bottom = (active.top + newH).coerceAtMost(1f)))
                                },
                            )
                        }
                    }
                }
            }

            // 5. Reconstruction Engine Mode & Feathering
            item {
                StudioCard {
                    Text(
                        text = tr("Reconstruction Engine"),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WatermarkRemovalMode.entries.forEach { mode ->
                            ChoicePill(
                                text = mode.label,
                                selected = state.removalMode == mode,
                                onClick = { viewModel.setRemovalMode(mode) },
                                tag = "wm_mode_${mode.name.lowercase()}",
                            )
                        }
                    }
                    Text(
                        text = state.removalMode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                    CompactSliderRow(
                        label = "Seam Feather (${(state.featherStrength * 1000).roundToInt()}px soft edge)",
                        value = state.featherStrength,
                        range = 0.002f..0.035f,
                        onValueChange = viewModel::setFeatherStrength,
                    )
                }
            }

            // 6. Progress / Error / Saved Banner + Export CTA
            if (state.isProcessing) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioProgressBanner(
                            label = state.progressLabel.ifBlank { "Removing watermark cleanly..." },
                            progress = state.progress,
                        )
                        OutlinedButton(
                            onClick = viewModel::cancelExport,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Cancel Export"))
                        }
                    }
                }
            }

            state.errorMessage?.let { err ->
                item {
                    StudioCard(
                        containerColor = ClipperRoseSoft,
                        borderColor = ClipperRose.copy(alpha = 0.35f),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                            Text(err, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                        }
                    }
                }
            }

            state.savedResult?.let { saved ->
                item {
                    StudioCard(
                        containerColor = ClipperEmeraldSoft,
                        borderColor = ClipperEmerald.copy(alpha = 0.40f),
                        modifier = Modifier.testTag("wm_remover_saved_banner"),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald)
                            Column {
                                Text(
                                    text = "Saved Clean Media: ${saved.displayName}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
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

            item {
                val isVideo = state.mediaInfo?.mediaType == WatermarkMediaType.VIDEO
                Button(
                    onClick = viewModel::exportCleanMedia,
                    enabled = state.mediaInfo != null && !state.isProcessing && !state.isLoadingMedia,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClipperEmerald,
                        contentColor = StudioWhite,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("wm_remover_export_button"),
                ) {
                    Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            state.mediaInfo == null -> tr("Upload a Video or Image to Remove Watermark")
                            isVideo -> tr("Remove Watermark & Save Full-Quality Video")
                            else -> tr("Remove Watermark & Save Lossless PNG")
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun InteractiveWatermarkCanvas(
    originalBitmap: Bitmap,
    cleanedBitmap: Bitmap?,
    regions: List<WatermarkRegion>,
    selectedRegionId: String?,
    compareSplitFraction: Float,
    onSelectRegion: (String) -> Unit,
    onUpdateRegion: (WatermarkRegion) -> Unit,
) {
    val aspect = (originalBitmap.width.toFloat() / originalBitmap.height.toFloat().coerceAtLeast(1f))
        .coerceIn(0.45f, 2.2f)
    val origImage = remember(originalBitmap) { originalBitmap.asImageBitmap() }
    val cleanImage = remember(cleanedBitmap) { cleanedBitmap?.asImageBitmap() }

    val latestRegions by rememberUpdatedState(regions)
    val latestSelectedId by rememberUpdatedState(selectedRegionId)
    val handleRadiusPx = with(LocalDensity.current) { 26.dp.toPx() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0F172A))
            .testTag("wm_remover_preview_canvas"),
    ) {
        val canvasW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val canvasH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        // Base Original Image
        Image(
            bitmap = origImage,
            contentDescription = "Original media preview",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )

        // Cleaned Image clipped to Before/After split wipe
        if (cleanImage != null && compareSplitFraction > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val splitX = size.width * (1f - compareSplitFraction)
                clipRect(left = splitX, top = 0f, right = size.width, bottom = size.height) {
                    drawImage(
                        image = cleanImage,
                        dstSize = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    )
                }
                if (compareSplitFraction in 0.03f..0.97f) {
                    drawLine(
                        color = Color.White,
                        start = Offset(splitX, 0f),
                        end = Offset(splitX, size.height),
                        strokeWidth = 3f,
                    )
                }
            }
        }

        // Interactive draggable & resizable watermark boxes overlay
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(canvasW, canvasH) {
                    var activeRegionId: String? = null
                    var activeHandle: BoxDragHandle? = null

                    detectDragGestures(
                        onDragStart = { start ->
                            // Hit-test corners first, then box interior (prioritizing selected region)
                            val ordered = latestRegions.sortedByDescending { it.id == latestSelectedId }
                            activeRegionId = null
                            activeHandle = null

                            for (r in ordered) {
                                val l = r.left * canvasW
                                val t = r.top * canvasH
                                val ri = r.right * canvasW
                                val b = r.bottom * canvasH

                                val corners = listOf(
                                    BoxDragHandle.TOP_LEFT to Offset(l, t),
                                    BoxDragHandle.TOP_RIGHT to Offset(ri, t),
                                    BoxDragHandle.BOTTOM_LEFT to Offset(l, b),
                                    BoxDragHandle.BOTTOM_RIGHT to Offset(ri, b),
                                )
                                val hitCorner = corners.minByOrNull { hypot(start.x - it.second.x, start.y - it.second.y) }
                                if (hitCorner != null && hypot(start.x - hitCorner.second.x, start.y - hitCorner.second.y) <= handleRadiusPx) {
                                    activeRegionId = r.id
                                    activeHandle = hitCorner.first
                                    onSelectRegion(r.id)
                                    break
                                }
                                if (start.x in l..ri && start.y in t..b) {
                                    activeRegionId = r.id
                                    activeHandle = BoxDragHandle.MOVE
                                    onSelectRegion(r.id)
                                    break
                                }
                            }
                        },
                        onDragEnd = {
                            activeRegionId = null
                            activeHandle = null
                        },
                        onDragCancel = {
                            activeRegionId = null
                            activeHandle = null
                        },
                        onDrag = { change, dragAmount ->
                            val rId = activeRegionId ?: return@detectDragGestures
                            val handle = activeHandle ?: return@detectDragGestures
                            val current = latestRegions.firstOrNull { it.id == rId } ?: return@detectDragGestures
                            change.consume()

                            val dx = dragAmount.x / canvasW
                            val dy = dragAmount.y / canvasH
                            val updated = when (handle) {
                                BoxDragHandle.MOVE -> {
                                    val w = current.width
                                    val h = current.height
                                    val newL = (current.left + dx).coerceIn(0f, 1f - w)
                                    val newT = (current.top + dy).coerceIn(0f, 1f - h)
                                    current.copy(left = newL, top = newT, right = newL + w, bottom = newT + h)
                                }
                                BoxDragHandle.TOP_LEFT -> current.copy(
                                    left = (current.left + dx).coerceIn(0f, current.right - WatermarkRegion.MIN_SIZE),
                                    top = (current.top + dy).coerceIn(0f, current.bottom - WatermarkRegion.MIN_SIZE),
                                )
                                BoxDragHandle.TOP_RIGHT -> current.copy(
                                    right = (current.right + dx).coerceIn(current.left + WatermarkRegion.MIN_SIZE, 1f),
                                    top = (current.top + dy).coerceIn(0f, current.bottom - WatermarkRegion.MIN_SIZE),
                                )
                                BoxDragHandle.BOTTOM_LEFT -> current.copy(
                                    left = (current.left + dx).coerceIn(0f, current.right - WatermarkRegion.MIN_SIZE),
                                    bottom = (current.bottom + dy).coerceIn(current.top + WatermarkRegion.MIN_SIZE, 1f),
                                )
                                BoxDragHandle.BOTTOM_RIGHT -> current.copy(
                                    right = (current.right + dx).coerceIn(current.left + WatermarkRegion.MIN_SIZE, 1f),
                                    bottom = (current.bottom + dy).coerceIn(current.top + WatermarkRegion.MIN_SIZE, 1f),
                                )
                            }
                            onUpdateRegion(updated)
                        },
                    )
                },
        ) {
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            for (r in regions) {
                val isSelected = r.id == selectedRegionId
                val l = r.left * size.width
                val t = r.top * size.height
                val w = (r.right - r.left) * size.width
                val h = (r.bottom - r.top) * size.height
                val strokeColor = if (isSelected) Color(0xFF10B981) else Color(0xFF38BDF8)

                drawRect(
                    color = strokeColor.copy(alpha = if (isSelected) 0.14f else 0.08f),
                    topLeft = Offset(l, t),
                    size = Size(w, h),
                )
                drawRect(
                    color = strokeColor,
                    topLeft = Offset(l, t),
                    size = Size(w, h),
                    style = Stroke(width = if (isSelected) 3.5f else 2.2f, pathEffect = dashEffect),
                )

                val rHandle = if (isSelected) 10f else 7f
                listOf(
                    Offset(l, t),
                    Offset(l + w, t),
                    Offset(l, t + h),
                    Offset(l + w, t + h),
                ).forEach { pt ->
                    drawCircle(color = Color.White, radius = rHandle + 2f, center = pt)
                    drawCircle(color = strokeColor, radius = rHandle, center = pt)
                }
            }
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
            color = InkSlate,
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = ClipperIndigo,
                activeTrackColor = ClipperIndigo,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
        )
    }
}

private fun formatSeconds(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
