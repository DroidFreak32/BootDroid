package win.droidfreak32.bootdroid.core.sdcard

data class SdCardDevice(
    val blockName: String,
    val blockPath: String,
    val sizeBytes: Long,
    val vendor: String,
    val model: String,
    val isReadOnly: Boolean,
    val majorNumber: Int,
    val minorNumber: Int = 0,
    val partitionDevNums: List<String> = emptyList(),
    val mountPoints: List<String> = emptyList(),
    val isMmcSlot: Boolean = blockName.startsWith("mmcblk"),
) {
    val sizeSectors: Long get() = sizeBytes / 512L

    val displayName: String
        get() {
            val genericTokens = setOf(
                "generic",
                "massstorageclass",
                "usb mass storage",
                "storage device",
                "usb",
            )
            val combined = listOf(vendor, model)
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.lowercase() !in genericTokens }
                .distinct()
                .joinToString(" ")
            return combined.ifBlank {
                if (isMmcSlot) "SD Card" else "USB SD Card"
            }
        }

    val isMounted: Boolean get() = mountPoints.isNotEmpty()
}

data class FlashOsImage(
    val id: String,
    val name: String,
    val description: String,
    val url: String,
    val fileName: String,
    val downloadSizeBytes: Long,
    val downloadSha256: String? = null,
    val extractSizeBytes: Long?,
    val extractSha256: String?,
    val releaseDate: String?,
    val category: String,
)

enum class FlashStage(val label: String) {
    DOWNLOADING("Downloading…"),
    UNMOUNTING("Unmounting SD card…"),
    FLASHING("Writing to SD card…"),
    SYNCING("Syncing data to card…"),
    VERIFYING("Verifying written image…"),
    DONE("Done"),
}

data class FlashProgress(
    val title: String,
    val targetName: String,
    val stage: FlashStage,
    val bytesProcessed: Long = 0L,
    val totalBytes: Long = -1L,
    val statusText: String = stage.label,
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (bytesProcessed.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
}

data class FlashResultBanner(
    val title: String,
    val targetName: String,
    val isSuccess: Boolean,
    val detail: String,
)
