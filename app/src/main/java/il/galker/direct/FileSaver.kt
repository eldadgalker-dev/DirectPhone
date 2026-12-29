// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.WebView
import android.widget.Toast
import java.io.IOException
import java.io.OutputStream

/** Saves a file that the page received to the Downloads folder. The page holds it in memory only, so it is read from there in parts. */
class FileSaver(private val app: App) {
    private val main = Handler(Looper.getMainLooper())
    private var file: Uri? = null
    private var out: OutputStream? = null

    fun save(web: WebView, url: String) {
        if (file != null) { say(R.string.file_busy); return }
        web.evaluateJavascript(Page.NAME.replace("%URL%", url)) { name ->
            web.evaluateJavascript(Page.SIZE.replace("%URL%", url)) { size ->
                val bytes = size.toLongOrNull() ?: -1
                if (bytes < 0 || file != null) { say(R.string.file_failed); return@evaluateJavascript }
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, Rules.fileName(string(name)))
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val u = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("no file")
                    file = u
                    out = app.contentResolver.openOutputStream(u) ?: throw IOException("no stream")
                    part(web, url, 0, bytes)
                } catch (e: Exception) {      // the storage of the phone answers with many kinds of exceptions
                    fail()
                }
            }
        }
    }

    private fun part(web: WebView, url: String, at: Long, size: Long) {
        if (at >= size) { done(); return }
        web.evaluateJavascript(Page.PART.replace("%URL%", url).replace("%AT%", at.toString()), null)
        take(web, url, at, size, 0)
    }

    private fun take(web: WebView, url: String, at: Long, size: Long, tries: Int) {
        main.postDelayed({
            web.evaluateJavascript(Page.TAKE) { answer ->
                val o = out ?: return@evaluateJavascript
                val text = string(answer)
                if (text.isEmpty()) {
                    if (tries < 400) take(web, url, at, size, tries + 1) else fail()
                    return@evaluateJavascript
                }
                try {
                    val b = Base64.decode(text, Base64.DEFAULT)
                    if (b.size.toLong() != minOf(Page.PART_BYTES.toLong(), size - at)) throw IOException("part")
                    o.write(b)
                    part(web, url, at + b.size, size)
                } catch (e: Exception) {
                    fail()
                }
            }
        }, 25)
    }

    private fun done() {
        try {
            out?.close()
            app.contentResolver.update(file!!, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            file = null
            out = null
            say(R.string.file_saved)
        } catch (e: Exception) {
            fail()
        }
    }

    private fun fail() {
        val had = file
        stop()
        if (had != null) try { app.contentResolver.delete(had, null, null) } catch (e: Exception) { }
        say(R.string.file_failed)
    }

    /** the page is gone; an unfinished file stays marked as pending and the system removes it */
    fun stop() {
        main.removeCallbacksAndMessages(null)
        try { out?.close() } catch (e: IOException) { }
        out = null
        file = null
    }

    private fun string(json: String?): String = try { org.json.JSONTokener(json ?: "").nextValue() as? String ?: "" } catch (e: org.json.JSONException) { "" }

    private fun say(text: Int) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
}
