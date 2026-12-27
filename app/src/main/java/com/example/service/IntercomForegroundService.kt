package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioDuckingController
import com.example.audio.AudioRouter
import com.example.audio.AudioStreamEngine
import com.example.audio.DuckingSource
import com.example.audio.VoiceFeedbackEngine
import com.example.cockpit.RideTrackerEngine
import com.example.cockpit.RiderLocation
import com.example.network.AudioOutputMode
import com.example.network.ConnectionStatus
import com.example.network.ControlAlert
import com.example.network.IntercomPacketProtocol
import com.example.network.IntercomRole
import com.example.network.IntercomUiState
import com.example.network.NearbyIntercomManager
import com.example.network.QuickSignalCode
import com.example.network.RiderRole
import com.example.network.SignalQuality
import com.example.network.TalkMode
import com.example.network.defaultDeviceDisplayName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Shared state holder keeping Compose UI and ViewModel synchronized with the ForegroundService
 * even when switching back from Google Maps or rotating the screen.
 */
object IntercomServiceStateHolder {
    private val _state = MutableStateFlow(IntercomUiState())
    val state: StateFlow<IntercomUiState> = _state.asStateFlow()

    internal fun updateState(transform: (IntercomUiState) -> IntercomUiState) {
        _state.update(transform)
    }
}

/**
 * ForegroundService keeping P2P_STAR multi-rider Nearby Connections & low-latency packet audio
 * active while the screen is off or while navigating in Google Maps.
 */
class IntercomForegroundService : Service() {

    companion object {
        private const val TAG = "BoncengForegroundSvc"
        private const val CHANNEL_ID = "boncengtalk_intercom_channel"
        private const val NOTIFICATION_ID = 2601
        private const val WAKE_LOCK_TAG = "BoncengTalk::IntercomWakeLock"
        private const val WIFI_LOCK_TAG = "BoncengTalk::IntercomWifiLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60L * 60L * 1000L

        const val ACTION_START_HOST = "com.example.action.START_HOST"
        const val ACTION_START_MEMBER = "com.example.action.START_MEMBER"
        const val ACTION_TOGGLE_MUTE = "com.example.action.TOGGLE_MUTE"
        const val ACTION_SET_TALK_MODE = "com.example.action.SET_TALK_MODE"
        const val ACTION_SET_PTT = "com.example.action.SET_PTT"
        const val ACTION_TOGGLE_PTT_LATCH = "com.example.action.TOGGLE_PTT_LATCH"
        const val ACTION_SET_VOX = "com.example.action.SET_VOX"
        const val ACTION_SELECT_AUDIO_OUTPUT = "com.example.action.SELECT_AUDIO_OUTPUT"
        const val ACTION_SEND_SIGNAL = "com.example.action.SEND_SIGNAL"
        const val ACTION_TRIGGER_SOS = "com.example.action.TRIGGER_SOS"
        const val ACTION_CANCEL_SOS = "com.example.action.CANCEL_SOS"
        const val ACTION_SET_ROGER_BEEP = "com.example.action.SET_ROGER_BEEP"
        const val ACTION_SET_AUTO_DUCKING = "com.example.action.SET_AUTO_DUCKING"
        const val ACTION_SET_RIDER_PROFILE = "com.example.action.SET_RIDER_PROFILE"
        const val ACTION_DISCONNECT = "com.example.action.DISCONNECT"

        const val EXTRA_DEVICE_NAME = "extra_device_name"
        const val EXTRA_RIDER_ROLE = "extra_rider_role"
        const val EXTRA_MOTOR_NAME = "extra_motor_name"
        const val EXTRA_ROOM_PIN = "extra_room_pin"
        const val EXTRA_TALK_MODE = "extra_talk_mode"
        const val EXTRA_PTT_PRESSED = "extra_ptt_pressed"
        const val EXTRA_VOX_THRESHOLD = "extra_vox_threshold"
        const val EXTRA_AUDIO_OUTPUT = "extra_audio_output"
        const val EXTRA_SIGNAL_CODE = "extra_signal_code"
        const val EXTRA_ROGER_BEEP = "extra_roger_beep"
        const val EXTRA_AUTO_DUCKING = "extra_auto_ducking"

        fun createStartHostIntent(
            context: Context,
            riderName: String,
            roomPin: String,
            riderRole: RiderRole,
            motorName: String
        ): Intent =
            Intent(context, IntercomForegroundService::class.java).apply {
                action = ACTION_START_HOST
                putExtra(EXTRA_DEVICE_NAME, riderName)
                putExtra(EXTRA_ROOM_PIN, roomPin)
                putExtra(EXTRA_RIDER_ROLE, riderRole.code)
                putExtra(EXTRA_MOTOR_NAME, motorName)
            }

        fun createStartMemberIntent(
            context: Context,
            riderName: String,
            roomPin: String,
            riderRole: RiderRole,
            motorName: String
        ): Intent =
            Intent(context, IntercomForegroundService::class.java).apply {
                action = ACTION_START_MEMBER
                putExtra(EXTRA_DEVICE_NAME, riderName)
                putExtra(EXTRA_ROOM_PIN, roomPin)
                putExtra(EXTRA_RIDER_ROLE, riderRole.code)
                putExtra(EXTRA_MOTOR_NAME, motorName)
            }

        fun createDisconnectIntent(context: Context): Intent =
            Intent(context, IntercomForegroundService::class.java).apply {
                action = ACTION_DISCONNECT
            }

        fun createToggleMuteIntent(context: Context): Intent =
            Intent(context, IntercomForegroundService::class.java).apply {
                action = ACTION_TOGGLE_MUTE
            }
    }

