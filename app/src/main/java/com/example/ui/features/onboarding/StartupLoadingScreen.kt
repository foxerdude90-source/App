package com.example.ui.features.onboarding

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Classic plain white startup loading screen featuring only a centered, mathematically
 * animated V-shape loader (no top version tag, no bottom progress bar, and no text clutter).
 */
@Composable
fun StartupLoadingScreen(
    @Suppress("UNUSED_PARAMETER") state: AppStartupUiState,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "v_shape_loader_transition")

    val cycleProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "v_stroke_cycle",
    )

    val breathingScale by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "v_breathing_scale",
    )

    val innerPulseAlpha by infinite.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "v_inner_pulse",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .testTag("startup_loading_screen"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(112.dp)
                .testTag("animated_v_loader"),
        ) {
            val w = size.width
            val h = size.height

            // Primary outer V path: top-left -> bottom-center apex -> top-right
            val topLeft = Offset(w * 0.18f, h * 0.20f)
            val bottomApex = Offset(w * 0.50f, h * 0.82f)
            val topRight = Offset(w * 0.82f, h * 0.20f)

            val outerVPath = Path().apply {
                moveTo(topLeft.x, topLeft.y)
                lineTo(bottomApex.x, bottomApex.y)
                lineTo(topRight.x, topRight.y)
            }

            // Inner accent V chevron
            val innerTopLeft = Offset(w * 0.31f, h * 0.20f)
            val innerApex = Offset(w * 0.50f, h * 0.58f)
            val innerTopRight = Offset(w * 0.69f, h * 0.20f)

            val innerVPath = Path().apply {
                moveTo(innerTopLeft.x, innerTopLeft.y)
                lineTo(innerApex.x, innerApex.y)
                lineTo(innerTopRight.x, innerTopRight.y)
            }

            val mainStrokeWidth = 11.dp.toPx()
            val innerStrokeWidth = 5.dp.toPx()

            scale(scale = breathingScale, pivot = Offset(w * 0.5f, h * 0.5f)) {
                // 1. Subtle neutral V track on plain white background
                drawPath(
                    path = outerVPath,
                    color = Color(0xFFECEFF5),
                    style = Stroke(
                        width = mainStrokeWidth,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // 2. Inner precision V chevron pulse
                drawPath(
                    path = innerVPath,
                    color = Color(0xFFB71C1C).copy(alpha = innerPulseAlpha * 0.38f),
                    style = Stroke(
                        width = innerStrokeWidth,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // 3. Animated V-stroke wave traveling along the V geometry
                val measure = PathMeasure()
                measure.setPath(outerVPath, false)
                val totalLength = measure.length

                if (totalLength > 0f) {
                    val activeSegment = Path()
                    val head = ((cycleProgress * 1.35f).coerceAtMost(1f)) * totalLength
                    val tail = (((cycleProgress * 1.35f) - 0.55f).coerceIn(0f, 1f)) * totalLength

                    if (head > tail) {
                        measure.getSegment(
                            startDistance = tail,
                            stopDistance = head,
                            destination = activeSegment,
                            startWithMoveTo = true,
                        )
                        drawPath(
                            path = activeSegment,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFFD32F2F),
                                    Color(0xFFB71C1C),
                                    Color(0xFF4338CA),
                                ),
                                start = topLeft,
                                end = topRight,
                            ),
                            style = Stroke(
                                width = mainStrokeWidth,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }
                }
            }
        }
    }
}
