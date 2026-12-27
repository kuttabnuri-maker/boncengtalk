package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.network.ConnectionStatus
import com.example.network.IntercomPacketProtocol
import com.example.network.IntercomRole
import com.example.network.IntercomUiState
import com.example.network.TalkMode
import com.example.ui.components.AudioRouteSelectorCard
import com.example.ui.components.CockpitStatusHeader
import com.example.ui.components.ConnectedRidersCard
import com.example.ui.components.GiantVoiceControlButton
import com.example.ui.components.HostQrPinDialog
import com.example.ui.components.QuickSignalsPanel
import com.example.ui.components.RadarPulseVisual
import com.example.ui.components.SosHoldButton
import com.example.ui.components.TalkModeToggleBar
import com.example.ui.permissions.PermissionGuideCard
import com.example.ui.permissions.rememberIntercomPermissionController
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.BoncengerCyanContainer
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldContainer
import com.example.ui.theme.MuteCrimson
import com.example.ui.theme.MuteCrimsonContainer
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.RiderAmberContainer
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay

@Composable
fun IntercomScreen(
    viewModel: IntercomViewModel,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var pendingRoleAction by remember { mutableStateOf<IntercomRole?>(null) }
    var pendingMemberPin by remember { mutableStateOf<String?>(null) }
    var memberPinInput by remember { mutableStateOf("") }
    var showHostQrDialog by remember { mutableStateOf(false) }
    var isIgnoringBatteryOpt by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }

    // Re-check battery optimization status whenever returning from system settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = isBatteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionController = rememberIntercomPermissionController(
        onAllCriticalGranted = {
            viewModel.refreshAudioDevices()
            when (pendingRoleAction) {
                IntercomRole.HOST_ROAD_CAPTAIN -> viewModel.startAsHost(uiState.roomPin)
                IntercomRole.MEMBER_RIDER -> {
                    val pin = pendingMemberPin ?: uiState.roomPin
                    viewModel.startAsMember(pin)
                }
                else -> Unit
            }
            pendingRoleAction = null
            pendingMemberPin = null
        }
    )

    val triggerRoleStart: (IntercomRole, String?) -> Unit = { role, customPin ->
        val targetPin = customPin ?: uiState.roomPin
        if (permissionController.allCriticalGranted) {
            when (role) {
                IntercomRole.HOST_ROAD_CAPTAIN -> viewModel.startAsHost(targetPin)
                IntercomRole.MEMBER_RIDER -> viewModel.startAsMember(targetPin)
                IntercomRole.NONE -> Unit
            }
        } else {
            pendingRoleAction = role
            pendingMemberPin = targetPin
            permissionController.requestPermissions()
        }
    }

    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val raw = result.contents
        if (!raw.isNullOrBlank()) {
            val extractedPin = IntercomPacketProtocol.parseQrPin(raw)
            if (extractedPin != null) {
                memberPinInput = extractedPin
                triggerRoleStart(IntercomRole.MEMBER_RIDER, extractedPin)
            } else {
                Toast.makeText(
                    context,
                    "QR bukan kode room BoncengTalk yang valid.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val launchQrScanner: () -> Unit = {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Arahkan kamera ke QR Konvoi Host")
            setBeepEnabled(true)
            setOrientationLocked(false)
        }
        qrScanLauncher.launch(options)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchQrScanner()
        } else {
            Toast.makeText(
                context,
                "Izin kamera diperlukan untuk memindai QR Konvoi.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val onScanQrClick: () -> Unit = {
        val hasCam = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCam) {
            launchQrScanner()
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val stage = when (uiState.connectionStatus) {
        ConnectionStatus.IDLE -> KonvoiStage.STANDBY
        ConnectionStatus.CONNECTED -> KonvoiStage.CONNECTED
        else -> KonvoiStage.SEARCHING
    }

    var elapsedSec by remember(uiState.connectedSinceMs) { mutableLongStateOf(0L) }
    LaunchedEffect(uiState.connectedSinceMs) {
        val startMs = uiState.connectedSinceMs ?: return@LaunchedEffect
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }
    val formattedDuration = remember(elapsedSec) {
        val mins = elapsedSec / 60
        val secs = elapsedSec % 60
        String.format("%02d:%02d", mins, secs)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxContentWidth = if (maxWidth >= 680.dp) 820.dp else 600.dp

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = maxContentWidth)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                CockpitStatusHeader(
                    connectionStatus = uiState.connectionStatus,
                    signalQuality = uiState.primarySignalQuality,
                    batteryPercent = uiState.batteryPercent,
                    onScanQrClick = if (stage == KonvoiStage.STANDBY) onScanQrClick else null
                )
            }

            if (!uiState.errorMessage.isNullOrBlank()) {
                item(key = "error_banner") {
                    AnimatedVisibility(visible = true) {
                        RadioErrorBanner(
                            message = uiState.errorMessage.orEmpty(),
                            onDismiss = viewModel::dismissError
                        )
                    }
                }
            }

            if (!permissionController.allCriticalGranted && !uiState.isSessionActive) {
                item(key = "permission_guide") {
                    PermissionGuideCard(controller = permissionController)
                }
            }

            when (stage) {
                KonvoiStage.STANDBY -> {
                    item(key = "rider_identity") {
                        RiderIdentityRow(
                            uiState = uiState,
                            onClick = onOpenSettings
                        )
                    }

                    item(key = "host_card") {
                        HostRoomCard(
                            roomPin = uiState.roomPin,
                            onStartHost = { triggerRoleStart(IntercomRole.HOST_ROAD_CAPTAIN, uiState.roomPin) },
                            onShowQrPin = { showHostQrDialog = true }
                        )
                    }

                    item(key = "member_join_card") {
                        MemberJoinInlineCard(
                            pinInput = memberPinInput,
                            onPinChange = { memberPinInput = IntercomPacketProtocol.sanitizePin(it) },
                            onJoinClick = {
                                if (IntercomPacketProtocol.isValidPin(memberPinInput)) {
                                    triggerRoleStart(IntercomRole.MEMBER_RIDER, memberPinInput)
                                }
                            }
                        )
                    }

                    item(key = "standby_audio_route") {
                        AudioRouteSelectorCard(
                            audioRoute = uiState.audioRoute,
                            onSelectMode = viewModel::selectAudioOutput
                        )
                    }
                }

                KonvoiStage.SEARCHING -> {
                    item(key = "searching_card") {
                        SearchingStatusCard(
                            uiState = uiState,
                            onShowHostQrPin = { showHostQrDialog = true }
                        )
                    }

                    item(key = "searching_audio_route") {
                        AudioRouteSelectorCard(
                            audioRoute = uiState.audioRoute,
                            onSelectMode = viewModel::selectAudioOutput
                        )
                    }

                    item(key = "cancel_search") {
                        OutlinedButton(
                            onClick = viewModel::disconnect,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("cancel_search_button"),
                            shape = MaterialTheme.shapes.large,
                            border = BorderStroke(2.dp, MuteCrimson),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MuteCrimson)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_cancel).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                KonvoiStage.CONNECTED -> {
                    item(key = "roster") {
                        ConnectedRidersCard(
                            riders = uiState.connectedRiders,
                            role = uiState.role,
                            isAdvertisingOpen = uiState.isAdvertisingOpen,
                            formattedDuration = formattedDuration,
                            diagnostics = uiState.audioDiagnostics
                        )
                    }

                    if (!isIgnoringBatteryOpt) {
                        item(key = "battery_opt_reminder") {
                            BatteryOptimizationReminder(
                                onClick = { openBatteryOptimizationSettings(context) }
                            )
                        }
                    }

                    if (uiState.role == IntercomRole.HOST_ROAD_CAPTAIN) {
                        item(key = "connected_qr_button") {
                            OutlinedButton(
                                onClick = { showHostQrDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("connected_show_qr_pin_button"),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.2.dp, RiderAmber)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCode2,
                                    contentDescription = null,
                                    tint = RiderAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${stringResource(R.string.pin_show_qr_button)} • ",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RiderAmber
                                )
                                Text(
                                    text = uiState.roomPin,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                                    color = TextHighContrast,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    item(key = "voice_controls") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TalkModeToggleBar(
                                talkMode = uiState.talkMode,
                                onSelectMode = viewModel::setTalkMode
                            )

                            GiantVoiceControlButton(
                                isMuted = uiState.isMuted,
                                talkMode = uiState.talkMode,
                                isPttPressed = uiState.isPttPressed,
                                isTransmitting = uiState.isTransmitting,
                                micLevel = uiState.micLevel,
                                onToggleMute = viewModel::toggleMute,
                                onPttChanged = viewModel::setPttPressed
                            )

                            if (uiState.talkMode != TalkMode.ALWAYS_ON_VOX) {
                                OutlinedButton(
                                    onClick = viewModel::toggleMute,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("ptt_mute_override_button"),
                                    shape = MaterialTheme.shapes.medium,
                                    border = BorderStroke(1.5.dp, if (uiState.isMuted) LiveEmerald else MuteCrimson)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MicOff,
                                        contentDescription = null,
                                        tint = if (uiState.isMuted) LiveEmerald else MuteCrimson,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (uiState.isMuted) "BUKA KUNCI MUTE" else "KUNCI MUTE MIKROFON",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (uiState.isMuted) LiveEmerald else MuteCrimson
                                    )
                                }
                            }
                        }
                    }

                    item(key = "quick_signals") {
                        QuickSignalsPanel(onSendSignal = viewModel::sendQuickSignal)
                    }

                    item(key = "sos_button") {
                        SosHoldButton(
                            isLocalSosActive = uiState.isLocalSosActive,
                            onTriggerSos = viewModel::triggerSos,
                            onCancelSos = viewModel::cancelSos
                        )
                    }

                    item(key = "connected_audio_route") {
                        AudioRouteSelectorCard(
                            audioRoute = uiState.audioRoute,
                            onSelectMode = viewModel::selectAudioOutput
                        )
                    }

                    item(key = "disconnect_button") {
                        Button(
                            onClick = viewModel::disconnect,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("disconnect_button"),
                            shape = MaterialTheme.shapes.large,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MuteCrimsonContainer,
                                contentColor = MuteCrimson
                            ),
                            border = BorderStroke(2.dp, MuteCrimson)
                        ) {
                            Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_disconnect).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showHostQrDialog) {
        HostQrPinDialog(
            roomPin = uiState.roomPin,
            isEditable = !uiState.isSessionActive,
            onPinChange = viewModel::updateRoomPin,
            onRegeneratePin = viewModel::regenerateRoomPin,
            onStartHost = if (!uiState.isSessionActive) {
                {
                    showHostQrDialog = false
                    triggerRoleStart(IntercomRole.HOST_ROAD_CAPTAIN, uiState.roomPin)
                }
            } else {
                null
            },
            onDismiss = { showHostQrDialog = false }
        )
    }
}

private enum class KonvoiStage {
    STANDBY,
    SEARCHING,
    CONNECTED
}

@Composable
private fun RiderIdentityRow(
    uiState: IntercomUiState,
    onClick: () -> Unit
) {
    val subtitle = buildString {
        append(uiState.riderRole.label)
        if (uiState.motorName.isNotBlank()) {
            append(" · ")
            append(uiState.motorName)
        }
    }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rider_name_pill_button"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(LiveEmeraldContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SportsMotorsports,
                        contentDescription = stringResource(R.string.rider_name_label),
                        tint = LiveEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = uiState.localDeviceName.ifBlank { "Atur Nama Rider" },
                        style = MaterialTheme.typography.titleSmall,
                        color = TextHighContrast,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Ubah profil di Setelan",
                tint = TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun HostRoomCard(
    roomPin: String,
    onStartHost: () -> Unit,
    onShowQrPin: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = RiderAmberContainer,
        border = BorderStroke(1.5.dp, RiderAmber)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onStartHost)
                    .testTag("start_host_button"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(RiderAmber),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Podcasts,
                        contentDescription = stringResource(R.string.role_host_title),
                        tint = OnAccentDark,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Buat Room (Host)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextHighContrast,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "PIN $roomPin · Offline P2P Star",
                        style = MaterialTheme.typography.labelMedium,
                        color = RiderAmber
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = RiderAmber
                )
            }

            OutlinedButton(
                onClick = onShowQrPin,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("standby_show_qr_pin_button"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, RiderAmber.copy(alpha = 0.7f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCode2,
                    contentDescription = null,
                    tint = RiderAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Tampilkan QR & PIN ($roomPin)",
                    style = MaterialTheme.typography.labelLarge,
                    color = RiderAmber
                )
            }
        }
    }
}

