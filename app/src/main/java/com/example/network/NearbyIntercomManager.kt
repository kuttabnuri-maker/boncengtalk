package com.example.network

import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import com.example.cockpit.RiderLocation
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.BandwidthInfo
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

data class NetworkSnapshot(
    val role: IntercomRole = IntercomRole.NONE,
    val status: ConnectionStatus = ConnectionStatus.IDLE,
    val localSenderId: Int = IntercomPacketProtocol.HOST_SENDER_ID,
    val isAdvertisingOpen: Boolean = false,
    val riders: List<RiderInfo> = emptyList(),
    val reconnectAttempt: Int = 0,
    val connectedSinceMs: Long? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val remoteRiderLocations: Map<String, RiderLocation> = emptyMap(),
    val aggregateBandwidth: SignalQuality = SignalQuality.NONE
)

/**
 * Multi-Rider Group Touring transport manager using Google Nearby Connections API
 * with [Strategy.P2P_STAR] and anti-buffer-bloat packetized audio delivery.
 *
 * Anti-buffer-bloat architecture:
 * - Outbound local audio AND Host Smart Relay audio flow through per-endpoint non-blocking
 *   bounded queues (`capacity = 2`, `DROP_OLDEST`).
 * - A slow rider's connection NEVER stalls audio delivery to other riders.
 * - Each endpoint coroutine awaits `sendPayload()` Task completion (with a 250 ms safety timeout)
 *   so stale audio frames are evicted before flooding Nearby Connections' internal queues.
 * - GPS telemetry (`0x03`) is strictly throttled to >= 2 seconds via `elapsedRealtime()`
 *   so audio (`0x01`) always keeps priority.
 */
