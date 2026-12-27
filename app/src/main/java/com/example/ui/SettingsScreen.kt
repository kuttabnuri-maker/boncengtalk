package com.example.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.network.AudioOutputMode
import com.example.network.IntercomUiState
import com.example.network.RiderRole
import com.example.ui.components.VoxWindFilterCard
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.example.update.UpdateState

/**
 * Lean, high-contrast OLED Settings screen organized as thin single-line rows
 * grouped cleanly into Profil, Audio & Kontrol, Sistem & Baterai, and Aplikasi.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: IntercomUiState,
    isGpsRecording: Boolean,
    appVersionName: String,
    updateState: UpdateState,
    onRiderNameChange: (String) -> Unit,
    onRiderRoleChange: (RiderRole) -> Unit,
    onMotorNameChange: (String) -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit,
    onVoxThresholdChange: (Float) -> Unit,
    onRogerBeepChange: (Boolean) -> Unit,
    onVolumeDownPttChange: (Boolean) -> Unit,
    onAutoDuckingChange: (Boolean) -> Unit,
    onCheckUpdateManually: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showNameDialog by remember { mutableStateOf(false) }
    var showRoleDialog by remember { mutableStateOf(false) }
    var showMotorDialog by remember { mutableStateOf(false) }
    var showAudioOutputDialog by remember { mutableStateOf(false) }
    var showVoxSheet by remember { mutableStateOf(false) }

    var isBatteryUnrestricted by remember {
        mutableStateOf(isIgnoringBatteryOptimizations(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryUnrestricted = isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isCheckingUpdate = updateState is UpdateState.Checking
    val availableRelease = (updateState as? UpdateState.UpdateAvailable)?.release
    val audioStatusLabel = if (uiState.isSessionActive) "aktif" else "siaga"
    val gpsStatusLabel = if (isGpsRecording || uiState.isConnected) "aktif" else "siaga"
    val versionStatusLabel = when (updateState) {
        is UpdateState.Checking -> "Memeriksa…"
        is UpdateState.UpdateAvailable -> "v${updateState.release.versionName} tersedia"
        is UpdateState.Downloading -> "Mengunduh…"
        else -> "Terbaru"
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title).uppercase(),
                style = MaterialTheme.typography.headlineSmall,
                color = TextHighContrast,
                modifier = Modifier.padding(top = 2.dp)
            )

            // PROFIL
            SettingsSectionGroup(title = "PROFIL") {
                SettingsValueRow(
                    icon = Icons.Rounded.Person,
                    iconTint = LiveEmerald,
                    title = "Nama Rider",
                    value = uiState.localDeviceName.ifBlank { "Rider" },
                    testTag = "settings_row_rider_name",
                    onClick = { showNameDialog = true }
                )
                SettingsRowDivider()
                SettingsValueRow(
                    icon = Icons.Rounded.Groups,
                    iconTint = BoncengerCyan,
                    title = "Peran",
                    value = uiState.riderRole.label,
                    testTag = "settings_row_rider_role",
                    onClick = { showRoleDialog = true }
                )
                SettingsRowDivider()
                SettingsValueRow(
                    icon = Icons.Rounded.TwoWheeler,
                    iconTint = RiderAmber,
                    title = "Nama Motor",
                    value = uiState.motorName.ifBlank { "Opsional" },
                    valueColor = if (uiState.motorName.isBlank()) TextSecondary else TextHighContrast,
                    testTag = "settings_row_motor_name",
                    onClick = { showMotorDialog = true }
                )
            }

            // AUDIO & KONTROL
            SettingsSectionGroup(title = "AUDIO & KONTROL") {
                SettingsValueRow(
                    icon = Icons.Rounded.Headphones,
                    iconTint = BoncengerCyan,
                    title = "Output Audio",
                    value = uiState.audioRoute.selectedMode.shortLabel(),
                    testTag = "settings_row_audio_output",
                    onClick = { showAudioOutputDialog = true }
                )
                SettingsRowDivider()
                SettingsValueRow(
                    icon = Icons.Rounded.Air,
                    iconTint = RiderAmber,
                    title = "Sensitivitas VOX (Filter Angin)",
                    value = "${(uiState.voxThreshold * 100).toInt()}%",
                    testTag = "settings_row_vox_sensitivity",
                    onClick = { showVoxSheet = true }
                )
                SettingsRowDivider()
                SettingsSwitchRow(
                    icon = Icons.Rounded.GraphicEq,
                    iconTint = LiveEmerald,
                    title = "Nada Konfirmasi (Roger Beep)",
                    checked = uiState.rogerBeepEnabled,
                    testTag = "settings_roger_beep_switch",
                    onCheckedChange = onRogerBeepChange
                )
                SettingsRowDivider()
                SettingsSwitchRow(
                    icon = Icons.Rounded.VolumeDown,
                    iconTint = RiderAmber,
                    title = "PTT Tombol Volume Bawah",
                    checked = uiState.volumeDownPttEnabled,
                    testTag = "settings_volume_ptt_switch",
                    onCheckedChange = onVolumeDownPttChange
                )
                SettingsRowDivider()
                SettingsSwitchRow(
                    icon = Icons.Rounded.VolumeMute,
                    iconTint = BoncengerCyan,
                    title = "Auto-Ducking (Kecilkan Musik/Maps)",
                    checked = uiState.autoDuckingEnabled,
                    testTag = "settings_auto_ducking_switch",
                    onCheckedChange = onAutoDuckingChange
                )
            }

            // SISTEM & BATERAI
            SettingsSectionGroup(title = "SISTEM & BATERAI") {
                SettingsInfoRow(
                    icon = Icons.Rounded.Bolt,
                    iconTint = if (uiState.isSessionActive || isGpsRecording) LiveEmerald else TextSecondary,
                    title = "Status Daya",
                    value = "Audio: $audioStatusLabel · GPS: $gpsStatusLabel",
                    valueColor = if (uiState.isSessionActive || isGpsRecording) LiveEmerald else TextSecondary,
                    testTag = "settings_row_power_status"
                )
                SettingsRowDivider()
                SettingsValueRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    iconTint = if (isBatteryUnrestricted) LiveEmerald else RiderAmber,
                    title = "Berjalan di Latar Belakang",
                    value = if (isBatteryUnrestricted) {
                        "Sudah diizinkan"
                    } else {
                        "Belum diizinkan · Ketuk untuk atur"
                    },
                    valueColor = if (isBatteryUnrestricted) LiveEmerald else RiderAmber,
                    testTag = "settings_battery_stability_button",
                    onClick = { openBatteryOptimizationSettings(context) }
                )
            }

            // APLIKASI
            SettingsSectionGroup(title = "APLIKASI") {
                SettingsValueRow(
                    icon = Icons.Rounded.Info,
                    iconTint = TextSecondary,
                    title = "Versi app",
                    value = "v$appVersionName · $versionStatusLabel",
                    valueColor = if (availableRelease != null) LiveEmerald else TextSecondary,
                    trailingContent = if (isCheckingUpdate) {
                        {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = BoncengerCyan
                            )
                        }
                    } else {
                        null
                    },
                    testTag = "settings_check_update_button",
                    onClick = {
                        if (!isCheckingUpdate) {
                            onCheckUpdateManually()
                        }
                    }
                )

                if (availableRelease != null) {
                    SettingsRowDivider()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = onCheckUpdateManually,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_install_update_button"),
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LiveEmerald,
                                contentColor = OnAccentDark
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = "Update tersedia",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Update ke v${availableRelease.versionName}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showNameDialog) {
        TextEditSettingDialog(
            title = "Nama Rider",
            initialValue = uiState.localDeviceName,
            placeholder = "Contoh: Budi, Raka, Dina",
            allowEmpty = false,
            testTag = "settings_rider_name_input",
            onDismiss = { showNameDialog = false },
            onSave = { newName ->
                onRiderNameChange(newName.trim())
                showNameDialog = false
            }
        )
    }

    if (showMotorDialog) {
        TextEditSettingDialog(
            title = "Nama Motor",
            initialValue = uiState.motorName,
            placeholder = "Honda ADV 160",
            allowEmpty = true,
            testTag = "settings_motor_name_input",
            onDismiss = { showMotorDialog = false },
            onSave = { newMotor ->
                onMotorNameChange(newMotor.trim())
                showMotorDialog = false
            }
        )
    }

    if (showRoleDialog) {
        OptionPickerDialog(
            title = "Pilih Peran",
            options = RiderRole.entries.map { role -> role to role.label },
            selected = uiState.riderRole,
            onDismiss = { showRoleDialog = false },
            onSelect = { role ->
                onRiderRoleChange(role)
                showRoleDialog = false
            }
        )
    }

    if (showAudioOutputDialog) {
        OptionPickerDialog(
            title = "Output Audio",
            options = AudioOutputMode.entries.map { mode -> mode to mode.shortLabel() },
            selected = uiState.audioRoute.selectedMode,
            onDismiss = { showAudioOutputDialog = false },
            onSelect = { mode ->
                onSelectAudioOutput(mode)
                showAudioOutputDialog = false
            }
        )
    }

    if (showVoxSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showVoxSheet = false },
            sheetState = sheetState,
            containerColor = CockpitSurface,
            contentColor = TextHighContrast
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VoxWindFilterCard(
                    micLevel = uiState.micLevel,
                    voxThreshold = uiState.voxThreshold,
                    isMuted = uiState.isMuted,
                    talkMode = uiState.talkMode,
                    isTransmitting = uiState.isTransmitting,
                    onVoxThresholdChange = onVoxThresholdChange
                )
                Text(
                    text = "Naikkan ambang batas saat melaju kencang agar suara angin tidak memicu mikrofon.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

private fun AudioOutputMode.shortLabel(): String = when (this) {
    AudioOutputMode.AUTO_BLUETOOTH -> "Otomatis / Bluetooth"
    AudioOutputMode.WIRED_HEADSET -> "Headset Kabel"
    AudioOutputMode.PHONE_SPEAKER -> "Speaker"
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        ?: return false
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = CockpitSurface,
            border = BorderStroke(1.dp, CockpitSurfaceBorder)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 48.dp, end = 14.dp),
        thickness = 1.dp,
        color = CockpitSurfaceBorder
    )
}

@Composable
private fun SettingsValueRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    value: String,
    testTag: String,
    valueColor: Color = TextSecondary,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = TextHighContrast,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (trailingContent != null) {
            trailingContent()
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SettingsInfoRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    value: String,
    testTag: String,
    valueColor: Color = TextSecondary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(testTag)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = TextHighContrast,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = TextHighContrast,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentDark,
                checkedTrackColor = LiveEmerald,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = CockpitSurfaceElevated
            )
        )
    }
}

@Composable
private fun TextEditSettingDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    allowEmpty: Boolean,
    testTag: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draft by remember(initialValue) { mutableStateOf(initialValue) }
    val canSave = allowEmpty || draft.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CockpitSurfaceElevated,
        titleContentColor = TextHighContrast,
        textContentColor = TextHighContrast,
        title = {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(32) },
                singleLine = true,
                placeholder = {
                    Text(
                        text = placeholder,
                        color = TextSecondary.copy(alpha = 0.65f)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag),
                shape = MaterialTheme.shapes.small,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LiveEmerald,
                    unfocusedBorderColor = CockpitSurfaceBorder,
                    focusedContainerColor = CockpitSurface,
                    unfocusedContainerColor = CockpitSurface,
                    focusedTextColor = TextHighContrast,
                    unfocusedTextColor = TextHighContrast,
                    cursorColor = LiveEmerald
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draft) },
                enabled = canSave,
                modifier = Modifier.testTag("settings_dialog_save_button")
            ) {
                Text(
                    text = "Simpan",
                    color = if (canSave) LiveEmerald else TextSecondary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun <T> OptionPickerDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CockpitSurfaceElevated,
        titleContentColor = TextHighContrast,
        textContentColor = TextHighContrast,
        title = {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(value) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RadioButton(
                            selected = value == selected,
                            onClick = { onSelect(value) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = LiveEmerald,
                                unselectedColor = TextSecondary
                            )
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextHighContrast
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Tutup", color = TextSecondary)
            }
        }
    )
}
