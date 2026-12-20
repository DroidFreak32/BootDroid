package win.droidfreak32.bootdroid.core.download

enum class DistroCategory(val label: String) {
    RESCUE("Rescue & Utilities"),
    DESKTOP("Popular Desktops"),
    LIGHTWEIGHT("Lightweight & Advanced"),
}

sealed class DistroSource {
    data class Direct(
        val url: String,
        val fileName: String,
        val sha256SumsUrl: String? = null,
        val sha256EntryName: String? = null,
    ) : DistroSource()

    data class AlpineFlavor(
        val flavor: String,
        val metadataUrl: String = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86_64/latest-releases.yaml",
        val baseDownloadUrl: String = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/x86_64/",
    ) : DistroSource()

    data class DebianCurrentNetinst(
        val sumsUrl: String = "https://cdimage.debian.org/debian-cd/current/amd64/iso-cd/SHA256SUMS",
        val baseDownloadUrl: String = "https://cdimage.debian.org/debian-cd/current/amd64/iso-cd/",
    ) : DistroSource()

    data class UbuntuLts(
        val flavor: String, // "ubuntu", "kubuntu", "xubuntu", "lubuntu"
        val edition: String, // "desktop", "live-server"
        val metaReleaseUrl: String = "https://changelogs.ubuntu.com/meta-release-lts",
    ) : DistroSource()

    data class FedoraLatest(
        val variant: String, // "Workstation", "KDE", "Spins", "Server"
        val subvariant: String, // "Workstation", "KDE", "Xfce", "Cinnamon", "COSMIC", "Server"
        val releasesJsonUrl: String = "https://fedoraproject.org/releases.json",
    ) : DistroSource()

    data class LinuxMintLatest(
        val edition: String, // "cinnamon", "xfce", "mate"
        val stableIndexUrl: String = "https://mirrors.edge.kernel.org/linuxmint/stable/",
    ) : DistroSource()

    data class GPartedLive(
        val checksumsUrl: String = "https://gparted.org/gparted-live/stable/CHECKSUMS.TXT",
        val downloadBaseUrl: String = "https://downloads.sourceforge.net/gparted/",
    ) : DistroSource()

    data class RescuezillaLatest(
        val apiUrl: String = "https://api.github.com/repos/rescuezilla/rescuezilla/releases/latest",
    ) : DistroSource()

    data class SystemRescueLatest(
        val downloadPageUrl: String = "https://www.system-rescue.org/Download/",
    ) : DistroSource()
}

data class DistroEdition(
    val id: String,
    val label: String,
    val subtitle: String,
    val approxSize: String,
    val verifiesChecksum: Boolean,
    val source: DistroSource,
)

data class DistroEntry(
    val id: String,
    val name: String,
    val tagline: String,
    val category: DistroCategory,
    val editions: List<DistroEdition>,
) {
    val hasMultipleEditions: Boolean get() = editions.size > 1
    val verifiesChecksum: Boolean get() = editions.any { it.verifiesChecksum }
}

data class ResolvedDownload(
    val url: String,
    val fileName: String,
    val expectedSha256: String? = null,
    val expectedSizeBytes: Long? = null,
)

object DistroCatalog {

