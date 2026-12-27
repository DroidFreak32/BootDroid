package win.droidfreak32.bootdroid.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import win.droidfreak32.bootdroid.core.usb.ConfigFsGadgetController
import win.droidfreak32.bootdroid.ui.components.CreateImageDialog
import win.droidfreak32.bootdroid.ui.components.DownloadDistroSheet
import win.droidfreak32.bootdroid.ui.components.HostImageSheet
import win.droidfreak32.bootdroid.ui.screens.FlashSdScreen
import win.droidfreak32.bootdroid.ui.screens.ImagesScreen
import win.droidfreak32.bootdroid.ui.screens.OnboardingScreen
import win.droidfreak32.bootdroid.ui.screens.SettingsScreen
import win.droidfreak32.bootdroid.ui.theme.BootDroidTheme

private enum class AppTab(
    val label: String,
    val icon: ImageVector,
) {
    IMAGES("Images", Icons.Rounded.Album),
    FLASH_SD("Flash SD", Icons.Rounded.SdCard),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BootDroidApp(
    viewModel: BootDroidViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(AppTab.IMAGES) }
    var selectedImageKernelPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showDownloadSheet by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val selectedImage = remember(selectedImageKernelPath, uiState.images) {
        selectedImageKernelPath?.let { path -> uiState.images.firstOrNull { it.kernelPath == path } }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeSnackbar()
        }
    }

    BootDroidTheme(
        themeMode = uiState.themeMode,
        dynamicColor = uiState.dynamicColor,
        amoledBlack = uiState.amoledBlack,
    ) {
        if (!uiState.onboardingCompleted) {
            OnboardingScreen(
                rootAvailable = uiState.status.rootAvailable,
                rootProvider = uiState.status.rootProvider,
                onRecheckRoot = { viewModel.refresh() },
                onFinish = { viewModel.completeOnboarding() },
            )
            return@BootDroidTheme
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                AppTab.IMAGES -> "BootDroid"
                                AppTab.FLASH_SD -> "Flash SD Card"
                                AppTab.SETTINGS -> "Settings"
                            },
                        )
                    },
                    actions = {
                        if (currentTab == AppTab.IMAGES && uiState.status.rootAvailable) {
                            IconButton(
                                onClick = { showDownloadSheet = true },
                                enabled = uiState.activeDownload == null,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = "Download ISO",
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                if (currentTab == AppTab.FLASH_SD) {
                                    viewModel.refreshSdCards()
                                    if (uiState.rpiOsImages.isEmpty()) {
                                        viewModel.loadRaspberryPiOsCatalog()
                                    }
                                } else {
                                    viewModel.refresh()
                                }
                            },
                            enabled = !uiState.isBusy && uiState.activeFlash == null,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh",
                            )
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            },
            floatingActionButton = {
                if (currentTab == AppTab.IMAGES && uiState.status.rootAvailable) {
                    ExtendedFloatingActionButton(
                        onClick = { showCreateDialog = true },
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text("New Image") },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            when (currentTab) {
                AppTab.IMAGES -> ImagesScreen(
                    uiState = uiState,
                    innerPadding = innerPadding,
                    onSelectImage = { selectedImageKernelPath = it.kernelPath },
                    onSwitchLunMode = { lunIndex, mode ->
                        viewModel.switchLunMode(lunIndex, mode)
                    },
                    onEjectLun = { lunIndex -> viewModel.ejectLun(lunIndex) },
                    onEjectAll = { viewModel.ejectAll() },
                    onInitMassStorage = { viewModel.initializeMassStorage() },
                    onRefresh = { viewModel.refresh() },
                    onDownloadClick = { showDownloadSheet = true },
                    onCancelDownload = { viewModel.cancelDownload() },
                    onCreateBlankClick = { showCreateDialog = true },
                )

                AppTab.FLASH_SD -> FlashSdScreen(
                    uiState = uiState,
                    innerPadding = innerPadding,
                    onRefreshSdCards = { viewModel.refreshSdCards() },
                    onLoadRpiCatalog = { viewModel.loadRaspberryPiOsCatalog() },
                    onSelectSdCard = { viewModel.selectSdCard(it) },
                    onFlashRpiOs = { image, card, verify ->
                        viewModel.flashRaspberryPiOs(image, card, verify)
                    },
                    onFlashLocalImage = { image, card ->
                        viewModel.flashLocalImageToSd(image, card)
                    },
                    onCancelFlash = { viewModel.cancelFlash() },
                    onDismissResult = { viewModel.dismissFlashResult() },
                )

                AppTab.SETTINGS -> SettingsScreen(
                    uiState = uiState,
                    innerPadding = innerPadding,
                    onAddDirectory = { viewModel.addDirectory(it) },
                    onRemoveDirectory = { viewModel.removeDirectory(it) },
                    onKeepAdbDefaultChange = { viewModel.setKeepAdbDefault(it) },
                    onScanSubdirsChange = { viewModel.setScanSubdirectories(it) },
                    onDynamicColorChange = { viewModel.setDynamicColor(it) },
                    onThemeModeChange = { viewModel.setThemeMode(it) },
                    onAmoledBlackChange = { viewModel.setAmoledBlack(it) },
                    onInstallBootTest = { viewModel.installBootTestImage() },
                    onResetUsb = { viewModel.ejectAll() },
                    onOpenSetupGuide = { viewModel.reopenOnboarding() },
                )
            }
        }

        val activeImage = selectedImage
        if (activeImage != null) {
            val hostedLun = uiState.status.hostedLunFor(activeImage.kernelPath)
            val activeCount = if (uiState.status.isHosting) uiState.status.hostedLuns.size else 0
            val canAddAlongside = hostedLun == null && activeCount in 1 until ConfigFsGadgetController.MAX_LUNS
            HostImageSheet(
                image = activeImage,
                hostedLun = hostedLun,
                canAddAlongside = canAddAlongside,
                nextDriveNumber = activeCount + 1,
                isBusy = uiState.isBusy,
                onDismiss = { selectedImageKernelPath = null },
                onHostReplace = { mode ->
                    if (hostedLun != null) {
                        viewModel.switchLunMode(hostedLun.index, mode)
                    } else {
                        viewModel.hostImage(activeImage, mode, addAlongside = false)
                    }
                },
                onHostAdd = { mode ->
                    viewModel.hostImage(activeImage, mode, addAlongside = true)
                },
                onEject = {
                    if (hostedLun != null) {
                        viewModel.ejectLun(hostedLun.index)
                    } else {
                        viewModel.ejectAll()
                    }
                },
                onDelete = { viewModel.deleteImage(activeImage) },
            )
        }

        if (showCreateDialog) {
            CreateImageDialog(
                directories = uiState.imageDirectories,
                onDismiss = { showCreateDialog = false },
                onCreate = { dir, name, sizeMb, fs ->
                    showCreateDialog = false
                    viewModel.createBlankImage(dir, name, sizeMb, fs)
                },
            )
        }

        if (showDownloadSheet) {
            DownloadDistroSheet(
                directories = uiState.imageDirectories,
                isDownloading = uiState.activeDownload != null,
                onDismiss = { showDownloadSheet = false },
                onInstallBootTest = { dir ->
                    viewModel.installBootTestImage(targetDirectory = dir)
                },
                onDownloadEdition = { entry, edition, dir ->
                    viewModel.downloadDistroEdition(entry, edition, dir)
                },
                onDownloadCustomUrl = { url, dir ->
                    viewModel.downloadCustomUrl(url, dir)
                },
            )
        }
    }
}
