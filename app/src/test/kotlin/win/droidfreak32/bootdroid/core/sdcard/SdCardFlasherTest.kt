package win.droidfreak32.bootdroid.core.sdcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdCardFlasherTest {

    @Test
    fun parseScanOutput_onlyIncludesRemovableNonEmptyUnheldUsbOrSdDevices() {
        val sample = """
            ===MOUNTS===
            /dev/block/vold/public:8,81 /mnt/media_rw/003E-54D5 vfat rw,nosuid,nodev 0 0
            /dev/block/vold/public:8,82 /mnt/media_rw/a38276ce-39f6-4b53-94d0-edc95a375d2d ext4 rw,nosuid,nodev 0 0
            /dev/block/sda1 /data ext4 rw 0 0
            /dev/block/mmcblk2p1 /system ext4 ro 0 0
            ===DEVS===
            sda	0	249036800	0	SAMSUNG	KLUDG4UHDC	0	8:0	/sys/devices/platform/13200000.ufs/host0/target0:0:0/0:0:0:0/block/sda	8:1,8:2	0
            sde	1	0	0	Generic	MassStorageClass	0	8:64	/sys/devices/platform/11210000.usb/xhci/usb2/2-1/block/sde		0
            sdf	1	62333952	0	Generic	MassStorageClass	0	8:80	/sys/devices/platform/11210000.usb/xhci/usb2/2-1/block/sdf	8:81,8:82	0
            mmcblk0	1	61071360	0		EMMC	MMC	179:0	/sys/devices/platform/mmc0/block/mmcblk0		0
            mmcblk1	1	62333952	0		SD32G	SD	179:32	/sys/devices/platform/mmc1/block/mmcblk1		0
            mmcblk2	1	62333952	0		ROOTSD	SD	179:64	/sys/devices/platform/mmc2/block/mmcblk2	179:65	0
            mmcblk3	1	62333952	0		ADOPTED	SD	179:96	/sys/devices/platform/mmc3/block/mmcblk3	179:97	1
        """.trimIndent()

        val cards = SdCardFlasher.parseScanOutput(sample)
        assertEquals(2, cards.size)

        val usbCard = cards[0]
        assertEquals("sdf", usbCard.blockName)
        assertEquals("/dev/block/sdf", usbCard.blockPath)
        assertEquals("USB SD Card", usbCard.displayName)
        assertEquals(62333952L * 512L, usbCard.sizeBytes)
        assertEquals(2, usbCard.mountPoints.size)
        assertTrue(usbCard.isMounted)
        assertEquals(
            listOf("/mnt/media_rw/003E-54D5", "/mnt/media_rw/a38276ce-39f6-4b53-94d0-edc95a375d2d"),
            usbCard.mountPoints,
        )

        val mmcCard = cards[1]
        assertEquals("mmcblk1", mmcCard.blockName)
        assertEquals("SD32G", mmcCard.displayName)
        assertFalse(mmcCard.isMounted)
    }

    @Test
    fun isSafeRemovableSdTarget_rejectsInternalStorageHoldersAndCriticalMounts() {
        assertFalse(
            SdCardFlasher.isSafeRemovableSdTarget(
                blockName = "sda",
                removable = false,
                sizeSectors = 100000,
                deviceType = "0",
                devPath = "/sys/devices/platform/13200000.ufs/block/sda",
            ),
        )
        assertFalse(
            SdCardFlasher.isSafeRemovableSdTarget(
                blockName = "sda",
                removable = true,
                sizeSectors = 100000,
                deviceType = "0",
                devPath = "/sys/devices/platform/13200000.ufs/block/sda",
            ),
        )
        assertFalse(
            SdCardFlasher.isSafeRemovableSdTarget(
                blockName = "sde",
                removable = true,
                sizeSectors = 0,
                deviceType = "0",
                devPath = "/sys/devices/platform/11210000.usb/xhci/usb2/2-1/block/sde",
            ),
        )
        // Adopted storage (hasHolders = true) must be rejected
        assertFalse(
            SdCardFlasher.isSafeRemovableSdTarget(
                blockName = "mmcblk1",
                removable = true,
                sizeSectors = 62333952,
                deviceType = "SD",
                devPath = "/sys/devices/platform/mmc1/block/mmcblk1",
                hasHolders = true,
            ),
        )
        // Device holding critical OS mounts must be rejected
        assertFalse(
            SdCardFlasher.isSafeRemovableSdTarget(
                blockName = "sdf",
                removable = true,
                sizeSectors = 62333952,
                deviceType = "0",
                devPath = "/sys/devices/platform/11210000.usb/xhci/usb2/2-1/block/sdf",
                mountPoints = listOf("/mnt/expand/1234-5678"),
            ),
        )
        assertTrue(
            SdCardFlasher.isSafeRemovableSdTarget(
                blockName = "sdf",
                removable = true,
                sizeSectors = 62333952,
                deviceType = "0",
                devPath = "/sys/devices/platform/11210000.usb/11210000.dwc3/xhci-hcd-exynos.8.auto/usb2/2-1/2-1.4/2-1.4:1.0/host1/target1:0:0/1:0:0:1/block/sdf",
            ),
        )
    }

    @Test
    fun findMountPointsForDevice_avoidsCrossMatchingAndUnescapesSpaces() {
        val mounts = listOf(
            "/dev/block/mmcblk10 /mnt/other ext4 rw 0 0",
            "/dev/block/mmcblk10p1 /mnt/other_part vfat rw 0 0",
            "/dev/block/mmcblk1 /mnt/media_rw/MY\\040CARD vfat rw 0 0",
            "/dev/block/mmcblk1p1 /mnt/media_rw/boot vfat rw 0 0",
            "/dev/block/vold/public:8,80 /mnt/media_rw/wrong vfat rw 0 0",
            "/dev/block/vold/public:8,8 /mnt/media_rw/exact vfat rw 0 0",
        )

        val mmc1Mounts = SdCardFlasher.findMountPointsForDevice(
            blockName = "mmcblk1",
            majorNumber = 179,
            minorNumber = 32,
            partitionDevNums = listOf("179:33"),
            mountLines = mounts,
        )
        assertEquals(listOf("/mnt/media_rw/MY CARD", "/mnt/media_rw/boot"), mmc1Mounts)

        val exactVoldMounts = SdCardFlasher.findMountPointsForDevice(
            blockName = "sdg",
            majorNumber = 8,
            minorNumber = 8,
            partitionDevNums = emptyList(),
            mountLines = mounts,
        )
        assertEquals(listOf("/mnt/media_rw/exact"), exactVoldMounts)
    }

    @Test
    fun buildUnmountShellScript_usesPurePosixCaseWithoutAwkOrJavaRegexEscape() {
        val card = SdCardDevice(
            blockName = "mmcblk1",
            blockPath = "/dev/block/mmcblk1",
            sizeBytes = 62333952L * 512L,
            vendor = "",
            model = "SD32G",
            isReadOnly = false,
            majorNumber = 179,
            minorNumber = 32,
            partitionDevNums = listOf("179:33", "179:34"),
        )
        val script = SdCardFlasher.buildUnmountShellScript(card)
        assertFalse(script.contains("\\Q"))
        assertFalse(script.contains("\\E"))
        assertFalse(script.contains("awk"))
        assertFalse(script.contains("umount -l"))
        assertTrue(script.contains("/dev/block/mmcblk1|/dev/block/mmcblk1p[0-9]*"))
        assertTrue(script.contains("/dev/block/vold/public:179,33"))
        assertTrue(script.contains("sm unmount 'public:179,33'"))
    }

    @Test
    fun detectCompressionFormat_identifiesCommonFormatsAndStripsQuery() {
        assertEquals(
            SdCardFlasher.Companion.CompressionFormat.XZ,
            SdCardFlasher.detectCompressionFormat("2026-12-24-raspios-trixie-arm64.img.xz?dl=1"),
        )
        assertEquals(
            SdCardFlasher.Companion.CompressionFormat.GZIP,
            SdCardFlasher.detectCompressionFormat("ALPINE.IMG.GZ"),
        )
        assertEquals(
            SdCardFlasher.Companion.CompressionFormat.BZIP2,
            SdCardFlasher.detectCompressionFormat("image.img.bz2"),
        )
        assertEquals(
            SdCardFlasher.Companion.CompressionFormat.ZIP,
            SdCardFlasher.detectCompressionFormat("image.zip"),
        )
        assertEquals(
            SdCardFlasher.Companion.CompressionFormat.RAW,
            SdCardFlasher.detectCompressionFormat("disk.img"),
        )
    }

    @Test
    fun parseZipImageEntries_ignoresMacOsMetadataAndNonImages() {
        val unzipOutput = """
            Archive:  raspios.zip
              Length      Date    Time    Name
            ---------  ---------- -----   ----
                 1234  2026-12-24 10:00   README.txt
                 4096  2026-12-24 10:00   __MACOSX/._raspios.img
            3120562176  2026-12-24 10:00   2026-12-24 raspios.img
            ---------                     -------
            3120567506                     3 files
        """.trimIndent()
        val entries = SdCardFlasher.parseZipImageEntries(unzipOutput)
        assertEquals(listOf("2026-12-24 raspios.img"), entries)
    }

    @Test
    fun buildFlashAndVerifyScripts_includeSafetyGuardsAndPortableExitChecks() {
        val flashScript = SdCardFlasher.buildFlashShellScript(
            decompressorCommand = "/data/adb/ksu/bin/busybox xzcat",
            format = SdCardFlasher.Companion.CompressionFormat.XZ,
            quotedSource = "'/data/user/0/cache/os.img.xz.part'",
            quotedZipEntry = null,
            blockName = "sdf",
            expectedSectors = 62333952L,
        )
        assertTrue(flashScript.contains("[ ! -b \"\$BLOCK_PATH\" ]"))
        assertTrue(flashScript.contains("*/usb[0-9]*/*"))
        assertTrue(flashScript.contains("holders/*"))
        assertTrue(flashScript.contains("62333952"))
        assertTrue(flashScript.contains("/data/adb/ksu/bin/busybox xzcat < '/data/user/0/cache/os.img.xz.part'"))
        assertTrue(flashScript.contains("ibs=4194304 obs=4194304"))
        assertTrue(flashScript.contains("DECOMP_RC"))
        assertTrue(flashScript.contains("ROOTPID:"))
        assertTrue(flashScript.contains("STAT:"))

        // Verify >4 GB byte count splits into 4 MiB dd blocks + exact remainder without head -c or awk
        val verifyScript = SdCardFlasher.buildVerifyShellScript(
            blockName = "sdf",
            byteCount = 5_821_693_952L + 512L,
            sha256Command = "/data/adb/ksu/bin/busybox sha256sum",
        )
        assertFalse(verifyScript.contains("head -c"))
        assertFalse(verifyScript.contains("awk"))
        assertTrue(verifyScript.contains("dd bs=4194304 count=1388"))
        assertTrue(verifyScript.contains("dd bs=1 count=512"))
        assertTrue(verifyScript.contains("READ_RC"))
        assertTrue(verifyScript.contains("HASH:"))
    }
}
