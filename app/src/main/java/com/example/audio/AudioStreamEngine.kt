package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.example.network.AudioDiagnostics
import com.example.network.DspStatus
import com.example.network.IntercomPacketProtocol
import com.example.network.SignalQuality
import com.example.network.TalkMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/**
 * Real-time low-latency full-duplex audio engine for BoncengTalk multi-rider intercom.
 *
 * Key upgrades:
 * - Primary 8,000 Hz Mono 16-bit PCM with automatic 16,000 Hz fallback + 2:1 resampling
 *   (average downsample / linear-interpolation upsample) so pitch never shifts.
 * - Optimal 40 ms frames (320 bytes G.711 mu-Law, ~25 pkt/s) and adaptive 60 ms batching
 *   (480 bytes) when Nearby Connections reports LOW bandwidth.
 * - Exact 3-byte packet header `[0x01, seqHi, seqLo]` using a 16-bit wrapping sequence number.
 * - Strict anti-buffer-bloat receiver jitter buffer: capacity = 4 frames (~160 ms),
 *   DROP_OLDEST overflow, plus local `SystemClock.elapsedRealtime()` age cap (> 200 ms dropped).
 * - Smooth idle reset after > 250 ms without incoming packets (short fade-out, queue clear,
 *   `AudioTrack.flush()`), and short fade-out concealment when `seq` jumps forward.
 * - Reusable pre-allocated buffers on both `THREAD_PRIORITY_URGENT_AUDIO` threads to minimize GC.
 */
class AudioStreamEngine {

    companion object {
        private const val TAG = "BoncengAudioEngine"
        const val SAMPLE_RATE = 8_000
        const val FALLBACK_SAMPLE_RATE = 16_000
        const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
        const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT

        // Optimal 40 ms frame @ 8 kHz = 320 samples (320 bytes mu-Law, 640 bytes PCM16)
        const val FRAME_DURATION_NORMAL_MS = 40
        const val FRAME_DURATION_LOW_BW_MS = 60
        const val SAMPLES_PER_FRAME = 320
        const val SAMPLES_PER_FRAME_LOW_BW = 480
        private const val MAX_SAMPLES_8K = SAMPLES_PER_FRAME_LOW_BW
        private const val MAX_SAMPLES_16K = MAX_SAMPLES_8K * 2

        // Anti-buffer-bloat caps
        const val MAX_QUEUED_FRAMES_PER_SENDER = 4
        const val MAX_PACKET_AGE_MS = 200L
        const val IDLE_RESET_MS = 250L
        private const val FADE_CONCEAL_SAMPLES_8K = 64 // 8 ms smooth fade-out to zero

        // Hangover times
        private const val VOX_HANGOVER_MS = 320L
        private const val REMOTE_SPEAKING_HOLD_MS = 360L
        private const val DIAGNOSTICS_PUBLISH_INTERVAL_MS = 250L
    }

    private data class QueuedAudioPacket(
        val seq: Int,
        val bytes: ByteArray,
        val enqueuedElapsedMs: Long
    )

    private class SenderJitterBuffer(private val capacity: Int) {
        private val deque = ArrayDeque<QueuedAudioPacket>(capacity)

        @Synchronized
        fun offerDropOldest(packet: QueuedAudioPacket): Boolean {
            var droppedOld = false
            while (deque.size >= capacity) {
                deque.pollFirst()
                droppedOld = true
            }
            deque.addLast(packet)
            return droppedOld
        }

        @Synchronized
        fun pollFirst(): QueuedAudioPacket? = deque.pollFirst()

        @Synchronized
        fun clear(): Int {
            val cleared = deque.size
            deque.clear()
            return cleared
        }

        @Synchronized
        fun size(): Int = deque.size
    }

    private val isCapturing = AtomicBoolean(false)
    private val isPlaying = AtomicBoolean(false)

    private val muted = AtomicBoolean(false)
    private val pttPressed = AtomicBoolean(false)
    private val talkModeRef = AtomicReference(TalkMode.ALWAYS_ON_VOX)
    private val localSenderId = AtomicInteger(0)
    private val frameDurationMs = AtomicInteger(FRAME_DURATION_NORMAL_MS)
    private val txSeqCounter = AtomicInteger(0)

    @Volatile
    private var voxThreshold: Float = 0.18f

    @Volatile
    private var externalTxDrops: Long = 0L

