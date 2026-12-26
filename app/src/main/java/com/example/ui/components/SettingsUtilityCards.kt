package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.audio.LoopbackMode
import com.example.audio.LoopbackPhase
import com.example.audio.LoopbackState
import com.example.backup.BackupManager
import com.example.backup.BackupPreview
import com.example.backup.RestoreMode
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.BoncengerCyanContainer
import com.example.ui.theme.CockpitSurface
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupRestoreCard(
    isBusy: Boolean,
    onExportBackup: (Uri) -> Unit,
    onInspectBackup: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onInspectBackup(uri)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Backup,
                    contentDescription = "Cadangan & Pulihkan Data",
                    tint = BoncengerCyan,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cadangan & Pulihkan Data",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextHighContrast
                    )
                    Text(
                        text = "Ekspor & pulihkan setelan, garasi, serta riwayat rute secara offline (JSON).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = BoncengerCyan
                    )
                }
            }

            Button(
                onClick = {
                    exportLauncher.launch(BackupManager.buildDefaultBackupFileName())
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("settings_export_backup_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Backup,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Ekspor Cadangan JSON",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("settings_import_backup_button"),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.5.dp, BoncengerCyan)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = BoncengerCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Pulihkan dari File JSON",
                    style = MaterialTheme.typography.labelLarge,
                    color = BoncengerCyan,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun RestoreConfirmationDialog(
    preview: BackupPreview,
    onConfirm: (RestoreMode) -> Unit,
    onDismiss: () -> Unit
) {
    val dateLabel = remember(preview.exportedAtMillis) {
        if (preview.exportedAtMillis > 0L) {
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
                .format(Date(preview.exportedAtMillis))
        } else {
            "Tanggal tidak tercatat"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CockpitSurface,
        titleContentColor = TextHighContrast,
        textContentColor = TextSecondary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = BoncengerCyan
                )
                Text(
                    text = "Pulihkan Cadangan Data?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Ditemukan ${preview.vehicleCount} kendaraan, ${preview.serviceRecordCount} catatan servis, ${preview.rideCount} riwayat rute",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextHighContrast,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Dibuat: $dateLabel (Skema v${preview.schemaVersion})",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = "Pilih Gabungkan untuk menambah data baru tanpa menghapus data saat ini, atau Timpa Data Lokal untuk mengganti seluruh data dengan isi file cadangan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Button(
                    onClick = { onConfirm(RestoreMode.MERGE) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("restore_merge_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LiveEmerald,
                        contentColor = OnAccentDark
                    )
                ) {
                    Text(
                        text = "Gabungkan",
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = { onConfirm(RestoreMode.OVERWRITE) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("restore_overwrite_button"),
                    border = BorderStroke(1.5.dp, RiderAmber)
                ) {
                    Text(
                        text = "Timpa Data Lokal",
                        color = RiderAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("restore_cancel_button")
            ) {
                Text("Batal", color = TextSecondary)
            }
        }
    )
}

@Composable
fun SelfTestToolsCard(
    loopbackState: LoopbackState,
    voxThreshold: Float,
    isSessionActive: Boolean,
    isConnected: Boolean,
    isSimulatingRiders: Boolean,
    onSelectLoopbackMode: (LoopbackMode) -> Unit,
    onStartLoopback: (LoopbackMode) -> Unit,
    onStopLoopback: () -> Unit,
    onSetRiderSimulation: (Boolean) -> Unit,
    onTestQuickSignalTts: () -> Unit,
    onTestSosAlert: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartLoopback(loopbackState.mode)
        } else {
            Toast.makeText(
                context,
                "Izin mikrofon diperlukan untuk Tes Mic Loopback.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val startWithPermissionCheck = {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            onStartLoopback(loopbackState.mode)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (loopbackState.isRunning || isSimulatingRiders) RiderAmber else CockpitSurfaceBorder
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Collapsible header (48dp+ touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("settings_selftest_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(RiderAmberContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = "Alat Uji Sendirian (1 HP)",
                        tint = RiderAmber,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Alat Uji Sendirian (1 HP)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextHighContrast
                    )
                    Text(
                        text = when {
                            loopbackState.isRunning -> "Tes Mic Loopback sedang berjalan…"
                            isSimulatingRiders -> "Simulasi 2 rider aktif di Radar Kokpit"
                            else -> "Tes Mic Loopback G.711, Simulasi Radar, TTS & SOS"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (loopbackState.isRunning || isSimulatingRiders) RiderAmber else TextSecondary
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Tutup alat uji" else "Buka alat uji",
                    tint = TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    HorizontalDivider(color = CockpitSurfaceBorder)

                    // 1. Mic Loopback Tester
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = LiveEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "TES MIC LOOPBACK (G.711 µ-LAW)",
                                style = MaterialTheme.typography.labelMedium,
                                color = LiveEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = "Menguji jalur suara asli: AudioRecord → Filter Angin VOX → encode/decode G.711 µ-Law → AudioTrack.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        // Mode chips (feedback-safe)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LoopbackModeChip(
                                label = "Gema Langsung\n~0,7 dtk (TWS)",
                                icon = Icons.Rounded.Headset,
                                selected = loopbackState.mode == LoopbackMode.LIVE_ECHO,
                                testTag = "loopback_mode_echo_chip",
                                onClick = { onSelectLoopbackMode(LoopbackMode.LIVE_ECHO) },
                                modifier = Modifier.weight(1f)
                            )
                            LoopbackModeChip(
                                label = "Rekam 4 Detik\n& Putar (Speaker)",
                                icon = Icons.Rounded.VolumeUp,
                                selected = loopbackState.mode == LoopbackMode.RECORD_4S_PLAYBACK,
                                testTag = "loopback_mode_record_chip",
                                onClick = { onSelectLoopbackMode(LoopbackMode.RECORD_4S_PLAYBACK) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Live VU Meter & VOX Gate status
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = CockpitSurfaceElevated,
                            border = BorderStroke(1.dp, CockpitSurfaceBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = loopbackState.statusText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextHighContrast,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val gateColor = if (loopbackState.isGateOpen) LiveEmerald else TextSecondary
                                    val gateBg = if (loopbackState.isGateOpen) LiveEmeraldContainer else CockpitSurface
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = gateBg,
                                        border = BorderStroke(1.dp, gateColor.copy(alpha = 0.7f))
                                    ) {
                                        Text(
                                            text = if (loopbackState.isGateOpen) "Gate VOX Terbuka" else "Gate VOX Tertutup",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = gateColor,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                LoopbackVuMeterCanvas(
                                    level = loopbackState.micLevel,
                                    voxThreshold = voxThreshold,
                                    isGateOpen = loopbackState.isGateOpen,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(14.dp)
                                )

                                if (loopbackState.phase == LoopbackPhase.RECORDING ||
                                    loopbackState.phase == LoopbackPhase.PLAYING_BACK
                                ) {
                                    LinearProgressIndicator(
                                        progress = { loopbackState.progress.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(MaterialTheme.shapes.small),
                                        color = if (loopbackState.phase == LoopbackPhase.RECORDING) RiderAmber else BoncengerCyan,
                                        trackColor = CockpitSurface
                                    )
                                }
                            }
                        }

                        if (isSessionActive) {
                            Text(
                                text = "Putuskan sesi Konvoi terlebih dahulu untuk menjalankan Tes Mic Loopback.",
                                style = MaterialTheme.typography.bodySmall,
                                color = RiderAmber
                            )
                        }

                        val errText = loopbackState.errorMessage
                        if (!errText.isNullOrBlank()) {
                            Text(
                                text = errText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MuteCrimson
                            )
                        }

                        Button(
                            onClick = {
                                if (loopbackState.isRunning) {
                                    onStopLoopback()
                                } else {
                                    startWithPermissionCheck()
                                }
                            },
                            enabled = loopbackState.isRunning || !isSessionActive,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("loopback_toggle_button"),
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (loopbackState.isRunning) MuteCrimson else LiveEmerald,
                                contentColor = if (loopbackState.isRunning) Color.White else OnAccentDark
                            )
                        ) {
                            Icon(
                                imageVector = if (loopbackState.isRunning) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (loopbackState.isRunning) "Hentikan Tes" else "Mulai Tes Mic",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    HorizontalDivider(color = CockpitSurfaceBorder)

                    // 2. Rider Simulation Mode (1 Phone)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = "Simulasikan 2 Rider di Radar",
                                tint = BoncengerCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Simulasikan 2 Rider di Radar",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextHighContrast
                                )
                                Text(
                                    text = "Menampilkan Budi (Sim) ~35 m dan Siti (Sim) ~120 m di Radar Kokpit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = isSimulatingRiders,
                                enabled = !isConnected,
                                onCheckedChange = onSetRiderSimulation,
                                modifier = Modifier.testTag("settings_simulate_riders_switch"),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = OnAccentDark,
                                    checkedTrackColor = BoncengerCyan,
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = CockpitSurfaceElevated
                                )
                            )
                        }

                        if (isConnected) {
                            Text(
                                text = "Simulasi otomatis nonaktif saat terhubung ke room asli.",
                                style = MaterialTheme.typography.bodySmall,
                                color = RiderAmber
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onTestQuickSignalTts,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("settings_test_tts_signal_button"),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.5.dp, RiderAmber)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = null,
                                    tint = RiderAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Tes Sinyal TTS",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = RiderAmber,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = onTestSosAlert,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("settings_test_sos_button"),
                                shape = MaterialTheme.shapes.medium,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MuteCrimsonContainer,
                                    contentColor = MuteCrimson
                                ),
                                border = BorderStroke(1.5.dp, MuteCrimson)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Emergency,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Tes Darurat SOS",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
private fun LoopbackModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (selected) BoncengerCyan else CockpitSurfaceBorder
    val bg = if (selected) BoncengerCyanContainer else CockpitSurfaceElevated
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(58.dp)
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, accent)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) BoncengerCyan else TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) TextHighContrast else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun LoopbackVuMeterCanvas(
    level: Float,
    voxThreshold: Float,
    isGateOpen: Boolean,
    modifier: Modifier = Modifier
) {
    val fillColor = when {
        isGateOpen -> LiveEmerald
        level > 0.02f -> RiderAmber
        else -> TextSecondary.copy(alpha = 0.4f)
    }
    Canvas(modifier = modifier) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = Color(0xFF1B2430),
            size = size,
            cornerRadius = radius
        )
        val clampedLevel = level.coerceIn(0f, 1f)
        if (clampedLevel > 0.01f) {
            drawRoundRect(
                color = fillColor,
                size = Size(size.width * clampedLevel, size.height),
                cornerRadius = radius
            )
        }
        val markerX = (size.width * voxThreshold.coerceIn(0f, 1f))
            .coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
        drawLine(
            color = Color.White,
            start = Offset(markerX, 0f),
            end = Offset(markerX, size.height),
            strokeWidth = 2.5.dp.toPx()
        )
    }
}
