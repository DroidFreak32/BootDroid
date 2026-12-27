package win.droidfreak32.bootdroid.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import win.droidfreak32.bootdroid.core.sdcard.FlashOsImage
import win.droidfreak32.bootdroid.core.sdcard.FlashProgress
import win.droidfreak32.bootdroid.core.sdcard.FlashResultBanner
import win.droidfreak32.bootdroid.core.sdcard.SdCardDevice
import win.droidfreak32.bootdroid.core.sdcard.SdCardFlasher
import win.droidfreak32.bootdroid.core.usb.DiskImage
import win.droidfreak32.bootdroid.core.usb.HostMode
import win.droidfreak32.bootdroid.core.usb.PathNormalizer
import win.droidfreak32.bootdroid.ui.BootDroidUiState

@Composable
fun FlashSdScreen(
    uiState: BootDroidUiState,
    innerPadding: PaddingValues,
    onRefreshSdCards: () -> Unit,
    onLoadRpiCatalog: () -> Unit,
    onSelectSdCard: (SdCardDevice) -> Unit,
    onFlashRpiOs: (FlashOsImage, SdCardDevice, Boolean) -> Unit,
    onFlashLocalImage: (DiskImage, SdCardDevice) -> Unit,
    onCancelFlash: () -> Unit,
    onDismissResult: () -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    var pendingRpiOsId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingLocalPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTargetBlockName by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedCard = remember(uiState.selectedSdCardName, uiState.sdCards) {
        uiState.sdCards.firstOrNull { it.blockName == uiState.selectedSdCardName }
            ?: uiState.sdCards.firstOrNull()
    }

    LaunchedEffect(uiState.status.rootAvailable) {
        if (uiState.status.rootAvailable) {
            if (uiState.activeFlash == null) {
                onRefreshSdCards()
            }
            if (uiState.rpiOsImages.isEmpty() && !uiState.isLoadingRpiCatalog) {
                onLoadRpiCatalog()
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(innerPadding),
        contentPadding = PaddingValues(
            start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
            end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
            top = innerPadding.calculateTopPadding() + 8.dp,
            bottom = innerPadding.calculateBottomPadding() + 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.activeFlash != null) {
            item(key = "flash_progress") {
                FlashProgressCard(
                    progress = uiState.activeFlash,
                    onCancel = onCancelFlash,
                )
            }
        } else if (uiState.lastFlashResult != null) {
            item(key = "flash_result") {
                FlashResultCard(
                    result = uiState.lastFlashResult,
                    onDismiss = onDismissResult,
                )
            }
        }

        if (!uiState.status.rootAvailable) {
            item(key = "root_needed") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = "Root access is required to detect and flash SD cards.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
            return@LazyColumn
        }

        // Target SD Card section
        item(key = "sd_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Target SD Card",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onRefreshSdCards,
                    enabled = uiState.activeFlash == null && !uiState.isScanningSdCards,
                ) {
                    if (uiState.isScanningSdCards) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Scan")
                }
            }
        }

        if (uiState.sdCards.isEmpty()) {
            item(key = "no_sd") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SdCard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = "No SD card detected",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Plug in a USB SD card reader with a card inserted, then tap Scan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(uiState.sdCards, key = { it.blockPath }) { card ->
                SdCardItemCard(
                    card = card,
                    selected = selectedCard?.blockName == card.blockName,
                    enabled = uiState.activeFlash == null,
                    onClick = { onSelectSdCard(card) },
                )
            }
        }

        // Raspberry Pi OS catalog
        item(key = "rpi_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Raspberry Pi OS",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (uiState.rpiCatalogError != null) {
                    TextButton(onClick = onLoadRpiCatalog) {
                        Text("Retry")
                    }
                }
            }
        }

        when {
            uiState.isLoadingRpiCatalog -> {
                item(key = "rpi_loading") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Loading official Raspberry Pi OS images…",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            uiState.rpiCatalogError != null && uiState.rpiOsImages.isEmpty() -> {
                item(key = "rpi_error") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Couldn't load Raspberry Pi OS list",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = uiState.rpiCatalogError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onLoadRpiCatalog) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            else -> {
                items(uiState.rpiOsImages, key = { it.id }) { osImage ->
                    FlashOsItemCard(
                        image = osImage,
                        enabled = uiState.activeFlash == null && selectedCard != null && !selectedCard.isReadOnly,
                        onClick = {
                            val target = selectedCard ?: return@FlashOsItemCard
                            pendingTargetBlockName = target.blockName
                            pendingRpiOsId = osImage.id
                        },
                    )
                }
            }
        }

        // Local images section
        if (uiState.images.isNotEmpty()) {
            item(key = "local_header") {
                Text(
                    text = "Flash a Local Image",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            items(uiState.images, key = { "local_${it.kernelPath}" }) { image ->
                LocalFlashItemCard(
                    image = image,
                    enabled = uiState.activeFlash == null && selectedCard != null && !selectedCard.isReadOnly,
                    onClick = {
                        val target = selectedCard ?: return@LocalFlashItemCard
                        pendingTargetBlockName = target.blockName
                        pendingLocalPath = image.kernelPath
                    },
                )
            }
        }
    }

    val snapshottedCard = remember(pendingTargetBlockName, uiState.sdCards) {
        pendingTargetBlockName?.let { name -> uiState.sdCards.firstOrNull { it.blockName == name } }
    }

    val rpiToFlash = remember(pendingRpiOsId, uiState.rpiOsImages) {
        pendingRpiOsId?.let { id -> uiState.rpiOsImages.firstOrNull { it.id == id } }
    }
    if (rpiToFlash != null && snapshottedCard != null) {
        val tooLarge = rpiToFlash.extractSizeBytes != null && rpiToFlash.extractSizeBytes > snapshottedCard.sizeBytes
        ConfirmFlashDialog(
            title = "Flash ${rpiToFlash.name}?",
            targetCard = snapshottedCard,
            sourceDetails = buildString {
                if (rpiToFlash.downloadSizeBytes > 0L) {
                    append("Download: ${PathNormalizer.formatFileSize(rpiToFlash.downloadSizeBytes)}")
                }
                if (rpiToFlash.extractSizeBytes != null && rpiToFlash.extractSizeBytes > 0L) {
                    if (isNotEmpty()) append(" • ")
                    append("Extracted: ${PathNormalizer.formatFileSize(rpiToFlash.extractSizeBytes)}")
                }
            },
            blockingWarning = if (tooLarge) {
                "This image (${PathNormalizer.formatFileSize(rpiToFlash.extractSizeBytes)}) is larger than the selected SD card (${PathNormalizer.formatFileSize(snapshottedCard.sizeBytes)})."
            } else {
                null
            },
            advisoryWarning = null,
            canVerify = rpiToFlash.extractSha256 != null && rpiToFlash.extractSizeBytes != null,
            onDismiss = {
                pendingRpiOsId = null
                pendingTargetBlockName = null
            },
            onConfirm = { verify ->
                pendingRpiOsId = null
                pendingTargetBlockName = null
                onFlashRpiOs(rpiToFlash, snapshottedCard, verify)
            },
        )
    }

    val localToFlash = remember(pendingLocalPath, uiState.images) {
        pendingLocalPath?.let { path -> uiState.images.firstOrNull { it.kernelPath == path } }
    }
    if (localToFlash != null && snapshottedCard != null) {
        val isRaw = SdCardFlasher.detectCompressionFormat(localToFlash.name) == SdCardFlasher.Companion.CompressionFormat.RAW
        val tooLarge = isRaw && localToFlash.sizeBytes > snapshottedCard.sizeBytes
        val hostedLun = uiState.status.hostedLunFor(localToFlash.kernelPath)
        val hostedRwWarning = if (hostedLun != null && hostedLun.mode == HostMode.USB_WRITABLE) {
            "This image is currently hosted in writable USB mode. Eject it first to avoid flashing inconsistent data."
        } else {
            null
        }
        ConfirmFlashDialog(
            title = "Flash ${localToFlash.name}?",
            targetCard = snapshottedCard,
            sourceDetails = "Local file: ${PathNormalizer.formatFileSize(localToFlash.sizeBytes)}",
            blockingWarning = if (tooLarge) {
                "This image (${PathNormalizer.formatFileSize(localToFlash.sizeBytes)}) is larger than the selected SD card (${PathNormalizer.formatFileSize(snapshottedCard.sizeBytes)})."
            } else {
                null
            },
            advisoryWarning = hostedRwWarning,
            canVerify = false,
            onDismiss = {
                pendingLocalPath = null
                pendingTargetBlockName = null
            },
            onConfirm = {
                pendingLocalPath = null
                pendingTargetBlockName = null
                onFlashLocalImage(localToFlash, snapshottedCard)
            },
        )
    }
}

@Composable
private fun FlashResultCard(
    result: FlashResultBanner,
    onDismiss: () -> Unit,
) {
    val containerColor = if (result.isSuccess) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (result.isSuccess) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (result.isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = contentColor,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (result.isSuccess) "Flashed ${result.title}" else "Failed to flash ${result.title}",
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = result.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.9f),
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = contentColor,
                )
            }
        }
    }
}

