package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.audio.AudioRouter
import com.example.network.AudioOutputMode
import com.example.network.IntercomUiState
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
        IntercomServiceStateHolder.updateState { current ->
            if (current.isSessionActive) {
                current
            } else {
                current.copy(
                    localDeviceName = saved.riderName,
                    voxThreshold = saved.voxThreshold,
                    talkMode = saved.talkMode,
                    audioRoute = previewAudioRouter.routeState.value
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

    fun startAsHost() {
        val riderName = uiState.value.localDeviceName
        preferences.saveRiderName(riderName)
        val intent = IntercomForegroundService.createStartHostIntent(appContext, riderName)
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun startAsMember() {
        val riderName = uiState.value.localDeviceName
        preferences.saveRiderName(riderName)
        val intent = IntercomForegroundService.createStartMemberIntent(appContext, riderName)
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