    inner class LocalBinder : Binder() {
        fun getService(): IntercomForegroundService = this@IntercomForegroundService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var audioRouter: AudioRouter
    private lateinit var audioEngine: AudioStreamEngine
    private lateinit var duckingController: AudioDuckingController
    private lateinit var voiceFeedback: VoiceFeedbackEngine
    private lateinit var nearbyManager: NearbyIntercomManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var rideTracker: RideTrackerEngine

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var mediaSession: MediaSession? = null
    private var signalBannerJob: Job? = null
    private var isBatteryReceiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) {
                val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                IntercomServiceStateHolder.updateState { it.copy(batteryPercent = pct) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()

        audioRouter = AudioRouter(this)
        audioEngine = AudioStreamEngine()
        duckingController = AudioDuckingController.getInstance(this)
        voiceFeedback = VoiceFeedbackEngine(this)
        rideTracker = RideTrackerEngine.getInstance(this)
        nearbyManager = NearbyIntercomManager(
            context = this,
            onAudioChannelActiveChanged = { isActive, localSenderId ->
                audioEngine.setLocalSenderId(localSenderId)
                if (isActive) {
                    rideTracker.startLocationUpdates()
                    audioRouter.activateCommunicationSession()
                    audioEngine.resetStats()
                    audioEngine.startPlayback()
                    audioEngine.startCapture(
                        onAudioPacketReady = { packetBytes ->
                            nearbyManager.sendAudioPacket(packetBytes)
                        },
                        onTransmissionStateChanged = { started ->
                            if (IntercomServiceStateHolder.state.value.rogerBeepEnabled) {
                                voiceFeedback.playRogerBeep(started)
                            }
                        },
                        onCaptureError = { error ->
                            Log.w(TAG, "Audio capture error: ${error.message}")
                        }
                    )
                    setupMediaSession()
                } else {
                    releaseMediaSession()
                    audioEngine.stopAll()
                    audioRouter.deactivateCommunicationSession()
                }
            },
            onIncomingAudioPacket = { senderId, packetBytes ->
                audioEngine.enqueueRemoteMuLawPacket(senderId, packetBytes)
            },
            onIncomingControlAlert = { alert ->
                handleIncomingControlAlert(alert)
            },
            onRemoteRiderRemoved = { senderId ->
                audioEngine.removeRemoteSender(senderId)
            },
            onBandwidthQualityChanged = { quality ->
                val targetMs = if (quality == SignalQuality.LOW) {
                    AudioStreamEngine.FRAME_DURATION_LOW_BW_MS
                } else {
                    AudioStreamEngine.FRAME_DURATION_NORMAL_MS
                }
                audioEngine.setFrameDurationMs(targetMs)
                audioEngine.updateExternalStats(nearbyManager.getTxDroppedCount(), quality)
            },
            onFatalSessionError = { errorMsg ->
                handleFatalSessionError(errorMsg)
            }
        )

        audioRouter.startMonitoring()
        registerBatteryMonitor()
        observeComponents()

        val current = IntercomServiceStateHolder.state.value
        duckingController.setEnabled(current.autoDuckingEnabled)
        audioEngine.setMuted(current.isMuted)
        audioEngine.setTalkMode(current.talkMode)
        audioEngine.setVoxThreshold(current.voxThreshold)
        audioRouter.selectOutputMode(current.audioRoute.selectedMode)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_HOST -> {
                val state = IntercomServiceStateHolder.state.value
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME) ?: state.localDeviceName
                val pin = intent.getStringExtra(EXTRA_ROOM_PIN) ?: state.roomPin
                val role = intent.getStringExtra(EXTRA_RIDER_ROLE)?.let { RiderRole.fromCode(it) } ?: state.riderRole
                val motor = intent.getStringExtra(EXTRA_MOTOR_NAME) ?: state.motorName
                startIntercomAs(IntercomRole.HOST_ROAD_CAPTAIN, name, pin, role, motor)
            }

            ACTION_START_MEMBER -> {
                val state = IntercomServiceStateHolder.state.value
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME) ?: state.localDeviceName
                val pin = intent.getStringExtra(EXTRA_ROOM_PIN) ?: state.roomPin
                val role = intent.getStringExtra(EXTRA_RIDER_ROLE)?.let { RiderRole.fromCode(it) } ?: state.riderRole
                val motor = intent.getStringExtra(EXTRA_MOTOR_NAME) ?: state.motorName
                startIntercomAs(IntercomRole.MEMBER_RIDER, name, pin, role, motor)
            }

