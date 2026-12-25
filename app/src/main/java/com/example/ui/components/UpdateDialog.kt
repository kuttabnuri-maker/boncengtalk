package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.BoncengerCyan
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.OnAccentDark
import com.example.ui.theme.RiderAmber
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.example.update.ReleaseInfo
import com.example.update.UpdateState
import java.util.Locale

/**
 * Compact version pill (e.g. "v1.0.0") + manual "Cek Update" refresh trigger
 * placed cleanly in the header/corner of the main screen.
 */
@Composable
fun AppVersionUpdatePill(
    versionName: String,
    isChecking: Boolean,
    onCheckUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = { if (!isChecking) onCheckUpdate() },
        modifier = modifier
            .height(48.dp)
            .testTag("check_update_button"),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CockpitSurfaceBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "v$versionName",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
            if (isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = BoncengerCyan
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.update_check_label),
                    tint = BoncengerCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = stringResource(R.string.update_check_label),
                style = MaterialTheme.typography.labelSmall,
                color = BoncengerCyan
            )
        }
    }
}

/**
 * Dark Mode AlertDialog for GitHub Releases Auto-Update & Unknown Sources install guidance.
 */
@Composable
fun AutoUpdateDialogHost(
    updateState: UpdateState,
    onStartDownload: (ReleaseInfo) -> Unit,
    onOpenUnknownSources: () -> Unit,
    onDismiss: () -> Unit
) {
    when (updateState) {
        is UpdateState.UpdateAvailable -> {
            UpdateAvailableOrDownloadingDialog(
                release = updateState.release,
                isDownloading = false,
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = -1L,
                onDownloadClick = { onStartDownload(updateState.release) },
                onDismiss = onDismiss
            )
        }

        is UpdateState.Downloading -> {
            UpdateAvailableOrDownloadingDialog(
                release = updateState.release,
                isDownloading = true,
                progress = updateState.progress,
                downloadedBytes = updateState.downloadedBytes,
                totalBytes = updateState.totalBytes,
                onDownloadClick = {},
                onDismiss = onDismiss
            )
        }

        is UpdateState.NeedsInstallPermission -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = TextHighContrast,
                textContentColor = TextSecondary,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = RiderAmber,
                        modifier = Modifier.size(30.dp)
                    )
                },
                title = {
                    Text(
                        text = stringResource(R.string.update_install_perm_title),
                        style = MaterialTheme.typography.headlineSmall
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.update_install_perm_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = onOpenUnknownSources,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("open_unknown_sources_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RiderAmber,
                            contentColor = OnAccentDark
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.update_open_unknown_sources),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            color = TextSecondary
                        )
                    }
                }
            )
        }

        else -> Unit
    }
}

@Composable
private fun UpdateAvailableOrDownloadingDialog(
    release: ReleaseInfo,
    isDownloading: Boolean,
    progress: Float,
    downloadedBytes: Long,
    totalBytes: Long,
    onDownloadClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = TextHighContrast,
        textContentColor = TextSecondary,
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = LiveEmerald,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = "Update Tersedia (v${release.versionName})",
                style = MaterialTheme.typography.headlineSmall,
                color = TextHighContrast
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp),
                    shape = MaterialTheme.shapes.small,
                    color = CockpitSurfaceElevated,
                    border = BorderStroke(1.dp, CockpitSurfaceBorder)
                ) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextHighContrast,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    )
                }

                if (isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.update_downloading),
                                style = MaterialTheme.typography.labelMedium,
                                color = LiveEmerald
                            )
                            Text(
                                text = formatProgressLabel(progress, downloadedBytes, totalBytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextHighContrast,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(MaterialTheme.shapes.small),
                                color = LiveEmerald,
                                trackColor = CockpitSurfaceElevated
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(MaterialTheme.shapes.small),
                                color = LiveEmerald,
                                trackColor = CockpitSurfaceElevated
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDownloadClick,
                enabled = !isDownloading,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("download_update_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LiveEmerald,
                    contentColor = OnAccentDark
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.update_download_now),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("dismiss_update_dialog_button")
            ) {
                Text(
                    text = if (isDownloading) stringResource(R.string.action_cancel) else stringResource(R.string.update_later),
                    color = TextSecondary
                )
            }
        }
    )
}

private fun formatProgressLabel(progress: Float, downloadedBytes: Long, totalBytes: Long): String {
    val downloadedMb = downloadedBytes / (1024f * 1024f)
    return if (totalBytes > 0L) {
        val totalMb = totalBytes / (1024f * 1024f)
        val pct = (progress * 100f).toInt().coerceIn(0, 100)
        String.format(Locale.US, "%d%% (%.1f/%.1f MB)", pct, downloadedMb, totalMb)
    } else {
        String.format(Locale.US, "%.1f MB", downloadedMb)
    }
}