    val entries: List<DistroEntry> = listOf(
        // Rescue & Utilities
        DistroEntry(
            id = "gparted",
            name = "GParted Live",
            tagline = "Graphical partition manager & disk repair tool",
            category = DistroCategory.RESCUE,
            editions = listOf(
                DistroEdition(
                    id = "gparted_amd64",
                    label = "64-bit (amd64)",
                    subtitle = "Standard 64-bit PC partition editor",
                    approxSize = "~600 MB",
                    verifiesChecksum = true,
                    source = DistroSource.GPartedLive(),
                ),
            ),
        ),
        DistroEntry(
            id = "rescuezilla",
            name = "Rescuezilla",
            tagline = "Easy GUI disk backup, cloning & recovery",
            category = DistroCategory.RESCUE,
            editions = listOf(
                DistroEdition(
                    id = "rescuezilla_64",
                    label = "64-bit",
                    subtitle = "Clonezilla-compatible graphical disk imaging",
                    approxSize = "~1.3 GB",
                    verifiesChecksum = true,
                    source = DistroSource.RescuezillaLatest(),
                ),
            ),
        ),
        DistroEntry(
            id = "systemrescue",
            name = "SystemRescue",
            tagline = "Full Linux recovery & troubleshooting toolkit",
            category = DistroCategory.RESCUE,
            editions = listOf(
                DistroEdition(
                    id = "systemrescue_amd64",
                    label = "64-bit (amd64)",
                    subtitle = "Boot repair, filesystems, networking & rescue tools",
                    approxSize = "~1.1 GB",
                    verifiesChecksum = true,
                    source = DistroSource.SystemRescueLatest(),
                ),
            ),
        ),
        DistroEntry(
            id = "netboot_xyz",
            name = "netboot.xyz",
            tagline = "Tiny network boot menu for dozens of OSes",
            category = DistroCategory.RESCUE,
            editions = listOf(
                DistroEdition(
                    id = "netboot_xyz_iso",
                    label = "Standard",
                    subtitle = "Network bootloader (requires Ethernet/Wi-Fi on PC)",
                    approxSize = "~3 MB",
                    verifiesChecksum = false,
                    source = DistroSource.Direct(
                        url = "https://boot.netboot.xyz/ipxe/netboot.xyz.iso",
                        fileName = "netboot.xyz.iso",
                    ),
                ),
            ),
        ),

        // Popular Desktops (with official spins / editions)
        DistroEntry(
            id = "ubuntu",
            name = "Ubuntu (LTS)",
            tagline = "Latest Long-Term Support — GNOME, KDE, Xfce, LXQt & Server",
            category = DistroCategory.DESKTOP,
            editions = listOf(
                DistroEdition(
                    id = "ubuntu_gnome",
                    label = "GNOME (Desktop)",
                    subtitle = "Standard Ubuntu Desktop LTS",
                    approxSize = "~5.8 GB",
                    verifiesChecksum = true,
                    source = DistroSource.UbuntuLts(flavor = "ubuntu", edition = "desktop"),
                ),
                DistroEdition(
                    id = "kubuntu",
                    label = "KDE Plasma (Kubuntu)",
                    subtitle = "Official Ubuntu flavor with KDE Plasma",
                    approxSize = "~4.2 GB",
                    verifiesChecksum = true,
                    source = DistroSource.UbuntuLts(flavor = "kubuntu", edition = "desktop"),
                ),
                DistroEdition(
                    id = "xubuntu",
                    label = "Xfce (Xubuntu)",
                    subtitle = "Fast, lightweight Ubuntu with Xfce",
                    approxSize = "~3.8 GB",
                    verifiesChecksum = true,
                    source = DistroSource.UbuntuLts(flavor = "xubuntu", edition = "desktop"),
                ),
                DistroEdition(
                    id = "lubuntu",
                    label = "LXQt (Lubuntu)",
                    subtitle = "Ultra-light Ubuntu for older hardware",
                    approxSize = "~3.2 GB",
                    verifiesChecksum = true,
                    source = DistroSource.UbuntuLts(flavor = "lubuntu", edition = "desktop"),
                ),
                DistroEdition(
                    id = "ubuntu_server",
                    label = "Server",
                    subtitle = "Minimal Ubuntu LTS Server installer",
                    approxSize = "~2.6 GB",
                    verifiesChecksum = true,
                    source = DistroSource.UbuntuLts(flavor = "ubuntu", edition = "live-server"),
                ),
            ),
        ),
        DistroEntry(
            id = "fedora",
            name = "Fedora",
            tagline = "Latest stable — GNOME, KDE, Xfce, Cinnamon, COSMIC & Server",
            category = DistroCategory.DESKTOP,
            editions = listOf(
                DistroEdition(
                    id = "fedora_workstation",
                    label = "GNOME (Workstation)",
                    subtitle = "Flagship Fedora desktop with GNOME",
                    approxSize = "~2.7 GB",
                    verifiesChecksum = true,
                    source = DistroSource.FedoraLatest(variant = "Workstation", subvariant = "Workstation"),
                ),
                DistroEdition(
                    id = "fedora_kde",
                    label = "KDE Plasma",
                    subtitle = "Official Fedora KDE Plasma Desktop",
                    approxSize = "~3.3 GB",
                    verifiesChecksum = true,
                    source = DistroSource.FedoraLatest(variant = "KDE", subvariant = "KDE"),
                ),
                DistroEdition(
                    id = "fedora_xfce",
                    label = "Xfce Spin",
                    subtitle = "Lightweight Fedora desktop with Xfce",
                    approxSize = "~2.8 GB",
                    verifiesChecksum = true,
                    source = DistroSource.FedoraLatest(variant = "Spins", subvariant = "Xfce"),
                ),
                DistroEdition(
                    id = "fedora_cinnamon",
                    label = "Cinnamon Spin",
                    subtitle = "Traditional desktop layout with Cinnamon",
                    approxSize = "~3.1 GB",
                    verifiesChecksum = true,
                    source = DistroSource.FedoraLatest(variant = "Spins", subvariant = "Cinnamon"),
                ),
                DistroEdition(
                    id = "fedora_cosmic",
                    label = "COSMIC Spin",
                    subtitle = "Modern Rust-based COSMIC desktop",
                    approxSize = "~3.0 GB",
                    verifiesChecksum = true,
                    source = DistroSource.FedoraLatest(variant = "Spins", subvariant = "COSMIC"),
                ),
                DistroEdition(
                    id = "fedora_server",
                    label = "Server",
                    subtitle = "Fedora Server 64-bit installer",
                    approxSize = "~3.8 GB",
                    verifiesChecksum = true,
                    source = DistroSource.FedoraLatest(variant = "Server", subvariant = "Server"),
                ),
            ),
        ),
        DistroEntry(
            id = "linux_mint",
            name = "Linux Mint",
            tagline = "Latest stable — Cinnamon, Xfce & MATE",
            category = DistroCategory.DESKTOP,
            editions = listOf(
                DistroEdition(
                    id = "mint_cinnamon",
                    label = "Cinnamon",
                    subtitle = "Flagship modern desktop (recommended)",
                    approxSize = "~2.9 GB",
                    verifiesChecksum = true,
                    source = DistroSource.LinuxMintLatest(edition = "cinnamon"),
                ),
                DistroEdition(
                    id = "mint_xfce",
                    label = "Xfce",
                    subtitle = "Lightweight & snappy for any PC",
                    approxSize = "~2.8 GB",
                    verifiesChecksum = true,
                    source = DistroSource.LinuxMintLatest(edition = "xfce"),
                ),
                DistroEdition(
                    id = "mint_mate",
                    label = "MATE",
                    subtitle = "Classic desktop environment",
                    approxSize = "~2.9 GB",
                    verifiesChecksum = true,
                    source = DistroSource.LinuxMintLatest(edition = "mate"),
                ),
            ),
        ),

        // Lightweight & Advanced
        DistroEntry(
            id = "alpine",
            name = "Alpine Linux",
            tagline = "Ultra-lightweight Linux — Virtual & Standard",
            category = DistroCategory.LIGHTWEIGHT,
            editions = listOf(
                DistroEdition(
                    id = "alpine_virt",
                    label = "Virtual",
                    subtitle = "Tiny minimal live & rescue ISO",
                    approxSize = "~68 MB",
                    verifiesChecksum = true,
                    source = DistroSource.AlpineFlavor(flavor = "alpine-virt"),
                ),
                DistroEdition(
                    id = "alpine_standard",
                    label = "Standard",
                    subtitle = "Includes common bare-metal hardware drivers",
                    approxSize = "~230 MB",
                    verifiesChecksum = true,
                    source = DistroSource.AlpineFlavor(flavor = "alpine-standard"),
                ),
            ),
        ),
        DistroEntry(
            id = "debian_netinst",
            name = "Debian Netinst",
            tagline = "Official stable Debian 64-bit network installer",
            category = DistroCategory.LIGHTWEIGHT,
            editions = listOf(
                DistroEdition(
                    id = "debian_amd64",
                    label = "64-bit (amd64)",
                    subtitle = "Compact network installer",
                    approxSize = "~750 MB",
                    verifiesChecksum = true,
                    source = DistroSource.DebianCurrentNetinst(),
                ),
            ),
        ),
        DistroEntry(
            id = "arch_linux",
            name = "Arch Linux",
            tagline = "Latest rolling Arch Linux 64-bit live ISO",
            category = DistroCategory.LIGHTWEIGHT,
            editions = listOf(
                DistroEdition(
                    id = "arch_x86_64",
                    label = "64-bit (x86_64)",
                    subtitle = "Rolling live & rescue environment",
                    approxSize = "~1.3 GB",
                    verifiesChecksum = true,
                    source = DistroSource.Direct(
                        url = "https://geo.mirror.pkgbuild.com/iso/latest/archlinux-x86_64.iso",
                        fileName = "archlinux-x86_64.iso",
                        sha256SumsUrl = "https://geo.mirror.pkgbuild.com/iso/latest/sha256sums.txt",
                        sha256EntryName = "archlinux-x86_64.iso",
                    ),
                ),
            ),
        ),
        DistroEntry(
            id = "nixos_minimal",
            name = "NixOS Minimal",
            tagline = "Minimal 64-bit NixOS live installer",
            category = DistroCategory.LIGHTWEIGHT,
            editions = listOf(
                DistroEdition(
                    id = "nixos_x86_64",
                    label = "64-bit (x86_64)",
                    subtitle = "Minimal console installer",
                    approxSize = "~1.2 GB",
                    verifiesChecksum = false,
                    source = DistroSource.Direct(
                        url = "https://channels.nixos.org/nixos-unstable/latest-nixos-minimal-x86_64-linux.iso",
                        fileName = "nixos-minimal-x86_64.iso",
                    ),
                ),
            ),
        ),
    )

