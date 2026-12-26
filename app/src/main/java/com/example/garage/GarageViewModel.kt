package com.example.garage

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GarageViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = GarageRepository.getInstance(appContext)

    val garageState: StateFlow<GarageState> = repository.state
    val isLoaded: StateFlow<Boolean> = repository.isLoaded

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isExportingCard = MutableStateFlow(false)
    val isExportingCard: StateFlow<Boolean> = _isExportingCard.asStateFlow()

    init {
        viewModelScope.launch {
            repository.load()
        }
    }

    fun addVehicle(
        name: String,
        type: VehicleType,
        plateNumber: String,
        odometerKm: Int,
        serviceIntervalKm: Int,
        lastServiceOdometerKm: Int,
        taxDueDateMillis: Long?,
        notes: String
    ) {
        viewModelScope.launch {
            repository.addVehicle(
                name = name,
                type = type,
                plateNumber = plateNumber,
                odometerKm = odometerKm,
                serviceIntervalKm = serviceIntervalKm,
                lastServiceOdometerKm = lastServiceOdometerKm,
                taxDueDateMillis = taxDueDateMillis,
                notes = notes
            )
            _statusMessage.value = "Kendaraan \"$name\" disimpan ke Garasi"
        }
    }

    fun updateVehicle(vehicle: Vehicle) {
        viewModelScope.launch {
            repository.updateVehicle(vehicle)
            _statusMessage.value = "Perubahan \"${vehicle.name}\" tersimpan"
        }
    }

    fun deleteVehicle(vehicleId: String, vehicleName: String) {
        viewModelScope.launch {
            repository.deleteVehicle(vehicleId)
            _statusMessage.value = "\"$vehicleName\" dihapus dari Garasi"
        }
    }

    fun selectActiveVehicle(vehicleId: String) {
        viewModelScope.launch {
            repository.selectActiveVehicle(vehicleId)
        }
    }

    fun updateOdometer(vehicleId: String, newOdometerKm: Int) {
        viewModelScope.launch {
            repository.updateOdometer(vehicleId, newOdometerKm)
            _statusMessage.value = "Odometer diperbarui ke ${GarageCalculations.formatKm(newOdometerKm)}"
        }
    }

    fun addTripDistanceKm(vehicleId: String, addedKm: Int, vehicleName: String) {
        if (addedKm <= 0) return
        viewModelScope.launch {
            repository.addTripDistanceKm(vehicleId, addedKm)
            _statusMessage.value = "+$addedKm km ditambahkan ke Odometer $vehicleName"
        }
    }

    fun addServiceRecord(
        vehicleId: String,
        dateMillis: Long,
        odometerKm: Int,
        title: String,
        isOilOrRoutineService: Boolean,
        costRupiah: Long,
        workshopName: String,
        notes: String
    ) {
        viewModelScope.launch {
            repository.addServiceRecord(
                vehicleId = vehicleId,
                dateMillis = dateMillis,
                odometerKm = odometerKm,
                title = title,
                isOilOrRoutineService = isOilOrRoutineService,
                costRupiah = costRupiah,
                workshopName = workshopName,
                notes = notes
            )
            _statusMessage.value = if (isOilOrRoutineService) {
                "Servis dicatat & siklus perawatan di-reset"
            } else {
                "Catatan servis ditambahkan"
            }
        }
    }

    fun deleteServiceRecord(recordId: String) {
        viewModelScope.launch {
            repository.deleteServiceRecord(recordId)
            _statusMessage.value = "Catatan servis dihapus"
        }
    }

    fun exportAndShareActiveCard(context: Context) {
        val state = garageState.value
        val active = state.activeVehicle ?: return
        val recordCount = state.recordsForVehicle(active.id).size
        if (_isExportingCard.value) return

        viewModelScope.launch {
            _isExportingCard.value = true
            val result = VehicleCardExporter.exportAndShareCard(
                context = appContext,
                vehicle = active,
                totalServiceRecords = recordCount
            )
            _isExportingCard.value = false

            result.fold(
                onSuccess = { pngFile ->
                    runCatching {
                        VehicleCardExporter.launchShareIntent(context, pngFile, active.name)
                    }.onFailure { err ->
                        _statusMessage.value = "Gagal membuka menu berbagi: ${err.localizedMessage}"
                    }
                },
                onFailure = { err ->
                    _statusMessage.value = "Gagal membuat kartu PNG: ${err.localizedMessage}"
                }
            )
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }
}
