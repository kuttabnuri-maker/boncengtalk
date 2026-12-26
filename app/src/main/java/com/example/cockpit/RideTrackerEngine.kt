package com.example.cockpit

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.garage.Vehicle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * Pure Android [LocationManager] GPS engine (no Google Maps / Play Services Location SDK).
 *
 * - Primary provider: [LocationManager.GPS_PROVIDER] (1000ms / 2m).
 * - Fallback provider: [LocationManager.NETWORK_PROVIDER] used ONLY until the first GPS fix locks.
 * - Anti-drift filters: ignores accuracy > 30m once locked, spikes > 250 km/h, and stationary jitter
 *   (distance < 3m && speed < 1.5 m/s).
 * - Recording stats: distance (`Location.distanceBetween`), total/moving duration, avg & top speed,
 *   elevation gain (climbs >= 3m), min/max altitude, and downsampled track points (max 1,500).
 */
class RideTrackerEngine private constructor(context: Context) {

    companion object {
        private const val TAG = "BoncengRideTracker"
        private const val MIN_TIME_MS = 1_000L
        private const val MIN_DISTANCE_M = 2f
        private const val MAX_LOCKED_ACCURACY_M = 30f
        private const val MAX_SPEED_KMH = 250f
        private const val STATIONARY_DIST_M = 3.0f
        private const val STATIONARY_SPEED_MPS = 1.5f
        private const val TRACK_POINT_MIN_DIST_M = 5.0f
        private const val TRACK_POINT_MIN_INTERVAL_MS = 5_000L

        @Volatile
        private var instance: RideTrackerEngine? = null

        fun getInstance(context: Context): RideTrackerEngine {
            return instance ?: synchronized(this) {
                instance ?: RideTrackerEngine(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(GpsLiveSnapshot())
    val state: StateFlow<GpsLiveSnapshot> = _state.asStateFlow()

    private var isListeningGps = false
    private var isListeningNetworkFallback = false
    private var hasReceivedGpsFix = false
    private var timerJob: Job? = null

    private var lastRecordedLocation: Location? = null
    private var lastSavedTrackPoint: TrackPoint? = null
    private var lastFixLocation: Location? = null
    private var elevationAnchorM: Double? = null
    private var accumulatedDistanceM = 0.0
    private var accumulatedElevationGainM = 0.0
    private var activeMovingDurationMs = 0L
    private var totalRecordingElapsedMs = 0L
    private var lastTickRealtimeMs = 0L
    private var rideStartWallMs = 0L
    private val recordedPoints = mutableListOf<TrackPoint>()
    private val tempDistanceResult = FloatArray(1)

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            hasReceivedGpsFix = true
            stopNetworkFallbackOnly()
            processLocationUpdate(location, fromNetworkFallback = false)
        }

        override fun onProviderEnabled(provider: String) {
            _state.update { it.copy(isGpsProviderEnabled = true) }
        }

        override fun onProviderDisabled(provider: String) {
            _state.update { it.copy(isGpsProviderEnabled = isGpsEnabled()) }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val networkListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!hasReceivedGpsFix) {
                processLocationUpdate(location, fromNetworkFallback = true)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        val granted = hasLocationPermission()
        val gpsEnabled = isGpsEnabled()
        _state.update { it.copy(hasPermission = granted, isGpsProviderEnabled = gpsEnabled) }

        val lm = locationManager
        if (!granted || lm == null) {
            stopLocationUpdates()
            return
        }

        if (!isListeningGps) {
            runCatching {
                if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        MIN_TIME_MS,
                        MIN_DISTANCE_M,
                        gpsListener,
                        Looper.getMainLooper()
                    )
                    isListeningGps = true
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed requesting GPS_PROVIDER updates: ${err.message}")
            }
        }

        if (!hasReceivedGpsFix && !isListeningNetworkFallback) {
            runCatching {
                if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        MIN_TIME_MS,
                        MIN_DISTANCE_M,
                        networkListener,
                        Looper.getMainLooper()
                    )
                    isListeningNetworkFallback = true
                }
            }.onFailure { err ->
                Log.d(TAG, "NETWORK_PROVIDER fallback unavailable: ${err.message}")
            }
        }

        // Seed from last known location for instant UI feedback while waiting for live fix
        if (_state.value.lat == null) {
            val seed = runCatching {
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            }.getOrNull()
            if (seed != null && seed.accuracy <= 100f) {
                _state.update {
                    it.copy(
                        lat = seed.latitude,
                        lng = seed.longitude,
                        altitudeM = seed.altitude,
                        headingDeg = if (seed.hasBearing()) seed.bearing else it.headingDeg,
                        accuracyM = seed.accuracy,
                        isUsingNetworkFallback = seed.provider == LocationManager.NETWORK_PROVIDER,
                        isLocked = false
                    )
                }
            }
        }
    }

