package com.example.network

import android.os.Build
import com.example.cockpit.RiderLocation
import org.json.JSONObject

enum class IntercomRole {
    NONE,
    HOST_ROAD_CAPTAIN,
    MEMBER_RIDER
}

enum class ConnectionStatus {
    IDLE,
    ADVERTISING,
    DISCOVERING,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

enum class TalkMode {
    ALWAYS_ON_VOX,
    PUSH_TO_TALK
}

enum class AudioOutputMode {
    AUTO_BLUETOOTH,
    WIRED_HEADSET,
    PHONE_SPEAKER
}

enum class SignalQuality {
    NONE,
    LOW,
    MEDIUM,
    HIGH
}

/**
 * Represents a rider in the P2P_STAR touring group.
 */
data class RiderInfo(
    val senderId: Int,
    val endpointId: String,
    val displayName: String,
    val isHost: Boolean = false,
    val isLocalUser: Boolean = false,
    val isSpeaking: Boolean = false,
    val signalQuality: SignalQuality = SignalQuality.HIGH
)

data class AudioRouteState(
    val selectedMode: AudioOutputMode = AudioOutputMode.AUTO_BLUETOOTH,
    val activeRouteType: AudioOutputMode = AudioOutputMode.PHONE_SPEAKER,
    val activeDeviceName: String = "Speaker HP",
    val isBluetoothAvailable: Boolean = false,
    val isWiredHeadsetAvailable: Boolean = false,
    val isScoActive: Boolean = false
)

data class DspStatus(
    val aecEnabled: Boolean = false,
    val nsEnabled: Boolean = false,
    val agcEnabled: Boolean = false
)

data class IntercomUiState(
    val localDeviceName: String = defaultDeviceDisplayName(),
    val localSenderId: Int = 0,
    val role: IntercomRole = IntercomRole.NONE,
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val isAdvertisingOpen: Boolean = false,
    /**
     * Full touring group roster (Host + all connected Member Riders),
     * each with live [RiderInfo.isSpeaking] status.
     */
    val connectedRiders: List<RiderInfo> = emptyList(),
    val isMuted: Boolean = false,
    val talkMode: TalkMode = TalkMode.ALWAYS_ON_VOX,
    val isPttPressed: Boolean = false,
    val voxThreshold: Float = 0.18f,
    val micLevel: Float = 0f,
    val isTransmitting: Boolean = false,
    val speakingSenderIds: Set<Int> = emptySet(),
    val audioRoute: AudioRouteState = AudioRouteState(),
    val dspStatus: DspStatus = DspStatus(),
    val batteryPercent: Int = 100,
    val connectedSinceMs: Long? = null,
    val reconnectAttempt: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val remoteRiderLocations: Map<String, RiderLocation> = emptyMap()
) {
    val remoteRiders: List<RiderInfo>
        get() = connectedRiders.filter { !it.isLocalUser }

    val onlineRiderCount: Int
        get() = connectedRiders.size

    val primarySignalQuality: SignalQuality
        get() = remoteRiders.firstOrNull()?.signalQuality
            ?: if (isConnected) SignalQuality.HIGH else SignalQuality.NONE

    val isAnyRemoteSpeaking: Boolean
        get() = remoteRiders.any { it.isSpeaking }

    val isSessionActive: Boolean
        get() = connectionStatus != ConnectionStatus.IDLE

    val isConnected: Boolean
        get() = connectionStatus == ConnectionStatus.CONNECTED
}

/**
 * Compact binary packet framing over Nearby Connections Payload.fromBytes().
 *
 * Audio packet layout (642 bytes total for 40ms @ 16kHz Mono mu-Law):
 *   Byte 0: PACKET_TYPE_AUDIO (0x01)
 *   Byte 1: senderId (0 = Host Road Captain, 1..254 = Member Riders)
 *   Bytes 2..641: 640 bytes of G.711 mu-Law encoded audio
 *
 * Roster sync packet layout:
 *   Byte 0: PACKET_TYPE_ROSTER (0x02)
 *   Bytes 1..N: UTF-8 lines formatted as "<senderId>|<isHost 1/0>|<displayName>"
 * GPS telemetry packet layout:
 *   Byte 0: PACKET_TYPE_GPS (0x03)
 *   Bytes 1..N: UTF-8 JSON {"id","name","lat","lng","spd","hdg","alt","sos","ts"}
 */
object IntercomPacketProtocol {
    const val PACKET_TYPE_AUDIO: Byte = 0x01
    const val PACKET_TYPE_ROSTER: Byte = 0x02
    const val PACKET_TYPE_GPS: Byte = 0x03
    const val AUDIO_HEADER_SIZE = 2
    const val HOST_SENDER_ID = 0

    fun isAudioPacket(bytes: ByteArray): Boolean =
        bytes.size > AUDIO_HEADER_SIZE && bytes[0] == PACKET_TYPE_AUDIO

