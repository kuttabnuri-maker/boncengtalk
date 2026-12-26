package com.example.garage

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ElectricBolt
import androidx.compose.material.icons.rounded.Garage
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.theme.BoncengerCyan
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

private enum class GarageSubTab {
    MAINTENANCE,
    SERVICE_BOOK,
    VEHICLES
}

@Composable
fun GarageScreen(
    viewModel: GarageViewModel,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.garageState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExportingCard.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var activeSubTab by remember { mutableStateOf(GarageSubTab.MAINTENANCE) }
    var showAddVehicleDialog by remember { mutableStateOf(false) }
    var vehicleToEdit by remember { mutableStateOf<Vehicle?>(null) }
    var vehicleToDelete by remember { mutableStateOf<Vehicle?>(null) }
    var showQuickOdometerDialog by remember { mutableStateOf(false) }
    var showAddServiceDialog by remember { mutableStateOf(false) }
    var recordToDelete by remember { mutableStateOf<ServiceRecord?>(null) }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            onShowMessage(msg)
            viewModel.consumeStatusMessage()
        }
    }

    val activeVehicle = state.activeVehicle
    val activeRecords = state.recordsForActiveVehicle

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
            // Top Header: Active vehicle summary + "+ TAMBAH"
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.garage_title).uppercase(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextHighContrast
                    )
                    Text(
                        text = activeVehicle?.let {
                            "${it.name} • ${GarageCalculations.formatKm(it.odometerKm)}"
                        } ?: "Belum ada kendaraan terdaftar",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (activeVehicle != null) LiveEmerald else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Button(
                    onClick = { showAddVehicleDialog = true },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("garage_header_add_button"),
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LiveEmerald,
                        contentColor = OnAccentDark
                    )
                ) {
                    Text(
                        text = stringResource(R.string.garage_add_button),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            if (activeVehicle == null) {
                GarageEmptyStateCard(
                    onAddFirstVehicle = { showAddVehicleDialog = true }
                )
            } else {
                // 3 Sub-Tabs: PERAWATAN, BUKU SERVIS (n), GARASI (n)
                GarageSubTabBar(
                    selected = activeSubTab,
                    serviceCount = activeRecords.size,
                    vehicleCount = state.vehicles.size,
                    onSelect = { activeSubTab = it }
                )

                AnimatedContent(
                    targetState = activeSubTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "garage_sub_tab"
                ) { tab ->
                    when (tab) {
                        GarageSubTab.MAINTENANCE -> MaintenanceSubTabContent(
                            vehicle = activeVehicle,
                            totalVehicles = state.vehicles.size,
                            isExporting = isExporting,
                            onUpdateOdometerClick = { showQuickOdometerDialog = true },
                            onLogServiceClick = { showAddServiceDialog = true },
                            onShareCardClick = { viewModel.exportAndShareActiveCard(context) }
                        )

                        GarageSubTab.SERVICE_BOOK -> ServiceBookSubTabContent(
                            vehicle = activeVehicle,
                            records = activeRecords,
                            onAddRecordClick = { showAddServiceDialog = true },
                            onDeleteRecordClick = { recordToDelete = it }
                        )

                        GarageSubTab.VEHICLES -> VehicleListSubTabContent(
                            vehicles = state.vehicles,
                            activeVehicleId = activeVehicle.id,
                            onSelectVehicle = { vehicleId ->
                                viewModel.selectActiveVehicle(vehicleId)
                                activeSubTab = GarageSubTab.MAINTENANCE
                            },
                            onEditVehicle = { vehicleToEdit = it },
                            onAddAnotherVehicle = { showAddVehicleDialog = true }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showAddVehicleDialog) {
        AddEditVehicleDialog(
            initialVehicle = null,
            onDismiss = { showAddVehicleDialog = false },
            onSave = { name, type, plate, odo, interval, lastSvc, taxMillis, notes ->
                viewModel.addVehicle(name, type, plate, odo, interval, lastSvc, taxMillis, notes)
                showAddVehicleDialog = false
            }
        )
    }

    vehicleToEdit?.let { editing ->
        AddEditVehicleDialog(
            initialVehicle = editing,
            onDismiss = { vehicleToEdit = null },
            onSave = { name, type, plate, odo, interval, lastSvc, taxMillis, notes ->
                viewModel.updateVehicle(
                    editing.copy(
                        name = name,
                        type = type,
                        plateNumber = plate,
                        odometerKm = odo,
                        serviceIntervalKm = interval,
                        lastServiceOdometerKm = lastSvc,
                        taxDueDateMillis = taxMillis,
                        notes = notes
                    )
                )
                vehicleToEdit = null
            },
            onDelete = {
                vehicleToEdit = null
                vehicleToDelete = editing
            }
        )
    }

    vehicleToDelete?.let { target ->
        ConfirmDeleteDialog(
            title = "Hapus Kendaraan?",
            message = "Kendaraan \"${target.name}\" beserta seluruh riwayat servisnya akan dihapus permanen dari Garasi offline.",
            onConfirm = {
                viewModel.deleteVehicle(target.id, target.name)
                vehicleToDelete = null
            },
            onDismiss = { vehicleToDelete = null }
        )
    }

    if (showQuickOdometerDialog && activeVehicle != null) {
        QuickOdometerDialog(
            vehicle = activeVehicle,
            onDismiss = { showQuickOdometerDialog = false },
            onSave = { newOdo ->
                viewModel.updateOdometer(activeVehicle.id, newOdo)
                showQuickOdometerDialog = false
            }
        )
    }

    if (showAddServiceDialog && activeVehicle != null) {
        AddServiceRecordDialog(
            vehicle = activeVehicle,
            onDismiss = { showAddServiceDialog = false },
            onSave = { dateMillis, odoKm, title, isRoutine, cost, workshop, notes ->
                viewModel.addServiceRecord(
                    vehicleId = activeVehicle.id,
                    dateMillis = dateMillis,
                    odometerKm = odoKm,
                    title = title,
                    isOilOrRoutineService = isRoutine,
                    costRupiah = cost,
                    workshopName = workshop,
                    notes = notes
                )
                showAddServiceDialog = false
            }
        )
    }

    recordToDelete?.let { target ->
        ConfirmDeleteDialog(
            title = "Hapus Catatan Servis?",
            message = "Hapus riwayat \"${target.title}\" (${GarageCalculations.formatDateId(target.dateMillis)})?",
            onConfirm = {
                viewModel.deleteServiceRecord(target.id)
                recordToDelete = null
            },
            onDismiss = { recordToDelete = null }
        )
    }
}

@Composable
private fun GarageEmptyStateCard(
    onAddFirstVehicle: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, CockpitSurfaceBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(LiveEmeraldContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Garage,
                    contentDescription = null,
                    tint = LiveEmerald,
                    modifier = Modifier.size(40.dp)
                )
            }

            Text(
                text = stringResource(R.string.garage_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TextHighContrast,
                textAlign = TextAlign.Center
            )

            Text(
                text = stringResource(R.string.garage_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onAddFirstVehicle,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("add_first_vehicle_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.garage_add_first),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun GarageSubTabBar(
    selected: GarageSubTab,
    serviceCount: Int,
    vehicleCount: Int,
    onSelect: (GarageSubTab) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            SubTabPill(
                label = stringResource(R.string.garage_tab_maintenance),
                selected = selected == GarageSubTab.MAINTENANCE,
                testTag = "garage_subtab_maintenance",
                onClick = { onSelect(GarageSubTab.MAINTENANCE) },
                modifier = Modifier.weight(1f)
            )
            SubTabPill(
                label = "BUKU SERVIS ($serviceCount)",
                selected = selected == GarageSubTab.SERVICE_BOOK,
                testTag = "garage_subtab_service_book",
                onClick = { onSelect(GarageSubTab.SERVICE_BOOK) },
                modifier = Modifier.weight(1.15f)
            )
            SubTabPill(
                label = "GARASI ($vehicleCount)",
                selected = selected == GarageSubTab.VEHICLES,
                testTag = "garage_subtab_vehicles",
                onClick = { onSelect(GarageSubTab.VEHICLES) },
                modifier = Modifier.weight(0.95f)
            )
        }
    }
}

@Composable
private fun SubTabPill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(48.dp)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        color = if (selected) LiveEmeraldContainer else Color.Transparent,
        border = if (selected) BorderStroke(1.5.dp, LiveEmerald) else null
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) LiveEmerald else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MaintenanceSubTabContent(
    vehicle: Vehicle,
    totalVehicles: Int,
    isExporting: Boolean,
    onUpdateOdometerClick: () -> Unit,
    onLogServiceClick: () -> Unit,
    onShareCardClick: () -> Unit
) {
    val health = remember(vehicle) { GarageCalculations.calculateMaintenanceHealth(vehicle) }
    val tax = remember(vehicle.taxDueDateMillis) { GarageCalculations.calculateTaxStatus(vehicle.taxDueDateMillis) }

    val healthColor = when (health.status) {
        HealthStatus.SEHAT -> LiveEmerald
        HealthStatus.SEGERA_SERVIS -> RiderAmber
        HealthStatus.GANTI_SEKARANG -> MuteCrimson
    }
    val typeAccent = vehicleTypeAccentColor(vehicle.type)
    val taxColor = when (tax.level) {
        TaxAlertLevel.AMAN -> LiveEmerald
        TaxAlertLevel.MENDEKATI -> RiderAmber
        TaxAlertLevel.LEWAT_JATUH_TEMPO -> MuteCrimson
        TaxAlertLevel.BELUM_DIISI -> TextSecondary
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Primary Active Vehicle Card with 4 metric boxes
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.5.dp, CockpitSurfaceBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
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
                                .background(typeAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = vehicleTypeIcon(vehicle.type),
                                contentDescription = vehicle.type.displayName,
                                tint = typeAccent,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = vehicle.name,
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextHighContrast,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = vehicle.plateNumber.ifBlank { "Plat nomor belum diisi" },
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }
                    }

                    VehicleTypeBadge(type = vehicle.type)
                }

                // 2x2 Metric Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricBox(
                        title = if (vehicle.type.isOilFree) "BEBAS OLI" else "JADWAL OLI",
                        value = GarageCalculations.formatKm(health.remainingKm),
                        subtitle = if (vehicle.type.isOilFree) "Sisa servis EV" else "Sisa ganti oli",
                        accentColor = healthColor,
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        title = "ODOMETER",
                        value = GarageCalculations.formatKm(vehicle.odometerKm),
                        subtitle = "Ketuk untuk ubah",
                        accentColor = BoncengerCyan,
                        onClick = onUpdateOdometerClick,
                        testTag = "quick_odometer_metric_box",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricBox(
                        title = "TERSIMPAN",
                        value = "$totalVehicles Unit",
                        subtitle = "Kendaraan di garasi",
                        accentColor = TextHighContrast,
                        modifier = Modifier.weight(1f)
                    )
                    MetricBox(
                        title = "PAJAK STNK",
                        value = if (tax.level == TaxAlertLevel.BELUM_DIISI) "Belum Diisi" else tax.dateLabel,
                        subtitle = if (tax.level == TaxAlertLevel.BELUM_DIISI) "Edit kendaraan" else tax.label,
                        accentColor = taxColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Maintenance Cycle Health Card (Progress Bar)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.5.dp, healthColor.copy(alpha = 0.7f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (vehicle.type.isOilFree) {
                            "SIKLUS SERVIS BERKALA EV"
                        } else {
                            "SIKLUS GANTI OLI / SERVIS"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = healthColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, healthColor)
                    ) {
                        Text(
                            text = health.status.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = healthColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${health.healthPercent}%",
                        style = MaterialTheme.typography.displaySmall,
                        color = healthColor
                    )
                    Text(
                        text = "kesehatan siklus",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }

                LinearProgressIndicator(
                    progress = { health.healthPercent / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(MaterialTheme.shapes.small),
                    color = healthColor,
                    trackColor = CockpitSurfaceElevated
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Terpakai: ${GarageCalculations.formatKm(health.usedKm)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Sisa: ${GarageCalculations.formatKm(health.remainingKm)} / ${GarageCalculations.formatKm(health.intervalKm)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextHighContrast
                    )
                }
            }
        }

        // Action Buttons
        Button(
            onClick = onLogServiceClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .testTag("log_service_button"),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = LiveEmerald,
                contentColor = OnAccentDark
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Build,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.garage_action_log_service),
                style = MaterialTheme.typography.labelLarge
            )
        }

        OutlinedButton(
            onClick = onShareCardClick,
            enabled = !isExporting,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("share_vehicle_card_button"),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.5.dp, BoncengerCyan)
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = BoncengerCyan
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    tint = BoncengerCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isExporting) "MEMBUAT KARTU PNG…" else stringResource(R.string.garage_action_share_card),
                style = MaterialTheme.typography.labelLarge,
                color = BoncengerCyan
            )
        }
    }
}

