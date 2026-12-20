package win.droidfreak32.bootdroid.core.usb

import org.junit.Assert.assertEquals
import org.junit.Test

class PathNormalizerTest {

    @Test
    fun toKernelPath_translatesSdcardAndEmulatedPaths() {
        assertEquals(
            "/data/media/0/Download/ISOs/alpine.iso",
            PathNormalizer.toKernelPath("/sdcard/Download/ISOs/alpine.iso"),
        )
        assertEquals(
            "/data/media/0/Download/ISOs/alpine.iso",
            PathNormalizer.toKernelPath("/storage/emulated/0/Download/ISOs/alpine.iso"),
        )
        assertEquals(
            "/data/media/10/ISOs/test.img",
            PathNormalizer.toKernelPath("/storage/emulated/10/ISOs/test.img"),
        )
        assertEquals(
            "/data/media/0",
            PathNormalizer.toKernelPath("/sdcard/"),
        )
        assertEquals(
            "/data/local/tmp/test.img",
            PathNormalizer.toKernelPath("/data/local/tmp/test.img"),
        )
    }

    @Test
    fun toDisplayPath_translatesDataMediaBackToEmulated() {
        assertEquals(
            "/storage/emulated/0/Download/ISOs/alpine.iso",
            PathNormalizer.toDisplayPath("/data/media/0/Download/ISOs/alpine.iso"),
        )
        assertEquals(
            "/storage/emulated/0",
            PathNormalizer.toDisplayPath("/data/media/0"),
        )
    }

    @Test
    fun shellQuote_escapesSingleQuotesAndSpaces() {
        assertEquals("'hello world'", PathNormalizer.shellQuote("hello world"))
        assertEquals("'it'\\''s a.iso'", PathNormalizer.shellQuote("it's a.iso"))
    }

    @Test
    fun sanitizeImageFileName_addsImgExtensionWhenMissing() {
        assertEquals("usb-drive.img", PathNormalizer.sanitizeImageFileName("usb-drive"))
        assertEquals("arch.iso", PathNormalizer.sanitizeImageFileName("arch.iso"))
        assertEquals("my_file.img", PathNormalizer.sanitizeImageFileName("my/file"))
        assertEquals("blank-drive.img", PathNormalizer.sanitizeImageFileName("   "))
    }

    @Test
    fun formatFileSize_formatsHumanReadableUnits() {
        assertEquals("512 B", PathNormalizer.formatFileSize(512))
        assertEquals("1.0 KB", PathNormalizer.formatFileSize(1024))
        assertEquals("68.0 MB", PathNormalizer.formatFileSize(71_303_168))
        assertEquals("2.00 GB", PathNormalizer.formatFileSize(2L * 1024 * 1024 * 1024))
    }
}
