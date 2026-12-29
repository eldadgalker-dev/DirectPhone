// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText

/**
 * The one instance of the regular Direct page, from its regular address. It runs without a window and is moved into the screen when the user
 * opens Direct, so the member of the room, the history and the unread messages are the same ones. Main thread only.
 * The page gets no interface of the app: no bridge, no key and no screen besides its own.
 */
class DirectPage(private val app: App) {
    private val main = Handler(Looper.getMainLooper())
    private val context = MutableContextWrapper(app)
    private val saver = FileSaver(app)
    private var web: WebView? = null
    private var screen: DirectActivity? = null
    private var visible = false
    private var unread = 0
    private var probedAt = 0L
    private var unanswered = 0
    private var dialog: AlertDialog? = null
    private var upAt = 0L

    var onMessage: ((Int) -> Unit)? = null

    /** connected participants, the last known number */
    var connected = 0
        private set

    val alive: Boolean get() = web != null && upAt != 0L && SystemClock.elapsedRealtime() - upAt < SILENT_MS

    /** the user is in the middle of choosing a file for the page */
    val busy: Boolean get() = screen?.choosing == true

    val stopped: Boolean get() = web == null

    fun open() { if (web == null) rebuild() }

    fun close() {
        main.removeCallbacksAndMessages(null)
        dialog?.cancel()
        saver.stop()
        web?.let { w -> web = null; (w.parent as? ViewGroup)?.removeView(w); w.stopLoading(); w.destroy() }
        connected = 0
        unread = 0
        upAt = 0
    }

    /** the page asks the user by itself before it leaves a room for another one */
    fun openInvitation(link: Uri) {
        val w = web
        if (w == null) { build(link.toString()); return }
        var done = false
        val go = { if (!done && w === web) { done = true; build(link.toString()) } }
        w.evaluateJavascript(Page.SAVE) { go() }
        main.postDelayed({ go() }, 2_000)      // a page that does not answer is replaced anyway
    }

    private fun rebuild() = build(if (app.slot > 1) Page.URL + "?s=" + app.slot else Page.URL)

    private fun online(): Boolean {
        val m = app.getSystemService(ConnectivityManager::class.java)
        return m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun build(url: String) {
        close()
        val w = WebView(context)
        web = w
        w.setBackgroundColor(Color.rgb(11, 20, 27))
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)      // links to other sites arrive in onCreateWindow
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = if (online()) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
        w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        w.webViewClient = client
        w.webChromeClient = chrome
        w.setDownloadListener { address, _, _, _, _ -> if (Rules.isKeptFile(address)) saver.save(w, address) }
        w.layout(0, 0, 412, 892)
        unanswered = 0
        probedAt = SystemClock.elapsedRealtime()
        w.loadUrl(url)
        val s = screen
        if (s != null) attach(s) else w.onPause()
        if (visible) w.onResume() else w.onPause()
    }

    // ---- the screen

    fun attach(a: DirectActivity) {
        screen = a
        val w = web ?: return
        context.baseContext = a
        (w.parent as? ViewGroup)?.removeView(w)
        a.container.addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** the user looks at the page: it counts as read from here on */
    fun show(a: DirectActivity) {
        if (visible || screen !== a) return
        visible = true
        Notices.clearMessage(app)
        web?.let { it.evaluateJavascript(Page.SHOW, null); it.onResume(); it.requestFocus() }
    }

    fun hide(a: DirectActivity) {
        if (screen !== a) return
        visible = false
        dialog?.cancel()
        web?.onPause()
    }

    fun detach(a: DirectActivity) {
        if (screen !== a) return
        hide(a)
        a.container.removeAllViews()
        screen = null
        context.baseContext = app
    }

    // ---- what the page tells

    private fun count(now: Int) {
        val opens = Rules.opens(unread, now, visible)
        unread = now
        if (opens) onMessage?.invoke(now)
    }

    /** called every few seconds: asks the page every half minute and replaces a page that does not answer or did not come up */
    fun watch() {
        val w = web ?: return
        val now = SystemClock.elapsedRealtime()
        if (dialog != null || now - probedAt < PROBE_MS) return      // a question to the user holds the scripts of the page
        if (unanswered >= MAX_UNANSWERED) { rebuild(); return }      // counted in questions, not in time: a phone that slept did not ask
        unanswered++
        probedAt = now
        w.evaluateJavascript(Page.PREPARE, null)
        w.evaluateJavascript(Page.PROBE) { answer ->
            if (w !== web) return@evaluateJavascript
            val p = Rules.probe(answer) ?: return@evaluateJavascript      // a page that is not up counts as silent
            unanswered = 0
            upAt = SystemClock.elapsedRealtime()
            connected = p.first
            count(p.second)
        }
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (!request.isForMainFrame || Rules.isPage(u.scheme, u.encodedAuthority, u.path)) return false
            if (request.hasGesture()) outside(u)
            return true
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view !== web) return
            app.slot = Rules.slot(url)
            view.evaluateJavascript(Page.PREPARE, null)
            probedAt = SystemClock.elapsedRealtime() - PROBE_MS + 5_000      // the first question soon after the load
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === web) {
                close()
                main.postDelayed({ if (web == null) rebuild() }, 3_000)
            } else view.destroy()
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) { if (view === web) count(Rules.unread(title)) }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) =
            ask(message, result) { setPositiveButton(R.string.ok) { _, _ -> result.confirm() } }

        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) = ask(message, result) {
            setPositiveButton(R.string.ok) { _, _ -> result.confirm() }
            setNegativeButton(R.string.cancel) { _, _ -> result.cancel() }
        }

        override fun onJsPrompt(view: WebView, url: String, message: String, value: String?, result: JsPromptResult) = ask(message, result) {
            val text = EditText(context).apply { setText(value) }
            setView(text)
            setPositiveButton(R.string.ok) { _, _ -> result.confirm(text.text.toString()) }
            setNegativeButton(R.string.cancel) { _, _ -> result.cancel() }
        }

        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult) = true.also { result.confirm() }

        /** without the user in front of the page a question is answered with no */
        private fun ask(message: String, result: JsResult, buttons: AlertDialog.Builder.() -> Unit): Boolean {
            val a = screen
            if (a == null || !visible || a.isFinishing) result.cancel()
            else AlertDialog.Builder(a).setMessage(message).setOnCancelListener { result.cancel() }.setOnDismissListener { dialog = null }.apply(buttons).show().also { dialog = it }
            return true
        }

        /** a link that wants a window: another room opens here, everything else in the browser of the phone */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || !visible) return false
            val probe = WebView(app)
            probe.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    val room = Rules.isInvitation(u.scheme, u.encodedAuthority, u.path, u.fragment)
                    if (!room) outside(u)
                    main.post { v.destroy(); if (room) openInvitation(u) }      // a new load: a change of the part after # alone does not load the page
                    return true
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = probe
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val a = screen ?: return false
            return a.chooseFiles(params, callback)
        }

        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onConsoleMessage(message: ConsoleMessage) = true      // nothing of the page reaches the system log
    }

    private fun outside(u: Uri) {
        val a = screen ?: return
        if (!visible || u.scheme !in setOf("https", "http", "mailto", "tel", "sms", "whatsapp", "tg")) return
        try {
            a.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) { }
    }

    companion object {
        private const val PROBE_MS = 30_000L
        private const val MAX_UNANSWERED = 3
        private const val SILENT_MS = 100_000L
    }
}
