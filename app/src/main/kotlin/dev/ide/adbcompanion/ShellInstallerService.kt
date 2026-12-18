package dev.ide.adbcompanion

import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/**
 * The installer Shizuku runs for this app as the shell user (or root, when Shizuku was started with root), the
 * same identity `adb install` has. It streams the APK into `cmd package install`, which reads it from standard
 * input when given its size, so the file never has to be readable by the shell user.
 *
 * Shizuku instantiates this class itself in its own process: nothing here may touch the app's Context.
 */
class ShellInstallerService : IShellInstaller.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun install(apk: ParcelFileDescriptor, size: Long, args: String): String {
        val command = listOf("cmd", "package", "install") +
            args.split(' ').filter { it.isNotBlank() } + listOf("-S", size.toString())
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        ParcelFileDescriptor.AutoCloseInputStream(apk).use { input ->
            process.outputStream.use { input.copyTo(it) }
        }
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor()
        return output.trim()
    }
}
