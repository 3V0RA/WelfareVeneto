package io.github.evora.welfareveneto

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.Toast
import org.json.JSONObject

class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Ui.edgeToEdge(this, findViewById(R.id.root))

        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)

        val fab = findViewById<View>(R.id.fab)
        fab.setOnClickListener { startActivity(Intent(this, BalanceActivity::class.java)) }
        fab.setOnLongClickListener {
            fab.visibility = View.GONE
            toast("Pulsante nascosto fino alla prossima apertura")
            true
        }

        Notifier.createChannels(this)
        Sync.schedulePeriodic(this)
        setupWebView()

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(startUrl(intent))

        if (!Store.disclaimerAccepted(this)) showDisclaimer() else askNotificationPermission()
    }

    private fun startUrl(i: Intent?): String {
        val data = i?.data
        return if (data != null && data.host?.endsWith("welfare.it") == true) data.toString() else Api.SITE + "/"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { if (it.host?.endsWith("welfare.it") == true) web.loadUrl(it.toString()) }
    }

    private fun showDisclaimer() {
        AlertDialog.Builder(this)
            .setTitle(R.string.disclaimer_title)
            .setMessage(R.string.disclaimer_text)
            .setCancelable(false)
            .setPositiveButton(R.string.disclaimer_ok) { _, _ ->
                Store.setDisclaimerAccepted(this)
                askNotificationPermission()
            }
            .show()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setGeolocationEnabled(true)
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        Store.setUserAgent(this, web.settings.userAgentString)
        web.addJavascriptInterface(DownloadBridge(), "WVBridge")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handleUrl(request.url)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                CookieManager.getInstance().flush()
                Sync.refreshSoon(this@MainActivity)
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String, callback: GeolocationPermissions.Callback
            ) {
                if (hasLocation()) {
                    callback.invoke(origin, true, false)
                } else {
                    geoOrigin = origin
                    geoCallback = callback
                    requestPermissions(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ), REQ_LOC
                    )
                }
            }

            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    startActivityForResult(params.createIntent(), REQ_FILE)
                    true
                } catch (e: ActivityNotFoundException) {
                    fileCallback = null
                    false
                }
            }
        }

        web.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            when {
                url.startsWith("blob:") -> web.evaluateJavascript(blobJs(url, name), null)
                url.startsWith("data:") -> saveDataUrl(url, name)
                else -> enqueueDownload(url, userAgent, mimeType, name)
            }
        }
    }

    /** I file creati dalla pagina (blob:) non si possono scaricare direttamente: li passo all'app. */
    private fun blobJs(url: String, name: String): String {
        val u = JSONObject.quote(url)
        val n = JSONObject.quote(name)
        return """
            (function(){
              var x = new XMLHttpRequest();
              x.open('GET', $u, true);
              x.responseType = 'blob';
              x.onload = function(){
                var r = new FileReader();
                r.onloadend = function(){ WVBridge.saveDataUrl(r.result, $n); };
                r.readAsDataURL(x.response);
              };
              x.send();
            })();
        """.trimIndent()
    }

    private fun saveDataUrl(dataUrl: String, name: String) {
        try {
            val saved = Files.saveDataUrl(this, dataUrl, name)
            toast("Salvato in Download: ${saved.name}")
            Files.open(this, saved)
        } catch (e: Exception) {
            toast("Download non riuscito")
        }
    }

    inner class DownloadBridge {
        @JavascriptInterface
        fun saveDataUrl(dataUrl: String, name: String) {
            runOnUiThread { this@MainActivity.saveDataUrl(dataUrl, name) }
        }
    }

    private fun enqueueDownload(url: String, userAgent: String?, mimeType: String?, name: String) {
        try {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                userAgent?.let { addRequestHeader("User-Agent", it) }
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                if (Build.VERSION.SDK_INT >= 29) {
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "WelfareVeneto/$name")
                } else {
                    setDestinationInExternalFilesDir(this@MainActivity, Environment.DIRECTORY_DOWNLOADS, name)
                }
            }
            getSystemService(DownloadManager::class.java).enqueue(req)
            toast("Download avviato: $name")
        } catch (e: Exception) {
            openExternal(Uri.parse(url))
        }
    }

    /** Pagine web: dentro l'app. Telefono, email, mappe, app esterne: fuori. */
    private fun handleUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob" || scheme == "data") return false
        if (scheme == "intent") {
            try {
                val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
                try {
                    startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    intent.getStringExtra("browser_fallback_url")?.let { web.loadUrl(it) }
                }
            } catch (e: Exception) {
                toast("Link non supportato")
            }
            return true
        }
        openExternal(uri)
        return true
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            toast("Nessuna app per aprire questo link")
        }
    }

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOC) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            geoOrigin?.let { geoCallback?.invoke(it, granted, false) }
            geoCallback = null
            geoOrigin = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        Sync.refreshSoon(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack()
        else super.onBackPressed()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_NOTIF = 1
        private const val REQ_LOC = 2
        private const val REQ_FILE = 3
    }
}
