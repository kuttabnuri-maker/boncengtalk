package com.example

import com.example.network.ControlAlert
import com.example.network.IntercomPacketProtocol
import com.example.network.QuickSignalCode
import com.example.network.RiderInfo
import com.example.network.RiderRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ControlPacketRobolectricTest {

    @Test
    fun controlSignalPacket_roundTrip_coexistsWithRosterPacket() {
        val signal = ControlAlert(
            type = "SIGNAL",
            senderName = "Raka",
            role = RiderRole.KETUA.code,
            code = QuickSignalCode.HAZARD.name,
            timestampMs = 1_700_000_000_000L
        )
        val packet = IntercomPacketProtocol.buildControlPacket(signal)

        assertTrue(IntercomPacketProtocol.isControlPacket(packet))
        assertFalse(IntercomPacketProtocol.isRosterPacket(packet))
        assertFalse(IntercomPacketProtocol.isAudioPacket(packet))
        assertFalse(IntercomPacketProtocol.isGpsPacket(packet))

        val parsed = IntercomPacketProtocol.parseControlPacket(packet)
        assertNotNull(parsed)
        assertFalse(parsed!!.isSos)
        assertEquals("Raka", parsed.senderName)
        assertEquals(RiderRole.KETUA, parsed.riderRole)
        assertEquals(QuickSignalCode.HAZARD, parsed.quickSignal)
        assertEquals(
            "Raka melaporkan bahaya di depan, harap waspada",
            parsed.displayMessage
        )
    }

    @Test
    fun controlSosPacket_roundTrip_preservesCoordinates() {
        val sos = ControlAlert(
            type = "SOS",
            senderName = "Budi - NMAX",
            role = RiderRole.SWEEPER.code,
            code = "SOS",
            lat = -6.917464,
            lng = 107.619123,
            timestampMs = 1_700_000_123_456L
        )
        val packet = IntercomPacketProtocol.buildControlPacket(sos)

        assertTrue(IntercomPacketProtocol.isControlPacket(packet))
        assertFalse(IntercomPacketProtocol.isRosterPacket(packet))

        val parsed = IntercomPacketProtocol.parseControlPacket(packet)
        assertNotNull(parsed)
        assertTrue(parsed!!.isSos)
        assertEquals("Budi - NMAX", parsed.senderName)
        assertEquals(RiderRole.SWEEPER, parsed.riderRole)
        assertEquals(-6.917464, parsed.lat!!, 0.00001)
        assertEquals(107.619123, parsed.lng!!, 0.00001)
        assertEquals("Darurat! Budi - NMAX mengaktifkan sinyal SOS!", parsed.displayMessage)
    }

    @Test
    fun rosterPacket_notConfusedWithControlPacket() {
        val roster = listOf(
            RiderInfo(
                senderId = 0,
                endpointId = "host",
                displayName = "Captain",
                riderRole = RiderRole.KETUA,
                isHost = true
            ),
            RiderInfo(
                senderId = 1,
                endpointId = "r1",
                displayName = "Raka",
                riderRole = RiderRole.SWEEPER,
                isHost = false
            )
        )
        val rosterBytes = IntercomPacketProtocol.buildRosterPacket(roster)

        assertTrue(IntercomPacketProtocol.isRosterPacket(rosterBytes))
        assertFalse(IntercomPacketProtocol.isControlPacket(rosterBytes))

        val parsed = IntercomPacketProtocol.parseRosterPacket(rosterBytes, localDisplayName = "Raka")
        assertEquals(2, parsed.size)
        assertEquals("Captain", parsed[0].displayName)
        assertEquals(RiderRole.KETUA, parsed[0].riderRole)
        assertEquals(RiderRole.SWEEPER, parsed[1].riderRole)
        assertTrue(parsed[1].isLocalUser)
    }

    @Test
    fun rosterPacket_backwardCompatibleWithLegacyThreePartLines() {
        val legacyBody = "0|1|Captain\n1|0|Dina".toByteArray(Charsets.UTF_8)
        val legacyPacket = ByteArray(1 + legacyBody.size)
        legacyPacket[0] = IntercomPacketProtocol.PACKET_TYPE_ROSTER
        System.arraycopy(legacyBody, 0, legacyPacket, 1, legacyBody.size)

        val parsed = IntercomPacketProtocol.parseRosterPacket(legacyPacket, localDisplayName = "Dina")
        assertEquals(2, parsed.size)
        assertEquals(RiderRole.RIDER, parsed[0].riderRole)
        assertTrue(parsed[0].isHost)
        assertEquals("Dina", parsed[1].displayName)
        assertEquals(RiderRole.RIDER, parsed[1].riderRole)
        assertTrue(parsed[1].isLocalUser)
    }

    @Test
    fun roomPin_qrParsing_and_serviceIdFormatting() {
        assertEquals("com.boncengtalk.room.4829", IntercomPacketProtocol.buildServiceId("4829"))
        assertEquals("BONCENGTALK:4829", IntercomPacketProtocol.buildQrContent("4829"))
        assertEquals("4829", IntercomPacketProtocol.parseQrPin("BONCENGTALK:4829"))
        assertEquals("4829", IntercomPacketProtocol.parseQrPin("boncengtalk:4829"))
        assertEquals("4829", IntercomPacketProtocol.parseQrPin("4829"))
        assertNull(IntercomPacketProtocol.parseQrPin("INVALID"))
        assertNull(IntercomPacketProtocol.parseQrPin("BONCENGTALK:12"))
    }

    @Test
    fun speakerNoticePacket_roundTrip_coexistsWithControlPackets() {
        val notice = IntercomPacketProtocol.buildSpeakerNoticePacket(senderId = 3)
        assertTrue(IntercomPacketProtocol.isControlPacket(notice))
        assertFalse(IntercomPacketProtocol.isRosterPacket(notice))
        assertEquals(3, IntercomPacketProtocol.parseSpeakerNoticeSenderId(notice))
        assertNull(IntercomPacketProtocol.parseControlPacket(notice))
    }
}
