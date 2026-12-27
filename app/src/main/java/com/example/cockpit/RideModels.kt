package com.example.cockpit

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class TrackPoint(
    val lat: Double,
    val lng: Double,
    val altitudeM: Double = 0.0,
    val speedKmh: Float = 0f,
    val timestampMs: Long = System.currentTimeMillis()
)

data class RiderLocation(
    val id: String,
    val name: String,
    val role: String = "RIDER",
    val motorName: String = "",
    val lat: Double,
    val lng: Double,
    val speedKmh: Float = 0f,
    val headingDeg: Float = 0f,
    val altitudeM: Double = 0.0,
    val isSos: Boolean = false,
    val lastUpdatedMs: Long = System.currentTimeMillis()
) {
    fun isStale(nowMs: Long = System.currentTimeMillis()): Boolean =
        (nowMs - lastUpdatedMs) > STALE_THRESHOLD_MS

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        (nowMs - lastUpdatedMs) > EXPIRY_THRESHOLD_MS

    companion object {
        const val STALE_THRESHOLD_MS = 10_000L
        const val EXPIRY_THRESHOLD_MS = 60_000L
    }
}

data class RideSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val vehicleId: String? = null,
    val vehicleName: String = "",
    val vehicleType: String = "",
    val plateNumber: String = "",
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val distanceKm: Double,
    val durationSec: Long,
    val movingDurationSec: Long,
    val avgSpeedKmh: Float,
    val topSpeedKmh: Float,
    val elevationGainM: Double,
    val maxAltitudeM: Double,
    val minAltitudeM: Double,
    val trackPoints: List<TrackPoint> = emptyList()
)

enum class RideRecordingStatus {
    IDLE,
    RECORDING,
    PAUSED
}

enum class RadarZoom(val radiusMeters: Float, val label: String) {
    M50(50f, "50 m"),
    M150(150f, "150 m"),
    M500(500f, "500 m"),
    KM2(2000f, "2 km")
}

enum class RadarOrientation(val label: String) {
    HEADING_UP("Arah Motor"),
    NORTH_UP("Utara Atas")
}

data class GpsLiveSnapshot(
    val hasPermission: Boolean = false,
    val isGpsProviderEnabled: Boolean = true,
    val isLocked: Boolean = false,
    val isUsingNetworkFallback: Boolean = false,
    val lat: Double? = null,
    val lng: Double? = null,
    val speedKmh: Float = 0f,
    val headingDeg: Float = 0f,
    val altitudeM: Double = 0.0,
    val accuracyM: Float? = null,
    val lastFixTimeMs: Long = 0L,
    val recordingStatus: RideRecordingStatus = RideRecordingStatus.IDLE,
    val activeRideStartMs: Long = 0L,
    val distanceKm: Double = 0.0,
    val durationSec: Long = 0L,
    val movingDurationSec: Long = 0L,
    val avgSpeedKmh: Float = 0f,
    val topSpeedKmh: Float = 0f,
    val elevationGainM: Double = 0.0,
    val maxAltitudeM: Double? = null,
    val minAltitudeM: Double? = null,
    val trackPoints: List<TrackPoint> = emptyList()
) {
    val compassLabel: String
        get() = RouteCardMath.compassLabel(headingDeg)
}

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

/**
 * Pure Kotlin math & formatting helpers shared by GPS tracking, Radar rendering,
 * Route Card Studio PNG export, and JVM unit tests.
 */
object RouteCardMath {
    const val ELEVATION_NOISE_THRESHOLD_M = 3.0
    const val MAX_TRACK_POINTS = 1500
    const val EARTH_RADIUS_M = 6_371_000.0

    fun compassLabel(degrees: Float): String {
        val normalized = ((degrees % 360f) + 360f) % 360f
        return when {
            normalized >= 337.5f || normalized < 22.5f -> "U"
            normalized < 67.5f -> "TL"
            normalized < 112.5f -> "T"
            normalized < 157.5f -> "TG"
            normalized < 202.5f -> "S"
            normalized < 247.5f -> "BD"
            normalized < 292.5f -> "B"
            else -> "BL"
        }
    }

    /**
     * Pure Haversine distance in meters so GPS math can be unit-tested without Android framework stubs.
     */
    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(rLat1) * cos(rLat2) * sin(dLng / 2.0) * sin(dLng / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return EARTH_RADIUS_M * c
    }

    /**
     * Accumulates total positive elevation gain ignoring small GPS altitude noise (< 3m).
     */
    fun computeElevationGainM(altitudesM: List<Double>, thresholdM: Double = ELEVATION_NOISE_THRESHOLD_M): Double {
        if (altitudesM.size < 2) return 0.0
        var anchorAlt = altitudesM.first()
        var gain = 0.0
        for (i in 1 until altitudesM.size) {
            val alt = altitudesM[i]
            val delta = alt - anchorAlt
            if (delta >= thresholdM) {
                gain += delta
                anchorAlt = alt
            } else if (delta <= -thresholdM) {
                anchorAlt = alt
            }
        }
        return gain
    }

