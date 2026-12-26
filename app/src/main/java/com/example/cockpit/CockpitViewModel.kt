package com.example.cockpit

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.garage.Vehicle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CockpitViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val tracker = RideTrackerEngine.getInstance(appContext)
    private val historyStore = RideHistoryStore.getInstance(appContext)

    val gpsState: StateFlow<GpsLiveSnapshot> = tracker.state
    val rideHistory: StateFlow<List<RideSession>> = historyStore.rides

    private val _radarZoom = MutableStateFlow(RadarZoom.M150)
    val radarZoom: StateFlow<RadarZoom> = _radarZoom.asStateFlow()

    private val _radarOrientation = MutableStateFlow(RadarOrientation.HEADING_UP)
    val radarOrientation: StateFlow<RadarOrientation> = _radarOrientation.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            historyStore.load()
        }
    }

    fun startGpsIfPermitted() {
        tracker.startLocationUpdates()
    }

    fun stopGpsIfNotRecording() {
        if (tracker.state.value.recordingStatus == RideRecordingStatus.IDLE) {
            tracker.stopLocationUpdates()
        }
    }

    fun setRadarZoom(zoom: RadarZoom) {
        _radarZoom.value = zoom
    }

    fun toggleRadarOrientation() {
        _radarOrientation.value = when (_radarOrientation.value) {
            RadarOrientation.HEADING_UP -> RadarOrientation.NORTH_UP
            RadarOrientation.NORTH_UP -> RadarOrientation.HEADING_UP
        }
    }

    fun startRecording() {
        tracker.startRecording()
        _statusMessage.value = "Perekaman rute dimulai"
    }

    fun pauseRecording() {
        tracker.pauseRecording()
        _statusMessage.value = "Perekaman rute dijeda"
    }

    fun resumeRecording() {
        tracker.resumeRecording()
        _statusMessage.value = "Perekaman rute dilanjutkan"
    }

    fun discardRecording() {
        tracker.discardRecording()
        _statusMessage.value = "Rekaman dibatalkan"
    }

    fun finishAndSaveRide(
        title: String,
        activeVehicle: Vehicle?,
        onSaved: (RideSession) -> Unit
    ) {
        val session = tracker.finalizeRideSession(title, activeVehicle)
        viewModelScope.launch {
            historyStore.saveRide(session)
            _statusMessage.value = "Perjalanan \"${session.title}\" tersimpan"
            onSaved(session)
        }
    }

    fun deleteRide(rideId: String, title: String) {
        viewModelScope.launch {
            historyStore.deleteRide(rideId)
            _statusMessage.value = "Riwayat \"$title\" dihapus"
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }
}
