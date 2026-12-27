package com.example.audio

/**
 * Pure Kotlin 2:1 PCM resampler and 16-bit sequence gap helper for BoncengTalk's
 * 8,000 Hz low-latency intercom pipeline (with safe 16,000 Hz hardware fallback).
 */
object PcmResampler {

    private const val SEQ_MASK = 0xFFFF
    private const val MAX_CONCEAL_GAP = 16

    /**
     * Downsamples 16 kHz PCM to 8 kHz PCM using a simple 2-sample average.
     * Returns the number of 8 kHz samples written to [out8k].
     */
    fun downsample2to1(in16k: ShortArray, inCount: Int, out8k: ShortArray): Int {
        val pairs = minOf(inCount / 2, out8k.size)
        for (i in 0 until pairs) {
            val idx = i * 2
            val avg = (in16k[idx].toInt() + in16k[idx + 1].toInt()) / 2
            out8k[i] = avg.toShort()
        }
        return pairs
    }

    /**
     * Upsamples 8 kHz PCM to 16 kHz PCM using linear interpolation between consecutive samples.
     * Returns the last 8 kHz sample so callers can carry it across frame boundaries without clicks.
     */
    fun upsample1to2(
        in8k: ShortArray,
        inCount: Int,
        out16k: ShortArray,
        prevSample: Short
    ): Short {
        val count = minOf(inCount, out16k.size / 2)
        if (count <= 0) return prevSample
        var previous = prevSample.toInt()
        for (i in 0 until count) {
            val current = in8k[i].toInt()
            val mid = (previous + current) / 2
            val outIdx = i * 2
            out16k[outIdx] = mid.toShort()
            out16k[outIdx + 1] = current.toShort()
            previous = current
        }
        return previous.toShort()
    }

    /**
     * Writes a short linear fade-out from [startSample] down to zero into [outPcm]
     * to soften packet loss boundaries or sudden talk-spurt endings.
     */
    fun writeFadeOutToZero(outPcm: ShortArray, length: Int, startSample: Short) {
        val count = minOf(length, outPcm.size)
        if (count <= 0) return
        val start = startSample.toFloat()
        for (i in 0 until count) {
            val gain = 1f - ((i + 1).toFloat() / count.toFloat())
            outPcm[i] = (start * gain).toInt().toShort()
        }
    }

    /**
     * Evaluates a 16-bit wrapping sequence number relative to [lastSeq]:
     * - Returns `0` if consecutive (normal) or if the jump is huge (stream reset).
     * - Returns `1..16` if [nextSeq] jumped forward (missing packet count to soften with fade-out).
     * - Returns `-1` if [nextSeq] is a stale duplicate / out-of-order old packet to discard.
     */
    fun classifySeqDelta(lastSeq: Int, nextSeq: Int): Int {
        val delta = (nextSeq - lastSeq) and SEQ_MASK
        return when {
            delta == 0 -> -1 // duplicate
            delta == 1 -> 0  // normal consecutive packet
            delta in 2..(MAX_CONCEAL_GAP + 1) -> delta - 1 // forward gap (missing packets)
            delta > 0x8000 -> -1 // older out-of-order packet
            else -> 0 // very large jump -> treat as stream reset
        }
    }
}
