package win.droidfreak32.bootdroid.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DistroCatalogTest {

    @Test
    fun parseAlpineLatestYaml_extractsRequestedIsoFlavorAndSha256() {
        val sampleYaml = """
            ---
            -
              title: "Mini root filesystem"
              flavor: alpine-minirootfs
              file: alpine-minirootfs-3.25.0-x86_64.tar.gz
              size: 3715252
              sha256: 2ca566adec81d9e0002c2a50366c3a139236bfc9b5763165fd02809613bab568
            -
              title: "Virtual"
              flavor: alpine-virt
              iso: alpine-virt-3.25.0-x86_64.iso
              size: 71303168
              sha256: abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789
        """.trimIndent()

        val resolved = DistroCatalog.parseAlpineLatestYaml(
            yaml = sampleYaml,
            flavor = "alpine-virt",
            baseDownloadUrl = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86_64/",
        )
        assertNotNull(resolved)
        assertEquals("alpine-virt-3.25.0-x86_64.iso", resolved!!.fileName)
        assertEquals(71_303_168L, resolved.expectedSizeBytes)
        assertEquals(
            "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789",
            resolved.expectedSha256,
        )
        assertNull(
            DistroCatalog.parseAlpineLatestYaml(
                yaml = sampleYaml,
                flavor = "alpine-minirootfs",
                baseDownloadUrl = "https://example.org/",
            ),
        )
    }

    @Test
    fun parseDebianNetinstSha256Sums_selectsStandardAmd64Netinst() {
        val sampleSums = """
            3770c7a54890f7574a68a8b402e553806a81d6bccfb379554caad3a9a857931e  debian-13.8.0-amd64-netinst.iso
            b8b776f7bf1445b87c349556b2a98993a6cc69ecf8f14ec7ec8f6b775150c27c  debian-edu-13.8.0-amd64-netinst.iso
        """.trimIndent()

        val resolved = DistroCatalog.parseDebianNetinstSha256Sums(
            sumsText = sampleSums,
            baseDownloadUrl = "https://cdimage.debian.org/debian-cd/current/amd64/iso-cd/",
        )
        assertNotNull(resolved)
        assertEquals("debian-13.8.0-amd64-netinst.iso", resolved!!.fileName)
        assertEquals(
            "3770c7a54890f7574a68a8b402e553806a81d6bccfb379554caad3a9a857931e",
            resolved.expectedSha256,
        )
    }

    @Test
    fun parseUbuntuLatestLtsAndSha256Sums_picksHighestPointRelease() {
        val meta = """
            Dist: noble
            Version: 24.04.5 LTS
            Supported: 1

            Dist: resolute
            Version: 26.04.1 LTS
            Supported: 1
        """.trimIndent()
        assertEquals("resolute", DistroCatalog.parseUbuntuLatestLtsCodename(meta))

        val sums = """
            95ce9cf68f13015b9a88bd1ef86fcf7eda77c99979fda48c69e28aa0a84f88ac *kubuntu-26.04-desktop-amd64.iso
            831e4d4bb85098339ba43d3502cd6619b27e76daf37246a084cd68a6413090b8 *kubuntu-26.04.1-desktop-amd64.iso
        """.trimIndent()
        val resolved = DistroCatalog.parseUbuntuSha256Sums(
            sumsText = sums,
            flavor = "kubuntu",
            edition = "desktop",
            baseDownloadUrl = "https://cdimage.ubuntu.com/kubuntu/releases/resolute/release/",
        )
        assertNotNull(resolved)
        assertEquals("kubuntu-26.04.1-desktop-amd64.iso", resolved!!.fileName)
        assertEquals(
            "831e4d4bb85098339ba43d3502cd6619b27e76daf37246a084cd68a6413090b8",
            resolved.expectedSha256,
        )
    }

    @Test
    fun parseFedoraReleasesJson_skipsBetaAndPicksHighestStableSpin() {
        val sampleJson = """
            [
              {
                "version": "46 Beta",
                "arch": "x86_64",
                "link": "https://download.fedoraproject.org/pub/fedora/linux/releases/test/46_Beta/Spins/x86_64/iso/Fedora-Xfce-Live-46_Beta.iso",
                "variant": "Spins",
                "subvariant": "Xfce",
                "sha256": "1111111111111111111111111111111111111111111111111111111111111111",
                "size": "3000000000"
              },
              {
                "version": "44",
                "arch": "x86_64",
                "link": "https://download.fedoraproject.org/pub/fedora/linux/releases/44/Spins/x86_64/iso/Fedora-Xfce-Live-44-1.2.x86_64.iso",
                "variant": "Spins",
                "subvariant": "Xfce",
                "sha256": "2222222222222222222222222222222222222222222222222222222222222222",
                "size": "2928986112"
              },
              {
                "version": "45",
                "arch": "x86_64",
                "link": "https://download.fedoraproject.org/pub/fedora/linux/releases/45/Spins/x86_64/iso/Fedora-Xfce-Live-45-1.4.x86_64.iso",
                "variant": "Spins",
                "subvariant": "Xfce",
                "sha256": "3333333333333333333333333333333333333333333333333333333333333333",
                "size": "3002775552"
              }
            ]
        """.trimIndent()

        val resolved = DistroCatalog.parseFedoraReleasesJson(sampleJson, "Spins", "Xfce")
        assertNotNull(resolved)
        assertEquals("Fedora-Xfce-Live-45-1.4.x86_64.iso", resolved!!.fileName)
        assertEquals(3_002_775_552L, resolved.expectedSizeBytes)
        assertEquals(
            "3333333333333333333333333333333333333333333333333333333333333333",
            resolved.expectedSha256,
        )
    }

    @Test
    fun parseLinuxMintIndexAndSha256Sums_selectsHighestVersionAndEdition() {
        val html = """
            <a href="21.3/">21.3/</a>
            <a href="22/">22/</a>
            <a href="22.3/">22.3/</a>
        """.trimIndent()
        assertEquals("22.3", DistroCatalog.parseLinuxMintLatestVersion(html))

        val sums = """
            a081ab202cfda17f6924128dbd2de8b63518ac0531bcfe3f1a1b88097c459bd4 *linuxmint-22.3-cinnamon-64bit.iso
            45a835b5dddaf40e84d776549e0b19b3fbd49673b6cc6434ebddbfcd217df776 *linuxmint-22.3-xfce-64bit.iso
        """.trimIndent()
        val resolved = DistroCatalog.parseLinuxMintSha256Sums(
            sumsText = sums,
            edition = "xfce",
            baseDownloadUrl = "https://mirrors.edge.kernel.org/linuxmint/stable/22.3/",
        )
        assertNotNull(resolved)
        assertEquals("linuxmint-22.3-xfce-64bit.iso", resolved!!.fileName)
        assertEquals(
            "45a835b5dddaf40e84d776549e0b19b3fbd49673b6cc6434ebddbfcd217df776",
            resolved.expectedSha256,
        )
    }

    @Test
    fun parseGPartedRescuezillaAndSystemRescue() {
        val gpartedChecksums = """
            ### SHA1SUMS:
            aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  gparted-live-1.8.1-6-amd64.iso
            ### SHA256SUMS:
            d789c38779f0d6f7026c12f44c2c52a04f66e28a1aea7d51f3045ad1bbf28411  gparted-live-1.8.1-6-amd64.iso
            cf910dff760d2bbd6d51160529952fa9f3fd80126bab6cd1842f2677508ae1ca  gparted-live-1.8.1-6-amd64.zip
        """.trimIndent()
        val gparted = DistroCatalog.parseGPartedChecksums(
            checksumsText = gpartedChecksums,
            downloadBaseUrl = "https://downloads.sourceforge.net/gparted/",
        )
        assertNotNull(gparted)
        assertEquals("gparted-live-1.8.1-6-amd64.iso", gparted!!.fileName)
        assertEquals(
            "d789c38779f0d6f7026c12f44c2c52a04f66e28a1aea7d51f3045ad1bbf28411",
            gparted.expectedSha256,
        )

        val rescuezillaJson = """
            {
              "tag_name": "2.6.2",
              "assets": [
                {"browser_download_url": "https://github.com/rescuezilla/rescuezilla/releases/download/2.6.2/rescuezilla-2.6.2-64bit.noble.iso"},
                {"browser_download_url": "https://github.com/rescuezilla/rescuezilla/releases/download/2.6.2/rescuezilla-2.6.2-64bit.resolute.iso"},
                {"browser_download_url": "https://github.com/rescuezilla/rescuezilla/releases/download/2.6.2/SHA256SUM"}
              ]
            }
        """.trimIndent()
        val rz = DistroCatalog.parseRescuezillaGitHubJson(rescuezillaJson)
        assertNotNull(rz)
        assertEquals("rescuezilla-2.6.2-64bit.resolute.iso", rz!!.fileName)
        assertEquals(
            "https://github.com/rescuezilla/rescuezilla/releases/download/2.6.2/SHA256SUM",
            rz.sha256SumUrl,
        )

        val sysRescueHtml = """
            <a href="https://fastly-cdn.system-rescue.org/releases/13.03/systemrescue-13.03-amd64.iso">Download</a>
        """.trimIndent()
        val sr = DistroCatalog.parseSystemRescueDownloadPage(sysRescueHtml)
        assertNotNull(sr)
        assertEquals("systemrescue-13.03-amd64.iso", sr!!.fileName)
    }

    @Test
    fun parseSha256ForFile_matchesArchLatestEntry() {
        val sample = """
            f8afaefe7db7f33017f6b510526f565867b4482977c68e8b2d3b6471f274f468  archlinux-2026.12.01-x86_64.iso
            f8afaefe7db7f33017f6b510526f565867b4482977c68e8b2d3b6471f274f468  archlinux-x86_64.iso
        """.trimIndent()

        assertEquals(
            "f8afaefe7db7f33017f6b510526f565867b4482977c68e8b2d3b6471f274f468",
            DistroCatalog.parseSha256ForFile(sample, "archlinux-x86_64.iso"),
        )
        assertNull(DistroCatalog.parseSha256ForFile(sample, "missing.iso"))
    }
}
