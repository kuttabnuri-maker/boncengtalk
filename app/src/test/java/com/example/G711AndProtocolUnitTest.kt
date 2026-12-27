package com.example

import com.example.audio.G711MuLawCodec
import com.example.audio.PcmResampler
import com.example.network.IntercomPacketProtocol
import com.example.network.RiderInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class G711AndProtocolUnitTest {

    @Test
    fun `g711 mu-law roundtrip preserves speech amplitudes accurately`() {
        val testSamples = shortArrayOf(0, 250, -250, 1200, -1200, 8000, -8000, 24000, -24000, 32000, -32000)
        val encoded = ByteArray(testSamples.size)
        val decoded = ShortArray(testSamples.size)

        val encodedCount = G711MuLawCodec.encode(testSamples, testSamples.size, encoded)
        assertEquals(testSamples.size, encodedCount)

        val decodedCount = G711MuLawCodec.decode(encoded, 0, encoded.size, decoded)
        assertEquals(testSamples.size, decodedCount)

        for (i in testSamples.indices) {
            val orig = testSamples[i].toInt()
            val out = decoded[i].toInt()
            val tolerance = maxOf(64, (abs(orig) * 0.06).toInt())
            assertTrue(
                "Sample $orig decoded to $out (diff ${abs(orig - out)} > $tolerance)",
                abs(orig - out) <= tolerance
            )
        }
    }

    @Test
    fun `audio packet framing uses 3-byte header with 16-bit big-endian seq and 320-byte payload`() {
        val muLaw = ByteArray(320) { (it % 251).toByte() }
        val packet = IntercomPacketProtocol.buildAudioPacket(seq = 0x1234, muLawFrame = muLaw, length = 320)

        assertEquals(323, packet.size)
        assertEquals(0x01.toByte(), packet[0])
        assertEquals(0x12.toByte(), packet[1])
        assertEquals(0x34.toByte(), packet[2])
        assertTrue(IntercomPacketProtocol.isAudioPacket(packet))
        assertEquals(0x1234, IntercomPacketProtocol.readAudioSeq(packet))
        assertEquals(muLaw[0], packet[3])
        assertEquals(muLaw[319], packet[322])

        val wrapped = IntercomPacketProtocol.buildAudioPacket(seq = 0xFFFF, muLawFrame = muLaw, length = 320)
        assertEquals(0xFFFF, IntercomPacketProtocol.readAudioSeq(wrapped))
    }

    @Test
    fun `sequence delta classifier handles wraparound gaps and stale duplicates`() {
        assertEquals(0, PcmResampler.classifySeqDelta(10, 11))
        assertEquals(0, PcmResampler.classifySeqDelta(0xFFFF, 0))
        assertEquals(2, PcmResampler.classifySeqDelta(10, 13))
        assertEquals(1, PcmResampler.classifySeqDelta(0xFFFF, 1))
        assertEquals(-1, PcmResampler.classifySeqDelta(10, 10))
        assertEquals(-1, PcmResampler.classifySeqDelta(10, 8))
        assertEquals(-1, PcmResampler.classifySeqDelta(2, 0xFFFE))
    }

    @Test
    fun `pcm resampler 2to1 downsample and 1to2 upsample preserve values accurately`() {
        val in16k = shortArrayOf(100, 300, 500, 700, 1000, 1000)
        val out8k = ShortArray(3)
        val downCount = PcmResampler.downsample2to1(in16k, in16k.size, out8k)
        assertEquals(3, downCount)
        assertEquals(200.toShort(), out8k[0])
        assertEquals(600.toShort(), out8k[1])
        assertEquals(1000.toShort(), out8k[2])

        val out16k = ShortArray(6)
        val last = PcmResampler.upsample1to2(out8k, downCount, out16k, prevSample = 0)
        assertEquals(1000.toShort(), last)
        assertEquals(100.toShort(), out16k[0])
        assertEquals(200.toShort(), out16k[1])
        assertEquals(400.toShort(), out16k[2])
        assertEquals(600.toShort(), out16k[3])
        assertEquals(800.toShort(), out16k[4])
        assertEquals(1000.toShort(), out16k[5])
    }

    @Test
    fun `roster packet encodes and parses multiple touring riders`() {
        val roster = listOf(
            RiderInfo(senderId = 0, endpointId = "HOST", displayName = "Budi - RC", isHost = true),
            RiderInfo(senderId = 1, endpointId = "ep1", displayName = "Raka", isHost = false),
            RiderInfo(senderId = 2, endpointId = "ep2", displayName = "Dina", isHost = false)
        )
        val packet = IntercomPacketProtocol.buildRosterPacket(roster)
        assertTrue(IntercomPacketProtocol.isRosterPacket(packet))

        val parsed = IntercomPacketProtocol.parseRosterPacket(packet, localDisplayName = "Dina")
        assertEquals(3, parsed.size)
        assertEquals("Budi - RC", parsed[0].displayName)
        assertTrue(parsed[0].isHost)
        assertEquals(2, parsed[2].senderId)
        assertTrue(parsed[2].isLocalUser)
    }

    @Test
    fun `semantic version comparison handles multi-digit segments and v prefix`() {
        assertTrue(com.example.update.AppUpdater.isNewerVersion("v1.0.10", "1.0.9"))
        assertTrue(com.example.update.AppUpdater.isNewerVersion("v1.1.0", "1.0.99"))
        assertTrue(com.example.update.AppUpdater.isNewerVersion("2.0.0", "v1.9.9"))
        assertEquals(false, com.example.update.AppUpdater.isNewerVersion("v1.0.9", "1.0.10"))
        assertEquals(false, com.example.update.AppUpdater.isNewerVersion("v1.0.5", "1.0.5"))
    }
}
