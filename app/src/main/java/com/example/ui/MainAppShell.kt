package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Garage
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.cockpit.CockpitScreen
import com.example.cockpit.CockpitViewModel
import com.example.cockpit.RideSession
import com.example.garage.GarageScreen
import com.example.garage.GarageViewModel
import com.example.recap.RouteCardStudioScreen
import com.example.ui.components.AutoUpdateDialogHost
import com.example.ui.components.SignalBannerOverlay
import com.example.ui.components.SosAlertDialog
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.CockpitSurfaceBorder
import com.example.ui.theme.CockpitSurfaceElevated
import com.example.ui.theme.CockpitVoid
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldContainer
import com.example.ui.theme.TextHighContrast
import com.example.ui.theme.TextSecondary
import com.example.update.UpdateState
import kotlinx.coroutines.launch

enum class AppTab(
    val labelRes: Int,
    val icon: ImageVector,
    val testTag: String
) {
    KONVOI(
        labelRes = R.string.nav_konvoi,
        icon = Icons.Rounded.Groups,
        testTag = "nav_tab_konvoi"
    ),
    KOKPIT(
        labelRes = R.string.nav_kokpit,
        icon = Icons.Rounded.Speed,
        testTag = "nav_tab_kokpit"
    ),
    GARASI(
        labelRes = R.string.nav_garasi,
        icon = Icons.Rounded.Garage,
        testTag = "nav_tab_garasi"
    ),
    SETELAN(
        labelRes = R.string.nav_setelan,
        icon = Icons.Rounded.Settings,
        testTag = "nav_tab_setelan"
    )
}

/**
 * Top-level 4-tab OLED Dark Mode shell for BoncengTalk.
 * Keeps both ViewModels and the active IntercomForegroundService alive across tab changes.
 */
