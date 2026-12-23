package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.service.NotificationHelper
import com.example.ui.MainViewModel
import com.example.ui.components.NowPlayingMiniBar
import com.example.ui.screens.AppsIntegrationScreen
import com.example.ui.screens.CockpitHomeScreen
import com.example.ui.screens.DriveSessionScreen
import com.example.ui.screens.SetupSettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.DriveCueTheme

private const val ROUTE_COCKPIT = "cockpit"
private const val ROUTE_DRIVE = "drive"
private const val ROUTE_APPS = "apps"
private const val ROUTE_SETUP = "setup"

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val destinations = listOf(
    NavDestination(ROUTE_COCKPIT, R.string.nav_home, Icons.Rounded.DirectionsCar, Icons.Outlined.DirectionsCar, "nav_cockpit"),
    NavDestination(ROUTE_DRIVE, R.string.nav_drive, Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq, "nav_drive"),
    NavDestination(ROUTE_APPS, R.string.nav_apps, Icons.Rounded.Apps, Icons.Outlined.Apps, "nav_apps"),
    NavDestination(ROUTE_SETUP, R.string.nav_settings, Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_setup")
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenBehavior()

        val autoStart = intent?.getBooleanExtra(NotificationHelper.EXTRA_AUTO_START_DRIVE, false) == true
        val triggerDevice = intent?.getStringExtra(NotificationHelper.EXTRA_TRIGGER_DEVICE_NAME)

        setContent {
            val vm: MainViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            var showSplash by rememberSaveable { mutableStateOf(!autoStart) }

            DriveCueTheme(
                forceDarkCockpit = settings.forceDarkCockpit,
                useDynamicColor = settings.useDynamicColor
            ) {
                if (showSplash) {
                    SplashScreen(onFinished = { showSplash = false })
                } else {
                    DriveCueRoot(
                        viewModel = vm,
                        autoStartDrive = autoStart,
                        triggerDeviceName = triggerDevice
                    )
                }
            }
        }
    }

    private fun configureLockScreenBehavior() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(NotificationHelper.EXTRA_AUTO_START_DRIVE, false)) {
            val deviceName = intent.getStringExtra(NotificationHelper.EXTRA_TRIGGER_DEVICE_NAME)
            (application as? DriveCueApp)?.driveSessionController?.startSession(
                triggerDeviceName = deviceName,
                useTestDialogueMode = false,
                skipDelay = true,
                autoListenMic = true
            )
        }
    }
}