    internal fun parseAlpineLatestYaml(
        yaml: String,
        flavor: String,
        baseDownloadUrl: String,
    ): ResolvedDownload? {
        val entries = yaml.split(Regex("(?m)^-\\s*$"))
        for (block in entries) {
            val fields = mutableMapOf<String, String>()
            for (line in block.lineSequence()) {
                val trimmed = line.trim()
                val colon = trimmed.indexOf(':')
                if (colon > 0) {
                    val key = trimmed.substring(0, colon).trim()
                    val value = trimmed.substring(colon + 1).trim().trim('"')
                    if (key.isNotEmpty() && value.isNotEmpty() && value != "|") {
                        fields[key] = value
                    }
                }
            }
            if (fields["flavor"] == flavor) {
                val file = fields["iso"] ?: fields["file"] ?: continue
                if (!file.endsWith(".iso", ignoreCase = true)) continue
                return ResolvedDownload(
                    url = baseDownloadUrl.trimEnd('/') + "/" + file,
                    fileName = file,
                    expectedSha256 = fields["sha256"]?.lowercase(),
                    expectedSizeBytes = fields["size"]?.toLongOrNull(),
                )
            }
        }
        return null
    }

    internal fun parseDebianNetinstSha256Sums(
        sumsText: String,
        baseDownloadUrl: String,
    ): ResolvedDownload? {
        val pattern = Regex("^([0-9a-fA-F]{64})\\s+\\*?(debian-[0-9.]+-amd64-netinst\\.iso)$")
        for (line in sumsText.lineSequence()) {
            val match = pattern.matchEntire(line.trim()) ?: continue
            val hash = match.groupValues[1].lowercase()
            val file = match.groupValues[2]
            return ResolvedDownload(
                url = baseDownloadUrl.trimEnd('/') + "/" + file,
                fileName = file,
                expectedSha256 = hash,
            )
        }
        return null
    }

