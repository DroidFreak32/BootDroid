package win.droidfreak32.bootdroid.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BuildCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import win.droidfreak32.bootdroid.core.download.DistroCatalog
import win.droidfreak32.bootdroid.core.download.DistroCategory
import win.droidfreak32.bootdroid.core.download.DistroEdition
import win.droidfreak32.bootdroid.core.download.DistroEntry

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadDistroSheet(
    directories: List<String>,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onInstallBootTest: (String) -> Unit,
    onDownloadEdition: (DistroEntry, DistroEdition, String) -> Unit,
    onDownloadCustomUrl: (String, String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedDir by remember(directories) {
        mutableStateOf(directories.firstOrNull() ?: "/storage/emulated/0/Download/BootDroid")
    }
    var customUrl by remember { mutableStateOf("") }
    var pickingEntry by remember { mutableStateOf<DistroEntry?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Get Bootable Images",
                style = MaterialTheme.typography.titleLarge,
            )

            if (directories.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    directories.forEach { dir ->
                        val shortDir = dir.removePrefix("/storage/emulated/0/")
                        FilterChip(
                            selected = selectedDir == dir,
                            onClick = { selectedDir = dir },
                            label = { Text("Save to $shortDir") },
                        )
                    }
                }
            }

            // Built-in offline boot test image (Legacy BIOS + UEFI)
            Card(
                onClick = {
                    onDismiss()
                    onInstallBootTest(selectedDir)
                },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Boot Test Image (Built-in)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Verify Legacy BIOS & UEFI booting on any PC. Works offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = "5.8 MB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.BuildCircle,
                        contentDescription = "Add Boot Test Image",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            DistroCategory.entries.forEach { category ->
                val categoryEntries = DistroCatalog.entries.filter { it.category == category }
                if (categoryEntries.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                    Text(
                        text = category.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    categoryEntries.forEach { entry ->
                        DistroEntryCard(
                            entry = entry,
                            enabled = !isDownloading,
                            onClick = {
                                if (entry.hasMultipleEditions) {
                                    pickingEntry = entry
                                } else {
                                    onDismiss()
                                    onDownloadEdition(entry, entry.editions.first(), selectedDir)
                                }
                            },
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = "Or download from a direct link",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            OutlinedTextField(
                value = customUrl,
                onValueChange = { customUrl = it },
                label = { Text("Direct ISO or IMG URL") },
                placeholder = { Text("https://example.org/image.iso") },
                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    val url = customUrl.trim()
                    if (url.isNotBlank()) {
                        onDismiss()
                        onDownloadCustomUrl(url, selectedDir)
                    }
                },
                enabled = !isDownloading && customUrl.trim().startsWith("http"),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Download URL")
            }
        }
    }

    val entryForPicker = pickingEntry
    if (entryForPicker != null) {
        EditionPickerDialog(
            entry = entryForPicker,
            onDismiss = { pickingEntry = null },
            onSelectEdition = { edition ->
                pickingEntry = null
                onDismiss()
                onDownloadEdition(entryForPicker, edition, selectedDir)
            },
        )
    }
}

@Composable
private fun DistroEntryCard(
    entry: DistroEntry,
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
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (entry.verifiesChecksum) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = "Checksum verified",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = entry.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = if (entry.hasMultipleEditions) {
                        "${entry.editions.size} editions"
                    } else {
                        entry.editions.first().approxSize
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            Icon(
                imageVector = if (entry.hasMultipleEditions) {
                    Icons.Rounded.ChevronRight
                } else {
                    Icons.Rounded.CloudDownload
                },
                contentDescription = if (entry.hasMultipleEditions) {
                    "Choose ${entry.name} edition"
                } else {
                    "Download ${entry.name}"
                },
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun EditionPickerDialog(
    entry: DistroEntry,
    onDismiss: () -> Unit,
    onSelectEdition: (DistroEdition) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose ${entry.name} Edition") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                entry.editions.forEach { edition ->
                    Card(
                        onClick = { onSelectEdition(edition) },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = edition.label,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = edition.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = edition.approxSize,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