    /**
     * Projects (lat, lng) route coordinates into a pixel rectangle while preserving real-world
     * aspect ratio via `cos(Math.toRadians(centerLat))` so curves never look stretched or squashed.
     *
     * Safely handles 0 or 1 track points (no divide-by-zero).
     */
    fun normalizeRoutePoints(
        points: List<TrackPoint>,
        targetLeft: Float,
        targetTop: Float,
        targetWidth: Float,
        targetHeight: Float,
        paddingPx: Float = 0f
    ): List<NormalizedPoint> {
        if (points.isEmpty()) return emptyList()

        val usableW = max(1f, targetWidth - paddingPx * 2f)
        val usableH = max(1f, targetHeight - paddingPx * 2f)
        val centerX = targetLeft + targetWidth / 2f
        val centerY = targetTop + targetHeight / 2f

        if (points.size == 1) {
            return listOf(NormalizedPoint(centerX, centerY))
        }

        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        val centerLat = (minLat + maxLat) / 2.0
        val cosLat = max(0.05, abs(cos(Math.toRadians(centerLat))))

        val rawSpanX = (maxLng - minLng) * cosLat
        val rawSpanY = (maxLat - minLat)

        if (rawSpanX < 1e-9 && rawSpanY < 1e-9) {
            return points.map { NormalizedPoint(centerX, centerY) }
        }

        val safeSpanX = max(rawSpanX, 1e-9)
        val safeSpanY = max(rawSpanY, 1e-9)
        val scale = min(usableW / safeSpanX, usableH / safeSpanY)

        val projectedW = rawSpanX * scale
        val projectedH = rawSpanY * scale
        val offsetX = targetLeft + paddingPx + ((usableW - projectedW) / 2.0).toFloat()
        val offsetY = targetTop + paddingPx + ((usableH - projectedH) / 2.0).toFloat()

        return points.map { pt ->
            val px = ((pt.lng - minLng) * cosLat * scale).toFloat() + offsetX
            // Higher latitude goes UP (smaller Y in screen/canvas coordinates)
            val py = ((maxLat - pt.lat) * scale).toFloat() + offsetY
            NormalizedPoint(x = px, y = py)
        }
    }

    /**
     * Downsamples track points evenly while preserving exact start and end points.
     */
    fun downsamplePoints(points: List<TrackPoint>, maxCount: Int = MAX_TRACK_POINTS): List<TrackPoint> {
        if (points.size <= maxCount || maxCount < 2) return points
        val step = (points.size - 1).toDouble() / (maxCount - 1).toDouble()
        return List(maxCount) { index ->
            val srcIdx = if (index == maxCount - 1) points.lastIndex else (index * step).roundToInt()
            points[srcIdx.coerceIn(0, points.lastIndex)]
        }
    }

    fun formatDistanceKmId(distanceKm: Double): String {
        val safe = max(0.0, distanceKm)
        return if (safe >= 100.0) {
            String.format(Locale("id", "ID"), "%,.0f km", safe)
        } else {
            String.format(Locale("id", "ID"), "%,.1f km", safe)
        }
    }

    fun formatDistanceNumberId(distanceKm: Double): String {
        val safe = max(0.0, distanceKm)
        return if (safe >= 100.0) {
            String.format(Locale("id", "ID"), "%,.0f", safe)
        } else {
            String.format(Locale("id", "ID"), "%,.1f", safe)
        }
    }

    fun formatSpeedKmhId(speedKmh: Float): String {
        val rounded = max(0, speedKmh.roundToInt())
        return "$rounded km/h"
    }

    fun formatDurationId(durationSec: Long): String {
        val safe = max(0L, durationSec)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatDurationShortId(durationSec: Long): String {
        val safe = max(0L, durationSec)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        return if (hours > 0L) {
            "${hours}j ${mins}m"
        } else {
            val secs = safe % 60L
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatAltitudeId(altitudeM: Double): String {
        return "${altitudeM.roundToInt()} m dpl"
    }

    fun formatMetersId(meters: Float): String {
        return if (meters >= 1000f) {
            String.format(Locale("id", "ID"), "%.1f km", meters / 1000f)
        } else {
            "${meters.roundToInt()}m"
        }
    }

    fun defaultRideTitle(millis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
        return "Touring • ${sdf.format(Date(millis))}"
    }

    fun formatRideDate(millis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy • HH:mm", Locale("id", "ID"))
        return sdf.format(Date(millis))
    }

    fun formatRideDateShort(millis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
        return sdf.format(Date(millis))
    }
}
