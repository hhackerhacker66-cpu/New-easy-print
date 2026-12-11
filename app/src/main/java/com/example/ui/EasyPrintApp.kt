package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.PrinterStatus
import com.example.ui.components.EasyPrintBrandLogo
import com.example.ui.components.EasyPrintScreenSurface
import com.example.ui.screens.AutoPrintScreen
import com.example.ui.screens.DirectPrintScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.IdAadhaarScreen
import com.example.ui.screens.LivePrintScreen
import com.example.ui.screens.PassportPhotoStudioScreen
import com.example.ui.screens.PdfToolsScreen
import com.example.ui.screens.PhotoEditorStudioScreen
import com.example.ui.screens.PrinterManagerScreen
import com.example.ui.screens.QueueHistoryScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.SettingsAboutScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.ThemeStudioScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.EasyPrintTheme
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed

sealed interface EasyPrintRoute {
    data object Home : EasyPrintRoute
    data object ToolsHub : EasyPrintRoute
    data class Printers(val filter: String = "ALL") : EasyPrintRoute
    data object Settings : EasyPrintRoute
    data class DirectPrint(val mode: String = "DIRECT") : EasyPrintRoute
    data object PassportStudio : EasyPrintRoute
    data object AutoPrint : EasyPrintRoute
    data object LivePrint : EasyPrintRoute
    data class PdfTools(val initialTab: Int = 0) : EasyPrintRoute
    data class PhotoStudio(val initialMode: String = "EDIT") : EasyPrintRoute
    data class IdAadhaar(val aadhaarMode: Boolean = false) : EasyPrintRoute
    data class Scanner(val initialTab: Int = 0) : EasyPrintRoute
    data object QueueHistory : EasyPrintRoute
    data object FileManager : EasyPrintRoute
    data object ThemeStudio : EasyPrintRoute
}

