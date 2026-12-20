package win.droidfreak32.bootdroid.core.usb

enum class HostMode(
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val cdrom: Int,
    val readOnly: Int,
) {
    CDROM(
        label = "CD-ROM",
        shortLabel = "CD-ROM",
        subtitle = "Bootable disc (read-only)",
        cdrom = 1,
        readOnly = 1,
    ),
    USB_WRITABLE(
        label = "Writable USB",
        shortLabel = "USB (RW)",
        subtitle = "Read & write flash drive",
        cdrom = 0,
        readOnly = 0,
    ),
    USB_READ_ONLY(
        label = "Read-Only USB",
        shortLabel = "USB (RO)",
        subtitle = "Write-protected flash drive",
        cdrom = 0,
        readOnly = 1,
    ),
}

enum class BlankImageFilesystem(
    val label: String,
    val subtitle: String,
) {
    FAT32("FAT32", "Works everywhere (recommended)"),
    EXFAT("exFAT", "For files larger than 4 GB"),
    EXT4("ext4", "For Linux systems"),
    RAW("Unformatted", "Empty raw disk image"),
}

data class DiskImage(
    val name: String,
    val displayPath: String,
    val kernelPath: String,
    val sizeBytes: Long,
    val lastModifiedEpochSec: Long,
    val isIso: Boolean,
) {
    val defaultMode: HostMode
        get() = if (isIso) HostMode.CDROM else HostMode.USB_WRITABLE

    val parentDisplayDir: String
        get() = displayPath.substringBeforeLast('/', "")
}

data class LinkedFunction(
    val linkName: String,
    val target: String,
) {
    val functionName: String
        get() = target.substringAfterLast('/')
}

data class HostedLun(
    val index: Int,
    val filePath: String,
    val cdrom: Boolean,
    val readOnly: Boolean,
    val removable: Boolean,
) {
    val kernelPath: String
        get() = PathNormalizer.toKernelPath(filePath)

    val fileName: String
        get() = filePath.substringAfterLast('/')

    val mode: HostMode
        get() = when {
            cdrom -> HostMode.CDROM
            readOnly -> HostMode.USB_READ_ONLY
            else -> HostMode.USB_WRITABLE
        }
}

data class LunMountSpec(
    val kernelPath: String,
    val mode: HostMode,
)

data class GadgetStatus(
    val rootAvailable: Boolean = false,
    val rootProvider: String = "Unknown",
    val kernelRelease: String = "",
    val kernelSupportsConfigFsMassStorage: Boolean? = null,
    val configFsRoot: String = "/config",
    val gadgetPath: String = "/config/usb_gadget/g1",
    val configPath: String = "/config/usb_gadget/g1/configs/b.1",
    val massStorageFuncName: String = "mass_storage.0",
    val gadgetExists: Boolean = false,
    val massStorageReady: Boolean = false,
    val activeUdc: String = "",
    val detectedController: String = "",
    val udcState: String = "",
    val vidPid: String = "",
    val linkedFunctions: List<LinkedFunction> = emptyList(),
    val isMassStorageLinked: Boolean = false,
    val isAdbLinked: Boolean = false,
    val hostedLuns: List<HostedLun> = emptyList(),
    val lastOperationLog: String = "",
) {
    val isHosting: Boolean
        get() = isMassStorageLinked && hostedLuns.isNotEmpty()

    val primaryHostedLun: HostedLun?
        get() = hostedLuns.firstOrNull()

    val activeFile: String
        get() = primaryHostedLun?.filePath.orEmpty()

    val activeFileName: String
        get() = primaryHostedLun?.fileName.orEmpty()

    val activeMode: HostMode?
        get() = if (isHosting) primaryHostedLun?.mode else null

    fun hostedLunFor(kernelPath: String): HostedLun? {
        if (!isMassStorageLinked) return null
        val normalized = PathNormalizer.toKernelPath(kernelPath)
        return hostedLuns.firstOrNull { it.kernelPath == normalized }
    }
}