@Composable
private fun MetricBox(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    testTag: String? = null
) {
    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }
    val tagModifier = if (testTag != null) Modifier.testTag(testTag) else Modifier

    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .then(clickModifier)
            .then(tagModifier),
        shape = MaterialTheme.shapes.small,
        color = CockpitSurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (onClick != null) accentColor.copy(alpha = 0.55f) else CockpitSurfaceBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onClick != null) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = "Ubah odometer",
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
                fontWeight = FontWeight.Bold,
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
}

@Composable
private fun ServiceBookSubTabContent(
    vehicle: Vehicle,
    records: List<ServiceRecord>,
    onAddRecordClick: () -> Unit,
    onDeleteRecordClick: (ServiceRecord) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onAddRecordClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("service_book_add_button"),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = LiveEmerald,
                contentColor = OnAccentDark
            )
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Catat Riwayat Servis Baru", style = MaterialTheme.typography.labelLarge)
        }

        if (records.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ReceiptLong,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Belum Ada Catatan Servis",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextHighContrast
                    )
                    Text(
                        text = "Riwayat servis dan ganti oli untuk ${vehicle.name} akan tersimpan rapi secara offline di sini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            records.forEach { record ->
                ServiceRecordCard(
                    record = record,
                    onDelete = { onDeleteRecordClick(record) }
                )
            }
        }
    }
}

