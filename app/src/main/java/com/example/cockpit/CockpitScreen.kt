package com.example.cockpit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.network.ConnectionStatus
import com.example.network.IntercomUiState
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.ChakraPetchFontFamily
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
import kotlin.math.roundToInt

/**
 * Clean, high-contrast OLED Dark Mode Cockpit screen:
 * - Rider identity & GPS status header (+ quick mute chip when Konvoi is active)
 * - Offline GPS Rider Radar Canvas (Heading-Up / North-Up, role badges, pulsing SOS dot)
 * - Large Speedometer + MULAI REKAM / SELESAI & RECAP button + honest GPS caption
 * - Inline saved rides list opening the single-style Route Card PNG preview & Share
 */
@Composable
fun CockpitScreen(
    cockpitViewModel: CockpitViewModel,
    intercomState: IntercomUiState,
    onToggleMute: () -> Unit,
    onOpenRideInStudio: (RideSession) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val gps by cockpitViewModel.gpsState.collectAsStateWithLifecycle()
    val rides by cockpitViewModel.rideHistory.collectAsStateWithLifecycle()
    val radarZoom by cockpitViewModel.radarZoom.collectAsStateWithLifecycle()
    val radarOrientation by cockpitViewModel.radarOrientation.collectAsStateWithLifecycle()
    val statusMsg by cockpitViewModel.statusMessage.collectAsStateWithLifecycle()

    var showFinishDialog by remember { mutableStateOf(false) }

    val hasLocationPermission = remember(context, gps.hasPermission) {
        gps.hasPermission ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            cockpitViewModel.startRecording()
        }
    }

    LaunchedEffect(statusMsg) {
        val msg = statusMsg ?: return@LaunchedEffect
        onShowMessage(msg)
        cockpitViewModel.consumeStatusMessage()
    }

    val remoteLocations = remember(intercomState.remoteRiderLocations) {
        intercomState.remoteRiderLocations.values.toList()
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                CockpitCompactHeader(
                    riderName = intercomState.localDeviceName,
                    motorName = intercomState.motorName,
                    gps = gps,
                    hasLocationPermission = hasLocationPermission,
                    intercomState = intercomState,
                    onToggleMute = onToggleMute
                )
            }

            if (hasLocationPermission && !gps.isGpsProviderEnabled && gps.recordingStatus != RideRecordingStatus.IDLE) {
                item(key = "gps_disabled_banner") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MuteCrimsonContainer,
                        border = BorderStroke(1.2.dp, MuteCrimson)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "GPS HP sedang nonaktif. Nyalakan Lokasi untuk merekam rute.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextHighContrast,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier.height(48.dp),
                                border = BorderStroke(1.dp, MuteCrimson)
                            ) {
                                Text("BUKA", color = MuteCrimson, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            item(key = "speedometer") {
                SpeedometerHeroCard(gps = gps)
            }

            item(key = "record_controls") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    when (gps.recordingStatus) {
                        RideRecordingStatus.IDLE -> {
                            Button(
                                onClick = {
                                    if (!hasLocationPermission) {
                                        locationPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    } else {
                                        cockpitViewModel.startRecording()
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .testTag("cockpit_start_record_button"),
                                shape = MaterialTheme.shapes.large,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LiveEmerald,
                                    contentColor = OnAccentDark
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FiberManualRecord,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.cockpit_record_start),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "GPS dan rekaman baru menyala saat Mulai",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        RideRecordingStatus.RECORDING, RideRecordingStatus.PAUSED -> {
                            val isPaused = gps.recordingStatus == RideRecordingStatus.PAUSED
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (isPaused) cockpitViewModel.resumeRecording() else cockpitViewModel.pauseRecording()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(56.dp)
                                        .testTag("cockpit_pause_resume_button"),
                                    shape = MaterialTheme.shapes.large,
                                    border = BorderStroke(2.dp, RiderAmber)
                                ) {
                                    Icon(
                                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        contentDescription = null,
                                        tint = RiderAmber,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(if (isPaused) R.string.cockpit_record_resume else R.string.cockpit_record_pause),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = RiderAmber
                                    )
                                }

                                Button(
                                    onClick = { showFinishDialog = true },
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(56.dp)
                                        .testTag("cockpit_finish_record_button"),
                                    shape = MaterialTheme.shapes.large,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MuteCrimson,
                                        contentColor = TextHighContrast
                                    )
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.cockpit_record_finish),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (gps.recordingStatus != RideRecordingStatus.IDLE) {
                item(key = "live_metrics") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TripMetricCard(
                            label = "JARAK",
                            value = RouteCardMath.formatDistanceKmId(gps.distanceKm),
                            accent = BoncengerCyan,
                            modifier = Modifier.weight(1f)
                        )
                        TripMetricCard(
                            label = "DURASI",
                            value = RouteCardMath.formatDurationId(gps.durationSec),
                            accent = TextHighContrast,
                            modifier = Modifier.weight(1f)
                        )
                        TripMetricCard(
                            label = "RATA-RATA",
                            value = RouteCardMath.formatSpeedKmhId(gps.avgSpeedKmh),
                            accent = LiveEmerald,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item(key = "radar") {
                RiderRadarSection(
                    gpsState = gps,
                    remoteLocations = remoteLocations,
                    zoom = radarZoom,
                    orientation = radarOrientation,
                    onSelectZoom = cockpitViewModel::setRadarZoom,
                    onToggleOrientation = cockpitViewModel::toggleRadarOrientation
                )
            }

            item(key = "history_header") {
                Text(
                    text = "RIWAYAT RUTE (${rides.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (rides.isEmpty()) {
                item(key = "history_empty") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, CockpitSurfaceBorder)
                    ) {
                        Text(
                            text = stringResource(R.string.cockpit_history_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(items = rides, key = { it.id }) { ride ->
                    SavedRideRow(
                        ride = ride,
                        onOpen = { onOpenRideInStudio(ride) },
                        onDelete = { cockpitViewModel.deleteRide(ride.id, ride.title) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showFinishDialog) {
        FinishRideDialog(
            distanceKm = gps.distanceKm,
            durationSec = gps.durationSec,
            onSaveAndPreview = { title ->
                showFinishDialog = false
                cockpitViewModel.finishAndSaveRide(title, intercomState.motorName) { saved ->
                    onOpenRideInStudio(saved)
                }
            },
            onDiscard = {
                showFinishDialog = false
                cockpitViewModel.discardRecording()
            },
            onDismiss = { showFinishDialog = false }
        )
    }
}

@Composable
private fun CockpitCompactHeader(
    riderName: String,
    motorName: String,
    gps: GpsLiveSnapshot,
    hasLocationPermission: Boolean,
    intercomState: IntercomUiState,
    onToggleMute: () -> Unit
) {
    val isActiveGps = gps.recordingStatus != RideRecordingStatus.IDLE || intercomState.isConnected
    val gpsColor = when {
        !hasLocationPermission -> TextSecondary
        !isActiveGps -> TextSecondary
        !gps.isGpsProviderEnabled -> MuteCrimson
        gps.isLocked -> LiveEmerald
        else -> RiderAmber
    }
    val gpsLabel = when {
        !hasLocationPermission -> "GPS Siaga"
        !isActiveGps -> "GPS Siaga"
        !gps.isGpsProviderEnabled -> "GPS Mati"
        gps.isLocked && gps.accuracyM != null -> "±${gps.accuracyM.roundToInt()}m"
        gps.isLocked -> "GPS Aktif"
        else -> stringResource(R.string.cockpit_gps_searching)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Kokpit",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextHighContrast
                )
                val meta = listOfNotNull(
                    riderName.takeIf { it.isNotBlank() },
                    motorName.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = gpsColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, gpsColor.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (gps.isLocked && isActiveGps) Icons.Rounded.GpsFixed else Icons.Rounded.GpsNotFixed,
                        contentDescription = gpsLabel,
                        tint = gpsColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = gpsLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = gpsColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (intercomState.connectionStatus != ConnectionStatus.IDLE) {
            val isConnected = intercomState.isConnected
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = if (isConnected) LiveEmeraldContainer else RiderAmberContainer,
                border = BorderStroke(1.dp, if (isConnected) LiveEmerald.copy(alpha = 0.6f) else RiderAmber.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = "Status Konvoi",
                            tint = if (isConnected) LiveEmerald else RiderAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isConnected) {
                                "Konvoi Aktif · ${intercomState.onlineRiderCount} Rider"
                            } else {
                                "Menghubungkan Konvoi…"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = TextHighContrast
                        )
                    }

                    if (isConnected) {
                        Surface(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("cockpit_quick_mute_button"),
                            shape = MaterialTheme.shapes.small,
                            color = if (intercomState.isMuted) MuteCrimsonContainer else CockpitSurfaceElevated,
                            border = BorderStroke(1.dp, if (intercomState.isMuted) MuteCrimson else LiveEmerald)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (intercomState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    contentDescription = if (intercomState.isMuted) "Unmute" else "Mute",
                                    tint = if (intercomState.isMuted) MuteCrimson else LiveEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (intercomState.isMuted) "MUTED" else "MIC ON",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (intercomState.isMuted) MuteCrimson else LiveEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedometerHeroCard(gps: GpsLiveSnapshot) {
    val speedInt = gps.speedKmh.roundToInt().coerceAtLeast(0)
    val speedColor = when {
        gps.recordingStatus == RideRecordingStatus.RECORDING -> LiveEmerald
        gps.recordingStatus == RideRecordingStatus.PAUSED -> RiderAmber
        else -> TextHighContrast
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (gps.recordingStatus == RideRecordingStatus.RECORDING) 2.dp else 1.dp,
            color = when (gps.recordingStatus) {
                RideRecordingStatus.RECORDING -> LiveEmerald.copy(alpha = 0.8f)
                RideRecordingStatus.PAUSED -> RiderAmber.copy(alpha = 0.8f)
                RideRecordingStatus.IDLE -> CockpitSurfaceBorder
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = speedInt.toString(),
                    fontFamily = ChakraPetchFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 72.sp,
                    lineHeight = 72.sp,
                    color = speedColor
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.padding(bottom = 10.dp)) {
                    Text(
                        text = "KM/H",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary
                    )
                    if (gps.recordingStatus != RideRecordingStatus.IDLE) {
                        Text(
                            text = if (gps.recordingStatus == RideRecordingStatus.RECORDING) "● REC" else "II JEDA",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (gps.recordingStatus == RideRecordingStatus.RECORDING) MuteCrimson else RiderAmber,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = CockpitSurfaceElevated,
                    border = BorderStroke(1.dp, RiderAmber.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "${gps.compassLabel} · ${gps.headingDeg.roundToInt()}°",
                        style = MaterialTheme.typography.labelMedium,
                        color = RiderAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terrain,
                        contentDescription = "Elevasi",
                        tint = BoncengerCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = RouteCardMath.formatAltitudeId(gps.altitudeM),
                        style = MaterialTheme.typography.labelMedium,
                        color = BoncengerCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun TripMetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun SavedRideRow(
    ride: RideSession,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ride_history_item_${ride.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = ride.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextHighContrast,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${RouteCardMath.formatDistanceKmId(ride.distanceKm)} · ${RouteCardMath.formatDurationShortId(ride.durationSec)} · ${RouteCardMath.formatRideDateShort(ride.startTimeMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BoncengerCyan
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_ride_${ride.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Hapus perjalanan",
                    tint = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun FinishRideDialog(
    distanceKm: Double,
    durationSec: Long,
    onSaveAndPreview: (title: String) -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    val defaultTitle = remember { RouteCardMath.defaultRideTitle() }
    var title by remember { mutableStateOf(defaultTitle) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Selesaikan & Recap Rute",
                style = MaterialTheme.typography.headlineSmall,
                color = TextHighContrast
            )
        },
        text = {
            Column(
                modifier = Modifier.imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = CockpitSurfaceElevated
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                RouteCardMath.formatDistanceKmId(distanceKm),
                                style = MaterialTheme.typography.titleMedium,
                                color = BoncengerCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text("JARAK", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                RouteCardMath.formatDurationId(durationSec),
                                style = MaterialTheme.typography.titleMedium,
                                color = LiveEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            Text("DURASI", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40) },
                    label = { Text("Judul Rute") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ride_title_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LiveEmerald,
                        unfocusedBorderColor = CockpitSurfaceBorder,
                        focusedContainerColor = CockpitSurfaceElevated,
                        unfocusedContainerColor = CockpitSurfaceElevated,
                        focusedTextColor = TextHighContrast,
                        unfocusedTextColor = TextHighContrast
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveAndPreview(title.ifBlank { defaultTitle }) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_ride_open_studio_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Text("SIMPAN & RECAP", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDiscard, modifier = Modifier.height(48.dp)) {
                    Text("Buang", color = MuteCrimson)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                    Text("Batal", color = TextSecondary)
                }
            }
        }
    )
}