@Composable
private fun DriveCueRoot(
    viewModel: MainViewModel,
    autoStartDrive: Boolean,
    triggerDeviceName: String?
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_COCKPIT

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val discoveredApps by viewModel.discoveredApps.collectAsStateWithLifecycle()
    val isScanningApps by viewModel.isScanningApps.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val hasBtPermission by viewModel.hasBluetoothPermission.collectAsStateWithLifecycle()
    val ttsEngines by viewModel.ttsEngines.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val treeBrowser by viewModel.treeBrowser.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.statusBannerMessage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingStartTestMode by remember { mutableStateOf<Boolean?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val testMode = pendingStartTestMode
        pendingStartTestMode = null
        if (testMode != null) {
            viewModel.startDriveSession(testMode = testMode)
            navController.navigate(ROUTE_DRIVE) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(bannerMessage) {
        bannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(autoStartDrive) {
        if (autoStartDrive) {
            viewModel.startDriveSession(deviceName = triggerDeviceName, testMode = false)
            navController.navigate(ROUTE_DRIVE) {
                launchSingleTop = true
            }
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val showChrome = currentRoute != ROUTE_DRIVE
        val showMiniPlayer = showChrome && playbackState.isConnected

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail && showChrome) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    destinations.forEach { dest ->
                        val selected = currentRoute == dest.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(dest.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes)
                                )
                            },
                            label = { Text(stringResource(dest.labelRes)) },
                            modifier = Modifier.testTag(dest.testTag)
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (showChrome) {
                        Column {
                            AnimatedVisibility(
                                visible = showMiniPlayer,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                NowPlayingMiniBar(
                                    playback = playbackState,
                                    onTogglePlayPause = viewModel::togglePlayPause,
                                    onSkipNext = viewModel::skipNext,
                                    onOpenApp = viewModel::openActiveMediaApp,
                                    onDismiss = viewModel::stopAndDismissPlayer
                                )
                            }
                            if (!useRail) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    destinations.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateTopLevel(dest.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = stringResource(dest.labelRes)
                                                )
                                            },
                                            label = { Text(stringResource(dest.labelRes)) },
                                            modifier = Modifier.testTag(dest.testTag)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_COCKPIT,
                    modifier = Modifier.padding(innerPadding)
                ) {
                    composable(ROUTE_COCKPIT) {
                        CockpitHomeScreen(
                            settings = settings,
                            discoveredApps = discoveredApps,
                            recentLogs = recentLogs,
                            hasBtPermission = hasBtPermission,
                            onToggleAutoTrigger = viewModel::setAutoTriggerEnabled,
                            onStartDrivePrompt = { testMode ->
                                val hasMic = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMic || testMode) {
                                    viewModel.startDriveSession(testMode = testMode)
                                    navigateTopLevel(ROUTE_DRIVE)
                                } else {
                                    pendingStartTestMode = testMode
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onStartCategory = { category ->
                                viewModel.startCategoryDirect(category, testMode = false)
                                navigateTopLevel(ROUTE_DRIVE)
                            },
                            onTestVoice = viewModel::testVoiceGreeting,
                            onOpenAppsTab = { navigateTopLevel(ROUTE_APPS) },
                            onOpenSetupTab = { navigateTopLevel(ROUTE_SETUP) },
                            onClearLogs = viewModel::clearDriveLogs
                        )
                    }

                    composable(ROUTE_DRIVE) {
                        DriveSessionScreen(
                            state = sessionState,
                            settings = settings,
                            playback = playbackState,
                            onStartSession = { testMode ->
                                viewModel.startDriveSession(testMode = testMode)
                            },
                            onToggleTestMode = viewModel.sessionController::toggleTestDialogueMode,
                            onSelectCategory = viewModel.sessionController::selectCategory,
                            onSelectPodcastMode = viewModel::selectPodcastMode,
                            onSelectItem = viewModel.sessionController::selectItem,
                            onShowMoreOptions = viewModel.sessionController::showMoreOptions,
                            onListenNow = viewModel.sessionController::triggerMicForCurrentPhase,
                            onRepeatPrompt = viewModel.sessionController::repeatCurrentPrompt,
                            onGoBackToCategories = viewModel.sessionController::goBackToCategories,
                            onCancelAndClose = {
                                viewModel.sessionController.cancelSession()
                                navigateTopLevel(ROUTE_COCKPIT)
                            },
                            onOpenAppsTab = { navigateTopLevel(ROUTE_APPS) },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSkipPrevious = viewModel::skipPrevious,
                            onSkipNext = viewModel::skipNext,
                            onSeekBack = { viewModel.seekBy(-10_000L) },
                            onSeekForward = { viewModel.seekBy(30_000L) },
                            onOpenMediaApp = {
                                val pkg = playbackState.packageName.ifBlank { sessionState.activeAppPackage.orEmpty() }
                                if (pkg.isNotBlank()) viewModel.openMediaApp(pkg)
                            }
                        )
                    }

                    composable(ROUTE_APPS) {
                        AppsIntegrationScreen(
                            settings = settings,
                            discoveredApps = discoveredApps,
                            isScanning = isScanningApps,
                            treeBrowser = treeBrowser,
                            onRefreshApps = viewModel::refreshDiscoveredApps,
                            onAssignApp = viewModel::assignAppToCategory,
                            onOpenTreeBrowser = viewModel::openTreeBrowser,
                            onNavigateIntoFolder = viewModel::navigateIntoFolder,
                            onNavigateBrowserUp = viewModel::navigateBrowserUp,
                            onCloseTreeBrowser = viewModel::closeTreeBrowser,
                            onPinFolder = viewModel::pinFolderForSlot,
                            onClearPinnedFolders = viewModel::clearPinnedFolders,
                            onTestPlayItem = viewModel::testPlayItemFromBrowser,
                            onOpenStoreListing = viewModel::openStoreListing
                        )
                    }

                    composable(ROUTE_SETUP) {
                        SetupSettingsScreen(
                            settings = settings,
                            pairedDevices = pairedDevices,
                            hasBtPermission = hasBtPermission,
                            ttsEngines = ttsEngines,
                            onPermissionsUpdated = viewModel::refreshPairedDevices,
                            onRefreshDevices = viewModel::refreshPairedDevices,
                            onToggleAutoTrigger = viewModel::setAutoTriggerEnabled,
                            onToggleCarDevice = viewModel::toggleCarDevice,
                            onRenameCarDevice = viewModel::renameCarDevice,
                            onSetConnectDelay = viewModel::setConnectDelay,
                            onSetCooldownMinutes = viewModel::setCooldownMinutes,
                            onSetTtsEngine = viewModel::setTtsEngine,
                            onSetSpeechRate = viewModel::setTtsSpeechRate,
                            onSetPitch = viewModel::setTtsPitch,
                            onSetDuckAudio = viewModel::setDuckAudio,
                            onSetMaxItems = viewModel::setMaxSpokenItems,
                            onSetPreferOffline = viewModel::setPreferOfflineSpeech,
                            onSetOpenMediaAppAfterChoice = viewModel::setOpenMediaAppAfterChoice,
                            onSetUseDynamicColor = viewModel::setUseDynamicColor,
                            onSetForceDarkCockpit = viewModel::setForceDarkCockpit,
                            onSetShowTestingTools = viewModel::setShowTestingTools,
                            onTestVoice = viewModel::testVoiceGreeting,
                            onPreviewDialogueFlow = {
                                viewModel.startDriveSession(testMode = true)
                                navigateTopLevel(ROUTE_DRIVE)
                            },
                            onOpenTtsSettings = viewModel::openSystemTtsSettings,
                            onOpenBatterySettings = viewModel::openBatteryOptimizationSettings
                        )
                    }
                }
            }
        }
    }
}
