package com.example.cockpit

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.garage.Vehicle
import com.example.garage.vehicleTypeAccentColor
import com.example.garage.vehicleTypeIcon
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
 * Phase 3 high-contrast OLED Dark Mode Cockpit screen built for motorcycle handlebar readability:
 * - Compact Header: active vehicle + GPS accuracy pill + convoy quick-mute chip
 * - Dominant digital speedometer (km/h), compass direction badge, elevation (m dpl)
 * - Offline circular Rider Radar Canvas with horizontal nearest-first rider strip
 * - 4 Trip Metric Cards: Jarak, Durasi, Rata-rata, Top Speed
 * - Recording controls + Finish/Recap dialog (optional odometer sync) + Ride History dialog
 */
@Composable
fun CockpitScreen(
    cockpitViewModel: CockpitViewModel,
    activeVehicle: Vehicle?,
    intercomState: IntercomUiState,
    onToggleMute: () -> Unit,
    onAddDistanceToOdometer: (vehicleId: String, addedKm: Int, vehicleName: String) -> Unit,
    onOpenRideInStudio: (RideSession) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenGarage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val gps by cockpitViewModel.gpsState.collectAsStateWithLifecycle()
    val rides by cockpitViewModel.rideHistory.collectAsStateWithLifecycle()
    val radarZoom by cockpitViewModel.radarZoom.collectAsStateWithLifecycle()
    val radarOrientation by cockpitViewModel.radarOrientation.collectAsStateWithLifecycle()
    val statusMsg by cockpitViewModel.statusMessage.collectAsStateWithLifecycle()

    var showFinishDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        cockpitViewModel.startGpsIfPermitted()
    }

    LaunchedEffect(statusMsg) {
        val msg = statusMsg ?: return@LaunchedEffect
        onShowMessage(msg)
        cockpitViewModel.consumeStatusMessage()
    }

    DisposableEffect(Unit) {
        cockpitViewModel.startGpsIfPermitted()
        onDispose {
            cockpitViewModel.stopGpsIfNotRecording()
        }
    }

    val remoteLocations = remember(intercomState.effectiveRiderLocations) {
        intercomState.effectiveRiderLocations.values.toList()
    }

    val radarGpsState = remember(gps, intercomState.isSimulatingRiders) {
        if (intercomState.isSimulatingRiders && (gps.lat == null || gps.lng == null)) {
            gps.copy(
                lat = RiderSimulationController.DEFAULT_CENTER_LAT,
                lng = RiderSimulationController.DEFAULT_CENTER_LNG
            )
        } else {
            gps
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Compact Header: Active Vehicle + GPS Status + Convoy Mute Chip
            CockpitCompactHeader(
                activeVehicle = activeVehicle,
                gps = gps,
                intercomState = intercomState,
                onToggleMute = onToggleMute,
                onOpenGarage = onOpenGarage
            )

            // Simulation indicator pill when 1-phone Radar simulation is active
            if (intercomState.isSimulatingRiders) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cockpit_simulation_banner"),
                    shape = MaterialTheme.shapes.small,
                    color = RiderAmberContainer,
                    border = BorderStroke(1.dp, RiderAmber)
                ) {
                    Text(
                        text = "MODE SIMULASI AKTIF • Budi (Sim) & Siti (Sim) di Radar",
                        style = MaterialTheme.typography.labelSmall,
                        color = RiderAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // Location permission or disabled GPS alert banner
            if (!gps.hasPermission) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = RiderAmberContainer,
                    border = BorderStroke(1.2.dp, RiderAmber)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Izin lokasi dibutuhkan untuk Speedometer, Radar Rider, dan Rekam Rute offline.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextHighContrast,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("cockpit_grant_location_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RiderAmber,
                                contentColor = OnAccentDark
                            )
                        ) {
                            Text("IZINKAN", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else if (!gps.isGpsProviderEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MuteCrimsonContainer,
                    border = BorderStroke(1.2.dp, MuteCrimson)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "GPS HP sedang nonaktif. Nyalakan Lokasi untuk akurasi kecepatan & radar.",
                            style = MaterialTheme.typography.bodyMedium,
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

            // Dominant Digital Speedometer Card
            SpeedometerHeroCard(gps = gps)

            // Offline Circular Rider Radar Canvas
            RiderRadarSection(
                gpsState = radarGpsState,
                remoteLocations = remoteLocations,
                zoom = radarZoom,
                orientation = radarOrientation,
                onSelectZoom = cockpitViewModel::setRadarZoom,
                onToggleOrientation = cockpitViewModel::toggleRadarOrientation
            )

            // 4 Trip Metric Cards: Jarak, Durasi, Avg Speed, Top Speed
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TripMetricCard(
                    label = "RATA-RATA",
                    value = RouteCardMath.formatSpeedKmhId(gps.avgSpeedKmh),
                    accent = LiveEmerald,
                    modifier = Modifier.weight(1f)
                )
                TripMetricCard(
                    label = "TOP SPEED",
                    value = RouteCardMath.formatSpeedKmhId(gps.topSpeedKmh),
                    accent = RiderAmber,
                    modifier = Modifier.weight(1f)
                )
            }

            // Recording Controls
            when (gps.recordingStatus) {
                RideRecordingStatus.IDLE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!gps.hasPermission) {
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
                                .weight(1.25f)
                                .height(58.dp)
                                .testTag("cockpit_start_record_button"),
                            shape = MaterialTheme.shapes.large,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LiveEmerald,
                                contentColor = OnAccentDark
                            )
                        ) {
                            Icon(Icons.Rounded.FiberManualRecord, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.cockpit_record_start),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        OutlinedButton(
                            onClick = { showHistoryDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .testTag("cockpit_history_button"),
                            shape = MaterialTheme.shapes.large,
                            border = BorderStroke(1.5.dp, BoncengerCyan)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = BoncengerCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "RIWAYAT (${rides.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = BoncengerCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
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
                                .height(58.dp)
                                .testTag("cockpit_pause_resume_button"),
                            shape = MaterialTheme.shapes.large,
                            border = BorderStroke(2.dp, RiderAmber)
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                tint = RiderAmber,
                                modifier = Modifier.size(22.dp)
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
                                .weight(1.25f)
                                .height(58.dp)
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
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showFinishDialog) {
        FinishRideDialog(
            distanceKm = gps.distanceKm,
            durationSec = gps.durationSec,
            activeVehicle = activeVehicle,
            onSaveAndOpenStudio = { title, addToOdometer ->
                showFinishDialog = false
                cockpitViewModel.finishAndSaveRide(title, activeVehicle) { saved ->
                    if (addToOdometer && activeVehicle != null) {
                        val addedKm = saved.distanceKm.roundToInt()
                        if (addedKm > 0) {
                            onAddDistanceToOdometer(activeVehicle.id, addedKm, activeVehicle.name)
                        }
                    }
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

    if (showHistoryDialog) {
        RideHistoryDialog(
            rides = rides,
            onSelectRide = { ride ->
                showHistoryDialog = false
                onOpenRideInStudio(ride)
            },
            onDeleteRide = { ride ->
                cockpitViewModel.deleteRide(ride.id, ride.title)
            },
            onDismiss = { showHistoryDialog = false }
        )
    }
}

@Composable
private fun CockpitCompactHeader(
    activeVehicle: Vehicle?,
    gps: GpsLiveSnapshot,
    intercomState: IntercomUiState,
    onToggleMute: () -> Unit,
    onOpenGarage: () -> Unit
) {
    val gpsColor = when {
        !gps.hasPermission || !gps.isGpsProviderEnabled -> MuteCrimson
        gps.isLocked -> LiveEmerald
        else -> RiderAmber
    }
    val gpsLabel = when {
        !gps.hasPermission -> "Izin GPS"
        !gps.isGpsProviderEnabled -> "GPS Mati"
        gps.isLocked && gps.accuracyM != null -> "GPS ±${gps.accuracyM.roundToInt()}m"
        gps.isLocked -> "GPS Aktif"
        else -> stringResource(R.string.cockpit_gps_searching)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Active Vehicle Pill
            Surface(
                onClick = onOpenGarage,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("cockpit_active_vehicle_chip"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeVehicle != null) {
                        Icon(
                            imageVector = vehicleTypeIcon(activeVehicle.type),
                            contentDescription = activeVehicle.name,
                            tint = vehicleTypeAccentColor(activeVehicle.type),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (activeVehicle.plateNumber.isNotBlank()) {
                                "${activeVehicle.name} • ${activeVehicle.plateNumber}"
                            } else {
                                activeVehicle.name
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = TextHighContrast,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "Pilih Kendaraan di Garasi",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // GPS Lock Status Pill
            Surface(
                modifier = Modifier.height(48.dp),
                shape = MaterialTheme.shapes.medium,
                color = gpsColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, gpsColor.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (gps.isLocked) Icons.Rounded.GpsFixed else Icons.Rounded.GpsNotFixed,
                        contentDescription = gpsLabel,
                        tint = gpsColor,
                        modifier = Modifier.size(16.dp)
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

        // Quick Convoy Status + Quick Mute Toggle (when connected)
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
                        .padding(horizontal = 12.dp, vertical = 4.dp),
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
                                "Konvoi Aktif • ${intercomState.onlineRiderCount} Rider"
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
                    fontSize = 68.sp,
                    lineHeight = 68.sp,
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
                        text = "${gps.compassLabel} • ${gps.headingDeg.roundToInt()}°",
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FinishRideDialog(
    distanceKm: Double,
    durationSec: Long,
    activeVehicle: Vehicle?,
    onSaveAndOpenStudio: (title: String, addToOdometer: Boolean) -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    val defaultTitle = remember { RouteCardMath.defaultRideTitle() }
    var title by remember { mutableStateOf(defaultTitle) }
    val roundedAddedKm = distanceKm.roundToInt()
    var addToOdometer by remember { mutableStateOf(activeVehicle != null && roundedAddedKm > 0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Selesaikan & Simpan Rute",
                style = MaterialTheme.typography.headlineSmall,
                color = TextHighContrast
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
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
                            Text("JARAK", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(
                                RouteCardMath.formatDistanceKmId(distanceKm),
                                style = MaterialTheme.typography.titleMedium,
                                color = BoncengerCyan
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("DURASI", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(
                                RouteCardMath.formatDurationId(durationSec),
                                style = MaterialTheme.typography.titleMedium,
                                color = LiveEmerald
                            )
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

                if (activeVehicle != null && roundedAddedKm > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { addToOdometer = !addToOdometer }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = addToOdometer,
                            onCheckedChange = { addToOdometer = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = LiveEmerald,
                                checkmarkColor = OnAccentDark
                            )
                        )
                        Text(
                            text = "Tambahkan +$roundedAddedKm km ke Odometer ${activeVehicle.name}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextHighContrast
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveAndOpenStudio(title.ifBlank { defaultTitle }, addToOdometer) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_ride_open_studio_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Text("SIMPAN & STUDIO", style = MaterialTheme.typography.labelLarge)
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

@Composable
private fun RideHistoryDialog(
    rides: List<RideSession>,
    onSelectRide: (RideSession) -> Unit,
    onDeleteRide: (RideSession) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.cockpit_history_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TextHighContrast
            )
        },
        text = {
            if (rides.isEmpty()) {
                Text(
                    text = stringResource(R.string.cockpit_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rides.forEach { ride ->
                        Surface(
                            onClick = { onSelectRide(ride) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ride_history_item_${ride.id}"),
                            shape = MaterialTheme.shapes.medium,
                            color = CockpitSurfaceElevated,
                            border = BorderStroke(1.dp, CockpitSurfaceBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                        text = "${RouteCardMath.formatDistanceKmId(ride.distanceKm)} • ${RouteCardMath.formatDurationShortId(ride.durationSec)} • Top ${RouteCardMath.formatSpeedKmhId(ride.topSpeedKmh)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BoncengerCyan
                                    )
                                    Text(
                                        text = RouteCardMath.formatRideDate(ride.startTimeMillis),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteRide(ride) },
                                    modifier = Modifier.testTag("delete_ride_${ride.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Hapus perjalanan",
                                        tint = MuteCrimson
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Tutup", color = LiveEmerald)
            }
        }
    )
}
