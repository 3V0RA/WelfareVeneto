package io.github.evora.welfareveneto

import android.app.Activity
import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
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
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.widget.Toast
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import org.json.JSONObject

class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null
    private var clearHistoryOnLoad = false
    private var smsReceiverRegistered = false
    private var otpListenStartedAt = 0L
    private var pendingOtp: String? = null
    private lateinit var extBar: View
    private lateinit var extHost: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Ui.edgeToEdge(this, findViewById(R.id.root))

        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)
        extBar = findViewById(R.id.ext_bar)
        extHost = findViewById(R.id.ext_host)
        findViewById<View>(R.id.ext_close).setOnClickListener { web.loadUrl(Api.SITE + "/") }

        findViewById<View>(R.id.tab_portal).setOnClickListener {
            val host = Uri.parse(web.url ?: "").host
            if (isPortal(host)) web.evaluateJavascript("window.scrollTo({top:0,behavior:'smooth'})", null)
            else web.loadUrl(Api.SITE + "/")
        }
        findViewById<View>(R.id.tab_catalog).setOnClickListener { startActivity(Intent(this, CatalogActivity::class.java)) }
        findViewById<View>(R.id.tab_balance).setOnClickListener { startActivity(Intent(this, BalanceActivity::class.java)) }

        Notifier.createChannels(this)
        Sync.schedulePeriodic(this)
        setupWebView()

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(startUrl(intent))

        if (!Store.disclaimerAccepted(this)) showDisclaimer() else askNotificationPermission()
    }

    private fun startUrl(i: Intent?): String {
        val data = i?.data
        return if (data != null && data.scheme == "https" && isPortal(data.host)) data.toString() else Api.SITE + "/"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LOGGED_OUT, false)) {
            // Dopo "Esci": svuota cache e cronologia e torna al login.
            web.clearCache(true)
            clearHistoryOnLoad = true
            web.loadUrl(Api.SITE + "/")
            return
        }
        intent.data?.let { if (it.scheme == "https" && isPortal(it.host)) web.loadUrl(it.toString()) }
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
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            saveFormData = false
            // Prestazioni: usa la cache normalmente e prepara in anticipo le parti
            // della pagina fuori schermo, per uno scorrimento più fluido.
            cacheMode = WebSettings.LOAD_DEFAULT
            offscreenPreRaster = true
        }
        Store.setUserAgent(this, web.settings.userAgentString)
        // Il motore della pagina ha priorità alta anche quando l'app è in primo piano con altre finestre.
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        installDownloadBridge()

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handleUrl(request.url)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
                updateExternalBar(url)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                updateExternalBar(url)
                onUrlChanged(url)
                if (clearHistoryOnLoad) {
                    clearHistoryOnLoad = false
                    view.clearHistory()
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.INVISIBLE
                onUrlChanged(url)
                CookieManager.getInstance().flush()
                Sync.refreshSoon(this@MainActivity)
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                val v = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
                if (progress.visibility != v) progress.visibility = v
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
                url.startsWith("blob:") -> if (isPortal(Uri.parse(web.url ?: "").host)) {
                    web.evaluateJavascript(blobJs(url, name), null)
                } else {
                    toast("Download non consentito fuori dal portale")
                }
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
                r.onloadend = function(){ WVBridge.postMessage(JSON.stringify({d: r.result, n: $n})); };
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

    /**
     * Ponte per i file generati dalla pagina (buoni PDF): accetta messaggi solo
     * dalla pagina principale del portale (sottodomini di welfare.it), mai da siti esterni o iframe.
     */
    private fun installDownloadBridge() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(
            web, "WVBridge", setOf("https://*.welfare.it"),
            object : WebViewCompat.WebMessageListener {
                override fun onPostMessage(
                    view: WebView, message: WebMessageCompat, sourceOrigin: Uri,
                    isMainFrame: Boolean, replyProxy: JavaScriptReplyProxy
                ) {
                    if (!isMainFrame || sourceOrigin.scheme != "https" || !isPortal(sourceOrigin.host)) return
                    val data = message.data ?: return
                    try {
                        val o = JSONObject(data)
                        saveDataUrl(o.getString("d"), o.getString("n"))
                    } catch (e: Exception) {
                        toast("Download non riuscito")
                    }
                }
            }
        )
    }

    // ---- OTP automatico via SMS (SMS User Consent di Google) ----

    private fun onUrlChanged(url: String?) {
        val uri = url?.let { Uri.parse(it) } ?: return
        if (!isPortal(uri.host)) return
        val path = uri.path ?: ""
        if (path.startsWith("/login") || path.startsWith("/otp-auth")) startOtpListener()
        if (path.startsWith("/otp-auth")) pendingOtp?.let { fillOtp(it, 0) }
    }

    /** Ascolta il prossimo SMS con un codice (per 5 minuti). Non legge altri messaggi. */
    private fun startOtpListener() {
        val now = System.currentTimeMillis()
        if (now - otpListenStartedAt < 60_000L) return
        otpListenStartedAt = now
        try {
            if (!smsReceiverRegistered) {
                val filter = IntentFilter(SmsRetriever.SMS_RETRIEVED_ACTION)
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(smsReceiver, filter, SmsRetriever.SEND_PERMISSION, null, Context.RECEIVER_EXPORTED)
                } else {
                    registerReceiver(smsReceiver, filter, SmsRetriever.SEND_PERMISSION, null)
                }
                smsReceiverRegistered = true
            }
            SmsRetriever.getClient(this).startSmsUserConsent(null)
        } catch (e: Exception) {
            // Senza Google Play services il codice si inserisce a mano, come sul sito.
        }
    }

    private val smsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != SmsRetriever.SMS_RETRIEVED_ACTION) return
            val extras = intent.extras ?: return
            val status = extras.get(SmsRetriever.EXTRA_STATUS) as? Status ?: return
            if (status.statusCode != CommonStatusCodes.SUCCESS) return
            val consent = extras.get(SmsRetriever.EXTRA_CONSENT_INTENT) as? Intent ?: return
            // Apre solo la finestra di consenso di Google Play services, senza permessi su file.
            val target = consent.resolveActivity(packageManager)
            val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            if (target?.packageName != "com.google.android.gms" || (consent.flags and grants) != 0) return
            try {
                startActivityForResult(consent, REQ_SMS)
            } catch (e: Exception) {
            }
        }
    }

    private fun extractOtp(message: String): String? =
        Regex("(?<!\\d)(\\d{6})(?!\\d)").find(message)?.groupValues?.get(1)
            ?: Regex("(?<!\\d)(\\d{4,8})(?!\\d)").find(message)?.groupValues?.get(1)

    /** Inserisce il codice nelle caselle del sito e conferma. Riprova finché la pagina è pronta. */
    private fun fillOtp(code: String, attempt: Int) {
        val uri = Uri.parse(web.url ?: "")
        if (!isPortal(uri.host) || uri.path?.startsWith("/otp-auth") != true) {
            pendingOtp = code // lo inserisce appena si arriva alla pagina del codice
            return
        }
        val js = """
            (function(code){
              var inputs = Array.prototype.slice.call(document.querySelectorAll('input[autocomplete="one-time-code"], input[data-testid="otp-input"]'));
              if (!inputs.length) return 'wait';
              var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
              var first = inputs[0];
              first.focus();
              setter.call(first, code);
              first.dispatchEvent(new Event('input', { bubbles: true }));
              setTimeout(function(){
                var form = first.closest('form');
                var btn = form && form.querySelector('button[type="submit"]:not([disabled])');
                if (btn) btn.click();
              }, 500);
              return 'ok';
            })(${JSONObject.quote(code)})
        """.trimIndent()
        web.evaluateJavascript(js) { result ->
            if (result?.contains("ok") == true) {
                pendingOtp = null
                toast("Codice inserito")
            } else if (attempt < 15) {
                web.postDelayed({ fillOtp(code, attempt + 1) }, 400)
            }
        }
    }

    override fun onDestroy() {
        if (smsReceiverRegistered) {
            try { unregisterReceiver(smsReceiver) } catch (e: Exception) {}
            smsReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun isPortal(host: String?): Boolean =
        host != null && (host == "welfare.it" || host.endsWith(".welfare.it"))

    /** Fuori dal portale mostra sempre il dominio reale, così una pagina falsa non passa inosservata. */
    private fun updateExternalBar(url: String?) {
        val uri = url?.let { Uri.parse(it) } ?: return
        val host = uri.host ?: return
        if (isPortal(host)) {
            extBar.visibility = View.GONE
        } else {
            val lock = if (uri.scheme == "https") "🔒" else "⚠️"
            extHost.text = "$lock $host · sito esterno"
            extBar.visibility = View.VISIBLE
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
        if (scheme == "http") {
            // Mai connessioni non cifrate: passa sempre a HTTPS.
            web.loadUrl(uri.buildUpon().scheme("https").build().toString())
            return true
        }
        if (scheme == "https" || scheme == "about" || scheme == "blob" || scheme == "data") return false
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
        if (requestCode == REQ_SMS) {
            if (resultCode == RESULT_OK) {
                val msg = data?.getStringExtra(SmsRetriever.EXTRA_SMS_MESSAGE) ?: return
                extractOtp(msg)?.let { fillOtp(it, 0) }
            }
            return
        }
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
        const val EXTRA_LOGGED_OUT = "logged_out"
        private const val REQ_NOTIF = 1
        private const val REQ_LOC = 2
        private const val REQ_FILE = 3
        private const val REQ_SMS = 4
    }
}
