package com.example.garage

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.MuteCrimson
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import java.util.Calendar

@Composable
private fun garageTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = LiveEmerald,
    unfocusedBorderColor = CockpitSurfaceBorder,
    focusedContainerColor = CockpitSurfaceElevated,
    unfocusedContainerColor = CockpitSurfaceElevated,
    focusedTextColor = TextHighContrast,
    unfocusedTextColor = TextHighContrast,
    focusedLabelColor = LiveEmerald,
    unfocusedLabelColor = TextSecondary,
    cursorColor = LiveEmerald
)

@Composable
fun AddEditVehicleDialog(
    initialVehicle: Vehicle?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        type: VehicleType,
        plateNumber: String,
        odometerKm: Int,
        serviceIntervalKm: Int,
        lastServiceOdometerKm: Int,
        taxDueDateMillis: Long?,
        notes: String
    ) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val isEditing = initialVehicle != null
    val context = LocalContext.current

    var name by remember(initialVehicle) { mutableStateOf(initialVehicle?.name.orEmpty()) }
    var selectedType by remember(initialVehicle) {
        mutableStateOf(initialVehicle?.type ?: VehicleType.MOTOR_BENSIN)
    }
    var plateNumber by remember(initialVehicle) { mutableStateOf(initialVehicle?.plateNumber.orEmpty()) }
    var odometerText by remember(initialVehicle) {
        mutableStateOf(initialVehicle?.odometerKm?.toString().orEmpty())
    }
    var intervalText by remember(initialVehicle) {
        mutableStateOf(
            (initialVehicle?.serviceIntervalKm ?: VehicleType.MOTOR_BENSIN.defaultServiceIntervalKm).toString()
        )
    }
    var lastServiceText by remember(initialVehicle) {
        mutableStateOf(initialVehicle?.lastServiceOdometerKm?.toString().orEmpty())
    }
    var taxDueMillis by remember(initialVehicle) { mutableStateOf(initialVehicle?.taxDueDateMillis) }
    var notes by remember(initialVehicle) { mutableStateOf(initialVehicle?.notes.orEmpty()) }
    var intervalEditedManually by remember(initialVehicle) { mutableStateOf(isEditing) }

    val openDatePicker = {
        val cal = Calendar.getInstance().apply {
            taxDueMillis?.let { timeInMillis = it }
        }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    set(year, month, day, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                taxDueMillis = picked.timeInMillis
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = TextHighContrast,
        textContentColor = TextSecondary,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEditing) "Edit Kendaraan" else "Tambah Kendaraan",
                    style = MaterialTheme.typography.headlineSmall
                )
                if (isEditing && onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("dialog_delete_vehicle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Hapus Kendaraan",
                            tint = MuteCrimson
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Nama Kendaraan *") },
                    placeholder = { Text("ADV 160 / NMAX / Avanza / EV") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vehicle_name_input")
                )

                Text(
                    text = "Tipe Kendaraan",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VehicleType.entries.forEach { type ->
                        val selected = selectedType == type
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedType = type
                                if (!intervalEditedManually) {
                                    intervalText = type.defaultServiceIntervalKm.toString()
                                }
                            },
                            label = {
                                Text(
                                    text = type.displayName,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LiveEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = LiveEmerald,
                                containerColor = CockpitSurfaceElevated,
                                labelColor = TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = CockpitSurfaceBorder,
                                selectedBorderColor = LiveEmerald
                            ),
                            modifier = Modifier.testTag("vehicle_type_${type.name.lowercase()}")
                        )
                    }
                }

                OutlinedTextField(
                    value = plateNumber,
                    onValueChange = { plateNumber = it.uppercase().take(16) },
                    label = { Text("Plat Nomor (opsional)") },
                    placeholder = { Text("B 1234 XYZ") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vehicle_plate_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = odometerText,
                        onValueChange = { odometerText = it.filter { ch -> ch.isDigit() }.take(7) },
                        label = { Text("Odometer (km)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = garageTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vehicle_odometer_input")
                    )
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = {
                            intervalEditedManually = true
                            intervalText = it.filter { ch -> ch.isDigit() }.take(6)
                        },
                        label = {
                            Text(if (selectedType.isOilFree) "Interval Servis" else "Interval Oli")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = garageTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vehicle_interval_input")
                    )
                }

                OutlinedTextField(
                    value = lastServiceText,
                    onValueChange = { lastServiceText = it.filter { ch -> ch.isDigit() }.take(7) },
                    label = {
                        Text(
                            if (selectedType.isOilFree) {
                                "Odometer Servis Terakhir (km)"
                            } else {
                                "Odometer Ganti Oli Terakhir (km)"
                            }
                        )
                    },
                    placeholder = { Text("Sama dengan odometer bila kosong") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vehicle_last_service_input")
                )

                // Tax due date picker row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = openDatePicker,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("vehicle_tax_date_button"),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, if (taxDueMillis != null) RiderAmber else CockpitSurfaceBorder)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = if (taxDueMillis != null) RiderAmber else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = taxDueMillis?.let {
                                "STNK: ${GarageCalculations.formatDateId(it)}"
                            } ?: "Pilih Jatuh Tempo Pajak STNK",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (taxDueMillis != null) TextHighContrast else TextSecondary
                        )
                    }
                    if (taxDueMillis != null) {
                        IconButton(onClick = { taxDueMillis = null }) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "Hapus tanggal STNK",
                                tint = TextSecondary
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(180) },
                    label = { Text("Catatan (opsional)") },
                    placeholder = { Text("Contoh: Ukuran ban, tekanan angin, oli favorit") },
                    maxLines = 3,
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vehicle_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val odo = odometerText.toIntOrNull() ?: 0
                    val interval = (intervalText.toIntOrNull() ?: selectedType.defaultServiceIntervalKm)
                        .coerceAtLeast(100)
                    val lastSvc = lastServiceText.toIntOrNull() ?: odo
                    onSave(
                        name.trim(),
                        selectedType,
                        plateNumber.trim(),
                        odo,
                        interval,
                        lastSvc,
                        taxDueMillis,
                        notes.trim()
                    )
                },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_vehicle_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Text(
                    text = if (isEditing) "Simpan Perubahan" else "Simpan",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
fun QuickOdometerDialog(
    vehicle: Vehicle,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit
) {
    var odoText by remember(vehicle) { mutableStateOf(vehicle.odometerKm.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = TextHighContrast,
        title = {
            Text(
                text = "Update Odometer",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${vehicle.name} • Saat ini ${GarageCalculations.formatKm(vehicle.odometerKm)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = odoText,
                    onValueChange = { odoText = it.filter { ch -> ch.isDigit() }.take(7) },
                    label = { Text("Odometer Baru (km)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_odometer_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val value = odoText.toIntOrNull() ?: return@Button
                    onSave(value)
                },
                enabled = odoText.toIntOrNull() != null,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_quick_odometer_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Text("Perbarui", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
fun AddServiceRecordDialog(
    vehicle: Vehicle,
    onDismiss: () -> Unit,
    onSave: (
        dateMillis: Long,
        odometerKm: Int,
        title: String,
        isOilOrRoutineService: Boolean,
        costRupiah: Long,
        workshopName: String,
        notes: String
    ) -> Unit
) {
    val context = LocalContext.current
    val quickTitles = remember(vehicle.type) {
        if (vehicle.type.isOilFree) {
            listOf("Servis Berkala EV", "Cek Rem & Kampas", "Ganti Ban", "Cek Baterai & Kelistrikan")
        } else {
            listOf("Ganti Oli Mesin", "Servis Berkala", "Ganti Ban", "Cek Rem")
        }
    }

    var title by remember(vehicle.type) { mutableStateOf(quickTitles.first()) }
    var dateMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var odoText by remember(vehicle) { mutableStateOf(vehicle.odometerKm.toString()) }
    var isRoutine by remember { mutableStateOf(true) }
    var costText by remember { mutableStateOf("") }
    var workshop by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val openDatePicker = {
        val cal = Calendar.getInstance().apply { timeInMillis = dateMillis }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    set(year, month, day, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                dateMillis = picked.timeInMillis
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = TextHighContrast,
        textContentColor = TextSecondary,
        title = {
            Text(
                text = "Catat Servis • ${vehicle.name}",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickTitles.forEach { preset ->
                        val selected = title == preset
                        FilterChip(
                            selected = selected,
                            onClick = {
                                title = preset
                                isRoutine = preset.contains("Oli", ignoreCase = true) ||
                                    preset.contains("Servis", ignoreCase = true)
                            },
                            label = {
                                Text(preset, style = MaterialTheme.typography.labelSmall)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BoncengerCyan.copy(alpha = 0.2f),
                                selectedLabelColor = BoncengerCyan,
                                containerColor = CockpitSurfaceElevated,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(50) },
                    label = { Text("Judul Servis *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_title_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = odoText,
                        onValueChange = { odoText = it.filter { ch -> ch.isDigit() }.take(7) },
                        label = { Text("Odometer (km)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = garageTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("service_odometer_input")
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it.filter { ch -> ch.isDigit() }.take(9) },
                        label = { Text("Biaya (Rp)") },
                        placeholder = { Text("85000") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = garageTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("service_cost_input")
                    )
                }

                OutlinedButton(
                    onClick = openDatePicker,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, CockpitSurfaceBorder)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = BoncengerCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tanggal: ${GarageCalculations.formatDateId(dateMillis)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextHighContrast
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = isRoutine,
                        onCheckedChange = { isRoutine = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = LiveEmerald,
                            uncheckedColor = TextSecondary,
                            checkmarkColor = OnAccentDark
                        ),
                        modifier = Modifier.testTag("service_routine_checkbox")
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (vehicle.type.isOilFree) {
                            "Reset siklus servis berkala EV ke odometer ini"
                        } else {
                            "Reset siklus ganti oli / servis berkala ke odometer ini"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextHighContrast
                    )
                }

                OutlinedTextField(
                    value = workshop,
                    onValueChange = { workshop = it.take(50) },
                    label = { Text("Nama Bengkel (opsional)") },
                    placeholder = { Text("Contoh: AHASS / Bengkel Mandiri") },
                    singleLine = true,
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_workshop_input")
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(180) },
                    label = { Text("Catatan (opsional)") },
                    placeholder = { Text("Merek oli, suku cadang yang diganti, dll") },
                    maxLines = 3,
                    colors = garageTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeOdo = odoText.toIntOrNull() ?: vehicle.odometerKm
                    val safeCost = costText.toLongOrNull() ?: 0L
                    onSave(
                        dateMillis,
                        safeOdo,
                        title.trim(),
                        isRoutine,
                        safeCost,
                        workshop.trim(),
                        notes.trim()
                    )
                },
                enabled = title.trim().isNotEmpty(),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("save_service_record_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Text("Simpan Servis", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
fun ConfirmDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = "Hapus",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = TextHighContrast,
        textContentColor = TextSecondary,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_delete_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MuteCrimson,
                    contentColor = TextHighContrast
                )
            ) {
                Text(confirmLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}