@Composable
private fun MemberJoinInlineCard(
    pinInput: String,
    onPinChange: (String) -> Unit,
    onJoinClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = BoncengerCyanContainer,
        border = BorderStroke(1.5.dp, BoncengerCyan)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Gabung Room (Member)",
                style = MaterialTheme.typography.titleMedium,
                color = TextHighContrast,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Masukkan 4 digit PIN atau ketuk ikon Scan QR di kanan atas.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = onPinChange,
                    label = { Text("PIN 4 Digit") },
                    placeholder = { Text("4829") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("member_pin_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BoncengerCyan,
                        unfocusedBorderColor = CockpitSurfaceBorder,
                        focusedContainerColor = CockpitSurfaceElevated,
                        unfocusedContainerColor = CockpitSurfaceElevated,
                        focusedTextColor = TextHighContrast,
                        unfocusedTextColor = TextHighContrast,
                        cursorColor = BoncengerCyan
                    )
                )

                Button(
                    onClick = onJoinClick,
                    enabled = IntercomPacketProtocol.isValidPin(pinInput),
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("start_member_button"),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BoncengerCyan,
                        contentColor = OnAccentDark
                    )
                ) {
                    Text(
                        text = stringResource(R.string.pin_join_button),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchingStatusCard(
    uiState: IntercomUiState,
    onShowHostQrPin: () -> Unit
) {
    val isReconnecting = uiState.connectionStatus == ConnectionStatus.RECONNECTING
    val accentColor = when {
        isReconnecting -> MuteCrimson
        uiState.role == IntercomRole.HOST_ROAD_CAPTAIN -> RiderAmber
        else -> BoncengerCyan
    }
    val radarIcon = when {
        isReconnecting -> Icons.Rounded.Refresh
        uiState.role == IntercomRole.HOST_ROAD_CAPTAIN -> Icons.Rounded.Podcasts
        else -> Icons.Rounded.BluetoothSearching
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RadarPulseVisual(
                accentColor = accentColor,
                icon = radarIcon
            )

            Text(
                text = when (uiState.connectionStatus) {
                    ConnectionStatus.ADVERTISING -> "ROOM TERBUKA • PIN ${uiState.roomPin}"
                    ConnectionStatus.DISCOVERING -> "MENCARI ROOM ${uiState.roomPin}"
                    ConnectionStatus.CONNECTING -> "BERGABUNG KE ROOM…"
                    ConnectionStatus.RECONNECTING -> "MENYAMBUNG ULANG…"
                    else -> "MEMPROSES…"
                },
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = uiState.statusMessage ?: "Pastikan Bluetooth & Wi-Fi aktif di semua HP rider.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            if (uiState.role == IntercomRole.HOST_ROAD_CAPTAIN) {
                Button(
                    onClick = onShowHostQrPin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("searching_show_qr_pin_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RiderAmber,
                        contentColor = OnAccentDark
                    )
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.pin_show_qr_button),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryOptimizationReminder(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("konvoi_battery_opt_reminder"),
        shape = MaterialTheme.shapes.small,
        color = RiderAmberContainer.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, RiderAmber.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BatteryChargingFull,
                contentDescription = "Optimasi baterai",
                tint = RiderAmber,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Izinkan berjalan di latar belakang agar audio tidak terputus saat layar mati.",
                style = MaterialTheme.typography.labelSmall,
                color = TextHighContrast,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Atur",
                style = MaterialTheme.typography.labelSmall,
                color = RiderAmber,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun RadioErrorBanner(
    message: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MuteCrimsonContainer,
        border = BorderStroke(1.5.dp, MuteCrimson)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextHighContrast,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_error_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Tutup pesan error",
                        tint = TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_bluetooth_settings_button"),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, RiderAmber)
                ) {
                    Text(
                        text = "Bluetooth",
                        style = MaterialTheme.typography.labelLarge,
                        color = RiderAmber
                    )
                }

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_WIFI_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_wifi_settings_button"),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, BoncengerCyan)
                ) {
                    Text(
                        text = "Wi-Fi",
                        style = MaterialTheme.typography.labelLarge,
                        color = BoncengerCyan
                    )
                }
            }
        }
    }
}

private fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

fun openBatteryOptimizationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}
