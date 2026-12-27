package com.example.cockpit

import android.content.Context
import android.content.Intent
import android.location.Location
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.RiderRole
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.CockpitVoid
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldContainer
import com.example.ui.theme.MuteCrimson
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class RadarPlottedRider(
    val rider: RiderLocation,
    val distanceMeters: Float,
    val bearingDeg: Float,
    val isStale: Boolean,
    val isOutOfRange: Boolean
)

/**
 * 100% offline Compose Canvas Rider Radar with:
 * - Range rings & smooth animated radar sweep
 * - Zoom chips: 50 m, 150 m, 500 m, 2 km
 * - Orientation switch: Heading-Up vs North-Up
 * - Local recent route trail polyline (cyan)
 * - Accurate distance & bearing plotting using [Location.distanceBetween]
 * - Clamped edge markers for riders beyond the active radius
 * - Pulsing crimson SOS marker & faded stale (>10s) indicator
 */
@Composable
fun RiderRadarSection(
    gpsState: GpsLiveSnapshot,
    remoteLocations: List<RiderLocation>,
    zoom: RadarZoom,
    orientation: RadarOrientation,
    onSelectZoom: (RadarZoom) -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val nowMs = System.currentTimeMillis()
    var selectedRider by remember { mutableStateOf<RadarPlottedRider?>(null) }

    val plottedRiders = remember(gpsState.lat, gpsState.lng, remoteLocations, zoom, nowMs / 2000L) {
        val myLat = gpsState.lat
        val myLng = gpsState.lng
        if (myLat == null || myLng == null) {
            emptyList()
        } else {
            val result = FloatArray(2)
            remoteLocations
                .filterNot { it.isExpired(nowMs) }
                .map { rider ->
                    Location.distanceBetween(myLat, myLng, rider.lat, rider.lng, result)
                    val distM = result[0]
                    val bearing = ((result[1] % 360f) + 360f) % 360f
                    RadarPlottedRider(
                        rider = rider,
                        distanceMeters = distM,
                        bearingDeg = bearing,
                        isStale = rider.isStale(nowMs),
                        isOutOfRange = distM > zoom.radiusMeters
                    )
                }
                .sortedBy { it.distanceMeters }
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "radar_anim")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_sweep"
    )
    val sosPulse by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sos_pulse"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Radar controls header: zoom chips + Heading-Up / North-Up toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RadarZoom.entries.forEach { option ->
                    val selected = option == zoom
                    Surface(
                        onClick = { onSelectZoom(option) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("radar_zoom_${option.name.lowercase()}"),
                        shape = MaterialTheme.shapes.small,
                        color = if (selected) LiveEmeraldContainer else CockpitSurfaceElevated,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) LiveEmerald else CockpitSurfaceBorder
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) LiveEmerald else TextSecondary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                onClick = onToggleOrientation,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("radar_orientation_toggle"),
                shape = MaterialTheme.shapes.small,
                color = CockpitSurfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (orientation == RadarOrientation.HEADING_UP) BoncengerCyan else RiderAmber
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (orientation == RadarOrientation.HEADING_UP) {
                            Icons.Rounded.Navigation
                        } else {
                            Icons.Rounded.Explore
                        },
                        contentDescription = orientation.label,
                        tint = if (orientation == RadarOrientation.HEADING_UP) BoncengerCyan else RiderAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (orientation == RadarOrientation.HEADING_UP) "HEAD" else "UTARA",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (orientation == RadarOrientation.HEADING_UP) BoncengerCyan else RiderAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Circular OLED Radar Canvas
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = CircleShape,
            color = CockpitVoid,
            border = BorderStroke(1.5.dp, CockpitSurfaceBorder)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val riderNamePaint = remember {
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.parseColor("#F4F7FA")
                        textSize = 30f
                        textAlign = android.graphics.Paint.Align.CENTER
                        typeface = android.graphics.Typeface.create(
                            android.graphics.Typeface.DEFAULT,
                            android.graphics.Typeface.BOLD
                        )
                    }
                }
                val cardinalPaint = remember {
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.parseColor("#9AA8BC")
                        textSize = 28f
                        textAlign = android.graphics.Paint.Align.CENTER
                        typeface = android.graphics.Typeface.create(
                            android.graphics.Typeface.MONOSPACE,
                            android.graphics.Typeface.BOLD
                        )
                    }
                }

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = (min(size.width, size.height) / 2f) - 18f
                    val mapRotationDeg = if (orientation == RadarOrientation.HEADING_UP) {
                        -gpsState.headingDeg
                    } else {
                        0f
                    }

                    // Background radial depth
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF0E1D1B), Color(0xFF070C11)),
                            center = center,
                            radius = radius
                        ),
                        radius = radius,
                        center = center
                    )

                    // Range rings (33%, 66%, 100%)
                    val dashed = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                    drawCircle(
                        color = CockpitSurfaceBorder.copy(alpha = 0.7f),
                        radius = radius * 0.33f,
                        center = center,
                        style = Stroke(width = 1.5f, pathEffect = dashed)
                    )
                    drawCircle(
                        color = CockpitSurfaceBorder.copy(alpha = 0.85f),
                        radius = radius * 0.66f,
                        center = center,
                        style = Stroke(width = 1.5f, pathEffect = dashed)
                    )
                    drawCircle(
                        color = LiveEmerald.copy(alpha = 0.35f),
                        radius = radius,
                        center = center,
                        style = Stroke(width = 2.5f)
                    )

                    // Crosshair lines
                    drawLine(
                        color = CockpitSurfaceBorder.copy(alpha = 0.5f),
                        start = Offset(center.x - radius, center.y),
                        end = Offset(center.x + radius, center.y),
                        strokeWidth = 1.2f
                    )
                    drawLine(
                        color = CockpitSurfaceBorder.copy(alpha = 0.5f),
                        start = Offset(center.x, center.y - radius),
                        end = Offset(center.x, center.y + radius),
                        strokeWidth = 1.2f
                    )

                    // Animated sweep cone
                    rotate(degrees = sweepAngle, pivot = center) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.78f to Color.Transparent,
                                0.99f to LiveEmerald.copy(alpha = 0.28f),
                                1.0f to LiveEmerald.copy(alpha = 0.45f),
                                center = center
                            ),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = true,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f)
                        )
                        drawLine(
                            color = LiveEmerald.copy(alpha = 0.65f),
                            start = center,
                            end = Offset(center.x, center.y - radius),
                            strokeWidth = 2.5f,
                            cap = StrokeCap.Round
                        )
                    }

                    // Cardinal labels rotated with radar orientation
                    drawCardinalLabels(
                        center = center,
                        radius = radius - 26f,
                        mapRotationDeg = mapRotationDeg,
                        paint = cardinalPaint
                    )

                    // Local recent trail polyline (cyan) relative to user center
                    val myLat = gpsState.lat
                    val myLng = gpsState.lng
                    if (myLat != null && myLng != null && gpsState.trackPoints.size >= 2) {
                        val trailPath = Path()
                        val recent = gpsState.trackPoints.takeLast(80)
                        val distRes = FloatArray(2)
                        var started = false
                        recent.forEach { pt ->
                            Location.distanceBetween(myLat, myLng, pt.lat, pt.lng, distRes)
                            val clampedDist = min(distRes[0], zoom.radiusMeters * 1.02f)
                            val angleRad = Math.toRadians((distRes[1] + mapRotationDeg - 90f).toDouble())
                            val px = center.x + (cos(angleRad) * (clampedDist / zoom.radiusMeters) * radius).toFloat()
                            val py = center.y + (sin(angleRad) * (clampedDist / zoom.radiusMeters) * radius).toFloat()
                            if (!started) {
                                trailPath.moveTo(px, py)
                                started = true
                            } else {
                                trailPath.lineTo(px, py)
                            }
                        }
                        if (started) {
                            drawPath(
                                path = trailPath,
                                color = BoncengerCyan.copy(alpha = 0.7f),
                                style = Stroke(width = 4f, cap = StrokeCap.Round)
                            )
                        }
                    }

                    // Plotted remote riders (clamped to outer edge when outside radar radius)
                    plottedRiders.forEachIndexed { idx, plotted ->
                        val ratio = (plotted.distanceMeters / zoom.radiusMeters).coerceAtMost(0.95f)
                        val angleRad = Math.toRadians((plotted.bearingDeg + mapRotationDeg - 90f).toDouble())
                        val markerPos = Offset(
                            x = center.x + (cos(angleRad) * ratio * radius).toFloat(),
                            y = center.y + (sin(angleRad) * ratio * radius).toFloat()
                        )

                        val baseColor = when {
                            plotted.rider.isSos -> MuteCrimson
                            idx % 2 == 0 -> RiderAmber
                            else -> BoncengerCyan
                        }
                        val alpha = when {
                            plotted.rider.isSos -> sosPulse
                            plotted.isStale -> 0.42f
                            else -> 1.0f
                        }

                        if (plotted.rider.isSos) {
                            drawCircle(
                                color = MuteCrimson.copy(alpha = 0.35f * sosPulse),
                                radius = 26f + 10f * sosPulse,
                                center = markerPos
                            )
                        } else if (plotted.isOutOfRange) {
                            drawCircle(
                                color = baseColor.copy(alpha = 0.35f * alpha),
                                radius = 19f,
                                center = markerPos,
                                style = Stroke(width = 3f)
                            )
                        }

                        drawCircle(
                            color = baseColor.copy(alpha = alpha),
                            radius = 12f,
                            center = markerPos
                        )
                        drawCircle(
                            color = CockpitVoid,
                            radius = 4f,
                            center = markerPos
                        )

                        val shortName = plotted.rider.name.split(" ").firstOrNull().orEmpty().take(8)
                        val roleEnum = RiderRole.fromCode(plotted.rider.role)
                        val roleTag = when (roleEnum) {
                            RiderRole.KETUA -> "[K] "
                            RiderRole.SWEEPER -> "[S] "
                            RiderRole.RIDER -> ""
                        }
                        val distLabel = RouteCardMath.formatMetersId(plotted.distanceMeters)
                        riderNamePaint.alpha = (alpha * 255).toInt().coerceIn(80, 255)
                        drawContext.canvas.nativeCanvas.drawText(
                            "$roleTag$shortName • $distLabel",
                            markerPos.x,
                            markerPos.y - 22f,
                            riderNamePaint
                        )
                    }

                    // Ego motorcycle directional arrow at exact center
                    val egoRotation = if (orientation == RadarOrientation.NORTH_UP) {
                        gpsState.headingDeg
                    } else {
                        0f
                    }
                    rotate(degrees = egoRotation, pivot = center) {
                        val arrow = Path().apply {
                            moveTo(center.x, center.y - 22f)
                            lineTo(center.x + 14f, center.y + 15f)
                            lineTo(center.x, center.y + 8f)
                            lineTo(center.x - 14f, center.y + 15f)
                            close()
                        }
                        drawPath(path = arrow, color = LiveEmerald)
                        drawPath(path = arrow, color = CockpitVoid, style = Stroke(width = 2.5f))
                    }
                }

                // Bottom overlay inside radar indicating active radius
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp),
                    shape = MaterialTheme.shapes.small,
                    color = CockpitSurfaceElevated.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, CockpitSurfaceBorder)
                ) {
                    Text(
                        text = if (plottedRiders.isEmpty()) {
                            "Radius ${zoom.label} • Menunggu posisi rider"
                        } else {
                            "Radius ${zoom.label} • ${plottedRiders.size} rider terdeteksi"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Horizontal nearest-first rider chips
        if (plottedRiders.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                plottedRiders.forEach { plotted ->
                    val accent = when {
                        plotted.rider.isSos -> MuteCrimson
                        plotted.isStale -> TextSecondary
                        else -> RiderAmber
                    }
                    Surface(
                        onClick = { selectedRider = plotted },
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("radar_rider_chip_${plotted.rider.id}"),
                        shape = MaterialTheme.shapes.medium,
                        color = if (plotted.rider.isSos) {
                            MuteCrimson.copy(alpha = 0.2f)
                        } else {
                            CockpitSurfaceElevated
                        },
                        border = BorderStroke(1.2.dp, accent.copy(alpha = if (plotted.isStale) 0.4f else 0.9f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (plotted.rider.isSos) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = "SOS",
                                    tint = MuteCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = if (plotted.isStale) 0.45f else 1f))
                                )
                            }
                            Column {
                                val roleEnum = RiderRole.fromCode(plotted.rider.role)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = plotted.rider.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextHighContrast,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (roleEnum != RiderRole.RIDER) {
                                        Text(
                                            text = roleEnum.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (roleEnum == RiderRole.KETUA) RiderAmber else BoncengerCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Text(
                                    text = buildString {
                                        append(RouteCardMath.formatMetersId(plotted.distanceMeters))
                                        append(" • ")
                                        append(RouteCardMath.compassLabel(plotted.bearingDeg))
                                        if (plotted.isStale) append(" • Lama")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (plotted.isStale) TextSecondary else accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedRider?.let { target ->
        RiderLocationDetailDialog(
            plotted = target,
            onOpenMaps = {
                openInMaps(context, target.rider.lat, target.rider.lng, target.rider.name)
                selectedRider = null
            },
            onDismiss = { selectedRider = null }
        )
    }
}

private fun DrawScope.drawCardinalLabels(
    center: Offset,
    radius: Float,
    mapRotationDeg: Float,
    paint: android.graphics.Paint
) {
    val cardinals = listOf(
        "U" to 0f,
        "T" to 90f,
        "S" to 180f,
        "B" to 270f
    )
    cardinals.forEach { (label, bearing) ->
        val angleRad = Math.toRadians((bearing + mapRotationDeg - 90f).toDouble())
        val x = center.x + (cos(angleRad) * radius).toFloat()
        val y = center.y + (sin(angleRad) * radius).toFloat() + 10f
        paint.color = if (label == "U") {
            android.graphics.Color.parseColor("#FFB300")
        } else {
            android.graphics.Color.parseColor("#9AA8BC")
        }
        drawContext.canvas.nativeCanvas.drawText(label, x, y, paint)
    }
}

@Composable
private fun RiderLocationDetailDialog(
    plotted: RadarPlottedRider,
    onOpenMaps: () -> Unit,
    onDismiss: () -> Unit
) {
    val r = plotted.rider
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            val roleEnum = RiderRole.fromCode(r.role)
            Column {
                Text(
                    text = r.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (r.isSos) MuteCrimson else TextHighContrast
                )
                val meta = listOfNotNull(
                    roleEnum.label,
                    r.motorName.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (roleEnum == RiderRole.KETUA) RiderAmber else BoncengerCyan
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Jarak: ${RouteCardMath.formatMetersId(plotted.distanceMeters)} (${RouteCardMath.compassLabel(plotted.bearingDeg)} ${plotted.bearingDeg.toInt()}°)",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextHighContrast
                )
                Text(
                    text = "Kecepatan: ${RouteCardMath.formatSpeedKmhId(r.speedKmh)} • Elevasi: ${RouteCardMath.formatAltitudeId(r.altitudeM)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Text(
                    text = String.format(Locale.US, "Koordinat: %.6f, %.6f", r.lat, r.lng),
                    style = MaterialTheme.typography.labelMedium,
                    color = BoncengerCyan
                )
                if (plotted.isStale) {
                    Text(
                        text = "Data terakhir > 10 detik lalu (sinyal mungkin terhalang).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RiderAmber
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenMaps,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("open_rider_in_maps_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.cockpit_open_maps), style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Tutup", color = TextSecondary)
            }
        }
    )
}

private fun openInMaps(context: Context, lat: Double, lng: Double, label: String) {
    val encoded = Uri.encode(label)
    val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($encoded)")
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
