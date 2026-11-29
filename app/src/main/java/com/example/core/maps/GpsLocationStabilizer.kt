package com.example.core.maps

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Real-time 2D Adaptive Kalman Filter + Outlier/Teleportation Rejection + Stationary Drift Deadband
 * for live Android GPS/Fused telemetry.
 *
 * Eliminates the classic mobile map bugs where the current-location marker randomly jumps or
 * switches places due to:
 *  - Stale cached cell-tower / Wi-Fi fixes overwriting newer GPS fixes (out-of-order timestamps)
 *  - Sudden low-accuracy provider bounces (e.g., 5m GPS suddenly replaced by 300m network fix)
 *  - Single-tick GPS multipath teleports (requires 2 consecutive consistent fixes to re-anchor)
 *  - Indoors/standing-still GPS jitter (stationary deadband holds the marker rock-solid)
 */
class GpsLocationStabilizer {

    private var hasEstimate: Boolean = false
    private var estLat: Double = 0.0
    private var estLng: Double = 0.0
    private var varianceM2: Double = 0.0
    private var lastTimestampMs: Long = 0L

    private var pendingOutlier: LiveGpsTelemetry? = null

    @Synchronized
    fun reset() {
        hasEstimate = false
        estLat = 0.0
        estLng = 0.0
        varianceM2 = 0.0
        lastTimestampMs = 0L
        pendingOutlier = null
    }

