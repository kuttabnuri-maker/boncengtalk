package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.AudioDiagnostics
import com.example.network.AudioOutputMode
import com.example.network.AudioRouteState
import com.example.network.ConnectionStatus
import com.example.network.DspStatus
import com.example.network.IntercomRole
import com.example.network.RiderInfo
import com.example.network.SignalQuality
import com.example.network.TalkMode
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldContainer
import com.example.ui.theme.MuteCrimson
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.RiderAmberContainer
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary

@Composable
fun CockpitStatusHeader(
    connectionStatus: ConnectionStatus,
    signalQuality: SignalQuality,
    batteryPercent: Int,
    modifier: Modifier = Modifier
) {
    val (statusLabel, statusColor) = when (connectionStatus) {
        ConnectionStatus.IDLE -> stringResource(R.string.status_idle) to TextSecondary
        ConnectionStatus.ADVERTISING -> stringResource(R.string.status_advertising) to RiderAmber
        ConnectionStatus.DISCOVERING -> stringResource(R.string.status_discovering) to BoncengerCyan
        ConnectionStatus.CONNECTING -> stringResource(R.string.status_connecting) to RiderAmber
        ConnectionStatus.CONNECTED -> stringResource(R.string.status_connected) to LiveEmerald
        ConnectionStatus.RECONNECTING -> stringResource(R.string.status_reconnecting) to MuteCrimson
    }

    val batteryColor = when {
        batteryPercent <= 20 -> MuteCrimson
        batteryPercent <= 40 -> RiderAmber
        else -> LiveEmerald
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.app_name).uppercase(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
                modifier = Modifier.padding(start = 18.dp, top = 2.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (connectionStatus == ConnectionStatus.CONNECTED) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, CockpitSurfaceBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SignalBarsCanvas(quality = signalQuality)
                        Text(
                            text = when (signalQuality) {
                                SignalQuality.HIGH -> "KUAT"
                                SignalQuality.MEDIUM -> "STABIL"
                                SignalQuality.LOW -> "LEMAH"
                                SignalQuality.NONE -> "--"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (batteryPercent <= 20) {
                            Icons.Rounded.BatteryAlert
                        } else {
                            Icons.Rounded.BatteryFull
                        },
                        contentDescription = "Baterai $batteryPercent persen",
                        tint = batteryColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "$batteryPercent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = batteryColor
                    )
                }
            }
        }
    }
}

/**
 * Displays all connected touring riders ("X Rider Online") with a glowing emerald green
 * speaking indicator next to any rider currently talking.
 */
