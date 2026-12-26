package com.example.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.network.AudioOutputMode
import com.example.network.ConnectionStatus
import com.example.network.IntercomRole
import com.example.network.IntercomUiState
import com.example.network.QuickSignalCode
import com.example.network.TalkMode
import com.example.ui.components.AudioRouteSelectorCard
import com.example.ui.components.CockpitStatusHeader
import com.example.ui.components.ConnectedRidersCard
import com.example.ui.components.GiantVoiceControlButton
import com.example.ui.components.HostQrPinDialog
import com.example.ui.components.MemberJoinPinDialog
import com.example.ui.components.QuickSignalsPanel
import com.example.ui.components.RadarPulseVisual
import com.example.ui.components.SignalBannerOverlay
import com.example.ui.components.SosAlertDialog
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
import kotlinx.coroutines.delay

@Composable
fun IntercomScreen(
    viewModel: IntercomViewModel,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingRoleAction by remember { mutableStateOf<IntercomRole?>(null) }
    var pendingMemberPin by remember { mutableStateOf<String?>(null) }
    var showHostQrDialog by remember { mutableStateOf(false) }
    var showMemberJoinDialog by remember { mutableStateOf(false) }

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

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val isWideScreen = maxWidth >= 680.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isWideScreen) 920.dp else 600.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CockpitStatusHeader(
                connectionStatus = uiState.connectionStatus,
                signalQuality = uiState.primarySignalQuality,
                batteryPercent = uiState.batteryPercent
            )

            SignalBannerOverlay(
                alert = uiState.activeSignalBanner,
                onDismiss = viewModel::dismissSignalBanner
            )

            AnimatedVisibility(visible = !uiState.errorMessage.isNullOrBlank()) {
                RadioErrorBanner(
                    message = uiState.errorMessage.orEmpty(),
                    onDismiss = viewModel::dismissError
                )
            }

            if (!permissionController.allCriticalGranted && !uiState.isSessionActive) {
                PermissionGuideCard(controller = permissionController)
            }

            AnimatedContent(
                targetState = when (uiState.connectionStatus) {
                    ConnectionStatus.IDLE -> CockpitStage.STANDBY
                    ConnectionStatus.CONNECTED -> CockpitStage.CONNECTED
                    else -> CockpitStage.SEARCHING
                },
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "cockpit_stage"
            ) { stage ->
                when (stage) {
                    CockpitStage.STANDBY -> StandbyCockpitContent(
                        uiState = uiState,
                        onOpenSettings = onOpenSettings,
                        onShowHostQrPin = { showHostQrDialog = true },
                        onStartHost = { triggerRoleStart(IntercomRole.HOST_ROAD_CAPTAIN, uiState.roomPin) },
                        onStartMember = { showMemberJoinDialog = true },
                        onSelectAudioOutput = viewModel::selectAudioOutput
                    )

                    CockpitStage.SEARCHING -> SearchingCockpitContent(
                        uiState = uiState,
                        onShowHostQrPin = { showHostQrDialog = true },
                        onSelectAudioOutput = viewModel::selectAudioOutput,
                        onCancel = viewModel::disconnect
                    )

                    CockpitStage.CONNECTED -> ConnectedCockpitContent(
                        uiState = uiState,
                        isWideScreen = isWideScreen,
                        onToggleMute = viewModel::toggleMute,
                        onTalkModeChange = viewModel::setTalkMode,
                        onPttChanged = viewModel::setPttPressed,
                        onSendSignal = viewModel::sendQuickSignal,
                        onTriggerSos = viewModel::triggerSos,
                        onCancelSos = viewModel::cancelSos,
                        onShowHostQrPin = { showHostQrDialog = true },
                        onOpenSettings = onOpenSettings,
                        onSelectAudioOutput = viewModel::selectAudioOutput,
                        onDisconnect = viewModel::disconnect
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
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

    if (showMemberJoinDialog) {
        MemberJoinPinDialog(
            initialPin = "",
            onJoinWithPin = { enteredPin ->
                showMemberJoinDialog = false
                triggerRoleStart(IntercomRole.MEMBER_RIDER, enteredPin)
            },
            onDismiss = { showMemberJoinDialog = false }
        )
    }

    val activeSos = uiState.activeSosAlert
    if (activeSos != null) {
        SosAlertDialog(
            alert = activeSos,
            onDismiss = viewModel::dismissSosAlert
        )
    }
}

private enum class CockpitStage {
    STANDBY,
    SEARCHING,
    CONNECTED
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

@Composable
private fun StandbyCockpitContent(
    uiState: IntercomUiState,
    onOpenSettings: () -> Unit,
    onShowHostQrPin: () -> Unit,
    onStartHost: () -> Unit,
    onStartMember: () -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Compact tappable Rider Name pill linking cleanly to Setelan tab
        Surface(
            onClick = onOpenSettings,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rider_name_pill_button"),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, CockpitSurfaceBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(LiveEmeraldContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SportsMotorsports,
                            contentDescription = stringResource(R.string.rider_name_label),
                            tint = LiveEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.rider_name_label).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = uiState.localDeviceName.ifBlank { "Atur Nama Rider" },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextHighContrast,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Ubah",
                        style = MaterialTheme.typography.labelMedium,
                        color = LiveEmerald
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Buka Setelan",
                        tint = LiveEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Role Button 1: Host (Road Captain) - P2P_STAR Advertising + Smart Relay
        RoleActionCard(
            title = stringResource(R.string.role_host_title),
            subtitle = stringResource(R.string.role_host_subtitle),
            badge = "HOST • PIN ${uiState.roomPin} • SMART RELAY",
            icon = Icons.Rounded.Podcasts,
            accentColor = RiderAmber,
            containerColor = RiderAmberContainer,
            testTag = "start_host_button",
            onClick = onStartHost
        )

        OutlinedButton(
            onClick = onShowHostQrPin,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("standby_show_qr_pin_button"),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, RiderAmber.copy(alpha = 0.7f))
        ) {
            Icon(
                imageVector = Icons.Rounded.QrCode2,
                contentDescription = stringResource(R.string.pin_show_qr_button),
                tint = RiderAmber,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Atur PIN & QR Room (${uiState.roomPin})",
                style = MaterialTheme.typography.labelLarge,
                color = RiderAmber
            )
        }

        // Role Button 2: Member (Rider) - Join Group via PIN or QR Scan
        RoleActionCard(
            title = stringResource(R.string.role_member_title),
            subtitle = "Masukkan 4 digit PIN atau Scan QR Road Captain",
            badge = "MEMBER • PIN / SCAN QR",
            icon = Icons.Rounded.Groups,
            accentColor = BoncengerCyan,
            containerColor = BoncengerCyanContainer,
            testTag = "start_member_button",
            onClick = onStartMember
        )

        AudioRouteSelectorCard(
            audioRoute = uiState.audioRoute,
            onSelectMode = onSelectAudioOutput
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, CockpitSurfaceBorder.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = "Mode Touring Offline",
                    tint = LiveEmerald,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Grup Touring Offline (3–6 Motor) • Audio low-latency 40ms G.711 µ-Law tanpa paket data atau Hotspot manual.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun RoleActionCard(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accentColor: Color,
    containerColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(114.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(2.dp, accentColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = OnAccentDark,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextHighContrast
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SearchingCockpitContent(
    uiState: IntercomUiState,
    onShowHostQrPin: () -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit,
    onCancel: () -> Unit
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RadarPulseVisual(
                    accentColor = accentColor,
                    icon = radarIcon
                )

                Text(
                    text = when (uiState.connectionStatus) {
                        ConnectionStatus.ADVERTISING -> "ROOM ROAD CAPTAIN TERBUKA"
                        ConnectionStatus.DISCOVERING -> "MENCARI ROAD CAPTAIN"
                        ConnectionStatus.CONNECTING -> "BERGABUNG KE GRUP…"
                        ConnectionStatus.RECONNECTING -> "MENYAMBUNG ULANG OTOMATIS"
                        else -> "MEMPROSES…"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = accentColor,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = uiState.statusMessage ?: "Pastikan Bluetooth & Wi-Fi aktif di semua HP rider.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = CockpitSurfaceElevated
                ) {
                    Text(
                        text = "Nama Rider: ${uiState.localDeviceName} • PIN ${uiState.roomPin}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextHighContrast,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                if (uiState.role == IntercomRole.HOST_ROAD_CAPTAIN) {
                    Button(
                        onClick = onShowHostQrPin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("searching_show_qr_pin_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RiderAmber,
                            contentColor = OnAccentDark
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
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

        AudioRouteSelectorCard(
            audioRoute = uiState.audioRoute,
            onSelectMode = onSelectAudioOutput
        )

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .testTag("cancel_search_button"),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(2.dp, MuteCrimson),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MuteCrimson)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_cancel).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ConnectedCockpitContent(
    uiState: IntercomUiState,
    isWideScreen: Boolean,
    onToggleMute: () -> Unit,
    onTalkModeChange: (TalkMode) -> Unit,
    onPttChanged: (Boolean) -> Unit,
    onSendSignal: (QuickSignalCode) -> Unit,
    onTriggerSos: () -> Unit,
    onCancelSos: () -> Unit,
    onShowHostQrPin: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit,
    onDisconnect: () -> Unit
) {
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

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Multi-Rider Connected Roster ("X Rider Online") with green speaking indicators
        ConnectedRidersCard(
            riders = uiState.connectedRiders,
            role = uiState.role,
            isAdvertisingOpen = uiState.isAdvertisingOpen,
            formattedDuration = formattedDuration
        )

        if (uiState.role == IntercomRole.HOST_ROAD_CAPTAIN) {
            OutlinedButton(
                onClick = onShowHostQrPin,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("connected_show_qr_pin_button"),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.5.dp, RiderAmber)
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCode2,
                    contentDescription = null,
                    tint = RiderAmber,
                    modifier = Modifier.size(20.dp)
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

        if (isWideScreen) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GiantVoiceControlButton(
                        isMuted = uiState.isMuted,
                        talkMode = uiState.talkMode,
                        isPttPressed = uiState.isPttPressed,
                        isTransmitting = uiState.isTransmitting,
                        micLevel = uiState.micLevel,
                        onToggleMute = onToggleMute,
                        onPttChanged = onPttChanged
                    )
                    if (uiState.talkMode != TalkMode.ALWAYS_ON_VOX) {
                        QuickMuteButtonInPtt(
                            isMuted = uiState.isMuted,
                            onToggleMute = onToggleMute
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TalkModeToggleBar(
                        talkMode = uiState.talkMode,
                        onSelectMode = onTalkModeChange
                    )
                    AudioRouteSelectorCard(
                        audioRoute = uiState.audioRoute,
                        onSelectMode = onSelectAudioOutput
                    )
                    VoxStatusShortcutPill(
                        uiState = uiState,
                        onClick = onOpenSettings
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                GiantVoiceControlButton(
                    isMuted = uiState.isMuted,
                    talkMode = uiState.talkMode,
                    isPttPressed = uiState.isPttPressed,
                    isTransmitting = uiState.isTransmitting,
                    micLevel = uiState.micLevel,
                    onToggleMute = onToggleMute,
                    onPttChanged = onPttChanged
                )
            }

            if (uiState.talkMode != TalkMode.ALWAYS_ON_VOX) {
                QuickMuteButtonInPtt(
                    isMuted = uiState.isMuted,
                    onToggleMute = onToggleMute
                )
            }

            TalkModeToggleBar(
                talkMode = uiState.talkMode,
                onSelectMode = onTalkModeChange
            )

            QuickSignalsPanel(onSendSignal = onSendSignal)

            SosHoldButton(
                isLocalSosActive = uiState.isLocalSosActive,
                onTriggerSos = onTriggerSos,
                onCancelSos = onCancelSos
            )

            AudioRouteSelectorCard(
                audioRoute = uiState.audioRoute,
                onSelectMode = onSelectAudioOutput
            )

            VoxStatusShortcutPill(
                uiState = uiState,
                onClick = onOpenSettings
            )
        }

        if (isWideScreen) {
            QuickSignalsPanel(onSendSignal = onSendSignal)
            SosHoldButton(
                isLocalSosActive = uiState.isLocalSosActive,
                onTriggerSos = onTriggerSos,
                onCancelSos = onCancelSos
            )
        }

        Button(
            onClick = onDisconnect,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .testTag("disconnect_button"),
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(
                containerColor = MuteCrimsonContainer,
                contentColor = MuteCrimson
            ),
            border = BorderStroke(2.dp, MuteCrimson)
        ) {
            Icon(
                imageVector = Icons.Rounded.CallEnd,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.action_disconnect).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun QuickMuteButtonInPtt(
    isMuted: Boolean,
    onToggleMute: () -> Unit
) {
    OutlinedButton(
        onClick = onToggleMute,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("ptt_mute_override_button"),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.5.dp, if (isMuted) LiveEmerald else MuteCrimson)
    ) {
        Icon(
            imageVector = Icons.Rounded.MicOff,
            contentDescription = null,
            tint = if (isMuted) LiveEmerald else MuteCrimson,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (isMuted) "BUKA KUNCI MUTE" else "KUNCI MUTE MIKROFON",
            style = MaterialTheme.typography.labelLarge,
            color = if (isMuted) LiveEmerald else MuteCrimson
        )
    }
}

@Composable
private fun VoxStatusShortcutPill(
    uiState: IntercomUiState,
    onClick: () -> Unit
) {
    val accent = when {
        uiState.isMuted -> MuteCrimson
        uiState.isTransmitting -> LiveEmerald
        else -> TextSecondary
    }
    val statusText = when {
        uiState.isMuted -> stringResource(R.string.vox_muted)
        uiState.isTransmitting -> stringResource(R.string.vox_transmitting)
        uiState.talkMode == TalkMode.PUSH_TO_TALK -> stringResource(R.string.vox_ptt_idle)
        uiState.talkMode == TalkMode.PTT_TOGGLE -> "Ketuk tombol untuk mulai bicara"
        else -> stringResource(R.string.vox_gated)
    }
    val voxPercent = (uiState.voxThreshold * 100).toInt().coerceIn(0, 100)

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vox_settings_shortcut_button"),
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
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = stringResource(R.string.vox_title),
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "${stringResource(R.string.vox_title)} • Ambang $voxPercent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.isMuted || uiState.isTransmitting) accent else TextHighContrast,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = "Setelan",
                style = MaterialTheme.typography.labelMedium,
                color = BoncengerCyan
            )
        }
    }
}
