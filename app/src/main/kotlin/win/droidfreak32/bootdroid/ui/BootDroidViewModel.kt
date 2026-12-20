package win.droidfreak32.bootdroid.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import win.droidfreak32.bootdroid.core.download.DistroEdition
import win.droidfreak32.bootdroid.core.download.DistroEntry
import win.droidfreak32.bootdroid.core.download.DownloadProgress
import win.droidfreak32.bootdroid.core.download.IsoDownloader
import win.droidfreak32.bootdroid.core.root.ProcessRootShell
import win.droidfreak32.bootdroid.core.usb.BlankImageFilesystem
import win.droidfreak32.bootdroid.core.usb.BootTestInstaller
import win.droidfreak32.bootdroid.core.usb.ConfigFsGadgetController
import win.droidfreak32.bootdroid.core.usb.DiskImage
import win.droidfreak32.bootdroid.core.usb.GadgetStatus
import win.droidfreak32.bootdroid.core.usb.HostMode
import win.droidfreak32.bootdroid.core.usb.PathNormalizer
import win.droidfreak32.bootdroid.data.AppPreferences
import win.droidfreak32.bootdroid.data.AppThemeMode
import win.droidfreak32.bootdroid.service.DownloadForegroundService
import win.droidfreak32.bootdroid.service.HostingForegroundService

data class BootDroidUiState(
    val isInitialLoading: Boolean = true,
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val status: GadgetStatus = GadgetStatus(),
    val images: List<DiskImage> = emptyList(),
    val imageDirectories: List<String> = AppPreferences.DEFAULT_DIRECTORIES,
    val keepAdbDefault: Boolean = false,
    val scanSubdirectories: Boolean = false,
    val dynamicColor: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val amoledBlack: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val activeDownload: DownloadProgress? = null,
    val snackbarMessage: String? = null,
)

class BootDroidViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val prefs = AppPreferences(application)
    private val rootShell = ProcessRootShell()
    private val controller = ConfigFsGadgetController(rootShell)
    private val downloader = IsoDownloader(application, rootShell)
    private val bootTestInstaller = BootTestInstaller(application, rootShell)
    private var downloadJob: Job? = null

    private val _uiState = MutableStateFlow(
        BootDroidUiState(
            imageDirectories = prefs.imageDirectories,
            keepAdbDefault = prefs.keepAdbDefault,
            scanSubdirectories = prefs.scanSubdirectories,
            dynamicColor = prefs.dynamicColor,
            themeMode = prefs.themeMode,
            amoledBlack = prefs.amoledBlack,
            onboardingCompleted = prefs.onboardingCompleted,
        ),
    )
    val uiState: StateFlow<BootDroidUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            HostingForegroundService.ejectEvents.collect {
                refresh()
            }
        }
        viewModelScope.launch {
            DownloadForegroundService.cancelEvents.collect {
                cancelDownload()
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = null) }
            val status = controller.queryStatus()
            val images = if (status.rootAvailable) {
                controller.scanImages(
                    directories = _uiState.value.imageDirectories,
                    includeSubdirectories = _uiState.value.scanSubdirectories,
                ).getOrDefault(emptyList())
            } else {
                emptyList()
            }
            syncServiceNotification(status)
            _uiState.update {
                it.copy(
                    isInitialLoading = false,
                    isBusy = false,
                    busyMessage = null,
                    status = status,
                    images = images,
                )
            }
        }
    }

    fun initializeMassStorage() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Setting up USB storage…") }
            val result = controller.initializeMassStorage()
            result.fold(
                onSuccess = { newStatus ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = newStatus,
                            snackbarMessage = "USB storage is ready",
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            snackbarMessage = error.message ?: "Could not set up USB storage",
                        )
                    }
                },
            )
        }
    }

    fun hostImage(
        image: DiskImage,
        mode: HostMode,
        addAlongside: Boolean = false,
    ) {
        viewModelScope.launch {
            val actionLabel = if (addAlongside) "Adding ${image.name}…" else "Hosting ${image.name}…"
            _uiState.update { it.copy(isBusy = true, busyMessage = actionLabel) }
            val result = controller.hostImage(
                imagePath = image.kernelPath,
                mode = mode,
                keepAdb = _uiState.value.keepAdbDefault,
                addAlongside = addAlongside,
            )
            result.fold(
                onSuccess = { newStatus ->
                    syncServiceNotification(newStatus)
                    val msg = when {
                        !newStatus.isHosting -> "Done — check Settings → Troubleshooting for details"
                        newStatus.hostedLuns.size > 1 -> "Now hosting ${newStatus.hostedLuns.size} images"
                        else -> "Now hosting ${image.name}"
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = newStatus,
                            snackbarMessage = msg,
                        )
                    }
                },
                onFailure = { error ->
                    val refreshed = controller.queryStatus()
                    syncServiceNotification(refreshed)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = refreshed,
                            snackbarMessage = error.message ?: "Failed to host image",
                        )
                    }
                },
            )
        }
    }

    fun switchLunMode(lunIndex: Int, mode: HostMode) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Switching mode to ${mode.shortLabel}…") }
            val result = controller.switchLunMode(
                lunIndex = lunIndex,
                newMode = mode,
                keepAdb = _uiState.value.keepAdbDefault,
            )
            result.fold(
                onSuccess = { newStatus ->
                    syncServiceNotification(newStatus)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = newStatus,
                            snackbarMessage = "Switched to ${mode.label}",
                        )
                    }
                },
                onFailure = { error ->
                    val refreshed = controller.queryStatus()
                    syncServiceNotification(refreshed)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = refreshed,
                            snackbarMessage = error.message ?: "Failed to switch mode",
                        )
                    }
                },
            )
        }
    }

    fun ejectLun(lunIndex: Int) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Ejecting image…") }
            val result = controller.ejectLun(lunIndex = lunIndex, restoreAdb = true)
            result.fold(
                onSuccess = { newStatus ->
                    syncServiceNotification(newStatus)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = newStatus,
                            snackbarMessage = "Image ejected",
                        )
                    }
                },
                onFailure = { error ->
                    val refreshed = controller.queryStatus()
                    syncServiceNotification(refreshed)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = refreshed,
                            snackbarMessage = error.message ?: "Failed to eject image",
                        )
                    }
                },
            )
        }
    }

    fun ejectAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Ejecting images…") }
            val result = controller.ejectAll(restoreAdb = true)
            result.fold(
                onSuccess = { newStatus ->
                    syncServiceNotification(newStatus)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = newStatus,
                            snackbarMessage = "All images ejected",
                        )
                    }
                },
                onFailure = { error ->
                    val refreshed = controller.queryStatus()
                    syncServiceNotification(refreshed)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            status = refreshed,
                            snackbarMessage = error.message ?: "Failed to eject images",
                        )
                    }
                },
            )
        }
    }

    fun createBlankImage(
        directory: String,
        fileName: String,
        sizeMb: Long,
        filesystem: BlankImageFilesystem,
    ) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyMessage = "Creating ${sizeMb} MB image…",
                )
            }
            val result = controller.createBlankImage(
                directory = directory,
                rawFileName = fileName,
                sizeMb = sizeMb,
                filesystem = filesystem,
            )
            result.fold(
                onSuccess = { created ->
                    val updatedImages = controller.scanImages(
                        directories = _uiState.value.imageDirectories,
                        includeSubdirectories = _uiState.value.scanSubdirectories,
                    ).getOrDefault(_uiState.value.images)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            images = updatedImages,
                            snackbarMessage = "Created ${created.name}",
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            snackbarMessage = error.message ?: "Failed to create blank image",
                        )
                    }
                },
            )
        }
    }

    fun deleteImage(image: DiskImage) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Deleting ${image.name}…") }
            val result = controller.deleteImage(image.kernelPath)
            result.fold(
                onSuccess = {
                    val updatedImages = controller.scanImages(
                        directories = _uiState.value.imageDirectories,
                        includeSubdirectories = _uiState.value.scanSubdirectories,
                    ).getOrDefault(_uiState.value.images.filterNot { it.kernelPath == image.kernelPath })
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            images = updatedImages,
                            snackbarMessage = "Deleted ${image.name}",
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            snackbarMessage = error.message ?: "Failed to delete image",
                        )
                    }
                },
            )
        }
    }

    fun downloadDistroEdition(entry: DistroEntry, edition: DistroEdition, targetDirectory: String) {
        if (downloadJob?.isActive == true) {
            _uiState.update { it.copy(snackbarMessage = "A download is already in progress") }
            return
        }
        val title = if (entry.hasMultipleEditions) "${entry.name} (${edition.label})" else entry.name
        val ctx = getApplication<Application>()
        var lastNotifMs = 0L

        downloadJob = viewModelScope.launch {
            try {
                val result = downloader.downloadEdition(
                    displayTitle = title,
                    edition = edition,
                    targetDisplayDirectory = targetDirectory,
                    onProgress = { progress ->
                        _uiState.update { it.copy(activeDownload = progress) }
                        val now = System.currentTimeMillis()
                        if (now - lastNotifMs >= 500L || progress.bytesDownloaded == 0L || progress.statusText != "Downloading…") {
                            lastNotifMs = now
                            DownloadForegroundService.update(
                                context = ctx,
                                title = progress.title,
                                statusText = progress.statusText,
                                downloaded = progress.bytesDownloaded,
                                total = progress.totalBytes,
                            )
                        }
                    },
                )
                DownloadForegroundService.stop(ctx)
                result.fold(
                    onSuccess = { savedName ->
                        val updatedImages = controller.scanImages(
                            directories = _uiState.value.imageDirectories,
                            includeSubdirectories = _uiState.value.scanSubdirectories,
                        ).getOrDefault(_uiState.value.images)
                        _uiState.update {
                            it.copy(
                                activeDownload = null,
                                images = updatedImages,
                                snackbarMessage = "Downloaded $savedName",
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                activeDownload = null,
                                snackbarMessage = err.message ?: "Download failed",
                            )
                        }
                    },
                )
            } catch (_: CancellationException) {
                DownloadForegroundService.stop(ctx)
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "Download cancelled",
                    )
                }
            }
        }
    }

    fun downloadCustomUrl(url: String, targetDirectory: String) {
        if (downloadJob?.isActive == true) {
            _uiState.update { it.copy(snackbarMessage = "A download is already in progress") }
            return
        }
        val ctx = getApplication<Application>()
        var lastNotifMs = 0L

        downloadJob = viewModelScope.launch {
            try {
                val result = downloader.downloadCustomUrl(
                    rawUrl = url,
                    targetDisplayDirectory = targetDirectory,
                    onProgress = { progress ->
                        _uiState.update { it.copy(activeDownload = progress) }
                        val now = System.currentTimeMillis()
                        if (now - lastNotifMs >= 500L || progress.bytesDownloaded == 0L || progress.statusText != "Downloading…") {
                            lastNotifMs = now
                            DownloadForegroundService.update(
                                context = ctx,
                                title = progress.title,
                                statusText = progress.statusText,
                                downloaded = progress.bytesDownloaded,
                                total = progress.totalBytes,
                            )
                        }
                    },
                )
                DownloadForegroundService.stop(ctx)
                result.fold(
                    onSuccess = { savedName ->
                        val updatedImages = controller.scanImages(
                            directories = _uiState.value.imageDirectories,
                            includeSubdirectories = _uiState.value.scanSubdirectories,
                        ).getOrDefault(_uiState.value.images)
                        _uiState.update {
                            it.copy(
                                activeDownload = null,
                                images = updatedImages,
                                snackbarMessage = "Downloaded $savedName",
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                activeDownload = null,
                                snackbarMessage = err.message ?: "Download failed",
                            )
                        }
                    },
                )
            } catch (_: CancellationException) {
                DownloadForegroundService.stop(ctx)
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        snackbarMessage = "Download cancelled",
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        DownloadForegroundService.stop(getApplication())
    }

    fun installBootTestImage(targetDirectory: String? = null) {
        viewModelScope.launch {
            val destDir = targetDirectory
                ?: _uiState.value.imageDirectories.firstOrNull()
                ?: AppPreferences.DEFAULT_DIRECTORIES.first()
            _uiState.update { it.copy(isBusy = true, busyMessage = "Preparing boot test image…") }
            val result = bootTestInstaller.installTo(destDir)
            result.fold(
                onSuccess = { image ->
                    val updatedImages = controller.scanImages(
                        directories = _uiState.value.imageDirectories,
                        includeSubdirectories = _uiState.value.scanSubdirectories,
                    ).getOrDefault(_uiState.value.images)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            images = updatedImages,
                            snackbarMessage = "Boot test image ready (${image.name})",
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            snackbarMessage = error.message ?: "Could not extract boot test image",
                        )
                    }
                },
            )
        }
    }

    fun addDirectory(rawPath: String) {
        val cleaned = PathNormalizer.toDisplayPath(rawPath).trim()
        if (cleaned.isBlank()) return
        val updated = (_uiState.value.imageDirectories + cleaned).distinct()
        prefs.imageDirectories = updated
        _uiState.update { it.copy(imageDirectories = updated) }
        refresh()
    }

    fun removeDirectory(path: String) {
        val updated = _uiState.value.imageDirectories.filterNot { it == path }
        prefs.imageDirectories = updated.ifEmpty { AppPreferences.DEFAULT_DIRECTORIES }
        _uiState.update { it.copy(imageDirectories = prefs.imageDirectories) }
        refresh()
    }

    fun setKeepAdbDefault(enabled: Boolean) {
        prefs.keepAdbDefault = enabled
        _uiState.update { it.copy(keepAdbDefault = enabled) }
    }

    fun setScanSubdirectories(enabled: Boolean) {
        prefs.scanSubdirectories = enabled
        _uiState.update { it.copy(scanSubdirectories = enabled) }
        refresh()
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.dynamicColor = enabled
        _uiState.update { it.copy(dynamicColor = enabled) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.themeMode = mode
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setAmoledBlack(enabled: Boolean) {
        prefs.amoledBlack = enabled
        _uiState.update { it.copy(amoledBlack = enabled) }
    }

    fun completeOnboarding() {
        prefs.onboardingCompleted = true
        _uiState.update { it.copy(onboardingCompleted = true) }
        refresh()
    }

    fun reopenOnboarding() {
        _uiState.update { it.copy(onboardingCompleted = false) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun syncServiceNotification(status: GadgetStatus) {
        val ctx = getApplication<Application>()
        if (status.isHosting) {
            val luns = status.hostedLuns
            val title = if (luns.size == 1) {
                "Hosting ${luns.first().fileName}"
            } else {
                "Hosting ${luns.size} images"
            }
            val subtitle = if (luns.size == 1) {
                "${luns.first().mode.shortLabel} • Tap Eject when done"
            } else {
                luns.joinToString(", ") { it.fileName }
            }
            HostingForegroundService.start(ctx, title, subtitle)
        } else {
            HostingForegroundService.stop(ctx)
        }
    }
}
