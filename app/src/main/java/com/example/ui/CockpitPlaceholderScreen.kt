package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Garage
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.garage.GarageCalculations
import com.example.garage.Vehicle
import com.example.garage.VehicleTypeBadge
import com.example.garage.vehicleTypeAccentColor
import com.example.garage.vehicleTypeIcon
import com.example.network.ConnectionStatus
import com.example.network.IntercomRole
import com.example.network.IntercomUiState
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldContainer
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.RiderAmberContainer
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary

/**
 * Clean Phase 3 preview screen for the Kokpit tab:
 * - Active Vehicle summary card (name, plate, odometer)
 * - Current Convoy connection status card
 * - Placeholder banner announcing upcoming real-time GPS Radar & Speedometer
 */
@Composable
fun CockpitPlaceholderScreen(
    activeVehicle: Vehicle?,
    intercomState: IntercomUiState,
    onOpenGarage: () -> Unit,
    onOpenConvoy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusColor = when (intercomState.connectionStatus) {
        ConnectionStatus.CONNECTED -> LiveEmerald
        ConnectionStatus.ADVERTISING, ConnectionStatus.CONNECTING -> RiderAmber
        ConnectionStatus.DISCOVERING -> BoncengerCyan
        ConnectionStatus.RECONNECTING -> RiderAmber
        ConnectionStatus.IDLE -> TextSecondary
    }
    val statusLabel = when (intercomState.connectionStatus) {
        ConnectionStatus.CONNECTED -> "Terhubung • ${intercomState.onlineRiderCount} Rider Online"
        ConnectionStatus.ADVERTISING -> "Room Road Captain Terbuka"
        ConnectionStatus.DISCOVERING -> "Mencari Road Captain…"
        ConnectionStatus.CONNECTING -> "Menyambungkan ke Grup…"
        ConnectionStatus.RECONNECTING -> "Menyambung Ulang Otomatis…"
        ConnectionStatus.IDLE -> "Belum Terhubung ke Konvoi"
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    text = stringResource(R.string.cockpit_title).uppercase(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextHighContrast
                )
                Text(
                    text = "Ringkasan kendaraan aktif & status konvoi",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }

            // Active Vehicle Summary Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "KENDARAAN AKTIF",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )

                    if (activeVehicle != null) {
                        val accent = vehicleTypeAccentColor(activeVehicle.type)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = vehicleTypeIcon(activeVehicle.type),
                                        contentDescription = activeVehicle.type.displayName,
                                        tint = accent,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = activeVehicle.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = TextHighContrast
                                    )
                                    Text(
                                        text = activeVehicle.plateNumber.ifBlank { "Plat nomor belum diisi" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                }
                            }
                            VehicleTypeBadge(type = activeVehicle.type)
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = CockpitSurfaceElevated
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Odometer Saat Ini",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = GarageCalculations.formatKm(activeVehicle.odometerKm),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BoncengerCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Belum ada kendaraan aktif. Tambahkan kendaraan pertama Anda di tab Garasi.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        OutlinedButton(
                            onClick = onOpenGarage,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cockpit_open_garage_button"),
                            border = BorderStroke(1.dp, LiveEmerald)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Garage,
                                contentDescription = null,
                                tint = LiveEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Buka Garasi", color = LiveEmerald, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            // Live Convoy Status Summary Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = "STATUS KONVOI SAAT INI",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleLarge,
                        color = statusColor
                    )

                    val roleDesc = when (intercomState.role) {
                        IntercomRole.HOST_ROAD_CAPTAIN -> "Peran: Host (Road Captain)"
                        IntercomRole.MEMBER_RIDER -> "Peran: Member Rider"
                        IntercomRole.NONE -> "Peran: Belum dipilih"
                    }
                    Text(
                        text = "$roleDesc • Output: ${intercomState.audioRoute.activeDeviceName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )

                    Button(
                        onClick = onOpenConvoy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("cockpit_open_convoy_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CockpitSurfaceElevated,
                            contentColor = TextHighContrast
                        ),
                        border = BorderStroke(1.dp, CockpitSurfaceBorder)
                    ) {
                        Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Buka Layar Konvoi", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Phase 3 Upcoming Feature Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = RiderAmberContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.5.dp, RiderAmber.copy(alpha = 0.7f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(RiderAmber),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = null,
                                tint = OnAccentDark,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(LiveEmeraldContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = LiveEmerald,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = RiderAmber
                    ) {
                        Text(
                            text = "SEGERA HADIR • FASE 3",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnAccentDark,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    Text(
                        text = stringResource(R.string.cockpit_phase3_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextHighContrast,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = stringResource(R.string.cockpit_phase3_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
