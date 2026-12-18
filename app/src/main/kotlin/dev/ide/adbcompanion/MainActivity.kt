package dev.ide.adbcompanion

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The app's own screen: what it does, and the setup steps for both install routes. */
class MainActivity : Activity() {
    private lateinit var setup: SetupView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(24)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        column.addView(text(getString(R.string.app_name), 22f))
        column.addView(text(getString(R.string.intro), 15f).apply { setPadding(0, dp(12), 0, 0) })
        setup = SetupView(this).also(column::addView)
        column.addView(Button(this).apply {
            text = getString(R.string.open_codeassist)
            setOnClickListener { packageManager.getLaunchIntentForPackage(CallerCheck.CODEASSIST)?.let(::startActivity) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(24)
        })
        // Edge to edge (Android 15+ draws under the bars): pad the content clear of them, and keep it a readable
        // width on a tablet or an unfolded phone.
        val root = ScrollView(this).apply {
            addView(column, FrameLayout.LayoutParams(
                minOf(resources.displayMetrics.widthPixels, dp(560)),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL,
            ))
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout(),
                    )
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        setup.start()
    }

    override fun onPause() {
        setup.stop()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        setup.refresh()
    }

    private fun text(value: String, sp: Float) = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
