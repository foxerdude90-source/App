package com.example.core.maps

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin gesture arbitration state machine for MapLibre `MapView`.
 *
 * Solves two notorious mobile map UX bugs mathematically:
 *  1. **Zoom-interference during panning**: Once single-finger panning engages beyond `panSlopPx`,
 *     zoom and double-tap zoom gestures are locked out until fingers lift — unless a second finger
 *     makes a deliberate pinch span change exceeding `pinchBreakoutSlopPx`, preventing stray
 *     palm/thumb touches or quick-zoom triggers from causing sudden zoom jumps while swiping.
 *  2. **North-locked orientation enforcement**: When `isNorthLocked` is enabled, map rotation is
 *     strictly disabled across every gesture phase so the map stays locked North-Up (`0.0°`).
 */
enum class MapGesturePhase {
    IDLE,
    PANNING,
    PINCH_ZOOMING,
}

data class MapGesturePolicy(
    val phase: MapGesturePhase,
    val scrollEnabled: Boolean,
    val zoomEnabled: Boolean,
    val doubleTapZoomEnabled: Boolean,
    val rotateEnabled: Boolean,
    val tiltEnabled: Boolean,
)

class MapGestureArbitrator(
    private val panSlopPx: Float = 18f,
    private val pinchActivationSlopPx: Float = 24f,
    private val pinchBreakoutSlopPx: Float = 44f,
) {
    var phase: MapGesturePhase = MapGesturePhase.IDLE
        private set

    private var downX: Float = 0f
    private var downY: Float = 0f
    private var initialPinchSpanPx: Float = 0f
    private var pointerCount: Int = 0

    fun onFirstPointerDown(
        x: Float,
        y: Float,
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy {
        phase = MapGesturePhase.IDLE
        downX = x
        downY = y
        initialPinchSpanPx = 0f
        pointerCount = 1
        return computePolicy(isNorthLocked, doubleTapSaveEnabled)
    }

    fun onSingleFingerMove(
        x: Float,
        y: Float,
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy {
        if (pointerCount == 1 && phase == MapGesturePhase.IDLE) {
            val dragDist = hypot((x - downX).toDouble(), (y - downY).toDouble()).toFloat()
            if (dragDist >= panSlopPx) {
                phase = MapGesturePhase.PANNING
            }
        }
        return computePolicy(isNorthLocked, doubleTapSaveEnabled)
    }

    fun onAdditionalPointerDown(
        spanPx: Float,
        activePointerCount: Int,
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy {
        pointerCount = activePointerCount.coerceAtLeast(2)
        if (initialPinchSpanPx <= 0f) {
            initialPinchSpanPx = spanPx.coerceAtLeast(1f)
        }
        return computePolicy(isNorthLocked, doubleTapSaveEnabled)
    }

    fun onMultiPointerMove(
        spanPx: Float,
        activePointerCount: Int,
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy {
        pointerCount = activePointerCount.coerceAtLeast(2)
        if (initialPinchSpanPx <= 0f) {
            initialPinchSpanPx = spanPx.coerceAtLeast(1f)
        }
        val spanDelta = abs(spanPx - initialPinchSpanPx)
        val requiredSlop = if (phase == MapGesturePhase.PANNING) {
            pinchBreakoutSlopPx
        } else {
            pinchActivationSlopPx
        }
        if (spanDelta >= requiredSlop) {
            phase = MapGesturePhase.PINCH_ZOOMING
        }
        return computePolicy(isNorthLocked, doubleTapSaveEnabled)
    }

    fun onPointerUp(
        remainingPointers: Int,
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy {
        pointerCount = remainingPointers.coerceAtLeast(0)
        if (pointerCount == 0) {
            return onGestureEnded(isNorthLocked, doubleTapSaveEnabled)
        }
        if (pointerCount == 1) {
            initialPinchSpanPx = 0f
            // After lifting a 2nd finger from pinch, keep zoom locked until full release
            // so the remaining single finger glides cleanly without zoom jitter!
            if (phase == MapGesturePhase.PINCH_ZOOMING) {
                phase = MapGesturePhase.PANNING
            }
        }
        return computePolicy(isNorthLocked, doubleTapSaveEnabled)
    }

    fun onGestureEnded(
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy {
        phase = MapGesturePhase.IDLE
        pointerCount = 0
        initialPinchSpanPx = 0f
        return computePolicy(isNorthLocked, doubleTapSaveEnabled)
    }

    fun computePolicy(
        isNorthLocked: Boolean,
        doubleTapSaveEnabled: Boolean,
    ): MapGesturePolicy = when (phase) {
        MapGesturePhase.IDLE -> MapGesturePolicy(
            phase = MapGesturePhase.IDLE,
            scrollEnabled = true,
            zoomEnabled = true,
            doubleTapZoomEnabled = !doubleTapSaveEnabled,
            rotateEnabled = !isNorthLocked,
            tiltEnabled = true,
        )
        MapGesturePhase.PANNING -> MapGesturePolicy(
            phase = MapGesturePhase.PANNING,
            scrollEnabled = true,
            // Lock out zoom & double-tap zoom while actively panning to prevent interference!
            zoomEnabled = false,
            doubleTapZoomEnabled = false,
            rotateEnabled = false,
            tiltEnabled = false,
        )
        MapGesturePhase.PINCH_ZOOMING -> MapGesturePolicy(
            phase = MapGesturePhase.PINCH_ZOOMING,
            scrollEnabled = true,
            zoomEnabled = true,
            doubleTapZoomEnabled = false,
            // Never twist the map while actively pinching (and respect North-Lock strictly)
            rotateEnabled = false,
            tiltEnabled = false,
        )
    }
}
