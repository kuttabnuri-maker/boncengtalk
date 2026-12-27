package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

enum class LoopbackMode {
    LIVE_ECHO,
    RECORD_4S_PLAYBACK
}

enum class LoopbackPhase {
    IDLE,
    ECHO_ACTIVE,
    RECORDING,
    PLAYING_BACK
}

data class LoopbackState(
    val mode: LoopbackMode = LoopbackMode.RECORD_4S_PLAYBACK,
    val phase: LoopbackPhase = LoopbackPhase.IDLE,
    val micLevel: Float = 0f,
    val isGateOpen: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "Siap diuji",
    val errorMessage: String? = null
) {
    val isRunning: Boolean
        get() = phase != LoopbackPhase.IDLE
}

/**
 * Self-contained single-phone Mic Loopback tester routing through the EXACT BoncengTalk
 * audio pipeline: `AudioRecord` -> live VOX Wind-Filter Gate -> `G711MuLawCodec.encode()`
 * -> `G711MuLawCodec.decode()` -> `AudioTrack` (`USAGE_VOICE_COMMUNICATION`).
 *
 * Supports two feedback-safe modes:
 * - [LoopbackMode.LIVE_ECHO]: ~0.7 s delayed live echo ideal for TWS/wired headsets.
 * - [LoopbackMode.RECORD_4S_PLAYBACK]: records 4 s then replays once (safe on phone speaker).
 */
