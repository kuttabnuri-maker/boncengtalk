package com.example.ui.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.MuteCrimson
import com.example.ui.theme.RiderAmber

data class PermissionRequirement(
    val permission: String,
    val title: String,
    val reason: String,
    val icon: ImageVector,
    val isCritical: Boolean = true
)

object IntercomPermissions {

    /**
     * Returns exact runtime permissions required per Android version:
     * - Android 8-11 (API 26-30): RECORD_AUDIO, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION
     * - Android 12 (API 31-32): + BLUETOOTH_CONNECT, BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE
     * - Android 13-15+ (API 33+): + NEARBY_WIFI_DEVICES, POST_NOTIFICATIONS
     */
    fun requiredPermissionsForCurrentApi(): List<String> {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.BLUETOOTH_CONNECT
            perms += Manifest.permission.BLUETOOTH_SCAN
            perms += Manifest.permission.BLUETOOTH_ADVERTISE
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.NEARBY_WIFI_DEVICES
            perms += Manifest.permission.POST_NOTIFICATIONS
        }

        // Nearby Connections uses location scanning on Android <= 12 and select OEMs
        perms += Manifest.permission.ACCESS_FINE_LOCATION
        perms += Manifest.permission.ACCESS_COARSE_LOCATION

        return perms.distinct()
    }

    fun getRequirementCards(): List<PermissionRequirement> {
        val list = mutableListOf(
            PermissionRequirement(
                permission = Manifest.permission.RECORD_AUDIO,
                title = "Mikrofon Interkom",
                reason = "Merekam suara Anda secara real-time untuk dikirim ke lawan bicara.",
                icon = Icons.Rounded.Mic
            )
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list += PermissionRequirement(
                permission = Manifest.permission.BLUETOOTH_CONNECT,
                title = "Bluetooth & Routing TWS",
                reason = "Mengarahkan mikrofon & speaker langsung ke TWS / interkom helm.",
                icon = Icons.Rounded.Bluetooth
            )
            list += PermissionRequirement(
                permission = Manifest.permission.BLUETOOTH_SCAN,
                title = "Pindai & Siarkan Perangkat",
                reason = "Menemukan HP Rider/Boncenger di sekitar secara offline.",
                icon = Icons.Rounded.Bluetooth
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += PermissionRequirement(
                permission = Manifest.permission.NEARBY_WIFI_DEVICES,
                title = "Perangkat Wi-Fi Terdekat",
                reason = "Membangun koneksi offline berkecepatan tinggi tanpa kuota/hotspot.",
                icon = Icons.Rounded.WifiTethering
            )
            list += PermissionRequirement(
                permission = Manifest.permission.POST_NOTIFICATIONS,
                title = "Notifikasi Latar Belakang",
                reason = "Menampilkan tombol cepat Mute/Putuskan saat layar mati atau buka Maps.",
                icon = Icons.Rounded.NotificationsActive,
                isCritical = false
            )
        }

        list += PermissionRequirement(
            permission = Manifest.permission.ACCESS_FINE_LOCATION,
            title = "Akses Lokasi Pemindaian",
            reason = "Syarat sistem Android agar Bluetooth & Wi-Fi Direct Nearby dapat saling menemukan.",
            icon = Icons.Rounded.LocationOn
        )

        return list
    }

    fun getMissingPermissions(context: Context): List<String> {
        return requiredPermissionsForCurrentApi().filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasAllCriticalPermissions(context: Context): Boolean {
        val missing = getMissingPermissions(context)
        val criticalMissing = missing.filter { perm ->
            perm != Manifest.permission.POST_NOTIFICATIONS
        }
        return criticalMissing.isEmpty()
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

data class PermissionControllerState(
    val missingPermissions: List<String>,
    val allCriticalGranted: Boolean,
    val hasRequestedOnce: Boolean,
    val requestPermissions: () -> Unit,
    val openSettings: () -> Unit
)

@Composable
fun rememberIntercomPermissionController(
    onAllCriticalGranted: () -> Unit = {}
): PermissionControllerState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var missingPermissions by remember {
        mutableStateOf(IntercomPermissions.getMissingPermissions(context))
    }
    var hasRequestedOnce by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasRequestedOnce = true
        missingPermissions = IntercomPermissions.getMissingPermissions(context)
        if (IntercomPermissions.hasAllCriticalPermissions(context)) {
            onAllCriticalGranted()
        }
    }

    // Re-check permissions automatically whenever returning from Android App Settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                missingPermissions = IntercomPermissions.getMissingPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return PermissionControllerState(
        missingPermissions = missingPermissions,
        allCriticalGranted = IntercomPermissions.hasAllCriticalPermissions(context),
        hasRequestedOnce = hasRequestedOnce,
        requestPermissions = {
            val toRequest = IntercomPermissions.getMissingPermissions(context)
            if (toRequest.isNotEmpty()) {
                launcher.launch(toRequest.toTypedArray())
            } else {
                onAllCriticalGranted()
            }
        },
        openSettings = { IntercomPermissions.openAppSettings(context) }
    )
}

@Composable
fun PermissionGuideCard(
    controller: PermissionControllerState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cards = remember { IntercomPermissions.getRequirementCards() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, RiderAmber.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(RiderAmber.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = stringResource(R.string.perm_title),
                        tint = RiderAmber,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.perm_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                        style = MaterialTheme.typography.labelSmall,
                        color = RiderAmber
                    )
                }
            }

            Text(
                text = stringResource(R.string.perm_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cards.forEach { item ->
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        item.permission
                    ) == PackageManager.PERMISSION_GRANTED

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = if (granted) LiveEmerald else BoncengerCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = item.reason,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (granted) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Diizinkan",
                                tint = LiveEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Text(
                                text = if (item.isCritical) "WAJIB" else "SARAN",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.isCritical) MuteCrimson else RiderAmber,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Button(
                onClick = controller.requestPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("request_permissions_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(
                    text = stringResource(R.string.perm_request_button),
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (controller.hasRequestedOnce && !controller.allCriticalGranted) {
                Text(
                    text = "Jika popup izin tidak muncul lagi, aktifkan izin secara manual melalui Pengaturan Aplikasi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = RiderAmber
                )
                OutlinedButton(
                    onClick = controller.openSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("open_app_settings_button"),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.5.dp, RiderAmber)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = null,
                        tint = RiderAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.perm_open_settings),
                        style = MaterialTheme.typography.labelLarge,
                        color = RiderAmber
                    )
                }
            }
        }
    }
}
