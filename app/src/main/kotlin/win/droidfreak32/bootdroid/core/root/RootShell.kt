package win.droidfreak32.bootdroid.core.root

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class CommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    val isSuccess: Boolean get() = exitCode == 0
}

interface RootShell {
    suspend fun execute(script: String, timeoutMs: Long = 15_000L): CommandResult
    suspend fun hasRootAccess(): Boolean
}

class ProcessRootShell : RootShell {

    override suspend fun hasRootAccess(): Boolean {
        val result = execute("id -u", timeoutMs = 5_000L)
        return result.isSuccess && result.stdout.trim() == "0"
    }

    override suspend fun execute(script: String, timeoutMs: Long): CommandResult =
        withContext(Dispatchers.IO) {
            try {
                val process = ProcessBuilder("su")
                    .redirectErrorStream(false)
                    .start()

                process.outputStream.bufferedWriter().use { writer ->
                    writer.write(script)
                    writer.newLine()
                    writer.write("exit $?")
                    writer.newLine()
                    writer.flush()
                }

                val stdoutBuilder = StringBuilder()
                val stderrBuilder = StringBuilder()

                val stdoutThread = Thread {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            if (stdoutBuilder.isNotEmpty()) stdoutBuilder.append('\n')
                            stdoutBuilder.append(line)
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

                val completed = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!completed) {
                    process.destroyForcibly()
                    stdoutThread.join(1_000L)
                    stderrThread.join(1_000L)
                    return@withContext CommandResult(
                        exitCode = -1,
                        stdout = stdoutBuilder.toString(),
                        stderr = "Command timed out after ${timeoutMs}ms",
                    )
                }

                stdoutThread.join(2_000L)
                stderrThread.join(2_000L)
                CommandResult(
                    exitCode = process.exitValue(),
                    stdout = stdoutBuilder.toString(),
                    stderr = stderrBuilder.toString(),
                )
            } catch (e: Exception) {
                CommandResult(
                    exitCode = -1,
                    stdout = "",
                    stderr = e.message ?: e.javaClass.simpleName,
                )
            }
        }
}
