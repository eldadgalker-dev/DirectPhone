// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout

/** The screen of the regular Direct: nothing but the page. */
class DirectActivity : Activity() {
    lateinit var container: FrameLayout
        private set
    private var choice: ValueCallback<Array<Uri>>? = null

    /** the user is choosing a file; opening the page now would cancel it */
    val choosing: Boolean get() = choice != null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        container = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(11, 20, 27))
            setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                WindowInsets.CONSUMED
            }
        }
        setContentView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        window.setDecorFitsSystemWindows(false)
        app.enabled = true
        AgentService.start(this)
        app.direct.open()
        app.direct.attach(this)
        if (state == null) invitation(intent)
        if (!app.setUp) startActivity(Intent(this, AgentActivity::class.java))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        app.enabled = true
        invitation(intent)
    }

    private fun invitation(i: Intent) {
        val u = i.data ?: return
        if (i.action == Intent.ACTION_VIEW && !u.fragment.isNullOrEmpty() && Rules.isInvitation(u.scheme, u.encodedAuthority, u.path, u.fragment)) app.direct.openInvitation(u)
    }

    override fun onResume() {
        super.onResume()
        if (app.direct.stopped) {
            if (!app.enabled) { finish(); return }      // the user stopped the agent and came back with "back"
            AgentService.start(this)
            app.direct.open()
            app.direct.attach(this)
        }
        if (hasWindowFocus()) look()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) look()
    }

    /** a page that waits behind the lock of the phone, or under a dark screen, is not read yet */
    private fun look() {
        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked && getSystemService(PowerManager::class.java).isInteractive) app.direct.show(this)
    }

    override fun onStop() {
        app.direct.hide(this)
        super.onStop()
    }

    override fun onDestroy() {
        choice?.onReceiveValue(null)
        choice = null
        app.direct.detach(this)
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event)
        moveTaskToBack(true)
        return true
    }

    fun chooseFiles(params: WebChromeClient.FileChooserParams, callback: ValueCallback<Array<Uri>>): Boolean {
        choice?.onReceiveValue(null)
        choice = callback
        return try {
            val i = params.createIntent()
            if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            @Suppress("DEPRECATION") startActivityForResult(i, FILES)
            true
        } catch (e: android.content.ActivityNotFoundException) {
            choice = null
            false
        }
    }

    @Deprecated("the platform way without a library")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != FILES) return
        val c = choice ?: return
        choice = null
        val many = data?.clipData
        c.onReceiveValue(when {
            resultCode != RESULT_OK || data == null -> null
            many != null -> Array(many.itemCount) { many.getItemAt(it).uri }
            else -> data.data?.let { arrayOf(it) }
        })
    }

    companion object { private const val FILES = 1 }
}
