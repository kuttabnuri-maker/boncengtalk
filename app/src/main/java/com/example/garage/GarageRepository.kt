package com.example.garage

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
 * 100% offline JSON file storage (`filesDir/boncengtalk_garage.json`) using built-in
 * `org.json` on `Dispatchers.IO`, exposed reactively via [StateFlow].
 */
class GarageRepository(context: Context) {

    companion object {
        private const val TAG = "BoncengGarageRepo"
        const val FILE_NAME = "boncengtalk_garage.json"
        private const val KEY_ACTIVE_VEHICLE_ID = "activeVehicleId"
        private const val KEY_VEHICLES = "vehicles"
        private const val KEY_SERVICE_RECORDS = "serviceRecords"

        @Volatile
        private var instance: GarageRepository? = null

        fun getInstance(context: Context): GarageRepository {
            return instance ?: synchronized(this) {
                instance ?: GarageRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val garageFile = File(context.applicationContext.filesDir, FILE_NAME)
    private val fileMutex = Mutex()

    private val _state = MutableStateFlow(GarageState())
    val state: StateFlow<GarageState> = _state.asStateFlow()

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    suspend fun load() {
        val loadedState = withContext(Dispatchers.IO) {
            fileMutex.withLock {
                readFromDisk()
            }
        }
        _state.value = loadedState
        _isLoaded.value = true
    }

    suspend fun reload() = load()

    suspend fun addVehicle(
        name: String,
        type: VehicleType,
        plateNumber: String,
        odometerKm: Int,
        serviceIntervalKm: Int,
        lastServiceOdometerKm: Int,
        taxDueDateMillis: Long?,
        notes: String
    ): Vehicle {
        val newVehicle = Vehicle(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            type = type,
            plateNumber = plateNumber.trim().uppercase(),
            odometerKm = odometerKm.coerceAtLeast(0),
            serviceIntervalKm = serviceIntervalKm.coerceAtLeast(100),
            lastServiceOdometerKm = lastServiceOdometerKm.coerceIn(0, odometerKm.coerceAtLeast(0)),
            taxDueDateMillis = taxDueDateMillis,
            notes = notes.trim()
        )
        mutateAndPersist { current ->
            current.copy(
                vehicles = current.vehicles + newVehicle,
                activeVehicleId = newVehicle.id
            )
        }
        return newVehicle
    }

    suspend fun updateVehicle(updated: Vehicle) {
        val sanitized = updated.copy(
            name = updated.name.trim(),
            plateNumber = updated.plateNumber.trim().uppercase(),
            odometerKm = updated.odometerKm.coerceAtLeast(0),
            serviceIntervalKm = updated.serviceIntervalKm.coerceAtLeast(100),
            lastServiceOdometerKm = updated.lastServiceOdometerKm.coerceAtLeast(0),
            notes = updated.notes.trim()
        )
        mutateAndPersist { current ->
            current.copy(
                vehicles = current.vehicles.map { if (it.id == sanitized.id) sanitized else it }
            )
        }
    }

    suspend fun deleteVehicle(vehicleId: String) {
        mutateAndPersist { current ->
            val remainingVehicles = current.vehicles.filterNot { it.id == vehicleId }
            val remainingRecords = current.serviceRecords.filterNot { it.vehicleId == vehicleId }
            val nextActive = when {
                current.activeVehicleId != vehicleId -> current.activeVehicleId
                remainingVehicles.isNotEmpty() -> remainingVehicles.first().id
                else -> null
            }
            current.copy(
                vehicles = remainingVehicles,
                serviceRecords = remainingRecords,
                activeVehicleId = nextActive
            )
        }
    }

    suspend fun selectActiveVehicle(vehicleId: String) {
        mutateAndPersist { current ->
            if (current.vehicles.any { it.id == vehicleId }) {
                current.copy(activeVehicleId = vehicleId)
            } else {
                current
            }
        }
    }

    suspend fun updateOdometer(vehicleId: String, newOdometerKm: Int) {
        val safeOdo = newOdometerKm.coerceAtLeast(0)
        mutateAndPersist { current ->
            current.copy(
                vehicles = current.vehicles.map { vehicle ->
                    if (vehicle.id == vehicleId) {
                        vehicle.copy(odometerKm = safeOdo)
                    } else {
                        vehicle
                    }
                }
            )
        }
    }

    suspend fun addTripDistanceKm(vehicleId: String, addedKm: Int) {
        if (addedKm <= 0) return
        mutateAndPersist { current ->
            current.copy(
                vehicles = current.vehicles.map { vehicle ->
                    if (vehicle.id == vehicleId) {
                        vehicle.copy(odometerKm = (vehicle.odometerKm + addedKm).coerceAtLeast(0))
                    } else {
                        vehicle
                    }
                }
            )
        }
    }

    suspend fun addServiceRecord(
        vehicleId: String,
        dateMillis: Long,
        odometerKm: Int,
        title: String,
        isOilOrRoutineService: Boolean,
        costRupiah: Long,
        workshopName: String,
        notes: String
    ): ServiceRecord {
        val safeOdo = odometerKm.coerceAtLeast(0)
        val record = ServiceRecord(
            id = UUID.randomUUID().toString(),
            vehicleId = vehicleId,
            dateMillis = dateMillis,
            odometerKm = safeOdo,
            title = title.trim(),
            isOilOrRoutineService = isOilOrRoutineService,
            costRupiah = costRupiah.coerceAtLeast(0L),
            workshopName = workshopName.trim(),
            notes = notes.trim()
        )

        mutateAndPersist { current ->
            val updatedVehicles = current.vehicles.map { vehicle ->
                if (vehicle.id != vehicleId) {
                    vehicle
                } else {
                    val nextOdometer = maxOf(vehicle.odometerKm, safeOdo)
                    val nextLastService = if (isOilOrRoutineService) {
                        safeOdo
                    } else {
                        vehicle.lastServiceOdometerKm
                    }
                    vehicle.copy(
                        odometerKm = nextOdometer,
                        lastServiceOdometerKm = nextLastService
                    )
                }
            }
            current.copy(
                vehicles = updatedVehicles,
                serviceRecords = current.serviceRecords + record
            )
        }
        return record
    }

    suspend fun deleteServiceRecord(recordId: String) {
        mutateAndPersist { current ->
            current.copy(
                serviceRecords = current.serviceRecords.filterNot { it.id == recordId }
            )
        }
    }

    private suspend fun mutateAndPersist(transform: (GarageState) -> GarageState) {
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                val nextState = transform(_state.value)
                writeToDisk(nextState)
                _state.value = nextState
            }
        }
    }

    private fun readFromDisk(): GarageState {
        if (!garageFile.exists()) return GarageState()
        return runCatching {
            val raw = garageFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return GarageState()
            val root = JSONObject(raw)

            val activeId = root.optString(KEY_ACTIVE_VEHICLE_ID).takeIf { it.isNotBlank() && it != "null" }

            val vehiclesJson = root.optJSONArray(KEY_VEHICLES) ?: JSONArray()
            val vehicles = buildList {
                for (i in 0 until vehiclesJson.length()) {
                    val obj = vehiclesJson.optJSONObject(i) ?: continue
                    val taxMillis = if (obj.has("taxDueDateMillis") && !obj.isNull("taxDueDateMillis")) {
                        obj.optLong("taxDueDateMillis").takeIf { it > 0L }
                    } else {
                        null
                    }
                    val type = VehicleType.fromStored(obj.optString("type"))
                    add(
                        Vehicle(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = obj.optString("name").ifBlank { "Kendaraan" },
                            type = type,
                            plateNumber = obj.optString("plateNumber"),
                            odometerKm = obj.optInt("odometerKm", 0).coerceAtLeast(0),
                            serviceIntervalKm = obj.optInt("serviceIntervalKm", type.defaultServiceIntervalKm)
                                .coerceAtLeast(100),
                            lastServiceOdometerKm = obj.optInt("lastServiceOdometerKm", 0).coerceAtLeast(0),
                            taxDueDateMillis = taxMillis,
                            notes = obj.optString("notes")
                        )
                    )
                }
            }

            val recordsJson = root.optJSONArray(KEY_SERVICE_RECORDS) ?: JSONArray()
            val records = buildList {
                for (i in 0 until recordsJson.length()) {
                    val obj = recordsJson.optJSONObject(i) ?: continue
                    val vehicleId = obj.optString("vehicleId")
                    if (vehicleId.isBlank()) continue
                    add(
                        ServiceRecord(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            vehicleId = vehicleId,
                            dateMillis = obj.optLong("dateMillis", System.currentTimeMillis()),
                            odometerKm = obj.optInt("odometerKm", 0).coerceAtLeast(0),
                            title = obj.optString("title").ifBlank { "Servis" },
                            isOilOrRoutineService = obj.optBoolean("isOilOrRoutineService", true),
                            costRupiah = obj.optLong("costRupiah", 0L).coerceAtLeast(0L),
                            workshopName = obj.optString("workshopName"),
                            notes = obj.optString("notes")
                        )
                    )
                }
            }

            val resolvedActiveId = activeId?.takeIf { id -> vehicles.any { it.id == id } }
                ?: vehicles.firstOrNull()?.id

            GarageState(
                vehicles = vehicles,
                serviceRecords = records,
                activeVehicleId = resolvedActiveId
            )
        }.getOrElse { error ->
            Log.w(TAG, "Gagal membaca $FILE_NAME, memakai data kosong: ${error.message}")
            GarageState()
        }
    }

    private fun writeToDisk(state: GarageState) {
        runCatching {
            val root = JSONObject()
            if (state.activeVehicleId != null) {
                root.put(KEY_ACTIVE_VEHICLE_ID, state.activeVehicleId)
            } else {
                root.put(KEY_ACTIVE_VEHICLE_ID, JSONObject.NULL)
            }

            val vehiclesJson = JSONArray()
            state.vehicles.forEach { v ->
                vehiclesJson.put(
                    JSONObject().apply {
                        put("id", v.id)
                        put("name", v.name)
                        put("type", v.type.name)
                        put("plateNumber", v.plateNumber)
                        put("odometerKm", v.odometerKm)
                        put("serviceIntervalKm", v.serviceIntervalKm)
                        put("lastServiceOdometerKm", v.lastServiceOdometerKm)
                        if (v.taxDueDateMillis != null) {
                            put("taxDueDateMillis", v.taxDueDateMillis)
                        } else {
                            put("taxDueDateMillis", JSONObject.NULL)
                        }
                        put("notes", v.notes)
                    }
                )
            }
            root.put(KEY_VEHICLES, vehiclesJson)

            val recordsJson = JSONArray()
            state.serviceRecords.forEach { r ->
                recordsJson.put(
                    JSONObject().apply {
                        put("id", r.id)
                        put("vehicleId", r.vehicleId)
                        put("dateMillis", r.dateMillis)
                        put("odometerKm", r.odometerKm)
                        put("title", r.title)
                        put("isOilOrRoutineService", r.isOilOrRoutineService)
                        put("costRupiah", r.costRupiah)
                        put("workshopName", r.workshopName)
                        put("notes", r.notes)
                    }
                )
            }
            root.put(KEY_SERVICE_RECORDS, recordsJson)

            val parent = garageFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()

            val tempFile = File(garageFile.parentFile, "$FILE_NAME.tmp")
            tempFile.writeText(root.toString(2), Charsets.UTF_8)
            if (garageFile.exists()) garageFile.delete()
            if (!tempFile.renameTo(garageFile)) {
                tempFile.copyTo(garageFile, overwrite = true)
                tempFile.delete()
            }
        }.onFailure { error ->
            Log.e(TAG, "Gagal menyimpan $FILE_NAME: ${error.message}", error)
        }
    }
}
