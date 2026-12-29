// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The settings of the agent itself: permissions, version, stability, stop. Everything about messages is in Direct. */
class AgentActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var box: LinearLayout
    private var drawn = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        title = getString(R.string.agent_title)
        val pad = (16 * resources.displayMetrics.density).toInt()
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        setContentView(ScrollView(this).apply {
            addView(box)
            setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                WindowInsets.CONSUMED
            }
        })
    }

    override fun onResume() {
        super.onResume()
        main.post(object : Runnable {
            override fun run() {
                main.postDelayed(this, 1_000)
                Updater.poll(app, VersionSchedule.SCREEN_MS)
                Updater.question?.let { Updater.question = null; go(it) }
                draw()
            }
        })
    }

    override fun onPause() {
        main.removeCallbacksAndMessages(null)
        super.onPause()
    }

    private class Line(val text: String, val button: Int = 0, val act: () -> Unit = {})

    @SuppressLint("BatteryLife")
    private fun lines(): List<Line> {
        val mine = Uri.parse("package:$packageName")
        fun permission(ok: Boolean, name: Int, why: Int, button: Int, ask: () -> Unit) =
            if (ok) Line(getString(R.string.permission_ok, getString(name))) else Line(getString(R.string.permission_missing, getString(name), getString(why)), button, ask)
        val v = Updater.available
        return listOf(
            Line(getString(if (!app.enabled) R.string.stopped else if (app.direct.connected > 0) R.string.connected else R.string.not_connected), R.string.open_direct) {
                app.setUp = true
                startActivity(Intent(this, DirectActivity::class.java))
                finish()
            },
            permission(getSystemService(NotificationManager::class.java).areNotificationsEnabled(), R.string.p_notices, R.string.p_notices_why, R.string.allow_notices) {
                if (Build.VERSION.SDK_INT >= 33 && !app.askedNotices) { app.askedNotices = true; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
                else go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            },
            permission(getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName), R.string.p_battery, R.string.p_battery_why, R.string.allow_battery) {
                go(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, mine))
            },
            permission(Settings.canDrawOverlays(this), R.string.p_open, R.string.p_open_why, R.string.allow_open) { go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, mine)) },
            // the system blocks this one for an app that did not come from a store, until the user allows it on the page of the app
            if (Settings.canDrawOverlays(this)) Line("") else Line(getString(R.string.p_open_blocked), R.string.app_page) { go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, mine)) },
            permission(packageManager.canRequestPackageInstalls(), R.string.p_install, R.string.p_install_why, R.string.allow_install) { go(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, mine)) },
            when {
                v == null -> Line(getString(R.string.version_line, BuildConfig.VERSION_NAME))
                Updater.message != 0 -> Line(getString(Updater.message))
                else -> Line(getString(R.string.new_version, v.name), R.string.update) { Updater.install(app, v) }
            },
            Line(soak(), R.string.soak_start) { app.soak.start(System.currentTimeMillis()) },
            if (app.enabled) Line(getString(R.string.stop_why), R.string.stop) { app.enabled = false; AgentService.stop(this) } else Line(""),
        )
    }

    private fun soak(): String {
        val s = app.soak.state
        if (s.startedAt == 0L) return getString(R.string.soak_none)
        fun t(ms: Long) = "%d:%02d:%02d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60)
        return getString(R.string.soak_text, t(s.elapsed), t(s.pageMs), t(s.hostMs), t(s.longestNoPage), t(s.longestNoHost), s.drops, s.restarts, t(s.longestStall))
    }

    /** drawn again only when something changed, so that a tap is not lost; the measurement changes only its own text */
    private fun draw() {
        val l = lines()
        val now = l.joinToString("|") { if (it.button == R.string.soak_start) "" else it.text + it.button }
        if (now != drawn) {
            drawn = now
            box.removeAllViews()
            l.forEach { line ->
                box.addView(TextView(this).apply { text = line.text; textSize = 16f; setPadding(0, 24, 0, 0); textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                if (line.button != 0) box.addView(Button(this).apply { setText(line.button); setOnClickListener { line.act(); draw() } })
            }
        } else (box.getChildAt((0 until box.childCount).first { (box.getChildAt(it) as? Button)?.text == getString(R.string.soak_start) } - 1) as TextView).text = soak()
    }

    private fun go(i: Intent) = try { startActivity(i) } catch (e: android.content.ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}