    fun stopLocationUpdates() {
        val lm = locationManager
        if (lm != null && isListeningGps) {
            runCatching { lm.removeUpdates(gpsListener) }
        }
        isListeningGps = false
        stopNetworkFallbackOnly()
        hasReceivedGpsFix = false
    }

    private fun stopNetworkFallbackOnly() {
        val lm = locationManager
        if (lm != null && isListeningNetworkFallback) {
            runCatching { lm.removeUpdates(networkListener) }
        }
        isListeningNetworkFallback = false
    }

    fun startRecording() {
        startLocationUpdates()
        resetRecordingCounters()
        rideStartWallMs = System.currentTimeMillis()
        lastTickRealtimeMs = android.os.SystemClock.elapsedRealtime()

        val initialLoc = lastFixLocation
        if (initialLoc != null) {
            val pt = TrackPoint(
                lat = initialLoc.latitude,
                lng = initialLoc.longitude,
                altitudeM = initialLoc.altitude,
                speedKmh = sanitizedSpeedKmh(initialLoc),
                timestampMs = rideStartWallMs
            )
            recordedPoints += pt
            lastSavedTrackPoint = pt
            lastRecordedLocation = Location(initialLoc)
            elevationAnchorM = initialLoc.altitude
        }

        _state.update {
            it.copy(
                recordingStatus = RideRecordingStatus.RECORDING,
                activeRideStartMs = rideStartWallMs,
                distanceKm = 0.0,
                durationSec = 0L,
                movingDurationSec = 0L,
                avgSpeedKmh = 0f,
                topSpeedKmh = 0f,
                elevationGainM = 0.0,
                maxAltitudeM = initialLoc?.altitude,
                minAltitudeM = initialLoc?.altitude,
                trackPoints = recordedPoints.toList()
            )
        }
        startTimerLoop()
    }

    fun pauseRecording() {
        if (_state.value.recordingStatus != RideRecordingStatus.RECORDING) return
        flushTimerTick()
        stopTimerLoop()
        _state.update { it.copy(recordingStatus = RideRecordingStatus.PAUSED) }
    }

    fun resumeRecording() {
        if (_state.value.recordingStatus != RideRecordingStatus.PAUSED) return
        lastTickRealtimeMs = android.os.SystemClock.elapsedRealtime()
        lastRecordedLocation = lastFixLocation?.let { Location(it) }
        _state.update { it.copy(recordingStatus = RideRecordingStatus.RECORDING) }
        startTimerLoop()
    }

    fun discardRecording() {
        stopTimerLoop()
        resetRecordingCounters()
        _state.update {
            it.copy(
                recordingStatus = RideRecordingStatus.IDLE,
                activeRideStartMs = 0L,
                distanceKm = 0.0,
                durationSec = 0L,
                movingDurationSec = 0L,
                avgSpeedKmh = 0f,
                topSpeedKmh = 0f,
                elevationGainM = 0.0,
                maxAltitudeM = null,
                minAltitudeM = null,
                trackPoints = emptyList()
            )
        }
    }