@Composable
private fun FlashProgressCard(
    progress: FlashProgress,
    onCancel: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = progress.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val clamped = if (progress.totalBytes > 0L) {
                        progress.bytesProcessed.coerceAtMost(progress.totalBytes)
                    } else {
                        progress.bytesProcessed
                    }
                    val detail = when {
                        progress.totalBytes > 0L -> {
                            val pct = ((progress.fraction ?: 0f) * 100).toInt()
                            "${progress.statusText} • ${PathNormalizer.formatFileSize(clamped)} / ${PathNormalizer.formatFileSize(progress.totalBytes)} ($pct%)"
                        }
                        progress.bytesProcessed > 0L ->
                            "${progress.statusText} • ${PathNormalizer.formatFileSize(progress.bytesProcessed)}"
                        else -> progress.statusText
                    }
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    )
                }
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel flashing",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            val fraction = progress.fraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SdCardItemCard(
    card: SdCardDevice,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                onClick = onClick,
                role = Role.RadioButton,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SdStorage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(9.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = card.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(PathNormalizer.formatFileSize(card.sizeBytes))
                        append(" • ")
                        append(card.blockPath)
                        if (card.isReadOnly) {
                            append(" • Write-protected")
                        } else if (card.isMounted) {
                            append(" • Mounted (will unmount)")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FlashOsItemCard(
    image: FlashOsImage,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = image.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (image.extractSha256 != null) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = "Checksum available",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                if (image.description.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = image.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (image.releaseDate != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Released ${image.releaseDate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    )
                }
            }
            if (image.downloadSizeBytes > 0L) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = PathNormalizer.formatFileSize(image.downloadSizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalFlashItemCard(
    image: DiskImage,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (image.isIso) Icons.Rounded.Album else Icons.Rounded.Usb,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = image.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = PathNormalizer.formatFileSize(image.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ConfirmFlashDialog(
    title: String,
    targetCard: SdCardDevice,
    sourceDetails: String,
    blockingWarning: String?,
    advisoryWarning: String?,
    canVerify: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    var verify by rememberSaveable(title, targetCard.blockName) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "All existing data on ${targetCard.displayName} (${PathNormalizer.formatFileSize(targetCard.sizeBytes)}, ${targetCard.blockPath}) will be permanently erased.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (sourceDetails.isNotBlank()) {
                    Text(
                        text = sourceDetails,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (blockingWarning != null) {
                    Text(
                        text = blockingWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (advisoryWarning != null) {
                    Text(
                        text = advisoryWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (canVerify && blockingWarning == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { verify = !verify },
                    ) {
                        Checkbox(
                            checked = verify,
                            onCheckedChange = { verify = it },
                        )
                        Text(
                            text = "Verify written image (slower)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(verify) },
                enabled = blockingWarning == null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Erase & Flash")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
