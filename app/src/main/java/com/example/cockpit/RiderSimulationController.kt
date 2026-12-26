package com.example.cockpit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Single-phone offline simulation generator injecting two virtual riders (`Budi (Sim)` at ~35 m
 * and `Siti (Sim)` at ~120 m) orbiting gently around the user's current GPS position—or the
 * default Bandung center (`-6.9175, 107.6191`) when indoors without a GPS lock.
 */
class RiderSimulationController(
    private val scope: CoroutineScope,
    private val centerProvider: () -> Pair<Double, Double>
) {

    companion object {
        const val DEFAULT_CENTER_LAT = -6.9175
        const val DEFAULT_CENTER_LNG = 107.6191
        const val SIM_BUDI_ID = "sim_budi"
        const val SIM_SITI_ID = "sim_siti"
        private const val BUDI_RADIUS_M = 35.0
        private const val SITI_RADIUS_M = 120.0
        private const val METERS_PER_DEG_LAT = 111_320.0
        private const val UPDATE_INTERVAL_MS = 2_000L

        fun buildFrame(
            centerLat: Double,
            centerLng: Double,
            tick: Int,
            budiSosActive: Boolean,
            nowMs: Long = System.currentTimeMillis()
        ): Map<String, RiderLocation> {
            val budiAngleRad = ((tick * 24.0) % 360.0) * PI / 180.0
            val sitiAngleRad = (((tick * 12.0) + 140.0) % 360.0) * PI / 180.0

            val (budiLat, budiLng) = offsetLatLng(centerLat, centerLng, BUDI_RADIUS_M, budiAngleRad)
            val (sitiLat, sitiLng) = offsetLatLng(centerLat, centerLng, SITI_RADIUS_M, sitiAngleRad)

            val budiHeading = (((budiAngleRad * 180.0 / PI) + 90.0) % 360.0).toFloat()
            val sitiHeading = (((sitiAngleRad * 180.0 / PI) + 90.0) % 360.0).toFloat()

            return mapOf(
                SIM_BUDI_ID to RiderLocation(
                    id = SIM_BUDI_ID,
                    name = "Budi (Sim)",
                    lat = budiLat,
                    lng = budiLng,
                    speedKmh = if (budiSosActive) 0f else 42f,
                    headingDeg = budiHeading,
                    altitudeM = 768.0,
                    isSos = budiSosActive,
                    lastUpdatedMs = nowMs
                ),
                SIM_SITI_ID to RiderLocation(
                    id = SIM_SITI_ID,
                    name = "Siti (Sim)",
                    lat = sitiLat,
                    lng = sitiLng,
                    speedKmh = 38f,
                    headingDeg = sitiHeading,
                    altitudeM = 772.0,
                    isSos = false,
                    lastUpdatedMs = nowMs
                )
            )
        }

        private fun offsetLatLng(
            baseLat: Double,
            baseLng: Double,
            radiusMeters: Double,
            angleRad: Double
        ): Pair<Double, Double> {
            val northMeters = radiusMeters * cos(angleRad)
            val eastMeters = radiusMeters * sin(angleRad)
            val cosLat = cos(baseLat * PI / 180.0).coerceAtLeast(0.01)
            val dLat = northMeters / METERS_PER_DEG_LAT
            val dLng = eastMeters / (METERS_PER_DEG_LAT * cosLat)
            return (baseLat + dLat) to (baseLng + dLng)
        }
    }

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val _locations = MutableStateFlow<Map<String, RiderLocation>>(emptyMap())
    val locations: StateFlow<Map<String, RiderLocation>> = _locations.asStateFlow()

    private var simJob: Job? = null
    private var tickCounter = 0
    @Volatile
    private var budiSosActive = false

    fun setEnabled(enabled: Boolean) {
        if (enabled) {
            if (_isEnabled.value) return
            _isEnabled.value = true
            startLoop()
        } else {
            stopAndClear()
        }
    }

    fun setBudiSos(active: Boolean) {
        budiSosActive = active
        if (active && !_isEnabled.value) {
            _isEnabled.value = true
            startLoop()
            return
        }
        if (_isEnabled.value) {
            emitFrame()
        }
    }

    fun stopAndClear() {
        _isEnabled.value = false
        budiSosActive = false
        simJob?.cancel()
        simJob = null
        _locations.value = emptyMap()
    }

    private fun startLoop() {
        simJob?.cancel()
        simJob = scope.launch {
            while (isActive && _isEnabled.value) {
                emitFrame()
                tickCounter++
                delay(UPDATE_INTERVAL_MS)
            }
        }
    }

    private fun emitFrame() {
        val (centerLat, centerLng) = centerProvider()
        _locations.value = buildFrame(
            centerLat = centerLat,
            centerLng = centerLng,
            tick = tickCounter,
            budiSosActive = budiSosActive
        )
    }
}
