package win.droidfreak32.bootdroid.core.download

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import win.droidfreak32.bootdroid.core.root.RootShell
import win.droidfreak32.bootdroid.core.usb.PathNormalizer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class DownloadProgress(
    val title: String,
    val fileName: String,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val statusText: String = "Starting…",
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (bytesDownloaded.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
}

class IsoDownloader(
    private val context: Context,
    private val rootShell: RootShell,
) {

    suspend fun downloadEdition(
        displayTitle: String,
        edition: DistroEdition,
        targetDisplayDirectory: String,
        onProgress: (DownloadProgress) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            onProgress(
                DownloadProgress(
                    title = displayTitle,
                    fileName = displayTitle,
                    statusText = "Finding latest release…",
                ),
            )
            val resolved = resolveSource(edition.source)
            downloadResolved(
                title = displayTitle,
                resolved = resolved,
                targetDisplayDirectory = targetDisplayDirectory,
                onProgress = onProgress,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadCustomUrl(
        rawUrl: String,
        targetDisplayDirectory: String,
        onProgress: (DownloadProgress) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
                return@withContext Result.failure(IllegalArgumentException("Enter a valid http:// or https:// link"))
            }
            val pathSegment = URL(trimmed).path.substringAfterLast('/').ifBlank { "downloaded.iso" }
            val safeName = PathNormalizer.sanitizeImageFileName(pathSegment)
            downloadResolved(
                title = safeName,
                resolved = ResolvedDownload(url = trimmed, fileName = safeName),
                targetDisplayDirectory = targetDisplayDirectory,
                onProgress = onProgress,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun resolveSource(source: DistroSource): ResolvedDownload {
        return when (source) {
            is DistroSource.Direct -> {
                val sha = if (source.sha256SumsUrl != null && source.sha256EntryName != null) {
                    runCatching {
                        val text = fetchText(source.sha256SumsUrl)
                        DistroCatalog.parseSha256ForFile(text, source.sha256EntryName)
                    }.getOrNull()
                } else {
                    null
                }
                ResolvedDownload(
                    url = source.url,
                    fileName = source.fileName,
                    expectedSha256 = sha,
                )
            }

            is DistroSource.AlpineFlavor -> {
                val yaml = fetchText(source.metadataUrl)
                DistroCatalog.parseAlpineLatestYaml(yaml, source.flavor, source.baseDownloadUrl)
                    ?: throw IllegalStateException("Could not find latest Alpine release")
            }

            is DistroSource.DebianCurrentNetinst -> {
                val sums = fetchText(source.sumsUrl)
                DistroCatalog.parseDebianNetinstSha256Sums(sums, source.baseDownloadUrl)
                    ?: throw IllegalStateException("Could not find latest Debian release")
            }

            is DistroSource.UbuntuLts -> {
                val meta = fetchText(source.metaReleaseUrl)
                val dist = DistroCatalog.parseUbuntuLatestLtsCodename(meta)
                    ?: throw IllegalStateException("Could not determine latest Ubuntu LTS release")
                val baseUrl = if (source.flavor == "ubuntu") {
                    "https://releases.ubuntu.com/$dist/"
                } else {
                    "https://cdimage.ubuntu.com/${source.flavor}/releases/$dist/release/"
                }
                val sums = fetchText("${baseUrl}SHA256SUMS")
                DistroCatalog.parseUbuntuSha256Sums(
                    sumsText = sums,
                    flavor = source.flavor,
                    edition = source.edition,
                    baseDownloadUrl = baseUrl,
                ) ?: throw IllegalStateException("Could not find ${source.flavor} ${source.edition} ISO")
            }

            is DistroSource.FedoraLatest -> {
                val json = fetchText(source.releasesJsonUrl)
                DistroCatalog.parseFedoraReleasesJson(json, source.variant, source.subvariant)
                    ?: throw IllegalStateException("Could not find latest Fedora ${source.subvariant} ISO")
            }

            is DistroSource.LinuxMintLatest -> {
                val indexHtml = fetchText(source.stableIndexUrl)
                val version = DistroCatalog.parseLinuxMintLatestVersion(indexHtml)
                    ?: throw IllegalStateException("Could not find latest Linux Mint version")
                val baseUrl = "${source.stableIndexUrl.trimEnd('/')}/$version/"
                val sums = fetchText("${baseUrl}sha256sum.txt")
                DistroCatalog.parseLinuxMintSha256Sums(sums, source.edition, baseUrl)
                    ?: throw IllegalStateException("Could not find Linux Mint ${source.edition} ISO")
            }

            is DistroSource.GPartedLive -> {
                val checksums = fetchText(source.checksumsUrl)
                DistroCatalog.parseGPartedChecksums(checksums, source.downloadBaseUrl)
                    ?: throw IllegalStateException("Could not find latest GParted Live ISO")
            }

            is DistroSource.RescuezillaLatest -> {
                val json = fetchText(source.apiUrl)
                val release = DistroCatalog.parseRescuezillaGitHubJson(json)
                    ?: throw IllegalStateException("Could not find latest Rescuezilla ISO")
                val sha = release.sha256SumUrl?.let { shaUrl ->
                    runCatching {
                        val sums = fetchText(shaUrl)
                        DistroCatalog.parseSha256ForFile(sums, release.fileName)
                    }.getOrNull()
                }
                ResolvedDownload(
                    url = release.isoUrl,
                    fileName = release.fileName,
                    expectedSha256 = sha,
                    expectedSizeBytes = release.sizeBytes,
                )
            }

            is DistroSource.SystemRescueLatest -> {
                val html = fetchText(source.downloadPageUrl)
                val base = DistroCatalog.parseSystemRescueDownloadPage(html)
                    ?: throw IllegalStateException("Could not find latest SystemRescue ISO")
                val sha = runCatching {
                    val sums = fetchText("${base.url}.sha256")
                    DistroCatalog.parseSha256ForFile(sums, base.fileName)
                }.getOrNull()
                base.copy(expectedSha256 = sha)
            }
        }
    }

    private suspend fun downloadResolved(
        title: String,
        resolved: ResolvedDownload,
        targetDisplayDirectory: String,
        onProgress: (DownloadProgress) -> Unit,
    ): Result<String> {
        val tempFile = File(context.cacheDir, "${resolved.fileName}.part")
        if (tempFile.exists()) tempFile.delete()

        try {
            val conn = openConnectionFollowingRedirects(resolved.url)
            try {
                val responseCode = conn.responseCode
                if (responseCode !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $responseCode)")
                }
                val contentLength = conn.contentLengthLong.takeIf { it > 0L }
                    ?: resolved.expectedSizeBytes
                    ?: -1L

                // Guard against filling internal storage with a multi-GB ISO
                if (contentLength > 0L) {
                    val available = runCatching { StatFs(context.cacheDir.absolutePath).availableBytes }.getOrNull()
                    val requiredHeadroom = 32L * 1024L * 1024L
                    if (available != null && available < contentLength + requiredHeadroom) {
                        throw IllegalStateException(
                            "Not enough free space (need ${PathNormalizer.formatFileSize(contentLength)}, ${PathNormalizer.formatFileSize(available)} free)",
                        )
                    }
                }

                val digest = if (resolved.expectedSha256 != null) {
                    MessageDigest.getInstance("SHA-256")
                } else {
                    null
                }

                var downloaded = 0L
                var lastReportMs = 0L
                val buffer = ByteArray(128 * 1024)

                onProgress(
                    DownloadProgress(
                        title = title,
                        fileName = resolved.fileName,
                        bytesDownloaded = 0L,
                        totalBytes = contentLength,
                        statusText = "Downloading…",
                    ),
                )

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest?.update(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 250L) {
                                lastReportMs = now
                                onProgress(
                                    DownloadProgress(
                                        title = title,
                                        fileName = resolved.fileName,
                                        bytesDownloaded = downloaded,
                                        totalBytes = contentLength,
                                        statusText = "Downloading…",
                                    ),
                                )
                            }
                        }
                        output.flush()
                    }
                }

                if (digest != null && resolved.expectedSha256 != null) {
                    onProgress(
                        DownloadProgress(
                            title = title,
                            fileName = resolved.fileName,
                            bytesDownloaded = downloaded,
                            totalBytes = contentLength.takeIf { it > 0L } ?: downloaded,
                            statusText = "Verifying checksum…",
                        ),
                    )
                    val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualHash.equals(resolved.expectedSha256, ignoreCase = true)) {
                        throw IllegalStateException("Checksum verification failed; download discarded")
                    }
                }

                onProgress(
                    DownloadProgress(
                        title = title,
                        fileName = resolved.fileName,
                        bytesDownloaded = downloaded,
                        totalBytes = contentLength.takeIf { it > 0L } ?: downloaded,
                        statusText = "Saving image…",
                    ),
                )

                val destDir = PathNormalizer.toKernelPath(targetDisplayDirectory)
                val destPath = "$destDir/${resolved.fileName}"
                val qSrc = PathNormalizer.shellQuote(tempFile.absolutePath)
                val qDir = PathNormalizer.shellQuote(destDir)
                val qDest = PathNormalizer.shellQuote(destPath)

                val moveResult = rootShell.execute(
                    """
                    set -e
                    mkdir -p $qDir
                    mv -f $qSrc $qDest
                    chmod 664 $qDest 2>/dev/null || true
                    case $qDest in
                        /data/media/*)
                            chown media_rw:media_rw $qDir 2>/dev/null || true
                            chown media_rw:media_rw $qDest 2>/dev/null || true
                            ;;
                    esac
                    """.trimIndent(),
                    timeoutMs = 30_000L,
                )
                if (!moveResult.isSuccess) {
                    throw IllegalStateException(moveResult.stderr.ifBlank { "Could not save downloaded image" })
                }

                return Result.success(resolved.fileName)
            } finally {
                conn.disconnect()
            }
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (e: Exception) {
            tempFile.delete()
            return Result.failure(e)
        }
    }

    private fun fetchText(urlString: String): String {
        val conn = openConnectionFollowingRedirects(urlString)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Could not reach mirror (HTTP $code)")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnectionFollowingRedirects(urlString: String): HttpURLConnection {
        var currentUrl = urlString
        repeat(8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "curl/8.10.0")
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect missing Location header")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }
}
