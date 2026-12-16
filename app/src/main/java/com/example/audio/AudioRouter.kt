package com.example.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.network.AudioOutputMode
import com.example.network.AudioRouteState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Dual-path Bluetooth TWS / Wired Headset / Speaker audio router.
 *
 * - Android 12+ (API 31+): Uses AudioManager.availableCommunicationDevices & setCommunicationDevice().
 * - Android 8-11 (API 26-30): Uses AudioManager.startBluetoothSco() & isBluetoothScoOn.
 */
class AudioRouter(private val context: Context) {

    companion object {
        private const val TAG = "BoncengAudioRouter"
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _routeState = MutableStateFlow(AudioRouteState())
    val routeState: StateFlow<AudioRouteState> = _routeState.asStateFlow()

    @Volatile
    private var isSessionActive = false

    private var desiredMode: AudioOutputMode = AudioOutputMode.AUTO_BLUETOOTH
    private var audioFocusRequest: AudioFocusRequest? = null
    private var isReceiverRegistered = false
    private var isDeviceCallbackRegistered = false
    private var isCommListenerRegistered = false

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            Log.d(TAG, "Audio devices added, refreshing route")
            refreshAndApplyRoute()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            Log.d(TAG, "Audio devices removed, refreshing route")
            refreshAndApplyRoute()
        }
    }

    private val commDeviceChangedListener: Any? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AudioManager.OnCommunicationDeviceChangedListener { device ->
                Log.d(TAG, "Communication device changed -> ${device?.productName} (type=${device?.type})")
                publishCurrentDeviceState()
            }
        } else {
            null
        }

    private val legacyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED -> {
                    val scoState = intent.getIntExtra(
                        AudioManager.EXTRA_SCO_AUDIO_STATE,
                        AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                    )
                    Log.d(TAG, "Legacy SCO state updated: $scoState")
                    publishCurrentDeviceState(
                        scoConnectedOverride = (scoState == AudioManager.SCO_AUDIO_STATE_CONNECTED)
                    )
                }

                Intent.ACTION_HEADSET_PLUG -> {
                    Log.d(TAG, "Wired headset plug state changed")
                    refreshAndApplyRoute()
                }
            }
        }
    }

    init {
        publishCurrentDeviceState()
    }

    fun startMonitoring() {
        if (!isDeviceCallbackRegistered) {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            isDeviceCallbackRegistered = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerApi31CommunicationListener()
        } else if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                addAction(Intent.ACTION_HEADSET_PLUG)
            }
            ContextCompat.registerReceiver(
                context,
                legacyAudioReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isReceiverRegistered = true
        }
        publishCurrentDeviceState()
    }

    fun stopMonitoring() {
        if (isDeviceCallbackRegistered) {
            runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
            isDeviceCallbackRegistered = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            unregisterApi31CommunicationListener()
        }
        if (isReceiverRegistered) {
            runCatching { context.unregisterReceiver(legacyAudioReceiver) }
            isReceiverRegistered = false
        }
    }

    fun activateCommunicationSession() {
        isSessionActive = true
        startMonitoring()
        requestCommunicationAudioFocus()
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applyRoute(desiredMode)
    }

    fun deactivateCommunicationSession() {
        isSessionActive = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
                audioManager.isSpeakerphoneOn = false
            }
        }
        audioManager.mode = AudioManager.MODE_NORMAL
        abandonCommunicationAudioFocus()
        publishCurrentDeviceState(scoConnectedOverride = false)
    }

    fun selectOutputMode(mode: AudioOutputMode) {
        desiredMode = mode
        _routeState.update { it.copy(selectedMode = mode) }
        if (isSessionActive) {
            applyRoute(mode)
        } else {
            publishCurrentDeviceState()
        }
    }

    fun refreshAndApplyRoute() {
        if (isSessionActive) {
            applyRoute(desiredMode)
        } else {
            publishCurrentDeviceState()
        }
    }

    private fun applyRoute(mode: AudioOutputMode) {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            applyRouteApi31Plus(mode)
        } else {
            applyRouteLegacy(mode)
        }
        publishCurrentDeviceState()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun applyRouteApi31Plus(mode: AudioOutputMode) {
        val available = audioManager.availableCommunicationDevices
        val bluetoothDevice = findPreferredBluetoothDevice(available)
        val wiredDevice = findPreferredWiredDevice(available)
        val speakerDevice = available.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val earpieceDevice = available.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }

        val targetDevice = when (mode) {
            AudioOutputMode.AUTO_BLUETOOTH -> bluetoothDevice ?: wiredDevice ?: speakerDevice ?: earpieceDevice
            AudioOutputMode.WIRED_HEADSET -> wiredDevice ?: earpieceDevice ?: speakerDevice
            AudioOutputMode.PHONE_SPEAKER -> speakerDevice ?: earpieceDevice
        }

        if (targetDevice != null) {
            val result = runCatching { audioManager.setCommunicationDevice(targetDevice) }.getOrDefault(false)
            Log.d(
                TAG,
                "API31+ setCommunicationDevice(${targetDevice.productName}, type=${targetDevice.type}) -> $result"
            )
        } else {
            runCatching { audioManager.clearCommunicationDevice() }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyRouteLegacy(mode: AudioOutputMode) {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val hasBluetooth = findPreferredBluetoothDevice(outputs) != null
        val hasWired = findPreferredWiredDevice(outputs) != null

        when (mode) {
            AudioOutputMode.AUTO_BLUETOOTH -> {
                if (hasBluetooth) {
                    audioManager.isSpeakerphoneOn = false
                    if (!audioManager.isBluetoothScoOn) {
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                } else if (hasWired) {
                    stopLegacySco()
                    audioManager.isSpeakerphoneOn = false
                } else {
                    stopLegacySco()
                    audioManager.isSpeakerphoneOn = true
                }
            }

            AudioOutputMode.WIRED_HEADSET -> {
                stopLegacySco()
                audioManager.isSpeakerphoneOn = false
            }

            AudioOutputMode.PHONE_SPEAKER -> {
                stopLegacySco()
                audioManager.isSpeakerphoneOn = true
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopLegacySco() {
        runCatching {
            if (audioManager.isBluetoothScoOn) {
                audioManager.isBluetoothScoOn = false
            }
            audioManager.stopBluetoothSco()
        }
    }

    private fun publishCurrentDeviceState(scoConnectedOverride: Boolean? = null) {
        val allOutputs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.availableCommunicationDevices
        } else {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }

        val bluetoothDevice = findPreferredBluetoothDevice(allOutputs)
        val wiredDevice = findPreferredWiredDevice(allOutputs)

        val (activeType, activeName, isScoActive) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val commDevice = audioManager.communicationDevice
            when {
                commDevice != null && isBluetoothCommunicationType(commDevice.type) -> {
                    Triple(
                        AudioOutputMode.AUTO_BLUETOOTH,
                        formatDeviceLabel(commDevice, "Bluetooth TWS"),
                        true
                    )
                }

                commDevice != null && isWiredType(commDevice.type) -> {
                    Triple(
                        AudioOutputMode.WIRED_HEADSET,
                        formatDeviceLabel(commDevice, "Headset Kabel"),
                        false
                    )
                }

                commDevice != null && commDevice.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                    Triple(AudioOutputMode.PHONE_SPEAKER, "Speaker HP", false)
                }

                commDevice != null && commDevice.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> {
                    Triple(AudioOutputMode.PHONE_SPEAKER, "Earpiece HP", false)
                }

                else -> fallbackLabelWhenIdle(bluetoothDevice, wiredDevice)
            }
        } else {
            @Suppress("DEPRECATION")
            val scoOn = scoConnectedOverride ?: audioManager.isBluetoothScoOn
            @Suppress("DEPRECATION")
            val speakerOn = audioManager.isSpeakerphoneOn
            when {
                scoOn && bluetoothDevice != null -> Triple(
                    AudioOutputMode.AUTO_BLUETOOTH,
                    formatDeviceLabel(bluetoothDevice, "Bluetooth TWS"),
                    true
                )

                !speakerOn && wiredDevice != null -> Triple(
                    AudioOutputMode.WIRED_HEADSET,
                    formatDeviceLabel(wiredDevice, "Headset Kabel"),
                    false
                )

                speakerOn -> Triple(AudioOutputMode.PHONE_SPEAKER, "Speaker HP", false)
                else -> fallbackLabelWhenIdle(bluetoothDevice, wiredDevice)
            }
        }

        _routeState.value = AudioRouteState(
            selectedMode = desiredMode,
            activeRouteType = activeType,
            activeDeviceName = activeName,
            isBluetoothAvailable = bluetoothDevice != null,
            isWiredHeadsetAvailable = wiredDevice != null,
            isScoActive = isScoActive
        )
    }

    private fun fallbackLabelWhenIdle(
        bluetoothDevice: AudioDeviceInfo?,
        wiredDevice: AudioDeviceInfo?
    ): Triple<AudioOutputMode, String, Boolean> {
        return when (desiredMode) {
            AudioOutputMode.AUTO_BLUETOOTH -> when {
                bluetoothDevice != null -> Triple(
                    AudioOutputMode.AUTO_BLUETOOTH,
                    formatDeviceLabel(bluetoothDevice, "Bluetooth TWS"),
                    false
                )

                wiredDevice != null -> Triple(
                    AudioOutputMode.WIRED_HEADSET,
                    formatDeviceLabel(wiredDevice, "Headset Kabel"),
                    false
                )

                else -> Triple(AudioOutputMode.PHONE_SPEAKER, "Speaker HP", false)
            }

            AudioOutputMode.WIRED_HEADSET -> if (wiredDevice != null) {
                Triple(
                    AudioOutputMode.WIRED_HEADSET,
                    formatDeviceLabel(wiredDevice, "Headset Kabel"),
                    false
                )
            } else {
                Triple(AudioOutputMode.PHONE_SPEAKER, "Speaker HP (Kabel Tidak Terpasang)", false)
            }

            AudioOutputMode.PHONE_SPEAKER -> Triple(AudioOutputMode.PHONE_SPEAKER, "Speaker HP", false)
        }
    }

    private fun findPreferredBluetoothDevice(devices: List<AudioDeviceInfo>): AudioDeviceInfo? {
        return devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_HEARING_AID
                }
            } else {
                null
            }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
    }

    private fun findPreferredWiredDevice(devices: List<AudioDeviceInfo>): AudioDeviceInfo? {
        return devices.firstOrNull { isWiredType(it.type) }
    }

    private fun isBluetoothCommunicationType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
            return true
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_HEARING_AID)
    }

    private fun isWiredType(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun formatDeviceLabel(device: AudioDeviceInfo, fallbackPrefix: String): String {
        val rawName = device.productName?.toString()?.trim().orEmpty()
        return if (rawName.isNotEmpty() && !rawName.equals(Build.MODEL, ignoreCase = true)) {
            rawName
        } else {
            fallbackPrefix
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerApi31CommunicationListener() {
        val listener = commDeviceChangedListener as? AudioManager.OnCommunicationDeviceChangedListener
            ?: return
        if (!isCommListenerRegistered) {
            runCatching {
                audioManager.addOnCommunicationDeviceChangedListener(
                    ContextCompat.getMainExecutor(context),
                    listener
                )
                isCommListenerRegistered = true
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun unregisterApi31CommunicationListener() {
        val listener = commDeviceChangedListener as? AudioManager.OnCommunicationDeviceChangedListener
            ?: return
        if (isCommListenerRegistered) {
            runCatching { audioManager.removeOnCommunicationDeviceChangedListener(listener) }
            isCommListenerRegistered = false
        }
    }

    private fun requestCommunicationAudioFocus() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                Log.d(TAG, "Audio focus changed: $change")
            }
            .build()

        audioFocusRequest = focusReq
        audioManager.requestAudioFocus(focusReq)
    }

    private fun abandonCommunicationAudioFocus() {
        audioFocusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        audioFocusRequest = null
    }
}