private data class TopTab(
    val route: EasyPrintRoute,
    val label: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EasyPrintApp(
    viewModel: EasyPrintViewModel,
    skipSplash: Boolean = false
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allPrinters by viewModel.allPrinters.collectAsStateWithLifecycle()
    val activePrinter by viewModel.activePrinter.collectAsStateWithLifecycle()
    val isScanning by viewModel.isDiscoveringPrinters.collectAsStateWithLifecycle()
    val wifiDirectState by viewModel.wifiDirectState.collectAsStateWithLifecycle()
    val discoveredScanners by viewModel.discoveredScanners.collectAsStateWithLifecycle()
    val livePrintState by viewModel.livePrintState.collectAsStateWithLifecycle()
    val printJobs by viewModel.printJobs.collectAsStateWithLifecycle()
    val autoPrintOrders by viewModel.autoPrintOrders.collectAsStateWithLifecycle()
    val autoPrintServerState by viewModel.autoPrintServerState.collectAsStateWithLifecycle()
    val currentFolder by viewModel.currentFolder.collectAsStateWithLifecycle()
    val folderFiles by viewModel.folderFiles.collectAsStateWithLifecycle()
    val storageUsage by viewModel.storageUsage.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var showSplash by remember { mutableStateOf(!skipSplash) }
    val backStack = remember { mutableStateListOf<EasyPrintRoute>(EasyPrintRoute.Home) }
    val currentRoute = backStack.lastOrNull() ?: EasyPrintRoute.Home

    fun navigate(route: EasyPrintRoute) {
        if (backStack.lastOrNull() != route) {
            backStack.add(route)
        }
    }

    fun selectTopTab(route: EasyPrintRoute) {
        backStack.clear()
        backStack.add(route)
    }

    fun popBack() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    BackHandler(enabled = !showSplash && backStack.size > 1) {
        popBack()
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    // Jump directly to DirectPrint if an incoming PDF/Image share arrived
    val pendingShared by viewModel.pendingDirectPrintFile.collectAsStateWithLifecycle()
    LaunchedEffect(pendingShared, showSplash) {
        if (pendingShared != null && !showSplash && currentRoute !is EasyPrintRoute.DirectPrint) {
            navigate(EasyPrintRoute.DirectPrint("DIRECT"))
        }
    }

    EasyPrintTheme(
        settings = settings
    ) {
        AnimatedContent(
            targetState = showSplash,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "splash_to_main"
        ) { splashVisible ->
            if (splashVisible) {
                SplashScreen(onFinished = { showSplash = false })
            } else {
                val topTabs = listOf(
                    TopTab(EasyPrintRoute.Home, "Home", Icons.Rounded.Home),
                    TopTab(EasyPrintRoute.ToolsHub, "Tools", Icons.Rounded.Build),
                    TopTab(EasyPrintRoute.Printers("ALL"), "Printers", Icons.Rounded.Router),
                    TopTab(EasyPrintRoute.Settings, "Settings", Icons.Rounded.Settings)
                )

                val isTopLevel = currentRoute is EasyPrintRoute.Home ||
                    currentRoute is EasyPrintRoute.ToolsHub ||
                    (currentRoute is EasyPrintRoute.Printers && backStack.size == 1) ||
                    (currentRoute is EasyPrintRoute.Settings && backStack.size == 1)

                val screenTitle = when (currentRoute) {
                    EasyPrintRoute.Home -> "EASY PRINT"
                    EasyPrintRoute.ToolsHub -> "PDF & Scan Tools"
                    is EasyPrintRoute.Printers -> "Printer Manager"
                    EasyPrintRoute.Settings -> "Settings"
                    is EasyPrintRoute.DirectPrint -> "DIRECT PRINT"
                    EasyPrintRoute.PassportStudio -> "Passport Photo Studio"
                    EasyPrintRoute.AutoPrint -> "AUTO PRINT"
                    EasyPrintRoute.LivePrint -> "Current Print Jobs"
                    is EasyPrintRoute.PdfTools -> "PDF Tools Studio"
                    is EasyPrintRoute.PhotoStudio -> if (currentRoute.initialMode.equals("CROP", true)) "Crop Image" else "Photo Editor Studio"
                    is EasyPrintRoute.IdAadhaar -> if (currentRoute.aadhaarMode) "Aadhaar Printing" else "ID Card Printing"
                    is EasyPrintRoute.Scanner -> "Scanner Studio"
                    EasyPrintRoute.QueueHistory -> "Queue & History"
                    EasyPrintRoute.FileManager -> "File Manager"
                    EasyPrintRoute.ThemeStudio -> "Theme Studio"
                }

                val isPrinterConnected = activePrinter != null &&
                    activePrinter?.status != PrinterStatus.OFFLINE &&
                    activePrinter?.status != PrinterStatus.DISCONNECTED
                val activeQueueCount = printJobs.count { it.status == "PENDING" || it.status == "PRINTING" }
                val pendingAutoPrintCount = autoPrintOrders.count { it.status == "PENDING_PAYMENT" || it.status == "QUEUED_USB" }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useNavRail = maxWidth >= 700.dp

                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useNavRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                Spacer(modifier = Modifier.size(12.dp))
                                topTabs.forEach { tab ->
                                    val selected = when (tab.route) {
                                        EasyPrintRoute.Home -> currentRoute is EasyPrintRoute.Home
                                        EasyPrintRoute.ToolsHub -> currentRoute is EasyPrintRoute.ToolsHub
                                        is EasyPrintRoute.Printers -> currentRoute is EasyPrintRoute.Printers
                                        EasyPrintRoute.Settings -> currentRoute is EasyPrintRoute.Settings
                                        else -> false
                                    }
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { selectTopTab(tab.route) },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }
                        }

                        Scaffold(
                            modifier = Modifier.weight(1f),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                            snackbarHost = {
                                SnackbarHost(snackbarHostState) { data ->
                                    Snackbar(
                                        snackbarData = data,
                                        containerColor = MaterialTheme.colorScheme.inverseSurface,
                                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                                        actionColor = MaterialTheme.colorScheme.primary
                                    )
                                }
                            },
                            topBar = {
                                Column {
                                    TopAppBar(
                                        colors = TopAppBarDefaults.topAppBarColors(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            scrolledContainerColor = MaterialTheme.colorScheme.surface,
                                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                                            actionIconContentColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                    navigationIcon = {
                                        if (!isTopLevel) {
                                            IconButton(
                                                onClick = { popBack() },
                                                modifier = Modifier.testTag("top_back_button")
                                            ) {
                                                Icon(
                                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                                    contentDescription = "Navigate back"
                                                )
                                            }
                                        }
                                    },
                                    title = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (currentRoute is EasyPrintRoute.Home) {
                                                EasyPrintBrandLogo(size = 34.dp, paperProgress = 0.6f)
                                            }
                                            Column {
                                                Text(
                                                    text = screenTitle,
                                                    style = MaterialTheme.typography.titleLarge.copy(
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                )
                                                if (currentRoute is EasyPrintRoute.Home) {
                                                    Text(
                                                        text = "Made By Mandeep",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    actions = {
                                        IconButton(
                                            onClick = { navigate(EasyPrintRoute.QueueHistory) },
                                            modifier = Modifier.testTag("top_queue_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Queue,
                                                contentDescription = "Print Queue & History",
                                                tint = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        IconButton(
                                            onClick = { navigate(EasyPrintRoute.Printers("ALL")) },
                                            modifier = Modifier.testTag("top_printer_status_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Print,
                                                contentDescription = "Printer Connection Status",
                                                tint = if (isPrinterConnected) StatusGreen else StatusRed
                                            )
                                        }
                                    }
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            },
                            bottomBar = {
                                if (!useNavRail) {
                                    Column {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        NavigationBar(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                            tonalElevation = 0.dp,
                                            windowInsets = WindowInsets.navigationBars
                                        ) {
                                            topTabs.forEach { tab ->
                                                val selected = when (tab.route) {
                                                    EasyPrintRoute.Home -> currentRoute is EasyPrintRoute.Home
                                                    EasyPrintRoute.ToolsHub -> currentRoute is EasyPrintRoute.ToolsHub
                                                    is EasyPrintRoute.Printers -> currentRoute is EasyPrintRoute.Printers
                                                    EasyPrintRoute.Settings -> currentRoute is EasyPrintRoute.Settings
                                                    else -> false
                                                }
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = { selectTopTab(tab.route) },
                                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                                    label = { Text(tab.label) },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                    ),
                                                    modifier = Modifier.testTag("nav_${tab.label.lowercase()}")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            EasyPrintScreenSurface(
                                modifier = Modifier.padding(innerPadding)
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                                        when (val route = currentRoute) {
                                            EasyPrintRoute.Home -> HomeDashboardScreen(
                                                activePrinter = activePrinter,
                                                nearbyCount = allPrinters.size,
                                                activeQueueCount = activeQueueCount,
                                                pendingAutoPrintCount = pendingAutoPrintCount,
                                                livePrintState = livePrintState,
                                                autoPrintEnabled = settings.autoPrintEnabled,
                                                onNavigateDirectPrint = { mode -> navigate(EasyPrintRoute.DirectPrint(mode)) },
                                                onNavigatePassportStudio = { navigate(EasyPrintRoute.PassportStudio) },
                                                onNavigateAutoPrint = { navigate(EasyPrintRoute.AutoPrint) },
                                                onNavigatePdfTools = { tab -> navigate(EasyPrintRoute.PdfTools(tab)) },
                                                onNavigatePhotoStudio = { mode -> navigate(EasyPrintRoute.PhotoStudio(mode)) },
                                                onNavigateIdCard = { aadhaar -> navigate(EasyPrintRoute.IdAadhaar(aadhaar)) },
                                                onNavigateScanner = { tab -> navigate(EasyPrintRoute.Scanner(tab)) },
                                                onNavigatePrinters = { filter -> navigate(EasyPrintRoute.Printers(filter)) },
                                                onNavigateQueueHistory = { navigate(EasyPrintRoute.QueueHistory) },
                                                onNavigateLivePrint = { navigate(EasyPrintRoute.LivePrint) },
                                                onNavigateFiles = { navigate(EasyPrintRoute.FileManager) },
                                                onNavigateThemes = { navigate(EasyPrintRoute.ThemeStudio) },
                                                onNavigateSettings = { navigate(EasyPrintRoute.Settings) }
                                            )

                                            EasyPrintRoute.PassportStudio -> PassportPhotoStudioScreen(
                                                viewModel = viewModel,
                                                printers = allPrinters,
                                                activePrinter = activePrinter,
                                                onOpenPrinters = { navigate(EasyPrintRoute.Printers("ALL")) },
                                                onNavigateLivePrint = { navigate(EasyPrintRoute.LivePrint) }
                                            )

                                            EasyPrintRoute.AutoPrint -> AutoPrintScreen(
                                                viewModel = viewModel,
                                                settings = settings,
                                                serverState = autoPrintServerState,
                                                orders = autoPrintOrders,
                                                printers = allPrinters,
                                                livePrintState = livePrintState,
                                                onOpenUsbPrinters = { navigate(EasyPrintRoute.Printers("USB")) },
                                                onNavigateLivePrint = { navigate(EasyPrintRoute.LivePrint) }
                                            )

                                            EasyPrintRoute.ToolsHub -> ToolsHubScreen(
                                                onOpenPdfTools = { navigate(EasyPrintRoute.PdfTools(it)) },
                                                onOpenPhotoStudio = { navigate(EasyPrintRoute.PhotoStudio(it)) },
                                                onOpenIdCard = { navigate(EasyPrintRoute.IdAadhaar(it)) },
                                                onOpenScanner = { navigate(EasyPrintRoute.Scanner(it)) },
                                                onOpenFiles = { navigate(EasyPrintRoute.FileManager) },
                                                onOpenQueue = { navigate(EasyPrintRoute.QueueHistory) },
                                                onOpenThemes = { navigate(EasyPrintRoute.ThemeStudio) }
                                            )

                                            is EasyPrintRoute.Printers -> PrinterManagerScreen(
                                                printers = allPrinters,
                                                isScanning = isScanning,
                                                initialFilter = route.filter,
                                                wifiDirectState = wifiDirectState,
                                                onRefresh = { viewModel.refreshPrinters() },
                                                onScanBluetooth = { viewModel.startBluetoothDiscovery() },
                                                onDiagnosePrinter = { p, cb -> viewModel.diagnosePrinter(p, cb) },
                                                onProbeManualIp = { ip, port, cb -> viewModel.probeManualIp(ip, port, cb) },
                                                onConnect = { viewModel.connectPrinter(it) },
                                                onDisconnect = { viewModel.disconnectPrinter(it) },
                                                onSetDefault = { viewModel.setDefaultPrinter(it) },
                                                onTestPrint = { p ->
                                                    viewModel.printTestPage(p) { navigate(EasyPrintRoute.LivePrint) }
                                                },
                                                onRemoveSaved = { viewModel.removeSavedPrinter(it) }
                                            )

                                            is EasyPrintRoute.DirectPrint -> DirectPrintScreen(
                                                viewModel = viewModel,
                                                mode = route.mode,
                                                printers = allPrinters,
                                                activePrinter = activePrinter,
                                                settings = settings,
                                                onOpenPrinters = { navigate(EasyPrintRoute.Printers("ALL")) },
                                                onNavigateLivePrint = { navigate(EasyPrintRoute.LivePrint) }
                                            )

                                            EasyPrintRoute.LivePrint -> LivePrintScreen(
                                                state = livePrintState,
                                                formatBytes = viewModel::formatBytes,
                                                onCancel = { viewModel.printEngine.cancelActivePrint() },
                                                onRetry = { viewModel.printEngine.retryLastPrint() },
                                                onDone = { popBack() }
                                            )

                                            is EasyPrintRoute.PdfTools -> PdfToolsScreen(
                                                viewModel = viewModel,
                                                initialTab = route.initialTab,
                                                onPrintFile = { file ->
                                                    viewModel.queueFileForDirectPrint(file)
                                                    navigate(EasyPrintRoute.DirectPrint("DIRECT"))
                                                }
                                            )

                                            is EasyPrintRoute.PhotoStudio -> PhotoEditorStudioScreen(
                                                viewModel = viewModel,
                                                initialMode = route.initialMode,
                                                onPrintFile = { file ->
                                                    viewModel.queueFileForDirectPrint(file)
                                                    navigate(EasyPrintRoute.DirectPrint("DIRECT"))
                                                }
                                            )

                                            is EasyPrintRoute.IdAadhaar -> IdAadhaarScreen(
                                                viewModel = viewModel,
                                                initialAadhaarMode = route.aadhaarMode,
                                                onPrintFile = { file ->
                                                    viewModel.queueFileForDirectPrint(file)
                                                    navigate(EasyPrintRoute.DirectPrint("DIRECT"))
                                                }
                                            )

                                            is EasyPrintRoute.Scanner -> ScannerScreen(
                                                viewModel = viewModel,
                                                initialTab = route.initialTab,
                                                scanners = discoveredScanners,
                                                onPrintFile = { file ->
                                                    viewModel.queueFileForDirectPrint(file)
                                                    navigate(EasyPrintRoute.DirectPrint("DIRECT"))
                                                }
                                            )

                                            EasyPrintRoute.QueueHistory -> QueueHistoryScreen(
                                                jobs = printJobs,
                                                onCancelActive = { viewModel.printEngine.cancelActivePrint() },
                                                onReprint = { job ->
                                                    viewModel.reprintHistoryJob(job) { navigate(EasyPrintRoute.LivePrint) }
                                                },
                                                onDeleteJob = { viewModel.deleteHistoryJob(it) },
                                                onClearHistory = { viewModel.clearHistory() }
                                            )

                                            EasyPrintRoute.FileManager -> FileManagerScreen(
                                                viewModel = viewModel,
                                                currentFolder = currentFolder,
                                                files = folderFiles,
                                                onPrintFile = { file ->
                                                    viewModel.queueFileForDirectPrint(file)
                                                    navigate(EasyPrintRoute.DirectPrint("DIRECT"))
                                                }
                                            )

                                            EasyPrintRoute.ThemeStudio -> ThemeStudioScreen(
                                                viewModel = viewModel,
                                                settings = settings
                                            )

                                            EasyPrintRoute.Settings -> SettingsAboutScreen(
                                                viewModel = viewModel,
                                                settings = settings,
                                                activePrinter = activePrinter,
                                                storageUsage = storageUsage,
                                                onOpenPrinters = { navigate(EasyPrintRoute.Printers("ALL")) },
                                                onOpenThemes = { navigate(EasyPrintRoute.ThemeStudio) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
