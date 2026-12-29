// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Updates of the app, by the rule of the other apps: the latest Release of the repository, checked by the hash in version.json before the
 * system installer gets it. The installer asks the user, and it refuses a file that is signed with another key.
 */
object Updater {
    const val APK = "Direct.apk"
    private const val MAX_BYTES = 100L * 1024 * 1024
    private val main = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)
    @Volatile private var lastAttempt = 0L
    @Volatile private var lastFailed = false
    @Volatile var available: RemoteVersion? = null
        private set

    /** what the screen shows while an update runs or after it failed, 0 when there is nothing to say */
    @Volatile var message = 0

    /** the installer's question, opened by the screen of the agent: from the background the system may drop it without a word */
    @Volatile var question: Intent? = null

    private fun online(c: Context): Boolean {
        val m = c.getSystemService(ConnectivityManager::class.java)
        return m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun poll(app: App, interval: Long) {
        if (BuildConfig.RELEASE_URL.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        if (!VersionSchedule.due(now, lastAttempt, lastFailed, interval, true) || !online(app)) return
        if (!busy.compareAndSet(false, true)) return
        lastAttempt = now
        Thread {
            try {
                val v = RemoteVersion.parse(get("version.json") { i ->
                    val b = ByteArray(4096)      // read by hand: readNBytes is not in Android 11 and 12
                    var n = 0
                    while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) break; n += k }
                    String(b, 0, n)
                }) ?: throw IOException("version.json")
                lastFailed = false
                available = v.takeIf { it.code > BuildConfig.VERSION_CODE }
                if (available != null && app.toldVersion < v.code) { app.toldVersion = v.code; Notices.version(app, v.name) }
            } catch (e: IOException) {
                lastFailed = true
            } finally {
                busy.set(false)
            }
        }.start()
    }

    private fun <T> get(name: String, read: (java.io.InputStream) -> T): T {
        val c = URL("${BuildConfig.RELEASE_URL}/$name").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.use(read)
        } finally {
            c.disconnect()
        }
    }

    fun install(app: App, v: RemoteVersion) {
        if (!busy.compareAndSet(false, true)) return
        message = R.string.update_loading
        Thread {
            val installer = app.packageManager.packageInstaller
            var id = -1
            try {
                id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(app.packageName) })
                installer.openSession(id).use { s ->
                    val md = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    s.openWrite("app", 0, -1).use { out ->
                        get(APK) { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total > MAX_BYTES) throw IOException("size")
                                md.update(buffer, 0, n)
                                out.write(buffer, 0, n)
                            }
                        }
                        s.fsync(out)
                    }
                    if (md.digest().joinToString("") { "%02x".format(it) } != v.sha256) throw IOException("hash")
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    s.commit(PendingIntent.getBroadcast(app, 0, Intent(app, InstallReceiver::class.java), flags).intentSender)
                }
            } catch (e: Exception) {      // the installer throws several kinds; the installed version stays
                if (id >= 0) try { installer.abandonSession(id) } catch (x: Exception) { }
                failed()
            } finally {
                busy.set(false)
            }
        }.start()
    }

    fun failed() {
        message = R.string.update_failed
        main.postDelayed({ message = 0 }, 8_000)
    }
}

/** The answer of the system installer; the first one asks to show its question to the user. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Updater.message = 0
                @Suppress("DEPRECATION")
                Updater.question = intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.message = 0
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.message = 0      // the user said no
            else -> Updater.failed()
        }
    }
}
