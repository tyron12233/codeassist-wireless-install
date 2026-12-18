package dev.ide.adbcompanion

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import rikka.shizuku.Shizuku

/**
 * The steps that set up an install route, checked live: Shizuku (start it, allow this app), or this phone's
 * Wireless debugging (Developer options, Wi-Fi, notifications, then pairing). Each step shows whether it is done
 * and, when it is not, a button that goes where it is done. [onReady] runs once, the first time a route is ready.
 */
internal class SetupView(
    private val activity: Activity,
    private val onReady: (() -> Unit)? = null,
) : LinearLayout(activity) {
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var readyReported = false
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (running) main.postDelayed(this, POLL_MS)
        }
    }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> main.post { refresh() } }

    private val shizukuStatus = text(15f)
    private val shizukuButton = button()
    private val wirelessIntro = text(15f)
    private val steps = Step.entries.associateWith { StepRow(it) }
    private val pairingStatus = text(14f)
    private val forget = button(R.string.setup_forget) {
        Pairing.forget(activity.applicationContext)
        refresh()
    }

    init {
        orientation = VERTICAL
        addView(heading(R.string.setup_shizuku_title))
        addView(shizukuStatus)
        addView(shizukuButton)
        addView(heading(R.string.setup_wireless_title))
        addView(wirelessIntro)
        steps.values.forEach { addView(it.view) }
        addView(pairingStatus)
        addView(forget)
    }

    fun start() {
        if (running) return
        running = true
        runCatching { Shizuku.addRequestPermissionResultListener(permissionListener) }
        main.post(tick)
    }

    fun stop() {
        running = false
        main.removeCallbacks(tick)
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
    }

    fun refresh() {
        val context = activity.applicationContext
        refreshShizuku()
        val supported = WirelessAdb.isSupported
        val paired = WirelessAdb.isPaired(context)
        wirelessIntro.setText(
            when {
                !supported -> R.string.setup_wireless_unsupported
                paired -> R.string.setup_wireless_paired
                else -> R.string.setup_wireless_intro
            },
        )
        val done = mapOf(
            Step.DEVELOPER_OPTIONS to developerOptionsOn(),
            Step.WIFI to onWifi(),
            Step.NOTIFICATIONS to Pairing.notificationsEnabled(context),
            Step.PAIR to paired,
        )
        // The steps in order: the first one not done is the one to act on, and only it gets a button.
        val current = Step.entries.firstOrNull { done[it] != true }
        for ((step, row) in steps) {
            row.view.visibility = if (supported && !paired) VISIBLE else GONE
            row.update(done[step] == true, step == current)
        }
        pairingStatus.visibility = if (supported && !paired && Pairing.phase != Pairing.IDLE) VISIBLE else GONE
        pairingStatus.setText(
            when (Pairing.phase) {
                Pairing.WAITING_FOR_CODE -> R.string.setup_pair_waiting
                Pairing.PAIRING -> R.string.setup_pair_pairing
                else -> R.string.setup_pair_failed
            },
        )
        forget.visibility = if (paired) VISIBLE else GONE
        if (paired && WirelessAdb.wirelessDebuggingOn(context) == false) {
            wirelessIntro.setText(R.string.setup_wireless_paired_off)
        }
        if (!readyReported && Routes.ready(context)) {
            readyReported = true
            onReady?.invoke()
        }
    }

    private fun refreshShizuku() {
        val state = ShizukuInstall.state(activity)
        shizukuStatus.setText(
            when (state) {
                ShizukuInstall.State.NOT_INSTALLED -> R.string.setup_shizuku_not_installed
                ShizukuInstall.State.NOT_RUNNING -> R.string.setup_shizuku_not_running
                ShizukuInstall.State.TOO_OLD -> R.string.setup_shizuku_too_old
                ShizukuInstall.State.NEEDS_PERMISSION -> R.string.setup_shizuku_needs_permission
                ShizukuInstall.State.READY -> R.string.setup_shizuku_ready
            },
        )
        val (label, action) = when (state) {
            ShizukuInstall.State.NOT_INSTALLED, ShizukuInstall.State.TOO_OLD ->
                R.string.setup_shizuku_get to { open(Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_DOWNLOAD))) }
            ShizukuInstall.State.NOT_RUNNING -> R.string.setup_shizuku_open to {
                activity.packageManager.getLaunchIntentForPackage(ShizukuInstall.SHIZUKU_PACKAGE)?.let(::open)
                Unit
            }
            ShizukuInstall.State.NEEDS_PERMISSION -> R.string.setup_allow to { ShizukuInstall.requestPermission() }
            ShizukuInstall.State.READY -> null to {}
        }
        shizukuButton.visibility = if (label == null) GONE else VISIBLE
        label?.let { shizukuButton.setText(it) }
        shizukuButton.setOnClickListener { action() }
    }

    private enum class Step(val title: Int, val button: Int) {
        DEVELOPER_OPTIONS(R.string.setup_step_developer_options, R.string.setup_open_about_phone),
        WIFI(R.string.setup_step_wifi, R.string.setup_open_wifi),
        NOTIFICATIONS(R.string.setup_step_notifications, R.string.setup_allow),
        PAIR(R.string.setup_step_pair, R.string.setup_start_pairing),
    }

    private inner class StepRow(private val step: Step) {
        private val label = text(15f)
        private val action = button(step.button) { act(step) }
        val view = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(label)
            addView(action)
        }

        fun update(done: Boolean, current: Boolean) {
            val mark = if (done) "✓" else "${step.ordinal + 1}."
            label.text = "$mark ${activity.getString(step.title)}"
            label.alpha = if (done || current) 1f else 0.6f
            action.visibility = if (current) VISIBLE else GONE
        }
    }

    private fun act(step: Step) {
        when (step) {
            Step.DEVELOPER_OPTIONS -> open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            Step.WIFI -> open(Intent(Settings.ACTION_WIFI_SETTINGS))
            Step.NOTIFICATIONS -> askForNotifications()
            Step.PAIR -> {
                Pairing.start(activity.applicationContext)
                // The code is only valid while the system dialog is open, so the user pairs from Developer
                // options and types the code into the notification without coming back here.
                open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            }
        }
        refresh()
    }

    private var askedForNotifications = false

    /** The system dialog first (Android 13+), once; after that, or below 13, the app's notification settings. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !askedForNotifications &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedForNotifications = true
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            return
        }
        open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }

    private fun developerOptionsOn(): Boolean = runCatching {
        Settings.Global.getInt(activity.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) == 1
    }.getOrDefault(false)

    private fun onWifi(): Boolean = runCatching {
        val cm = activity.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false)

    private fun open(intent: Intent) {
        runCatching { activity.startActivity(intent) }
    }

    private fun heading(res: Int) = text(18f).apply {
        setText(res)
        setPadding(0, dp(20), 0, dp(6))
    }

    private fun text(sp: Float) = TextView(activity).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, sp) }

    private fun button(res: Int? = null, onClick: (() -> Unit)? = null) = Button(activity).apply {
        res?.let { setText(it) }
        onClick?.let { click -> setOnClickListener { click() } }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val POLL_MS = 1_000L
        const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"
    }
}
