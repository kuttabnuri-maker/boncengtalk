package com.example.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.LoopbackMode
import com.example.audio.LoopbackState
import com.example.backup.BackupPreview
import com.example.backup.RestoreMode
import com.example.network.AudioOutputMode
import com.example.network.IntercomUiState
import com.example.ui.components.AudioRouteSelectorCard
import com.example.ui.components.BackupRestoreCard
import com.example.ui.components.RestoreConfirmationDialog
import com.example.ui.components.SelfTestToolsCard
import com.example.ui.components.VoxWindFilterCard
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.example.update.UpdateState

/**
 * Dedicated Settings ("Setelan") tab keeping configuration out of the Konvoi riding screen:
 * - Rider Name input (auto-saved in SharedPreferences)
 * - Default Audio Output selector (TWS / Kabel / Speaker)
 * - Wind Filter (VOX) threshold slider + live mic meter + DSP badges
 * - Roger Beep & Volume Down PTT toggles
 * - Background Battery Stability shortcut
 * - App Version (`BuildConfig.VERSION_NAME`) & manual "Cek Update" (GitHub Releases)
 */
@Composable
fun SettingsScreen(
    uiState: IntercomUiState,
    appVersionName: String,
    updateState: UpdateState,
    loopbackState: LoopbackState = LoopbackState(),
    pendingBackupPreview: BackupPreview? = null,
    isBackupBusy: Boolean = false,
    onRiderNameChange: (String) -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit,
    onVoxThresholdChange: (Float) -> Unit,
    onRogerBeepChange: (Boolean) -> Unit = {},
    onVolumeDownPttChange: (Boolean) -> Unit = {},
    onAutoDuckingChange: (Boolean) -> Unit = {},
    onExportBackup: (Uri) -> Unit = {},
    onInspectBackup: (Uri) -> Unit = {},
    onConfirmRestore: (RestoreMode) -> Unit = {},
    onDismissBackupPreview: () -> Unit = {},
    onSelectLoopbackMode: (LoopbackMode) -> Unit = {},
    onStartLoopback: (LoopbackMode) -> Unit = {},
    onStopLoopback: () -> Unit = {},
    onSetRiderSimulation: (Boolean) -> Unit = {},
    onTestQuickSignalTts: () -> Unit = {},
    onTestSosAlert: () -> Unit = {},
    onCheckUpdateManually: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isCheckingUpdate = updateState is UpdateState.Checking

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
                    text = stringResource(R.string.settings_title).uppercase(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextHighContrast
                )
                Text(
                    text = "Identitas rider, audio Bluetooth, filter angin & pembaruan",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }

            // Rider Name Input Card (SharedPreferences auto-save)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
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
                            .testTag("settings_rider_name_input"),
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

                    Text(
                        text = "Tersimpan otomatis di perangkat dan ditampilkan ke rider lain saat Konvoi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            // Default Audio Output Selector (TWS / Kabel / Speaker)
            AudioRouteSelectorCard(
                audioRoute = uiState.audioRoute,
                onSelectMode = onSelectAudioOutput
            )

            // Wind Filter (VOX) Slider + Live Mic Meter + DSP Badges
            VoxWindFilterCard(
                micLevel = uiState.micLevel,
                voxThreshold = uiState.voxThreshold,
                isMuted = uiState.isMuted,
                talkMode = uiState.talkMode,
                isTransmitting = uiState.isTransmitting,
                dspStatus = uiState.dspStatus,
                onVoxThresholdChange = onVoxThresholdChange
            )

            // Roger Beep & Hardware Volume PTT Toggles
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.GraphicEq,
                        iconTint = LiveEmerald,
                        title = stringResource(R.string.settings_roger_beep_title),
                        description = stringResource(R.string.settings_roger_beep_desc),
                        checked = uiState.rogerBeepEnabled,
                        testTag = "settings_roger_beep_switch",
                        onCheckedChange = onRogerBeepChange
                    )

                    SettingsToggleRow(
                        icon = Icons.Rounded.VolumeDown,
                        iconTint = RiderAmber,
                        title = stringResource(R.string.settings_volume_ptt_title),
                        description = stringResource(R.string.settings_volume_ptt_desc),
                        checked = uiState.volumeDownPttEnabled,
                        testTag = "settings_volume_ptt_switch",
                        onCheckedChange = onVolumeDownPttChange
                    )

                    SettingsToggleRow(
                        icon = Icons.Rounded.VolumeMute,
                        iconTint = BoncengerCyan,
                        title = "Auto-Ducking (Kecilkan Musik/Maps)",
                        description = "Otomatis mengecilkan volume Spotify/Google Maps saat ada suara interkom, TTS, atau tes mic.",
                        checked = uiState.autoDuckingEnabled,
                        testTag = "settings_auto_ducking_switch",
                        onCheckedChange = onAutoDuckingChange
                    )
                }
            }

            // Background Stability Card (NO REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission needed)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = stringResource(R.string.settings_battery_title),
                            tint = RiderAmber,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_battery_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextHighContrast
                            )
                            Text(
                                text = stringResource(R.string.settings_battery_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val opened = runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.isSuccess
                            if (!opened) {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("settings_battery_stability_button"),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.5.dp, RiderAmber)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_battery_button),
                            style = MaterialTheme.typography.labelLarge,
                            color = RiderAmber,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Version Info & Manual GitHub Releases Update Check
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = BoncengerCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_app_version_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextHighContrast
                                )
                                Text(
                                    text = "BoncengTalk v$appVersionName • GitHub Releases",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onCheckUpdateManually,
                        enabled = !isCheckingUpdate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("settings_check_update_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BoncengerCyan,
                            contentColor = OnAccentDark
                        )
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = OnAccentDark
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isCheckingUpdate) "MEMERIKSA PEMBARUAN…" else "CEK UPDATE",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Offline Backup & Restore JSON (SAF)
            BackupRestoreCard(
                isBusy = isBackupBusy,
                onExportBackup = onExportBackup,
                onInspectBackup = onInspectBackup
            )

            // Collapsible 1-Phone Self-Test Tools (Mic Loopback G.711 + Rider Simulation + TTS/SOS)
            SelfTestToolsCard(
                loopbackState = loopbackState,
                voxThreshold = uiState.voxThreshold,
                isSessionActive = uiState.isSessionActive,
                isConnected = uiState.isConnected,
                isSimulatingRiders = uiState.isSimulatingRiders,
                onSelectLoopbackMode = onSelectLoopbackMode,
                onStartLoopback = onStartLoopback,
                onStopLoopback = onStopLoopback,
                onSetRiderSimulation = onSetRiderSimulation,
                onTestQuickSignalTts = onTestQuickSignalTts,
                onTestSosAlert = onTestSosAlert
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (pendingBackupPreview != null) {
        RestoreConfirmationDialog(
            preview = pendingBackupPreview,
            onConfirm = onConfirmRestore,
            onDismiss = onDismissBackupPreview
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    title: String,
    description: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = TextHighContrast
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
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