    internal fun parseSha256ForFile(sumsText: String, fileName: String): String? {
        val pattern = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")
        for (line in sumsText.lineSequence()) {
            val match = pattern.matchEntire(line.trim()) ?: continue
            if (match.groupValues[2].trim() == fileName) {
                return match.groupValues[1].lowercase()
            }
        }
        return null
    }

    internal fun parseUbuntuLatestLtsCodename(metaReleaseLts: String): String? {
        var latestSupportedDist: String? = null
        var currentDist: String? = null
        var currentSupported = false
        for (rawLine in metaReleaseLts.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                if (currentDist != null && currentSupported) {
                    latestSupportedDist = currentDist
                }
                currentDist = null
                currentSupported = false
                continue
            }
            when {
                line.startsWith("Dist:") -> currentDist = line.removePrefix("Dist:").trim()
                line.startsWith("Supported:") -> currentSupported = line.removePrefix("Supported:").trim() == "1"
            }
        }
        if (currentDist != null && currentSupported) {
            latestSupportedDist = currentDist
        }
        return latestSupportedDist
    }

    internal fun parseUbuntuSha256Sums(
        sumsText: String,
        flavor: String,
        edition: String,
        baseDownloadUrl: String,
    ): ResolvedDownload? {
        val escapedFlavor = Regex.escape(flavor)
        val escapedEdition = Regex.escape(edition)
        val pattern = Regex(
            "^([0-9a-fA-F]{64})\\s+\\*?(${escapedFlavor}-([0-9]+(?:\\.[0-9]+)*)-${escapedEdition}-amd64\\.iso)$",
        )
        var bestVer: List<Int>? = null
        var best: ResolvedDownload? = null
        for (line in sumsText.lineSequence()) {
            val match = pattern.matchEntire(line.trim()) ?: continue
            val hash = match.groupValues[1].lowercase()
            val file = match.groupValues[2]
            val ver = parseNumericVersion(match.groupValues[3])
            if (bestVer == null || compareVersions(ver, bestVer) > 0) {
                bestVer = ver
                best = ResolvedDownload(
                    url = baseDownloadUrl.trimEnd('/') + "/" + file,
                    fileName = file,
                    expectedSha256 = hash,
                )
            }
        }
        return best
    }

    internal fun parseFedoraReleasesJson(
        jsonText: String,
        variant: String,
        subvariant: String,
    ): ResolvedDownload? {
        val objectRegex = Regex("\\{[^{}]*\\}")
        val fieldRegex = Regex("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"")

        var bestVersion = -1
        var best: ResolvedDownload? = null

        for (objMatch in objectRegex.findAll(jsonText)) {
            val fields = mutableMapOf<String, String>()
            for (fieldMatch in fieldRegex.findAll(objMatch.value)) {
                fields[fieldMatch.groupValues[1]] = fieldMatch.groupValues[2].replace("\\/", "/")
            }
            if (fields["arch"] != "x86_64") continue
            if (fields["variant"] != variant) continue
            if (fields["subvariant"] != subvariant) continue
            val versionStr = fields["version"] ?: continue
            val versionInt = versionStr.toIntOrNull() ?: continue // Automatically skips "45 Beta", "Rawhide", etc.
            val link = fields["link"] ?: continue
            if (!link.endsWith(".iso", ignoreCase = true)) continue

            if (versionInt > bestVersion) {
                bestVersion = versionInt
                best = ResolvedDownload(
                    url = link,
                    fileName = link.substringAfterLast('/'),
                    expectedSha256 = fields["sha256"]?.lowercase()?.takeIf { it.length == 64 },
                    expectedSizeBytes = fields["size"]?.toLongOrNull(),
                )
            }
        }
        return best
    }

    internal fun parseLinuxMintLatestVersion(indexHtml: String): String? {
        val hrefRegex = Regex("href=\"([0-9]+(?:\\.[0-9]+)*)/\"")
        var bestStr: String? = null
        var bestVer: List<Int>? = null
        for (match in hrefRegex.findAll(indexHtml)) {
            val verStr = match.groupValues[1]
            val ver = parseNumericVersion(verStr)
            if (bestVer == null || compareVersions(ver, bestVer) > 0) {
                bestVer = ver
                bestStr = verStr
            }
        }
        return bestStr
    }

    internal fun parseLinuxMintSha256Sums(
        sumsText: String,
        edition: String,
        baseDownloadUrl: String,
    ): ResolvedDownload? {
        val escapedEdition = Regex.escape(edition)
        val pattern = Regex(
            "^([0-9a-fA-F]{64})\\s+\\*?(linuxmint-[0-9.]+-${escapedEdition}-64bit\\.iso)$",
        )
        for (line in sumsText.lineSequence()) {
            val match = pattern.matchEntire(line.trim()) ?: continue
            val hash = match.groupValues[1].lowercase()
            val file = match.groupValues[2]
            return ResolvedDownload(
                url = baseDownloadUrl.trimEnd('/') + "/" + file,
                fileName = file,
                expectedSha256 = hash,
            )
        }
        return null
    }

    internal fun parseGPartedChecksums(
        checksumsText: String,
        downloadBaseUrl: String,
    ): ResolvedDownload? {
        var inSha256 = false
        val pattern = Regex("^([0-9a-fA-F]{64})\\s+\\*?(gparted-live-[0-9.-]+-amd64\\.iso)$")
        for (rawLine in checksumsText.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("###")) {
                inSha256 = line.contains("SHA256SUMS", ignoreCase = true)
                continue
            }
            if (!inSha256) continue
            val match = pattern.matchEntire(line) ?: continue
            val hash = match.groupValues[1].lowercase()
            val file = match.groupValues[2]
            return ResolvedDownload(
                url = downloadBaseUrl.trimEnd('/') + "/" + file,
                fileName = file,
                expectedSha256 = hash,
            )
        }
        return null
    }

    internal data class RescuezillaRelease(
        val isoUrl: String,
        val fileName: String,
        val sha256SumUrl: String?,
        val sizeBytes: Long?,
    )

    internal fun parseRescuezillaGitHubJson(jsonText: String): RescuezillaRelease? {
        val urlRegex = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"")
        val isoUrls = mutableListOf<String>()
        var shaUrl: String? = null
        for (match in urlRegex.findAll(jsonText)) {
            val url = match.groupValues[1].replace("\\/", "/")
            val name = url.substringAfterLast('/')
            when {
                name.equals("SHA256SUM", ignoreCase = true) || name.equals("SHA256SUMS", ignoreCase = true) -> {
                    shaUrl = url
                }
                name.endsWith(".iso", ignoreCase = true) && name.contains("64bit", ignoreCase = true) -> {
                    isoUrls += url
                }
            }
        }
        if (isoUrls.isEmpty()) return null
        // Rescuezilla names ISOs by Ubuntu codename (noble, oracular, questing, resolute) which advance alphabetically
        val selectedUrl = isoUrls.maxByOrNull { it.substringAfterLast('/') } ?: return null
        return RescuezillaRelease(
            isoUrl = selectedUrl,
            fileName = selectedUrl.substringAfterLast('/'),
            sha256SumUrl = shaUrl,
            sizeBytes = null,
        )
    }

    internal fun parseSystemRescueDownloadPage(html: String): ResolvedDownload? {
        val fastlyRegex = Regex(
            "https://fastly-cdn\\.system-rescue\\.org/releases/([0-9.]+)/(systemrescue-[0-9.]+-amd64\\.iso)",
        )
        val match = fastlyRegex.find(html) ?: return null
        val url = match.value
        val file = match.groupValues[2]
        return ResolvedDownload(
            url = url,
            fileName = file,
            expectedSha256 = null,
        )
    }

    private fun parseNumericVersion(v: String): List<Int> =
        v.split('.').map { it.toIntOrNull() ?: 0 }

    private fun compareVersions(a: List<Int>, b: List<Int>): Int {
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }
}
