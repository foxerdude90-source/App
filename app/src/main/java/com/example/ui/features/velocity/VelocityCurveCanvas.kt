package com.example.ui.features.velocity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.velocity.DetectedBeat
import com.example.core.velocity.VelocityCurveMath
import com.example.core.velocity.VelocityKeyframe
import com.example.core.velocity.VelocitySystemMode
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperCyanSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperMagenta
import com.example.ui.theme.ClipperMagentaSoft
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Interactive Velocity Curve & Beat-Sync Graph Canvas.
 *
 * Key engineering improvements:
 * - Log-space Y-axis ticks mathematically aligned pixel-for-pixel to their horizontal gridlines
 * - Density-aware (dp -> px) hit targets (36.dp grab radius) & stroke/node sizing
 * - Zero-conflict gesture engine (`awaitEachGesture`) that locks vertical node dragging so parent
 *   LazyColumn scrolling never steals speed adjustments, while preserving page scroll on empty drags
 * - Double-tap any node to snap cleanly to 1.0x; subtle haptic tick on 1.0x & beat magnetic snaps
 * - Dual-zone color-coded rendering: Indigo/Magenta fast-rush zone (>1x) & Cyan slow-mo zone (<1x)
 * - Memoized PCHIP curve sampling so 30 Hz playhead sweeps perform zero redundant spline math
 * - Live crosshair guides, active node timestamp + speed HUD badge, and bottom X-axis time ruler
 */
