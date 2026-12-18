package dev.ide.adbcompanion

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Shizuku as an install route: when it is running and has given this app its permission, the APK is installed by
 * [ShellInstallerService], which Shizuku runs as adb's shell user. No pairing, and it keeps working across Wi-Fi
 * changes, which Wireless debugging does not.
 */
internal object ShizukuInstall {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val PERMISSION_REQUEST = 0x5a1

    enum class State {
        /** The Shizuku app is not on this phone. */
        NOT_INSTALLED,

        /** Installed, but its service is not started (it has to be started again after each reboot). */
        NOT_RUNNING,

        /** Running, and this app has not been allowed to use it yet. */
        NEEDS_PERMISSION,

        /** A Shizuku too old to run [ShellInstallerService] (before version 11). */
        TOO_OLD,

        READY,
    }

    fun isInstalled(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess

    fun state(context: Context): State {
        if (!isInstalled(context)) return State.NOT_INSTALLED
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return State.NOT_RUNNING
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) return State.TOO_OLD
        val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (granted) State.READY else State.NEEDS_PERMISSION
    }

    /**
     * Waits up to [timeoutMs] for Shizuku's binder, which reaches a freshly started process a moment after it
     * starts. Returns at once when Shizuku is not installed. Not on the main thread.
     */
    fun awaitBinder(context: Context, timeoutMs: Long = 1_500) {
        if (!isInstalled(context) || runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return
        val received = CountDownLatch(1)
        val listener = Shizuku.OnBinderReceivedListener { received.countDown() }
        Shizuku.addBinderReceivedListenerSticky(listener)
        received.await(timeoutMs, TimeUnit.MILLISECONDS)
        Shizuku.removeBinderReceivedListener(listener)
    }

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(PERMISSION_REQUEST) }
    }

    private fun serviceArgs(context: Context) = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShellInstallerService::class.java.name),
    )
        .daemon(false)
        .processNameSuffix("installer")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    /** Installs [apk] through Shizuku. Blocks; not on the main thread. */
    fun install(context: Context, apk: File, name: String, log: (String) -> Unit): WirelessAdb.Outcome {
        if (state(context) != State.READY) return WirelessAdb.Outcome.Unavailable("Shizuku is not ready")
        val args = serviceArgs(context)
        val service = AtomicReference<IShellInstaller?>()
        val connected = CountDownLatch(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(component: ComponentName, binder: IBinder?) {
                if (binder != null && binder.pingBinder()) service.set(IShellInstaller.Stub.asInterface(binder))
                connected.countDown()
            }

            override fun onServiceDisconnected(component: ComponentName) = Unit
        }
        val main = Handler(Looper.getMainLooper())
        main.post { runCatching { Shizuku.bindUserService(args, connection) }.onFailure { connected.countDown() } }
        try {
            connected.await(SERVICE_TIMEOUT_S, TimeUnit.SECONDS)
            val installer = service.get()
                ?: return WirelessAdb.Outcome.Unavailable("Shizuku did not start the installer. Open Shizuku and check that it is running")
            log("Installing $name through Shizuku…")
            val reply = try {
                ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    installer.install(pfd, apk.length(), WirelessAdb.INSTALL_ARGS.joinToString(" "))
                }
            } catch (e: Exception) {
                return WirelessAdb.Outcome.Unavailable("Shizuku stopped during the install (${e.message})")
            }
            return WirelessAdb.classify(reply, via = "Shizuku")
        } finally {
            main.post { runCatching { Shizuku.unbindUserService(args, connection, true) } }
        }
    }

    private const val SERVICE_TIMEOUT_S = 20L
}
