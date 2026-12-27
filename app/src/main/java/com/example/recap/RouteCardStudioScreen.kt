package com.example.recap

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.cockpit.RideSession
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.CockpitVoid
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/**
 * Clean single-style Route Card PNG preview screen with a single "Bagikan PNG" action.
 */
@Composable
fun RouteCardStudioScreen(
    ride: RideSession,
    riderName: String,
    motorName: String,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    LaunchedEffect(ride.id, riderName, motorName) {
        isRendering = true
        previewBitmap = RouteCardExporter.renderRouteCard(
            ride = ride,
            riderName = riderName,
            motorName = motorName
        )
        isRendering = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CockpitVoid)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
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
                        text = "Kartu Rute",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextHighContrast
                    )
                    Text(
                        text = ride.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .aspectRatio(
                        RouteCardExporter.CARD_WIDTH_PX.toFloat() /
                            RouteCardExporter.CARD_HEIGHT_PX.toFloat()
                    ),
                shape = MaterialTheme.shapes.large,
                color = CockpitSurfaceElevated,
                border = BorderStroke(1.5.dp, CockpitSurfaceBorder)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
                    .fillMaxWidth()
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
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Bagikan PNG",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