            ACTION_TOGGLE_MUTE -> toggleMute()

            ACTION_SET_TALK_MODE -> {
                val modeName = intent.getStringExtra(EXTRA_TALK_MODE)
                val mode = runCatching { TalkMode.valueOf(modeName.orEmpty()) }
                    .getOrDefault(TalkMode.ALWAYS_ON_VOX)
                setTalkMode(mode)
            }

            ACTION_SET_PTT -> {
                val pressed = intent.getBooleanExtra(EXTRA_PTT_PRESSED, false)
                setPttPressed(pressed)
            }

            ACTION_TOGGLE_PTT_LATCH -> togglePttLatch()

            ACTION_SET_VOX -> {
                val threshold = intent.getFloatExtra(EXTRA_VOX_THRESHOLD, 0.18f)
                setVoxThreshold(threshold)
            }

            ACTION_SELECT_AUDIO_OUTPUT -> {
                val modeName = intent.getStringExtra(EXTRA_AUDIO_OUTPUT)
                val mode = runCatching { AudioOutputMode.valueOf(modeName.orEmpty()) }
                    .getOrDefault(AudioOutputMode.AUTO_BLUETOOTH)
                selectAudioOutput(mode)
            }

            ACTION_SEND_SIGNAL -> {
                val codeName = intent.getStringExtra(EXTRA_SIGNAL_CODE).orEmpty()
                QuickSignalCode.fromCode(codeName)?.let { sendQuickSignal(it) }
            }

            ACTION_TRIGGER_SOS -> triggerLocalSos()

            ACTION_CANCEL_SOS -> cancelLocalSos()

            ACTION_SET_ROGER_BEEP -> {
                val enabled = intent.getBooleanExtra(EXTRA_ROGER_BEEP, true)
                IntercomServiceStateHolder.updateState { it.copy(rogerBeepEnabled = enabled) }
            }

            ACTION_SET_AUTO_DUCKING -> {
                val enabled = intent.getBooleanExtra(EXTRA_AUTO_DUCKING, true)
                duckingController.setEnabled(enabled)
                IntercomServiceStateHolder.updateState { it.copy(autoDuckingEnabled = enabled) }
            }

            ACTION_SET_RIDER_PROFILE -> {
                val state = IntercomServiceStateHolder.state.value
                val role = intent.getStringExtra(EXTRA_RIDER_ROLE)?.let { RiderRole.fromCode(it) } ?: state.riderRole
                val motor = intent.getStringExtra(EXTRA_MOTOR_NAME) ?: state.motorName
                nearbyManager.setRiderProfile(role, motor)
                IntercomServiceStateHolder.updateState { it.copy(riderRole = role, motorName = motor) }
            }

