package com.example

import com.example.cockpit.RiderLocation
import com.example.network.IntercomPacketProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GpsPacketRobolectricTest {

    @Test
    fun gpsTelemetryPacket_roundTripsCleanlyWithHeader0x03() {
        val original = RiderLocation(
            id = "rider_2",
            name = "Budi - NMAX",
            role = "SWEEPER",
            motorName = "Honda ADV 160",
            lat = -6.917464,
            lng = 107.619123,
            speedKmh = 64.5f,
            headingDeg = 215.2f,
            altitudeM = 768.4,
            isSos = true,
            lastUpdatedMs = 1_766_700_000_000L
        )

        val packet = IntercomPacketProtocol.buildGpsPacket(original)
        assertEquals(IntercomPacketProtocol.PACKET_TYPE_GPS, packet[0])
        assertTrue(IntercomPacketProtocol.isGpsPacket(packet))
        assertFalse(IntercomPacketProtocol.isAudioPacket(packet))
        assertFalse(IntercomPacketProtocol.isRosterPacket(packet))

        val decoded = IntercomPacketProtocol.parseGpsPacket(packet)
        assertNotNull(decoded)
        assertEquals(original.id, decoded!!.id)
        assertEquals(original.name, decoded.name)
        assertEquals(original.role, decoded.role)
        assertEquals(original.motorName, decoded.motorName)
        assertEquals(original.lat, decoded.lat, 0.000001)
        assertEquals(original.lng, decoded.lng, 0.000001)
        assertEquals(original.speedKmh, decoded.speedKmh, 0.01f)
        assertEquals(original.headingDeg, decoded.headingDeg, 0.01f)
        assertEquals(original.altitudeM, decoded.altitudeM, 0.01)
        assertEquals(original.isSos, decoded.isSos)
        assertEquals(original.lastUpdatedMs, decoded.lastUpdatedMs)
    }
}