@Composable
private fun ServiceRecordCard(
    record: ServiceRecord,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = record.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextHighContrast,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (record.isOilOrRoutineService) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = LiveEmeraldContainer
                            ) {
                                Text(
                                    text = "RUTIN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LiveEmerald,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "${GarageCalculations.formatDateId(record.dateMillis)} • ${GarageCalculations.formatKm(record.odometerKm)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_service_record_${record.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus catatan servis",
                        tint = MuteCrimson,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (record.costRupiah > 0L || record.workshopName.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (record.costRupiah > 0L) {
                            GarageCalculations.formatRupiah(record.costRupiah)
                        } else {
                            "Biaya belum diisi"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = RiderAmber,
                        fontWeight = FontWeight.Bold
                    )
                    if (record.workshopName.isNotBlank()) {
                        Text(
                            text = record.workshopName,
                            style = MaterialTheme.typography.labelSmall,
                            color = BoncengerCyan
                        )
                    }
                }
            }

            if (record.notes.isNotBlank()) {
                Text(
                    text = record.notes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun VehicleListSubTabContent(
    vehicles: List<Vehicle>,
    activeVehicleId: String,
    onSelectVehicle: (String) -> Unit,
    onEditVehicle: (Vehicle) -> Unit,
    onAddAnotherVehicle: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        vehicles.forEach { vehicle ->
            val isActive = vehicle.id == activeVehicleId
            val typeAccent = vehicleTypeAccentColor(vehicle.type)

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = if (isActive) LiveEmeraldContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (isActive) 1.5.dp else 1.dp,
                    color = if (isActive) LiveEmerald else CockpitSurfaceBorder
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(typeAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = vehicleTypeIcon(vehicle.type),
                                contentDescription = vehicle.type.displayName,
                                tint = typeAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = vehicle.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextHighContrast,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${vehicle.plateNumber.ifBlank { "Tanpa plat" }} • ${GarageCalculations.formatKm(vehicle.odometerKm)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        VehicleTypeBadge(type = vehicle.type)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isActive) {
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = MaterialTheme.shapes.small,
                                color = LiveEmeraldContainer,
                                border = BorderStroke(1.dp, LiveEmerald)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = LiveEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "AKTIF",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = LiveEmerald
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = { onSelectVehicle(vehicle.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("select_vehicle_${vehicle.id}"),
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CockpitSurfaceElevated,
                                    contentColor = TextHighContrast
                                ),
                                border = BorderStroke(1.dp, CockpitSurfaceBorder)
                            ) {
                                Text("PILIH", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        OutlinedButton(
                            onClick = { onEditVehicle(vehicle) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("edit_vehicle_${vehicle.id}"),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, RiderAmber)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = RiderAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "EDIT",
                                style = MaterialTheme.typography.labelLarge,
                                color = RiderAmber
                            )
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onAddAnotherVehicle,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("add_another_vehicle_button"),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.5.dp, LiveEmerald)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = LiveEmerald,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.garage_add_another),
                style = MaterialTheme.typography.labelLarge,
                color = LiveEmerald
            )
        }
    }
}

@Composable
fun VehicleTypeBadge(type: VehicleType, modifier: Modifier = Modifier) {
    val accent = vehicleTypeAccentColor(type)
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f))
    ) {
        Text(
            text = type.shortBadge,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

fun vehicleTypeIcon(type: VehicleType) = when (type) {
    VehicleType.MOTOR_BENSIN -> Icons.Rounded.TwoWheeler
    VehicleType.MOBIL -> Icons.Rounded.DirectionsCar
    VehicleType.LISTRIK_EV -> Icons.Rounded.ElectricBolt
}

fun vehicleTypeAccentColor(type: VehicleType): Color = when (type) {
    VehicleType.MOTOR_BENSIN -> RiderAmber
    VehicleType.MOBIL -> BoncengerCyan
    VehicleType.LISTRIK_EV -> LiveEmerald
}