    fun finalizeRideSession(
        title: String,
        activeVehicle: Vehicle?
    ): RideSession {
        if (_state.value.recordingStatus == RideRecordingStatus.RECORDING) {
            flushTimerTick()
        }
        stopTimerLoop()

        val endTimeMillis = System.currentTimeMillis()
        val snap = _state.value
        val finalPoints = RouteCardMath.downsamplePoints(recordedPoints.toList(), RouteCardMath.MAX_TRACK_POINTS)
        val totalDistKm = accumulatedDistanceM / 1000.0
        val totalDurSec = max(1L, totalRecordingElapsedMs / 1000L)
        val movingDurSec = (activeMovingDurationMs / 1000L).coerceIn(0L, totalDurSec)
        val avgSpeed = if (movingDurSec > 0L) {
            ((totalDistKm / (movingDurSec / 3600.0)).toFloat()).coerceIn(0f, MAX_SPEED_KMH)
        } else {
            ((totalDistKm / (totalDurSec / 3600.0)).toFloat()).coerceIn(0f, MAX_SPEED_KMH)
        }

        val session = RideSession(
            title = title.trim().ifBlank { RouteCardMath.defaultRideTitle(rideStartWallMs.takeIf { it > 0L } ?: endTimeMillis) },
            vehicleId = activeVehicle?.id,
            vehicleName = activeVehicle?.name.orEmpty(),
            vehicleType = activeVehicle?.type?.displayName.orEmpty(),
            plateNumber = activeVehicle?.plateNumber.orEmpty(),
            startTimeMillis = rideStartWallMs.takeIf { it > 0L } ?: endTimeMillis,
            endTimeMillis = endTimeMillis,
            distanceKm = totalDistKm,
            durationSec = totalDurSec,
            movingDurationSec = movingDurSec,
            avgSpeedKmh = avgSpeed,
            topSpeedKmh = snap.topSpeedKmh,
            elevationGainM = accumulatedElevationGainM,
            maxAltitudeM = snap.maxAltitudeM ?: snap.altitudeM,
            minAltitudeM = snap.minAltitudeM ?: snap.altitudeM,
            trackPoints = finalPoints
        )

        discardRecording()
        return session
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isGpsEnabled(): Boolean {
        return runCatching {
            locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        }.getOrDefault(false)
    }

    private fun processLocationUpdate(location: Location, fromNetworkFallback: Boolean) {
        val currentSnap = _state.value

        // Ignore inaccurate points (> 30m) once GPS has locked
        if (currentSnap.isLocked && location.hasAccuracy() && location.accuracy > MAX_LOCKED_ACCURACY_M) {
            return
        }

        val speedKmh = sanitizedSpeedKmh(location)
        if (speedKmh > MAX_SPEED_KMH) {
            return
        }

        val nowWallMs = System.currentTimeMillis()
        val prevHeading = currentSnap.headingDeg
        val headingDeg = when {
            location.hasBearing() && location.speed >= 0.8f -> ((location.bearing % 360f) + 360f) % 360f
            lastFixLocation != null -> {
                Location.distanceBetween(
                    lastFixLocation!!.latitude,
                    lastFixLocation!!.longitude,
                    location.latitude,
                    location.longitude,
                    tempDistanceResult
                )
                if (tempDistanceResult[0] >= 4f) {
                    ((lastFixLocation!!.bearingTo(location) % 360f) + 360f) % 360f
                } else {
                    prevHeading
                }
            }
            else -> prevHeading
        }

        lastFixLocation = Location(location)

        val altitudeM = if (location.hasAltitude()) location.altitude else currentSnap.altitudeM
        val accuracyM = if (location.hasAccuracy()) location.accuracy else null

        if (currentSnap.recordingStatus == RideRecordingStatus.RECORDING) {
            updateRecordingStats(location, speedKmh, altitudeM, nowWallMs)
        }

        val totalDistKm = accumulatedDistanceM / 1000.0
        val movingSec = activeMovingDurationMs / 1000L
        val totalSec = totalRecordingElapsedMs / 1000L
        val avgKmh = when {
            currentSnap.recordingStatus == RideRecordingStatus.IDLE -> 0f
            movingSec > 0L -> ((totalDistKm / (movingSec / 3600.0)).toFloat()).coerceIn(0f, MAX_SPEED_KMH)
            totalSec > 0L -> ((totalDistKm / (totalSec / 3600.0)).toFloat()).coerceIn(0f, MAX_SPEED_KMH)
            else -> 0f
        }

        _state.update { snap ->
            val isRecordingOrPaused = snap.recordingStatus != RideRecordingStatus.IDLE
            val nextTop = if (snap.recordingStatus == RideRecordingStatus.RECORDING) {
                max(snap.topSpeedKmh, speedKmh)
            } else {
                snap.topSpeedKmh
            }
            val nextMaxAlt = if (isRecordingOrPaused && location.hasAltitude()) {
                snap.maxAltitudeM?.let { max(it, altitudeM) } ?: altitudeM
            } else {
                snap.maxAltitudeM
            }
            val nextMinAlt = if (isRecordingOrPaused && location.hasAltitude()) {
                snap.minAltitudeM?.let { minOf(it, altitudeM) } ?: altitudeM
            } else {
                snap.minAltitudeM
            }

            snap.copy(
                hasPermission = true,
                isGpsProviderEnabled = isGpsEnabled(),
                isLocked = !fromNetworkFallback || (accuracyM != null && accuracyM <= MAX_LOCKED_ACCURACY_M),
                isUsingNetworkFallback = fromNetworkFallback,
                lat = location.latitude,
                lng = location.longitude,
                speedKmh = speedKmh,
                headingDeg = headingDeg,
                altitudeM = altitudeM,
                accuracyM = accuracyM,
                lastFixTimeMs = nowWallMs,
                distanceKm = if (isRecordingOrPaused) totalDistKm else snap.distanceKm,
                durationSec = if (isRecordingOrPaused) totalSec else snap.durationSec,
                movingDurationSec = if (isRecordingOrPaused) movingSec else snap.movingDurationSec,
                avgSpeedKmh = if (isRecordingOrPaused) avgKmh else snap.avgSpeedKmh,
                topSpeedKmh = nextTop,
                elevationGainM = if (isRecordingOrPaused) accumulatedElevationGainM else snap.elevationGainM,
                maxAltitudeM = nextMaxAlt,
                minAltitudeM = nextMinAlt,
                trackPoints = if (isRecordingOrPaused) recordedPoints.toList() else snap.trackPoints
            )
        }
    }

    private fun updateRecordingStats(
        location: Location,
        speedKmh: Float,
        altitudeM: Double,
        nowWallMs: Long
    ) {
        val prev = lastRecordedLocation
        if (prev == null) {
            lastRecordedLocation = Location(location)
            elevationAnchorM = if (location.hasAltitude()) altitudeM else null
            appendTrackPointIfNeeded(location, speedKmh, altitudeM, nowWallMs, force = true)
            return
        }

        Location.distanceBetween(
            prev.latitude,
            prev.longitude,
            location.latitude,
            location.longitude,
            tempDistanceResult
        )
        val deltaM = tempDistanceResult[0]
        val speedMps = speedKmh / 3.6f

        // Anti-drift: ignore tiny jitter while stopped at traffic lights
        if (deltaM < STATIONARY_DIST_M && speedMps < STATIONARY_SPEED_MPS) {
            return
        }

        // Ignore implausible teleport jumps (e.g. cell-tower switch)
        val dtSec = max(0.5, (location.time - prev.time).coerceAtLeast(500L) / 1000.0)
        val impliedKmh = (deltaM / dtSec) * 3.6
        if (impliedKmh > MAX_SPEED_KMH) {
            return
        }

        accumulatedDistanceM += deltaM
        lastRecordedLocation = Location(location)

        if (location.hasAltitude()) {
            val anchor = elevationAnchorM
            if (anchor == null) {
                elevationAnchorM = altitudeM
            } else {
                val deltaAlt = altitudeM - anchor
                if (deltaAlt >= RouteCardMath.ELEVATION_NOISE_THRESHOLD_M) {
                    accumulatedElevationGainM += deltaAlt
                    elevationAnchorM = altitudeM
                } else if (deltaAlt <= -RouteCardMath.ELEVATION_NOISE_THRESHOLD_M) {
                    elevationAnchorM = altitudeM
                }
            }
        }

        appendTrackPointIfNeeded(location, speedKmh, altitudeM, nowWallMs, force = false)
    }

    private fun appendTrackPointIfNeeded(
        location: Location,
        speedKmh: Float,
        altitudeM: Double,
        nowWallMs: Long,
        force: Boolean
    ) {
        val lastPt = lastSavedTrackPoint
        val shouldSave = if (force || lastPt == null) {
            true
        } else {
            val timeElapsed = (nowWallMs - lastPt.timestampMs) >= TRACK_POINT_MIN_INTERVAL_MS
            val distM = RouteCardMath.haversineMeters(lastPt.lat, lastPt.lng, location.latitude, location.longitude)
            timeElapsed || distM >= TRACK_POINT_MIN_DIST_M
        }

        if (!shouldSave) return

        val pt = TrackPoint(
            lat = location.latitude,
            lng = location.longitude,
            altitudeM = altitudeM,
            speedKmh = speedKmh,
            timestampMs = nowWallMs
        )
        recordedPoints += pt
        lastSavedTrackPoint = pt

        if (recordedPoints.size > RouteCardMath.MAX_TRACK_POINTS) {
            val compacted = RouteCardMath.downsamplePoints(recordedPoints.toList(), 1_200)
            recordedPoints.clear()
            recordedPoints.addAll(compacted)
        }
    }

    private fun sanitizedSpeedKmh(location: Location): Float {
        if (!location.hasSpeed()) return 0f
        val kmh = location.speed * 3.6f
        return if (kmh < 1.8f) 0f else kmh
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (_state.value.recordingStatus == RideRecordingStatus.RECORDING) {
                delay(1_000L)
                flushTimerTick()
            }
        }
    }

