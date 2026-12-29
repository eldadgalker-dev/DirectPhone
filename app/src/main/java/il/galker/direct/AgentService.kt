// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/** The permanent agent: it keeps the regular Direct page running and opens it when a message for the user arrives. */
class AgentService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var lock: PowerManager.WakeLock? = null
    private var shown = -1

    private val tick = object : Runnable {
        override fun run() {
            main.postDelayed(this, TICK_MS)
            val d = app.direct
            d.watch()
            if (d.connected != shown) { shown = d.connected; Notices.showState(this@AgentService, shown) }
            app.soak.tick(SystemClock.elapsedRealtime(), System.currentTimeMillis(), d.alive, d.connected > 0)
            Updater.poll(app, VersionSchedule.BACKGROUND_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val notice = Notices.state(this, app.direct.connected)
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notices.STATE_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
            else startForeground(Notices.STATE_ID, notice)
        } catch (e: IllegalStateException) {      // the system does not allow the start now
            Log.w(TAG, "foreground start refused: " + e.javaClass.simpleName)
            stopSelf()
            return START_NOT_STICKY
        }
        if (lock == null) {
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "direct:agent").apply { setReferenceCounted(false); acquire() }
            app.direct.onMessage = ::message
            app.direct.open()
            main.post(tick)
        }
        return START_STICKY
    }

    /** the notification makes the sound; the screen itself opens only when the user allowed it (display over other apps) */
    private fun message(unread: Int) {
        Notices.message(this, unread)
        if (!app.direct.busy && Settings.canDrawOverlays(this)) startActivity(Intent(this, DirectActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (lock != null) {
            app.direct.onMessage = null
            app.direct.close()
            app.soak.save()
        }
        lock?.release()
        lock = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "Direct"
        private const val TICK_MS = 5_000L

        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, AgentService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "start refused: " + e.javaClass.simpleName)
            }
        }

        fun stop(c: Context) { c.stopService(Intent(c, AgentService::class.java)) }
    }
}
