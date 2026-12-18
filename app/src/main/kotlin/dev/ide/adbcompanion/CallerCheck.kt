package dev.ide.adbcompanion

import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Whether a RUN_APK request comes from CodeAssist. Any app can start an exported activity, so the request's
 * own claims count for nothing: what counts is the reply [PendingIntent], whose creator the system records and
 * no app can forge. Its creator must be `com.tyron.code` running under its own uid, signed with one of
 * [BuildConfig.CALLER_SIGNERS] (SHA-256 prefixes, lowercase hex).
 */
internal object CallerCheck {
    const val CODEASSIST = "com.tyron.code"

    fun isCodeAssist(context: Context, reply: PendingIntent?): Boolean {
        reply ?: return false
        if (reply.creatorPackage != CODEASSIST) return false
        val pm = context.packageManager
        if (CODEASSIST !in pm.getPackagesForUid(reply.creatorUid)?.toList().orEmpty()) return false
        val allowed = BuildConfig.CALLER_SIGNERS.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return signers(pm).any { digest -> allowed.any { digest.startsWith(it) } }
    }

    /** SHA-256 of each certificate CodeAssist's APK is signed with now (not its rotation history). */
    @Suppress("DEPRECATION")
    private fun signers(pm: PackageManager): List<String> = runCatching {
        val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(CODEASSIST, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                ?: return emptyList()
            info.apkContentsSigners
        } else {
            pm.getPackageInfo(CODEASSIST, PackageManager.GET_SIGNATURES).signatures ?: return emptyList()
        }
        certs.map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }
    }.getOrDefault(emptyList())
}
