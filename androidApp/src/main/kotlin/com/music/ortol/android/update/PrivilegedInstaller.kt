package com.music.ortol.android.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread

enum class UpdateInstallMethod { SYSTEM, ROOT }

enum class PrivilegedAccess { GRANTED, UNAVAILABLE, DENIED }

/** Installs updates through a root shell, so no installer prompt appears. */
internal object PrivilegedInstaller {
    // Long enough for the user to answer the root manager's grant prompt.
    private const val COMMAND_TIMEOUT_MILLIS = 5 * 60 * 1_000L

    suspend fun requestAccess(method: UpdateInstallMethod): PrivilegedAccess =
        when (method) {
            UpdateInstallMethod.SYSTEM -> {
                PrivilegedAccess.GRANTED
            }

            UpdateInstallMethod.ROOT -> {
                // Asking for `id` makes the root manager show its grant prompt.
                val output = withContext(Dispatchers.IO) { run(method, "id -u") }
                if (output?.trim() == "0") PrivilegedAccess.GRANTED else PrivilegedAccess.DENIED
            }
        }

    /** Records Ortol as the installer of its own package, which lets Android 12+ update it without a prompt. */
    fun claimInstaller(
        method: UpdateInstallMethod,
        packageName: String,
    ): Boolean = run(method, "pm set-installer $packageName $packageName") != null

    /** Streams [apk] into `pm install` and returns true when the package manager reports success. */
    fun install(
        method: UpdateInstallMethod,
        packageName: String,
        apk: File,
    ): Boolean = run(method, "pm install -r -i $packageName -S ${apk.length()}", apk)?.contains("Success") == true

    /** Returns the command's output when it exits with status 0, or null. */
    private fun run(
        method: UpdateInstallMethod,
        command: String,
        input: File? = null,
    ): String? =
        runCatching {
            val process = start(method, command)
            // Process.waitFor(long, TimeUnit) needs API 26. Destroying the process also unblocks the stream I/O below.
            val watchdog =
                thread(isDaemon = true) {
                    try {
                        Thread.sleep(COMMAND_TIMEOUT_MILLIS)
                        process.destroy()
                    } catch (_: InterruptedException) {
                    }
                }
            try {
                process.outputStream.use { stdin -> input?.inputStream()?.use { it.copyTo(stdin) } }
                val output = process.inputStream.bufferedReader().readText()
                output.takeIf { process.waitFor() == 0 }
            } finally {
                watchdog.interrupt()
                process.destroy()
            }
        }.getOrNull()

    private fun start(
        method: UpdateInstallMethod,
        command: String,
    ): Process =
        when (method) {
            UpdateInstallMethod.ROOT -> {
                ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            }

            UpdateInstallMethod.SYSTEM -> {
                error("The system installer has no shell")
            }
        }
}
