package com.example.network

import android.os.Build
import com.example.cockpit.RiderLocation
import org.json.JSONObject

enum class IntercomRole {
    NONE,
    HOST_ROAD_CAPTAIN,
    MEMBER_RIDER
}

enum class RiderRole(val code: String, val label: String) {
    KETUA("KETUA", "Ketua"),
    SWEEPER("SWEEPER", "Sweeper"),
    RIDER("RIDER", "Rider");

    companion object {
        fun fromCode(raw: String?): RiderRole =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: RIDER
    }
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
    PUSH_TO_TALK,
    PTT_TOGGLE
}

enum class QuickSignalCode(
    val title: String,
    val bannerLabel: String
) {
    HAZARD("Bahaya di Depan", "BAHAYA DI DEPAN"),
    PITSTOP("Butuh Pitstop", "BUTUH PITSTOP"),
    FUEL("Cari SPBU", "CARI SPBU"),
    REGROUP("Rapatkan Barisan", "RAPATKAN BARISAN");

    fun formatTtsMessage(senderName: String): String {
        val clean = senderName.ifBlank { "Rider" }
        return when (this) {
            HAZARD -> "$clean melaporkan bahaya di depan, harap waspada"
            PITSTOP -> "$clean meminta pitstop istirahat"
            FUEL -> "$clean perlu isi bensin, cari SPBU terdekat"
            REGROUP -> "Perhatian, rapatkan barisan konvoi"
        }
    }

    companion object {
        fun fromCode(raw: String): QuickSignalCode? =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
    }
}