    @Volatile
    private var externalBandwidthQuality: SignalQuality = SignalQuality.NONE

    private var captureThread: Thread? = null
    private var playbackThread: Thread? = null

    private var acousticEchoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var automaticGainControl: AutomaticGainControl? = null

    // Per-sender bounded 4-frame jitter buffer (DROP_OLDEST)
    private val senderBuffers = ConcurrentHashMap<Int, SenderJitterBuffer>()
    private val senderLastVoiceWallMs = ConcurrentHashMap<Int, Long>()
    private val senderLastSeq = ConcurrentHashMap<Int, Int>()
    private val senderLastSample = ConcurrentHashMap<Int, Short>()
    private val rxDroppedCount = AtomicLong(0L)
    private val lastAnyAudioEnqueuedElapsedMs = AtomicLong(0L)
    private val playbackWakeLockObj = Object()
    private val lastDiagPublishElapsedMs = AtomicLong(0L)

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _isTransmitting = MutableStateFlow(false)
    val isTransmitting: StateFlow<Boolean> = _isTransmitting.asStateFlow()

    private val _speakingSenderIds = MutableStateFlow<Set<Int>>(emptySet())
    val speakingSenderIds: StateFlow<Set<Int>> = _speakingSenderIds.asStateFlow()

    private val _dspStatus = MutableStateFlow(DspStatus())
    val dspStatus: StateFlow<DspStatus> = _dspStatus.asStateFlow()

    private val _diagnostics = MutableStateFlow(AudioDiagnostics())
    val diagnostics: StateFlow<AudioDiagnostics> = _diagnostics.asStateFlow()

