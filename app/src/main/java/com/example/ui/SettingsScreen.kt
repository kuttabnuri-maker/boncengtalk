package com.example.ui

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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.AudioOutputMode
import com.example.network.IntercomUiState
import com.example.ui.components.AudioRouteSelectorCard
import com.example.ui.components.VoxWindFilterCard
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.example.update.UpdateState

/**
 * Dedicated Settings ("Setelan") tab keeping configuration out of the Konvoi riding screen:
 * - Rider Name input (auto-saved in SharedPreferences)
 * - Default Audio Output selector (TWS / Kabel / Speaker)
 * - Wind Filter (VOX) threshold slider + live mic meter + DSP badges
 * - App Version (`BuildConfig.VERSION_NAME`) & manual "Cek Update" (GitHub Releases)
 */
@Composable
fun SettingsScreen(
    uiState: IntercomUiState,
    appVersionName: String,
    updateState: UpdateState,
    onRiderNameChange: (String) -> Unit,
    onSelectAudioOutput: (AudioOutputMode) -> Unit,
    onVoxThresholdChange: (Float) -> Unit,
    onCheckUpdateManually: () -> Unit,
    modifier: Modifier = Modifier
) {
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

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