    fun isRosterPacket(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == PACKET_TYPE_ROSTER

    fun isGpsPacket(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == PACKET_TYPE_GPS

    fun readSenderId(bytes: ByteArray): Int =
        if (bytes.size >= AUDIO_HEADER_SIZE) bytes[1].toInt() and 0xFF else 0

    fun buildAudioPacket(senderId: Int, muLawFrame: ByteArray, length: Int): ByteArray {
        val packet = ByteArray(AUDIO_HEADER_SIZE + length)
        packet[0] = PACKET_TYPE_AUDIO
        packet[1] = (senderId and 0xFF).toByte()
        System.arraycopy(muLawFrame, 0, packet, AUDIO_HEADER_SIZE, length)
        return packet
    }

    fun stampSenderIdCopy(originalPacket: ByteArray, canonicalSenderId: Int): ByteArray {
        val copy = originalPacket.copyOf()
        if (copy.size >= AUDIO_HEADER_SIZE) {
            copy[0] = PACKET_TYPE_AUDIO
            copy[1] = (canonicalSenderId and 0xFF).toByte()
        }
        return copy
    }

    fun buildRosterPacket(riders: List<RiderInfo>): ByteArray {
        val encodedBody = riders.joinToString("\n") { rider ->
            val cleanName = rider.displayName.replace("|", " ").replace("\n", " ").trim()
            val hostFlag = if (rider.isHost) "1" else "0"
            "${rider.senderId}|$hostFlag|$cleanName"
        }.toByteArray(Charsets.UTF_8)

        val packet = ByteArray(1 + encodedBody.size)
        packet[0] = PACKET_TYPE_ROSTER
        System.arraycopy(encodedBody, 0, packet, 1, encodedBody.size)
        return packet
    }

    fun parseRosterPacket(bytes: ByteArray, localDisplayName: String): List<RiderInfo> {
        if (!isRosterPacket(bytes)) return emptyList()
        val body = String(bytes, 1, bytes.size - 1, Charsets.UTF_8)
        if (body.isBlank()) return emptyList()

        return body.lineSequence()
            .mapNotNull { line ->
                val parts = line.split("|", limit = 3)
                if (parts.size < 3) return@mapNotNull null
                val senderId = parts[0].toIntOrNull() ?: return@mapNotNull null
                val isHost = parts[1] == "1"
                val name = parts[2].ifBlank { if (isHost) "Road Captain" else "Rider #$senderId" }
                RiderInfo(
                    senderId = senderId,
                    endpointId = "rider_$senderId",
                    displayName = name,
                    isHost = isHost,
                    isLocalUser = !isHost && name == localDisplayName
                )
            }
            .toList()
    }

    fun buildGpsPacket(location: RiderLocation): ByteArray {
        val json = JSONObject().apply {
            put("id", location.id)
            put("name", location.name)
            put("lat", location.lat)
            put("lng", location.lng)
            put("spd", location.speedKmh.toDouble())
            put("hdg", location.headingDeg.toDouble())
            put("alt", location.altitudeM)
            put("sos", location.isSos)
            put("ts", location.lastUpdatedMs)
        }
        val body = json.toString().toByteArray(Charsets.UTF_8)
        val packet = ByteArray(1 + body.size)
        packet[0] = PACKET_TYPE_GPS
        System.arraycopy(body, 0, packet, 1, body.size)
        return packet
    }

    fun parseGpsPacket(bytes: ByteArray): RiderLocation? {
        if (!isGpsPacket(bytes)) return null
        return runCatching {
            val raw = String(bytes, 1, bytes.size - 1, Charsets.UTF_8)
            val obj = JSONObject(raw)
            val id = obj.optString("id").trim()
            if (id.isEmpty()) return null
            val lat = obj.optDouble("lat", Double.NaN)
            val lng = obj.optDouble("lng", Double.NaN)
            if (lat.isNaN() || lng.isNaN()) return null
            RiderLocation(
                id = id,
                name = obj.optString("name").ifBlank { "Rider" },
                lat = lat,
                lng = lng,
                speedKmh = obj.optDouble("spd", 0.0).toFloat(),
                headingDeg = obj.optDouble("hdg", 0.0).toFloat(),
                altitudeM = obj.optDouble("alt", 0.0),
                isSos = obj.optBoolean("sos", false),
                lastUpdatedMs = obj.optLong("ts", System.currentTimeMillis())
            )
        }.getOrNull()
    }
}

fun defaultDeviceDisplayName(): String {
    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    val model = Build.MODEL?.trim().orEmpty()
    val combined = when {
        model.isEmpty() -> "Rider Android"
        manufacturer.isNotEmpty() && model.startsWith(manufacturer, ignoreCase = true) -> model
        manufacturer.isNotEmpty() -> "$manufacturer $model"
        else -> model
    }
    return combined.replaceFirstChar { it.uppercase() }.take(24)
}
