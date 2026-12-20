package com.nuvio.play

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.security.SecureRandom

/**
 * APK = o proprio aplicativo do site, sem tela diferente.
 * A casca Android so trava a orientacao horizontal, guarda o
 * mesmo MAC ativado, entrega voltar/arquivo/tela cheia ao site
 * e mantem a tela acordada. Entrada, menus, canais, filmes,
 * series, gestos e player sao exatamente os do site/MSX.
 */
class SiteActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    // Area do dono/revendedor no celular: em pe automatico;
    // cliente sempre horizontal travado (dono, 2026-12-19).
    private var panelPortrait = false
    // YouTube/Spotify dentro da area do Nuvio Play (dono,
    // 2026-12-20): segunda WebView interna sobre o app.
    // Nunca ACTION_VIEW para youtube/spotify: o Android nao
    // entrega ao aplicativo instalado nem ao navegador.
    private var officialWeb: WebView? = null
    private var officialPanel: LinearLayout? = null
    private var officialTitle: TextView? = null

    inner class OfficialAppsBridge {
        @JavascriptInterface
        fun open(id: String): Boolean {
            val clean = id.lowercase()
            if (clean != "youtube" && clean != "spotify") {
                return false
            }
            runOnUiThread { openOfficialInternal(clean) }
            return true
        }

        @JavascriptInterface
        fun close() {
            runOnUiThread { closeOfficialInternal() }
        }
    }

    private fun officialUrl(id: String): String =
        if (id == "youtube") "https://www.youtube.com/"
        else "https://open.spotify.com/"

    private fun isOfficialHost(host: String?): Boolean {
        val h = (host ?: "").lowercase()
        return h == "youtube.com" || h.endsWith(".youtube.com") ||
            h == "youtu.be" || h == "spotify.com" ||
            h.endsWith(".spotify.com")
    }

    private fun configureOfficialWeb(view: WebView) {
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode =
            WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.textZoom = 100
        // Sem marcador de WebView/app: e a pagina oficial
        // rodando na area interna, nao um cliente proprio.
        settings.userAgentString = settings.userAgentString
            .replace("; wv", "")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance()
            .setAcceptThirdPartyCookies(view, true)
        view.setBackgroundColor(Color.parseColor("#04122E"))
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                val scheme = (uri.scheme ?: "").lowercase()
                if (scheme == "http" || scheme == "https") {
                    // Tudo fica dentro da area interna,
                    // inclusive login oficial e links da
                    // pagina. Nada vira Intent externo.
                    return false
                }
                if (scheme == "intent") {
                    // Pagina oficial tentando chamar o app
                    // instalado: usa so o fallback https
                    // oficial, dentro da mesma WebView.
                    val fallback = try {
                        Intent.parseUri(uri.toString(), 0)
                            .getStringExtra(
                                "browser_fallback_url")
                    } catch (e: Exception) { null }
                    val fallbackUri = fallback?.let {
                        try { Uri.parse(it) }
                        catch (e: Exception) { null }
                    }
                    if (fallbackUri != null &&
                        (fallbackUri.scheme == "https" ||
                         fallbackUri.scheme == "http") &&
                        isOfficialHost(fallbackUri.host)) {
                        view.loadUrl(fallbackUri.toString())
                    }
                    return true
                }
                // spotify:, youtube:, market:, tel: etc.:
                // bloqueado para nao sair do Nuvio Play.
                return true
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest,
                error: WebResourceError
            ) {
                // Erro de sub-recurso nao derruba a area;
                // pagina principal mostra a reserva do
                // proprio site oficial quando houver.
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(
                view: View, callback: CustomViewCallback
            ) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                officialPanel?.visibility = View.GONE
                web.visibility = View.GONE
            }

            override fun onHideCustomView() {
                customView?.let { root.removeView(it) }
                customView = null
                customCallback?.onCustomViewHidden()
                customCallback = null
                officialPanel?.visibility = View.VISIBLE
                officialWeb?.requestFocus()
            }

            override fun onPermissionRequest(
                request: PermissionRequest
            ) {
                // Sem microfone/camera para site oficial.
                request.deny()
            }
        }
        view.setDownloadListener { _, _, _, _, _ ->
            // Download nao sai para outro aplicativo.
        }
    }

    private fun openOfficialInternal(id: String) {
        val title = if (id == "youtube") "YouTube" else "Spotify"
        var panel = officialPanel
        var view = officialWeb
        if (panel == null || view == null) {
            panel = LinearLayout(this)
            panel.orientation = LinearLayout.VERTICAL
            panel.setBackgroundColor(
                Color.parseColor("#04122E"))
            val bar = LinearLayout(this)
            bar.orientation = LinearLayout.HORIZONTAL
            bar.gravity = Gravity.CENTER_VERTICAL
            bar.setPadding(12, 8, 12, 8)
            bar.setBackgroundColor(
                Color.parseColor("#07265C"))
            val back = Button(this)
            back.text = "← VOLTAR AO NUVIO"
            back.setTextColor(Color.WHITE)
            back.setBackgroundColor(
                Color.parseColor("#005FC4"))
            back.setOnClickListener {
                closeOfficialInternal()
            }
            val label = TextView(this)
            label.setTextColor(Color.WHITE)
            label.textSize = 18f
            label.setPadding(18, 0, 0, 0)
            officialTitle = label
            val reload = Button(this)
            reload.text = "⟳"
            reload.contentDescription = "Recarregar"
            reload.setTextColor(Color.WHITE)
            reload.setBackgroundColor(
                Color.parseColor("#005FC4"))
            reload.setOnClickListener {
                officialWeb?.reload()
            }
            bar.addView(back, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
            bar.addView(label, LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            bar.addView(reload, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
            view = WebView(this)
            configureOfficialWeb(view)
            panel.addView(bar, LinearLayout.LayoutParams(-1, -2))
            panel.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            officialPanel = panel
            officialWeb = view
            root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        }
        officialTitle?.text = "$title oficial · dentro do Nuvio Play"
        panel.visibility = View.VISIBLE
        panel.bringToFront()
        view.loadUrl(officialUrl(id))
        view.requestFocus()
    }

    private fun closeOfficialInternal() {
        val panel = officialPanel ?: return
        if (panel.visibility != View.VISIBLE) return
        officialWeb?.loadUrl("about:blank")
        panel.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.requestFocus()
    }

    private fun officialInternalVisible(): Boolean =
        officialPanel?.visibility == View.VISIBLE

    inner class OrientationBridge {
        @JavascriptInterface
        fun setPortrait(portrait: Boolean) {
            runOnUiThread {
                // So celular gira: TV/box (lado menor grande)
                // continua horizontal sempre.
                val smallerDp = resources.configuration
                    .smallestScreenWidthDp
                panelPortrait = portrait && smallerDp in 1..599
                requestedOrientation = if (panelPortrait) {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
            }
        }
    }


    // RADIO ENGINE 2.0: a radio toca no servico Android
    // nativo (tela bloqueada/minimizado), nao no audio da
    // pagina. A pagina so manda a fila e espelha o estado.
    inner class RadioBridge {
        @JavascriptInterface
        fun play(queueJson: String, index: Int) {
            requestNotificationPermission()
            RadioService.send(
                this@SiteActivity, RadioService.ACTION_PLAY,
                queueJson, index)
        }

        @JavascriptInterface
        fun pause() {
            RadioService.send(
                this@SiteActivity, RadioService.ACTION_PAUSE)
        }

        @JavascriptInterface
        fun resume() {
            requestNotificationPermission()
            RadioService.send(
                this@SiteActivity, RadioService.ACTION_RESUME)
        }

        @JavascriptInterface
        fun stop() {
            RadioService.send(
                this@SiteActivity, RadioService.ACTION_STOP)
        }

        @JavascriptInterface
        fun next() {
            RadioService.send(
                this@SiteActivity, RadioService.ACTION_NEXT)
        }

        @JavascriptInterface
        fun previous() {
            RadioService.send(
                this@SiteActivity, RadioService.ACTION_PREVIOUS)
        }

        @JavascriptInterface
        fun getState(): String = RadioService.lastStateJson
    }

    private fun requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val granted = checkSelfPermission(
            android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            runOnUiThread {
                requestPermissions(
                    arrayOf(android.Manifest.permission
                        .POST_NOTIFICATIONS), 4202)
            }
        }
    }

    private fun deviceMac(): String {
        val prefs = getSharedPreferences("nuvio", MODE_PRIVATE)
        val saved = prefs.getString("mac", "") ?: ""
        if (saved.isNotBlank()) return saved
        val bytes = ByteArray(6)
        SecureRandom().nextBytes(bytes)
        bytes[0] = (bytes[0].toInt() and 0xFE or 0x02).toByte()
        val generated = bytes.joinToString(":") { "%02X".format(it) }
        prefs.edit().putString("mac", generated).apply()
        return generated
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#04122E"))
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#04122E"))
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        val settings = web.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode =
            WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.textZoom = 100
        settings.userAgentString =
            settings.userAgentString + " NuvioPlayAPK/2.0.19"
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance()
            .setAcceptThirdPartyCookies(web, true)
        WebView.setWebContentsDebuggingEnabled(false)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                if (url.startsWith("https://nuvio-play.aotvzx.workers.dev") ||
                    url.startsWith("http://") ||
                    url.startsWith("https://")) {
                    // Lista/stream e telas do app ficam na casca;
                    // links externos claros abrem fora.
                    val host = request.url.host ?: ""
                    if (host == "nuvio-play.aotvzx.workers.dev" ||
                        request.isForMainFrame.not()) return false
                    if (isOfficialHost(host)) {
                        // Nunca entregar ao app instalado:
                        // abre na area interna do Nuvio.
                        openOfficialInternal(
                            if (host.contains("spotify"))
                                "spotify" else "youtube")
                        return true
                    }
                    if (url.contains("wa.me") ||
                        url.contains("play.google.com")) {
                        startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse(url)))
                        return true
                    }
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse(url)))
                    true
                } catch (e: Exception) { true }
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) showRetry()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(
                view: View, callback: CustomViewCallback
            ) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.GONE
            }

            override fun onHideCustomView() {
                customView?.let { root.removeView(it) }
                customView = null
                customCallback?.onCustomViewHidden()
                customCallback = null
                web.visibility = View.VISIBLE
                web.requestFocus()
            }

            override fun onPermissionRequest(
                request: PermissionRequest
            ) {
                runOnUiThread { request.grant(request.resources) }
            }

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        params.createIntent(), 4101)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }
        web.setDownloadListener { url, _, _, _, _ ->
            try {
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse(url)))
            } catch (e: Exception) { }
        }

        onBackPressedDispatcher.addCallback(this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (customView != null) {
                        // Tela cheia pode ser do player ou da
                        // area oficial interna.
                        if (officialInternalVisible()) {
                            officialWeb?.webChromeClient
                                ?.onHideCustomView()
                        } else {
                            web.webChromeClient
                                ?.onHideCustomView()
                        }
                        return
                    }
                    if (officialInternalVisible()) {
                        val view = officialWeb
                        if (view != null && view.canGoBack()) {
                            view.goBack()
                        } else {
                            closeOfficialInternal()
                        }
                        return
                    }
                    // Voltar do site, uma tela por vez.
                    web.evaluateJavascript(
                        "window.postMessage(" +
                        "{type:'nuvio-back'},'*')", null)
                }
            })

        web.addJavascriptInterface(OrientationBridge(), "NuvioOrientation")
        web.addJavascriptInterface(
            OfficialAppsBridge(), "NuvioOfficialApps")
        web.addJavascriptInterface(RadioBridge(), "NuvioRadio")
        RadioService.stateListener = { json ->
            runOnUiThread {
                web.evaluateJavascript(
                    "window.__nuvioRadioNativeEvent&&" +
                    "window.__nuvioRadioNativeEvent(" +
                    json + ")", null)
            }
        }
        if (savedInstanceState == null) {
            web.loadUrl(
                "https://nuvio-play.aotvzx.workers.dev/" +
                "?apk=1&mac=" + Uri.encode(deviceMac()))
        } else {
            web.restoreState(savedInstanceState)
        }
        web.requestFocus()
    }

    private fun showRetry() {
        val retry = TextView(this)
        retry.text = "Carregando...\n\nTENTAR DE NOVO"
        retry.textSize = 18f
        retry.setTextColor(Color.WHITE)
        retry.gravity = Gravity.CENTER
        retry.setBackgroundColor(Color.parseColor("#04122E"))
        retry.isClickable = true
        retry.setOnClickListener {
            root.removeView(retry)
            web.loadUrl(
                "https://nuvio-play.aotvzx.workers.dev/" +
                "?apk=1&mac=" + Uri.encode(deviceMac()))
        }
        root.addView(retry, FrameLayout.LayoutParams(-1, -1))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(
        requestCode: Int, resultCode: Int, data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4101) {
            val result = if (resultCode == Activity.RESULT_OK) {
                WebChromeClient.FileChooserParams
                    .parseResult(resultCode, data)
            } else null
            fileCallback?.onReceiveValue(result)
            fileCallback = null
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        web.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        // Com a radio nativa tocando, minimizar nao pode
        // congelar a pagina nem a reproducao: quem toca e
        // o servico, e a interface volta espelhando o
        // estado real. Sem radio, comportamento de sempre.
        if (!RadioService.isActive) web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        requestedOrientation = if (panelPortrait) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        web.onResume()
    }

    override fun onDestroy() {
        RadioService.stateListener = null
        officialWeb?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        officialWeb = null
        officialPanel = null
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
}