    fun setLocalSenderId(senderId: Int) {
        localSenderId.set(senderId)
    }

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
        if (isMuted) {
            _isTransmitting.value = false
        }
    }

    fun setTalkMode(mode: TalkMode) {
        talkModeRef.set(mode)
        if (mode != TalkMode.ALWAYS_ON_VOX && !pttPressed.get()) {
            _isTransmitting.value = false
        }
    }

    fun setPttPressed(pressed: Boolean) {
        pttPressed.set(pressed)
    }

    fun setVoxThreshold(threshold: Float) {
        voxThreshold = threshold.coerceIn(0f, 1f)
    }

    /**
     * Switches outbound audio batching between 40 ms (320 bytes) normal and
     * 60 ms (480 bytes) when Nearby Connections reports LOW bandwidth.
     */
    fun setFrameDurationMs(durationMs: Int) {
        val clamped = if (durationMs >= FRAME_DURATION_LOW_BW_MS) {
            FRAME_DURATION_LOW_BW_MS
        } else {
            FRAME_DURATION_NORMAL_MS
        }
        if (frameDurationMs.getAndSet(clamped) != clamped) {
            Log.i(TAG, "Adaptive outbound audio batch size switched to ${clamped}ms")
            publishDiagnostics(force = true)
        }
    }

    fun updateExternalStats(txDrops: Long, bandwidthQuality: SignalQuality) {
        externalTxDrops = txDrops
        externalBandwidthQuality = bandwidthQuality
        publishDiagnostics(force = false)
    }

    fun resetStats() {
        rxDroppedCount.set(0L)
        externalTxDrops = 0L
        externalBandwidthQuality = SignalQuality.NONE
        txSeqCounter.set(0)
        publishDiagnostics(force = true)
    }

    /**
     * Starts low-latency 8,000 Hz (with 16,000 Hz fallback) packetized capture on a
     * dedicated `THREAD_PRIORITY_URGENT_AUDIO` thread.
     *
     * Note: [onAudioPacketReady] MUST be non-blocking (offers into a capacity=2 DROP_OLDEST
     * queue inside NearbyIntercomManager). Never call `sendPayload()` synchronously inside it.
     */
    @SuppressLint("MissingPermission")
    fun startCapture(
        onAudioPacketReady: (packetBytes: ByteArray) -> Unit,
        onTransmissionStateChanged: (started: Boolean) -> Unit = {},
        onCaptureError: (Throwable) -> Unit = {}
    ) {
        if (isCapturing.get()) return
        isCapturing.set(true)
        txSeqCounter.set(0)

        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var audioRecord: AudioRecord? = null
            var wasGateOpen = false
            try {
                val (createdRecord, activeSampleRate) = createAudioRecordWithFallback()
                audioRecord = createdRecord
                val is16kFallback = activeSampleRate == FALLBACK_SAMPLE_RATE

                attachHardwareDsp(audioRecord.audioSessionId)
                audioRecord.startRecording()

                // Reusable scratch buffers to avoid per-frame GC pauses
                val rawCapture16k = ShortArray(MAX_SAMPLES_16K)
                val pcm8kFrame = ShortArray(MAX_SAMPLES_8K)
                val muLawScratch = ByteArray(MAX_SAMPLES_8K)

                var lastVoiceDetectedElapsedMs = 0L
                var smoothedLevel = 0f

                while (isCapturing.get() && !Thread.currentThread().isInterrupted) {
                    val target8kSamples = if (frameDurationMs.get() >= FRAME_DURATION_LOW_BW_MS) {
                        SAMPLES_PER_FRAME_LOW_BW
                    } else {
                        SAMPLES_PER_FRAME
                    }

                    val samples8k = if (is16kFallback) {
                        val read16k = readExactSamples(audioRecord, rawCapture16k, target8kSamples * 2)
                        if (read16k <= 0) continue
                        PcmResampler.downsample2to1(rawCapture16k, read16k, pcm8kFrame)
                    } else {
                        val read8k = readExactSamples(audioRecord, pcm8kFrame, target8kSamples)
                        if (read8k <= 0) continue
                        read8k
                    }
                    if (samples8k <= 0) continue

                    val normalizedLevel = computeNormalizedRms(pcm8kFrame, samples8k)
                    smoothedLevel = if (normalizedLevel > smoothedLevel) {
                        smoothedLevel * 0.35f + normalizedLevel * 0.65f
                    } else {
                        smoothedLevel * 0.72f + normalizedLevel * 0.28f
                    }
                    _micLevel.value = smoothedLevel

                    val nowElapsed = SystemClock.elapsedRealtime()
                    val isMutedNow = muted.get()
                    val mode = talkModeRef.get()

                    val shouldTransmit = when {
                        isMutedNow -> false
                        mode == TalkMode.PUSH_TO_TALK || mode == TalkMode.PTT_TOGGLE -> pttPressed.get()
                        else -> {
                            val threshold = voxThreshold
                            if (threshold <= 0.01f || normalizedLevel >= threshold) {
                                lastVoiceDetectedElapsedMs = nowElapsed
                                true
                            } else {
                                (nowElapsed - lastVoiceDetectedElapsedMs) <= VOX_HANGOVER_MS
                            }
                        }
                    }

                    _isTransmitting.value = shouldTransmit

                    if (shouldTransmit) {
                        if (!wasGateOpen) {
                            onTransmissionStateChanged(true)
                        }
                        val encodedLen = G711MuLawCodec.encode(pcm8kFrame, samples8k, muLawScratch)
                        val seq = txSeqCounter.getAndIncrement() and 0xFFFF
                        val packet = IntercomPacketProtocol.buildAudioPacket(
                            seq = seq,
                            muLawFrame = muLawScratch,
                            length = encodedLen
                        )
                        onAudioPacketReady(packet)
                        wasGateOpen = true
                    } else if (wasGateOpen) {
                        // One smooth fade-out tail frame, then stop transmitting completely
                        applyFadeOut(pcm8kFrame, samples8k)
                        val encodedLen = G711MuLawCodec.encode(pcm8kFrame, samples8k, muLawScratch)
                        val seq = txSeqCounter.getAndIncrement() and 0xFFFF
                        val packet = IntercomPacketProtocol.buildAudioPacket(
                            seq = seq,
                            muLawFrame = muLawScratch,
                            length = encodedLen
                        )
                        onAudioPacketReady(packet)
                        onTransmissionStateChanged(false)
                        wasGateOpen = false
                    }
                }
            } catch (t: Throwable) {
                if (isCapturing.get()) {
                    Log.w(TAG, "Capture loop stopped: ${t.message}")
                    onCaptureError(t)
                }
            } finally {
                if (wasGateOpen) {
                    onTransmissionStateChanged(false)
                }
                isCapturing.set(false)
                _micLevel.value = 0f
                _isTransmitting.value = false
                releaseHardwareDsp()
                runCatching { audioRecord?.stop() }
                runCatching { audioRecord?.release() }
            }
        }, "BoncengTalk-PacketCapture").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Starts low-latency 8,000 Hz (with 16,000 Hz fallback) AudioTrack playback & mixer loop
     * on a dedicated `THREAD_PRIORITY_URGENT_AUDIO` thread.
     */
    fun startPlayback() {
        if (isPlaying.get()) return
        isPlaying.set(true)

        playbackThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var audioTrack: AudioTrack? = null
            try {
                val (createdTrack, activeSampleRate) = createAudioTrackWithFallback()
                audioTrack = createdTrack
                val is16kFallback = activeSampleRate == FALLBACK_SAMPLE_RATE
                audioTrack.play()

                // Reusable scratch buffers to avoid GC pauses
                val decodeScratch8k = ShortArray(MAX_SAMPLES_8K)
                val mixScratch8k = ShortArray(MAX_SAMPLES_8K)
                val upsampleScratch16k = ShortArray(MAX_SAMPLES_16K)
                val fadeOutScratch8k = ShortArray(FADE_CONCEAL_SAMPLES_8K)
                val fadeOutScratch16k = ShortArray(FADE_CONCEAL_SAMPLES_8K * 2)

                var lastOutputSample8k: Short = 0
                var prevUpsampleSample8k: Short = 0
                var hasPlayedSinceIdleReset = false

                while (isPlaying.get() && !Thread.currentThread().isInterrupted) {
                    var mixedCount = 0
                    var activeStreamsInTick = 0
                    var sawPacketLossGap = false
                    var lastLossSample: Short = lastOutputSample8k
                    val nowElapsed = SystemClock.elapsedRealtime()

                    for ((senderId, buffer) in senderBuffers) {
                        // Drain stale packets (> 200 ms wait time using local elapsedRealtime)
                        var chosen: QueuedAudioPacket? = null
                        while (true) {
                            val candidate = buffer.pollFirst() ?: break
                            val ageMs = nowElapsed - candidate.enqueuedElapsedMs
                            if (ageMs > MAX_PACKET_AGE_MS) {
                                rxDroppedCount.incrementAndGet()
                                continue
                            }
                            val prevSeq = senderLastSeq[senderId]
                            if (prevSeq != null) {
                                val gapResult = PcmResampler.classifySeqDelta(prevSeq, candidate.seq)
                                if (gapResult < 0) {
                                    // Stale duplicate / out-of-order old packet
                                    rxDroppedCount.incrementAndGet()
                                    continue
                                } else if (gapResult > 0) {
                                    sawPacketLossGap = true
                                    lastLossSample = senderLastSample[senderId] ?: lastOutputSample8k
                                }
                            }
                            senderLastSeq[senderId] = candidate.seq
                            chosen = candidate
                            break
                        }

                        if (chosen == null) continue
                        val muLawLen = (chosen.bytes.size - IntercomPacketProtocol.AUDIO_HEADER_SIZE)
                            .coerceIn(0, MAX_SAMPLES_8K)
                        if (muLawLen <= 0) continue

                        val decodedCount = G711MuLawCodec.decode(
                            muLawBytes = chosen.bytes,
                            inOffset = IntercomPacketProtocol.AUDIO_HEADER_SIZE,
                            length = muLawLen,
                            outPcm = decodeScratch8k
                        )
                        if (decodedCount <= 0) continue

                        senderLastSample[senderId] = decodeScratch8k[decodedCount - 1]
                        if (activeStreamsInTick == 0) {
                            System.arraycopy(decodeScratch8k, 0, mixScratch8k, 0, decodedCount)
                            mixedCount = decodedCount
                        } else {
                            val mixLen = maxOf(mixedCount, decodedCount)
                            for (i in 0 until mixLen) {
                                val base = if (i < mixedCount) mixScratch8k[i].toInt() else 0
                                val add = if (i < decodedCount) decodeScratch8k[i].toInt() else 0
                                mixScratch8k[i] = (base + add)
                                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                    .toShort()
                            }
                            mixedCount = mixLen
                        }
                        activeStreamsInTick++
                    }

                    refreshSpeakingSenders()

                    if (activeStreamsInTick == 0 || mixedCount <= 0) {
                        val lastEnqueued = lastAnyAudioEnqueuedElapsedMs.get()
                        val idleForMs = if (lastEnqueued > 0L) nowElapsed - lastEnqueued else 0L

                        if (hasPlayedSinceIdleReset && idleForMs > IDLE_RESET_MS) {
                            // Brief fade-out to zero + clear residual queue + flush AudioTrack
                            writeFadeOutChunk(
                                audioTrack = audioTrack,
                                is16kFallback = is16kFallback,
                                startSample8k = lastOutputSample8k,
                                fade8k = fadeOutScratch8k,
                                fade16k = fadeOutScratch16k
                            )
                            clearAllSenderQueues()
                            senderLastSeq.clear()
                            senderLastSample.clear()
                            lastOutputSample8k = 0
                            prevUpsampleSample8k = 0
                            runCatching { audioTrack.flush() }
                            hasPlayedSinceIdleReset = false
                            publishDiagnostics(force = true)
                        }

                        publishDiagnostics(force = false)
                        synchronized(playbackWakeLockObj) {
                            if (isPlaying.get() && !hasAnyQueuedFrame()) {
                                runCatching { playbackWakeLockObj.wait(40L) }
                            }
                        }
                        continue
                    }

                    // Packet loss concealment: insert brief fade-out to zero before resumed audio
                    if (sawPacketLossGap) {
                        writeFadeOutChunk(
                            audioTrack = audioTrack,
                            is16kFallback = is16kFallback,
                            startSample8k = lastLossSample,
                            fade8k = fadeOutScratch8k,
                            fade16k = fadeOutScratch16k
                        )
                        prevUpsampleSample8k = 0
                    }

                    lastOutputSample8k = mixScratch8k[mixedCount - 1]
                    hasPlayedSinceIdleReset = true

                    if (is16kFallback) {
                        prevUpsampleSample8k = PcmResampler.upsample1to2(
                            in8k = mixScratch8k,
                            inCount = mixedCount,
                            out16k = upsampleScratch16k,
                            prevSample = prevUpsampleSample8k
                        )
                        audioTrack.write(
                            upsampleScratch16k,
                            0,
                            mixedCount * 2,
                            AudioTrack.WRITE_BLOCKING
                        )
                    } else {
                        audioTrack.write(
                            mixScratch8k,
                            0,
                            mixedCount,
                            AudioTrack.WRITE_BLOCKING
                        )
                    }

                    publishDiagnostics(force = false)
                }
            } catch (t: Throwable) {
                if (isPlaying.get()) {
                    Log.w(TAG, "Playback mixer stopped: ${t.message}")
                }
            } finally {
                isPlaying.set(false)
                clearAllSenderQueues()
                senderLastVoiceWallMs.clear()
                senderLastSeq.clear()
                senderLastSample.clear()
                _speakingSenderIds.value = emptySet()
                publishDiagnostics(force = true)
                runCatching { audioTrack?.pause() }
                runCatching { audioTrack?.flush() }
                runCatching { audioTrack?.stop() }
                runCatching { audioTrack?.release() }
            }
        }, "BoncengTalk-MixerPlayback").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Non-blocking enqueue called directly from Nearby Connections `onPayloadReceived()`.
     * Stores raw 0x01 bytes with local `SystemClock.elapsedRealtime()` timestamp inside a
     * bounded 4-frame DROP_OLDEST jitter buffer so delay never builds up.
     */
    fun enqueueRemoteMuLawPacket(senderId: Int, packetBytes: ByteArray) {
        if (!isPlaying.get() || !IntercomPacketProtocol.isAudioPacket(packetBytes)) return
        val muLawLength = packetBytes.size - IntercomPacketProtocol.AUDIO_HEADER_SIZE
        if (muLawLength <= 0) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val seq = IntercomPacketProtocol.readAudioSeq(packetBytes)
        val buffer = senderBuffers.computeIfAbsent(senderId) {
            SenderJitterBuffer(MAX_QUEUED_FRAMES_PER_SENDER)
        }

        val droppedOld = buffer.offerDropOldest(
            QueuedAudioPacket(
                seq = seq,
                bytes = packetBytes,
                enqueuedElapsedMs = nowElapsed
            )
        )
        if (droppedOld) {
            rxDroppedCount.incrementAndGet()
        }

        lastAnyAudioEnqueuedElapsedMs.set(nowElapsed)
        senderLastVoiceWallMs[senderId] = System.currentTimeMillis()
        refreshSpeakingSenders()

        synchronized(playbackWakeLockObj) {
            playbackWakeLockObj.notify()
        }
        publishDiagnostics(force = false)
    }

    fun removeRemoteSender(senderId: Int) {
        senderBuffers.remove(senderId)
        senderLastVoiceWallMs.remove(senderId)
        senderLastSeq.remove(senderId)
        senderLastSample.remove(senderId)
        refreshSpeakingSenders()
        publishDiagnostics(force = true)
    }

    fun stopCapture() {
        isCapturing.set(false)
        captureThread?.interrupt()
        runCatching { captureThread?.join(350) }
        captureThread = null
        _micLevel.value = 0f
        _isTransmitting.value = false
    }

    fun stopPlayback() {
        isPlaying.set(false)
        synchronized(playbackWakeLockObj) {
            playbackWakeLockObj.notifyAll()
        }
        playbackThread?.interrupt()
        runCatching { playbackThread?.join(350) }
        playbackThread = null
        clearAllSenderQueues()
        senderLastVoiceWallMs.clear()
        senderLastSeq.clear()
        senderLastSample.clear()
        _speakingSenderIds.value = emptySet()
        publishDiagnostics(force = true)
    }

    fun stopAll() {
        stopCapture()
        stopPlayback()
        releaseHardwareDsp()
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecordWithFallback(): Pair<AudioRecord, Int> {
        val candidates = intArrayOf(SAMPLE_RATE, FALLBACK_SAMPLE_RATE)
        var lastError: Throwable? = null
        for (rate in candidates) {
            try {
                val minBuf = AudioRecord.getMinBufferSize(rate, CHANNEL_IN, AUDIO_ENCODING)
                if (minBuf <= 0) {
                    Log.w(TAG, "AudioRecord invalid minBuf=$minBuf for ${rate}Hz")
                    continue
                }
                val frameSamples = if (rate == SAMPLE_RATE) SAMPLES_PER_FRAME else SAMPLES_PER_FRAME * 2
                val bufferSize = maxOf(minBuf, frameSamples * 2 * 4)
                val record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    rate,
                    CHANNEL_IN,
                    AUDIO_ENCODING,
                    bufferSize
                )
                if (record.state == AudioRecord.STATE_INITIALIZED) {
                    Log.i(TAG, "AudioRecord initialized at ${rate}Hz (buf=$bufferSize bytes)")
                    return record to rate
                }
                runCatching { record.release() }
            } catch (t: Throwable) {
                lastError = t
                Log.w(TAG, "AudioRecord init failed at ${rate}Hz: ${t.message}")
            }
        }
        throw IllegalStateException(
            "AudioRecord gagal diinisialisasi pada 8kHz maupun 16kHz",
            lastError
        )
    }

    private fun createAudioTrackWithFallback(): Pair<AudioTrack, Int> {
        val candidates = intArrayOf(SAMPLE_RATE, FALLBACK_SAMPLE_RATE)
        var lastError: Throwable? = null
        for (rate in candidates) {
            try {
                val minBuf = AudioTrack.getMinBufferSize(rate, CHANNEL_OUT, AUDIO_ENCODING)
                if (minBuf <= 0) {
                    Log.w(TAG, "AudioTrack invalid minBuf=$minBuf for ${rate}Hz")
                    continue
                }
                val frameBytesPcm = (if (rate == SAMPLE_RATE) SAMPLES_PER_FRAME else SAMPLES_PER_FRAME * 2) * 2
                val bufferSize = maxOf(minBuf, frameBytesPcm * 4)

                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(CHANNEL_OUT)
                    .setEncoding(AUDIO_ENCODING)
                    .build()

                val track = AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()

                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    Log.i(TAG, "AudioTrack initialized at ${rate}Hz LOW_LATENCY (buf=$bufferSize bytes)")
                    return track to rate
                }
                runCatching { track.release() }
            } catch (t: Throwable) {
                lastError = t
                Log.w(TAG, "AudioTrack init failed at ${rate}Hz: ${t.message}")
            }
        }
        throw IllegalStateException(
            "AudioTrack gagal diinisialisasi pada 8kHz maupun 16kHz",
            lastError
        )
    }

    private fun writeFadeOutChunk(
        audioTrack: AudioTrack,
        is16kFallback: Boolean,
        startSample8k: Short,
        fade8k: ShortArray,
        fade16k: ShortArray
    ) {
        if (startSample8k == 0.toShort()) return
        PcmResampler.writeFadeOutToZero(fade8k, fade8k.size, startSample8k)
        if (is16kFallback) {
            PcmResampler.upsample1to2(fade8k, fade8k.size, fade16k, startSample8k)
            audioTrack.write(fade16k, 0, fade8k.size * 2, AudioTrack.WRITE_BLOCKING)
        } else {
            audioTrack.write(fade8k, 0, fade8k.size, AudioTrack.WRITE_BLOCKING)
        }
    }

    private fun readExactSamples(audioRecord: AudioRecord, target: ShortArray, count: Int): Int {
        var offset = 0
        while (offset < count && isCapturing.get()) {
            val read = audioRecord.read(target, offset, count - offset)
            if (read <= 0) {
                return if (offset > 0) offset else read
            }
            offset += read
        }
        return offset
    }

    private fun hasAnyQueuedFrame(): Boolean {
        for ((_, buffer) in senderBuffers) {
            if (buffer.size() > 0) return true
        }
        return false
    }

    private fun clearAllSenderQueues() {
        for ((_, buffer) in senderBuffers) {
            buffer.clear()
        }
        senderBuffers.clear()
    }

    private fun getMaxQueueSize(): Int {
        var max = 0
        for ((_, buffer) in senderBuffers) {
            val s = buffer.size()
            if (s > max) max = s
        }
        return max
    }

    private fun publishDiagnostics(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val prev = lastDiagPublishElapsedMs.get()
        if (!force && (now - prev) < DIAGNOSTICS_PUBLISH_INTERVAL_MS) return
        lastDiagPublishElapsedMs.set(now)

        _diagnostics.value = AudioDiagnostics(
            rxQueueSize = getMaxQueueSize().coerceIn(0, MAX_QUEUED_FRAMES_PER_SENDER),
            rxQueueCapacity = MAX_QUEUED_FRAMES_PER_SENDER,
            droppedPackets = rxDroppedCount.get() + externalTxDrops,
            bandwidthQuality = externalBandwidthQuality,
            frameDurationMs = frameDurationMs.get()
        )
    }

    private fun refreshSpeakingSenders() {
        val now = System.currentTimeMillis()
        val active = HashSet<Int>()
        val iterator = senderLastVoiceWallMs.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value <= REMOTE_SPEAKING_HOLD_MS) {
                active.add(entry.key)
            } else {
                iterator.remove()
            }
        }
        if (_speakingSenderIds.value != active) {
            _speakingSenderIds.value = active
        }
    }

    private fun attachHardwareDsp(audioSessionId: Int) {
        releaseHardwareDsp()

        var aecOn = false
        var nsOn = false
        var agcOn = false

        if (AcousticEchoCanceler.isAvailable()) {
            runCatching {
                acousticEchoCanceler = AcousticEchoCanceler.create(audioSessionId)?.apply {
                    enabled = true
                    aecOn = enabled
                }
            }.onFailure { Log.w(TAG, "AEC unavailable: ${it.message}") }
        }

        if (NoiseSuppressor.isAvailable()) {
            runCatching {
                noiseSuppressor = NoiseSuppressor.create(audioSessionId)?.apply {
                    enabled = true
                    nsOn = enabled
                }
            }.onFailure { Log.w(TAG, "NoiseSuppressor unavailable: ${it.message}") }
        }

        if (AutomaticGainControl.isAvailable()) {
            runCatching {
                automaticGainControl = AutomaticGainControl.create(audioSessionId)?.apply {
                    enabled = true
                    agcOn = enabled
                }
            }.onFailure { Log.w(TAG, "AGC unavailable: ${it.message}") }
        }

        _dspStatus.value = DspStatus(
            aecEnabled = aecOn,
            nsEnabled = nsOn,
            agcEnabled = agcOn
        )
        Log.i(TAG, "Hardware DSP initialized: AEC=$aecOn, NS=$nsOn, AGC=$agcOn")
    }

    private fun releaseHardwareDsp() {
        runCatching { acousticEchoCanceler?.release() }
        acousticEchoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { automaticGainControl?.release() }
        automaticGainControl = null
        _dspStatus.value = DspStatus()
    }

    private fun computeNormalizedRms(samples: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sumSquares += s * s
        }
        val rms = sqrt(sumSquares / count) / 32768.0
        return (sqrt(rms) * 1.45).toFloat().coerceIn(0f, 1f)
    }

    private fun applyFadeOut(samples: ShortArray, count: Int) {
        for (i in 0 until count) {
            val gain = 1f - (i.toFloat() / count.toFloat())
            samples[i] = (samples[i] * gain).toInt().toShort()
        }
    }
}