            ACTION_DISCONNECT -> stopSessionAndService()
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "Destroying IntercomForegroundService")
        signalBannerJob?.cancel()
        releaseMediaSession()
        serviceScope.cancel()
        audioEngine.stopAll()
        duckingController.setSourceActive(DuckingSource.INCOMING_AUDIO, false)
        duckingController.setSourceActive(DuckingSource.LOCAL_TX, false)
        voiceFeedback.release()
        nearbyManager.release()
        audioRouter.deactivateCommunicationSession()
        audioRouter.stopMonitoring()
        releaseWakeAndWifiLocks()
        unregisterBatteryMonitor()
        IntercomServiceStateHolder.updateState {
            it.copy(
                role = IntercomRole.NONE,
                connectionStatus = ConnectionStatus.IDLE,
                isAdvertisingOpen = false,
                connectedRiders = emptyList(),
                isPttPressed = false,
                micLevel = 0f,
                isTransmitting = false,
                speakingSenderIds = emptySet(),
                connectedSinceMs = null,
                reconnectAttempt = 0,
                statusMessage = null,
                remoteRiderLocations = emptyMap(),
                isLocalSosActive = false,
                activeSignalBanner = null
            )
        }
        super.onDestroy()
    }

    fun startIntercomAs(
        role: IntercomRole,
        riderName: String,
        roomPin: String,
        riderRole: RiderRole,
        motorName: String
    ) {
        val cleanName = riderName.trim().ifBlank { defaultDeviceDisplayName() }
        val cleanMotor = motorName.trim().take(32)
        val cleanPin = IntercomPacketProtocol.sanitizePin(roomPin)
            .takeIf { IntercomPacketProtocol.isValidPin(it) }
            ?: IntercomPacketProtocol.generateRandomRoomPin()
        IntercomServiceStateHolder.updateState {
            it.copy(
                localDeviceName = cleanName,
                riderRole = riderRole,
                motorName = cleanMotor,
                roomPin = cleanPin,
                role = role,
                errorMessage = null,
                isLocalSosActive = false,
                activeSignalBanner = null,
                activeSosAlert = null
            )
        }

        promoteToForeground()
        acquireWakeAndWifiLocks()

        when (role) {
            IntercomRole.HOST_ROAD_CAPTAIN -> nearbyManager.startAsHost(cleanName, cleanPin, riderRole, cleanMotor)
            IntercomRole.MEMBER_RIDER -> nearbyManager.startAsMember(cleanName, cleanPin, riderRole, cleanMotor)
            IntercomRole.NONE -> stopSessionAndService()
        }
    }

    fun toggleMute() {
        setMuted(!IntercomServiceStateHolder.state.value.isMuted)
    }

    fun setMuted(muted: Boolean) {
        audioEngine.setMuted(muted)
        IntercomServiceStateHolder.updateState { it.copy(isMuted = muted) }
        updateNotificationIfActive()
    }

    fun setTalkMode(mode: TalkMode) {
        audioEngine.setTalkMode(mode)
        if (mode == TalkMode.ALWAYS_ON_VOX) {
            audioEngine.setPttPressed(false)
        }
        IntercomServiceStateHolder.updateState {
            it.copy(
                talkMode = mode,
                isPttPressed = if (mode == TalkMode.ALWAYS_ON_VOX) false else it.isPttPressed
            )
        }
        updateNotificationIfActive()
    }

    fun setPttPressed(pressed: Boolean) {
        audioEngine.setPttPressed(pressed)
        IntercomServiceStateHolder.updateState { it.copy(isPttPressed = pressed) }
    }

    fun togglePttLatch() {
        val current = IntercomServiceStateHolder.state.value
        if (current.talkMode == TalkMode.ALWAYS_ON_VOX) {
            toggleMute()
        } else {
            setPttPressed(!current.isPttPressed)
        }
    }

    fun setVoxThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0f, 1f)
        audioEngine.setVoxThreshold(clamped)
        IntercomServiceStateHolder.updateState { it.copy(voxThreshold = clamped) }
    }

    fun selectAudioOutput(mode: AudioOutputMode) {
        audioRouter.selectOutputMode(mode)
        updateNotificationIfActive()
    }

    fun sendQuickSignal(code: QuickSignalCode) {
        val state = IntercomServiceStateHolder.state.value
        val alert = ControlAlert(
            type = "SIGNAL",
            senderName = state.localDeviceName,
            role = state.riderRole.code,
            code = code.name,
            timestampMs = System.currentTimeMillis()
        )
        nearbyManager.sendControlAlert(alert)
        showTransientSignalBanner(alert)
        if (state.rogerBeepEnabled) {
            voiceFeedback.playRogerBeep(started = true)
        }
    }

    fun triggerLocalSos() {
        val coords = resolveLatestCoordinates()
        val state = IntercomServiceStateHolder.state.value
        val alert = ControlAlert(
            type = "SOS",
            senderName = state.localDeviceName,
            role = state.riderRole.code,
            code = "SOS",
            lat = coords?.first,
            lng = coords?.second,
            timestampMs = System.currentTimeMillis()
        )
        IntercomServiceStateHolder.updateState { it.copy(isLocalSosActive = true) }
        nearbyManager.sendControlAlert(alert)
        pushGpsTelemetrySnapshot(isSosFlag = true)
        voiceFeedback.playSosWarningBeep()
    }

    fun cancelLocalSos() {
        IntercomServiceStateHolder.updateState { it.copy(isLocalSosActive = false) }
        pushGpsTelemetrySnapshot(isSosFlag = false)
    }

    fun stopSessionAndService() {
        signalBannerJob?.cancel()
        releaseMediaSession()
        audioEngine.stopAll()
        duckingController.setSourceActive(DuckingSource.INCOMING_AUDIO, false)
        duckingController.setSourceActive(DuckingSource.LOCAL_TX, false)
        nearbyManager.disconnect(userInitiated = true)
        audioRouter.deactivateCommunicationSession()
        releaseWakeAndWifiLocks()
        IntercomServiceStateHolder.updateState { it.copy(isLocalSosActive = false) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun handleIncomingControlAlert(alert: ControlAlert) {
        if (alert.isSos) {
            IntercomServiceStateHolder.updateState { it.copy(activeSosAlert = alert) }
            voiceFeedback.playSosWarningBeep()
            voiceFeedback.speakAnnouncement(alert.displayMessage, flushQueue = true)
        } else {
            showTransientSignalBanner(alert)
            voiceFeedback.speakAnnouncement(alert.displayMessage, flushQueue = true)
        }
    }

    private fun showTransientSignalBanner(alert: ControlAlert) {
        signalBannerJob?.cancel()
        IntercomServiceStateHolder.updateState { it.copy(activeSignalBanner = alert) }
        signalBannerJob = serviceScope.launch {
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

    private fun resolveLatestCoordinates(): Pair<Double, Double>? {
        val gps = rideTracker.state.value
        val lat = gps.lat
        val lng = gps.lng
        if (lat != null && lng != null) return lat to lng

        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val last: Location? = runCatching {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }.getOrNull()
        return last?.let { it.latitude to it.longitude }
    }

    private fun pushGpsTelemetrySnapshot(isSosFlag: Boolean) {
        val netState = nearbyManager.networkState.value
        if (netState.status != ConnectionStatus.CONNECTED) return
        val coords = resolveLatestCoordinates() ?: return
        val gps = rideTracker.state.value
        val uiState = IntercomServiceStateHolder.state.value
        nearbyManager.sendGpsTelemetry(
            RiderLocation(
                id = "rider_${netState.localSenderId}",
                name = uiState.localDeviceName,
                role = uiState.riderRole.code,
                motorName = uiState.motorName,
                lat = coords.first,
                lng = coords.second,
                speedKmh = gps.speedKmh,
                headingDeg = gps.headingDeg,
                altitudeM = gps.altitudeM,
                isSos = isSosFlag,
                lastUpdatedMs = System.currentTimeMillis()
            )
        )
    }

    private fun setupMediaSession() {
        if (mediaSession != null) return
        runCatching {
            mediaSession = MediaSession(this, "BoncengTalkPttSession").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        }
                        if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                            when (keyEvent.keyCode) {
                                KeyEvent.KEYCODE_HEADSETHOOK,
                                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                    togglePttLatch()
                                    return true
                                }
                            }
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }
                })
                setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(
                            PlaybackState.ACTION_PLAY_PAUSE or
                                PlaybackState.ACTION_PLAY or
                                PlaybackState.ACTION_PAUSE
                        )
                        .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                        .build()
                )
                isActive = true
            }
        }.onFailure { err ->
            Log.w(TAG, "MediaSession setup skipped: ${err.message}")
        }
    }

    private fun releaseMediaSession() {
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
    }

    private fun handleFatalSessionError(errorMessage: String) {
        audioEngine.stopAll()
        audioRouter.deactivateCommunicationSession()
        releaseWakeAndWifiLocks()
        IntercomServiceStateHolder.updateState {
            it.copy(
                role = IntercomRole.NONE,
                connectionStatus = ConnectionStatus.IDLE,
                isAdvertisingOpen = false,
                connectedRiders = emptyList(),
                isPttPressed = false,
                micLevel = 0f,
                isTransmitting = false,
                speakingSenderIds = emptySet(),
                connectedSinceMs = null,
                reconnectAttempt = 0,
                statusMessage = null,
                errorMessage = errorMessage,
                remoteRiderLocations = emptyMap()
            )
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun observeComponents() {
        serviceScope.launch {
            combine(
                nearbyManager.networkState,
                audioRouter.routeState,
                audioEngine.dspStatus,
                audioEngine.speakingSenderIds,
                audioEngine.isTransmitting
            ) { network, route, dsp, speakingIds, localTx ->
                val enrichedRiders = network.riders.map { rider ->
                    val speakingNow = if (rider.isLocalUser) {
                        localTx
                    } else {
                        rider.senderId in speakingIds
                    }
                    rider.copy(isSpeaking = speakingNow)
                }

                val anyRemoteSpeaking = speakingIds.isNotEmpty()
                duckingController.setSourceActive(DuckingSource.INCOMING_AUDIO, anyRemoteSpeaking)
                duckingController.setSourceActive(DuckingSource.LOCAL_TX, localTx)

                IntercomServiceStateHolder.state.value.copy(
                    role = if (network.status == ConnectionStatus.IDLE) IntercomRole.NONE else network.role,
                    connectionStatus = network.status,
                    localSenderId = network.localSenderId,
                    isAdvertisingOpen = network.isAdvertisingOpen,
                    connectedRiders = enrichedRiders,
                    reconnectAttempt = network.reconnectAttempt,
                    connectedSinceMs = network.connectedSinceMs,
                    statusMessage = network.statusMessage,
                    errorMessage = network.errorMessage,
                    audioRoute = route,
                    dspStatus = dsp,
                    speakingSenderIds = speakingIds,
                    isTransmitting = localTx,
                    remoteRiderLocations = network.remoteRiderLocations
                )
            }.collect { updated ->
                IntercomServiceStateHolder.updateState { updated }
                updateNotificationIfActive()
            }
        }

        serviceScope.launch {
            audioEngine.micLevel.collect { level ->
                IntercomServiceStateHolder.updateState { current ->
                    current.copy(micLevel = level)
                }
            }
        }

        serviceScope.launch {
            audioEngine.diagnostics.collect { diag ->
                IntercomServiceStateHolder.updateState { current ->
                    current.copy(audioDiagnostics = diag)
                }
            }
        }

        // Sync TX/relay drop counters & BW into diagnostics lightly (~1 Hz)
        serviceScope.launch {
            while (isActive) {
                if (nearbyManager.networkState.value.status == ConnectionStatus.CONNECTED) {
                    audioEngine.updateExternalStats(
                        txDrops = nearbyManager.getTxDroppedCount(),
                        bandwidthQuality = nearbyManager.getAggregateBandwidth()
                    )
                }
                delay(1_000L)
            }
        }

        // Background GPS telemetry emitter (2s throttle inside NearbyIntercomManager) + stale pruning
        serviceScope.launch {
            while (isActive) {
                val netState = nearbyManager.networkState.value
                if (netState.status == ConnectionStatus.CONNECTED) {
                    val isLocalSos = IntercomServiceStateHolder.state.value.isLocalSosActive
                    pushGpsTelemetrySnapshot(isSosFlag = isLocalSos)
                    nearbyManager.pruneExpiredLocations()
                }
                delay(2_000L)
            }
        }
    }

    private fun promoteToForeground() {
        val notification = buildNotification(IntercomServiceStateHolder.state.value)
        val foregroundType = resolveForegroundServiceType()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
        } catch (se: SecurityException) {
            Log.e(TAG, "SecurityException starting foreground service: ${se.message}")
            IntercomServiceStateHolder.updateState {
                it.copy(
                    errorMessage = "Izin mikrofon atau perangkat Bluetooth diperlukan untuk menjalankan interkom."
                )
            }
            stopSelf()
        }
    }

    private fun resolveForegroundServiceType(): Int {
        val hasFineLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarseLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasAnyLocation = hasFineLocation || hasCoarseLocation

        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val hasBtConnect = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED

                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                if (hasBtConnect) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                }
                if (hasAnyLocation) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                types
            }

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                if (hasAnyLocation) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                }
                types
            }

            else -> 0
        }
    }

    private fun updateNotificationIfActive() {
        val state = IntercomServiceStateHolder.state.value
        if (state.isSessionActive) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    private fun buildNotification(state: IntercomUiState): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val mutePendingIntent = PendingIntent.getService(
            this,
            1,
            createToggleMuteIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectPendingIntent = PendingIntent.getService(
            this,
            2,
            createDisconnectIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (state.connectionStatus) {
            ConnectionStatus.CONNECTED -> {
                val count = state.onlineRiderCount
                val roleTag = if (state.role == IntercomRole.HOST_ROAD_CAPTAIN) "Road Captain" else "Grup"
                "BoncengTalk • $count Rider Online ($roleTag)"
            }

            ConnectionStatus.ADVERTISING -> "BoncengTalk • Menunggu Rider Bergabung"
            ConnectionStatus.DISCOVERING -> "BoncengTalk • Mencari Road Captain"
            ConnectionStatus.CONNECTING -> "BoncengTalk • Menyambungkan ke Grup…"
            ConnectionStatus.RECONNECTING -> "BoncengTalk • Menyambung Ulang…"
            ConnectionStatus.IDLE -> "BoncengTalk"
        }

        val micLabel = when {
            state.isMuted -> "Mic Di-Mute"
            state.talkMode == TalkMode.PUSH_TO_TALK -> "Mode PTT Tahan"
            state.talkMode == TalkMode.PTT_TOGGLE -> "Mode PTT 1x Ketuk"
            else -> "Mic Aktif (VOX)"
        }
        val pinSuffix = if (state.roomPin.isNotBlank()) " • PIN ${state.roomPin}" else ""
        val subtitle = "$micLabel$pinSuffix • Audio: ${state.audioRoute.activeDeviceName}"

        val muteActionTitle = if (state.isMuted) {
            getString(R.string.notif_action_unmute)
        } else {
            getString(R.string.notif_action_mute)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_intercom)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .addAction(
                if (state.isMuted) android.R.drawable.ic_lock_silent_mode_off else android.R.drawable.ic_lock_silent_mode,
                muteActionTitle,
                mutePendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.notif_action_disconnect),
                disconnectPendingIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun acquireWakeAndWifiLocks() {
        if (wakeLock?.isHeld != true) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }
        if (wifiLock?.isHeld != true) {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null) {
                val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = runCatching {
                    wifiManager.createWifiLock(wifiMode, WIFI_LOCK_TAG).apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "WifiLock unavailable: ${err.message}")
                }.getOrNull()
            }
        }
    }

    private fun releaseWakeAndWifiLocks() {
        wakeLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wakeLock = null

        wifiLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wifiLock = null
    }

    private fun registerBatteryMonitor() {
        val batteryManager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val initialPct = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (initialPct in 1..100) {
            IntercomServiceStateHolder.updateState { it.copy(batteryPercent = initialPct) }
        }
        if (!isBatteryReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                batteryReceiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isBatteryReceiverRegistered = true
        }
    }

    private fun unregisterBatteryMonitor() {
        if (isBatteryReceiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            isBatteryReceiverRegistered = false
        }
    }
}
