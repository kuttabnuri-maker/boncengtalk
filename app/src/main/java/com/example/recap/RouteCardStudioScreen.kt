package com.example.recap

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.cockpit.RideSession
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.CockpitVoid
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldContainer
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/**
 * Full-screen offline Route Card Studio allowing riders to preview, customize, save to Gallery,
 * and share 1080x1920 Poster Story or 1080x1080 Transparent Sticker PNGs.
 */
@Composable
fun RouteCardStudioScreen(
    ride: RideSession,
    riderName: String,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(RouteCardMode.POSTER_STORY) }
    var lineColor by remember { mutableStateOf(RouteLineColor.NEON_GREEN) }
    var showTopSpeed by remember { mutableStateOf(true) }
    var showElevation by remember { mutableStateOf(true) }
    var showVehicle by remember { mutableStateOf(true) }
    var showDate by remember { mutableStateOf(true) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    val options = remember(mode, lineColor, showTopSpeed, showElevation, showVehicle, showDate, riderName) {
        RouteCardOptions(
            mode = mode,
            lineColor = lineColor,
            showTopSpeed = showTopSpeed,
            showElevation = showElevation,
            showVehicle = showVehicle,
            showDate = showDate,
            riderName = riderName
        )
    }

    LaunchedEffect(ride.id, options) {
        isRendering = true
        previewBitmap = RouteCardExporter.renderRouteCard(ride, options)
        isRendering = false
    }

    val performSaveToGallery: () -> Unit = {
        val bmp = previewBitmap
        if (bmp != null && !isSaving) {
            scope.launch {
                isSaving = true
                val result = RouteCardExporter.saveToGallery(context, bmp, ride.title)
                isSaving = false
                result.fold(
                    onSuccess = { msg -> onShowMessage(msg) },
                    onFailure = { err -> onShowMessage("Gagal menyimpan: ${err.localizedMessage}") }
                )
            }
        }
    }

    val legacyStoragePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        performSaveToGallery()
    }

    Box(modifier = modifier.fillMaxSize().background(CockpitVoid)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Studio Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("studio_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Kembali",
                        tint = TextHighContrast
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.studio_title).uppercase(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextHighContrast
                    )
                    Text(
                        text = "${mode.widthPx} × ${mode.heightPx} px • 100% Offline PNG",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            // 2 Mode Format Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RouteCardMode.entries.forEach { cardMode ->
                    val selected = cardMode == mode
                    Surface(
                        onClick = { mode = cardMode },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("studio_mode_${cardMode.name.lowercase()}"),
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) LiveEmeraldContainer else CockpitSurfaceElevated,
                        border = BorderStroke(1.5.dp, if (selected) LiveEmerald else CockpitSurfaceBorder)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = cardMode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) LiveEmerald else TextSecondary
                            )
                        }
                    }
                }
            }

            // Live Preview Card (with UI-only checkerboard behind Transparent Sticker mode)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = if (mode == RouteCardMode.POSTER_STORY) 280.dp else 340.dp)
                    .aspectRatio(mode.widthPx.toFloat() / mode.heightPx.toFloat()),
                shape = MaterialTheme.shapes.large,
                color = CockpitSurfaceElevated,
                border = BorderStroke(1.5.dp, CockpitSurfaceBorder)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (mode == RouteCardMode.TRANSPARENT_STICKER) {
                        CheckerboardPreviewBackground(modifier = Modifier.fillMaxSize())
                    }

                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Pratinjau Kartu Rute",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (isRendering) {
                        CircularProgressIndicator(
                            color = LiveEmerald,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }

            // Route Line Color Picker
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "WARNA GARIS RUTE",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        RouteLineColor.entries.forEach { swatch ->
                            val selected = swatch == lineColor
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { lineColor = swatch }
                                    .padding(6.dp)
                                    .testTag("studio_color_${swatch.name.lowercase()}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(swatch.hex))
                                        .border(
                                            width = if (selected) 3.dp else 1.5.dp,
                                            color = if (selected) BoncengerCyan else CockpitSurfaceBorder,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Dipilih",
                                            tint = OnAccentDark,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = swatch.label.split(" ").first(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) TextHighContrast else TextSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }

            // Element Visibility Toggles
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CockpitSurfaceBorder)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "TAMPILKAN ELEMEN (PRIVASI)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    StudioToggleRow("Top Speed", showTopSpeed) { showTopSpeed = it }
                    StudioToggleRow("Elevasi", showElevation) { showElevation = it }
                    StudioToggleRow("Kendaraan & Plat", showVehicle) { showVehicle = it }
                    StudioToggleRow("Tanggal Touring", showDate) { showDate = it }
                }
            }

            // Save & Share Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            legacyStoragePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            performSaveToGallery()
                        }
                    },
                    enabled = previewBitmap != null && !isSaving,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("studio_save_gallery_button"),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.5.dp, BoncengerCyan)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = BoncengerCyan
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = BoncengerCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "SIMPAN",
                        style = MaterialTheme.typography.labelLarge,
                        color = BoncengerCyan
                    )
                }

                Button(
                    onClick = {
                        val bmp = previewBitmap ?: return@Button
                        if (isSharing) return@Button
                        scope.launch {
                            isSharing = true
                            val result = RouteCardExporter.saveForSharing(context, bmp)
                            isSharing = false
                            result.fold(
                                onSuccess = { file ->
                                    runCatching {
                                        RouteCardExporter.launchShareIntent(context, file, ride.title)
                                    }.onFailure { err ->
                                        onShowMessage("Gagal membuka menu berbagi: ${err.localizedMessage}")
                                    }
                                },
                                onFailure = { err ->
                                    onShowMessage("Gagal menyiapkan file PNG: ${err.localizedMessage}")
                                }
                            )
                        }
                    },
                    enabled = previewBitmap != null && !isSharing,
                    modifier = Modifier
                        .weight(1.25f)
                        .height(54.dp)
                        .testTag("studio_share_png_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LiveEmerald,
                        contentColor = OnAccentDark
                    )
                ) {
                    if (isSharing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = OnAccentDark
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.studio_share_png),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StudioToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = TextHighContrast
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentDark,
                checkedTrackColor = LiveEmerald,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = CockpitSurfaceElevated
            )
        )
    }
}

/**
 * UI-only subtle gray checkerboard rendered behind Transparent Sticker previews
 * (never drawn onto the exported PNG bitmap).
 */
@Composable
private fun CheckerboardPreviewBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val tile = 22.dp.toPx()
        val cols = (size.width / tile).toInt() + 1
        val rows = (size.height / tile).toInt() + 1
        val light = Color(0xFF2B323C)
        val dark = Color(0xFF1D222A)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val color = if ((r + c) % 2 == 0) light else dark
                drawRect(
                    color = color,
                    topLeft = Offset(c * tile, r * tile),
                    size = Size(tile, tile)
                )
            }
        }
    }
}