@Composable
fun VelocityCurveCanvas(
    mode: VelocitySystemMode,
    keyframes: List<VelocityKeyframe>,
    selectedKeyframeId: String?,
    beats: List<DetectedBeat>,
    waveformBars: List<Float>,
    playheadNormalized: Float,
    livePreviewSpeed: Float,
    onSelectKeyframe: (String) -> Unit,
    onMoveKeyframe: (String, Float, Float) -> Unit,
    onAddKeyframe: (Float, Float) -> Unit,
    onToggleManualBeat: (Float) -> Unit,
    modifier: Modifier = Modifier,
    totalDurationMs: Long = 10_000L,
    snapToBeats: Boolean = true,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val latestKeyframes by rememberUpdatedState(keyframes)
    val latestMode by rememberUpdatedState(mode)
    val latestBeats by rememberUpdatedState(beats)
    val latestSnapToBeats by rememberUpdatedState(snapToBeats)

    var draggingId by remember { mutableStateOf<String?>(null) }
    var lastTapNodeId by remember { mutableStateOf<String?>(null) }
    var lastTapTimestampMs by remember { mutableLongStateOf(0L) }

    // Memoize high-resolution curve display samples so 30fps playhead movement never re-solves the spline
    val sampledCurve = remember(keyframes) {
        VelocityCurveMath.sampleCurveForDisplay(keyframes, samples = 160)
    }

    val selectedKf = keyframes.firstOrNull { it.id == (draggingId ?: selectedKeyframeId) }
    val activeReadoutSpeed = if (mode == VelocitySystemMode.CUSTOM_CURVE && selectedKf != null) {
        selectedKf.speed
    } else {
        livePreviewSpeed
    }
    val activeReadoutTimeMs = if (mode == VelocitySystemMode.CUSTOM_CURVE && selectedKf != null) {
        (selectedKf.t * totalDurationMs.coerceAtLeast(300L)).roundToLong()
    } else {
        (playheadNormalized * totalDurationMs.coerceAtLeast(300L)).roundToLong()
    }

    val isUnitySnapped = mode == VelocitySystemMode.CUSTOM_CURVE &&
        selectedKf != null &&
        abs(selectedKf.speed - 1.0f) < 0.015f
    val isBeatSnapped = mode == VelocitySystemMode.CUSTOM_CURVE &&
        snapToBeats &&
        selectedKf != null &&
        beats.any { abs(it.normalizedPos - selectedKf.t) < 0.008f }

    val graphHeightDp = 228.dp
    val padXDp = 14.dp
    val padYDp = 16.dp
    val yAxisTicks = remember {
        listOf(
            4.5f to "4.5×",
            2.0f to "2×",
            1.0f to "1×",
            0.5f to "0.5×",
            0.2f to "0.2×",
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = StudioSnow,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, StudioBorder),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top micro-header + live precision readout pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        draggingId != null -> "Dragging node • release to lock"
                        mode == VelocitySystemMode.AUTO_BEAT -> "Tap graph to add/remove beats"
                        else -> "Drag nodes • tap to add • 2× tap for 1×"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (draggingId != null) ClipperIndigo else InkSlate,
                    modifier = Modifier.weight(1f),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isBeatSnapped) {
                        Surface(
                            color = ClipperMagentaSoft,
                            shape = RoundedCornerShape(7.dp),
                        ) {
                            Text(
                                text = "BEAT",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = ClipperMagenta,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Surface(
                        color = StudioWhite,
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(0.75.dp, StudioBorder),
                    ) {
                        Text(
                            text = formatTenthsTime(activeReadoutTimeMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkSlate,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                    val speedBg = when {
                        isUnitySnapped -> ClipperIndigoSoft
                        activeReadoutSpeed > 1.02f -> ClipperIndigoSoft
                        else -> ClipperCyanSoft
                    }
                    val speedFg = when {
                        isUnitySnapped -> ClipperIndigo
                        activeReadoutSpeed > 1.02f -> ClipperIndigo
                        else -> ClipperCyan
                    }
                    Surface(
                        color = speedBg,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2f×", activeReadoutSpeed),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                            color = speedFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Graph area with mathematically aligned Y-axis speed labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(graphHeightDp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Pixel-aligned Y-axis logarithmic speed ticks (exact match to canvas gridlines!)
                BoxWithConstraints(
                    modifier = Modifier
                        .width(38.dp)
                        .fillMaxHeight(),
                ) {
                    val padYPx = with(density) { padYDp.toPx() }
                    val totalHPx = with(density) { maxHeight.toPx() }
                    val plotHPx = (totalHPx - padYPx * 2f).coerceAtLeast(1f)
                    val labelHalfHPx = with(density) { 7.dp.toPx() }

                    yAxisTicks.forEach { (spd, label) ->
                        val exactYPx = padYPx + (1f - VelocityCurveMath.speedToNormalizedY(spd)) * plotHPx
                        val topPx = (exactYPx - labelHalfHPx).roundToInt()
                            .coerceIn(0, (totalHPx - labelHalfHPx * 2f).roundToInt().coerceAtLeast(0))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = when {
                                spd == 1.0f -> ClipperIndigo
                                spd > 1.0f -> InkSlate
                                else -> InkMuted
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset { IntOffset(0, topPx) },
                        )
                    }
                }

                // Interactive Curve Drawing Surface with zero-conflict gesture handling
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(graphHeightDp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioWhite)
                        .testTag("velocity_curve_canvas")
                        .pointerInput(Unit) {
                            val padXPx = padXDp.toPx()
                            val padYPx = padYDp.toPx()
                            val grabRadiusPx = 36.dp.toPx()
                            val tapSelectRadiusPx = 28.dp.toPx()
                            val touchSlop = viewConfiguration.touchSlop

                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val plotW = (size.width - padXPx * 2f).coerceAtLeast(1f)
                                val plotH = (size.height - padYPx * 2f).coerceAtLeast(1f)

                                fun findNearestNode(pos: Offset): Pair<VelocityKeyframe, Float>? {
                                    var best: VelocityKeyframe? = null
                                    var bestDist = Float.MAX_VALUE
                                    for (kf in latestKeyframes) {
                                        val kx = padXPx + kf.t * plotW
                                        val ky = padYPx + (1f - VelocityCurveMath.speedToNormalizedY(kf.speed)) * plotH
                                        val d = hypot(pos.x - kx, pos.y - ky)
                                        if (d < bestDist) {
                                            bestDist = d
                                            best = kf
                                        }
                                    }
                                    return best?.let { it to bestDist }
                                }

                                val hitCandidate = if (latestMode == VelocitySystemMode.CUSTOM_CURVE) {
                                    findNearestNode(down.position)?.takeIf { it.second <= grabRadiusPx }
                                } else {
                                    null
                                }

                                if (hitCandidate != null) {
                                    // Immediately claim gesture so parent LazyColumn never steals vertical drags!
                                    val nodeId = hitCandidate.first.id
                                    down.consume()
                                    draggingId = nodeId
                                    onSelectKeyframe(nodeId)

                                    var moved = false
                                    var wasSnappedUnity = abs(hitCandidate.first.speed - 1.0f) < 0.015f
                                    var wasSnappedBeat = false

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        val delta = change.position - down.position
                                        if (!moved && hypot(delta.x, delta.y) > touchSlop * 0.45f) {
                                            moved = true
                                        }
                                        if (moved) {
                                            change.consume()
                                            val newT = ((change.position.x - padXPx) / plotW).coerceIn(0f, 1f)
                                            val normY = (1f - ((change.position.y - padYPx) / plotH)).coerceIn(0f, 1f)
                                            val rawSpeed = VelocityCurveMath.normalizedYToSpeed(normY)

                                            val nowUnity = abs(rawSpeed - 1.0f) < 0.06f
                                            if (nowUnity && !wasSnappedUnity) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            wasSnappedUnity = nowUnity

                                            val nowBeat = latestSnapToBeats &&
                                                latestBeats.any { abs(it.normalizedPos - newT) < 0.022f }
                                            if (nowBeat && !wasSnappedBeat) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            wasSnappedBeat = nowBeat

                                            onMoveKeyframe(nodeId, newT, rawSpeed)
                                        }
                                    }

                                    // Double-tap on a node cleanly snaps its speed to 1.0x!
                                    if (!moved) {
                                        val nowMs = System.currentTimeMillis()
                                        if (lastTapNodeId == nodeId && (nowMs - lastTapTimestampMs) <= 340L) {
                                            val currentKf = latestKeyframes.firstOrNull { it.id == nodeId }
                                            if (currentKf != null) {
                                                onMoveKeyframe(nodeId, currentKf.t, 1.0f)
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            lastTapNodeId = null
                                            lastTapTimestampMs = 0L
                                        } else {
                                            lastTapNodeId = nodeId
                                            lastTapTimestampMs = nowMs
                                        }
                                    }
                                    draggingId = null
                                } else {
                                    // Started on empty canvas space: let vertical swipes pass to LazyColumn,
                                    // and treat clean taps as "add keyframe" or "toggle manual beat".
                                    var cancelledOrDragged = false
                                    var releasePos = down.position
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (change.isConsumed) {
                                            cancelledOrDragged = true
                                            break
                                        }
                                        val dist = hypot(
                                            change.position.x - down.position.x,
                                            change.position.y - down.position.y,
                                        )
                                        if (dist > touchSlop) {
                                            cancelledOrDragged = true
                                            break
                                        }
                                        releasePos = change.position
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                    }

                                    if (!cancelledOrDragged) {
                                        val tapT = ((releasePos.x - padXPx) / plotW).coerceIn(0f, 1f)
                                        val normY = (1f - ((releasePos.y - padYPx) / plotH)).coerceIn(0f, 1f)
                                        val tapSpeed = VelocityCurveMath.normalizedYToSpeed(normY)

                                        if (latestMode == VelocitySystemMode.AUTO_BEAT) {
                                            onToggleManualBeat(tapT)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else {
                                            val near = findNearestNode(releasePos)
                                            if (near != null && near.second <= tapSelectRadiusPx) {
                                                onSelectKeyframe(near.first.id)
                                            } else {
                                                onAddKeyframe(tapT, tapSpeed)
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val padX = padXDp.toPx()
                        val padY = padYDp.toPx()
                        val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                        val plotH = (size.height - padY * 2f).coerceAtLeast(1f)

                        fun tToX(t: Float): Float = padX + t.coerceIn(0f, 1f) * plotW
                        fun speedToY(spd: Float): Float =
                            padY + (1f - VelocityCurveMath.speedToNormalizedY(spd)) * plotH

                        val unityY = speedToY(1.0f)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                        val fineDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

                        // 1. Subtle vertical time quarter gridlines (25%, 50%, 75%)
                        listOf(0.25f, 0.5f, 0.75f).forEach { q ->
                            val qx = tToX(q)
                            drawLine(
                                color = StudioBorder.copy(alpha = 0.40f),
                                start = Offset(qx, padY),
                                end = Offset(qx, size.height - padY),
                                strokeWidth = 0.8.dp.toPx(),
                            )
                        }

                        // 2. Horizontal log-speed gridlines aligned pixel-exact to the left Y-axis ticks
                        yAxisTicks.forEach { (spd, _) ->
                            val y = speedToY(spd)
                            val isUnity = spd == 1.0f
                            drawLine(
                                color = if (isUnity) ClipperIndigo.copy(alpha = 0.42f) else StudioBorder.copy(alpha = 0.65f),
                                start = Offset(padX, y),
                                end = Offset(size.width - padX, y),
                                strokeWidth = if (isUnity) 1.4.dp.toPx() else 0.85.dp.toPx(),
                                pathEffect = if (isUnity) dash else null,
                            )
                        }

                        // 3. Real decoded music waveform silhouette rendered subtly along bottom
                        if (waveformBars.isNotEmpty()) {
                            val barCount = waveformBars.size
                            val barSlot = plotW / barCount.toFloat()
                            val barW = (barSlot * 0.58f).coerceAtLeast(1.2.dp.toPx())
                            val baseY = size.height - padY
                            val maxBarH = plotH * 0.40f
                            waveformBars.forEachIndexed { idx, amp ->
                                val h = (amp.coerceIn(0.05f, 1f) * maxBarH)
                                val bx = padX + idx * barSlot
                                drawRoundRect(
                                    color = ClipperCyan.copy(alpha = 0.14f),
                                    topLeft = Offset(bx, baseY - h),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                                )
                            }
                        }

                        // 4. Vertical beat marker guide lines + bottom beat dots
                        beats.forEach { beat ->
                            val bx = tToX(beat.normalizedPos)
                            val markerColor = if (beat.isManual) ClipperMagenta else ClipperAmber
                            drawLine(
                                color = markerColor.copy(alpha = 0.24f + 0.22f * beat.strength),
                                start = Offset(bx, padY),
                                end = Offset(bx, size.height - padY),
                                strokeWidth = if (beat.isManual) 1.5.dp.toPx() else 1.dp.toPx(),
                            )
                            drawCircle(
                                color = markerColor,
                                radius = if (beat.isManual) 3.5.dp.toPx() else 2.5.dp.toPx(),
                                center = Offset(bx, size.height - padY),
                            )
                        }

                        // 5. Dual-Zone C1-continuous spline path + diverging gradient fill above/below 1.0x
                        val curvePath = Path()
                        val fillPath = Path()
                        sampledCurve.forEachIndexed { idx, spd ->
                            val t = idx.toFloat() / (sampledCurve.size - 1).toFloat()
                            val px = tToX(t)
                            val py = speedToY(spd)
                            if (idx == 0) {
                                curvePath.moveTo(px, py)
                                fillPath.moveTo(px, unityY)
                                fillPath.lineTo(px, py)
                            } else {
                                curvePath.lineTo(px, py)
                                fillPath.lineTo(px, py)
                            }
                        }
                        fillPath.lineTo(tToX(1f), unityY)
                        fillPath.close()

                        // Fast-motion (> 1.0x) zone: Indigo-to-Magenta fill & stroke
                        clipRect(left = 0f, top = 0f, right = size.width, bottom = unityY) {
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        ClipperMagenta.copy(alpha = 0.22f),
                                        ClipperIndigo.copy(alpha = 0.14f),
                                        ClipperIndigo.copy(alpha = 0.03f),
                                    ),
                                    startY = padY,
                                    endY = unityY,
                                ),
                            )
                            drawPath(
                                path = curvePath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(ClipperMagenta, ClipperIndigo),
                                    startY = padY,
                                    endY = unityY,
                                ),
                                style = Stroke(
                                    width = 2.6.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }

                        // Slow-motion (<= 1.0x) zone: Cyan smooth glow fill & stroke
                        clipRect(left = 0f, top = unityY, right = size.width, bottom = size.height) {
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        ClipperCyan.copy(alpha = 0.05f),
                                        ClipperCyan.copy(alpha = 0.24f),
                                    ),
                                    startY = unityY,
                                    endY = size.height - padY,
                                ),
                            )
                            drawPath(
                                path = curvePath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(ClipperIndigo, ClipperCyan),
                                    startY = unityY,
                                    endY = size.height - padY,
                                ),
                                style = Stroke(
                                    width = 2.6.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }

                        // 6. Active Node Precision Crosshair Guides (when dragging or selected in Custom Curve mode)
                        if (mode == VelocitySystemMode.CUSTOM_CURVE && selectedKf != null) {
                            val ax = tToX(selectedKf.t)
                            val ay = speedToY(selectedKf.speed)
                            val guideAlpha = if (draggingId != null) 0.55f else 0.25f
                            val guideColor = if (selectedKf.speed >= 1.0f) ClipperIndigo else ClipperCyan
                            drawLine(
                                color = guideColor.copy(alpha = guideAlpha),
                                start = Offset(ax, padY),
                                end = Offset(ax, size.height - padY),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = fineDash,
                            )
                            drawLine(
                                color = guideColor.copy(alpha = guideAlpha),
                                start = Offset(padX, ay),
                                end = Offset(size.width - padX, ay),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = fineDash,
                            )
                        }

                        // 7. Live Preview Playhead Sweep Line
                        if (playheadNormalized > 0.001f) {
                            val headX = tToX(playheadNormalized)
                            drawLine(
                                color = InkObsidian.copy(alpha = 0.72f),
                                start = Offset(headX, padY - 3.dp.toPx()),
                                end = Offset(headX, size.height - padY + 3.dp.toPx()),
                                strokeWidth = 1.6.dp.toPx(),
                            )
                            val sampleIdx = (playheadNormalized * (sampledCurve.size - 1))
                                .roundToInt()
                                .coerceIn(0, sampledCurve.lastIndex)
                            val headSpeed = sampledCurve[sampleIdx]
                            drawCircle(
                                color = InkObsidian,
                                radius = 3.5.dp.toPx(),
                                center = Offset(headX, speedToY(headSpeed)),
                            )
                        }

                        // 8. Draggable Control Nodes (Custom Curve) or anchor dots (Auto Velocity)
                        if (mode == VelocitySystemMode.CUSTOM_CURVE) {
                            keyframes.forEachIndexed { idx, kf ->
                                val cx = tToX(kf.t)
                                val cy = speedToY(kf.speed)
                                val isDragging = kf.id == draggingId
                                val isSelected = kf.id == selectedKeyframeId || isDragging
                                val isEndpoint = idx == 0 || idx == keyframes.lastIndex
                                val ringColor = when {
                                    isDragging -> ClipperMagenta
                                    isSelected -> ClipperIndigo
                                    kf.speed > 1.02f -> ClipperIndigo.copy(alpha = 0.85f)
                                    else -> ClipperCyan
                                }

                                if (isSelected) {
                                    drawCircle(
                                        color = ringColor.copy(alpha = if (isDragging) 0.24f else 0.16f),
                                        radius = if (isDragging) 18.dp.toPx() else 13.dp.toPx(),
                                        center = Offset(cx, cy),
                                    )
                                }
                                val nodeR = when {
                                    isDragging -> 8.dp.toPx()
                                    isSelected -> 7.dp.toPx()
                                    else -> 5.5.dp.toPx()
                                }
                                drawCircle(
                                    color = StudioWhite,
                                    radius = nodeR,
                                    center = Offset(cx, cy),
                                )
                                drawCircle(
                                    color = ringColor,
                                    radius = nodeR,
                                    center = Offset(cx, cy),
                                    style = Stroke(width = if (isSelected) 2.6.dp.toPx() else 2.dp.toPx()),
                                )
                                // Inner core dot for endpoints so users know start/end stay pinned on X
                                if (isEndpoint) {
                                    drawCircle(
                                        color = ringColor,
                                        radius = 2.dp.toPx(),
                                        center = Offset(cx, cy),
                                    )
                                }
                            }
                        } else {
                            keyframes.filterIndexed { i, _ -> i == 0 || i == keyframes.lastIndex || i % 3 == 0 }
                                .forEach { kf ->
                                    drawCircle(
                                        color = ClipperIndigo.copy(alpha = 0.55f),
                                        radius = 2.6.dp.toPx(),
                                        center = Offset(tToX(kf.t), speedToY(kf.speed)),
                                    )
                                }
                        }
                    }
                }
            }

            // Bottom X-axis Timeline Ruler aligned to plot area
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.width(44.dp))
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = padXDp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val dur = totalDurationMs.coerceAtLeast(300L)
                    listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                        Text(
                            text = formatTenthsTime((dur * frac).roundToLong()),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkMuted,
                        )
                    }
                }
            }
        }
    }
}

private fun formatTenthsTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalTenths = (safe / 100L)
    val mins = totalTenths / 600L
    val secs = (totalTenths % 600L) / 10L
    val tenths = totalTenths % 10L
    return if (mins > 0L) {
        String.format(Locale.US, "%d:%02d.%d", mins, secs, tenths)
    } else {
        String.format(Locale.US, "0:%02d.%d", secs, tenths)
    }
}
