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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.network.AudioOutputMode
import com.example.network.ConnectionStatus
import com.example.network.IntercomRole
import com.example.network.IntercomUiState
import com.example.network.TalkMode
import com.example.ui.components.AppVersionUpdatePill
import com.example.ui.components.AudioRouteSelectorCard
import com.example.ui.components.AutoUpdateDialogHost
import com.example.ui.components.CockpitStatusHeader
import com.example.ui.components.ConnectedRidersCard
import com.example.ui.components.GiantVoiceControlButton
import com.example.ui.components.RadarPulseVisual
import com.example.ui.components.TalkModeToggleBar
import com.example.ui.components.VoxWindFilterCard
import com.example.ui.permissions.PermissionGuideCard
import com.example.ui.permissions.rememberIntercomPermissionController
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.BoncengerCyanContainer
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.CockpitVoid
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.MuteCrimson
import com.example.ui.theme.MuteCrimsonContainer
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.RiderAmberContainer
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.example.update.UpdateState
import kotlinx.coroutines.delay

@Composable
fun IntercomScreen(
    viewModel: IntercomViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var pendingRoleAction by remember { mutableStateOf<IntercomRole?>(null) }

    // Resume APK installation automatically when user returns from Unknown Sources settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.resumePendingUpdateInstallIfPermitted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show brief Snackbar feedback only for manual update checks (UpToDate / Offline / Error)
    LaunchedEffect(updateState) {
        when (val state = updateState) {
            is UpdateState.UpToDate -> {
                if (state.isManual) {
                    snackbarHostState.showSnackbar("Sudah versi terbaru (v${state.currentVersion})")
                    viewModel.dismissUpdateDialog()
                }
            }

            is UpdateState.Error -> {
                if (state.isManual) {
                    snackbarHostState.showSnackbar(state.message)
                    viewModel.dismissUpdateDialog()
                }
            }

            else -> Unit
        }
    }

    val permissionController = rememberIntercomPermissionController(
        onAllCriticalGranted = {
            viewModel.refreshAudioDevices()
            when (pendingRoleAction) {
                IntercomRole.HOST_ROAD_CAPTAIN -> viewModel.startAsHost()
                IntercomRole.MEMBER_RIDER -> viewModel.startAsMember()
                else -> Unit
            }
            pendingRoleAction = null
        }
    )

    val triggerRoleStart: (IntercomRole) -> Unit = { role ->
        if (permissionController.allCriticalGranted) {
            when (role) {
                IntercomRole.HOST_ROAD_CAPTAIN -> viewModel.startAsHost()
                IntercomRole.MEMBER_RIDER -> viewModel.startAsMember()
                IntercomRole.NONE -> Unit
            }
        } else {
            pendingRoleAction = role
            permissionController.requestPermissions()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = CockpitVoid,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = CockpitSurfaceElevated,
                    contentColor = TextHighContrast
                )
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            CockpitVoid,
                            Color(0xFF0C121A),
                            CockpitVoid
                        )
                    )
                )
                .padding(innerPadding)
                .navigationBarsPadding()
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
                            onRiderNameChange = viewModel::updateRiderName,
                            onStartHost = { triggerRoleStart(IntercomRole.HOST_ROAD_CAPTAIN) },
                            onStartMember = { triggerRoleStart(IntercomRole.MEMBER_RIDER) },
                            onSelectAudioOutput = viewModel::selectAudioOutput
                        )

                        CockpitStage.SEARCHING -> SearchingCockpitContent(
                            uiState = uiState,
                            onSelectAudioOutput = viewModel::selectAudioOutput,
                            onCancel = viewModel::disconnect
                        )

                        CockpitStage.CONNECTED -> ConnectedCockpitContent(
                            uiState = uiState,
                            isWideScreen = isWideScreen,
                            onToggleMute = viewModel::toggleMute,
                            onTalkModeChange = viewModel::setTalkMode,
                            onPttChanged = viewModel::setPttPressed,
                            onVoxThresholdChange = viewModel::setVoxThreshold,
                            onSelectAudioOutput = viewModel::selectAudioOutput,
                            onDisconnect = viewModel::disconnect
                        )
                    }
                }

                // Version label + manual "Cek Update" button tucked cleanly at bottom-right corner
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppVersionUpdatePill(
                        versionName = viewModel.appVersionName,
                        isChecking = updateState is UpdateState.Checking,
                        onCheckUpdate = viewModel::checkUpdateManually
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    AutoUpdateDialogHost(
        updateState = updateState,
        onStartDownload = viewModel::startUpdateDownload,
        onOpenUnknownSources = viewModel::openUnknownSourcesSettings,
        onDismiss = viewModel::dismissUpdateDialog
    )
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
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Tutup pesan error",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable(onClick = onDismiss)
                        .testTag("dismiss_error_button")
                )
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
    onRiderNameChange: (String) -> Unit,
    onStartHost: () -> Unit,
    onStartMember: () -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Inline Rider Name input saved automatically to SharedPreferences
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, CockpitSurfaceBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SportsMotorsports,
                        contentDescription = stringResource(R.string.rider_name_label),
                        tint = LiveEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.rider_name_label).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }

                OutlinedTextField(
                    value = uiState.localDeviceName,
                    onValueChange = onRiderNameChange,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.rider_name_placeholder),
                            color = TextSecondary.copy(alpha = 0.65f)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rider_name_input"),
                    shape = MaterialTheme.shapes.small,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LiveEmerald,
                        unfocusedBorderColor = CockpitSurfaceBorder,
                        focusedContainerColor = CockpitSurfaceElevated,
                        unfocusedContainerColor = CockpitSurfaceElevated,
                        focusedTextColor = TextHighContrast,
                        unfocusedTextColor = TextHighContrast,
                        cursorColor = LiveEmerald
                    )
                )
            }
        }

        // Role Button 1: Host (Road Captain) - P2P_STAR Advertising + Smart Relay
        RoleActionCard(
            title = stringResource(R.string.role_host_title),
            subtitle = stringResource(R.string.role_host_subtitle),
            badge = "HOST • P2P STAR • SMART RELAY",
            icon = Icons.Rounded.Podcasts,
            accentColor = RiderAmber,
            containerColor = RiderAmberContainer,
            testTag = "start_host_button",
            onClick = onStartHost
        )

        // Role Button 2: Member (Rider) - Join Group
        RoleActionCard(
            title = stringResource(R.string.role_member_title),
            subtitle = stringResource(R.string.role_member_subtitle),
            badge = "MEMBER • GABUNG GRUP",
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
                        text = "Nama Rider: ${uiState.localDeviceName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextHighContrast,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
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
    onVoxThresholdChange: (Float) -> Unit,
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
                    if (uiState.talkMode == TalkMode.PUSH_TO_TALK) {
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
                    VoxWindFilterCard(
                        micLevel = uiState.micLevel,
                        voxThreshold = uiState.voxThreshold,
                        isMuted = uiState.isMuted,
                        talkMode = uiState.talkMode,
                        isTransmitting = uiState.isTransmitting,
                        dspStatus = uiState.dspStatus,
                        onVoxThresholdChange = onVoxThresholdChange
                    )
                    AudioRouteSelectorCard(
                        audioRoute = uiState.audioRoute,
                        onSelectMode = onSelectAudioOutput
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

            if (uiState.talkMode == TalkMode.PUSH_TO_TALK) {
                QuickMuteButtonInPtt(
                    isMuted = uiState.isMuted,
                    onToggleMute = onToggleMute
                )
            }

            TalkModeToggleBar(
                talkMode = uiState.talkMode,
                onSelectMode = onTalkModeChange
            )

            VoxWindFilterCard(
                micLevel = uiState.micLevel,
                voxThreshold = uiState.voxThreshold,
                isMuted = uiState.isMuted,
                talkMode = uiState.talkMode,
                isTransmitting = uiState.isTransmitting,
                dspStatus = uiState.dspStatus,
                onVoxThresholdChange = onVoxThresholdChange
            )

            AudioRouteSelectorCard(
                audioRoute = uiState.audioRoute,
                onSelectMode = onSelectAudioOutput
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
