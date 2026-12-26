package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure-Kotlin audio feedback manager for touring helmet/TWS headsets:
 * - Synthesizes crisp 16-bit PCM sine tones for Roger Beep (1000 Hz start, 700 Hz end)
 *   and SOS emergency warning beep routed via USAGE_VOICE_COMMUNICATION.
 * - Manages Indonesian TextToSpeech (Locale("id", "ID")) routed to voice communication stream
 *   with graceful fallback when the Indonesian voice pack is missing.
 */
class VoiceFeedbackEngine(context: Context) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "BoncengVoiceFeedback"
        private const val SAMPLE_RATE = 16_000
        private const val ROGER_START_HZ = 1000.0
        private const val ROGER_END_HZ = 700.0
        private const val ROGER_DURATION_MS = 70
        private const val SOS_TONE_HIGH_HZ = 1180.0
        private const val SOS_TONE_LOW_HZ = 880.0
    }

    private val appContext = context.applicationContext
    private val toneScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val voiceAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val startBeepPcm: ShortArray = synthesizeTone(
        frequencyHz = ROGER_START_HZ,
        durationMs = ROGER_DURATION_MS,
        amplitude = 0.28
    )
    private val endBeepPcm: ShortArray = synthesizeTone(
        frequencyHz = ROGER_END_HZ,
        durationMs = ROGER_DURATION_MS,
        amplitude = 0.24
    )
    private val sosAlertPcm: ShortArray = synthesizeSosPattern()

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var isTtsReady = false
    @Volatile
    private var isReleased = false

    init {
        runCatching {
            tts = TextToSpeech(appContext, this)
        }.onFailure { err ->
            Log.w(TAG, "TTS initialization failed: ${err.message}")
        }
    }

    override fun onInit(status: Int) {
        if (isReleased) return
        val instance = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "TTS engine init status=$status")
            isTtsReady = false
            return
        }

        runCatching {
            instance.setAudioAttributes(voiceAudioAttributes)
            val idLocale = Locale("id", "ID")
            val result = instance.setLanguage(idLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w(TAG, "Indonesian TTS voice pack missing/unsupported (code=$result); falling back to default")
                val fallbackResult = instance.setLanguage(Locale.getDefault())
                isTtsReady = fallbackResult != TextToSpeech.LANG_MISSING_DATA &&
                    fallbackResult != TextToSpeech.LANG_NOT_SUPPORTED
            } else {
                isTtsReady = true
            }
            instance.setSpeechRate(1.02f)
        }.onFailure { err ->
            Log.w(TAG, "TTS configuration failed: ${err.message}")
            isTtsReady = false
        }
    }

    fun playRogerBeep(started: Boolean) {
        if (isReleased) return
        val pcm = if (started) startBeepPcm else endBeepPcm
        toneScope.launch {
            playPcmOneShot(pcm)
        }
    }

    private val duckingController = AudioDuckingController.getInstance(appContext)

    fun playSosWarningBeep() {
        if (isReleased) return
        duckingController.pulseAlertDuck(2_200L)
        toneScope.launch {
            playPcmOneShot(sosAlertPcm)
        }
    }

    fun speakAnnouncement(text: String, flushQueue: Boolean = true) {
        if (isReleased || text.isBlank()) return
        val engine = tts ?: return
        if (!isTtsReady) {
            Log.i(TAG, "TTS not ready; skipping voice announcement: $text")
            return
        }
        runCatching {
            val estimatedDurationMs = (text.length * 75L).coerceIn(2_400L, 6_500L)
            duckingController.pulseAlertDuck(estimatedDurationMs)
            val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(text, queueMode, null, "bonceng_${System.currentTimeMillis()}")
        }.onFailure { err ->
            Log.w(TAG, "TTS speak failed: ${err.message}")
        }
    }

    fun release() {
        isReleased = true
        isTtsReady = false
        toneScope.cancel()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    private fun playPcmOneShot(samples: ShortArray) {
        var track: AudioTrack? = null
        try {
            val byteLength = samples.size * 2
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = maxOf(minBuf, byteLength)
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()

            track = AudioTrack.Builder()
                .setAudioAttributes(voiceAudioAttributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) return
            track.write(samples, 0, samples.size)
            track.play()

            val sleepMs = ((samples.size * 1000L) / SAMPLE_RATE) + 40L
            Thread.sleep(sleepMs)
        } catch (t: Throwable) {
            Log.w(TAG, "Tone playback error: ${t.message}")
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
        }
    }

    private fun synthesizeTone(
        frequencyHz: Double,
        durationMs: Int,
        amplitude: Double
    ): ShortArray {
        val totalSamples = (SAMPLE_RATE * durationMs) / 1000
        val fadeSamples = min(totalSamples / 5, (SAMPLE_RATE * 10) / 1000).coerceAtLeast(1)
        val out = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples.toDouble()
                i >= totalSamples - fadeSamples -> (totalSamples - 1 - i).toDouble() / fadeSamples.toDouble()
                else -> 1.0
            }
            val sample = sin(2.0 * PI * frequencyHz * i / SAMPLE_RATE) * amplitude * env
            out[i] = (sample * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private fun synthesizeSosPattern(): ShortArray {
        val hi = synthesizeTone(SOS_TONE_HIGH_HZ, 110, 0.36)
        val gap = ShortArray((SAMPLE_RATE * 60) / 1000)
        val lo = synthesizeTone(SOS_TONE_LOW_HZ, 110, 0.36)
        val total = hi.size + gap.size + lo.size + gap.size + hi.size
        val out = ShortArray(total)
        var offset = 0
        System.arraycopy(hi, 0, out, offset, hi.size); offset += hi.size
        System.arraycopy(gap, 0, out, offset, gap.size); offset += gap.size
        System.arraycopy(lo, 0, out, offset, lo.size); offset += lo.size
        System.arraycopy(gap, 0, out, offset, gap.size); offset += gap.size
        System.arraycopy(hi, 0, out, offset, hi.size)
        return out
    }
}
