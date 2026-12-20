package win.droidfreak32.bootdroid.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import win.droidfreak32.bootdroid.core.usb.BlankImageFilesystem

private val SIZE_PRESETS_MB = listOf(64L, 256L, 1024L, 4096L)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateImageDialog(
    directories: List<String>,
    onDismiss: () -> Unit,
    onCreate: (directory: String, fileName: String, sizeMb: Long, filesystem: BlankImageFilesystem) -> Unit,
) {
    var fileName by remember { mutableStateOf("usb-drive.img") }
    var sizeText by remember { mutableStateOf("256") }
    var selectedFs by remember { mutableStateOf(BlankImageFilesystem.FAT32) }
    var selectedDir by remember {
        mutableStateOf(directories.firstOrNull() ?: "/storage/emulated/0/Download/BootDroid")
    }

    val parsedSizeMb = sizeText.trim().toLongOrNull()
    val sizeError = parsedSizeMb == null || parsedSizeMb < 2L || parsedSizeMb > 65_536L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Blank USB Image") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("File name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = sizeText,
                    onValueChange = { input ->
                        sizeText = input.filter { it.isDigit() }
                    },
                    label = { Text("Size (MB)") },
                    supportingText = {
                        if (sizeError) {
                            Text("Choose between 2 MB and 64 GB")
                        } else {
                            Text("Ready to use as a portable USB drive")
                        }
                    },
                    isError = sizeError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SIZE_PRESETS_MB.forEach { preset ->
                        val label = if (preset >= 1024L) "${preset / 1024L} GB" else "$preset MB"
                        FilterChip(
                            selected = parsedSizeMb == preset,
                            onClick = { sizeText = preset.toString() },
                            label = { Text(label) },
                        )
                    }
                }

                Text(
                    text = "Filesystem",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BlankImageFilesystem.entries.forEach { fs ->
                        FilterChip(
                            selected = selectedFs == fs,
                            onClick = { selectedFs = fs },
                            label = { Text(fs.label) },
                        )
                    }
                }

                Text(
                    text = selectedFs.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (directories.size > 1) {
                    Text(
                        text = "Destination folder",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        directories.forEach { dir ->
                            val shortDir = dir.removePrefix("/storage/emulated/0/")
                            FilterChip(
                                selected = selectedDir == dir,
                                onClick = { selectedDir = dir },
                                label = { Text(shortDir) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val size = parsedSizeMb ?: return@Button
                    onCreate(selectedDir, fileName, size, selectedFs)
                },
                enabled = !sizeError && fileName.isNotBlank(),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
