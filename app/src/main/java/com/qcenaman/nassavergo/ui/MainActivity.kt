package com.qcenaman.nassavergo.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import com.qcenaman.nassavergo.Account
import com.qcenaman.nassavergo.core.Go
import java.util.concurrent.Executors

/** NasSaver's own page with the saved login, plus the phone's extras: downloads, sending links, full-screen video. */
class MainActivity : Activity() {
    private lateinit var account: Account
    private lateinit var web: WebView
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var base: String? = null
    private var files: ValueCallback<Array<Uri>>? = null
    private var full: View? = null
    private var fullDone: WebChromeClient.CustomViewCallback? = null
    private var authTries = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        account = Account(this)
        if (!account.ready) return openSetup(null)
        web = WebView(this).apply { setBackgroundColor(Ui.BG) }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Ui.BG)
            addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
            clearOfSystemBars()
        }
        setContentView(root)
        setUp(web)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        connect()
    }

    override fun onResume() {
        super.onResume()
        val b = base ?: return
        // Home and away use different addresses: when the one in use stopped answering, find the other.
        io.execute { if (!account.client().answers(b)) runOnUiThread { connect() } }
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        io.shutdown()
        super.onDestroy()
    }

    private fun connect() {
        io.execute {
            val found = runCatching { account.reach().second }
            runOnUiThread {
                found.onSuccess {
                    base = it
                    authTries = 0
                    web.loadUrl("$it/")
                }.onFailure { problem(it.message ?: "NasSaver doesn't answer") }
            }
        }
    }

    private fun problem(msg: String) {
        base = null
        web.loadDataWithBaseURL(null, problemPage(msg), "text/html", "utf-8", null)
    }

    private fun openSetup(msg: String?) {
        startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_NOTE, msg))
        finish()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUp(w: WebView) {
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
        }
        w.addJavascriptInterface(Bridge(), "NasSaverApp")
        w.webViewClient = Pages()
        w.webChromeClient = Chrome()
        w.setDownloadListener { url, _, disposition, _, _ -> download(url, disposition) }
    }

    private fun back() {
        if (full != null) return leaveFull()
        // The page closes its own preview, dialog or menu first.
        web.evaluateJavascript("typeof appBack === 'function' && appBack()") { closed ->
            when {
                closed == "true" -> Unit
                web.canGoBack() -> web.goBack()
                else -> finish()
            }
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() = back()

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request != PICK) return super.onActivityResult(request, result, data)
        val picked = data?.takeIf { result == RESULT_OK }?.let { d ->
            d.clipData?.let { clip -> Array(clip.itemCount) { clip.getItemAt(it).uri } } ?: d.data?.let { arrayOf(it) }
        }
        files?.onReceiveValue(picked)
        files = null
    }

    private fun download(url: String, disposition: String?) {
        val name = Go.downloadName(disposition, url)
        val req = DownloadManager.Request(Uri.parse(url))
            .addRequestHeader("Authorization", account.auth())
            .setTitle(name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        getSystemService(DownloadManager::class.java).enqueue(req)
        Toast.makeText(this, "Downloading $name", Toast.LENGTH_SHORT).show()
    }

    private fun enterFull(view: View, done: WebChromeClient.CustomViewCallback) {
        leaveFull()
        full = view
        fullDone = done
        (window.decorView as ViewGroup).addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun leaveFull() {
        val v = full ?: return
        (window.decorView as ViewGroup).removeView(v)
        full = null
        fullDone?.onCustomViewHidden()
        fullDone = null
        window.insetsController?.show(WindowInsets.Type.systemBars())
    }

    private inner class Pages : WebViewClient() {
        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
            if (authTries++ < 2) {
                handler.proceed(account.user, account.password.orEmpty())
            } else {
                handler.cancel()
                openSetup("NasSaver refused the saved login. Check the username and password.")
            }
        }

        // Only NasSaver opens inside the app; any other link goes to the browser.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val home = base?.let(Uri::parse) ?: return false
            if (request.url.scheme == home.scheme && request.url.authority == home.authority) return false
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
            return true
        }

        override fun onPageFinished(view: WebView, url: String) {
            authTries = 0
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && base != null) {
                account.current = null
                problem("Lost NasSaver: ${error.description}")
            }
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            files?.onReceiveValue(null)
            files = callback
            val pick = Intent(Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            // No file picker on the phone: tell the page nothing was picked.
            return runCatching { startActivityForResult(Intent.createChooser(pick, "Upload to NasSaver"), PICK) }
                .onFailure { files = null }
                .isSuccess
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) = enterFull(view, callback)

        override fun onHideCustomView() = leaveFull()
    }

    /** What NasSaver's page can ask of the phone (as window.NasSaverApp). */
    private inner class Bridge {
        @JavascriptInterface
        fun share(text: String) = runOnUiThread {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, "Send link"))
        }

        @JavascriptInterface
        fun retry() = runOnUiThread { connect() }

        @JavascriptInterface
        fun settings() = runOnUiThread { openSetup(null) }

        @JavascriptInterface
        fun tailscale() = runOnUiThread {
            val open = packageManager.getLaunchIntentForPackage(TAILSCALE)
            if (open != null) startActivity(open) else Toast.makeText(this@MainActivity, "Tailscale isn't installed", Toast.LENGTH_LONG).show()
        }
    }

    private fun problemPage(msg: String) = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<body style="margin:0;background:#0f1115;color:#e5e7eb;font:16px/1.5 system-ui,sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center">
<div style="padding:24px;max-width:420px;text-align:center"><h2>Can't reach NasSaver</h2><p style="color:#9ca3af">${esc(msg)}</p>
<p style="color:#9ca3af">At home, check the Wi-Fi. Away, check that Tailscale is on.</p>
<p><button onclick="NasSaverApp.retry()" style="$BUTTON;background:#2563eb;color:#fff">Try again</button></p>
<p><button onclick="NasSaverApp.tailscale()" style="$BUTTON;background:transparent;color:#e5e7eb">Open Tailscale</button></p>
<p><button onclick="NasSaverApp.settings()" style="$BUTTON;background:transparent;color:#e5e7eb">Login and addresses</button></p></div>"""

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val PICK = 7
        private const val TAILSCALE = "com.tailscale.ipn"
        private const val BUTTON = "font:inherit;padding:10px 20px;border:1px solid #2563eb;border-radius:8px"
    }
}