    /**
     * Filters an incoming raw location fix.
     * @return A stabilized [LiveGpsTelemetry] to display on the map, or `null` if the fix is
     *         stale, invalid, a low-accuracy bounce, or an unconfirmed teleportation outlier.
     */
    @Synchronized
    fun filter(raw: LiveGpsTelemetry): LiveGpsTelemetry? {
        if (!isValidCoordinate(raw.point)) return null
        val rawAcc = raw.accuracyMeters.takeIf { it.isFinite() && it > 0f }?.coerceAtLeast(1f) ?: 50f
        val safeSpeed = raw.speedMps.takeIf { it.isFinite() && it >= 0f } ?: 0f

        // 1. First valid fix initializes the Kalman state
        if (!hasEstimate) {
            if (rawAcc > MAX_INITIAL_ACCURACY_METERS) return null
            anchorTo(raw.point, rawAcc, raw.timestampMs)
            return raw.copy(accuracyMeters = rawAcc, speedMps = safeSpeed)
        }

        // 2. Strict monotonic timestamp check (reject stale cached fixes arriving out of order)
        val dtMs = raw.timestampMs - lastTimestampMs
        if (dtMs < 0L) {
            // Allow only if device wall-clock jumped backwards drastically (> 2 minutes)
            if (abs(dtMs) < 120_000L) return null
            anchorTo(raw.point, rawAcc, raw.timestampMs)
            return raw.copy(accuracyMeters = rawAcc, speedMps = safeSpeed)
        }
        // Deduplicate identical-timestamp re-emissions with worse accuracy
        val currentSigma = sqrt(varianceM2).coerceAtLeast(3.0)
        if (dtMs == 0L && rawAcc >= currentSigma.toFloat()) {
            return null
        }

        val currentPt = GeoPoint(estLat, estLng)
        val distMeters = MapsGeoMath.haversineMeters(currentPt, raw.point)
        val dtSec = max(0.5, dtMs / 1000.0)

        // 3. Low-accuracy provider bounce rejection (stops cell-tower / Wi-Fi from overwriting GPS lock)
        if (currentSigma <= 35.0 && rawAcc > 75f && rawAcc > currentSigma * 2.4 && distMeters > 25.0) {
            return null
        }
        if (rawAcc > MAX_LOCKED_ACCURACY_METERS && currentSigma <= 60.0) {
            return null
        }

        // 4. Impossible single-tick teleportation gate (requires 2 consecutive consistent fixes to re-anchor)
        val maxPlausibleSpeedMps = max(55.0, safeSpeed.toDouble() * 2.2)
        val maxSingleTickJump = maxPlausibleSpeedMps * dtSec + rawAcc + currentSigma + 35.0
        if (distMeters > maxSingleTickJump) {
            val prevOutlier = pendingOutlier
            if (prevOutlier != null) {
                val outlierConfirmDist = MapsGeoMath.haversineMeters(prevOutlier.point, raw.point)
                val confirmRadius = max(65.0, (rawAcc + prevOutlier.accuracyMeters).toDouble())
                val outlierAgeMs = raw.timestampMs - prevOutlier.timestampMs
                if (outlierConfirmDist <= confirmRadius && outlierAgeMs in 1L..20_000L) {
                    // Two consecutive consistent fixes at the new location (e.g. emerged from tunnel)
                    anchorTo(raw.point, rawAcc, raw.timestampMs)
                    return raw.copy(accuracyMeters = rawAcc, speedMps = safeSpeed)
                }
            }
            pendingOutlier = raw
            return null
        }
        pendingOutlier = null

        // 5. Stationary micro-drift deadband: prevents indoor/standing GPS scatter from hopping around
        val isLikelyStationary = safeSpeed < 0.75f
        val deadbandRadius = max(5.5, min(22.0, rawAcc.toDouble() * 0.55))
        val accuracyMuchBetter = rawAcc < currentSigma * 0.55
        if (isLikelyStationary && distMeters < deadbandRadius && !accuracyMuchBetter) {
            lastTimestampMs = raw.timestampMs
            // If new fix is at least as accurate as our estimate, blend gently (6%) without visible jump
            if (rawAcc <= currentSigma * 1.15) {
                estLat += 0.06 * (raw.point.lat - estLat)
                estLng += 0.06 * (raw.point.lng - estLng)
                varianceM2 = max(9.0, varianceM2 * 0.96)
            }
            return raw.copy(
                point = GeoPoint(estLat, estLng),
                accuracyMeters = sqrt(varianceM2).toFloat().coerceIn(3f, rawAcc),
                speedMps = 0f,
            )
        }

        // 6. Adaptive 2D Kalman Filter update
        val processSpeedMps = when {
            safeSpeed >= 1.0f -> max(2.8, safeSpeed.toDouble() * 1.3)
            distMeters > max(20.0, rawAcc.toDouble() * 1.1) -> max(3.5, distMeters / dtSec)
            else -> 1.5
        }
        val effectiveDt = min(dtSec, 15.0)
        val qM2 = (processSpeedMps * effectiveDt).let { it * it }
        val predictedVariance = varianceM2 + qM2

        val measurementSigma = max(3.0, rawAcc.toDouble())
        val rM2 = measurementSigma * measurementSigma
        val kalmanGain = (predictedVariance / (predictedVariance + rM2)).coerceIn(0.08, 0.96)

        estLat += kalmanGain * (raw.point.lat - estLat)
        estLng += kalmanGain * (raw.point.lng - estLng)
        varianceM2 = max(9.0, (1.0 - kalmanGain) * predictedVariance)
        lastTimestampMs = raw.timestampMs

        return raw.copy(
            point = GeoPoint(estLat, estLng),
            accuracyMeters = sqrt(varianceM2).toFloat().coerceIn(3f, rawAcc),
            speedMps = safeSpeed,
        )
    }

    private fun anchorTo(point: GeoPoint, accuracyMeters: Float, timestampMs: Long) {
        hasEstimate = true
        estLat = point.lat
        estLng = point.lng
        val sigma = max(3.0, accuracyMeters.toDouble())
        varianceM2 = sigma * sigma
        lastTimestampMs = timestampMs
        pendingOutlier = null
    }

    companion object {
        private const val MAX_INITIAL_ACCURACY_METERS = 500f
        private const val MAX_LOCKED_ACCURACY_METERS = 150f

        fun isValidCoordinate(point: GeoPoint): Boolean {
            if (!point.lat.isFinite() || !point.lng.isFinite()) return false
            if (point.lat !in -90.0..90.0 || point.lng !in -180.0..180.0) return false
            // Reject Null Island (0, 0) uninitialized GPS sensor payload
            if (abs(point.lat) < 0.0001 && abs(point.lng) < 0.0001) return false
            return true
        }
    }
}