data class ControlAlert(
    val type: String,
    val senderName: String,
    val role: String = RiderRole.RIDER.code,
    val code: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val isSos: Boolean
        get() = type.equals("SOS", ignoreCase = true)

    val riderRole: RiderRole
        get() = RiderRole.fromCode(role)

    val quickSignal: QuickSignalCode?
        get() = QuickSignalCode.fromCode(code)

    val displayMessage: String
        get() = if (isSos) {
            "Darurat! $senderName mengaktifkan sinyal SOS!"
        } else {
            quickSignal?.formatTtsMessage(senderName) ?: "$senderName mengirim sinyal: $code"
        }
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
    val riderRole: RiderRole = RiderRole.RIDER,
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

data class AudioDiagnostics(
    val rxQueueSize: Int = 0,
    val rxQueueCapacity: Int = 4,
    val droppedPackets: Long = 0L,
    val bandwidthQuality: SignalQuality = SignalQuality.NONE,
    val frameDurationMs: Int = 40
)

data class IntercomUiState(
    val localDeviceName: String = defaultDeviceDisplayName(),
    val riderRole: RiderRole = RiderRole.RIDER,
    val motorName: String = "",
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
    val remoteRiderLocations: Map<String, RiderLocation> = emptyMap(),
    val roomPin: String = IntercomPacketProtocol.generateRandomRoomPin(),
    val rogerBeepEnabled: Boolean = true,
    val volumeDownPttEnabled: Boolean = false,
    val autoDuckingEnabled: Boolean = true,
    val isLocalSosActive: Boolean = false,
    val activeSignalBanner: ControlAlert? = null,
    val activeSosAlert: ControlAlert? = null,
    val audioDiagnostics: AudioDiagnostics = AudioDiagnostics()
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
 * Audio packet layout (323 bytes @ 40 ms or 483 bytes @ 60 ms LOW BW, 8 kHz Mono mu-Law):
 *   Byte 0: PACKET_TYPE_AUDIO (0x01)
 *   Bytes 1..2: seq (16-bit unsigned big-endian sequence number)
 *   Bytes 3..end: G.711 mu-Law encoded audio bytes (320 or 480 bytes)
 *
 * Roster sync packet layout:
 *   Byte 0: PACKET_TYPE_ROSTER (0x02)
 *   Bytes 1..N: UTF-8 lines formatted as "<senderId>|<isHost 1/0>|<displayName>"
 * Control / Signal / SOS / Speaker-notice packet layout:
 *   Byte 0: PACKET_TYPE_ROSTER (0x02)
 *   Bytes 1..N: UTF-8 JSON beginning with '{'
 * GPS telemetry packet layout:
 *   Byte 0: PACKET_TYPE_GPS (0x03)
 *   Bytes 1..N: UTF-8 JSON {"id","name","lat","lng","spd","hdg","alt","sos","ts"}
 */
object IntercomPacketProtocol {
    const val PACKET_TYPE_AUDIO: Byte = 0x01
    const val PACKET_TYPE_ROSTER: Byte = 0x02
    const val PACKET_TYPE_GPS: Byte = 0x03
    const val AUDIO_HEADER_SIZE = 3
    const val HOST_SENDER_ID = 0
    const val ROOM_SERVICE_PREFIX = "com.boncengtalk.room."
    const val QR_PREFIX = "BONCENGTALK:"

    fun generateRandomRoomPin(): String = (1000..9999).random().toString()

    fun sanitizePin(raw: String): String = raw.filter { it.isDigit() }.take(4)

    fun isValidPin(pin: String): Boolean = pin.length == 4 && pin.all { it.isDigit() }

    fun buildServiceId(pin: String): String {
        val clean = sanitizePin(pin)
        return if (clean.length == 4) "$ROOM_SERVICE_PREFIX$clean" else "${ROOM_SERVICE_PREFIX}0000"
    }

    fun buildQrContent(pin: String): String = "$QR_PREFIX${sanitizePin(pin)}"

    fun parseQrPin(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val candidate = if (trimmed.startsWith(QR_PREFIX, ignoreCase = true)) {
            trimmed.substring(QR_PREFIX.length)
        } else {
            trimmed
        }
        val digits = candidate.filter { it.isDigit() }
        return if (digits.length == 4) digits else null
    }

    fun isAudioPacket(bytes: ByteArray): Boolean =
        bytes.size > AUDIO_HEADER_SIZE && bytes[0] == PACKET_TYPE_AUDIO

    /**
     * Coexists cleanly with Control/Signal/SOS JSON packets sharing header 0x02:
     * JSON packets always begin with '{' at byte 1; roster lines begin with a digit.
     */
    fun isControlPacket(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == PACKET_TYPE_ROSTER && bytes[1].toInt().toChar() == '{'

    fun isRosterPacket(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == PACKET_TYPE_ROSTER && bytes[1].toInt().toChar() != '{'

    fun isGpsPacket(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == PACKET_TYPE_GPS

    fun buildControlPacket(alert: ControlAlert): ByteArray {
        val json = JSONObject().apply {
            put("type", if (alert.isSos) "SOS" else "SIGNAL")
            put("senderName", alert.senderName)
            put("role", alert.riderRole.code)
            put("code", alert.code)
            if (alert.lat != null && !alert.lat.isNaN()) put("lat", alert.lat) else put("lat", JSONObject.NULL)
            if (alert.lng != null && !alert.lng.isNaN()) put("lng", alert.lng) else put("lng", JSONObject.NULL)
            put("ts", alert.timestampMs)
        }
        val body = json.toString().toByteArray(Charsets.UTF_8)
        val packet = ByteArray(1 + body.size)
        packet[0] = PACKET_TYPE_ROSTER
        System.arraycopy(body, 0, packet, 1, body.size)
        return packet
    }

    fun parseControlPacket(bytes: ByteArray): ControlAlert? {
        if (!isControlPacket(bytes)) return null
        return runCatching {
            val raw = String(bytes, 1, bytes.size - 1, Charsets.UTF_8)
            val obj = JSONObject(raw)
            val type = obj.optString("type").trim().uppercase()
            if (type != "SIGNAL" && type != "SOS") return null
            val senderName = obj.optString("senderName").trim().ifBlank { "Rider" }
            val role = RiderRole.fromCode(obj.optString("role")).code
            val code = obj.optString("code").trim()
            val lat = if (obj.isNull("lat")) null else obj.optDouble("lat", Double.NaN).takeUnless { it.isNaN() }
            val lng = if (obj.isNull("lng")) null else obj.optDouble("lng", Double.NaN).takeUnless { it.isNaN() }
            val ts = obj.optLong("ts", System.currentTimeMillis())
            ControlAlert(
                type = type,
                senderName = senderName,
                role = role,
                code = code,
                lat = lat,
                lng = lng,
                timestampMs = ts
            )
        }.getOrNull()
    }

    fun readAudioSeq(bytes: ByteArray): Int {
        if (bytes.size < AUDIO_HEADER_SIZE) return 0
        val hi = bytes[1].toInt() and 0xFF
        val lo = bytes[2].toInt() and 0xFF
        return (hi shl 8) or lo
    }

    /**
     * Builds a 0x01 audio packet with the exact 3-byte header:
     * `[0] = 0x01`, `[1..2] = seq (UShort big-endian)`, `[3..end] = G.711 mu-Law payload`.
     */
    fun buildAudioPacket(seq: Int, muLawFrame: ByteArray, length: Int): ByteArray {
        val packet = ByteArray(AUDIO_HEADER_SIZE + length)
        writeAudioPacketInto(seq, muLawFrame, length, packet)
        return packet
    }

    fun writeAudioPacketInto(seq: Int, muLawFrame: ByteArray, length: Int, outPacket: ByteArray) {
        outPacket[0] = PACKET_TYPE_AUDIO
        outPacket[1] = ((seq ushr 8) and 0xFF).toByte()
        outPacket[2] = (seq and 0xFF).toByte()
        System.arraycopy(muLawFrame, 0, outPacket, AUDIO_HEADER_SIZE, length)
    }

    /**
     * Tiny out-of-band speaker identity notice sent by Host ONLY when the relayed speaker changes,
     * preserving the strict 3-byte 0x01 audio header while supporting multi-rider indicators.
     */
    fun buildSpeakerNoticePacket(senderId: Int): ByteArray {
        val json = JSONObject().apply {
            put("type", "SPEAKER")
            put("sid", senderId)
        }
        val body = json.toString().toByteArray(Charsets.UTF_8)
        val packet = ByteArray(1 + body.size)
        packet[0] = PACKET_TYPE_ROSTER
        System.arraycopy(body, 0, packet, 1, body.size)
        return packet
    }

    fun parseSpeakerNoticeSenderId(bytes: ByteArray): Int? {
        if (!isControlPacket(bytes)) return null
        return runCatching {
            val raw = String(bytes, 1, bytes.size - 1, Charsets.UTF_8)
            val obj = JSONObject(raw)
            if (obj.optString("type").equals("SPEAKER", ignoreCase = true)) {
                obj.optInt("sid", 0)
            } else {
                null
            }
        }.getOrNull()
    }

    fun buildRosterPacket(riders: List<RiderInfo>): ByteArray {
        val encodedBody = riders.joinToString("\n") { rider ->
            val cleanName = rider.displayName.replace("|", " ").replace("\n", " ").trim()
            val hostFlag = if (rider.isHost) "1" else "0"
            "${rider.senderId}|$hostFlag|$cleanName|${rider.riderRole.code}"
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
                val parts = line.split("|", limit = 4)
                if (parts.size < 3) return@mapNotNull null
                val senderId = parts[0].toIntOrNull() ?: return@mapNotNull null
                val isHost = parts[1] == "1"
                val name = parts[2].ifBlank { if (isHost) "Road Captain" else "Rider #$senderId" }
                val role = if (parts.size >= 4) RiderRole.fromCode(parts[3]) else RiderRole.RIDER
                RiderInfo(
                    senderId = senderId,
                    endpointId = "rider_$senderId",
                    displayName = name,
                    riderRole = role,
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
            put("role", RiderRole.fromCode(location.role).code)
            if (location.motorName.isNotBlank()) put("motor", location.motorName.trim().take(32))
            put("lat", location.lat)
            put("lng", location.lng)
            put("spd", location.speedKmh.toDouble())
            put("hdg", location.headingDeg.toDouble())
            put("alt", location.altitudeM)
            put("sos", location.isSos)
            put("isSos", location.isSos)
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
            val isSos = obj.optBoolean("isSos", obj.optBoolean("sos", false))
            RiderLocation(
                id = id,
                name = obj.optString("name").ifBlank { "Rider" },
                role = RiderRole.fromCode(obj.optString("role")).code,
                motorName = obj.optString("motor").trim(),
                lat = lat,
                lng = lng,
                speedKmh = obj.optDouble("spd", 0.0).toFloat(),
                headingDeg = obj.optDouble("hdg", 0.0).toFloat(),
                altitudeM = obj.optDouble("alt", 0.0),
                isSos = isSos,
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
