package dev.ide.adbcompanion

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Where CodeAssist hands over a built APK (the RUN_APK contract, docs/external-installer.md in the CodeAssist
 * repository). It copies the APK, installs it by whichever route is ready, and answers through the reply
 * [PendingIntent]; CodeAssist then launches the app. With no route ready it shows the setup steps and goes on
 * by itself once one is. Back cancels the Run.
 */
class RunApkActivity : Activity() {
    private var reply: PendingIntent? = null
    private var packageToInstall: String = "the app"
    private var apk: File? = null
    private val answered = AtomicBoolean(false)
    private val installing = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private var setup: SetupView? = null
    private lateinit var title: TextView
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reply = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_RESULT, PendingIntent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT)
        if (!CallerCheck.isCodeAssist(this, reply)) {
            // Not CodeAssist: install nothing, and answer nobody.
            Log.w(TAG, "refused a RUN_APK request from ${reply?.creatorPackage ?: "an unknown app"}")
            reply = null
            finish()
            return
        }
        packageToInstall = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: packageToInstall
        buildWindow()
        val source = intent.data
        if (source == null) {
            answer(STATUS_FAILURE, "CodeAssist sent no APK.")
            return
        }
        showProgress(getString(R.string.run_receiving, packageToInstall))
        Thread {
            // Copied at once: the read grant ends with this activity, and the install may take longer.
            val copy = runCatching {
                ShizukuInstall.awaitBinder(applicationContext)
                File(cacheDir, "run").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                    .let { File(it, "$packageToInstall.apk") }
                    .also { target -> contentResolver.openInputStream(source)!!.use { input -> target.outputStream().use { input.copyTo(it) } } }
            }.getOrElse {
                answer(STATUS_FAILURE, "The APK could not be read (${it.message}).")
                return@Thread
            }
            main.post {
                apk = copy
                if (Routes.ready(this)) startInstall() else showSetup()
            }
        }.apply { name = "run-apk-copy"; start() }
    }

    private fun buildWindow() {
        val pad = dp(20)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        title = TextView(this).apply { textSize = 18f }
        body.addView(title)
        setContentView(ScrollView(this).apply { addView(body) })
        window?.setLayout(minOf(resources.displayMetrics.widthPixels, dp(520)), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** [title] moves between layouts as the window changes; a view may have only one parent. */
    private fun detachTitle() {
        (title.parent as? android.view.ViewGroup)?.removeView(title)
    }

    private fun showProgress(text: String) {
        body.removeAllViews()
        detachTitle()
        title.text = text
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ProgressBar(this@RunApkActivity).apply { isIndeterminate = true })
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
        })
    }

    /** No route is ready: the setup steps, then the install by itself once one is. */
    private fun showSetup() {
        body.removeAllViews()
        detachTitle()
        title.text = getString(R.string.run_needs_setup, packageToInstall)
        body.addView(title)
        val view = SetupView(this, onReady = { if (!installing.get()) startInstall() })
        setup = view
        body.addView(view)
        view.start()
    }

    override fun onResume() {
        super.onResume()
        setup?.refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        setup?.refresh()
    }

    override fun onDestroy() {
        setup?.stop()
        // Gone without an answer (the system closed it, or the user swiped it away): the Run is over.
        if (reply != null && !installing.get()) answer(STATUS_CANCELLED, null)
        super.onDestroy()
    }

    private fun startInstall() {
        val file = apk ?: return
        if (!installing.compareAndSet(false, true)) return
        setup?.stop()
        setup = null
        showProgress(getString(R.string.run_installing, packageToInstall))
        Thread {
            val outcome = Routes.install(applicationContext, file, "$packageToInstall.apk") { line -> progress(line) }
            file.delete()
            when (outcome) {
                WirelessAdb.Outcome.Installed -> answer(STATUS_SUCCESS, null)
                is WirelessAdb.Outcome.Rejected -> answer(STATUS_FAILURE, outcome.message)
                is WirelessAdb.Outcome.Unavailable -> answer(STATUS_FAILURE, outcome.reason.trimEnd('.') + ".")
            }
        }.apply { name = "run-apk-install"; start() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (installing.get()) return // An install in flight finishes; its answer ends the Run.
        answer(STATUS_CANCELLED, null)
    }

    private fun progress(line: String) {
        send(STATUS_PROGRESS, line)
    }

    /** The one final answer, then the window closes. */
    private fun answer(status: Int, message: String?) {
        if (!answered.compareAndSet(false, true)) return
        send(status, message)
        main.post { if (!isFinishing) finish() }
    }

    private fun send(status: Int, message: String?) {
        val target = reply ?: return
        val fill = Intent().putExtra(EXTRA_STATUS, status)
        if (message != null) fill.putExtra(EXTRA_MESSAGE, message)
        runCatching { target.send(this, 0, fill) }.onFailure { Log.w(TAG, "CodeAssist did not take the answer", it) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val TAG = "RunApk"
        const val EXTRA_PACKAGE_NAME = "dev.ide.codeassist.extra.PACKAGE_NAME"
        const val EXTRA_RESULT = "dev.ide.codeassist.extra.RESULT"
        const val EXTRA_STATUS = "dev.ide.codeassist.extra.STATUS"
        const val EXTRA_MESSAGE = "dev.ide.codeassist.extra.MESSAGE"
        const val STATUS_SUCCESS = 0
        const val STATUS_FAILURE = 1
        const val STATUS_CANCELLED = 2
        const val STATUS_PROGRESS = 3
    }
}
