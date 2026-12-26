package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.network.ControlAlert
import com.example.network.IntercomPacketProtocol
import com.example.network.QuickSignalCode
import com.example.ui.theme.BoncengerCyan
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
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private fun generateQrBitmap(content: String, sizePx: Int = 560): Bitmap? {
    return runCatching {
        BarcodeEncoder().encodeBitmap(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    }.getOrNull()
}

@Composable
fun HostQrPinDialog(
    roomPin: String,
    isEditable: Boolean,
    onPinChange: (String) -> Unit,
    onRegeneratePin: () -> Unit,
    onStartHost: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val qrContent = remember(roomPin) { IntercomPacketProtocol.buildQrContent(roomPin) }
    val qrBitmap = remember(qrContent) {
        if (IntercomPacketProtocol.isValidPin(roomPin)) generateQrBitmap(qrContent) else null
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
                    imageVector = Icons.Rounded.QrCode2,
                    contentDescription = null,
                    tint = RiderAmber
                )
                Text(
                    text = stringResource(R.string.pin_dialog_host_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = RiderAmberContainer,
                    border = BorderStroke(1.5.dp, RiderAmber)
                ) {
                    Text(
                        text = roomPin.padEnd(4, '-'),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 10.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = RiderAmber,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
                    )
                }

                if (qrBitmap != null) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = Color.White,
                        border = BorderStroke(2.dp, CockpitSurfaceBorder)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Code Konvoi PIN $roomPin",
                            modifier = Modifier
                                .size(200.dp)
                                .padding(10.dp)
                        )
                    }
                    Text(
                        text = qrContent,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = TextSecondary
                    )
                }

                if (isEditable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = roomPin,
                            onValueChange = { onPinChange(IntercomPacketProtocol.sanitizePin(it)) },
                            label = { Text(stringResource(R.string.pin_input_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("host_pin_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = RiderAmber,
                                unfocusedBorderColor = CockpitSurfaceBorder,
                                focusedContainerColor = CockpitSurfaceElevated,
                                unfocusedContainerColor = CockpitSurfaceElevated,
                                focusedTextColor = TextHighContrast,
                                unfocusedTextColor = TextHighContrast,
                                cursorColor = RiderAmber
                            )
                        )
                        IconButton(
                            onClick = onRegeneratePin,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("host_pin_regenerate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Acak PIN baru",
                                tint = RiderAmber
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Arahkan HP rider lain untuk memindai QR ini atau masukkan 4 digit PIN di atas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        },
        confirmButton = {
            if (onStartHost != null) {
                Button(
                    onClick = onStartHost,
                    enabled = IntercomPacketProtocol.isValidPin(roomPin),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("host_qr_start_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RiderAmber,
                        contentColor = OnAccentDark
                    )
                ) {
                    Text("Buka Room", fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Tutup", color = LiveEmerald)
                }
            }
        },
        dismissButton = {
            if (onStartHost != null) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Batal", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
fun MemberJoinPinDialog(
    initialPin: String,
    onJoinWithPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf(IntercomPacketProtocol.sanitizePin(initialPin)) }

    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val raw = result.contents
        if (!raw.isNullOrBlank()) {
            val extractedPin = IntercomPacketProtocol.parseQrPin(raw)
            if (extractedPin != null) {
                pinInput = extractedPin
                onJoinWithPin(extractedPin)
            } else {
                Toast.makeText(
                    context,
                    "QR bukan kode room BoncengTalk yang valid.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val startQrScan = {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Arahkan kamera ke QR Konvoi Host")
            setBeepEnabled(true)
            setOrientationLocked(false)
        }
        qrScanLauncher.launch(options)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startQrScan()
        } else {
            Toast.makeText(
                context,
                "Izin kamera diperlukan untuk memindai QR Konvoi.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CockpitSurface,
        titleContentColor = TextHighContrast,
        textContentColor = TextSecondary,
        title = {
            Text(
                text = stringResource(R.string.pin_dialog_member_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Masukkan 4 digit PIN Room dari Road Captain atau pindai QR Code konvoi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = IntercomPacketProtocol.sanitizePin(it) },
                        label = { Text(stringResource(R.string.pin_input_label)) },
                        placeholder = { Text("4829") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("member_pin_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BoncengerCyan,
                            unfocusedBorderColor = CockpitSurfaceBorder,
                            focusedContainerColor = CockpitSurfaceElevated,
                            unfocusedContainerColor = CockpitSurfaceElevated,
                            focusedTextColor = TextHighContrast,
                            unfocusedTextColor = TextHighContrast,
                            cursorColor = BoncengerCyan
                        )
                    )

                    Button(
                        onClick = { onJoinWithPin(pinInput) },
                        enabled = IntercomPacketProtocol.isValidPin(pinInput),
                        modifier = Modifier
                            .height(56.dp)
                            .testTag("member_join_pin_button"),
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BoncengerCyan,
                            contentColor = OnAccentDark
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.pin_join_button),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        val hasCam = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasCam) {
                            startQrScan()
                        } else {
                            cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("member_scan_qr_button"),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.5.dp, LiveEmerald)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = stringResource(R.string.pin_scan_qr_button),
                        tint = LiveEmerald,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.pin_scan_qr_button),
                        style = MaterialTheme.typography.titleSmall,
                        color = LiveEmerald,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {},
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
fun QuickSignalsPanel(
    onSendSignal: (QuickSignalCode) -> Unit,
    modifier: Modifier = Modifier
) {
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
            Text(
                text = stringResource(R.string.signals_title).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickSignalTile(
                    label = stringResource(R.string.signal_hazard),
                    icon = Icons.Rounded.WarningAmber,
                    accent = RiderAmber,
                    testTag = "signal_hazard_button",
                    onClick = { onSendSignal(QuickSignalCode.HAZARD) },
                    modifier = Modifier.weight(1f)
                )
                QuickSignalTile(
                    label = stringResource(R.string.signal_pitstop),
                    icon = Icons.Rounded.LocalParking,
                    accent = BoncengerCyan,
                    testTag = "signal_pitstop_button",
                    onClick = { onSendSignal(QuickSignalCode.PITSTOP) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickSignalTile(
                    label = stringResource(R.string.signal_fuel),
                    icon = Icons.Rounded.LocalGasStation,
                    accent = LiveEmerald,
                    testTag = "signal_fuel_button",
                    onClick = { onSendSignal(QuickSignalCode.FUEL) },
                    modifier = Modifier.weight(1f)
                )
                QuickSignalTile(
                    label = stringResource(R.string.signal_regroup),
                    icon = Icons.Rounded.Groups,
                    accent = RiderAmber,
                    testTag = "signal_regroup_button",
                    onClick = { onSendSignal(QuickSignalCode.REGROUP) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuickSignalTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(60.dp)
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        color = CockpitSurfaceElevated,
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextHighContrast,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SosHoldButton(
    isLocalSosActive: Boolean,
    onTriggerSos: () -> Unit,
    onCancelSos: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var rawProgress by remember { mutableFloatStateOf(0f) }
    var holdJob by remember { mutableStateOf<Job?>(null) }

    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 40),
        label = "sos_hold_ring"
    )

    if (isLocalSosActive) {
        Button(
            onClick = onCancelSos,
            modifier = modifier
                .fillMaxWidth()
                .height(64.dp)
                .testTag("cancel_sos_button"),
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(
                containerColor = MuteCrimson,
                contentColor = Color.White
            ),
            border = BorderStroke(2.dp, Color.White.copy(alpha = 0.6f))
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.sos_cancel_button).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(MaterialTheme.shapes.large)
            .background(MuteCrimsonContainer)
            .border(2.dp, MuteCrimson, MaterialTheme.shapes.large)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        holdJob?.cancel()
                        val startMs = System.currentTimeMillis()
                        val durationMs = 2_000L
                        var triggered = false
                        holdJob = scope.launch {
                            while (true) {
                                val elapsed = System.currentTimeMillis() - startMs
                                rawProgress = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                                if (elapsed >= durationMs) {
                                    triggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onTriggerSos()
                                    break
                                }
                                delay(32L)
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            holdJob?.cancel()
                            if (!triggered) {
                                rawProgress = 0f
                            } else {
                                rawProgress = 0f
                            }
                        }
                    }
                )
            }
            .testTag("sos_hold_button"),
        contentAlignment = Alignment.Center
    ) {
        if (animatedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedProgress)
                    .height(68.dp)
                    .align(Alignment.CenterStart)
                    .background(MuteCrimson.copy(alpha = 0.55f))
            )
        }

        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 3.5.dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        style = Stroke(width = stroke)
                    )
                    if (animatedProgress > 0f) {
                        drawArc(
                            color = Color.White,
                            startAngle = -90f,
                            sweepAngle = animatedProgress * 360f,
                            useCenter = false,
                            topLeft = Offset(stroke / 2f, stroke / 2f),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.Emergency,
                    contentDescription = stringResource(R.string.sos_button_label),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column {
                Text(
                    text = stringResource(R.string.sos_button_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.sos_hold_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
fun SignalBannerOverlay(
    alert: ControlAlert?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = alert != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        if (alert != null) {
            val accent = when (alert.quickSignal) {
                QuickSignalCode.HAZARD -> RiderAmber
                QuickSignalCode.PITSTOP -> BoncengerCyan
                QuickSignalCode.FUEL -> LiveEmerald
                QuickSignalCode.REGROUP -> RiderAmber
                null -> LiveEmerald
            }
            val bg = when (alert.quickSignal) {
                QuickSignalCode.HAZARD, QuickSignalCode.REGROUP -> RiderAmberContainer
                QuickSignalCode.FUEL -> LiveEmeraldContainer
                else -> CockpitSurfaceElevated
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signal_banner_overlay"),
                shape = MaterialTheme.shapes.medium,
                color = bg,
                border = BorderStroke(2.dp, accent)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = when (alert.quickSignal) {
                                QuickSignalCode.HAZARD -> Icons.Rounded.WarningAmber
                                QuickSignalCode.PITSTOP -> Icons.Rounded.LocalParking
                                QuickSignalCode.FUEL -> Icons.Rounded.LocalGasStation
                                QuickSignalCode.REGROUP -> Icons.Rounded.Groups
                                null -> Icons.Rounded.WarningAmber
                            },
                            contentDescription = alert.quickSignal?.title ?: "Sinyal",
                            tint = accent,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = alert.quickSignal?.bannerLabel ?: "SINYAL KONVOI",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = alert.displayMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextHighContrast,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup sinyal",
                            tint = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SosAlertDialog(
    alert: ControlAlert,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val hasCoords = alert.lat != null && alert.lng != null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuteCrimsonContainer,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Emergency,
                    contentDescription = "Darurat SOS",
                    tint = Color.White
                )
                Text(
                    text = "SINYAL SOS DARURAT",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = alert.displayMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold
                )
                if (hasCoords) {
                    val coordText = String.format(Locale.US, "%.5f, %.5f", alert.lat, alert.lng)
                    Text(
                        text = "Koordinat GPS: $coordText",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                    )
                } else {
                    Text(
                        text = "Koordinat GPS belum tersedia dari perangkat pengirim.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            if (hasCoords) {
                Button(
                    onClick = {
                        val lat = alert.lat!!
                        val lng = alert.lng!!
                        val geoUri = Uri.parse(
                            "geo:$lat,$lng?q=$lat,$lng(${Uri.encode("SOS ${alert.senderName}")})"
                        )
                        val intent = Intent(Intent.ACTION_VIEW, geoUri)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                            .onFailure {
                                Toast.makeText(
                                    context,
                                    "Tidak ada aplikasi peta terpasang.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("sos_open_maps_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = MuteCrimson
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buka di Maps", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("sos_dismiss_button")
            ) {
                Text(
                    text = if (alert.senderName.contains("(Sim)")) "Tutup Tes" else "Tutup",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}
