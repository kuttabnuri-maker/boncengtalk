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
import android.util.Log
import com.example.network.DspStatus
import com.example.network.IntercomPacketProtocol
import com.example.network.TalkMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/**
 * Ultra-low-latency packetized full-duplex audio engine for multi-rider intercom.
 *
 * Key architecture:
 * - 16,000 Hz, Mono, 40 ms frames (640 PCM samples -> 640 bytes G.711 mu-Law).
 * - True VOX / Noise Gate suppression: stops sending Payload.fromBytes() packets completely
 *   whenever voice is below the wind-filter threshold.
 * - Receiver anti-lag protection (Drop Stale Frames): bounded ArrayBlockingQueue of max 3 frames
 *   (120 ms) per sender; oldest frame is dropped immediately when full so delay never accumulates.
 * - Multi-rider software audio mixer: sums simultaneous PCM frames from multiple speaking riders
 *   with hard clamping to [-32768..32767].
 */
class AudioStreamEngine {

    companion object {
        private const val TAG = "BoncengAudioEngine"
        const val SAMPLE_RATE = 16_000
        const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
        const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT

        // 40 ms frame at 16 kHz Mono = 640 samples (1280 bytes PCM -> 640 bytes mu-Law)
        const val SAMPLES_PER_FRAME = 640
        private const val FRAME_BYTES_PCM = SAMPLES_PER_FRAME * 2

        // Anti-lag cap: max 3 frames (120 ms) per remote sender before dropping oldest frame
        const val MAX_QUEUED_FRAMES_PER_SENDER = 3

        // Keep VOX gate open briefly after speech ends so syllables never clip
        private const val VOX_HANGOVER_MS = 320L
        private const val REMOTE_SPEAKING_HOLD_MS = 360L
    }

    private val isCapturing = AtomicBoolean(false)
    private val isPlaying = AtomicBoolean(false)

    private val muted = AtomicBoolean(false)
    private val pttPressed = AtomicBoolean(false)
    private val talkModeRef = AtomicReference(TalkMode.ALWAYS_ON_VOX)
    private val localSenderId = AtomicInteger(0)

    @Volatile
    private var voxThreshold: Float = 0.18f

    private var captureThread: Thread? = null
    private var playbackThread: Thread? = null

    private var acousticEchoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var automaticGainControl: AutomaticGainControl? = null

    // Per-sender bounded jitter buffer (max 3 frames = 120ms) for multi-rider mixing + drop-stale-frames
    private val senderQueues = ConcurrentHashMap<Int, ArrayBlockingQueue<ShortArray>>()
    private val senderLastVoiceMs = ConcurrentHashMap<Int, Long>()
    private val playbackWakeLockObj = Object()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _isTransmitting = MutableStateFlow(false)
    val isTransmitting: StateFlow<Boolean> = _isTransmitting.asStateFlow()

    private val _speakingSenderIds = MutableStateFlow<Set<Int>>(emptySet())
    val speakingSenderIds: StateFlow<Set<Int>> = _speakingSenderIds.asStateFlow()