@Composable
fun ConnectedRidersCard(
    riders: List<RiderInfo>,
    role: IntercomRole,
    isAdvertisingOpen: Boolean,
    formattedDuration: String,
    diagnostics: AudioDiagnostics? = null,
    modifier: Modifier = Modifier
) {
    val onlineCount = riders.size
    val anySpeaking = riders.any { it.isSpeaking }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("connected_riders_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (anySpeaking) 1.5.dp else 1.dp,
            color = if (anySpeaking) LiveEmerald.copy(alpha = 0.75f) else CockpitSurfaceBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(LiveEmeraldContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = "$onlineCount Rider Online",
                            tint = LiveEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "$onlineCount Rider Online",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextHighContrast
                        )
                        Text(
                            text = if (role == IntercomRole.HOST_ROAD_CAPTAIN) {
                                "ROAD CAPTAIN • $formattedDuration"
                            } else {
                                "GRUP TOURING • $formattedDuration"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                if (role == IntercomRole.HOST_ROAD_CAPTAIN && isAdvertisingOpen) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = RiderAmberContainer,
                        border = BorderStroke(1.dp, RiderAmber.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "ROOM TERBUKA",
                            style = MaterialTheme.typography.labelSmall,
                            color = RiderAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = LiveEmeraldContainer,
                        border = BorderStroke(1.dp, LiveEmerald.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "P2P STAR",
                            style = MaterialTheme.typography.labelSmall,
                            color = LiveEmerald,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                riders.forEach { rider ->
                    RiderRosterRow(rider = rider)
                }
            }

            if (diagnostics != null) {
                val bwLabel = when (diagnostics.bandwidthQuality) {
                    SignalQuality.HIGH -> "High"
                    SignalQuality.MEDIUM -> "Med"
                    SignalQuality.LOW -> "Low"
                    SignalQuality.NONE -> "-"
                }
                val batchSuffix = if (diagnostics.frameDurationMs >= 60) " (${diagnostics.frameDurationMs}ms)" else ""
                Text(
                    text = "Q: ${diagnostics.rxQueueSize}/${diagnostics.rxQueueCapacity} · Drop: ${diagnostics.droppedPackets} · BW: $bwLabel$batchSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary.copy(alpha = 0.78f),
                    maxLines = 1,
                    modifier = Modifier.testTag("audio_diagnostics_line")
                )
            }
        }
    }
}

@Composable
private fun RiderRosterRow(rider: RiderInfo) {
    val rowBg by animateColorAsState(
        targetValue = if (rider.isSpeaking) {
            LiveEmeraldContainer.copy(alpha = 0.85f)
        } else {
            CockpitSurfaceElevated.copy(alpha = 0.72f)
        },
        label = "rider_row_bg"
    )
    val rowBorder by animateColorAsState(
        targetValue = if (rider.isSpeaking) LiveEmerald else CockpitSurfaceBorder.copy(alpha = 0.7f),
        label = "rider_row_border"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(rowBg)
            .border(if (rider.isSpeaking) 1.5.dp else 1.dp, rowBorder, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .testTag("rider_row_${rider.senderId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            // Glowing green indicator dot when speaking
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (rider.isSpeaking) LiveEmerald else CockpitSurfaceBorder)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Rounded.SportsMotorsports,
                contentDescription = null,
                tint = when {
                    rider.isSpeaking -> LiveEmerald
                    rider.isHost -> RiderAmber
                    else -> BoncengerCyan
                },
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = rider.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = TextHighContrast,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (rider.isLocalUser) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "(Anda)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (rider.isHost) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = RiderAmberContainer
                ) {
                    Text(
                        text = "HOST",
                        style = MaterialTheme.typography.labelSmall,
                        color = RiderAmber,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            if (rider.isSpeaking) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = LiveEmerald
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "${rider.displayName} sedang berbicara",
                            tint = OnAccentDark,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "BICARA",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnAccentDark,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else if (!rider.isLocalUser) {
                SignalBarsCanvas(quality = rider.signalQuality)
            }
        }
    }
}

@Composable
private fun SignalBarsCanvas(quality: SignalQuality) {
    val activeBars = when (quality) {
        SignalQuality.HIGH -> 3
        SignalQuality.MEDIUM -> 2
        SignalQuality.LOW -> 1
        SignalQuality.NONE -> 0
    }
    val activeColor = when (quality) {
        SignalQuality.HIGH -> LiveEmerald
        SignalQuality.MEDIUM -> RiderAmber
        SignalQuality.LOW -> MuteCrimson
        SignalQuality.NONE -> TextSecondary
    }

    Canvas(modifier = Modifier.size(width = 18.dp, height = 14.dp)) {
        val barWidth = size.width / 5f
        val gap = barWidth * 0.6f
        for (i in 0 until 3) {
            val fraction = (i + 1) / 3f
            val barHeight = size.height * fraction
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = if (i < activeBars) activeColor else CockpitSurfaceBorder,
                topLeft = Offset(x, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
    }
}

@Composable
fun AudioRouteSelectorCard(
    audioRoute: AudioRouteState,
    onSelectMode: (AudioOutputMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAccent = when (audioRoute.activeRouteType) {
        AudioOutputMode.AUTO_BLUETOOTH -> BoncengerCyan
        AudioOutputMode.WIRED_HEADSET -> LiveEmerald
        AudioOutputMode.PHONE_SPEAKER -> RiderAmber
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    Icon(
                        imageVector = when (audioRoute.activeRouteType) {
                            AudioOutputMode.AUTO_BLUETOOTH -> Icons.Rounded.BluetoothAudio
                            AudioOutputMode.WIRED_HEADSET -> Icons.Rounded.Headphones
                            AudioOutputMode.PHONE_SPEAKER -> Icons.Rounded.VolumeUp
                        },
                        contentDescription = stringResource(R.string.audio_output_title),
                        tint = activeAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "PERANGKAT AUDIO AKTIF",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = audioRoute.activeDeviceName,
                            style = MaterialTheme.typography.titleSmall,
                            color = activeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (audioRoute.isScoActive) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = BoncengerCyan.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, BoncengerCyan.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "SCO / TWS",
                            style = MaterialTheme.typography.labelSmall,
                            color = BoncengerCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioOutputChip(
                    label = "TWS / BT",
                    icon = Icons.Rounded.BluetoothAudio,
                    selected = audioRoute.selectedMode == AudioOutputMode.AUTO_BLUETOOTH,
                    accent = BoncengerCyan,
                    testTag = "audio_output_bluetooth_chip",
                    onClick = { onSelectMode(AudioOutputMode.AUTO_BLUETOOTH) },
                    modifier = Modifier.weight(1f)
                )
                AudioOutputChip(
                    label = "Kabel",
                    icon = Icons.Rounded.Headphones,
                    selected = audioRoute.selectedMode == AudioOutputMode.WIRED_HEADSET,
                    accent = LiveEmerald,
                    testTag = "audio_output_wired_chip",
                    onClick = { onSelectMode(AudioOutputMode.WIRED_HEADSET) },
                    modifier = Modifier.weight(1f)
                )
                AudioOutputChip(
                    label = "Speaker",
                    icon = Icons.Rounded.VolumeUp,
                    selected = audioRoute.selectedMode == AudioOutputMode.PHONE_SPEAKER,
                    accent = RiderAmber,
                    testTag = "audio_output_speaker_chip",
                    onClick = { onSelectMode(AudioOutputMode.PHONE_SPEAKER) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AudioOutputChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.2f) else CockpitSurfaceElevated,
        label = "audio_chip_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent else CockpitSurfaceBorder,
        label = "audio_chip_border"
    )

    Surface(
        modifier = modifier
            .height(50.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) accent else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) TextHighContrast else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun TalkModeToggleBar(
    talkMode: TalkMode,
    onSelectMode: (TalkMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TalkModeOption(
                title = stringResource(R.string.talk_mode_vox),
                icon = Icons.Rounded.RecordVoiceOver,
                selected = talkMode == TalkMode.ALWAYS_ON_VOX,
                testTag = "talk_mode_vox_button",
                onClick = { onSelectMode(TalkMode.ALWAYS_ON_VOX) },
                modifier = Modifier.weight(1f)
            )
            TalkModeOption(
                title = stringResource(R.string.talk_mode_ptt),
                icon = Icons.Rounded.TouchApp,
                selected = talkMode == TalkMode.PUSH_TO_TALK,
                testTag = "talk_mode_ptt_button",
                onClick = { onSelectMode(TalkMode.PUSH_TO_TALK) },
                modifier = Modifier.weight(1f)
            )
            TalkModeOption(
                title = stringResource(R.string.talk_mode_ptt_toggle),
                icon = Icons.Rounded.Mic,
                selected = talkMode == TalkMode.PTT_TOGGLE,
                testTag = "talk_mode_ptt_toggle_button",
                onClick = { onSelectMode(TalkMode.PTT_TOGGLE) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TalkModeOption(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) LiveEmeraldContainer else Color.Transparent,
        label = "talk_mode_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) LiveEmerald else Color.Transparent,
        label = "talk_mode_border"
    )

    Column(
        modifier = modifier
            .height(54.dp)
            .clip(MaterialTheme.shapes.small)
            .background(bgColor)
            .border(1.5.dp, borderColor, MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (selected) LiveEmerald else TextSecondary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) TextHighContrast else TextSecondary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun GiantVoiceControlButton(
    isMuted: Boolean,
    talkMode: TalkMode,
    isPttPressed: Boolean,
    isTransmitting: Boolean,
    micLevel: Float,
    onToggleMute: () -> Unit,
    onPttChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val isPttHold = talkMode == TalkMode.PUSH_TO_TALK
    val isPttToggle = talkMode == TalkMode.PTT_TOGGLE
    val isAnyPtt = isPttHold || isPttToggle

    val isActiveGreen = when {
        isMuted -> false
        isAnyPtt -> isPttPressed
        else -> true
    }

    val coreColor by animateColorAsState(
        targetValue = when {
            isMuted -> MuteCrimson
            isAnyPtt && !isPttPressed -> CockpitSurfaceElevated
            else -> LiveEmerald
        },
        animationSpec = spring(),
        label = "core_btn_color"
    )

    val ringColor by animateColorAsState(
        targetValue = when {
            isMuted -> MuteCrimson
            isAnyPtt && !isPttPressed -> RiderAmber
            else -> LiveEmerald
        },
        animationSpec = spring(),
        label = "ring_color"
    )

    val animatedLevel by animateFloatAsState(
        targetValue = if (isTransmitting) micLevel.coerceIn(0.15f, 1f) else 0f,
        animationSpec = tween(durationMillis = 80),
        label = "voice_pulse_level"
    )

    val buttonHeadline = when {
        isMuted -> stringResource(R.string.action_mute)
        isPttHold && isPttPressed -> stringResource(R.string.action_ptt_talking)
        isPttHold -> stringResource(R.string.action_ptt_hold)
        isPttToggle && isPttPressed -> stringResource(R.string.action_ptt_talking)
        isPttToggle -> stringResource(R.string.action_ptt_toggle_idle)
        else -> stringResource(R.string.action_unmute)
    }

    val buttonSubtext = when {
        isMuted -> "KETUK UNTUK AKTIFKAN"
        isPttHold && isPttPressed -> "LEPAS UNTUK BERHENTI"
        isPttHold -> "MODE PTT TAHAN"
        isPttToggle && isPttPressed -> stringResource(R.string.action_ptt_toggle_talking)
        isPttToggle -> "MODE PTT 1X KETUK"
        isTransmitting -> "SUARA TERKIRIM"
        else -> "KETUK UNTUK MUTE"
    }

    val interactionModifier = when {
        isPttHold && !isMuted -> {
            Modifier.pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPttChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onPttChanged(false)
                        }
                    }
                )
            }
        }

        isPttToggle && !isMuted -> {
            Modifier.clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onPttChanged(!isPttPressed)
            }
        }

        else -> {
            Modifier.clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onToggleMute()
            }
        }
    }

    Box(
        modifier = modifier
            .size(228.dp)
            .semantics { contentDescription = "$buttonHeadline. $buttonSubtext" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.41f
            val maxExtra = size.minDimension * 0.085f

            if (animatedLevel > 0.02f) {
                drawCircle(
                    color = ringColor.copy(alpha = 0.22f * animatedLevel),
                    radius = baseRadius + maxExtra * animatedLevel,
                    center = center
                )
                drawCircle(
                    color = ringColor.copy(alpha = 0.45f * animatedLevel),
                    radius = baseRadius + (maxExtra * 0.55f * animatedLevel),
                    center = center,
                    style = Stroke(width = 4.dp.toPx())
                )
            } else {
                drawCircle(
                    color = ringColor.copy(alpha = 0.25f),
                    radius = baseRadius + 6.dp.toPx(),
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        Box(
            modifier = Modifier
                .size(190.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            coreColor,
                            coreColor.copy(alpha = 0.82f)
                        )
                    )
                )
                .border(
                    width = 3.dp,
                    color = if (isAnyPtt && !isPttPressed && !isMuted) RiderAmber else TextHighContrast.copy(alpha = 0.22f),
                    shape = CircleShape
                )
                .then(interactionModifier)
                .testTag("giant_mute_ptt_button"),
            contentAlignment = Alignment.Center
        ) {
            val contentTint = if (isActiveGreen) OnAccentDark else TextHighContrast
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = when {
                        isMuted -> Icons.Rounded.MicOff
                        isAnyPtt && !isPttPressed -> Icons.Rounded.TouchApp
                        else -> Icons.Rounded.Mic
                    },
                    contentDescription = null,
                    tint = if (isAnyPtt && !isPttPressed && !isMuted) RiderAmber else contentTint,
                    modifier = Modifier.size(50.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = buttonHeadline,
                    style = MaterialTheme.typography.headlineSmall,
                    color = contentTint,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = buttonSubtext,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentTint.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoxWindFilterCard(
    micLevel: Float,
    voxThreshold: Float,
    isMuted: Boolean,
    talkMode: TalkMode,
    isTransmitting: Boolean,
    dspStatus: DspStatus,
    onVoxThresholdChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val thresholdPct = (voxThreshold * 100).toInt()
    val statusText = when {
        isMuted -> stringResource(R.string.vox_muted)
        talkMode == TalkMode.PUSH_TO_TALK && !isTransmitting -> stringResource(R.string.vox_ptt_idle)
        talkMode == TalkMode.PTT_TOGGLE && !isTransmitting -> "Ketuk tombol untuk mulai bicara"
        isTransmitting -> stringResource(R.string.vox_transmitting)
        else -> stringResource(R.string.vox_gated)
    }
    val statusColor = when {
        isMuted -> MuteCrimson
        isTransmitting -> LiveEmerald
        else -> RiderAmber
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Air,
                        contentDescription = stringResource(R.string.vox_title),
                        tint = RiderAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.vox_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = "$thresholdPct%",
                    style = MaterialTheme.typography.titleMedium,
                    color = RiderAmber
                )
            }

            LiveMicMeterCanvas(
                micLevel = if (isMuted) 0f else micLevel,
                voxThreshold = voxThreshold,
                showThresholdLine = talkMode == TalkMode.ALWAYS_ON_VOX,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DspBadge("G711", true)
                DspBadge("AEC", dspStatus.aecEnabled)
                DspBadge("NS", dspStatus.nsEnabled)
                DspBadge("AGC", dspStatus.agcEnabled)
            }

            Slider(
                value = voxThreshold,
                onValueChange = onVoxThresholdChange,
                valueRange = 0f..1f,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vox_threshold_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = RiderAmber,
                    activeTrackColor = RiderAmber,
                    inactiveTrackColor = CockpitSurfaceElevated
                )
            )
        }
    }
}

@Composable
private fun LiveMicMeterCanvas(
    micLevel: Float,
    voxThreshold: Float,
    showThresholdLine: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedLevel by animateFloatAsState(
        targetValue = micLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 60),
        label = "mic_meter_level"
    )

    Canvas(modifier = modifier) {
        val segments = 24
        val gap = 4.dp.toPx()
        val segWidth = (size.width - gap * (segments - 1)) / segments
        val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())

        for (i in 0 until segments) {
            val segFraction = (i + 1).toFloat() / segments.toFloat()
            val isLit = animatedLevel >= (i.toFloat() / segments.toFloat()) && animatedLevel > 0.015f
            val color = when {
                !isLit -> CockpitSurfaceElevated
                segFraction > 0.82f -> MuteCrimson
                segFraction > 0.58f -> RiderAmber
                else -> LiveEmerald
            }
            val left = i * (segWidth + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(left, 3.dp.toPx()),
                size = Size(segWidth, size.height - 6.dp.toPx()),
                cornerRadius = corner
            )
        }

        if (showThresholdLine) {
            val markerX = (size.width * voxThreshold.coerceIn(0.02f, 0.98f))
            drawLine(
                color = TextHighContrast,
                start = Offset(markerX, 0f),
                end = Offset(markerX, size.height),
                strokeWidth = 3.dp.toPx()
            )
        }
    }
}

@Composable
private fun DspBadge(label: String, enabled: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (enabled) LiveEmeraldContainer else CockpitSurfaceElevated,
        border = BorderStroke(1.dp, if (enabled) LiveEmerald.copy(alpha = 0.6f) else CockpitSurfaceBorder)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) LiveEmerald else TextSecondary,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun RadarPulseVisual(
    accentColor: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar_pulse")
    val ring1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring_1"
    )
    val ring2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, delayMillis = 600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring_2"
    )

    Box(
        modifier = modifier.size(176.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            listOf(ring1, ring2).forEach { progress ->
                val radius = maxR * (0.35f + 0.65f * progress)
                drawCircle(
                    color = accentColor.copy(alpha = (1f - progress) * 0.5f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }

        Box(
            modifier = Modifier
                .size(86.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.16f))
                .border(2.dp, accentColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(38.dp)
            )
        }
    }
}
