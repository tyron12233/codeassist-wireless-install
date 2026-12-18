package dev.ide.adbcompanion

import android.content.Context
import java.io.File

/** The two ways this app installs, Shizuku first: it needs no pairing and survives Wi-Fi changes. */
internal object Routes {
    /** Whether either route can install right now (Wireless debugging may still turn out to be switched off). */
    fun ready(context: Context): Boolean =
        ShizukuInstall.state(context) == ShizukuInstall.State.READY || WirelessAdb.isPaired(context)

    /** Installs [apk] by the first route that is ready, trying the other when the first cannot be used. */
    fun install(context: Context, apk: File, name: String, log: (String) -> Unit): WirelessAdb.Outcome {
        var outcome: WirelessAdb.Outcome = WirelessAdb.Outcome.Unavailable(
            "Neither Shizuku nor Wireless debugging is set up. Open CodeAssist Wireless Install to set one up",
        )
        if (ShizukuInstall.state(context) == ShizukuInstall.State.READY) {
            outcome = ShizukuInstall.install(context, apk, name, log)
            if (outcome !is WirelessAdb.Outcome.Unavailable) return outcome
        }
        if (WirelessAdb.isPaired(context)) {
            val first = outcome
            outcome = WirelessAdb.install(context, apk.toPath(), name, log)
            if (outcome is WirelessAdb.Outcome.Unavailable && first is WirelessAdb.Outcome.Unavailable &&
                ShizukuInstall.state(context) == ShizukuInstall.State.READY
            ) {
                // Both failed: say both, the Shizuku reason first, since it was tried first.
                outcome = WirelessAdb.Outcome.Unavailable("${first.reason}. ${outcome.reason}")
            }
        }
        return outcome
    }
}