    private val _dspStatus = MutableStateFlow(DspStatus())
    val dspStatus: StateFlow<DspStatus> = _dspStatus.asStateFlow()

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
     * Starts low-latency 40ms packetized capture. Invokes [onAudioPacketReady] ONLY when
     * the microphone is unmuted and passes VOX/PTT (saving bandwidth and blocking wind noise).
     */
    @SuppressLint("MissingPermission")
    fun startCapture(
        onAudioPacketReady: (packetBytes: ByteArray) -> Unit,
        onTransmissionStateChanged: (started: Boolean) -> Unit = {},
        onCaptureError: (Throwable) -> Unit = {}
    ) {
        if (isCapturing.get()) return
        isCapturing.set(true)

        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var audioRecord: AudioRecord? = null
            var wasGateOpen = false
            try {
                val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, AUDIO_ENCODING)
                val bufferSize = maxOf(minBuf, FRAME_BYTES_PCM * 2)

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    CHANNEL_IN,
                    AUDIO_ENCODING,
                    bufferSize
                )

                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioRecord gagal diinisialisasi")
                }

                attachHardwareDsp(audioRecord.audioSessionId)
                audioRecord.startRecording()

                val pcmFrame = ShortArray(SAMPLES_PER_FRAME)
                val muLawScratch = ByteArray(SAMPLES_PER_FRAME)

                var lastVoiceDetectedMs = 0L
                var smoothedLevel = 0f

                while (isCapturing.get() && !Thread.currentThread().isInterrupted) {
                    val samplesRead = readExactFrame(audioRecord, pcmFrame)
                    if (samplesRead <= 0) continue

                    val normalizedLevel = computeNormalizedRms(pcmFrame, samplesRead)
                    smoothedLevel = if (normalizedLevel > smoothedLevel) {
                        smoothedLevel * 0.35f + normalizedLevel * 0.65f
                    } else {
                        smoothedLevel * 0.72f + normalizedLevel * 0.28f
                    }
                    _micLevel.value = smoothedLevel

                    val now = System.currentTimeMillis()
                    val isMutedNow = muted.get()
                    val mode = talkModeRef.get()

                    val shouldTransmit = when {
                        isMutedNow -> false
                        mode == TalkMode.PUSH_TO_TALK || mode == TalkMode.PTT_TOGGLE -> pttPressed.get()
                        else -> {
                            val threshold = voxThreshold
                            if (threshold <= 0.01f || normalizedLevel >= threshold) {
                                lastVoiceDetectedMs = now
                                true
                            } else {
                                (now - lastVoiceDetectedMs) <= VOX_HANGOVER_MS
                            }
                        }
                    }

                    _isTransmitting.value = shouldTransmit

                    if (shouldTransmit) {
                        if (!wasGateOpen) {
                            onTransmissionStateChanged(true)
                        }
                        val encodedLen = G711MuLawCodec.encode(pcmFrame, samplesRead, muLawScratch)
                        val packet = IntercomPacketProtocol.buildAudioPacket(
                            senderId = localSenderId.get(),
                            muLawFrame = muLawScratch,
                            length = encodedLen
                        )
                        onAudioPacketReady(packet)
                        wasGateOpen = true
                    } else if (wasGateOpen) {
                        // Send one smooth fade-out tail frame, then stop sending packets completely
                        applyFadeOut(pcmFrame, samplesRead)
                        val encodedLen = G711MuLawCodec.encode(pcmFrame, samplesRead, muLawScratch)
                        val packet = IntercomPacketProtocol.buildAudioPacket(
                            senderId = localSenderId.get(),
                            muLawFrame = muLawScratch,
                            length = encodedLen
                        )
                        onAudioPacketReady(packet)
                        onTransmissionStateChanged(false)
                        wasGateOpen = false
                    }
                    // When gate is closed / muted: send NOTHING to conserve bandwidth & block wind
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
     * Starts low-latency AudioTrack mixer playback loop.
     */
    fun startPlayback() {
        if (isPlaying.get()) return
        isPlaying.set(true)

        playbackThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var audioTrack: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_OUT, AUDIO_ENCODING)
                val bufferSize = maxOf(minBuf, FRAME_BYTES_PCM)

                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_OUT)
                    .setEncoding(AUDIO_ENCODING)
                    .build()

                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()

                if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioTrack gagal diinisialisasi")
                }

                audioTrack.play()

                val mixedFrame = ShortArray(SAMPLES_PER_FRAME)
                val readyFrames = ArrayList<ShortArray>(6)

                while (isPlaying.get() && !Thread.currentThread().isInterrupted) {
                    readyFrames.clear()

                    // Pull one 40ms frame from every sender that currently has audio queued
                    for ((_, queue) in senderQueues) {
                        val frame = queue.poll()
                        if (frame != null) {
                            readyFrames.add(frame)
                        }
                    }

                    refreshSpeakingSenders()

                    if (readyFrames.isEmpty()) {
                        synchronized(playbackWakeLockObj) {
                            if (isPlaying.get() && !hasAnyQueuedFrame()) {
                                runCatching { playbackWakeLockObj.wait(40L) }
                            }
                        }
                        continue
                    }

                    val outputSamples = if (readyFrames.size == 1) {
                        readyFrames[0]
                    } else {
                        mixFramesWithClamping(readyFrames, mixedFrame)
                        mixedFrame
                    }

                    audioTrack.write(
                        outputSamples,
                        0,
                        outputSamples.size,
                        AudioTrack.WRITE_BLOCKING
                    )
                }
            } catch (t: Throwable) {
                if (isPlaying.get()) {
                    Log.w(TAG, "Playback mixer stopped: ${t.message}")
                }
            } finally {
                isPlaying.set(false)
                senderQueues.clear()
                senderLastVoiceMs.clear()
                _speakingSenderIds.value = emptySet()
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
     * Decodes a received G.711 mu-Law packet and enqueues it into the sender's bounded
     * 3-frame (120ms) queue. If the queue is full, drops the oldest stale frame immediately.
     */
    fun enqueueRemoteMuLawPacket(senderId: Int, packetBytes: ByteArray) {
        if (!isPlaying.get() || !IntercomPacketProtocol.isAudioPacket(packetBytes)) return
        val muLawLength = packetBytes.size - IntercomPacketProtocol.AUDIO_HEADER_SIZE
        if (muLawLength <= 0) return

        val decoded = ShortArray(muLawLength)
        G711MuLawCodec.decode(
            muLawBytes = packetBytes,
            inOffset = IntercomPacketProtocol.AUDIO_HEADER_SIZE,
            length = muLawLength,
            outPcm = decoded
        )

        val queue = senderQueues.computeIfAbsent(senderId) {
            ArrayBlockingQueue(MAX_QUEUED_FRAMES_PER_SENDER)
        }

        // Drop Stale Frames: keep maximum 3 frames (120 ms) so lag never builds up
        while (queue.size >= MAX_QUEUED_FRAMES_PER_SENDER) {
            queue.poll()
        }
        queue.offer(decoded)

        senderLastVoiceMs[senderId] = System.currentTimeMillis()
        refreshSpeakingSenders()

        synchronized(playbackWakeLockObj) {
            playbackWakeLockObj.notify()
        }
    }

    fun removeRemoteSender(senderId: Int) {
        senderQueues.remove(senderId)
        senderLastVoiceMs.remove(senderId)
        refreshSpeakingSenders()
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
        senderQueues.clear()
        senderLastVoiceMs.clear()
        _speakingSenderIds.value = emptySet()
    }

    fun stopAll() {
        stopCapture()
        stopPlayback()
        releaseHardwareDsp()
    }

    private fun readExactFrame(audioRecord: AudioRecord, target: ShortArray): Int {
        var offset = 0
        while (offset < target.size && isCapturing.get()) {
            val read = audioRecord.read(target, offset, target.size - offset)
            if (read <= 0) {
                return if (offset > 0) offset else read
            }
            offset += read
        }
        return offset
    }

    private fun hasAnyQueuedFrame(): Boolean {
        for ((_, queue) in senderQueues) {
            if (queue.isNotEmpty()) return true
        }
        return false
    }

    /**
     * Software audio mixer: sums simultaneous PCM frames from multiple riders
     * and clamps strictly to [-32768..32767] to prevent wrap-around distortion.
     */
    private fun mixFramesWithClamping(frames: List<ShortArray>, outMixed: ShortArray) {
        for (i in outMixed.indices) {
            var sum = 0
            for (f in frames.indices) {
                val frame = frames[f]
                if (i < frame.size) {
                    sum += frame[i].toInt()
                }
            }
            outMixed[i] = sum.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun refreshSpeakingSenders() {
        val now = System.currentTimeMillis()
        val active = HashSet<Int>()
        val iterator = senderLastVoiceMs.entries.iterator()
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
