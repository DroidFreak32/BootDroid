package win.droidfreak32.bootdroid.ui.screens

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BuildCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Eject
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import win.droidfreak32.bootdroid.BuildConfig
import win.droidfreak32.bootdroid.data.AppThemeMode
import win.droidfreak32.bootdroid.ui.BootDroidUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: BootDroidUiState,
    innerPadding: PaddingValues,
    onAddDirectory: (String) -> Unit,
    onRemoveDirectory: (String) -> Unit,
    onKeepAdbDefaultChange: (Boolean) -> Unit,
    onScanSubdirsChange: (Boolean) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onAmoledBlackChange: (Boolean) -> Unit,
    onInstallBootTest: () -> Unit,
    onResetUsb: () -> Unit,
    onOpenSetupGuide: () -> Unit,
) {
    var showAddPathDialog by remember { mutableStateOf(false) }
    var showAdvancedDetails by remember { mutableStateOf(false) }
    val layoutDirection = LocalLayoutDirection.current
    val status = uiState.status

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            resolveTreeUriToPath(uri)?.let(onAddDirectory)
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
            bottom = innerPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "appearance") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Appearance",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }

                    HorizontalDivider()

                    SettingToggleRow(
                        title = "AMOLED black",
                        subtitle = "Pure black background in dark mode for OLED screens.",
                        checked = uiState.amoledBlack,
                        onCheckedChange = onAmoledBlackChange,
                    )

                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Dynamic colors",
                        subtitle = "Match colors to your wallpaper.",
                        checked = uiState.dynamicColor,
                        onCheckedChange = onDynamicColorChange,
                    )
                }
            }
        }

        item(key = "image_dirs") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Image Folders",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    uiState.imageDirectories.forEach { dir ->
                        val friendlyDir = dir.removePrefix("/storage/emulated/0/").ifBlank { "Internal Storage" }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = friendlyDir,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (uiState.imageDirectories.size > 1) {
                                IconButton(onClick = { onRemoveDirectory(dir) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove folder",
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { folderPickerLauncher.launch(null) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Folder")
                        }
                        OutlinedButton(
                            onClick = { showAddPathDialog = true },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Enter Path")
                        }
                    }

                    HorizontalDivider()

                    SettingToggleRow(
                        title = "Search subfolders",
                        subtitle = "Include images inside nested folders.",
                        checked = uiState.scanSubdirectories,
                        onCheckedChange = onScanSubdirsChange,
                    )
                }
            }
        }

        item(key = "tools_help") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Tools & Help",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Use the built-in boot test image to verify your phone and cable can boot a PC in Legacy BIOS or UEFI mode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onInstallBootTest,
                            enabled = status.rootAvailable && !uiState.isBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.BuildCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Boot Test ISO")
                        }
                        OutlinedButton(
                            onClick = onOpenSetupGuide,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Setup Guide")
                        }
                    }
                }
            }
        }

        item(key = "troubleshooting") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Troubleshooting",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    SimpleStatusRow(
                        label = "Root access",
                        value = if (status.rootAvailable) "Ready (${status.rootProvider})" else "Not granted",
                    )
                    SimpleStatusRow(
                        label = "USB hosting",
                        value = when {
                            !status.rootAvailable -> "Needs root access"
                            status.isHosting && status.hostedLuns.size > 1 -> "Hosting ${status.hostedLuns.size} drives"
                            status.isHosting -> "Hosting ${status.activeFileName}"
                            status.massStorageReady -> "Ready"
                            status.gadgetExists -> "Ready to initialize"
                            else -> "Not supported by kernel"
                        },
                    )
                    SimpleStatusRow(
                        label = "PC connection",
                        value = when (status.udcState) {
                            "configured" -> "Connected to PC"
                            "suspended" -> "PC suspended"
                            "not attached" -> "Not connected to PC"
                            "" -> "Unknown"
                            else -> status.udcState
                        },
                    )

                    OutlinedButton(
                        onClick = onResetUsb,
                        enabled = status.rootAvailable && !uiState.isBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Eject, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reset USB Connection")
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvancedDetails = !showAdvancedDetails }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Advanced & Technical Details",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Icon(
                            imageVector = if (showAdvancedDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (showAdvancedDetails) "Collapse" else "Expand",
                        )
                    }

                    AnimatedVisibility(visible = showAdvancedDetails) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            SettingToggleRow(
                                title = "Keep ADB active while hosting",
                                subtitle = "Off by default for best PC BIOS/UEFI boot compatibility. Enable only if debugging over USB.",
                                checked = uiState.keepAdbDefault,
                                onCheckedChange = onKeepAdbDefaultChange,
                            )

                            HorizontalDivider()

                            Text(
                                text = buildString {
                                    appendLine("Kernel: ${status.kernelRelease.ifBlank { "—" }}")
                                    appendLine("ConfigFS: ${status.gadgetPath}")
                                    appendLine("UDC: ${status.activeUdc.ifBlank { status.detectedController.ifBlank { "—" } }} (${status.udcState.ifBlank { "—" }})")
                                    appendLine("VID:PID: ${status.vidPid.ifBlank { "—" }}")
                                    appendLine(
                                        "Functions: ${
                                            status.linkedFunctions.joinToString(", ") { it.functionName }.ifBlank { "none" }
                                        }",
                                    )
                                    if (status.hostedLuns.isNotEmpty()) {
                                        status.hostedLuns.forEach { lun ->
                                            appendLine("LUN ${lun.index}: ${lun.fileName} (${lun.mode.shortLabel})")
                                        }
                                    }
                                    if (status.lastOperationLog.isNotBlank()) {
                                        appendLine()
                                        append(status.lastOperationLog)
                                    }
                                }.trim(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "about") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "BootDroid v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Boot PCs from ISO and USB disk images stored on your rooted phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showAddPathDialog) {
        var inputPath by remember { mutableStateOf("/storage/emulated/0/Download/") }
        AlertDialog(
            onDismissRequest = { showAddPathDialog = false },
            title = { Text("Add Folder") },
            text = {
                OutlinedTextField(
                    value = inputPath,
                    onValueChange = { inputPath = it },
                    label = { Text("Folder path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddDirectory(inputPath)
                        showAddPathDialog = false
                    },
                    enabled = inputPath.isNotBlank(),
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddPathDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SimpleStatusRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                onValueChange = onCheckedChange,
                role = Role.Switch,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun resolveTreeUriToPath(uri: Uri): String? {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
    val parts = docId.split(':')
    if (parts.size < 2) return null
    val volume = parts[0]
    val relative = parts[1].trimStart('/')
    return if (volume.equals("primary", ignoreCase = true)) {
        if (relative.isBlank()) "/storage/emulated/0" else "/storage/emulated/0/$relative"
    } else {
        if (relative.isBlank()) "/storage/$volume" else "/storage/$volume/$relative"
    }
}