    private fun stopTimerLoop() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun flushTimerTick() {
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        if (lastTickRealtimeMs <= 0L) {
            lastTickRealtimeMs = nowElapsed
            return
        }
        val deltaMs = (nowElapsed - lastTickRealtimeMs).coerceAtLeast(0L)
        lastTickRealtimeMs = nowElapsed
        totalRecordingElapsedMs += deltaMs

        val currentSpeed = _state.value.speedKmh
        if (currentSpeed >= 3.0f) {
            activeMovingDurationMs += deltaMs
        }

        val totalDistKm = accumulatedDistanceM / 1000.0
        val totalSec = totalRecordingElapsedMs / 1000L
        val movingSec = activeMovingDurationMs / 1000L
        val avgKmh = when {
            movingSec > 0L -> ((totalDistKm / (movingSec / 3600.0)).toFloat()).coerceIn(0f, MAX_SPEED_KMH)
            totalSec > 0L -> ((totalDistKm / (totalSec / 3600.0)).toFloat()).coerceIn(0f, MAX_SPEED_KMH)
            else -> 0f
        }

        _state.update {
            it.copy(
                durationSec = totalSec,
                movingDurationSec = movingSec,
                avgSpeedKmh = avgKmh
            )
        }
    }

    private fun resetRecordingCounters() {
        lastRecordedLocation = null
        lastSavedTrackPoint = null
        elevationAnchorM = null
        accumulatedDistanceM = 0.0
        accumulatedElevationGainM = 0.0
        activeMovingDurationMs = 0L
        totalRecordingElapsedMs = 0L
        lastTickRealtimeMs = 0L
        rideStartWallMs = 0L
        recordedPoints.clear()
    }
}
