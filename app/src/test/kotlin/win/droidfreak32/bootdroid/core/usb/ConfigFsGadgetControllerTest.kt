package win.droidfreak32.bootdroid.core.usb

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import win.droidfreak32.bootdroid.core.root.CommandResult
import win.droidfreak32.bootdroid.core.root.RootShell

private class FakeRootShell(
    private val hasRoot: Boolean = true,
    private val handler: (String) -> CommandResult = { CommandResult(0, "", "") },
) : RootShell {
    val executedScripts = mutableListOf<String>()

    override suspend fun hasRootAccess(): Boolean = hasRoot

    override suspend fun execute(script: String, timeoutMs: Long): CommandResult {
        executedScripts += script
        return handler(script)
    }
}

class ConfigFsGadgetControllerTest {

    @Test
    fun parseStatusOutput_parsesMultiLunAndDynamicConfigFsPaths() {
        val controller = ConfigFsGadgetController(FakeRootShell())
        val sampleOutput = """
            KERNEL=6.1.176-android14-11-g6e49cbacfc05
            PROVIDER=KernelSU
            KCFG_MSC=yes
            CFG_ROOT=/sys/kernel/config
            GADGET_PATH=/sys/kernel/config/usb_gadget/g1
            CFG_PATH=/sys/kernel/config/usb_gadget/g1/configs/b.1
            FUNC_NAME=mass_storage.0
            GADGET=1
            MSC_READY=1
            UDC=11110000.dwc3
            CTRL=11110000.dwc3
            UDC_STATE=configured
            VIDPID=0x18d1:0x2d12
            LINK=function_msc|/sys/kernel/config/usb_gadget/g1/functions/mass_storage.0
            LUN=0|1|1|1|/data/media/0/Download/BootDroid/alpine-virt-3.25.0-x86_64.iso
            LUN=1|0|0|1|/data/media/0/Download/BootDroid/drivers.img
            LOG_BEGIN
            [08:10:00] start action=mount udc=11110000.dwc3
            [08:10:01] done UDC=11110000.dwc3
            LOG_END
        """.trimIndent()

        val status = controller.parseStatusOutput(sampleOutput)
        assertTrue(status.rootAvailable)
        assertEquals("KernelSU", status.rootProvider)
        assertEquals("/sys/kernel/config", status.configFsRoot)
        assertEquals("configured", status.udcState)
        assertTrue(status.isMassStorageLinked)
        assertFalse(status.isAdbLinked)
        assertTrue(status.isHosting)
        assertEquals(2, status.hostedLuns.size)
        assertEquals(HostMode.CDROM, status.hostedLuns[0].mode)
        assertEquals("alpine-virt-3.25.0-x86_64.iso", status.hostedLuns[0].fileName)
        assertEquals(HostMode.USB_WRITABLE, status.hostedLuns[1].mode)
        assertEquals("drivers.img", status.hostedLuns[1].fileName)
        assertNotNull(status.hostedLunFor("/storage/emulated/0/Download/BootDroid/drivers.img"))
    }

    @Test
    fun parseScanOutput_handlesSpacesAndSortsByModifiedTime() {
        val controller = ConfigFsGadgetController(FakeRootShell())
        val raw = """
            71303168|1700000100|/data/media/0/Download/BootDroid/alpine-virt-3.25.0-x86_64.iso
            268435456|1700000500|/data/media/0/Download/my boot disk.img
        """.trimIndent()

        val images = controller.parseScanOutput(raw)
        assertEquals(2, images.size)
        assertEquals("my boot disk.img", images[0].name)
        assertFalse(images[0].isIso)
        assertEquals(HostMode.USB_WRITABLE, images[0].defaultMode)
        assertEquals("/storage/emulated/0/Download/my boot disk.img", images[0].displayPath)

        assertEquals("alpine-virt-3.25.0-x86_64.iso", images[1].name)
        assertTrue(images[1].isIso)
        assertEquals(HostMode.CDROM, images[1].defaultMode)
    }

    @Test
    fun buildDetachedRebindScript_usesSetsidHeredocMultiLunAndNeverUsesLnSf() {
        val controller = ConfigFsGadgetController(FakeRootShell())
        val script = controller.buildDetachedRebindScript(
            token = "mount_123",
            udc = "11110000.dwc3",
            luns = listOf(
                LunMountSpec("/data/media/0/Download/BootDroid/alpine.iso", HostMode.CDROM),
                LunMountSpec("/data/media/0/Download/BootDroid/usb.img", HostMode.USB_WRITABLE),
            ),
            keepAdb = false,
        )

        assertTrue(script.contains("/system/bin/setsid /system/bin/sh \"${ConfigFsGadgetController.REBIND_SCRIPT_FILE}\""))
        assertTrue(script.contains("trap \"\" HUP PIPE INT TERM"))
        assertTrue(script.contains("1|1|/data/media/0/Download/BootDroid/alpine.iso"))
        assertTrue(script.contains("0|0|/data/media/0/Download/BootDroid/usb.img"))
        val executableLines = script.lineSequence().filterNot { it.trimStart().startsWith("#") }.joinToString("\n")
        assertFalse("ln -sf fails with EPERM on Linux ConfigFS", executableLines.contains("ln -sf"))
        assertTrue("Rebind heredoc terminator must start at column 0", script.lines().any { it == "BOOTDROID_REBIND_EOF" })
        assertTrue("LUN spec heredoc terminator must start at column 0", script.lines().any { it == "BOOTDROID_LUNS_EOF" })
    }

    @Test
    fun deleteImage_refusesCurrentlyHostedImage() = runTest {
        val statusStdout = """
            PROVIDER=KernelSU
            GADGET=1
            MSC_READY=1
            UDC=11110000.dwc3
            CTRL=11110000.dwc3
            LINK=function_msc|/config/usb_gadget/g1/functions/mass_storage.0
            LUN=0|1|1|1|/data/media/0/Download/BootDroid/alpine.iso
        """.trimIndent()
        val shell = FakeRootShell(hasRoot = true) { CommandResult(0, statusStdout, "") }
        val controller = ConfigFsGadgetController(shell)

        val result = controller.deleteImage("/storage/emulated/0/Download/BootDroid/alpine.iso")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Eject") == true)
    }

    @Test
    fun queryStatus_returnsUnavailableWhenRootDenied() = runTest {
        val controller = ConfigFsGadgetController(FakeRootShell(hasRoot = false))
        val status = controller.queryStatus()
        assertFalse(status.rootAvailable)
        assertFalse(status.isHosting)
    }
}
