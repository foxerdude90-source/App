package com.example.ui.features.onboarding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.i18n.LocalAppStrings
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperMagenta
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioWhite
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun StartupLoadingScreen(
    state: AppStartupUiState,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val infinite = rememberInfiniteTransition(label = "startup_loading_motion")

    val sweepAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbital_sweep",
    )
    val pulseScale by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_halo",
    )
    val animatedProgress by animateFloatAsState(
        targetValue = state.loadingProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "loading_progress",
    )

    val stageLabel = when (state.loadingStep) {
        StartupLoadingStep.INIT_ENGINES -> strings.loadingInitEngines
        StartupLoadingStep.CHECK_HARDWARE -> strings.loadingCheckHardware
        StartupLoadingStep.SYNC_VAULT -> strings.loadingSyncVault
        StartupLoadingStep.READY -> strings.loadingReady
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF090C16),
                        Color(0xFF0F1526),
                        Color(0xFF0B1020),
                    ),
                ),
            )
            .testTag("startup_loading_screen"),
    ) {
        // Mathematical radial atmosphere + precision orbital geometry canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.41f)
            val baseRadius = size.minDimension * 0.34f

            // Ambient indigo-cyan glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ClipperIndigo.copy(alpha = 0.26f),
                        ClipperCyan.copy(alpha = 0.10f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = baseRadius * 1.65f * pulseScale,
                ),
                radius = baseRadius * 1.65f * pulseScale,
                center = center,
            )

            // Concentric technical guide rings
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = baseRadius * 0.82f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.04f),
                radius = baseRadius * 1.18f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            // Rotating precision orbital sweep arc
            rotate(degrees = sweepAngle, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.68f to Color.Transparent,
                        0.88f to ClipperCyan.copy(alpha = 0.75f),
                        1.0f to ClipperIndigo.copy(alpha = 0.95f),
                        center = center,
                    ),
                    radius = baseRadius * 0.82f,
                    center = center,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // Orbiting telemetry node dot
            val rad = Math.toRadians((sweepAngle - 90f).toDouble())
            val nodeOffset = Offset(
                x = center.x + (baseRadius * 0.82f * cos(rad)).toFloat(),
                y = center.y + (baseRadius * 0.82f * sin(rad)).toFloat(),
            )
            drawCircle(
                color = ClipperCyan,
                radius = 4.dp.toPx(),
                center = nodeOffset,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top minimal studio edition pill
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = CircleShape,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ClipperEmerald),
                    )
                    Text(
                        text = "CLIPPER STUDIO • v1.0",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            letterSpacing = 1.2.sp,
                        ),
                        color = Color(0xFFD7E0F4),
                    )
                }
            }

            // Centerpiece Logo & Brand Typography
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color(0xFF151C31),
                    border = BorderStroke(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                ClipperCyan.copy(alpha = 0.7f),
                                ClipperIndigo.copy(alpha = 0.6f),
                                ClipperMagenta.copy(alpha = 0.45f),
                            ),
                        ),
                    ),
                    shadowElevation = 18.dp,
                    modifier = Modifier.size(104.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(10.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.clipper_logo),
                            contentDescription = "Clipper app emblem",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(20.dp)),
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Clipper",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp,
                        ),
                        color = StudioWhite,
                    )
                    Text(
                        text = strings.appTagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF9AA8C7),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Bottom Real Bootstrap Telemetry + Progress Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stageLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFD5DEF2),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(animatedProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ClipperCyan,
                    )
                }

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    color = ClipperCyan,
                    trackColor = Color.White.copy(alpha = 0.10f),
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )

                val diag = state.diagnostics
                val telemetryText = if (diag != null) {
                    "${diag.cpuCores} CORES • ${diag.maxHeapMb}MB HEAP • ${diag.offlineWebSnapshots + diag.offlineComicSeries} VAULT ITEMS"
                } else {
                    "LOCALE ${state.activeLanguage.shortCode} • PREPARING LOCAL ENGINES"
                }

                Text(
                    text = telemetryText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        letterSpacing = 0.6.sp,
                    ),
                    color = Color(0xFF7B8AA8),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
