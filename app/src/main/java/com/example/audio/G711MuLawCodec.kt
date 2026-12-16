package com.example.audio

/**
 * Pure Kotlin ITU-T G.711 mu-Law audio codec (16-bit Linear PCM <-> 8-bit mu-Law).
 *
 * Reduces wireless audio payload bandwidth by 50% with zero native/NDK dependencies
 * and zero per-frame heap allocations.
 */
object G711MuLawCodec {

    private const val BIAS = 0x84 // 132
    private const val CLIP = 32635

    private val DECODE_TABLE = ShortArray(256) { index ->
        decodeSample(index.toByte())
    }

    /**
     * Encodes [sampleCount] 16-bit PCM samples into 8-bit mu-Law bytes starting at [outOffset].
     * Returns number of bytes written (equal to [sampleCount]).
     */
    fun encode(
        pcm: ShortArray,
        sampleCount: Int,
        outBytes: ByteArray,
        outOffset: Int = 0
    ): Int {
        for (i in 0 until sampleCount) {
            outBytes[outOffset + i] = encodeSample(pcm[i].toInt())
        }
        return sampleCount
    }

    /**
     * Decodes [length] mu-Law bytes starting at [inOffset] into 16-bit linear PCM samples.
     * Returns number of samples decoded.
     */
    fun decode(
        muLawBytes: ByteArray,
        inOffset: Int,
        length: Int,
        outPcm: ShortArray
    ): Int {
        val count = minOf(length, outPcm.size)
        for (i in 0 until count) {
            val unsigned = muLawBytes[inOffset + i].toInt() and 0xFF
            outPcm[i] = DECODE_TABLE[unsigned]
        }
        return count
    }

    fun encodeSample(sampleInput: Int): Byte {
        var sample = sampleInput
        var sign = 0
        if (sample < 0) {
            sign = 0x80
            sample = -sample
        }
        if (sample > CLIP) {
            sample = CLIP
        }
        sample += BIAS

        val exponent = when {
            sample >= 0x4000 -> 7
            sample >= 0x2000 -> 6
            sample >= 0x1000 -> 5
            sample >= 0x0800 -> 4
            sample >= 0x0400 -> 3
            sample >= 0x0200 -> 2
            sample >= 0x0100 -> 1
            else -> 0
        }

        val mantissa = (sample shr (exponent + 3)) and 0x0F
        val muLawByte = (sign or (exponent shl 4) or mantissa).inv()
        return (muLawByte and 0xFF).toByte()
    }

    private fun decodeSample(muLawByte: Byte): Short {
        val inverted = muLawByte.toInt().inv() and 0xFF
        val sign = inverted and 0x80
        val exponent = (inverted shr 4) and 0x07
        val mantissa = inverted and 0x0F
        var sample = ((mantissa shl 3) + BIAS) shl exponent
        sample -= BIAS
        return if (sign != 0) (-sample).toShort() else sample.toShort()
    }
}