@Composable
fun MainAppShell(
    intercomViewModel: IntercomViewModel,
    garageViewModel: GarageViewModel,
    cockpitViewModel: CockpitViewModel,
    modifier: Modifier = Modifier
) {
    val intercomState by intercomViewModel.uiState.collectAsStateWithLifecycle()
    val updateState by intercomViewModel.updateState.collectAsStateWithLifecycle()
    val loopbackState by intercomViewModel.loopbackState.collectAsStateWithLifecycle()
    val pendingBackupPreview by intercomViewModel.pendingBackupPreview.collectAsStateWithLifecycle()
    val utilityMessage by intercomViewModel.utilityMessage.collectAsStateWithLifecycle()
    val isBackupBusy by intercomViewModel.isBackupBusy.collectAsStateWithLifecycle()
    val garageState by garageViewModel.garageState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(AppTab.KONVOI) }
    var studioRide by remember { mutableStateOf<RideSession?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Return to Konvoi tab when pressing system Back from secondary tabs
    BackHandler(enabled = studioRide == null && selectedTab != AppTab.KONVOI) {
        selectedTab = AppTab.KONVOI
    }

    // Resume APK installation automatically when user returns from Unknown Sources settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                intercomViewModel.resumePendingUpdateInstallIfPermitted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show brief Snackbar feedback only for manual update checks (UpToDate / Offline / Error)
    LaunchedEffect(updateState) {
        when (val state = updateState) {
            is UpdateState.UpToDate -> {
                if (state.isManual) {
                    snackbarHostState.showSnackbar("Sudah versi terbaru (v${state.currentVersion})")
                    intercomViewModel.dismissUpdateDialog()
                }
            }

            is UpdateState.Error -> {
                if (state.isManual) {
                    snackbarHostState.showSnackbar(state.message)
                    intercomViewModel.dismissUpdateDialog()
                }
            }

            else -> Unit
        }
    }

    LaunchedEffect(utilityMessage) {
        val msg = utilityMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            intercomViewModel.consumeUtilityMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = CockpitVoid,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = CockpitSurfaceElevated,
                    contentColor = TextHighContrast
                )
            }
        },
        bottomBar = {
            if (studioRide == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CockpitSurface)
                ) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = CockpitSurfaceBorder
                )
                NavigationBar(
                    containerColor = CockpitSurface,
                    contentColor = TextHighContrast,
                    tonalElevation = 0.dp,
                    windowInsets = WindowInsets.navigationBars
                ) {
                    AppTab.entries.forEach { tab ->
                        val isSelected = selectedTab == tab
                        val label = stringResource(tab.labelRes)
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { selectedTab = tab },
                            modifier = Modifier.testTag(tab.testTag),
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = label
                                )
                            },
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = LiveEmerald,
                                selectedTextColor = LiveEmerald,
                                indicatorColor = LiveEmeraldContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            )
                        )
                    }
                }
            }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            CockpitVoid,
                            Color(0xFF0C121A),
                            CockpitVoid
                        )
                    )
                )
                .padding(innerPadding)
                .imePadding()
        ) {
            val activeStudioRide = studioRide
            if (activeStudioRide != null) {
                RouteCardStudioScreen(
                    ride = activeStudioRide,
                    riderName = intercomState.localDeviceName,
                    onShowMessage = { msg ->
                        scope.launch {
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                    onBack = { studioRide = null }
                )
            } else {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "main_tab_content"
                ) { tab ->
                    when (tab) {
                        AppTab.KONVOI -> IntercomScreen(
                            viewModel = intercomViewModel,
                            onOpenSettings = { selectedTab = AppTab.SETELAN }
                        )

                        AppTab.KOKPIT -> CockpitScreen(
                            cockpitViewModel = cockpitViewModel,
                            activeVehicle = garageState.activeVehicle,
                            intercomState = intercomState,
                            onToggleMute = intercomViewModel::toggleMute,
                            onAddDistanceToOdometer = garageViewModel::addTripDistanceKm,
                            onOpenRideInStudio = { ride -> studioRide = ride },
                            onShowMessage = { msg ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            onOpenGarage = { selectedTab = AppTab.GARASI }
                        )

                        AppTab.GARASI -> GarageScreen(
                            viewModel = garageViewModel,
                            onShowMessage = { msg ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        )

                        AppTab.SETELAN -> SettingsScreen(
                            uiState = intercomState,
                            appVersionName = intercomViewModel.appVersionName,
                            updateState = updateState,
                            loopbackState = loopbackState,
                            pendingBackupPreview = pendingBackupPreview,
                            isBackupBusy = isBackupBusy,
                            onRiderNameChange = intercomViewModel::updateRiderName,
                            onSelectAudioOutput = intercomViewModel::selectAudioOutput,
                            onVoxThresholdChange = intercomViewModel::setVoxThreshold,
                            onRogerBeepChange = intercomViewModel::setRogerBeepEnabled,
                            onVolumeDownPttChange = intercomViewModel::setVolumeDownPttEnabled,
                            onAutoDuckingChange = intercomViewModel::setAutoDuckingEnabled,
                            onExportBackup = intercomViewModel::exportBackupToUri,
                            onInspectBackup = intercomViewModel::inspectBackupFromUri,
                            onConfirmRestore = intercomViewModel::confirmRestoreBackup,
                            onDismissBackupPreview = intercomViewModel::dismissBackupPreview,
                            onSelectLoopbackMode = intercomViewModel::selectLoopbackMode,
                            onStartLoopback = intercomViewModel::startLoopbackTest,
                            onStopLoopback = intercomViewModel::stopLoopbackTest,
                            onSetRiderSimulation = intercomViewModel::setRiderSimulationEnabled,
                            onTestQuickSignalTts = intercomViewModel::triggerTestQuickSignalTts,
                            onTestSosAlert = intercomViewModel::triggerTestSosAlert,
                            onCheckUpdateManually = intercomViewModel::checkUpdateManually
                        )
                    }
                }

                // Global Quick Signal Banner visible across Konvoi, Kokpit, Garasi, and Setelan
                SignalBannerOverlay(
                    alert = intercomState.activeSignalBanner,
                    onDismiss = intercomViewModel::dismissSignalBanner,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }

    val activeSos = intercomState.activeSosAlert
    if (activeSos != null) {
        SosAlertDialog(
            alert = activeSos,
            onDismiss = intercomViewModel::dismissSosAlert
        )
    }

    AutoUpdateDialogHost(
        updateState = updateState,
        onStartDownload = intercomViewModel::startUpdateDownload,
        onOpenUnknownSources = intercomViewModel::openUnknownSourcesSettings,
        onDismiss = intercomViewModel::dismissUpdateDialog
    )
}
