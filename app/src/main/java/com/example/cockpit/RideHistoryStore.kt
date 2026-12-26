package com.example.cockpit

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 100% offline JSON storage (`filesDir/boncengtalk_rides.json`) for completed [RideSession]s
 * using built-in `org.json` on `Dispatchers.IO`.
 */
class RideHistoryStore(context: Context) {

    companion object {
        private const val TAG = "BoncengRideHistory"
        const val FILE_NAME = "boncengtalk_rides.json"
        private const val KEY_RIDES = "rides"

        @Volatile
        private var instance: RideHistoryStore? = null

        fun getInstance(context: Context): RideHistoryStore {
            return instance ?: synchronized(this) {
                instance ?: RideHistoryStore(context.applicationContext).also { instance = it }
            }
        }
    }

    private val ridesFile = File(context.applicationContext.filesDir, FILE_NAME)
    private val fileMutex = Mutex()

    private val _rides = MutableStateFlow<List<RideSession>>(emptyList())
    val rides: StateFlow<List<RideSession>> = _rides.asStateFlow()

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    suspend fun load() {
        val loaded = withContext(Dispatchers.IO) {
            fileMutex.withLock { readFromDisk() }
        }
        _rides.value = loaded.sortedByDescending { it.startTimeMillis }
        _isLoaded.value = true
    }

    suspend fun reload() = load()

    suspend fun saveRide(session: RideSession) {
        mutateAndPersist { current ->
            val filtered = current.filterNot { it.id == session.id }
            (listOf(session) + filtered).sortedByDescending { it.startTimeMillis }
        }
    }

    suspend fun deleteRide(rideId: String) {
        mutateAndPersist { current ->
            current.filterNot { it.id == rideId }
        }
    }

    private suspend fun mutateAndPersist(transform: (List<RideSession>) -> List<RideSession>) {
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                val next = transform(_rides.value)
                writeToDisk(next)
                _rides.value = next
            }
        }
    }

    private fun readFromDisk(): List<RideSession> {
        if (!ridesFile.exists()) return emptyList()
        return runCatching {
            val raw = ridesFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            val root = JSONObject(raw)
            val ridesJson = root.optJSONArray(KEY_RIDES) ?: JSONArray()
            buildList {
                for (i in 0 until ridesJson.length()) {
                    val obj = ridesJson.optJSONObject(i) ?: continue
                    val ptsJson = obj.optJSONArray("trackPoints") ?: JSONArray()
                    val trackPoints = buildList {
                        for (j in 0 until ptsJson.length()) {
                            val p = ptsJson.optJSONObject(j) ?: continue
                            add(
                                TrackPoint(
                                    lat = p.optDouble("lat", 0.0),
                                    lng = p.optDouble("lng", 0.0),
                                    altitudeM = p.optDouble("alt", 0.0),
                                    speedKmh = p.optDouble("spd", 0.0).toFloat(),
                                    timestampMs = p.optLong("ts", 0L)
                                )
                            )
                        }
                    }

                    add(
                        RideSession(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = obj.optString("title").ifBlank { "Touring" },
                            vehicleId = obj.optString("vehicleId").takeIf { it.isNotBlank() && it != "null" },
                            vehicleName = obj.optString("vehicleName"),
                            vehicleType = obj.optString("vehicleType"),
                            plateNumber = obj.optString("plateNumber"),
                            startTimeMillis = obj.optLong("startTimeMillis", 0L),
                            endTimeMillis = obj.optLong("endTimeMillis", 0L),
                            distanceKm = obj.optDouble("distanceKm", 0.0).coerceAtLeast(0.0),
                            durationSec = obj.optLong("durationSec", 0L).coerceAtLeast(0L),
                            movingDurationSec = obj.optLong("movingDurationSec", 0L).coerceAtLeast(0L),
                            avgSpeedKmh = obj.optDouble("avgSpeedKmh", 0.0).toFloat().coerceAtLeast(0f),
                            topSpeedKmh = obj.optDouble("topSpeedKmh", 0.0).toFloat().coerceAtLeast(0f),
                            elevationGainM = obj.optDouble("elevationGainM", 0.0).coerceAtLeast(0.0),
                            maxAltitudeM = obj.optDouble("maxAltitudeM", 0.0),
                            minAltitudeM = obj.optDouble("minAltitudeM", 0.0),
                            trackPoints = trackPoints
                        )
                    )
                }
            }
        }.getOrElse { err ->
            Log.w(TAG, "Gagal membaca $FILE_NAME: ${err.message}")
            emptyList()
        }
    }

    private fun writeToDisk(sessions: List<RideSession>) {
        runCatching {
            val ridesJson = JSONArray()
            sessions.forEach { ride ->
                val ptsJson = JSONArray()
                ride.trackPoints.forEach { pt ->
                    ptsJson.put(
                        JSONObject().apply {
                            put("lat", pt.lat)
                            put("lng", pt.lng)
                            put("alt", pt.altitudeM)
                            put("spd", pt.speedKmh.toDouble())
                            put("ts", pt.timestampMs)
                        }
                    )
                }
                ridesJson.put(
                    JSONObject().apply {
                        put("id", ride.id)
                        put("title", ride.title)
                        if (ride.vehicleId != null) {
                            put("vehicleId", ride.vehicleId)
                        } else {
                            put("vehicleId", JSONObject.NULL)
                        }
                        put("vehicleName", ride.vehicleName)
                        put("vehicleType", ride.vehicleType)
                        put("plateNumber", ride.plateNumber)
                        put("startTimeMillis", ride.startTimeMillis)
                        put("endTimeMillis", ride.endTimeMillis)
                        put("distanceKm", ride.distanceKm)
                        put("durationSec", ride.durationSec)
                        put("movingDurationSec", ride.movingDurationSec)
                        put("avgSpeedKmh", ride.avgSpeedKmh.toDouble())
                        put("topSpeedKmh", ride.topSpeedKmh.toDouble())
                        put("elevationGainM", ride.elevationGainM)
                        put("maxAltitudeM", ride.maxAltitudeM)
                        put("minAltitudeM", ride.minAltitudeM)
                        put("trackPoints", ptsJson)
                    }
                )
            }

            val root = JSONObject().put(KEY_RIDES, ridesJson)
            val parent = ridesFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()

            val tempFile = File(ridesFile.parentFile, "$FILE_NAME.tmp")
            tempFile.writeText(root.toString(), Charsets.UTF_8)
            if (ridesFile.exists()) ridesFile.delete()
            if (!tempFile.renameTo(ridesFile)) {
                tempFile.copyTo(ridesFile, overwrite = true)
                tempFile.delete()
            }
        }.onFailure { err ->
            Log.e(TAG, "Gagal menyimpan $FILE_NAME: ${err.message}", err)
        }
    }
}
