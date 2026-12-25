package com.example

import com.example.audio.G711MuLawCodec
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
    fun `audio packet framing preserves senderId and 640-byte payload`() {
        val muLaw = ByteArray(640) { (it % 251).toByte() }
        val packet = IntercomPacketProtocol.buildAudioPacket(senderId = 4, muLawFrame = muLaw, length = 640)

        assertEquals(642, packet.size)
        assertTrue(IntercomPacketProtocol.isAudioPacket(packet))
        assertEquals(4, IntercomPacketProtocol.readSenderId(packet))

        val stamped = IntercomPacketProtocol.stampSenderIdCopy(packet, canonicalSenderId = 6)
        assertEquals(6, IntercomPacketProtocol.readSenderId(stamped))
        assertEquals(4, IntercomPacketProtocol.readSenderId(packet))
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
