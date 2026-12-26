package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.AudioDuckingController
import com.example.audio.AudioRouter
import com.example.audio.LoopbackMode
import com.example.audio.LoopbackState
import com.example.audio.MicLoopbackEngine
import com.example.audio.VoiceFeedbackEngine
import com.example.backup.BackupManager
import com.example.backup.BackupPreview
import com.example.backup.RestoreMode
import com.example.cockpit.RideTrackerEngine
import com.example.cockpit.RiderSimulationController
import com.example.network.AudioOutputMode
import com.example.network.ControlAlert
import com.example.network.IntercomPacketProtocol
import com.example.network.IntercomUiState
import com.example.network.QuickSignalCode
import com.example.network.TalkMode
import com.example.service.IntercomForegroundService
import com.example.service.IntercomPreferences
import com.example.service.IntercomServiceStateHolder
import com.example.service.StoredIntercomSettings
import com.example.update.AppUpdater
import com.example.update.ReleaseInfo
import com.example.update.UpdateState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class IntercomViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = IntercomPreferences(appContext)
    private val previewAudioRouter = AudioRouter(appContext)
    private val duckingController = AudioDuckingController.getInstance(appContext)
    private val testVoiceFeedback = VoiceFeedbackEngine(appContext)
    private val loopbackEngine = MicLoopbackEngine(
        context = appContext,
        audioRouter = previewAudioRouter,
        voiceFeedback = testVoiceFeedback
    )
    private val appUpdater = AppUpdater(appContext)
    private val rideTracker = RideTrackerEngine.getInstance(appContext)
    private val riderSimulation = RiderSimulationController(
        scope = viewModelScope,
        centerProvider = {
            val gps = rideTracker.state.value
            val lat = gps.lat
            val lng = gps.lng
            if (lat != null && lng != null) {
                lat to lng
            } else {
                RiderSimulationController.DEFAULT_CENTER_LAT to RiderSimulationController.DEFAULT_CENTER_LNG
            }
        }
    )

    private var downloadJob: Job? = null
    private var simBannerJob: Job? = null

    val appVersionName: String = BuildConfig.VERSION_NAME
    val updateState: StateFlow<UpdateState> = appUpdater.state
    val loopbackState: StateFlow<LoopbackState> = loopbackEngine.state

    private val _pendingBackupPreview = MutableStateFlow<BackupPreview?>(null)
    val pendingBackupPreview: StateFlow<BackupPreview?> = _pendingBackupPreview.asStateFlow()

    private val _utilityMessage = MutableStateFlow<String?>(null)
    val utilityMessage: StateFlow<String?> = _utilityMessage.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    val uiState: StateFlow<IntercomUiState> = combine(
        IntercomServiceStateHolder.state,
        previewAudioRouter.routeState,
        riderSimulation.isEnabled,
        riderSimulation.locations
    ) { serviceState, previewRoute, simOn, simLocs ->
        val withSim = serviceState.copy(
            isSimulatingRiders = simOn && !serviceState.isConnected,
            simulatedRiderLocations = if (simOn && !serviceState.isConnected) simLocs else emptyMap()
        )
        if (withSim.isSessionActive) {
            withSim
        } else {
            withSim.copy(audioRoute = previewRoute)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IntercomServiceStateHolder.state.value
    )

    init {
        previewAudioRouter.startMonitoring()
        refreshBatterySnapshot()

        val saved = preferences.loadSettings()
        applySettingsToLocalEngines(saved)
        IntercomServiceStateHolder.updateState { current ->
            if (current.isSessionActive) {
                current
            } else {
                current.copy(
                    localDeviceName = saved.riderName,
                    voxThreshold = saved.voxThreshold,
                    talkMode = saved.talkMode,
                    audioRoute = previewAudioRouter.routeState.value,
                    rogerBeepEnabled = saved.rogerBeepEnabled,
                    volumeDownPttEnabled = saved.volumeDownPttEnabled,
                    autoDuckingEnabled = saved.autoDuckingEnabled
                )
            }
        }

        // Auto-stop Loopback and clear Rider Simulation whenever a real Konvoi session starts
        viewModelScope.launch {
            IntercomServiceStateHolder.state.collect { state ->
                if (state.isSessionActive && loopbackEngine.state.value.isRunning) {
                    loopbackEngine.stop()
                }
                if (state.isConnected && riderSimulation.isEnabled.value) {
                    riderSimulation.stopAndClear()
                }
            }
        }

        // Silent background check once on startup (offline-safe, zero popups on failure)
        viewModelScope.launch {
            appUpdater.checkForUpdate(isManual = false)
        }
    }

    override fun onCleared() {
        simBannerJob?.cancel()
        riderSimulation.stopAndClear()
        loopbackEngine.release()
        testVoiceFeedback.release()
        previewAudioRouter.stopMonitoring()
        super.onCleared()
    }

    private fun applySettingsToLocalEngines(saved: StoredIntercomSettings) {
        previewAudioRouter.selectOutputMode(saved.audioOutputMode)
        duckingController.setEnabled(saved.autoDuckingEnabled)
        loopbackEngine.setVoxThreshold(saved.voxThreshold)
        loopbackEngine.setRogerBeepEnabled(saved.rogerBeepEnabled)
    }

    // --- Auto-Update ---
    fun checkUpdateManually() {
        viewModelScope.launch {
            appUpdater.checkForUpdate(isManual = true)
        }
    }

    fun startUpdateDownload(release: ReleaseInfo) {
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            appUpdater.downloadAndInstall(release)
        }
    }

    fun openUnknownSourcesSettings() {
        appUpdater.openUnknownSourcesSettings()
    }

    fun resumePendingUpdateInstallIfPermitted() {
        appUpdater.resumePendingInstallIfPermitted()
    }

    fun dismissUpdateDialog() {
        downloadJob?.cancel()
        downloadJob = null
        appUpdater.dismiss()
    }

    // --- Backup & Restore JSON (SAF) ---
    fun exportBackupToUri(uri: Uri) {
        if (_isBackupBusy.value) return
        val current = IntercomServiceStateHolder.state.value
        val snapshotSettings = StoredIntercomSettings(
            riderName = current.localDeviceName,
            voxThreshold = current.voxThreshold,
            talkMode = current.talkMode,
            audioOutputMode = current.audioRoute.selectedMode,
            rogerBeepEnabled = current.rogerBeepEnabled,
            volumeDownPttEnabled = current.volumeDownPttEnabled,
            autoDuckingEnabled = current.autoDuckingEnabled
        )
        viewModelScope.launch {
            _isBackupBusy.value = true
            val result = BackupManager.exportToUri(appContext, uri, snapshotSettings)
            _isBackupBusy.value = false
            result.fold(
                onSuccess = { msg -> _utilityMessage.value = msg },
                onFailure = { err ->
                    _utilityMessage.value = "Gagal mengekspor cadangan: ${err.localizedMessage ?: "Kesalahan tidak diketahui"}"
                }
            )
        }
    }

    fun inspectBackupFromUri(uri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            val result = BackupManager.readAndValidateFromUri(appContext, uri)
            _isBackupBusy.value = false
            result.fold(
                onSuccess = { preview -> _pendingBackupPreview.value = preview },
                onFailure = { err ->
                    _utilityMessage.value = "File cadangan tidak valid: ${err.message ?: "Data JSON rusak"}"
                }
            )
        }
    }

    fun confirmRestoreBackup(mode: RestoreMode) {
        val preview = _pendingBackupPreview.value ?: return
        _pendingBackupPreview.value = null
        val fallback = preferences.loadSettings()
        viewModelScope.launch {
            _isBackupBusy.value = true
            val result = BackupManager.restoreBackup(appContext, preview, mode, fallback)
            _isBackupBusy.value = false
            result.fold(
                onSuccess = { summary ->
                    val s = summary.restoredSettings
                    applySettingsToLocalEngines(s)
                    IntercomServiceStateHolder.updateState { current ->
                        current.copy(
                            localDeviceName = s.riderName,
                            voxThreshold = s.voxThreshold,
                            talkMode = s.talkMode,
                            rogerBeepEnabled = s.rogerBeepEnabled,
                            volumeDownPttEnabled = s.volumeDownPttEnabled,
                            autoDuckingEnabled = s.autoDuckingEnabled,
                            audioRoute = current.audioRoute.copy(selectedMode = s.audioOutputMode)
                        )
                    }
                    _utilityMessage.value = if (mode == RestoreMode.OVERWRITE) {
                        "Data dipulihkan (Timpa): ${summary.totalVehicles} kendaraan, ${summary.totalServiceRecords} servis, ${summary.totalRides} rute."
                    } else {
                        "Data digabung: +${summary.addedVehicles} kendaraan, +${summary.addedServiceRecords} servis, +${summary.addedRides} rute baru."
                    }
                },
                onFailure = { err ->
                    _utilityMessage.value = "Gagal memulihkan data: ${err.message ?: "Kesalahan file"}"
                }
            )
        }
    }

    fun dismissBackupPreview() {
        _pendingBackupPreview.value = null
    }

    fun consumeUtilityMessage() {
        _utilityMessage.value = null
    }

    // --- Self-Test: Mic Loopback ---
    fun selectLoopbackMode(mode: LoopbackMode) {
        loopbackEngine.selectMode(mode)
    }

    fun startLoopbackTest(mode: LoopbackMode = loopbackState.value.mode) {
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            _utilityMessage.value = "Putuskan sesi Konvoi terlebih dahulu untuk menjalankan Tes Mic Loopback."
            return
        }
        loopbackEngine.setVoxThreshold(uiState.value.voxThreshold)
        loopbackEngine.setRogerBeepEnabled(uiState.value.rogerBeepEnabled)
        loopbackEngine.start(mode)
    }

    fun stopLoopbackTest() {
        loopbackEngine.stop()
    }

    // --- Self-Test: Simulated Riders, TTS & SOS ---
    fun setRiderSimulationEnabled(enabled: Boolean) {
        if (enabled && IntercomServiceStateHolder.state.value.isConnected) {
            _utilityMessage.value = "Simulasi tidak dapat diaktifkan saat terhubung ke room asli."
            return
        }
        riderSimulation.setEnabled(enabled)
        _utilityMessage.value = if (enabled) {
            "Simulasi 2 rider aktif! Cek tab Kokpit untuk melihat Radar."
        } else {
            "Simulasi rider dimatikan."
        }
    }

    fun triggerTestQuickSignalTts() {
        val alert = ControlAlert(
            type = "SIGNAL",
            senderName = "Budi (Sim)",
            code = QuickSignalCode.HAZARD.name,
            timestampMs = System.currentTimeMillis()
        )
        simBannerJob?.cancel()
        IntercomServiceStateHolder.updateState { it.copy(activeSignalBanner = alert) }
        testVoiceFeedback.speakAnnouncement(alert.displayMessage, flushQueue = true)
        _utilityMessage.value = "Tes Sinyal Cepat (Bahaya di Depan) diputar."
        simBannerJob = viewModelScope.launch {
            delay(6_000L)
            IntercomServiceStateHolder.updateState { current ->
                if (current.activeSignalBanner?.timestampMs == alert.timestampMs) {
                    current.copy(activeSignalBanner = null)
                } else {
                    current
                }
            }
        }
    }

    fun triggerTestSosAlert() {
        riderSimulation.setBudiSos(true)
        val budiLoc = riderSimulation.locations.value[RiderSimulationController.SIM_BUDI_ID]
        val lat = budiLoc?.lat ?: RiderSimulationController.DEFAULT_CENTER_LAT
        val lng = budiLoc?.lng ?: RiderSimulationController.DEFAULT_CENTER_LNG
        val alert = ControlAlert(
            type = "SOS",
            senderName = "Budi (Sim)",
            code = "SOS",
            lat = lat,
            lng = lng,
            timestampMs = System.currentTimeMillis()
        )
        IntercomServiceStateHolder.updateState { it.copy(activeSosAlert = alert) }
        testVoiceFeedback.playSosWarningBeep()
        testVoiceFeedback.speakAnnouncement(alert.displayMessage, flushQueue = true)
    }

    // --- Intercom Core Controls ---
    fun updateRoomPin(rawPin: String) {
        val clean = IntercomPacketProtocol.sanitizePin(rawPin)
        IntercomServiceStateHolder.updateState { it.copy(roomPin = clean) }
    }

    fun regenerateRoomPin() {
        val nextPin = IntercomPacketProtocol.generateRandomRoomPin()
        IntercomServiceStateHolder.updateState { it.copy(roomPin = nextPin) }
    }

    fun startAsHost(roomPin: String = uiState.value.roomPin) {
        loopbackEngine.stop()
        val riderName = uiState.value.localDeviceName
        val cleanPin = IntercomPacketProtocol.sanitizePin(roomPin)
            .takeIf { IntercomPacketProtocol.isValidPin(it) }
            ?: IntercomPacketProtocol.generateRandomRoomPin()
        preferences.saveRiderName(riderName)
        IntercomServiceStateHolder.updateState { it.copy(roomPin = cleanPin) }
        val intent = IntercomForegroundService.createStartHostIntent(appContext, riderName, cleanPin)
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun startAsMember(roomPin: String = uiState.value.roomPin) {
        loopbackEngine.stop()
        val riderName = uiState.value.localDeviceName
        val cleanPin = IntercomPacketProtocol.sanitizePin(roomPin)
            .takeIf { IntercomPacketProtocol.isValidPin(it) }
            ?: uiState.value.roomPin
        preferences.saveRiderName(riderName)
        IntercomServiceStateHolder.updateState { it.copy(roomPin = cleanPin) }
        val intent = IntercomForegroundService.createStartMemberIntent(appContext, riderName, cleanPin)
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun disconnect() {
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            appContext.startService(IntercomForegroundService.createDisconnectIntent(appContext))
        }
    }

    fun toggleMute() {
        val nextMuted = !uiState.value.isMuted
        IntercomServiceStateHolder.updateState { it.copy(isMuted = nextMuted) }
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            appContext.startService(IntercomForegroundService.createToggleMuteIntent(appContext))
        }
    }

    fun setTalkMode(mode: TalkMode) {
        IntercomServiceStateHolder.updateState {
            it.copy(
                talkMode = mode,
                isPttPressed = if (mode == TalkMode.ALWAYS_ON_VOX) false else it.isPttPressed
            )
        }
        preferences.saveTalkMode(mode)

        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SET_TALK_MODE
                putExtra(IntercomForegroundService.EXTRA_TALK_MODE, mode.name)
            }
            appContext.startService(intent)
        }
    }

    fun setPttPressed(pressed: Boolean) {
        if (uiState.value.isPttPressed == pressed) return
        IntercomServiceStateHolder.updateState { it.copy(isPttPressed = pressed) }
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SET_PTT
                putExtra(IntercomForegroundService.EXTRA_PTT_PRESSED, pressed)
            }
            appContext.startService(intent)
        }
    }

    fun togglePttLatch() {
        setPttPressed(!uiState.value.isPttPressed)
    }

    fun setRogerBeepEnabled(enabled: Boolean) {
        loopbackEngine.setRogerBeepEnabled(enabled)
        IntercomServiceStateHolder.updateState { it.copy(rogerBeepEnabled = enabled) }
        preferences.saveRogerBeepEnabled(enabled)
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SET_ROGER_BEEP
                putExtra(IntercomForegroundService.EXTRA_ROGER_BEEP, enabled)
            }
            appContext.startService(intent)
        }
    }

    fun setVolumeDownPttEnabled(enabled: Boolean) {
        IntercomServiceStateHolder.updateState { it.copy(volumeDownPttEnabled = enabled) }
        preferences.saveVolumeDownPttEnabled(enabled)
    }

    fun setAutoDuckingEnabled(enabled: Boolean) {
        duckingController.setEnabled(enabled)
        IntercomServiceStateHolder.updateState { it.copy(autoDuckingEnabled = enabled) }
        preferences.saveAutoDuckingEnabled(enabled)
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SET_AUTO_DUCKING
                putExtra(IntercomForegroundService.EXTRA_AUTO_DUCKING, enabled)
            }
            appContext.startService(intent)
        }
    }

    fun shouldInterceptVolumeDownPtt(): Boolean {
        val state = IntercomServiceStateHolder.state.value
        return state.volumeDownPttEnabled && state.isConnected
    }

    fun sendQuickSignal(code: QuickSignalCode) {
        if (!IntercomServiceStateHolder.state.value.isConnected) return
        val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
            action = IntercomForegroundService.ACTION_SEND_SIGNAL
            putExtra(IntercomForegroundService.EXTRA_SIGNAL_CODE, code.name)
        }
        appContext.startService(intent)
    }

    fun triggerSos() {
        if (!IntercomServiceStateHolder.state.value.isConnected) return
        val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
            action = IntercomForegroundService.ACTION_TRIGGER_SOS
        }
        appContext.startService(intent)
    }

    fun cancelSos() {
        IntercomServiceStateHolder.updateState { it.copy(isLocalSosActive = false) }
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_CANCEL_SOS
            }
            appContext.startService(intent)
        }
    }

    fun dismissSignalBanner() {
        IntercomServiceStateHolder.updateState { it.copy(activeSignalBanner = null) }
    }

    fun dismissSosAlert() {
        val currentAlert = IntercomServiceStateHolder.state.value.activeSosAlert
        if (currentAlert?.senderName == "Budi (Sim)") {
            riderSimulation.setBudiSos(false)
        }
        IntercomServiceStateHolder.updateState { it.copy(activeSosAlert = null) }
    }

    fun setVoxThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0f, 1f)
        loopbackEngine.setVoxThreshold(clamped)
        IntercomServiceStateHolder.updateState { it.copy(voxThreshold = clamped) }
        preferences.saveVoxThreshold(clamped)

        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SET_VOX
                putExtra(IntercomForegroundService.EXTRA_VOX_THRESHOLD, clamped)
            }
            appContext.startService(intent)
        }
    }

    fun selectAudioOutput(mode: AudioOutputMode) {
        previewAudioRouter.selectOutputMode(mode)
        IntercomServiceStateHolder.updateState {
            it.copy(audioRoute = it.audioRoute.copy(selectedMode = mode))
        }
        preferences.saveAudioOutputMode(mode)

        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SELECT_AUDIO_OUTPUT
                putExtra(IntercomForegroundService.EXTRA_AUDIO_OUTPUT, mode.name)
            }
            appContext.startService(intent)
        }
    }

    fun updateRiderName(newName: String) {
        val limited = newName.take(24)
        IntercomServiceStateHolder.updateState { it.copy(localDeviceName = limited) }
        if (limited.trim().isNotEmpty()) {
            preferences.saveRiderName(limited)
        }
    }

    fun refreshAudioDevices() {
        previewAudioRouter.refreshAndApplyRoute()
        refreshBatterySnapshot()
    }

    fun dismissError() {
        IntercomServiceStateHolder.updateState { it.copy(errorMessage = null) }
    }

    private fun refreshBatterySnapshot() {
        val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (pct in 1..100) {
            IntercomServiceStateHolder.updateState { it.copy(batteryPercent = pct) }
        }
    }
}