class MicLoopbackEngine(
    context: Context,
    private val audioRouter: AudioRouter,
    private val voiceFeedback: VoiceFeedbackEngine
) {

    companion object {
        private const val TAG = "BoncengMicLoopback"
        private const val SAMPLE_RATE = AudioStreamEngine.SAMPLE_RATE
        private const val SAMPLES_PER_FRAME = AudioStreamEngine.SAMPLES_PER_FRAME
        private const val FRAME_BYTES_PCM = SAMPLES_PER_FRAME * 2
        private const val LIVE_ECHO_DELAY_FRAMES = 18 // 18 * 40ms = 720ms (~0.7s)
        private const val RECORD_4S_FRAMES = 100 // 100 * 40ms = 4.0s
        private const val VOX_HANGOVER_MS = 300L
    }

    private val duckingController = AudioDuckingController.getInstance(context.applicationContext)
    private val isRunningFlag = AtomicBoolean(false)
    private var workerThread: Thread? = null

    @Volatile
    private var voxThreshold: Float = 0.18f
    @Volatile
    private var rogerBeepEnabled: Boolean = true

    private val _state = MutableStateFlow(LoopbackState())
    val state: StateFlow<LoopbackState> = _state.asStateFlow()

    fun setVoxThreshold(threshold: Float) {
        voxThreshold = threshold.coerceIn(0f, 1f)
    }

    fun setRogerBeepEnabled(enabled: Boolean) {
        rogerBeepEnabled = enabled
    }

    fun selectMode(mode: LoopbackMode) {
        if (isRunningFlag.get()) {
            stop()
        }
        _state.update { it.copy(mode = mode, errorMessage = null, statusText = "Siap diuji") }
    }

    fun start(mode: LoopbackMode = _state.value.mode) {
        if (isRunningFlag.get()) return
        isRunningFlag.set(true)
        _state.value = LoopbackState(
            mode = mode,
            phase = if (mode == LoopbackMode.LIVE_ECHO) LoopbackPhase.ECHO_ACTIVE else LoopbackPhase.RECORDING,
            statusText = if (mode == LoopbackMode.LIVE_ECHO) {
                "Gema langsung aktif (~0,7 detik delay)…"
            } else {
                "Merekam 4 detik melalui codec G.711…"
            }
        )

        if (rogerBeepEnabled) {
            voiceFeedback.playRogerBeep(started = true)
        }
        duckingController.setSourceActive(DuckingSource.LOOPBACK, true)
        audioRouter.activateCommunicationSession()

        workerThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                when (mode) {
                    LoopbackMode.LIVE_ECHO -> runLiveEchoLoop()
                    LoopbackMode.RECORD_4S_PLAYBACK -> runRecord4sAndReplay()
                }
            } catch (t: Throwable) {
                if (isRunningFlag.get()) {
                    Log.w(TAG, "Loopback failed: ${t.message}")
                    _state.update {
                        it.copy(
                            phase = LoopbackPhase.IDLE,
                            micLevel = 0f,
                            isGateOpen = false,
                            progress = 0f,
                            errorMessage = "Tes mic gagal: ${t.localizedMessage ?: "Pastikan izin mikrofon aktif."}",
                            statusText = "Gagal menjalankan tes"
                        )
                    }
                }
            } finally {
                val wasRunning = isRunningFlag.getAndSet(false)
                duckingController.setSourceActive(DuckingSource.LOOPBACK, false)
                audioRouter.deactivateCommunicationSession()
                if (wasRunning && rogerBeepEnabled) {
                    voiceFeedback.playRogerBeep(started = false)
                }
                _state.update { current ->
                    current.copy(
                        phase = LoopbackPhase.IDLE,
                        micLevel = 0f,
                        isGateOpen = false,
                        progress = 0f,
                        statusText = current.errorMessage ?: "Tes selesai"
                    )
                }
            }
        }, "BoncengTalk-MicLoopback").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        val wasRunning = isRunningFlag.getAndSet(false)
        workerThread?.interrupt()
        runCatching { workerThread?.join(350) }
        workerThread = null
        if (wasRunning) {
            duckingController.setSourceActive(DuckingSource.LOOPBACK, false)
            audioRouter.deactivateCommunicationSession()
            if (rogerBeepEnabled) {
                voiceFeedback.playRogerBeep(started = false)
            }
        }
        _state.update {
            it.copy(
                phase = LoopbackPhase.IDLE,
                micLevel = 0f,
                isGateOpen = false,
                progress = 0f,
                statusText = "Tes dihentikan"
            )
        }
    }

    fun release() {
        stop()
    }

    @SuppressLint("MissingPermission")
    private fun runLiveEchoLoop() {
        val (audioRecord, recordRate) = createAudioRecordWithFallback()
        val (audioTrack, trackRate) = createAudioTrackWithFallback()
        val recIs16k = recordRate == AudioStreamEngine.FALLBACK_SAMPLE_RATE
        val trkIs16k = trackRate == AudioStreamEngine.FALLBACK_SAMPLE_RATE

        val delayQueue = ArrayBlockingQueue<ShortArray>(LIVE_ECHO_DELAY_FRAMES + 4)
        val rawCapture16k = ShortArray(SAMPLES_PER_FRAME * 2)
        val pcm8kFrame = ShortArray(SAMPLES_PER_FRAME)
        val muLawFrame = ByteArray(SAMPLES_PER_FRAME)
        val upsample16k = ShortArray(SAMPLES_PER_FRAME * 2)
        val silenceFrame = ShortArray(SAMPLES_PER_FRAME)
        var lastVoiceMs = 0L
        var smoothed = 0f
        var prevUpsample: Short = 0

        try {
            audioRecord.startRecording()
            audioTrack.play()

            // Pre-fill silence so echo delay is ~0.7s
            repeat(LIVE_ECHO_DELAY_FRAMES) {
                delayQueue.offer(silenceFrame)
            }

            while (isRunningFlag.get() && !Thread.currentThread().isInterrupted) {
                val read8k = if (recIs16k) {
                    val r = readExactFrame(audioRecord, rawCapture16k)
                    if (r <= 0) continue
                    PcmResampler.downsample2to1(rawCapture16k, r, pcm8kFrame)
                } else {
                    val r = readExactFrame(audioRecord, pcm8kFrame)
                    if (r <= 0) continue
                    r
                }

                val level = computeNormalizedRms(pcm8kFrame, read8k)
                smoothed = if (level > smoothed) smoothed * 0.35f + level * 0.65f else smoothed * 0.72f + level * 0.28f

                val now = System.currentTimeMillis()
                val threshold = voxThreshold
                val gateOpen = if (threshold <= 0.01f || level >= threshold) {
                    lastVoiceMs = now
                    true
                } else {
                    (now - lastVoiceMs) <= VOX_HANGOVER_MS
                }

                _state.update {
                    it.copy(
                        micLevel = smoothed,
                        isGateOpen = gateOpen,
                        statusText = if (gateOpen) "Gate Terbuka • Gema G.711 aktif" else "Gate Tertutup (Filter Angin)"
                    )
                }

                val encodedFrame = ShortArray(SAMPLES_PER_FRAME)
                if (gateOpen) {
                    val encodedLen = G711MuLawCodec.encode(pcm8kFrame, read8k, muLawFrame)
                    G711MuLawCodec.decode(muLawFrame, 0, encodedLen, encodedFrame)
                }
                if (delayQueue.remainingCapacity() == 0) {
                    delayQueue.poll()
                }
                delayQueue.offer(encodedFrame)

                val playbackFrame = delayQueue.poll() ?: silenceFrame
                if (trkIs16k) {
                    prevUpsample = PcmResampler.upsample1to2(
                        in8k = playbackFrame,
                        inCount = playbackFrame.size,
                        out16k = upsample16k,
                        prevSample = prevUpsample
                    )
                    audioTrack.write(upsample16k, 0, playbackFrame.size * 2, AudioTrack.WRITE_BLOCKING)
                } else {
                    audioTrack.write(playbackFrame, 0, playbackFrame.size, AudioTrack.WRITE_BLOCKING)
                }
            }
        } finally {
            runCatching { audioRecord.stop() }
            runCatching { audioRecord.release() }
            runCatching { audioTrack.pause() }
            runCatching { audioTrack.flush() }
            runCatching { audioTrack.stop() }
            runCatching { audioTrack.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun runRecord4sAndReplay() {
        val (audioRecord, recordRate) = createAudioRecordWithFallback()
        val recIs16k = recordRate == AudioStreamEngine.FALLBACK_SAMPLE_RATE
        val recordedMuLawFrames = ArrayList<ByteArray>(RECORD_4S_FRAMES)
        val rawCapture16k = ShortArray(SAMPLES_PER_FRAME * 2)
        val pcm8kFrame = ShortArray(SAMPLES_PER_FRAME)
        val muLawScratch = ByteArray(SAMPLES_PER_FRAME)
        val silenceMuLaw = ByteArray(SAMPLES_PER_FRAME) { 0xFF.toByte() } // mu-Law zero
        var lastVoiceMs = 0L
        var smoothed = 0f

        try {
            audioRecord.startRecording()
            for (frameIdx in 0 until RECORD_4S_FRAMES) {
                if (!isRunningFlag.get() || Thread.currentThread().isInterrupted) return
                val read8k = if (recIs16k) {
                    val r = readExactFrame(audioRecord, rawCapture16k)
                    if (r <= 0) continue
                    PcmResampler.downsample2to1(rawCapture16k, r, pcm8kFrame)
                } else {
                    val r = readExactFrame(audioRecord, pcm8kFrame)
                    if (r <= 0) continue
                    r
                }

                val level = computeNormalizedRms(pcm8kFrame, read8k)
                smoothed = if (level > smoothed) smoothed * 0.35f + level * 0.65f else smoothed * 0.72f + level * 0.28f

                val now = System.currentTimeMillis()
                val threshold = voxThreshold
                val gateOpen = if (threshold <= 0.01f || level >= threshold) {
                    lastVoiceMs = now
                    true
                } else {
                    (now - lastVoiceMs) <= VOX_HANGOVER_MS
                }

                if (gateOpen) {
                    val len = G711MuLawCodec.encode(pcm8kFrame, read8k, muLawScratch)
                    recordedMuLawFrames.add(muLawScratch.copyOf(len))
                } else {
                    recordedMuLawFrames.add(silenceMuLaw)
                }

                val progress = (frameIdx + 1).toFloat() / RECORD_4S_FRAMES.toFloat()
                val secLeft = (((RECORD_4S_FRAMES - frameIdx) * 40L) / 1000f).coerceAtLeast(0f)
                _state.update {
                    it.copy(
                        phase = LoopbackPhase.RECORDING,
                        micLevel = smoothed,
                        isGateOpen = gateOpen,
                        progress = progress,
                        statusText = String.format("Merekam… %.1f detik tersisa", secLeft)
                    )
                }
            }
        } finally {
            runCatching { audioRecord.stop() }
            runCatching { audioRecord.release() }
        }

        if (!isRunningFlag.get() || recordedMuLawFrames.isEmpty()) return

        val (audioTrack, trackRate) = createAudioTrackWithFallback()
        val trkIs16k = trackRate == AudioStreamEngine.FALLBACK_SAMPLE_RATE
        val decoded8k = ShortArray(SAMPLES_PER_FRAME)
        val upsample16k = ShortArray(SAMPLES_PER_FRAME * 2)
        var prevUpsample: Short = 0
        try {
            audioTrack.play()
            recordedMuLawFrames.forEachIndexed { idx, muBytes ->
                if (!isRunningFlag.get() || Thread.currentThread().isInterrupted) return
                val count = minOf(muBytes.size, decoded8k.size)
                G711MuLawCodec.decode(muBytes, 0, count, decoded8k)
                if (trkIs16k) {
                    prevUpsample = PcmResampler.upsample1to2(decoded8k, count, upsample16k, prevUpsample)
                    audioTrack.write(upsample16k, 0, count * 2, AudioTrack.WRITE_BLOCKING)
                } else {
                    audioTrack.write(decoded8k, 0, count, AudioTrack.WRITE_BLOCKING)
                }
                val progress = (idx + 1).toFloat() / recordedMuLawFrames.size.toFloat()
                _state.update {
                    it.copy(
                        phase = LoopbackPhase.PLAYING_BACK,
                        micLevel = 0f,
                        isGateOpen = false,
                        progress = progress,
                        statusText = "Memutar ulang hasil rekaman G.711…"
                    )
                }
            }
        } finally {
            runCatching { audioTrack.pause() }
            runCatching { audioTrack.flush() }
            runCatching { audioTrack.stop() }
            runCatching { audioTrack.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecordWithFallback(): Pair<AudioRecord, Int> {
        val candidates = intArrayOf(SAMPLE_RATE, AudioStreamEngine.FALLBACK_SAMPLE_RATE)
        for (rate in candidates) {
            val minBuf = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) continue
            val frameBytes = (if (rate == SAMPLE_RATE) SAMPLES_PER_FRAME else SAMPLES_PER_FRAME * 2) * 2
            val bufferSize = maxOf(minBuf, frameBytes * 4)
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                return record to rate
            }
            runCatching { record.release() }
        }
        throw IllegalStateException("AudioRecord gagal diinisialisasi")
    }

    private fun createAudioTrackWithFallback(): Pair<AudioTrack, Int> {
        val candidates = intArrayOf(SAMPLE_RATE, AudioStreamEngine.FALLBACK_SAMPLE_RATE)
        for (rate in candidates) {
            val minBuf = AudioTrack.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) continue
            val frameBytes = (if (rate == SAMPLE_RATE) SAMPLES_PER_FRAME else SAMPLES_PER_FRAME * 2) * 2
            val bufferSize = maxOf(minBuf, frameBytes * 4)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()

            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                return track to rate
            }
            runCatching { track.release() }
        }
        throw IllegalStateException("AudioTrack gagal diinisialisasi")
    }

    private fun readExactFrame(record: AudioRecord, target: ShortArray): Int {
        var offset = 0
        while (offset < target.size && isRunningFlag.get()) {
            val read = record.read(target, offset, target.size - offset)
            if (read <= 0) {
                return if (offset > 0) offset else read
            }
            offset += read
        }
        return offset
    }

    private fun computeNormalizedRms(samples: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / count) / 32768.0
        return (sqrt(rms) * 1.45).toFloat().coerceIn(0f, 1f)
    }
}
