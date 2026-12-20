package win.droidfreak32.bootdroid.core.usb

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import win.droidfreak32.bootdroid.core.root.RootShell
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

class BootTestInstaller(
    private val context: Context,
    private val rootShell: RootShell,
) {
    companion object {
        const val ASSET_NAME = "bootdroid-boot-test.iso.gzip"
        const val OUTPUT_FILE_NAME = "bootdroid-boot-test.iso"
    }

    suspend fun installTo(targetDisplayDirectory: String): Result<DiskImage> =
        withContext(Dispatchers.IO) {
            val tempFile = File(context.cacheDir, "$OUTPUT_FILE_NAME.part")
            if (tempFile.exists()) tempFile.delete()

            try {
                context.assets.open(ASSET_NAME).use { raw ->
                    GZIPInputStream(raw).use { gzip ->
                        FileOutputStream(tempFile).use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = gzip.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                            }
                            out.flush()
                        }
                    }
                }

                val sizeBytes = tempFile.length()
                val destDir = PathNormalizer.toKernelPath(targetDisplayDirectory)
                val destPath = "$destDir/$OUTPUT_FILE_NAME"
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
                    timeoutMs = 20_000L,
                )

                if (!moveResult.isSuccess) {
                    return@withContext Result.failure(
                        IllegalStateException(moveResult.stderr.ifBlank { "Could not save boot test image" }),
                    )
                }

                Result.success(
                    DiskImage(
                        name = OUTPUT_FILE_NAME,
                        displayPath = PathNormalizer.toDisplayPath(destPath),
                        kernelPath = destPath,
                        sizeBytes = sizeBytes,
                        lastModifiedEpochSec = System.currentTimeMillis() / 1000L,
                        isIso = true,
                    ),
                )
            } catch (e: Exception) {
                tempFile.delete()
                Result.failure(e)
            }
        }
}
