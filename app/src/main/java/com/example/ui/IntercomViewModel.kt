package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.AudioDuckingController
import com.example.audio.AudioRouter
import com.example.network.AudioOutputMode
import com.example.network.IntercomPacketProtocol
import com.example.network.IntercomUiState
import com.example.network.QuickSignalCode
import com.example.network.RiderRole
import com.example.network.TalkMode
import com.example.service.IntercomForegroundService
import com.example.service.IntercomPreferences
import com.example.service.IntercomServiceStateHolder
import com.example.update.AppUpdater
import com.example.update.ReleaseInfo
import com.example.update.UpdateState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class IntercomViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = IntercomPreferences(appContext)
    private val previewAudioRouter = AudioRouter(appContext)
    private val duckingController = AudioDuckingController.getInstance(appContext)
    private val appUpdater = AppUpdater(appContext)

    private var downloadJob: Job? = null

    val appVersionName: String = BuildConfig.VERSION_NAME
    val updateState: StateFlow<UpdateState> = appUpdater.state

    val uiState: StateFlow<IntercomUiState> = combine(
        IntercomServiceStateHolder.state,
        previewAudioRouter.routeState
    ) { serviceState, previewRoute ->
        if (serviceState.isSessionActive) {
            serviceState
        } else {
            serviceState.copy(audioRoute = previewRoute)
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
        previewAudioRouter.selectOutputMode(saved.audioOutputMode)
        duckingController.setEnabled(saved.autoDuckingEnabled)

        IntercomServiceStateHolder.updateState { current ->
            if (current.isSessionActive) {
                current
            } else {
                current.copy(
                    localDeviceName = saved.riderName,
                    riderRole = saved.riderRole,
                    motorName = saved.motorName,
                    voxThreshold = saved.voxThreshold,
                    talkMode = saved.talkMode,
                    audioRoute = previewAudioRouter.routeState.value,
                    rogerBeepEnabled = saved.rogerBeepEnabled,
                    volumeDownPttEnabled = saved.volumeDownPttEnabled,
                    autoDuckingEnabled = saved.autoDuckingEnabled
                )
            }
        }

        // Silent background check once on startup (offline-safe, zero popups on failure)
        viewModelScope.launch {
            appUpdater.checkForUpdate(isManual = false)
        }
    }

    override fun onCleared() {
        previewAudioRouter.stopMonitoring()
        super.onCleared()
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
        val state = uiState.value
        val riderName = state.localDeviceName
        val cleanPin = IntercomPacketProtocol.sanitizePin(roomPin)
            .takeIf { IntercomPacketProtocol.isValidPin(it) }
            ?: IntercomPacketProtocol.generateRandomRoomPin()
        preferences.saveRiderName(riderName)
        IntercomServiceStateHolder.updateState { it.copy(roomPin = cleanPin) }
        val intent = IntercomForegroundService.createStartHostIntent(
            context = appContext,
            riderName = riderName,
            roomPin = cleanPin,
            riderRole = state.riderRole,
            motorName = state.motorName
        )
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun startAsMember(roomPin: String = uiState.value.roomPin) {
        val state = uiState.value
        val riderName = state.localDeviceName
        val cleanPin = IntercomPacketProtocol.sanitizePin(roomPin)
            .takeIf { IntercomPacketProtocol.isValidPin(it) }
            ?: state.roomPin
        preferences.saveRiderName(riderName)
        IntercomServiceStateHolder.updateState { it.copy(roomPin = cleanPin) }
        val intent = IntercomForegroundService.createStartMemberIntent(
            context = appContext,
            riderName = riderName,
            roomPin = cleanPin,
            riderRole = state.riderRole,
            motorName = state.motorName
        )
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
        IntercomServiceStateHolder.updateState { it.copy(activeSosAlert = null) }
    }

    fun setVoxThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0f, 1f)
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

    fun updateRiderRole(role: RiderRole) {
        IntercomServiceStateHolder.updateState { it.copy(riderRole = role) }
        preferences.saveRiderRole(role)
        pushProfileToServiceIfActive(role, IntercomServiceStateHolder.state.value.motorName)
    }

    fun updateMotorName(motorName: String) {
        val cleaned = motorName.trim().take(32)
        IntercomServiceStateHolder.updateState { it.copy(motorName = cleaned) }
        preferences.saveMotorName(cleaned)
        pushProfileToServiceIfActive(IntercomServiceStateHolder.state.value.riderRole, cleaned)
    }

    private fun pushProfileToServiceIfActive(role: RiderRole, motorName: String) {
        if (IntercomServiceStateHolder.state.value.isSessionActive) {
            val intent = Intent(appContext, IntercomForegroundService::class.java).apply {
                action = IntercomForegroundService.ACTION_SET_RIDER_PROFILE
                putExtra(IntercomForegroundService.EXTRA_RIDER_ROLE, role.code)
                putExtra(IntercomForegroundService.EXTRA_MOTOR_NAME, motorName)
            }
            appContext.startService(intent)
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