class NearbyIntercomManager(
    context: Context,
    private val strategy: Strategy = Strategy.P2P_STAR,
    private val onAudioChannelActiveChanged: (isActive: Boolean, localSenderId: Int) -> Unit,
    private val onIncomingAudioPacket: (senderId: Int, packetBytes: ByteArray) -> Unit,
    private val onIncomingControlAlert: (alert: ControlAlert) -> Unit = {},
    private val onRemoteRiderRemoved: (senderId: Int) -> Unit,
    private val onBandwidthQualityChanged: (quality: SignalQuality) -> Unit = {},
    private val onFatalSessionError: (errorMessage: String) -> Unit = {}
) {

    companion object {
        private const val TAG = "BoncengNearbyManager"
        const val SERVICE_ID = "com.aistudio.boncengtalk.TOUR_STAR_V2"
        private const val BASE_RECONNECT_DELAY_MS = 2_000L
        private const val MAX_RECONNECT_DELAY_MS = 8_000L
        private const val MAX_STARTUP_RETRIES = 2
        private const val MAX_REMOTE_RIDERS = 6
        private const val STATUS_MISSING_PERMISSION = 8034
        private const val GPS_SEND_INTERVAL_MS = 2_000L
        private const val OUTBOUND_AUDIO_QUEUE_CAPACITY = 2
        private const val SEND_PAYLOAD_TIMEOUT_MS = 250L
    }

    /**
     * Per-endpoint non-blocking bounded queue (`capacity = 2`, `DROP_OLDEST`) with
     * its own IO dispatcher coroutine so one slow rider never stalls others.
     */
    private inner class EndpointAudioSender(private val endpointId: String) {
        private val deque = ArrayDeque<ByteArray>(OUTBOUND_AUDIO_QUEUE_CAPACITY)
        private val lock = Object()
        private val active = AtomicBoolean(true)

        private val workerJob: Job = ioScope.launch {
            while (active.get()) {
                val nextPacket = waitAndPollNext() ?: continue
                sendSinglePacketAwaiting(endpointId, nextPacket)
            }
        }

        fun enqueueDropOldest(packet: ByteArray) {
            if (!active.get()) return
            var dropped = false
            synchronized(lock) {
                while (deque.size >= OUTBOUND_AUDIO_QUEUE_CAPACITY) {
                    deque.pollFirst()
                    dropped = true
                }
                deque.addLast(packet)
                lock.notify()
            }
            if (dropped) {
                txDroppedCount.incrementAndGet()
            }
        }

        fun stop() {
            if (!active.getAndSet(false)) return
            synchronized(lock) {
                deque.clear()
                lock.notifyAll()
            }
            workerJob.cancel()
        }

        private fun waitAndPollNext(): ByteArray? {
            synchronized(lock) {
                while (active.get() && deque.isEmpty()) {
                    try {
                        lock.wait(100L)
                    } catch (_: InterruptedException) {
                        return null
                    }
                }
                return if (active.get()) deque.pollFirst() else null
            }
        }
    }

    private val appContext = context.applicationContext
    private val connectionsClient: ConnectionsClient = Nearby.getConnectionsClient(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _networkState = MutableStateFlow(NetworkSnapshot())
    val networkState: StateFlow<NetworkSnapshot> = _networkState.asStateFlow()

    private val pendingEndpointNames = ConcurrentHashMap<String, String>()
    private val endpointAudioSenders = ConcurrentHashMap<String, EndpointAudioSender>()
    private val txDroppedCount = AtomicLong(0L)

    // Host state: maps connected remote endpointId -> RiderInfo (with unique senderId 1..254)
    private val hostConnectedRiders = ConcurrentHashMap<String, RiderInfo>()
    private val nextSenderIdCounter = AtomicInteger(1)

    @Volatile
    private var lastRelayedSpeakerId: Int = -1

    // Member state: endpointId of connected Road Captain Host + active relayed speaker
    @Volatile
    private var connectedHostEndpointId: String? = null

    @Volatile
    private var memberHostName: String = "Road Captain"

    @Volatile
    private var memberLocalSenderId: Int = 1

    @Volatile
    private var memberActiveSpeakerId: Int = IntercomPacketProtocol.HOST_SENDER_ID

    // GPS telemetry locations map (key = canonical riderId)
    private val remoteLocationsMap = ConcurrentHashMap<String, RiderLocation>()
    private val endpointToRiderLocationKey = ConcurrentHashMap<String, String>()

    @Volatile
    private var lastGpsSentElapsedMs: Long = 0L

    @Volatile
    private var lastGpsSosState: Boolean = false

    private val shouldAutoReconnect = AtomicBoolean(false)
    private val isAdvertisingActive = AtomicBoolean(false)
    private var hasConnectedOnceInSession = false
    private var activeRole: IntercomRole = IntercomRole.NONE
    private var activeLocalName: String = defaultDeviceDisplayName()
    @Volatile
    private var activeRiderRole: RiderRole = RiderRole.RIDER
    @Volatile
    private var activeMotorName: String = ""
    private var activeServiceId: String = SERVICE_ID
    private var reconnectJob: Job? = null
    private var reconnectAttempts = 0

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return

            when {
                IntercomPacketProtocol.isAudioPacket(bytes) -> handleIncomingAudioBytes(endpointId, bytes)
                IntercomPacketProtocol.isControlPacket(bytes) -> handleIncomingControlBytes(endpointId, bytes)
                IntercomPacketProtocol.isRosterPacket(bytes) -> handleIncomingRosterBytes(bytes)
                IntercomPacketProtocol.isGpsPacket(bytes) -> handleIncomingGpsBytes(endpointId, bytes)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // BYTES payloads complete in a single transfer; no stream teardown needed.
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            if (!shouldAutoReconnect.get()) {
                connectionsClient.rejectConnection(endpointId)
                return
            }

            if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN &&
                hostConnectedRiders.size >= MAX_REMOTE_RIDERS
            ) {
                Log.w(TAG, "Group full ($MAX_REMOTE_RIDERS remote riders); rejecting $endpointId")
                connectionsClient.rejectConnection(endpointId)
                return
            }

            if (activeRole == IntercomRole.MEMBER_RIDER && connectedHostEndpointId != null) {
                Log.w(TAG, "Member already connected to Host; rejecting extra endpoint $endpointId")
                connectionsClient.rejectConnection(endpointId)
                return
            }

            val remoteName = connectionInfo.endpointName.ifBlank { "Rider" }
            pendingEndpointNames[endpointId] = remoteName
            Log.i(TAG, "Auto-accepting P2P_STAR connection from $remoteName ($endpointId)")

            if (activeRole == IntercomRole.MEMBER_RIDER) {
                _networkState.update {
                    it.copy(
                        status = ConnectionStatus.CONNECTING,
                        statusMessage = "Menyambung ke Road Captain ($remoteName)…",
                        errorMessage = null
                    )
                }
            }

            connectionsClient.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { e ->
                    Log.w(TAG, "Failed to accept connection from $endpointId: ${e.message}")
                    if (activeRole == IntercomRole.MEMBER_RIDER) {
                        handleUnexpectedFailure("Gagal menerima koneksi: ${e.localizedMessage}")
                    }
                }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val remoteName = pendingEndpointNames.remove(endpointId) ?: "Rider"
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    hasConnectedOnceInSession = true
                    reconnectJob?.cancel()
                    reconnectAttempts = 0

                    if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN) {
                        onHostRiderConnected(endpointId, remoteName)
                    } else if (activeRole == IntercomRole.MEMBER_RIDER) {
                        onMemberConnectedToHost(endpointId, remoteName)
                    }
                }

                ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> {
                    Log.w(TAG, "Connection rejected by $remoteName")
                    if (activeRole == IntercomRole.MEMBER_RIDER && connectedHostEndpointId == null) {
                        handleUnexpectedFailure("Koneksi ditolak oleh $remoteName")
                    }
                }

                else -> {
                    Log.w(TAG, "Connection error (${result.status.statusCode}) with $remoteName")
                    if (activeRole == IntercomRole.MEMBER_RIDER && connectedHostEndpointId == null) {
                        handleUnexpectedFailure("Gagal tersambung (${result.status.statusCode})")
                    }
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN) {
                onHostRiderDisconnected(endpointId)
            } else if (activeRole == IntercomRole.MEMBER_RIDER) {
                onMemberDisconnectedFromHost(endpointId)
            }
        }

        override fun onBandwidthChanged(endpointId: String, bandwidthInfo: BandwidthInfo) {
            val quality = when (bandwidthInfo.quality) {
                BandwidthInfo.Quality.HIGH -> SignalQuality.HIGH
                BandwidthInfo.Quality.MEDIUM -> SignalQuality.MEDIUM
                BandwidthInfo.Quality.LOW -> SignalQuality.LOW
                else -> SignalQuality.MEDIUM
            }

            if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN) {
                val current = hostConnectedRiders[endpointId] ?: return
                hostConnectedRiders[endpointId] = current.copy(signalQuality = quality)
                publishHostState()
                notifyAggregateBandwidthChanged()
            } else if (activeRole == IntercomRole.MEMBER_RIDER && endpointId == connectedHostEndpointId) {
                _networkState.update { snapshot ->
                    snapshot.copy(
                        riders = snapshot.riders.map { rider ->
                            if (rider.isHost) rider.copy(signalQuality = quality) else rider
                        },
                        aggregateBandwidth = quality
                    )
                }
                onBandwidthQualityChanged(quality)
            }
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (!shouldAutoReconnect.get()) return
            if (info.serviceId != activeServiceId) return
            if (connectedHostEndpointId != null) return

            val hostName = info.endpointName.ifBlank { "Road Captain" }
            Log.i(TAG, "Road Captain found: $hostName ($endpointId), requesting connection")
            pendingEndpointNames[endpointId] = hostName

            _networkState.update {
                it.copy(
                    status = ConnectionStatus.CONNECTING,
                    statusMessage = "Menemukan Room $hostName, bergabung…",
                    errorMessage = null
                )
            }

            connectionsClient.requestConnection(
                activeLocalName,
                endpointId,
                connectionLifecycleCallback
            ).addOnFailureListener { e ->
                Log.w(TAG, "requestConnection failed for $endpointId: ${e.message}")
                if (shouldAutoReconnect.get() && connectedHostEndpointId == null) {
                    scheduleAutoReconnect("Gagal menghubungi $hostName")
                }
            }
        }

        override fun onEndpointLost(endpointId: String) {
            pendingEndpointNames.remove(endpointId)
        }
    }

    fun getTxDroppedCount(): Long = txDroppedCount.get()

    fun getAggregateBandwidth(): SignalQuality = _networkState.value.aggregateBandwidth

    fun setRiderProfile(role: RiderRole, motorName: String) {
        activeRiderRole = role
        activeMotorName = motorName.trim().take(32)
        if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN && hostConnectedRiders.isNotEmpty()) {
            publishHostState()
            broadcastRosterToAllRiders()
        }
    }

    fun startAsHost(localName: String, roomPin: String = "", riderRole: RiderRole = RiderRole.KETUA, motorName: String = "") {
        disconnectInternal(resetState = false)
        txDroppedCount.set(0L)
        activeRole = IntercomRole.HOST_ROAD_CAPTAIN
        activeLocalName = localName.ifBlank { defaultDeviceDisplayName() }
        activeRiderRole = riderRole
        activeMotorName = motorName.trim().take(32)
        activeServiceId = if (IntercomPacketProtocol.isValidPin(roomPin)) {
            IntercomPacketProtocol.buildServiceId(roomPin)
        } else {
            SERVICE_ID
        }
        hasConnectedOnceInSession = false
        shouldAutoReconnect.set(true)
        reconnectAttempts = 0
        nextSenderIdCounter.set(1)

        val radioIssue = checkRadioAvailability()
        if (radioIssue != null) {
            failSessionFatally(radioIssue)
            return
        }
        startAdvertisingInternal()
    }

    fun startAsMember(localName: String, roomPin: String = "", riderRole: RiderRole = RiderRole.RIDER, motorName: String = "") {
        disconnectInternal(resetState = false)
        txDroppedCount.set(0L)
        activeRole = IntercomRole.MEMBER_RIDER
        activeLocalName = localName.ifBlank { defaultDeviceDisplayName() }
        activeRiderRole = riderRole
        activeMotorName = motorName.trim().take(32)
        activeServiceId = if (IntercomPacketProtocol.isValidPin(roomPin)) {
            IntercomPacketProtocol.buildServiceId(roomPin)
        } else {
            SERVICE_ID
        }
        hasConnectedOnceInSession = false
        shouldAutoReconnect.set(true)
        reconnectAttempts = 0

        val radioIssue = checkRadioAvailability()
        if (radioIssue != null) {
            failSessionFatally(radioIssue)
            return
        }
        startDiscoveryInternal()
    }

    /**
     * Broadcasts a compact 0x02 JSON Control/Signal/SOS packet to the group.
     */
    fun sendControlAlert(alert: ControlAlert) {
        val packet = IntercomPacketProtocol.buildControlPacket(
            alert.copy(
                senderName = activeLocalName,
                role = activeRiderRole.code,
                timestampMs = System.currentTimeMillis()
            )
        )
        when (activeRole) {
            IntercomRole.HOST_ROAD_CAPTAIN -> {
                val targets = hostConnectedRiders.keys.toList()
                if (targets.isNotEmpty()) {
                    connectionsClient.sendPayload(targets, Payload.fromBytes(packet))
                }
            }

            IntercomRole.MEMBER_RIDER -> {
                val hostId = connectedHostEndpointId ?: return
                connectionsClient.sendPayload(hostId, Payload.fromBytes(packet))
            }

            IntercomRole.NONE -> Unit
        }
    }

    /**
     * Strictly non-blocking outbound audio enqueue (capacity = 2, DROP_OLDEST per endpoint).
     * Decouples the `AudioRecord` capture loop completely from Nearby `sendPayload()`.
     */
    fun sendAudioPacket(packetBytes: ByteArray) {
        when (activeRole) {
            IntercomRole.HOST_ROAD_CAPTAIN -> {
                if (hostConnectedRiders.isEmpty()) return
                if (lastRelayedSpeakerId != IntercomPacketProtocol.HOST_SENDER_ID) {
                    lastRelayedSpeakerId = IntercomPacketProtocol.HOST_SENDER_ID
                    broadcastSpeakerNotice(
                        senderId = IntercomPacketProtocol.HOST_SENDER_ID,
                        excludeEndpointId = null
                    )
                }
                for (endpointId in hostConnectedRiders.keys) {
                    getOrCreateAudioSender(endpointId).enqueueDropOldest(packetBytes)
                }
            }

            IntercomRole.MEMBER_RIDER -> {
                val hostId = connectedHostEndpointId ?: return
                getOrCreateAudioSender(hostId).enqueueDropOldest(packetBytes)
            }

            IntercomRole.NONE -> Unit
        }
    }

    /**
     * Broadcasts a compact 0x03 GPS telemetry JSON packet strictly throttled to at most once
     * every 2 seconds (measured via `SystemClock.elapsedRealtime()`) so 0x01 audio stays prioritized.
     */
    fun sendGpsTelemetry(location: RiderLocation) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val sosChanged = location.isSos != lastGpsSosState
        if (!sosChanged && lastGpsSentElapsedMs > 0L && (nowElapsed - lastGpsSentElapsedMs) < GPS_SEND_INTERVAL_MS) {
            return
        }

        val hasTargets = when (activeRole) {
            IntercomRole.HOST_ROAD_CAPTAIN -> hostConnectedRiders.isNotEmpty()
            IntercomRole.MEMBER_RIDER -> connectedHostEndpointId != null
            IntercomRole.NONE -> false
        }
        if (!hasTargets) return

        val canonicalId = when (activeRole) {
            IntercomRole.HOST_ROAD_CAPTAIN -> "rider_${IntercomPacketProtocol.HOST_SENDER_ID}"
            IntercomRole.MEMBER_RIDER -> "rider_$memberLocalSenderId"
            IntercomRole.NONE -> return
        }
        val stampedLocation = location.copy(
            id = canonicalId,
            name = activeLocalName,
            role = activeRiderRole.code,
            motorName = activeMotorName,
            lastUpdatedMs = System.currentTimeMillis()
        )
        val packet = IntercomPacketProtocol.buildGpsPacket(stampedLocation)

        lastGpsSentElapsedMs = nowElapsed
        lastGpsSosState = location.isSos

        when (activeRole) {
            IntercomRole.HOST_ROAD_CAPTAIN -> {
                val targets = hostConnectedRiders.keys.toList()
                if (targets.isNotEmpty()) {
                    connectionsClient.sendPayload(targets, Payload.fromBytes(packet))
                }
            }

            IntercomRole.MEMBER_RIDER -> {
                val hostId = connectedHostEndpointId ?: return
                connectionsClient.sendPayload(hostId, Payload.fromBytes(packet))
            }

            IntercomRole.NONE -> Unit
        }
    }

    fun pruneExpiredLocations(nowMs: Long = System.currentTimeMillis()) {
        val iterator = remoteLocationsMap.entries.iterator()
        var removedAny = false
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.isExpired(nowMs)) {
                iterator.remove()
                removedAny = true
            }
        }
        if (removedAny) {
            publishRemoteLocations()
        }
    }

    fun disconnect(userInitiated: Boolean = true) {
        if (userInitiated) {
            shouldAutoReconnect.set(false)
        }
        disconnectInternal(resetState = true)
    }

    fun release() {
        shouldAutoReconnect.set(false)
        disconnectInternal(resetState = true)
        scope.cancel()
        ioScope.cancel()
    }

    private fun getOrCreateAudioSender(endpointId: String): EndpointAudioSender {
        return endpointAudioSenders.computeIfAbsent(endpointId) { id ->
            EndpointAudioSender(id)
        }
    }

    private fun stopAllEndpointSenders() {
        for ((_, sender) in endpointAudioSenders) {
            sender.stop()
        }
        endpointAudioSenders.clear()
    }

    private fun removeEndpointSender(endpointId: String) {
        endpointAudioSenders.remove(endpointId)?.stop()
    }

    private suspend fun sendSinglePacketAwaiting(endpointId: String, packetBytes: ByteArray) {
        withTimeoutOrNull(SEND_PAYLOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine<Unit> { cont ->
                try {
                    val task = connectionsClient.sendPayload(endpointId, Payload.fromBytes(packetBytes))
                    task.addOnCompleteListener {
                        if (cont.isActive) cont.resume(Unit)
                    }
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }
    }

    private fun broadcastSpeakerNotice(senderId: Int, excludeEndpointId: String?) {
        val targets = hostConnectedRiders.keys.filter { it != excludeEndpointId }
        if (targets.isEmpty()) return
        val notice = IntercomPacketProtocol.buildSpeakerNoticePacket(senderId)
        connectionsClient.sendPayload(targets, Payload.fromBytes(notice))
    }

    private fun computeHostAggregateBandwidth(): SignalQuality {
        if (hostConnectedRiders.isEmpty()) return SignalQuality.NONE
        var worst = SignalQuality.HIGH
        for (rider in hostConnectedRiders.values) {
            when (rider.signalQuality) {
                SignalQuality.LOW -> return SignalQuality.LOW
                SignalQuality.MEDIUM -> worst = SignalQuality.MEDIUM
                SignalQuality.NONE -> Unit
                SignalQuality.HIGH -> Unit
            }
        }
        return worst
    }

    private fun notifyAggregateBandwidthChanged() {
        val quality = computeHostAggregateBandwidth()
        _networkState.update { it.copy(aggregateBandwidth = quality) }
        onBandwidthQualityChanged(quality)
    }

    private fun onHostRiderConnected(endpointId: String, riderName: String) {
        val senderId = allocateSenderId()
        val rider = RiderInfo(
            senderId = senderId,
            endpointId = endpointId,
            displayName = riderName,
            isHost = false,
            isLocalUser = false,
            signalQuality = SignalQuality.HIGH
        )
        hostConnectedRiders[endpointId] = rider
        getOrCreateAudioSender(endpointId)
        Log.i(TAG, "Rider joined group: $riderName (senderId=$senderId, total remote=${hostConnectedRiders.size})")

        // Keep advertising active so Rider #2..#6 can keep joining!
        publishHostState(statusMessage = "$riderName bergabung ke grup")
        notifyAggregateBandwidthChanged()
        broadcastRosterToAllRiders()
        onAudioChannelActiveChanged(true, IntercomPacketProtocol.HOST_SENDER_ID)
    }

    private fun onHostRiderDisconnected(endpointId: String) {
        removeEndpointSender(endpointId)
        val removed = hostConnectedRiders.remove(endpointId) ?: return
        Log.w(TAG, "Rider left group: ${removed.displayName} (senderId=${removed.senderId})")
        val locKey = endpointToRiderLocationKey.remove(endpointId)
        if (locKey != null) {
            remoteLocationsMap.remove(locKey)
        }
        remoteLocationsMap.remove("rider_${removed.senderId}")
        publishRemoteLocations()
        onRemoteRiderRemoved(removed.senderId)

        if (!shouldAutoReconnect.get()) return

        if (hostConnectedRiders.isEmpty()) {
            onAudioChannelActiveChanged(false, IntercomPacketProtocol.HOST_SENDER_ID)
            _networkState.update {
                it.copy(
                    status = ConnectionStatus.ADVERTISING,
                    isAdvertisingOpen = isAdvertisingActive.get(),
                    riders = listOf(buildLocalHostRider()),
                    aggregateBandwidth = SignalQuality.NONE,
                    statusMessage = "${removed.displayName} terputus • Room tetap terbuka menunggu rider…"
                )
            }
            onBandwidthQualityChanged(SignalQuality.NONE)
        } else {
            publishHostState(statusMessage = "${removed.displayName} keluar dari grup")
            notifyAggregateBandwidthChanged()
            broadcastRosterToAllRiders()
        }
    }

    private fun onMemberConnectedToHost(endpointId: String, hostName: String) {
        connectedHostEndpointId = endpointId
        memberHostName = hostName
        memberActiveSpeakerId = IntercomPacketProtocol.HOST_SENDER_ID
        getOrCreateAudioSender(endpointId)
        connectionsClient.stopDiscovery()
        Log.i(TAG, "Member connected to Road Captain: $hostName ($endpointId)")

        val initialRiders = listOf(
            RiderInfo(
                senderId = IntercomPacketProtocol.HOST_SENDER_ID,
                endpointId = endpointId,
                displayName = hostName,
                isHost = true,
                isLocalUser = false,
                signalQuality = SignalQuality.HIGH
            ),
            RiderInfo(
                senderId = memberLocalSenderId,
                endpointId = "LOCAL_MEMBER",
                displayName = activeLocalName,
                isHost = false,
                isLocalUser = true,
                signalQuality = SignalQuality.HIGH
            )
        )

        _networkState.update {
            it.copy(
                role = IntercomRole.MEMBER_RIDER,
                status = ConnectionStatus.CONNECTED,
                localSenderId = memberLocalSenderId,
                isAdvertisingOpen = false,
                riders = initialRiders,
                reconnectAttempt = 0,
                connectedSinceMs = it.connectedSinceMs ?: System.currentTimeMillis(),
                statusMessage = "Terhubung ke grup $hostName",
                errorMessage = null,
                aggregateBandwidth = SignalQuality.HIGH
            )
        }
        onBandwidthQualityChanged(SignalQuality.HIGH)
        onAudioChannelActiveChanged(true, memberLocalSenderId)
    }

    private fun onMemberDisconnectedFromHost(endpointId: String) {
        if (connectedHostEndpointId != endpointId) return
        removeEndpointSender(endpointId)
        connectedHostEndpointId = null
        onBandwidthQualityChanged(SignalQuality.NONE)
        onAudioChannelActiveChanged(false, memberLocalSenderId)

        if (shouldAutoReconnect.get()) {
            scheduleAutoReconnect("Koneksi ke Road Captain ($memberHostName) terputus")
        } else {
            _networkState.value = NetworkSnapshot()
        }
    }

    /**
     * Handles incoming 0x01 BYTES audio packet (strict 3-byte header `[0x01, seqHi, seqLo]`):
     * - On Host: enqueues into local playback jitter buffer AND non-blocking Smart Relay
     *   queues (`capacity = 2, DROP_OLDEST`) for every other rider (excluding original sender).
     * - On Member: enqueues straight into local playback jitter buffer using `memberActiveSpeakerId`.
     */
    private fun handleIncomingAudioBytes(senderEndpointId: String, bytes: ByteArray) {
        if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN) {
            val senderInfo = hostConnectedRiders[senderEndpointId] ?: return
            val canonicalSenderId = senderInfo.senderId

            // 1. Local playback on Host (non-blocking enqueue into 4-frame jitter buffer)
            onIncomingAudioPacket(canonicalSenderId, bytes)

            // 2. Smart Relay (Mix-Minus) via per-rider non-blocking DROP_OLDEST queues (capacity=2)
            val relayTargets = hostConnectedRiders.keys.filter { it != senderEndpointId }
            if (relayTargets.isNotEmpty()) {
                if (lastRelayedSpeakerId != canonicalSenderId) {
                    lastRelayedSpeakerId = canonicalSenderId
                    broadcastSpeakerNotice(canonicalSenderId, excludeEndpointId = senderEndpointId)
                }
                for (targetId in relayTargets) {
                    getOrCreateAudioSender(targetId).enqueueDropOldest(bytes)
                }
            }
        } else if (activeRole == IntercomRole.MEMBER_RIDER) {
            val speakerId = memberActiveSpeakerId
            if (speakerId == memberLocalSenderId) return
            onIncomingAudioPacket(speakerId, bytes)
        }
    }

    private fun handleIncomingControlBytes(senderEndpointId: String, bytes: ByteArray) {
        // Lightweight speaker notice for Member speaking indicators
        val speakerSid = IntercomPacketProtocol.parseSpeakerNoticeSenderId(bytes)
        if (speakerSid != null) {
            if (activeRole == IntercomRole.MEMBER_RIDER) {
                memberActiveSpeakerId = speakerSid
            }
            return
        }

        val parsed = IntercomPacketProtocol.parseControlPacket(bytes) ?: return
        if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN) {
            val senderInfo = hostConnectedRiders[senderEndpointId]
            val canonical = if (senderInfo != null && senderInfo.displayName.isNotBlank()) {
                parsed.copy(senderName = senderInfo.displayName)
            } else {
                parsed
            }
            onIncomingControlAlert(canonical)

            val relayTargets = hostConnectedRiders.keys.filter { it != senderEndpointId }
            if (relayTargets.isNotEmpty()) {
                val relayedPacket = IntercomPacketProtocol.buildControlPacket(canonical)
                connectionsClient.sendPayload(relayTargets, Payload.fromBytes(relayedPacket))
            }
        } else if (activeRole == IntercomRole.MEMBER_RIDER) {
            onIncomingControlAlert(parsed)
        }
    }

    private fun handleIncomingRosterBytes(bytes: ByteArray) {
        if (activeRole != IntercomRole.MEMBER_RIDER) return
        val parsedRiders = IntercomPacketProtocol.parseRosterPacket(bytes, activeLocalName)
        if (parsedRiders.isEmpty()) return

        val me = parsedRiders.firstOrNull { it.isLocalUser }
        if (me != null && me.senderId != memberLocalSenderId) {
            memberLocalSenderId = me.senderId
            onAudioChannelActiveChanged(true, memberLocalSenderId)
        }

        _networkState.update { current ->
            val currentHostSignal = current.riders.firstOrNull { it.isHost }?.signalQuality
                ?: SignalQuality.HIGH
            current.copy(
                localSenderId = memberLocalSenderId,
                riders = parsedRiders.map { rider ->
                    if (rider.isHost) rider.copy(signalQuality = currentHostSignal) else rider
                }
            )
        }
    }

    private fun handleIncomingGpsBytes(senderEndpointId: String, bytes: ByteArray) {
        val parsed = IntercomPacketProtocol.parseGpsPacket(bytes) ?: return
        val nowMs = System.currentTimeMillis()

        if (activeRole == IntercomRole.HOST_ROAD_CAPTAIN) {
            val senderInfo = hostConnectedRiders[senderEndpointId] ?: return
            val canonicalId = "rider_${senderInfo.senderId}"
            val parsedRole = RiderRole.fromCode(parsed.role)
            if (senderInfo.riderRole != parsedRole) {
                hostConnectedRiders[senderEndpointId] = senderInfo.copy(riderRole = parsedRole)
                publishHostState()
                broadcastRosterToAllRiders()
            }
            val stamped = parsed.copy(
                id = canonicalId,
                name = senderInfo.displayName.ifBlank { parsed.name },
                role = parsedRole.code,
                lastUpdatedMs = nowMs
            )
            endpointToRiderLocationKey[senderEndpointId] = canonicalId
            remoteLocationsMap[canonicalId] = stamped
            pruneExpiredLocations(nowMs)
            publishRemoteLocations()

            val relayTargets = hostConnectedRiders.keys.filter { it != senderEndpointId }
            if (relayTargets.isNotEmpty()) {
                val relayedPacket = IntercomPacketProtocol.buildGpsPacket(stamped)
                connectionsClient.sendPayload(relayTargets, Payload.fromBytes(relayedPacket))
            }
        } else if (activeRole == IntercomRole.MEMBER_RIDER) {
            val localCanonicalId = "rider_$memberLocalSenderId"
            if (parsed.id == localCanonicalId) return
            remoteLocationsMap[parsed.id] = parsed.copy(lastUpdatedMs = nowMs)
            pruneExpiredLocations(nowMs)
            publishRemoteLocations()
        }
    }

    private fun publishRemoteLocations() {
        _networkState.update { current ->
            current.copy(remoteRiderLocations = remoteLocationsMap.toMap())
        }
    }

    private fun broadcastRosterToAllRiders() {
        val targets = hostConnectedRiders.keys.toList()
        if (targets.isEmpty()) return
        val fullRoster = buildHostFullRoster()
        val rosterPacket = IntercomPacketProtocol.buildRosterPacket(fullRoster)
        connectionsClient.sendPayload(targets, Payload.fromBytes(rosterPacket))
    }

    private fun publishHostState(statusMessage: String? = null) {
        val roster = buildHostFullRoster()
        val aggBw = computeHostAggregateBandwidth()
        _networkState.update { current ->
            current.copy(
                role = IntercomRole.HOST_ROAD_CAPTAIN,
                status = if (hostConnectedRiders.isNotEmpty()) ConnectionStatus.CONNECTED else ConnectionStatus.ADVERTISING,
                localSenderId = IntercomPacketProtocol.HOST_SENDER_ID,
                isAdvertisingOpen = isAdvertisingActive.get(),
                riders = roster,
                reconnectAttempt = 0,
                connectedSinceMs = if (hostConnectedRiders.isNotEmpty()) {
                    current.connectedSinceMs ?: System.currentTimeMillis()
                } else {
                    null
                },
                statusMessage = statusMessage ?: current.statusMessage,
                errorMessage = null,
                aggregateBandwidth = aggBw
            )
        }
    }

    private fun buildHostFullRoster(): List<RiderInfo> {
        val remotes = hostConnectedRiders.values.sortedBy { it.senderId }
        return listOf(buildLocalHostRider()) + remotes
    }

    private fun buildLocalHostRider(): RiderInfo = RiderInfo(
        senderId = IntercomPacketProtocol.HOST_SENDER_ID,
        endpointId = "HOST_LOCAL",
        displayName = activeLocalName,
        riderRole = activeRiderRole,
        isHost = true,
        isLocalUser = true,
        signalQuality = SignalQuality.HIGH
    )

    private fun allocateSenderId(): Int {
        val used = hostConnectedRiders.values.map { it.senderId }.toSet()
        for (attempt in 0 until 250) {
            val candidate = ((nextSenderIdCounter.getAndIncrement() - 1) % 250) + 1
            if (candidate !in used) return candidate
        }
        return 1
    }

    private fun startAdvertisingInternal() {
        if (!shouldAutoReconnect.get()) return
        val options = AdvertisingOptions.Builder()
            .setStrategy(strategy)
            .build()

        _networkState.update {
            it.copy(
                role = IntercomRole.HOST_ROAD_CAPTAIN,
                status = if (reconnectAttempts > 0) ConnectionStatus.RECONNECTING else ConnectionStatus.ADVERTISING,
                localSenderId = IntercomPacketProtocol.HOST_SENDER_ID,
                isAdvertisingOpen = false,
                riders = listOf(buildLocalHostRider()),
                reconnectAttempt = reconnectAttempts,
                statusMessage = if (reconnectAttempts > 0) {
                    "Membuka ulang Room Road Captain (Percobaan #$reconnectAttempts)…"
                } else {
                    "Room Grup Aktif • Menunggu rider lain bergabung…"
                },
                errorMessage = null,
                aggregateBandwidth = SignalQuality.NONE
            )
        }

        connectionsClient.startAdvertising(
            activeLocalName,
            activeServiceId,
            connectionLifecycleCallback,
            options
        ).addOnSuccessListener {
            isAdvertisingActive.set(true)
            Log.i(TAG, "P2P_STAR Advertising started as Host '$activeLocalName' (serviceId=$activeServiceId)")
            _networkState.update { it.copy(isAdvertisingOpen = true) }
        }.addOnFailureListener { e ->
            isAdvertisingActive.set(false)
            handleNearbyStartFailure(prefix = "Gagal membuka Room Grup", error = e)
        }
    }

    private fun startDiscoveryInternal() {
        if (!shouldAutoReconnect.get()) return
        val options = DiscoveryOptions.Builder()
            .setStrategy(strategy)
            .build()

        _networkState.update {
            it.copy(
                role = IntercomRole.MEMBER_RIDER,
                status = if (reconnectAttempts > 0) ConnectionStatus.RECONNECTING else ConnectionStatus.DISCOVERING,
                isAdvertisingOpen = false,
                riders = emptyList(),
                reconnectAttempt = reconnectAttempts,
                statusMessage = if (reconnectAttempts > 0) {
                    "Mencari ulang Road Captain (Percobaan #$reconnectAttempts)…"
                } else {
                    "Mencari Room Road Captain di sekitar…"
                },
                errorMessage = null,
                aggregateBandwidth = SignalQuality.NONE
            )
        }

        connectionsClient.startDiscovery(
            activeServiceId,
            endpointDiscoveryCallback,
            options
        ).addOnSuccessListener {
            Log.i(TAG, "P2P_STAR Discovery started for SERVICE_ID=$activeServiceId")
        }.addOnFailureListener { e ->
            handleNearbyStartFailure(prefix = "Gagal mencari Road Captain", error = e)
        }
    }

    private fun handleNearbyStartFailure(prefix: String, error: Exception) {
        val statusCode = (error as? ApiException)?.statusCode
        Log.w(TAG, "$prefix (statusCode=$statusCode): ${error.message}")

        val friendlyReason = "$prefix: ${friendlyNearbyError(error, statusCode)}"
        val isNonRetryableRadioOrPermissionError = statusCode == ConnectionsStatusCodes.STATUS_RADIO_ERROR ||
            statusCode == STATUS_MISSING_PERMISSION ||
            statusCode == ConnectionsStatusCodes.API_CONNECTION_FAILED_ALREADY_IN_USE

        if (isNonRetryableRadioOrPermissionError) {
            failSessionFatally(friendlyReason)
            return
        }

        if (!hasConnectedOnceInSession && reconnectAttempts >= MAX_STARTUP_RETRIES) {
            failSessionFatally(friendlyReason)
            return
        }

        handleUnexpectedFailure(friendlyReason)
    }

    private fun checkRadioAvailability(): String? {
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = btManager?.adapter
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

        val hasBluetoothHardware = btAdapter != null
        val isBluetoothOn = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)
        val isWifiOn = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)

        return when {
            !hasBluetoothHardware && !isWifiOn -> {
                "Radio Bluetooth & Wi-Fi P2P tidak tersedia di perangkat ini (mis. emulator). Uji langsung di HP Android fisik."
            }

            hasBluetoothHardware && !isBluetoothOn && !isWifiOn -> {
                "Bluetooth dan Wi-Fi belum aktif. Nyalakan keduanya agar interkom grup offline bisa terhubung."
            }

            hasBluetoothHardware && !isBluetoothOn -> {
                "Bluetooth belum menyala. Aktifkan Bluetooth lalu coba lagi."
            }

            !hasBluetoothHardware -> {
                "Perangkat ini tidak memiliki hardware Bluetooth untuk Nearby Connections. Uji langsung di HP Android fisik."
            }

            else -> null
        }
    }

    private fun failSessionFatally(errorMessage: String) {
        shouldAutoReconnect.set(false)
        isAdvertisingActive.set(false)
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempts = 0
        hasConnectedOnceInSession = false
        stopAllEndpointSenders()

        runCatching {
            connectionsClient.stopAdvertising()
            connectionsClient.stopDiscovery()
            connectionsClient.stopAllEndpoints()
        }

        activeRole = IntercomRole.NONE
        _networkState.value = NetworkSnapshot(
            role = IntercomRole.NONE,
            status = ConnectionStatus.IDLE,
            errorMessage = errorMessage
        )
        onBandwidthQualityChanged(SignalQuality.NONE)
        onFatalSessionError(errorMessage)
    }

    private fun handleUnexpectedFailure(reason: String) {
        if (shouldAutoReconnect.get()) {
            scheduleAutoReconnect(reason)
        } else {
            _networkState.update {
                it.copy(
                    status = ConnectionStatus.IDLE,
                    errorMessage = reason
                )
            }
        }
    }

    private fun scheduleAutoReconnect(reason: String) {
        reconnectJob?.cancel()
        reconnectAttempts += 1
        val delayMs = (BASE_RECONNECT_DELAY_MS * reconnectAttempts).coerceAtMost(MAX_RECONNECT_DELAY_MS)
        stopAllEndpointSenders()

        _networkState.update {
            it.copy(
                status = ConnectionStatus.RECONNECTING,
                riders = emptyList(),
                connectedSinceMs = null,
                reconnectAttempt = reconnectAttempts,
                statusMessage = "$reason • Menyambung ulang otomatis…",
                errorMessage = null,
                aggregateBandwidth = SignalQuality.NONE
            )
        }

        reconnectJob = scope.launch {
            runCatching {
                connectionsClient.stopAdvertising()
                connectionsClient.stopDiscovery()
                connectionsClient.stopAllEndpoints()
            }
            isAdvertisingActive.set(false)
            delay(delayMs)
            if (!shouldAutoReconnect.get()) return@launch

            when (activeRole) {
                IntercomRole.HOST_ROAD_CAPTAIN -> startAdvertisingInternal()
                IntercomRole.MEMBER_RIDER -> startDiscoveryInternal()
                IntercomRole.NONE -> Unit
            }
        }
    }

    private fun disconnectInternal(resetState: Boolean) {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempts = 0
        hasConnectedOnceInSession = false
        isAdvertisingActive.set(false)
        stopAllEndpointSenders()

        val previousSenderIds = hostConnectedRiders.values.map { it.senderId }
        hostConnectedRiders.clear()
        pendingEndpointNames.clear()
        remoteLocationsMap.clear()
        endpointToRiderLocationKey.clear()
        lastGpsSentElapsedMs = 0L
        lastGpsSosState = false
        lastRelayedSpeakerId = -1
        memberActiveSpeakerId = IntercomPacketProtocol.HOST_SENDER_ID
        connectedHostEndpointId = null

        runCatching {
            connectionsClient.stopAdvertising()
            connectionsClient.stopDiscovery()
            connectionsClient.stopAllEndpoints()
        }

        previousSenderIds.forEach { onRemoteRiderRemoved(it) }
        onBandwidthQualityChanged(SignalQuality.NONE)
        onAudioChannelActiveChanged(false, IntercomPacketProtocol.HOST_SENDER_ID)

        if (resetState) {
            activeRole = IntercomRole.NONE
            _networkState.value = NetworkSnapshot()
        }
    }

    private fun friendlyNearbyError(error: Exception, statusCode: Int?): String {
        val msg = error.localizedMessage.orEmpty()
        return when {
            statusCode == ConnectionsStatusCodes.STATUS_RADIO_ERROR ||
                msg.contains("8007") ||
                msg.contains("STATUS_RADIO_ERROR") -> {
                "Radio Bluetooth/Wi-Fi tidak merespons (kode 8007). Pastikan Bluetooth & Wi-Fi menyala di perangkat fisik."
            }

            statusCode == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING ||
                msg.contains("8001") -> "Sesi sebelumnya masih aktif, memuat ulang…"

            statusCode == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING ||
                msg.contains("8002") -> "Pencarian sedang berjalan…"

            statusCode == STATUS_MISSING_PERMISSION ||
                msg.contains("8034") ||
                msg.contains("MISSING_PERMISSION") -> "Izin Bluetooth/Wi-Fi belum lengkap."

            else -> msg.ifBlank { "Pastikan Bluetooth & Wi-Fi menyala." }
        }
    }
}
