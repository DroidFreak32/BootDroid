package win.droidfreak32.bootdroid.core.sdcard

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import win.droidfreak32.bootdroid.core.root.RootShell
import win.droidfreak32.bootdroid.core.usb.PathNormalizer
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

class SdCardFlasher(
    private val context: Context,
    private val rootShell: RootShell,
) {

    suspend fun listSdCards(): Result<List<SdCardDevice>> = withContext(Dispatchers.IO) {
        val script = """
            echo "===MOUNTS==="
            cat /proc/mounts 2>/dev/null || true
            echo "===DEVS==="
            for entry in /sys/block/sd* /sys/block/mmcblk*; do
                [ -e "${'$'}entry" ] || continue
                name=${'$'}(basename "${'$'}entry")
                removable=${'$'}(cat "${'$'}entry/removable" 2>/dev/null || echo 0)
                sectors=${'$'}(cat "${'$'}entry/size" 2>/dev/null || echo 0)
                ro=${'$'}(cat "${'$'}entry/ro" 2>/dev/null || echo 0)
                vendor=${'$'}(cat "${'$'}entry/device/vendor" 2>/dev/null | tr '\t\r\n' '   ' || echo "")
                model=${'$'}(cat "${'$'}entry/device/model" 2>/dev/null | tr '\t\r\n' '   ' || echo "")
                if [ -z "${'$'}(echo "${'$'}model" | tr -d ' ')" ]; then
                    model=${'$'}(cat "${'$'}entry/device/name" 2>/dev/null | tr '\t\r\n' '   ' || echo "")
                fi
                dtype=${'$'}(cat "${'$'}entry/device/type" 2>/dev/null | tr '\t\r\n' '   ' || echo "")
                devnums=${'$'}(cat "${'$'}entry/dev" 2>/dev/null || echo "0:0")
                devpath=${'$'}(readlink -f "${'$'}entry" 2>/dev/null || echo "")
                partnums=""
                holders=0
                for h in "${'$'}entry"/holders/*; do
                    [ -e "${'$'}h" ] && holders=1 && break
                done
                for p in "${'$'}entry/${'$'}name"*; do
                    [ -f "${'$'}p/dev" ] || continue
                    pn=${'$'}(cat "${'$'}p/dev" 2>/dev/null || echo "")
                    [ -n "${'$'}pn" ] && partnums="${'$'}{partnums:+${'$'}partnums,}${'$'}pn"
                    if [ "${'$'}holders" -eq 0 ]; then
                        for h in "${'$'}p"/holders/*; do
                            [ -e "${'$'}h" ] && holders=1 && break
                        done
                    fi
                done
                printf "%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n" \
                    "${'$'}name" "${'$'}removable" "${'$'}sectors" "${'$'}ro" "${'$'}vendor" "${'$'}model" "${'$'}dtype" "${'$'}devnums" "${'$'}devpath" "${'$'}partnums" "${'$'}holders"
            done
        """.trimIndent()

        val result = rootShell.execute(script, timeoutMs = 10_000L)
        if (!result.isSuccess) {
            return@withContext Result.failure(
                IllegalStateException(result.stderr.ifBlank { "Could not scan SD cards" }),
            )
        }
        Result.success(parseScanOutput(result.stdout))
    }

    suspend fun downloadAndFlash(
        image: FlashOsImage,
        target: SdCardDevice,
        verifyAfterFlash: Boolean,
        onProgress: (FlashProgress) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        // Clean up any stale partial downloads before space checks
        cleanupStalePartFiles()

        // Pre-flight validation BEFORE downloading gigabytes
        val preflightError = preflightCheck(
            target = target,
            sourceName = image.fileName,
            expectedExtractSize = image.extractSizeBytes,
            requireSha256Tool = verifyAfterFlash && image.extractSha256 != null && image.extractSizeBytes != null,
        )
        if (preflightError != null) {
            return@withContext Result.failure(IllegalStateException(preflightError))
        }

        val tempFile = File(context.cacheDir, "sdflash-${image.fileName}.part")
        if (tempFile.exists()) tempFile.delete()
        try {
            downloadToFile(
                urlString = image.url,
                destFile = tempFile,
                expectedSize = image.downloadSizeBytes,
                expectedSha256 = image.downloadSha256,
                title = image.name,
                targetName = target.displayName,
                onProgress = onProgress,
            )
            flashLocalFile(
                sourcePath = tempFile.absolutePath,
                sourceName = image.fileName,
                displayTitle = image.name,
                target = target,
                expectedExtractSize = image.extractSizeBytes,
                expectedExtractSha256 = image.extractSha256,
                verifyAfterFlash = verifyAfterFlash,
                onProgress = onProgress,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tempFile.delete()
        }
    }

    suspend fun flashLocalFile(
        sourcePath: String,
        sourceName: String = sourcePath.substringAfterLast('/'),
        displayTitle: String = sourceName,
        target: SdCardDevice,
        expectedExtractSize: Long? = null,
        expectedExtractSha256: String? = null,
        verifyAfterFlash: Boolean = false,
        onProgress: (FlashProgress) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Re-verify target safety right before touching any block device
            val liveCards = listSdCards().getOrThrow()
            val verifiedTarget = liveCards.firstOrNull {
                it.blockName == target.blockName && it.sizeSectors == target.sizeSectors
            } ?: return@withContext Result.failure(
                IllegalStateException("${target.displayName} (${target.blockPath}) is no longer connected or changed"),
            )
            if (verifiedTarget.isReadOnly) {
                return@withContext Result.failure(
                    IllegalStateException("${verifiedTarget.displayName} is write-protected"),
                )
            }
            if (expectedExtractSize != null && expectedExtractSize > verifiedTarget.sizeBytes) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Image (${PathNormalizer.formatFileSize(expectedExtractSize)}) is larger than SD card (${PathNormalizer.formatFileSize(verifiedTarget.sizeBytes)})",
                    ),
                )
            }

            val format = detectCompressionFormat(sourceName)
            val decompressorCmd = resolveDecompressorCommand(format)
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        "No tool found on this device to extract ${format.extensionLabel} images (need busybox xzcat/unxz)",
                    ),
                )

            val kernelSource = PathNormalizer.toKernelPath(sourcePath)
            val zipEntryName = if (format == CompressionFormat.ZIP) {
                resolveSingleZipImageEntry(kernelSource, decompressorCmd).getOrElse { err ->
                    return@withContext Result.failure(err)
                }
            } else {
                null
            }

            val sha256Cmd = if (verifyAfterFlash && expectedExtractSha256 != null && expectedExtractSize != null && expectedExtractSize > 0L) {
                resolveSha256Command() ?: return@withContext Result.failure(
                    IllegalStateException("No sha256sum binary found to verify written image"),
                )
            } else {
                null
            }

            // Unmount any mounted partitions on the target SD card
            onProgress(
                FlashProgress(
                    title = displayTitle,
                    targetName = verifiedTarget.displayName,
                    stage = FlashStage.UNMOUNTING,
                    totalBytes = expectedExtractSize ?: -1L,
                ),
            )
            unmountTargetPartitions(verifiedTarget).getOrThrow()

            val qSource = PathNormalizer.shellQuote(kernelSource)
            val qZipEntry = zipEntryName?.let { PathNormalizer.shellQuote(it) }
            val pipelineScript = buildFlashShellScript(
                decompressorCommand = decompressorCmd,
                format = format,
                quotedSource = qSource,
                quotedZipEntry = qZipEntry,
                blockName = verifiedTarget.blockName,
                expectedSectors = verifiedTarget.sizeSectors,
            )

            onProgress(
                FlashProgress(
                    title = displayTitle,
                    targetName = verifiedTarget.displayName,
                    stage = FlashStage.FLASHING,
                    bytesProcessed = 0L,
                    totalBytes = expectedExtractSize ?: -1L,
                ),
            )

            val startMs = System.currentTimeMillis()
            var baselineSectors: Long? = null
            val flashExec = runMonitoredRootScript(
                script = pipelineScript,
                onStatLine = { statLine ->
                    val currentSectors = parseStatField(statLine, fieldIndex = 6) ?: return@runMonitoredRootScript
                    val base = baselineSectors ?: currentSectors.also { baselineSectors = it }
                    val deltaBytes = ((currentSectors - base).coerceAtLeast(0L)) * 512L
                    val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1000L)) / 1000.0
                    val speedMb = (deltaBytes / (1024.0 * 1024.0)) / elapsedSec
                    val status = if (speedMb >= 0.1) {
                        String.format(Locale.US, "Writing… %.1f MB/s", speedMb)
                    } else {
                        "Writing to SD card…"
                    }
                    onProgress(
                        FlashProgress(
                            title = displayTitle,
                            targetName = verifiedTarget.displayName,
                            stage = FlashStage.FLASHING,
                            bytesProcessed = deltaBytes,
                            totalBytes = expectedExtractSize ?: -1L,
                            statusText = status,
                        ),
                    )
                },
            )
            if (!flashExec.isSuccess) {
                val errMsg = flashExec.stderr.ifBlank {
                    flashExec.stdout.ifBlank { "Flashing failed (exit ${flashExec.exitCode})" }
                }
                return@withContext Result.failure(IllegalStateException(errMsg))
            }

            onProgress(
                FlashProgress(
                    title = displayTitle,
                    targetName = verifiedTarget.displayName,
                    stage = FlashStage.SYNCING,
                    bytesProcessed = expectedExtractSize ?: 0L,
                    totalBytes = expectedExtractSize ?: -1L,
                ),
            )
            // Flush device buffers cleanly; do NOT run blockdev --rereadpt so Android vold
            // does not auto-mount the freshly written boot partition and create LOST.DIR
            // right before verification or card removal.
            val qBlock = PathNormalizer.shellQuote(verifiedTarget.blockPath)
            val syncResult = rootShell.execute(
                """
                set -e
                sync
                if command -v blockdev >/dev/null 2>&1; then
                    blockdev --flushbufs $qBlock 2>/dev/null || echo 3 > /proc/sys/vm/drop_caches 2>/dev/null || true
                else
                    echo 3 > /proc/sys/vm/drop_caches 2>/dev/null || true
                fi
                """.trimIndent(),
                timeoutMs = 60_000L,
            )
            if (!syncResult.isSuccess) {
                return@withContext Result.failure(
                    IllegalStateException(syncResult.stderr.ifBlank { "Failed to sync data to SD card" }),
                )
            }

            if (sha256Cmd != null && expectedExtractSha256 != null && expectedExtractSize != null && expectedExtractSize > 0L) {
                // Re-confirm Android didn't auto-mount the card during sync
                unmountTargetPartitions(verifiedTarget).getOrThrow()

                onProgress(
                    FlashProgress(
                        title = displayTitle,
                        targetName = verifiedTarget.displayName,
                        stage = FlashStage.VERIFYING,
                        bytesProcessed = 0L,
                        totalBytes = expectedExtractSize,
                    ),
                )
                val verifyResult = verifyBlockDeviceSha256(
                    blockName = verifiedTarget.blockName,
                    byteCount = expectedExtractSize,
                    expectedSha256 = expectedExtractSha256,
                    sha256Command = sha256Cmd,
                    displayTitle = displayTitle,
                    targetName = verifiedTarget.displayName,
                    onProgress = onProgress,
                )
                if (verifyResult.isFailure) {
                    return@withContext verifyResult
                }
            }

            onProgress(
                FlashProgress(
                    title = displayTitle,
                    targetName = verifiedTarget.displayName,
                    stage = FlashStage.DONE,
                    bytesProcessed = expectedExtractSize ?: 0L,
                    totalBytes = expectedExtractSize ?: -1L,
                ),
            )
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun preflightCheck(
        target: SdCardDevice,
        sourceName: String,
        expectedExtractSize: Long?,
        requireSha256Tool: Boolean,
    ): String? {
        val liveCards = listSdCards().getOrElse { return it.message ?: "Could not scan SD cards" }
        val verified = liveCards.firstOrNull {
            it.blockName == target.blockName && it.sizeSectors == target.sizeSectors
        } ?: return "${target.displayName} (${target.blockPath}) is no longer connected"

        if (verified.isReadOnly) {
            return "${verified.displayName} is write-protected"
        }
        if (expectedExtractSize != null && expectedExtractSize > verified.sizeBytes) {
            return "Image (${PathNormalizer.formatFileSize(expectedExtractSize)}) is larger than SD card (${PathNormalizer.formatFileSize(verified.sizeBytes)})"
        }
        val format = detectCompressionFormat(sourceName)
        if (resolveDecompressorCommand(format) == null) {
            return "No tool found on this device to extract ${format.extensionLabel} images (need busybox xzcat/unxz)"
        }
        if (requireSha256Tool && resolveSha256Command() == null) {
            return "No sha256sum binary found to verify written image"
        }
        return null
    }

    private fun cleanupStalePartFiles() {
        try {
            context.cacheDir.listFiles { file ->
                file.isFile && file.name.startsWith("sdflash-") && file.name.endsWith(".part")
            }?.forEach { it.delete() }
        } catch (_: Exception) {
            // Best-effort cache cleanup
        }
    }

    private suspend fun unmountTargetPartitions(target: SdCardDevice): Result<Unit> {
        val script = buildUnmountShellScript(target)
        val res = rootShell.execute(script, timeoutMs = 20_000L)
        return if (res.isSuccess) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(
                    "Could not unmount ${target.displayName}: ${res.stderr.ifBlank { "device is busy" }}",
                ),
            )
        }
    }

    private suspend fun verifyBlockDeviceSha256(
        blockName: String,
        byteCount: Long,
        expectedSha256: String,
        sha256Command: String,
        displayTitle: String,
        targetName: String,
        onProgress: (FlashProgress) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val verifyScript = buildVerifyShellScript(
            blockName = blockName,
            byteCount = byteCount,
            sha256Command = sha256Command,
        )

        val startMs = System.currentTimeMillis()
        var baselineReadSectors: Long? = null
        val exec = runMonitoredRootScript(
            script = verifyScript,
            onStatLine = { statLine ->
                val currentReadSectors = parseStatField(statLine, fieldIndex = 2) ?: return@runMonitoredRootScript
                val base = baselineReadSectors ?: currentReadSectors.also { baselineReadSectors = it }
                val deltaBytes = ((currentReadSectors - base).coerceAtLeast(0L)) * 512L
                val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1000L)) / 1000.0
                val speedMb = (deltaBytes / (1024.0 * 1024.0)) / elapsedSec
                val status = if (speedMb >= 0.1) {
                    String.format(Locale.US, "Verifying… %.1f MB/s", speedMb)
                } else {
                    "Verifying written image…"
                }
                onProgress(
                    FlashProgress(
                        title = displayTitle,
                        targetName = targetName,
                        stage = FlashStage.VERIFYING,
                        bytesProcessed = deltaBytes.coerceAtMost(byteCount),
                        totalBytes = byteCount,
                        statusText = status,
                    ),
                )
            },
        )
        if (!exec.isSuccess) {
            return@withContext Result.failure(
                IllegalStateException(exec.stderr.ifBlank { "Could not verify written image" }),
            )
        }
        val hashLine = exec.stdout.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("HASH:") }
            ?.removePrefix("HASH:")
            ?.trim()
            ?.substringBefore(' ')
            ?.lowercase(Locale.US)
            .orEmpty()

        if (hashLine == expectedSha256.lowercase(Locale.US)) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException("Verification failed: checksum mismatch on SD card"),
            )
        }
    }

    private data class MonitoredExecResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    ) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    /**
     * Runs a root shell script that prints:
     * - `ROOTPID:<pid>` (the root shell PID, so cancellation kills the real root process tree)
     * - `STAT:<line>` (periodic `/sys/block/<dev>/stat` lines, avoiding repeated `su` invocations)
     */
    private suspend fun runMonitoredRootScript(
        script: String,
        onStatLine: (String) -> Unit,
    ): MonitoredExecResult = withContext(Dispatchers.IO) {
        val process = ProcessBuilder("su")
            .redirectErrorStream(false)
            .start()

        val rootPidRef = AtomicReference<String?>(null)
        val stdoutBuilder = StringBuilder()
        val stderrBuilder = StringBuilder()

        val stdoutThread = Thread {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val text = line ?: continue
                    when {
                        text.startsWith("ROOTPID:") -> {
                            val pid = text.removePrefix("ROOTPID:").trim()
                            if (pid.all { it.isDigit() } && pid.isNotEmpty()) {
                                rootPidRef.set(pid)
                            }
                        }
                        text.startsWith("STAT:") -> {
                            onStatLine(text.removePrefix("STAT:").trim())
                        }
                        else -> {
                            if (stdoutBuilder.isNotEmpty()) stdoutBuilder.append('\n')
                            stdoutBuilder.append(text)
                        }
                    }
                }
            }
        }
        val stderrThread = Thread {
            BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    if (stderrBuilder.isNotEmpty()) stderrBuilder.append('\n')
                    stderrBuilder.append(line)
                }
            }
        }
        stdoutThread.start()
        stderrThread.start()

        try {
            process.outputStream.bufferedWriter().use { writer ->
                writer.write(script)
                writer.newLine()
                writer.write("exit $?")
                writer.newLine()
                writer.flush()
            }

            while (process.isAlive) {
                coroutineContext.ensureActive()
                delay(200L)
            }
        } catch (ce: CancellationException) {
            val rootPid = rootPidRef.get()
            withContext(NonCancellable) {
                if (!rootPid.isNullOrEmpty()) {
                    // Kill the root shell and its entire descendant tree cleanly
                    val killScript = """
                        kill_tree() {
                            local p="${'$'}1"
                            for c in /proc/[0-9]*/stat; do
                                [ -r "${'$'}c" ] || continue
                                ppid=${'$'}(sed 's/.*) [^ ]* \([0-9]*\) .*/\1/' "${'$'}c" 2>/dev/null || echo "")
                                if [ "${'$'}ppid" = "${'$'}p" ]; then
                                    cpid=${'$'}{c#/proc/}
                                    cpid=${'$'}{cpid%/stat}
                                    kill_tree "${'$'}cpid"
                                fi
                            done
                            kill -TERM "${'$'}p" 2>/dev/null || true
                        }
                        kill_tree $rootPid
                        sleep 0.3
                        kill -KILL -$rootPid 2>/dev/null || true
                        kill -KILL $rootPid 2>/dev/null || true
                        rm -f "/data/local/tmp/.bootdroid_rc_$rootPid" 2>/dev/null || true
                        sync
                    """.trimIndent()
                    rootShell.execute(killScript, timeoutMs = 5_000L)
                }
                process.destroyForcibly()
                try {
                    process.inputStream.close()
                } catch (_: Exception) {
                }
                try {
                    process.errorStream.close()
                } catch (_: Exception) {
                }
                stdoutThread.join(1_500L)
                stderrThread.join(1_500L)
            }
            throw ce
        }

        stdoutThread.join(2_000L)
        stderrThread.join(2_000L)
        MonitoredExecResult(
            exitCode = process.exitValue(),
            stdout = stdoutBuilder.toString().trim(),
            stderr = stderrBuilder.toString().trim(),
        )
    }

    private suspend fun resolveSingleZipImageEntry(
        kernelSource: String,
        unzipCommand: String,
    ): Result<String> {
        val unzipBin = unzipCommand.removeSuffix(" -p").trim()
        val qSource = PathNormalizer.shellQuote(kernelSource)
        val res = rootShell.execute("$unzipBin -l $qSource", timeoutMs = 15_000L)
        if (!res.isSuccess) {
            return Result.failure(
                IllegalStateException(res.stderr.ifBlank { "Could not inspect ZIP archive" }),
            )
        }
        val entries = parseZipImageEntries(res.stdout)
        return when {
            entries.isEmpty() -> Result.failure(
                IllegalStateException("ZIP archive does not contain an .img, .iso, .raw, or .bin disk image"),
            )
            entries.size > 1 -> Result.failure(
                IllegalStateException("ZIP archive contains multiple disk images (${entries.joinToString(", ")}); extract the desired image first"),
            )
            else -> Result.success(entries.first())
        }
    }

    private suspend fun resolveDecompressorCommand(format: CompressionFormat): String? {
        if (format == CompressionFormat.RAW) return "cat"
        val candidates = when (format) {
            CompressionFormat.XZ -> listOf(
                "xzcat",
                "unxz -c",
                "/data/adb/ksu/bin/busybox xzcat",
                "/data/adb/magisk/busybox xzcat",
                "/data/adb/ap/bin/busybox xzcat",
            )
            CompressionFormat.GZIP -> listOf(
                "zcat",
                "gunzip -c",
                "gzip -dc",
                "/data/adb/ksu/bin/busybox gunzip -c",
                "/data/adb/magisk/busybox gunzip -c",
                "/data/adb/ap/bin/busybox gunzip -c",
            )
            CompressionFormat.BZIP2 -> listOf(
                "bzcat",
                "bunzip2 -c",
                "/data/adb/ksu/bin/busybox bunzip2 -c",
                "/data/adb/magisk/busybox bunzip2 -c",
                "/data/adb/ap/bin/busybox bunzip2 -c",
            )
            CompressionFormat.ZIP -> listOf(
                "unzip -p",
                "/data/adb/ksu/bin/busybox unzip -p",
                "/data/adb/magisk/busybox unzip -p",
                "/data/adb/ap/bin/busybox unzip -p",
            )
            CompressionFormat.RAW -> listOf("cat")
        }
        return probeFirstAvailableCommand(candidates)
    }

    private suspend fun resolveSha256Command(): String? {
        val candidates = listOf(
            "sha256sum",
            "/data/adb/ksu/bin/busybox sha256sum",
            "/data/adb/magisk/busybox sha256sum",
            "/data/adb/ap/bin/busybox sha256sum",
        )
        return probeFirstAvailableCommand(candidates)
    }

    private suspend fun probeFirstAvailableCommand(candidates: List<String>): String? {
        val probeScript = candidates.joinToString("\n") { candidate ->
            val bin = candidate.substringBefore(' ')
            if (bin.startsWith('/')) {
                val applet = candidate.substringAfter(' ', "")
                if (applet.isNotEmpty()) {
                    "if [ -x $bin ] && $bin --list 2>/dev/null | grep -qx ${applet.substringBefore(' ')}; then echo ${PathNormalizer.shellQuote(candidate)}; exit 0; fi"
                } else {
                    "if [ -x $bin ]; then echo ${PathNormalizer.shellQuote(candidate)}; exit 0; fi"
                }
            } else {
                "if command -v $bin >/dev/null 2>&1; then echo ${PathNormalizer.shellQuote(candidate)}; exit 0; fi"
            }
        } + "\nexit 1"

        val res = rootShell.execute(probeScript, timeoutMs = 5_000L)
        return if (res.isSuccess) res.stdout.trim().takeIf { it.isNotEmpty() } else null
    }

    private suspend fun downloadToFile(
        urlString: String,
        destFile: File,
        expectedSize: Long,
        expectedSha256: String?,
        title: String,
        targetName: String,
        onProgress: (FlashProgress) -> Unit,
    ) {
        val conn = openConnectionFollowingRedirects(urlString)
        val jobHandle = coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                try {
                    conn.disconnect()
                } catch (_: Exception) {
                }
            }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download failed (HTTP $code)")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: expectedSize
            if (total > 0L) {
                val available = runCatching { StatFs(context.cacheDir.absolutePath).availableBytes }.getOrNull()
                val headroom = 64L * 1024L * 1024L
                if (available != null && available < total + headroom) {
                    throw IllegalStateException(
                        "Not enough free space to download (need ${PathNormalizer.formatFileSize(total)}, ${PathNormalizer.formatFileSize(available)} free)",
                    )
                }
            }

            val digest = expectedSha256?.let { MessageDigest.getInstance("SHA-256") }
            var downloaded = 0L
            var lastReportMs = 0L
            val buffer = ByteArray(128 * 1024)

            onProgress(
                FlashProgress(
                    title = title,
                    targetName = targetName,
                    stage = FlashStage.DOWNLOADING,
                    bytesProcessed = 0L,
                    totalBytes = total,
                ),
            )

            conn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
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
                                FlashProgress(
                                    title = title,
                                    targetName = targetName,
                                    stage = FlashStage.DOWNLOADING,
                                    bytesProcessed = downloaded,
                                    totalBytes = total,
                                ),
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (total > 0L && downloaded != total) {
                throw IllegalStateException(
                    "Download incomplete (${PathNormalizer.formatFileSize(downloaded)} of ${PathNormalizer.formatFileSize(total)})",
                )
            }
            if (digest != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    throw IllegalStateException("Downloaded image checksum mismatch; aborting before flashing")
                }
            }
        } finally {
            jobHandle?.dispose()
            conn.disconnect()
        }
    }

    private fun openConnectionFollowingRedirects(urlString: String): HttpURLConnection {
        var currentUrl = urlString
        repeat(8) {
            val parsedUrl = URL(currentUrl)
            if (parsedUrl.protocol != "https" && parsedUrl.protocol != "http") {
                throw IllegalStateException("Unsupported URL scheme: ${parsedUrl.protocol}")
            }
            val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "curl/8.10.0")
                setRequestProperty("Accept", "*/*")
            }
            var returnConn = false
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank()) {
                        throw IllegalStateException("Redirect missing Location header")
                    }
                    val resolved = URL(parsedUrl, location)
                    if (resolved.protocol != "https" && resolved.protocol != "http") {
                        throw IllegalStateException("Disallowed redirect scheme: ${resolved.protocol}")
                    }
                    currentUrl = resolved.toString()
                } else {
                    returnConn = true
                    return conn
                }
            } finally {
                if (!returnConn) conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    companion object {
        private val SD_NAME_REGEX = Regex("^sd[a-z]+$")
        private val MMC_NAME_REGEX = Regex("^mmcblk[0-9]+$")
        private val USB_BUS_PATH_REGEX = Regex("/usb[0-9]+/")
        private const val CHUNK_BYTES = 4_194_304L // 4 MiB

        private val CRITICAL_MOUNT_PREFIXES = listOf(
            "/system",
            "/vendor",
            "/product",
            "/data",
            "/cache",
            "/metadata",
            "/mnt/expand",
            "/apex",
        )

        enum class CompressionFormat(val extensionLabel: String) {
            RAW("raw"),
            XZ(".xz"),
            GZIP(".gz"),
            BZIP2(".bz2"),
            ZIP(".zip"),
        }

        internal fun detectCompressionFormat(fileName: String): CompressionFormat {
            val clean = fileName.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            return when {
                clean.endsWith(".xz") -> CompressionFormat.XZ
                clean.endsWith(".gz") -> CompressionFormat.GZIP
                clean.endsWith(".bz2") -> CompressionFormat.BZIP2
                clean.endsWith(".zip") -> CompressionFormat.ZIP
                else -> CompressionFormat.RAW
            }
        }

        internal fun buildUnmountShellScript(target: SdCardDevice): String {
            require(SD_NAME_REGEX.matches(target.blockName) || MMC_NAME_REGEX.matches(target.blockName)) {
                "Invalid block device name: ${target.blockName}"
            }
            val exactVoldIds = (listOf("${target.majorNumber}:${target.minorNumber}") + target.partitionDevNums)
                .filter { it.contains(':') && it != "0:0" }
                .distinct()
                .map { "public:${it.replace(':', ',')}" }

            val smUnmountCmds = exactVoldIds.joinToString("\n") { vid ->
                "sm unmount ${PathNormalizer.shellQuote(vid)} 2>/dev/null || true"
            }

            val devPattern = if (target.blockName.startsWith("mmcblk")) {
                "/dev/block/${target.blockName}|/dev/block/${target.blockName}p[0-9]*"
            } else {
                "/dev/block/${target.blockName}|/dev/block/${target.blockName}[0-9]*"
            }
            val voldPatterns = exactVoldIds.joinToString("|") { "/dev/block/vold/$it" }
            val casePattern = if (voldPatterns.isNotEmpty()) "$devPattern|$voldPatterns" else devPattern

            return """
                set +e
                $smUnmountCmds
                unmount_pass() {
                    local remaining=0
                    while read -r src mp _rest; do
                        case "${'$'}src" in
                            $casePattern)
                                mp_unesc=${'$'}(printf '%b' "${'$'}mp")
                                umount "${'$'}mp_unesc" 2>/dev/null || remaining=1
                                ;;
                        esac
                    done < /proc/mounts
                    return ${'$'}remaining
                }
                attempt=0
                while [ "${'$'}attempt" -lt 4 ]; do
                    if unmount_pass; then
                        break
                    fi
                    attempt=${'$'}((attempt + 1))
                    sleep 0.5
                done
                sync
                still_mounted=""
                while read -r src mp _rest; do
                    case "${'$'}src" in
                        $casePattern)
                            still_mounted="${'$'}{still_mounted:+${'$'}still_mounted, }${'$'}mp"
                            ;;
                    esac
                done < /proc/mounts
                if [ -n "${'$'}still_mounted" ]; then
                    echo "Still mounted: ${'$'}still_mounted" >&2
                    exit 1
                fi
                exit 0
            """.trimIndent()
        }

        internal fun buildFlashShellScript(
            decompressorCommand: String,
            format: CompressionFormat,
            quotedSource: String,
            quotedZipEntry: String?,
            blockName: String,
            expectedSectors: Long,
        ): String {
            require(SD_NAME_REGEX.matches(blockName) || MMC_NAME_REGEX.matches(blockName)) {
                "Invalid block device name: $blockName"
            }
            val isMmc = blockName.startsWith("mmcblk")
            val busGuard = if (isMmc) {
                """
                DTYPE="${'$'}(cat "${'$'}SYS_NODE/device/type" 2>/dev/null || echo "")"
                if [ "${'$'}DTYPE" != "SD" ]; then
                    echo "Refusing to flash non-SD MMC device ${'$'}BLOCK_PATH" >&2
                    exit 4
                fi
                """.trimIndent()
            } else {
                """
                DEVPATH="${'$'}(readlink -f "${'$'}SYS_NODE" 2>/dev/null || echo "")"
                case "${'$'}DEVPATH" in
                    */usb[0-9]*/*) ;;
                    *)
                        echo "Refusing to flash non-USB storage device ${'$'}BLOCK_PATH" >&2
                        exit 4
                        ;;
                esac
                """.trimIndent()
            }

            val decompInvocation = if (format == CompressionFormat.ZIP && quotedZipEntry != null) {
                "$decompressorCommand $quotedSource $quotedZipEntry"
            } else {
                "$decompressorCommand < $quotedSource"
            }

            return """
                set -e
                echo "ROOTPID:${'$'}${'$'}"
                BLOCK_NAME=$blockName
                BLOCK_PATH="/dev/block/${'$'}BLOCK_NAME"
                SYS_NODE="/sys/block/${'$'}BLOCK_NAME"
                if [ ! -b "${'$'}BLOCK_PATH" ]; then
                    echo "Block device not found: ${'$'}BLOCK_PATH" >&2
                    exit 2
                fi
                REM="${'$'}(cat "${'$'}SYS_NODE/removable" 2>/dev/null || echo 0)"
                if [ "${'$'}REM" != "1" ]; then
                    echo "Refusing to flash non-removable device ${'$'}BLOCK_PATH" >&2
                    exit 3
                fi
                CUR_SECTORS="${'$'}(cat "${'$'}SYS_NODE/size" 2>/dev/null || echo 0)"
                if [ "${'$'}CUR_SECTORS" != "$expectedSectors" ]; then
                    echo "Target device size changed (${'$'}CUR_SECTORS vs $expectedSectors); aborting" >&2
                    exit 3
                fi
                for h in "${'$'}SYS_NODE"/holders/* "${'$'}SYS_NODE/${'$'}BLOCK_NAME"*/holders/*; do
                    if [ -e "${'$'}h" ]; then
                        echo "Refusing to flash device with active holders (e.g. Adopted Storage): ${'$'}BLOCK_PATH" >&2
                        exit 4
                    fi
                done
                $busGuard
                if [ ! -f $quotedSource ]; then
                    echo "Source image not found: $quotedSource" >&2
                    exit 5
                fi
                RC_FILE="/data/local/tmp/.bootdroid_rc_${'$'}${'$'}"
                rm -f "${'$'}RC_FILE"
                echo "STAT:${'$'}(cat "${'$'}SYS_NODE/stat" 2>/dev/null || echo "")"
                set +e
                ( $decompInvocation; echo ${'$'}? > "${'$'}RC_FILE" ) | dd of="${'$'}BLOCK_PATH" ibs=$CHUNK_BYTES obs=$CHUNK_BYTES &
                PIPE_PID=${'$'}!
                while kill -0 "${'$'}PIPE_PID" 2>/dev/null; do
                    echo "STAT:${'$'}(cat "${'$'}SYS_NODE/stat" 2>/dev/null || echo "")"
                    sleep 0.5
                done
                wait "${'$'}PIPE_PID"
                DD_RC=${'$'}?
                DECOMP_RC=${'$'}(cat "${'$'}RC_FILE" 2>/dev/null || echo 1)
                rm -f "${'$'}RC_FILE"
                echo "STAT:${'$'}(cat "${'$'}SYS_NODE/stat" 2>/dev/null || echo "")"
                if [ "${'$'}DECOMP_RC" -ne 0 ]; then
                    echo "Decompression failed (exit ${'$'}DECOMP_RC)" >&2
                    exit "${'$'}DECOMP_RC"
                fi
                if [ "${'$'}DD_RC" -ne 0 ]; then
                    echo "Write to ${'$'}BLOCK_PATH failed (exit ${'$'}DD_RC)" >&2
                    exit "${'$'}DD_RC"
                fi
                exit 0
            """.trimIndent()
        }

        internal fun buildVerifyShellScript(
            blockName: String,
            byteCount: Long,
            sha256Command: String,
        ): String {
            require(SD_NAME_REGEX.matches(blockName) || MMC_NAME_REGEX.matches(blockName)) {
                "Invalid block device name: $blockName"
            }
            require(byteCount > 0L) { "byteCount must be positive" }
            val fullBlocks = byteCount / CHUNK_BYTES
            val remainder = byteCount % CHUNK_BYTES
            val readCmd = buildString {
                if (fullBlocks > 0L) {
                    append("dd bs=$CHUNK_BYTES count=$fullBlocks 2>/dev/null")
                }
                if (remainder > 0L) {
                    if (isNotEmpty()) append(" && ")
                    append("dd bs=1 count=$remainder 2>/dev/null")
                }
            }
            return """
                set -e
                echo "ROOTPID:${'$'}${'$'}"
                BLOCK_PATH="/dev/block/$blockName"
                SYS_NODE="/sys/block/$blockName"
                if [ ! -b "${'$'}BLOCK_PATH" ]; then
                    echo "Block device not found: ${'$'}BLOCK_PATH" >&2
                    exit 2
                fi
                RC_FILE="/data/local/tmp/.bootdroid_rc_${'$'}${'$'}"
                HASH_FILE="/data/local/tmp/.bootdroid_hash_${'$'}${'$'}"
                rm -f "${'$'}RC_FILE" "${'$'}HASH_FILE"
                echo "STAT:${'$'}(cat "${'$'}SYS_NODE/stat" 2>/dev/null || echo "")"
                set +e
                ( { $readCmd; } < "${'$'}BLOCK_PATH"; echo ${'$'}? > "${'$'}RC_FILE" ) | $sha256Command > "${'$'}HASH_FILE" &
                PIPE_PID=${'$'}!
                while kill -0 "${'$'}PIPE_PID" 2>/dev/null; do
                    echo "STAT:${'$'}(cat "${'$'}SYS_NODE/stat" 2>/dev/null || echo "")"
                    sleep 0.5
                done
                wait "${'$'}PIPE_PID"
                SHA_RC=${'$'}?
                READ_RC=${'$'}(cat "${'$'}RC_FILE" 2>/dev/null || echo 1)
                HASH_OUT=${'$'}(cat "${'$'}HASH_FILE" 2>/dev/null || echo "")
                rm -f "${'$'}RC_FILE" "${'$'}HASH_FILE"
                if [ "${'$'}READ_RC" -ne 0 ]; then
                    echo "Read error while verifying SD card (exit ${'$'}READ_RC)" >&2
                    exit "${'$'}READ_RC"
                fi
                if [ "${'$'}SHA_RC" -ne 0 ]; then
                    echo "Checksum command failed (exit ${'$'}SHA_RC)" >&2
                    exit "${'$'}SHA_RC"
                fi
                echo "HASH:${'$'}HASH_OUT"
                exit 0
            """.trimIndent()
        }

        internal fun parseZipImageEntries(unzipListOutput: String): List<String> {
            val imageExts = listOf(".img", ".iso", ".raw", ".bin")
            val entries = mutableListOf<String>()
            for (rawLine in unzipListOutput.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("Archive:") || line.startsWith("Length") || line.startsWith("---")) {
                    continue
                }
                // Standard `unzip -l` columns: Length  Date  Time  Name (name may contain spaces)
                val match = Regex("^\\d+\\s+\\S+\\s+\\S+\\s+(.+)$").matchEntire(line) ?: continue
                val name = match.groupValues[1].trim()
                if (name.startsWith("__MACOSX/") || name.endsWith("/")) continue
                val lower = name.lowercase(Locale.US)
                if (imageExts.any { lower.endsWith(it) }) {
                    entries += name
                }
            }
            return entries.distinct()
        }

        internal fun parseStatField(statLine: String, fieldIndex: Int): Long? {
            val trimmed = statLine.trim()
            if (trimmed.isEmpty()) return null
            val fields = trimmed.split(Regex("\\s+"))
            return fields.getOrNull(fieldIndex)?.toLongOrNull()
        }

        internal fun parseScanOutput(output: String): List<SdCardDevice> {
            val mountsSection = output.substringAfter("===MOUNTS===", "")
                .substringBefore("===DEVS===")
            val devsSection = output.substringAfter("===DEVS===", "")

            val mountLines = mountsSection.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()

            val devices = mutableListOf<SdCardDevice>()
            for (rawLine in devsSection.lineSequence()) {
                val line = rawLine.trimEnd('\r', '\n')
                if (line.isBlank()) continue
                val parts = line.split('\t')
                if (parts.size < 9) continue
                val blockName = parts[0].trim()
                val removable = parts[1].trim() == "1"
                val sectors = parts[2].trim().toLongOrNull() ?: 0L
                val isReadOnly = parts[3].trim() == "1"
                val vendor = parts[4].trim()
                val model = parts[5].trim()
                val deviceType = parts[6].trim()
                val majorNumber = parts[7].substringBefore(':').trim().toIntOrNull() ?: 0
                val minorNumber = parts[7].substringAfter(':', "0").trim().toIntOrNull() ?: 0
                val devPath = parts[8].trim()
                val partitionDevNums = parts.getOrNull(9)
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: emptyList()
                val hasHolders = parts.getOrNull(10)?.trim() == "1"

                val mountPoints = findMountPointsForDevice(
                    blockName = blockName,
                    majorNumber = majorNumber,
                    minorNumber = minorNumber,
                    partitionDevNums = partitionDevNums,
                    mountLines = mountLines,
                )

                if (!isSafeRemovableSdTarget(
                        blockName = blockName,
                        removable = removable,
                        sizeSectors = sectors,
                        deviceType = deviceType,
                        devPath = devPath,
                        hasHolders = hasHolders,
                        mountPoints = mountPoints,
                    )
                ) {
                    continue
                }

                devices += SdCardDevice(
                    blockName = blockName,
                    blockPath = "/dev/block/$blockName",
                    sizeBytes = sectors * 512L,
                    vendor = vendor,
                    model = model,
                    isReadOnly = isReadOnly,
                    majorNumber = majorNumber,
                    minorNumber = minorNumber,
                    partitionDevNums = partitionDevNums,
                    mountPoints = mountPoints,
                )
            }
            return devices
        }

        internal fun isSafeRemovableSdTarget(
            blockName: String,
            removable: Boolean,
            sizeSectors: Long,
            deviceType: String,
            devPath: String,
            hasHolders: Boolean = false,
            mountPoints: List<String> = emptyList(),
        ): Boolean {
            if (!removable || sizeSectors <= 0L || hasHolders) return false
            if (mountPoints.any { isCriticalSystemMount(it) }) return false

            val isSdName = SD_NAME_REGEX.matches(blockName)
            val isMmcName = MMC_NAME_REGEX.matches(blockName)
            if (!isSdName && !isMmcName) return false

            return when {
                isSdName -> USB_BUS_PATH_REGEX.containsMatchIn(devPath)
                isMmcName -> deviceType.equals("SD", ignoreCase = true)
                else -> false
            }
        }

        internal fun isCriticalSystemMount(mountPoint: String): Boolean {
            val normalized = mountPoint.trimEnd('/').ifEmpty { "/" }
            if (normalized == "/") return true
            return CRITICAL_MOUNT_PREFIXES.any { prefix ->
                normalized == prefix || normalized.startsWith("$prefix/")
            }
        }

        internal fun findMountPointsForDevice(
            blockName: String,
            majorNumber: Int,
            minorNumber: Int,
            partitionDevNums: List<String>,
            mountLines: List<String>,
        ): List<String> {
            val blockPrefixRegex = if (blockName.startsWith("mmcblk")) {
                Regex("^/dev/block/${Regex.escape(blockName)}(p[0-9]+)?$")
            } else {
                Regex("^/dev/block/${Regex.escape(blockName)}[0-9]*$")
            }
            val exactVoldSources = (listOf("$majorNumber:$minorNumber") + partitionDevNums)
                .filter { it.contains(':') && it != "0:0" }
                .map { "/dev/block/vold/public:${it.replace(':', ',')}" }
                .toSet()
            return mountLines.mapNotNull { line ->
                val tokens = line.split(' ')
                if (tokens.size < 2) return@mapNotNull null
                val source = tokens[0]
                val target = tokens[1].replace("\\040", " ")
                when {
                    blockPrefixRegex.matches(source) -> target
                    source in exactVoldSources -> target
                    else -> null
                }
            }.distinct()
        }
    }
}
