package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.EnumSet

enum class DuckingSource {
    INCOMING_AUDIO,
    LOCAL_TX,
    LOOPBACK,
    TTS_ALERT
}

/**
 * Coordinates transient Audio Auto-Ducking (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) across
 * incoming intercom packets, local VOX/PTT speech, Loopback tests, and TTS Quick Signals/SOS.
 *
 * Uses a 900 ms debounce release so Spotify / YouTube Music / Google Maps smoothly lowers
 * and recovers volume without rapid pumping during natural speech pauses, while leaving
 * Bluetooth SCO / `setCommunicationDevice()` routing completely untouched.
 */
class AudioDuckingController private constructor(context: Context) {

    companion object {
        private const val TAG = "BoncengAudioDucking"
        private const val RELEASE_DEBOUNCE_MS = 900L

        @Volatile
        private var instance: AudioDuckingController? = null

        fun getInstance(context: Context): AudioDuckingController {
            return instance ?: synchronized(this) {
                instance ?: AudioDuckingController(context.applicationContext).also { instance = it }
            }
        }
    }

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val activeSources = EnumSet.noneOf(DuckingSource::class.java)

    @Volatile
    private var enabled = true
    @Volatile
    private var isFocusHeld = false

    private var focusRequest: AudioFocusRequest? = null

    private val legacyFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        Log.d(TAG, "Audio ducking focus changed: $change")
    }

    private val voiceAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val delayedReleaseRunnable = Runnable {
        synchronized(lock) {
            if (activeSources.isEmpty() && isFocusHeld) {
                abandonFocusLocked()
            }
        }
    }

    fun setEnabled(isEnabled: Boolean) {
        synchronized(lock) {
            enabled = isEnabled
            if (!isEnabled) {
                mainHandler.removeCallbacks(delayedReleaseRunnable)
                if (isFocusHeld) {
                    abandonFocusLocked()
                }
            } else if (activeSources.isNotEmpty() && !isFocusHeld) {
                requestFocusLocked()
            }
        }
    }

    fun isEnabled(): Boolean = enabled

    fun setSourceActive(source: DuckingSource, active: Boolean) {
        synchronized(lock) {
            if (active) {
                activeSources.add(source)
                mainHandler.removeCallbacks(delayedReleaseRunnable)
                if (enabled && !isFocusHeld) {
                    requestFocusLocked()
                }
            } else {
                activeSources.remove(source)
                if (activeSources.isEmpty() && isFocusHeld) {
                    mainHandler.removeCallbacks(delayedReleaseRunnable)
                    mainHandler.postDelayed(delayedReleaseRunnable, RELEASE_DEBOUNCE_MS)
                }
            }
        }
    }

    fun pulseAlertDuck(durationMs: Long = 3_200L) {
        setSourceActive(DuckingSource.TTS_ALERT, true)
        mainHandler.postDelayed(
            { setSourceActive(DuckingSource.TTS_ALERT, false) },
            durationMs.coerceAtLeast(600L)
        )
    }

    fun releaseAllImmediately() {
        synchronized(lock) {
            activeSources.clear()
            mainHandler.removeCallbacks(delayedReleaseRunnable)
            if (isFocusHeld) {
                abandonFocusLocked()
            }
        }
    }

    private fun requestFocusLocked() {
        runCatching {
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(voiceAttributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(legacyFocusListener, mainHandler)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    legacyFocusListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
            isFocusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            Log.d(TAG, "Auto-Ducking focus requested -> granted=$isFocusHeld")
        }.onFailure { err ->
            Log.w(TAG, "Auto-Ducking request failed: ${err.message}")
        }
    }

    private fun abandonFocusLocked() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { req ->
                    audioManager.abandonAudioFocusRequest(req)
                }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(legacyFocusListener)
            }
            isFocusHeld = false
            Log.d(TAG, "Auto-Ducking focus released")
        }.onFailure { err ->
            Log.w(TAG, "Auto-Ducking abandon failed: ${err.message}")
        }
    }
}
