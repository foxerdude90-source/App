package com.example.ui.features.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.music.BeatAnalysisProfile
import com.example.core.music.DeepResearchReport
import com.example.core.music.DeepResearchStep
import com.example.core.music.DeepResearchStepStatus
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
import java.util.Locale

/**
 * Displays real extracted Beat Grid timestamps, BPM + Half/Double-time candidates,
 * Beat Regularity %, Rhythm Classification, and 3-Band Kick/Snare/Hi-Hat energy distribution.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BeatAndRhythmBreakdownCard(
    profile: BeatAnalysisProfile,
    modifier: Modifier = Modifier,
) {
    StudioCard(
        modifier = modifier.testTag("music_beat_rhythm_card"),
        borderColor = ClipperCyan.copy(alpha = 0.30f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.AutoGraph, contentDescription = null, tint = ClipperCyan, modifier = Modifier.size(19.dp))
                Text(
                    text = "Beat & Rhythm Tracker",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                )
            }
            Surface(color = ClipperCyanSoft, shape = RoundedCornerShape(6.dp)) {
                Text(
                    text = "${profile.beatCount} BEATS",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = ClipperCyan,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Tempo + Regularity + Rhythm Classification Chips
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (profile.bpm > 0f) {
                TelemetryChip("Tempo", "${String.format(Locale.US, "%.1f", profile.bpm)} BPM", ClipperCyan, ClipperCyanSoft)
                TelemetryChip("Half / 2x", "${profile.halfTimeBpm.toInt()} / ${profile.doubleTimeBpm.toInt()}", ClipperIndigo, ClipperIndigoSoft)
            }
            TelemetryChip("Steadiness", "${profile.beatRegularityPercent}%", ClipperEmerald, ClipperEmeraldSoft)
            TelemetryChip("Groove", profile.rhythmLabel, ClipperMagenta, ClipperMagentaSoft)
        }

        // Real Beat Grid Timeline Canvas plotting every detected onset timestamp
        if (profile.beatTimestampsSec.isNotEmpty() && profile.sampleDurationSec > 0.5f) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Detected Beat Grid (0.0s – ${String.format(Locale.US, "%.1f", profile.sampleDurationSec)}s)",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = InkSlate,
                    )
                    Text(
                        text = "${profile.beatTimestampsSec.size} hits",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = ClipperCyan,
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0B1120)),
                ) {
                    val dur = profile.sampleDurationSec.coerceAtLeast(1f)
                    // Center baseline
                    drawLine(
                        color = Color(0xFF1E293B),
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = 1.5f,
                    )
                    profile.beatTimestampsSec.forEachIndexed { idx, tSec ->
                        val x = ((tSec / dur).coerceIn(0f, 1f)) * size.width
                        val isDownbeat = (idx % 4 == 0)
                        val barH = if (isDownbeat) size.height * 0.78f else size.height * 0.48f
                        val topY = (size.height - barH) * 0.5f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = if (isDownbeat) {
                                    listOf(Color(0xFF22D3EE), Color(0xFF6366F1))
                                } else {
                                    listOf(Color(0xFF38BDF8).copy(alpha = 0.7f), Color(0xFF818CF8).copy(alpha = 0.65f))
                                },
                                startY = topY,
                                endY = topY + barH,
                            ),
                            topLeft = Offset((x - 2f).coerceAtLeast(0f), topY),
                            size = Size(if (isDownbeat) 4.5f else 3f, barH),
                            cornerRadius = CornerRadius(2f, 2f),
                        )
                    }
                }
            }
        }

        // 3-Band Frequency Percussion & Melodic Energy Bars
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BandEnergyRow("Kick / Sub-Bass (20–160Hz)", profile.subBassEnergy, ClipperMagenta)
            BandEnergyRow("Snare / Vocals (160Hz–2.4kHz)", profile.midSnareEnergy, ClipperIndigo)
            BandEnergyRow("Hi-Hat / Transients (2.4–8kHz)", profile.highHatEnergy, ClipperCyan)
        }
    }
}

@Composable
private fun BandEnergyRow(label: String, ratio: Float, accent: Color) {
    val pct = (ratio.coerceIn(0f, 1f) * 100f).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = InkSlate)
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold),
                color = accent,
            )
        }
        LinearProgressIndicator(
            progress = { ratio.coerceIn(0.02f, 1f) },
            color = accent,
            trackColor = StudioSnow,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp)),
        )
    }
}

/**
 * Live & completed 6-Stage Deep Internal Music Research Feed showing every open engine searched,
 * elapsed latency, and mathematical verification scores (Acoustic, Beat/BPM, Lyric Overlap, Chroma).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeepResearchTraceCard(
    steps: List<DeepResearchStep>,
    report: DeepResearchReport?,
    isRunning: Boolean,
    modifier: Modifier = Modifier,
) {
    if (steps.isEmpty() && report == null) return

    StudioCard(
        modifier = modifier.testTag("music_deep_research_card"),
        borderColor = ClipperIndigo.copy(alpha = 0.28f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.TravelExplore, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(19.dp))
                Text(
                    text = if (isRunning) "Deep Internal Research (Live)" else "Deep Research Evidence",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                )
            }
            report?.let { rep ->
                Surface(color = ClipperIndigoSoft, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = "${rep.sourcesSearchedCount} SOURCES • ${rep.windowsScannedCount}W",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = ClipperIndigo,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Verification Evidence Badges
        report?.let { rep ->
            val hasEvidence = rep.beatMatchScorePercent != null ||
                rep.lyricMatchScorePercent != null ||
                (rep.acousticVerifyScorePercent ?: 0) > 0 ||
                (rep.chromaSimilarityPercent ?: 0) > 0
            if (hasEvidence) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rep.acousticVerifyScorePercent?.takeIf { it > 0 }?.let { score ->
                        TelemetryChip("Preview Verify", "$score%", ClipperEmerald, ClipperEmeraldSoft)
                    }
                    rep.beatMatchScorePercent?.let { bm ->
                        val bpmHint = rep.candidateBpm?.let { " (${it.toInt()} BPM)" }.orEmpty()
                        TelemetryChip("Beat Match", "$bm%$bpmHint", ClipperCyan, ClipperCyanSoft)
                    }
                    rep.lyricMatchScorePercent?.let { lm ->
                        TelemetryChip("Lyric Overlap", "$lm%", ClipperMagenta, ClipperMagentaSoft)
                    }
                    rep.chromaSimilarityPercent?.takeIf { it > 0 }?.let { cs ->
                        TelemetryChip("Harmony", "$cs%", ClipperAmber, ClipperAmberSoft)
                    }
                }
            }
        }

        // Stage-by-Stage Research Timeline
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.forEach { step ->
                Surface(
                    color = StudioSnow,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        0.75.dp,
                        when (step.status) {
                            DeepResearchStepStatus.MATCHED -> ClipperEmerald.copy(alpha = 0.4f)
                            DeepResearchStepStatus.RUNNING -> ClipperIndigo.copy(alpha = 0.4f)
                            DeepResearchStepStatus.FAILED -> ClipperRose.copy(alpha = 0.35f)
                            else -> StudioBorder
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (step.status) {
                                DeepResearchStepStatus.RUNNING -> CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ClipperIndigo,
                                )
                                DeepResearchStepStatus.MATCHED -> Icon(
                                    Icons.Outlined.CheckCircle,
                                    contentDescription = "Matched",
                                    tint = ClipperEmerald,
                                    modifier = Modifier.size(18.dp),
                                )
                                DeepResearchStepStatus.CHECKED -> Icon(
                                    Icons.Outlined.GraphicEq,
                                    contentDescription = "Checked",
                                    tint = ClipperCyan,
                                    modifier = Modifier.size(17.dp),
                                )
                                DeepResearchStepStatus.SKIPPED -> Icon(
                                    Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = "Skipped",
                                    tint = InkSlate,
                                    modifier = Modifier.size(16.dp),
                                )
                                DeepResearchStepStatus.FAILED -> Icon(
                                    Icons.Outlined.ErrorOutline,
                                    contentDescription = "Failed",
                                    tint = ClipperRose,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = step.stageTitle,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = InkObsidian,
                                )
                                if (step.elapsedMs > 0L) {
                                    Text(
                                        text = if (step.elapsedMs >= 1000L) {
                                            String.format(Locale.US, "%.1fs", step.elapsedMs / 1000f)
                                        } else {
                                            "${step.elapsedMs}ms"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = InkSlate,
                                    )
                                }
                            }
                            Text(
                                text = step.sourceLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = ClipperIndigo,
                            )
                            Text(
                                text = step.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                    }
                }
            }
        }
    }
}
