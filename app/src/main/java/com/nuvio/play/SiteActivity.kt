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
import android.widget.FrameLayout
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
            settings.userAgentString + " NuvioPlayAPK/2.0.18"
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
                    if (url.contains("wa.me") ||
                        url.contains("play.google.com") ||
                        url.contains("youtube.com") ||
                        url.contains("spotify.com")) {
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
                        web.webChromeClient?.onHideCustomView()
                        return
                    }
                    // Voltar do site, uma tela por vez.
                    web.evaluateJavascript(
                        "window.postMessage(" +
                        "{type:'nuvio-back'},'*')", null)
                }
            })

        web.addJavascriptInterface(OrientationBridge(), "NuvioOrientation")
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
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
}
