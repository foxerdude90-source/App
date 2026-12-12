package com.example.ui.features.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.media.MediaStoreSaver
import com.example.core.studio.WatermarkBadgeColorPresets
import com.example.core.studio.WatermarkFont
import com.example.core.studio.WatermarkLogoShape
import com.example.core.studio.WatermarkMode
import com.example.core.studio.WatermarkPosition
import com.example.core.studio.WatermarkStyle
import com.example.core.studio.WatermarkTextColorPresets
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
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatermarkWorkspace(
    state: StudioUiState,
    viewModel: StudioViewModel,
) {
    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.setWatermarkLogoUri(uri)
        }
    }

    StudioCard {
        Text("Hardware Watermark Burner Pro", style = MaterialTheme.typography.titleMedium)
        if (state.selectedVideo?.localUri == null) {
            EmptyToolHint("Pick a video above to burn 16 studio fonts, transparent/solid text badges, or a transparent custom logo directly into every frame.")
            return@StudioCard
        }

        val cfg = state.watermarkConfig
        val frame = state.watermarkBaseFrame
        val previewAspect = remember(frame, state.selectedVideo) {
            val w = frame?.width ?: state.selectedVideo.width.takeIf { it > 0 } ?: 16
            val h = frame?.height ?: state.selectedVideo.height.takeIf { it > 0 } ?: 9
            (w.toFloat() / h.toFloat()).coerceIn(0.62f, 1.9f)
        }

        // Live WYSIWYG Video + Watermark Preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(224.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(InkObsidian)
                .border(1.dp, StudioBorder, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .aspectRatio(previewAspect)
                    .fillMaxSize(),
            ) {
                if (frame != null) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = "Video frame preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                state.watermarkOverlayPreview?.let { overlay ->
                    Image(
                        bitmap = overlay.asImageBitmap(),
                        contentDescription = "Live watermark overlay preview",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Surface(
                color = InkObsidian.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Text(
                    text = "LIVE PREVIEW • ${cfg.style.label}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // Mode: Text Only / Logo Only / Logo + Text
        Text("Watermark Mode", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WatermarkMode.entries.forEach { mode ->
                ChoicePill(
                    text = mode.label,
                    selected = cfg.mode == mode,
                    onClick = { viewModel.updateWatermark { it.copy(mode = mode) } },
                    accentColor = ClipperIndigo,
                    accentSoft = ClipperIndigoSoft,
                    modifier = Modifier.testTag("watermark_mode_${mode.name.lowercase()}"),
                )
            }
        }

        // Logo Watermark Section (supports native transparent PNG + auto BG knock-out)
        if (cfg.mode != WatermarkMode.TEXT_ONLY) {
            Surface(
                color = StudioSnow,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Custom Logo Watermark", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Supports transparent PNGs or auto-removes solid backgrounds",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                        if (cfg.logoUriString != null) {
                            IconButton(
                                onClick = viewModel::clearWatermarkLogo,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove logo", tint = ClipperRose)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Transparency checkerboard thumbnail showing true alpha cutout
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            AlphaCheckerboardCanvas(modifier = Modifier.fillMaxSize())
                            val logoBmp = state.watermarkLogoPreview
                            if (logoBmp != null) {
                                Image(
                                    bitmap = logoBmp.asImageBitmap(),
                                    contentDescription = "Selected transparent logo preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(4.dp),
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = InkSlate,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                logoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("watermark_pick_logo_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.55f)),
                        ) {
                            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (cfg.logoUriString == null) "Pick Logo (PNG/JPG)" else "Change Logo",
                                color = InkObsidian,
                            )
                        }
                    }

                    if (cfg.logoUriString != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ChoicePill(
                                text = if (cfg.logoAutoTransparentBg) "Auto Transparent BG ON" else "Auto Transparent BG",
                                selected = cfg.logoAutoTransparentBg,
                                onClick = {
                                    viewModel.updateWatermark { it.copy(logoAutoTransparentBg = !it.logoAutoTransparentBg) }
                                },
                                accentColor = ClipperEmerald,
                                accentSoft = ClipperEmeraldSoft,
                                modifier = Modifier.testTag("watermark_logo_auto_transparent"),
                            )
                            ChoicePill(
                                text = if (cfg.logoMonochromeWhite) "White Translucent Stamp ON" else "White Translucent Stamp",
                                selected = cfg.logoMonochromeWhite,
                                onClick = {
                                    viewModel.updateWatermark { it.copy(logoMonochromeWhite = !it.logoMonochromeWhite) }
                                },
                                accentColor = ClipperCyan,
                                accentSoft = ClipperCyanSoft,
                                modifier = Modifier.testTag("watermark_logo_mono_white"),
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WatermarkLogoShape.entries.forEach { shape ->
                                ChoicePill(
                                    text = shape.label,
                                    selected = cfg.logoShape == shape,
                                    onClick = { viewModel.updateWatermark { it.copy(logoShape = shape) } },
                                    accentColor = ClipperIndigo,
                                    accentSoft = ClipperIndigoSoft,
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Logo Opacity", style = MaterialTheme.typography.labelLarge)
                            Text("${(cfg.logoOpacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
                        }
                        Slider(
                            value = cfg.logoOpacity,
                            onValueChange = { v -> viewModel.updateWatermark { it.copy(logoOpacity = v) } },
                            valueRange = 0.12f..1.0f,
                            colors = SliderDefaults.colors(thumbColor = ClipperEmerald, activeTrackColor = ClipperEmerald),
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Logo Size", style = MaterialTheme.typography.labelLarge)
                            Text(String.format(Locale.US, "%.2f×", cfg.logoScaleFactor), style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
                        }
                        Slider(
                            value = cfg.logoScaleFactor,
                            onValueChange = { v -> viewModel.updateWatermark { it.copy(logoScaleFactor = v) } },
                            valueRange = 0.5f..2.0f,
                            colors = SliderDefaults.colors(thumbColor = ClipperEmerald, activeTrackColor = ClipperEmerald),
                        )
                    }
                }
            }
        }

        // Text Label & Font Selector
        if (cfg.mode != WatermarkMode.LOGO_ONLY) {
            OutlinedTextField(
                value = cfg.text,
                onValueChange = { txt -> viewModel.updateWatermark { it.copy(text = txt) } },
                label = { Text("Watermark Label") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ClipperIndigo,
                    unfocusedBorderColor = StudioBorder,
                    focusedContainerColor = StudioWhite,
                    unfocusedContainerColor = StudioSnow,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("watermark_text_input"),
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Typography (${WatermarkFont.entries.size} Studio Fonts)", style = MaterialTheme.typography.labelLarge)
                Text(cfg.font.category, style = MaterialTheme.typography.labelSmall, color = ClipperIndigo)
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(WatermarkFont.entries, key = { it.name }) { font ->
                    val selected = cfg.font == font
                    val fontFamily = remember(font.fontResId) { FontFamily(Font(font.fontResId)) }
                    Surface(
                        onClick = { viewModel.updateWatermark { it.copy(font = font) } },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) ClipperIndigoSoft else StudioWhite,
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) ClipperIndigo else StudioBorder),
                        modifier = Modifier.testTag("watermark_font_${font.name.lowercase()}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = font.label,
                                fontFamily = fontFamily,
                                fontSize = 15.sp,
                                color = if (selected) ClipperIndigo else InkObsidian,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = font.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSlate,
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChoicePill(
                    text = if (cfg.isBold) "Bold ON" else "Regular Weight",
                    selected = cfg.isBold,
                    onClick = { viewModel.updateWatermark { it.copy(isBold = !it.isBold) } },
                    accentColor = ClipperIndigo,
                    accentSoft = ClipperIndigoSoft,
                )
                ChoicePill(
                    text = if (cfg.isItalic) "Italic ON" else "Italic",
                    selected = cfg.isItalic,
                    onClick = { viewModel.updateWatermark { it.copy(isItalic = !it.isItalic) } },
                    accentColor = ClipperIndigo,
                    accentSoft = ClipperIndigoSoft,
                )
                ChoicePill(
                    text = if (cfg.shadowEnabled) "Drop Shadow ON" else "No Shadow",
                    selected = cfg.shadowEnabled,
                    onClick = { viewModel.updateWatermark { it.copy(shadowEnabled = !it.shadowEnabled) } },
                    accentColor = ClipperCyan,
                    accentSoft = ClipperCyanSoft,
                )
            }
        }

        // Watermark Styles: Transparent vs Non-Transparent Text & Badges
        Text("Watermark Style (Transparent & Solid)", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WatermarkStyle.entries.forEach { style ->
                ChoicePill(
                    text = style.label,
                    selected = cfg.style == style,
                    onClick = {
                        viewModel.updateWatermark {
                            it.copy(
                                style = style,
                                pillBackdrop = style == WatermarkStyle.TRANSLUCENT_PILL ||
                                    style == WatermarkStyle.SOLID_BADGE ||
                                    style == WatermarkStyle.GLASS_BORDER,
                            )
                        }
                    },
                    accentColor = ClipperCyan,
                    accentSoft = ClipperCyanSoft,
                    modifier = Modifier.testTag("watermark_style_${style.name.lowercase()}"),
                )
            }
        }
        Text(
            text = cfg.style.description,
            style = MaterialTheme.typography.bodySmall,
            color = InkSlate,
        )

        // Color Swatches
        if (cfg.mode != WatermarkMode.LOGO_ONLY) {
            Text("Text & Outline Color", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(WatermarkTextColorPresets, key = { it.name }) { opt ->
                    ColorSwatchCircle(
                        name = opt.name,
                        color = Color(opt.argb),
                        selected = cfg.textColorArgb == opt.argb,
                        onClick = { viewModel.updateWatermark { it.copy(textColorArgb = opt.argb) } },
                    )
                }
            }
        }

        val usesBadgeBg = cfg.style == WatermarkStyle.TRANSLUCENT_PILL ||
            cfg.style == WatermarkStyle.SOLID_BADGE ||
            cfg.style == WatermarkStyle.GLASS_BORDER
        if (usesBadgeBg) {
            Text("Badge Backdrop Color", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(WatermarkBadgeColorPresets, key = { it.name }) { opt ->
                    ColorSwatchCircle(
                        name = opt.name,
                        color = Color(opt.argb),
                        selected = cfg.badgeColorArgb == opt.argb,
                        onClick = { viewModel.updateWatermark { it.copy(badgeColorArgb = opt.argb) } },
                    )
                }
            }
        }

        // 9-Point Visual Placement Grid (hidden when Diagonal Tiled covers entire frame)
        if (cfg.style != WatermarkStyle.DIAGONAL_TILED) {
            Text("9-Point Placement Grid", style = MaterialTheme.typography.labelLarge)
            val rows = remember {
                listOf(
                    listOf(WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_CENTER, WatermarkPosition.TOP_RIGHT),
                    listOf(WatermarkPosition.CENTER_LEFT, WatermarkPosition.CENTER, WatermarkPosition.CENTER_RIGHT),
                    listOf(WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_CENTER, WatermarkPosition.BOTTOM_RIGHT),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { rowPositions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowPositions.forEach { pos ->
                            val selected = cfg.position == pos
                            Surface(
                                onClick = { viewModel.updateWatermark { it.copy(position = pos) } },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) ClipperIndigoSoft else StudioWhite,
                                border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) ClipperIndigo else StudioBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("watermark_pos_${pos.name.lowercase()}"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = pos.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (selected) ClipperIndigo else InkObsidian,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sliders: Opacity, Scale, Letter Spacing, Rotation, Edge Margin
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Opacity", style = MaterialTheme.typography.labelLarge)
            Text("${(cfg.opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
        }
        Slider(
            value = cfg.opacity,
            onValueChange = { v -> viewModel.updateWatermark { it.copy(opacity = v) } },
            valueRange = 0.12f..1.0f,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Text Size Scale", style = MaterialTheme.typography.labelLarge)
            Text(String.format(Locale.US, "%.2f×", cfg.scaleFactor), style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
        }
        Slider(
            value = cfg.scaleFactor,
            onValueChange = { v -> viewModel.updateWatermark { it.copy(scaleFactor = v) } },
            valueRange = 0.55f..2.2f,
        )

        if (cfg.mode != WatermarkMode.LOGO_ONLY) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Letter Spacing", style = MaterialTheme.typography.labelLarge)
                Text(String.format(Locale.US, "%.2f em", cfg.letterSpacingEm), style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
            }
            Slider(
                value = cfg.letterSpacingEm,
                onValueChange = { v -> viewModel.updateWatermark { it.copy(letterSpacingEm = v) } },
                valueRange = -0.02f..0.28f,
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Rotation Angle", style = MaterialTheme.typography.labelLarge)
            Text("${cfg.rotationDegrees.roundToInt()}°", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
        }
        Slider(
            value = cfg.rotationDegrees,
            onValueChange = { v -> viewModel.updateWatermark { it.copy(rotationDegrees = v) } },
            valueRange = -45f..45f,
        )

        if (cfg.style != WatermarkStyle.DIAGONAL_TILED) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Edge Padding", style = MaterialTheme.typography.labelLarge)
                Text("${(cfg.marginFraction * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
            }
            Slider(
                value = cfg.marginFraction,
                onValueChange = { v -> viewModel.updateWatermark { it.copy(marginFraction = v) } },
                valueRange = 0.015f..0.12f,
            )
        }

        Button(
            onClick = viewModel::exportWatermarkedVideo,
            enabled = !state.isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("studio_watermark_export_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
        ) {
            Icon(Icons.Outlined.BrandingWatermark, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Burn Watermark & Export")
        }
    }
}

@Composable
private fun ColorSwatchCircle(
    name: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val isLight = (color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f) > 0.65f
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = "Select $name color" }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(color)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) ClipperIndigo else StudioBorder,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = if (isLight) InkObsidian else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun AlphaCheckerboardCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val tile = 8.dp.toPx().coerceAtLeast(6f)
        val cols = (size.width / tile).toInt() + 1
        val rows = (size.height / tile).toInt() + 1
        val light = Color(0xFFF1F5F9)
        val dark = Color(0xFFCBD5E1)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                drawRect(
                    color = if ((r + c) % 2 == 0) light else dark,
                    topLeft = Offset(c * tile, r * tile),
                    size = Size(tile, tile),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AudioDspWorkspace(
    state: StudioUiState,
    viewModel: StudioViewModel,
) {
    StudioCard {
        Text("PCM Audio DSP Booster & Limiter", style = MaterialTheme.typography.titleMedium)
        if (state.selectedVideo?.localUri == null) {
            EmptyToolHint("Pick a video above to amplify quiet audio up to +18 dB with an analog tanh soft-clipping limiter and smooth fade envelopes.")
            return@StudioCard
        }

        val cfg = state.audioDspConfig
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Gain Level", style = MaterialTheme.typography.labelLarge)
            Text(
                text = String.format(Locale.US, "%+.1f dB", cfg.gainDb),
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                color = ClipperRose,
            )
        }
        Slider(
            value = cfg.gainDb,
            onValueChange = { v -> viewModel.updateAudioDsp { it.copy(gainDb = v) } },
            valueRange = -24f..18f,
            enabled = !cfg.muteAudio,
            colors = SliderDefaults.colors(thumbColor = ClipperRose, activeTrackColor = ClipperRose),
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Fade-In Envelope", style = MaterialTheme.typography.labelLarge)
            Text("${cfg.fadeInMs} ms", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
        }
        Slider(
            value = cfg.fadeInMs.toFloat(),
            onValueChange = { v -> viewModel.updateAudioDsp { it.copy(fadeInMs = v.toLong()) } },
            valueRange = 0f..4000f,
            enabled = !cfg.muteAudio,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Fade-Out Envelope", style = MaterialTheme.typography.labelLarge)
            Text("${cfg.fadeOutMs} ms", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
        }
        Slider(
            value = cfg.fadeOutMs.toFloat(),
            onValueChange = { v -> viewModel.updateAudioDsp { it.copy(fadeOutMs = v.toLong()) } },
            valueRange = 0f..4000f,
            enabled = !cfg.muteAudio,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoicePill(
                text = if (cfg.softLimiter) "tanh Soft Limiter ON" else "Hard Clip",
                selected = cfg.softLimiter,
                onClick = { viewModel.updateAudioDsp { it.copy(softLimiter = !it.softLimiter) } },
                accentColor = ClipperEmerald,
                accentSoft = ClipperEmeraldSoft,
            )
            ChoicePill(
                text = if (cfg.muteAudio) "Mute / Strip Audio ON" else "Keep & Process Audio",
                selected = cfg.muteAudio,
                onClick = { viewModel.updateAudioDsp { it.copy(muteAudio = !it.muteAudio) } },
                accentColor = ClipperRose,
                accentSoft = ClipperRoseSoft,
            )
        }

        Button(
            onClick = viewModel::exportAudioDspVideo,
            enabled = !state.isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("studio_audio_dsp_export_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ClipperRose),
        ) {
            Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (cfg.muteAudio) "Strip Audio Track & Save" else "Apply PCM Audio DSP & Save")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FrameGrabberWorkspace(
    state: StudioUiState,
    viewModel: StudioViewModel,
) {
    val video = state.selectedVideo
    StudioCard {
        Text("Frame Grabber & Storyboard Contact Sheet", style = MaterialTheme.typography.titleMedium)
        if (video?.localUri == null) {
            EmptyToolHint("Pick a video above to scrub to any exact millisecond for a lossless PNG frame or generate a 3×3 / 4×4 timestamped storyboard sheet.")
            return@StudioCard
        }

        state.grabbedFrame?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Extracted video frame",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(InkObsidian),
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Exact Timestamp", style = MaterialTheme.typography.labelLarge)
            Text(
                text = "${MediaStoreSaver.formatDurationMs(state.grabPositionMs)} (${state.grabPositionMs} ms)",
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                color = ClipperCyan,
            )
        }
        Slider(
            value = state.grabPositionMs.toFloat(),
            onValueChange = { viewModel.setGrabPositionMs(it.toLong()) },
            valueRange = 0f..video.durationMs.coerceAtLeast(1000L).toFloat(),
            colors = SliderDefaults.colors(thumbColor = ClipperCyan, activeTrackColor = ClipperCyan),
        )

        Button(
            onClick = viewModel::saveGrabbedFramePng,
            enabled = state.grabbedFrame != null && !state.isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("studio_grab_frame_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan),
        ) {
            Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Save Lossless PNG Still Frame")
        }

        Text("Storyboard Contact Sheet Grid", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(2, 3, 4).forEach { g ->
                ChoicePill(
                    text = "${g}×${g} (${g * g} frames)",
                    selected = state.contactSheetGrid == g,
                    onClick = { viewModel.setContactSheetGrid(g) },
                    accentColor = ClipperIndigo,
                    accentSoft = ClipperIndigoSoft,
                )
            }
        }

        OutlinedButton(
            onClick = viewModel::generateAndSaveContactSheet,
            enabled = !state.isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("studio_contact_sheet_button"),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.5f)),
        ) {
            Icon(Icons.Outlined.GridView, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Generate & Save ${state.contactSheetGrid}×${state.contactSheetGrid} Contact Sheet", color = InkObsidian)
        }

        state.contactSheetPreview?.let { sheet ->
            Image(
                bitmap = sheet.asImageBitmap(),
                contentDescription = "Storyboard contact sheet",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoLooperWorkspace(
    state: StudioUiState,
    viewModel: StudioViewModel,
) {
    val video = state.selectedVideo
    StudioCard {
        Text("Seamless Video Looper", style = MaterialTheme.typography.titleMedium)
        if (video?.localUri == null) {
            EmptyToolHint("Pick a short video above to stitch 2×–5× seamless continuous repeats into a single MP4 clip.")
            return@StudioCard
        }

        Text("Repeat Count", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(2, 3, 4, 5).forEach { n ->
                ChoicePill(
                    text = "${n}× Loop",
                    selected = state.loopCount == n,
                    onClick = { viewModel.setLoopCount(n) },
                    accentColor = ClipperMagenta,
                    accentSoft = ClipperMagentaSoft,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Loop Playback Speed", style = MaterialTheme.typography.labelLarge)
            Text(String.format(Locale.US, "%.2f×", state.loopSpeed), style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono))
        }
        Slider(
            value = state.loopSpeed,
            onValueChange = viewModel::setLoopSpeed,
            valueRange = 0.5f..2.5f,
            colors = SliderDefaults.colors(thumbColor = ClipperMagenta, activeTrackColor = ClipperMagenta),
        )

        ChoicePill(
            text = if (state.loopMuteAudio) "Silent GIF-Style Loop" else "Keep Loop Audio",
            selected = state.loopMuteAudio,
            onClick = viewModel::toggleLoopMute,
            accentColor = ClipperAmber,
            accentSoft = ClipperAmberSoft,
        )

        val outMs = ((video.durationMs * state.loopCount) / state.loopSpeed.coerceAtLeast(0.5f)).toLong()
        TelemetryChip(
            label = "Final Looped Duration",
            value = MediaStoreSaver.formatDurationMs(outMs),
            accentColor = ClipperMagenta,
            containerColor = ClipperMagentaSoft,
        )

        Button(
            onClick = viewModel::exportLoopedVideo,
            enabled = !state.isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("studio_looper_export_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ClipperMagenta),
        ) {
            Icon(Icons.Outlined.Repeat, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Export ${state.loopCount}× Looped MP4")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ForensicsWorkspace(
    state: StudioUiState,
    viewModel: StudioViewModel,
) {
    StudioCard {
        Text("Forensic Stream Inspector & Privacy Stripper", style = MaterialTheme.typography.titleMedium)
        val report = state.forensicReport
        if (state.selectedVideo?.localUri == null || report == null) {
            EmptyToolHint("Pick a video above to inspect raw container tracks, color space, measured GOP keyframe interval, and strip GPS/camera metadata losslessly.")
            return@StudioCard
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TelemetryChip(label = "Video Codec", value = report.videoMime)
            TelemetryChip(label = "Resolution", value = report.resolution)
            TelemetryChip(label = "Frame Rate", value = report.frameRate)
            TelemetryChip(label = "Bitrate", value = report.bitrateLabel)
            TelemetryChip(label = "Color Space", value = report.colorInfo)
            TelemetryChip(
                label = "Measured GOP",
                value = if (report.keyframeIntervalMs > 0L) "${report.keyframeIntervalMs} ms" else "Single Keyframe",
                accentColor = ClipperIndigo,
                containerColor = ClipperIndigoSoft,
            )
            TelemetryChip(label = "Audio Codec", value = report.audioMime)
            if (report.audioSampleRateHz > 0) {
                TelemetryChip(label = "Audio PCM", value = "${report.audioSampleRateHz} Hz • ${report.audioChannels}ch")
            }
            TelemetryChip(
                label = "GPS Location Tag",
                value = if (report.hasLocationMetadata) "DETECTED" else "Clean",
                accentColor = if (report.hasLocationMetadata) ClipperRose else ClipperEmerald,
                containerColor = if (report.hasLocationMetadata) ClipperRoseSoft else ClipperEmeraldSoft,
            )
            TelemetryChip(label = "Tracks", value = "${report.rawTrackCount}")
        }

        Surface(
            color = StudioSnow,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.75.dp, StudioBorder),
        ) {
            Text(
                text = "Lossless Privacy Remux copies raw encoded video & audio bitstreams directly into a fresh MP4 container without re-encoding, stripping GPS location coordinates and camera/device atoms with zero quality loss.",
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
                modifier = Modifier.padding(12.dp),
            )
        }

        Button(
            onClick = viewModel::exportPrivacyStrippedVideo,
            enabled = !state.isProcessing,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("studio_privacy_strip_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
        ) {
            Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Strip Metadata & Lossless Remux")
        }
    }
}
