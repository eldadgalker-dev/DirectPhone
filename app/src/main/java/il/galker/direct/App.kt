// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.app.Application
import android.content.Context
import java.io.File

class App : Application() {
    /** main thread only */
    val direct by lazy { DirectPage(this) }
    val soak by lazy { SoakLog(File(noBackupFilesDir, "soak")) }
    private val prefs by lazy { getSharedPreferences("agent", MODE_PRIVATE) }

    /** the user stopped the agent: it does not start by itself until Direct is opened again */
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    var setUp: Boolean
        get() = prefs.getBoolean("setUp", false)
        set(v) = prefs.edit().putBoolean("setUp", v).apply()

    /** the system shows its own question once; later only its settings screen helps */
    var askedNotices: Boolean
        get() = prefs.getBoolean("askedNotices", false)
        set(v) = prefs.edit().putBoolean("askedNotices", v).apply()

    /** the room slot of the page that was open last */
    var slot: Int
        get() = prefs.getInt("slot", 1)
        set(v) = prefs.edit().putInt("slot", v).apply()

    /** the version the user was already told about */
    var toldVersion: Int
        get() = prefs.getInt("toldVersion", 0)
        set(v) = prefs.edit().putInt("toldVersion", v).apply()

    override fun onCreate() {
        super.onCreate()
        Notices.channels(this)
    }
}

val Context.app: App get() = applicationContext as App
