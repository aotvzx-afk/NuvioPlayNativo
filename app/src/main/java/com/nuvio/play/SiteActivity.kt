package com.nuvio.play

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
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
import org.json.JSONArray
import org.json.JSONObject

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
    // MODULO MULTIPROTOCOLO IPTV - HLS + MPEG-TS
    // (dono, 21/12/2026): player antigo de canais
    // excluido; canal ao vivo toca no modulo novo
    // NuvioMultiprotocolPlayer, vista sobre o WebView
    // no retangulo da interface. Filmes/series web.
    private var nativeView: View? = null
    private var nativeWantedVisible: Boolean = false
    // PONTE 2.0.40 (24/12/2026): host permitido em cache
    // @Volatile atualizado SO na thread principal
    // (onPageStarted/onPageFinished/loadUrl inicial).
    // Antes nativeHostAllowed() lia web.url de dentro do
    // @JavascriptInterface, que roda na thread JavaBridge:
    // WebView.getUrl() fora da UI bloqueia postando p/ a
    // principal (runOnUiThreadBlocking, timeout 4s no
    // Chromium) ou lanca em WebView antigo de TV Box, o
    // catch engolia e a ponte recusava TODOS os caminhos
    // em ~1ms (ponte-recusou, MAC 16:40) sem nunca chegar
    // ao Media3/libVLC. Agora a ponte so le este boolean.
    @Volatile private var nativeHostOk: Boolean = false
    private var nativeWasPlaying: Boolean = false
    private val multiprotocol by lazy {
        NuvioMultiprotocolPlayer(
            this,
            onEvent = { payload ->
                runOnUiThread {
                    if (::web.isInitialized) {
                        web.evaluateJavascript(
                            "window.__nuvioNativePlayerEvent&&" +
                                "window.__nuvioNativePlayerEvent(" +
                                payload.toString() + ")", null)
                    }
                }
            },
            onTouch = { action, x, y ->
                web.evaluateJavascript(
                    "window.__nuvioNativeTouch&&" +
                        "window.__nuvioNativeTouch('" +
                        action + "'," + x + "," + y + ")",
                    null)
            })
    }

    private fun nativeHostAllowed(): Boolean = nativeHostOk

    // So chamar na thread principal (callbacks do
    // WebViewClient e loadUrl inicial/retry).
    private fun updateNativeHost(url: String?) {
        nativeHostOk = try {
            Uri.parse(url ?: "").host ==
                "nuvio-play.aotvzx.workers.dev"
        } catch (e: Exception) { false }
    }

    // Erro da ponte p/ a web SEM url/credencial: so
    // codigo + classe da excecao, p/ o stream-diag
    // distinguir host/url/excecao em vez de so
    // "ponte-recusou".
    private fun bridgeErrorEvent(
        playId: Long, code: String, cause: Throwable? = null
    ) {
        val payload = JSONObject()
            .put("playId", playId)
            .put("type", "error")
            .put("errorCode", code)
            .put("errorClass", "ponte")
            .put("causeClass",
                cause?.javaClass?.simpleName ?: "")
            .put("engine", "ponte")
            .put("protocol", "UNKNOWN")
        runOnUiThread {
            if (::web.isInitialized) {
                web.evaluateJavascript(
                    "window.__nuvioNativePlayerEvent&&" +
                        "window.__nuvioNativePlayerEvent(" +
                        payload.toString() + ")", null)
            }
        }
    }

    private fun ensureNativeView(): View {
        nativeView?.let { return it }
        val view = multiprotocol.ensureView()
        nativeView = view
        root.addView(view, FrameLayout.LayoutParams(0, 0))
        return view
    }

    inner class NativePlayerBridge {
        // Autoteste da ponte p/ a web: se ping() nao
        // responder, o metodo nem existe neste APK
        // (versao antiga/R8); se responder e playV2
        // recusar, o erro detalhado diz o motivo.
        @JavascriptInterface
        fun ping(): String = "nuvio-ponte-2.0.40"

        @JavascriptInterface
        fun version(): String = "2.0.40"

        // Parametros String? de proposito: JS null/
        // undefined vira null no Java e o check de
        // nao-nulo do Kotlin lancava ANTES do corpo,
        // recusando em ~1ms sem log nenhum.
        @JavascriptInterface
        fun play(
            playId: Long, url: String?, isHls: Int
        ): Boolean {
            return playV2(playId, url, isHls, "{}", "")
        }

        // headersJson: {"User-Agent":...,"Referer":...}
        // configurados pela fonte/servidor; nunca logados.
        @JavascriptInterface
        fun playV2(
            playId: Long, url: String?, hint: Int,
            headersJson: String?, serverKey: String?
        ): Boolean {
            if (!nativeHostAllowed()) {
                bridgeErrorEvent(playId, "PONTE_HOST")
                return false
            }
            val cleanUrl = url?.trim().orEmpty()
            val scheme = try {
                Uri.parse(cleanUrl).scheme?.lowercase()
            } catch (e: Exception) { null }
            if (cleanUrl.isEmpty() ||
                (scheme != "http" && scheme != "https" &&
                    scheme != "rtsp")) {
                bridgeErrorEvent(playId, "PONTE_URL")
                return false
            }
            val headers = mutableMapOf<String, String>()
            try {
                val json = JSONObject(headersJson ?: "{}")
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = json.optString(key)
                    if (value.isNotBlank() &&
                        (key.equals("User-Agent", true) ||
                            key.equals("Referer", true) ||
                            key.equals("Origin", true) ||
                            key.equals("Cookie", true) ||
                            key.equals("Authorization", true))) {
                        headers[key] = value
                    }
                }
            } catch (e: Exception) {}
            // Validacao sincrona ja passou (host+esquema):
            // true aqui e honesto. Falha ao montar o
            // player na UI vira evento de erro na hora,
            // nao silencio de 8s ate o timeout da web.
            // (Antes retornava true sempre, mesmo com o
            // player recusando a URL no runOnUiThread.)
            runOnUiThread {
                try {
                    val view = ensureNativeView()
                    val accepted = multiprotocol.play(
                        playId, cleanUrl, hint, headers,
                        serverKey ?: "")
                    if (!accepted) {
                        bridgeErrorEvent(
                            playId, "PONTE_RECUSOU_URL")
                    } else if (nativeWantedVisible &&
                        !officialInternalVisible()) {
                        view.visibility = View.VISIBLE
                        view.bringToFront()
                    }
                } catch (e: Exception) {
                    bridgeErrorEvent(
                        playId, "PONTE_EXCECAO", e)
                }
            }
            return true
        }

        @JavascriptInterface
        fun stop() {
            if (!nativeHostAllowed()) return
            runOnUiThread {
                nativeWantedVisible = false
                nativeView?.visibility = View.GONE
                multiprotocol.stop()
            }
        }

        @JavascriptInterface
        fun recover(): Boolean {
            if (!nativeHostAllowed()) return false
            runOnUiThread { multiprotocol.recover() }
            return true
        }

        @JavascriptInterface
        fun pause() {
            if (!nativeHostAllowed()) return
            runOnUiThread { multiprotocol.pause() }
        }

        @JavascriptInterface
        fun resume() {
            if (!nativeHostAllowed()) return
            runOnUiThread { multiprotocol.resume() }
        }

        @JavascriptInterface
        fun setVolume(volume: Double) {
            if (!nativeHostAllowed()) return
            runOnUiThread {
                multiprotocol.setVolume(volume)
            }
        }

        // COVER NATIVO (dono 24/12/2026): web pede
        // preenchimento total so neste APK; APK antigo
        // nao tem o metodo e segue como estava.
        @JavascriptInterface
        fun setVideoFillMode(mode: String?): Boolean {
            if (!nativeHostAllowed()) return false
            val cover = mode == "cover"
            runOnUiThread {
                ensureNativeView()
                multiprotocol.setVideoFillMode(cover)
            }
            return true
        }

        @JavascriptInterface
        fun setRect(
            x: Int, y: Int, width: Int, height: Int,
            dpr: Double, visible: Int
        ) {
            if (!nativeHostAllowed()) return
            runOnUiThread {
                val view = ensureNativeView()
                val scale = if (dpr > 0.4 && dpr < 5.0) {
                    dpr
                } else {
                    resources.displayMetrics.density.toDouble()
                }
                val params = FrameLayout.LayoutParams(
                    (width * scale).toInt().coerceAtLeast(0),
                    (height * scale).toInt().coerceAtLeast(0))
                params.leftMargin = (x * scale).toInt()
                params.topMargin = (y * scale).toInt()
                view.layoutParams = params
                nativeWantedVisible = visible == 1 &&
                    width > 40 && height > 40
                view.visibility = if (nativeWantedVisible &&
                    !officialInternalVisible()) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
                if (view.visibility == View.VISIBLE) {
                    view.bringToFront()
                }
            }
        }
    }


    // SAIR de verdade (dono, 2026-12-21): o site chama
    // NuvioApp.closeApp() e a casca encerra a Activity/
    // tarefa. Antes o site so pintava "Aplicativo
    // fechado." numa tela preta presa, porque nenhuma
    // ponte de fechar existia no APK.
    inner class AppBridge {
        @JavascriptInterface
        fun closeApp(): Boolean {
            if (!nativeHostAllowed()) return false
            runOnUiThread {
                try {
                    RadioService.send(
                        this@SiteActivity,
                        RadioService.ACTION_STOP)
                } catch (e: Exception) { }
                try { multiprotocol.stop() } catch (e: Exception) { }
                finishAndRemoveTask()
            }
            return true
        }

        @JavascriptInterface
        fun exitApp(): Boolean = closeApp()

        @JavascriptInterface
        fun openLicenses(): Boolean {
            if (!nativeHostAllowed()) return false
            runOnUiThread {
                startActivity(
                    Intent(
                        this@SiteActivity,
                        LicensesActivity::class.java))
            }
            return true
        }
    }

    inner class OfficialAppsBridge {
        @JavascriptInterface
        fun open(id: String): Boolean {
            val clean = id.lowercase()
            if (clean != "youtube" && clean != "spotify" &&
                clean != "plex" && clean != "xvideos") {
                return false
            }
            runOnUiThread { openOfficialInternal(clean) }
            return true
        }

        @JavascriptInterface
        fun openSearch(id: String, query: String): Boolean {
            val clean = id.lowercase()
            if (clean != "youtube" && clean != "spotify") {
                return false
            }
            val cleanQuery = query
                .replace(Regex("[\\u0000-\\u001f\\u007f]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim().take(120)
            if (cleanQuery.isEmpty()) return false
            runOnUiThread {
                openOfficialInternal(clean, cleanQuery)
            }
            return true
        }

        @JavascriptInterface
        fun close() {
            runOnUiThread { closeOfficialInternal() }
        }
    }

    private fun officialUrl(
        id: String, query: String = ""
    ): String {
        val cleanQuery = query.trim().take(120)
        if (id == "plex") {
            return "https://watch.plex.tv/pt-BR/on-demand"
        }
        if (id == "xvideos") {
            return "https://www.xvideos.com/"
        }
        if (cleanQuery.isEmpty()) {
            return if (id == "youtube") {
                "https://www.youtube.com/"
            } else {
                "https://open.spotify.com/"
            }
        }
        // Busca oficial ja preenchida (cantor da radio):
        // YouTube results?search_query=... e Spotify
        // /search/<cantor>, sempre na WebView interna.
        return if (id == "youtube") {
            Uri.Builder().scheme("https")
                .authority("www.youtube.com")
                .appendPath("results")
                .appendQueryParameter(
                    "search_query", cleanQuery)
                .build().toString()
        } else {
            Uri.Builder().scheme("https")
                .authority("open.spotify.com")
                .appendPath("search")
                .appendPath(cleanQuery)
                .build().toString()
        }
    }

    private fun isOfficialHost(host: String?): Boolean {
        val h = (host ?: "").lowercase()
        return h == "youtube.com" || h.endsWith(".youtube.com") ||
            h == "youtu.be" || h == "spotify.com" ||
            h.endsWith(".spotify.com") ||
            h == "plex.tv" || h.endsWith(".plex.tv") ||
            h == "xvideos.com" || h.endsWith(".xvideos.com")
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
        // Horizontal tela toda (video dono 2026-12-21):
        // overview afastava o zoom e o app virava faixa
        // pequena com preto em cima/baixo. Viewport do
        // site (device-width) manda, escala 1:1.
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

            override fun onPageStarted(
                view: WebView, url: String,
                favicon: android.graphics.Bitmap?
            ) {
                updateNativeHost(url)
            }

            override fun onPageFinished(
                view: WebView, url: String
            ) {
                updateNativeHost(url)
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

    private fun openOfficialInternal(id: String, query: String = "") {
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
            // Sem faixa de informacoes (dono, 2026-12-22):
            // so VOLTAR e recarregar na barra.
            val spacer = View(this)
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
            bar.addView(spacer, LinearLayout.LayoutParams(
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
        nativeView?.visibility = View.GONE
        panel.visibility = View.VISIBLE
        panel.bringToFront()
        view.loadUrl(officialUrl(id, query))
        view.requestFocus()
    }

    private fun closeOfficialInternal() {
        val panel = officialPanel ?: return
        if (panel.visibility != View.VISIBLE) return
        // Destruir de verdade: WebView oficial guardada
        // pesava na memoria e as teclas CH/midia morriam
        // (officialWeb nunca voltava a null).
        officialWeb?.let {
            it.loadUrl("about:blank")
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        officialWeb = null
        (panel.parent as? ViewGroup)?.removeView(panel)
        officialPanel = null
        web.visibility = View.VISIBLE
        if (nativeWantedVisible) {
            nativeView?.visibility = View.VISIBLE
            nativeView?.bringToFront()
        }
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


    // AUTOGOL (dono, 2026-12-20): a aba FUTEBOL programa o
    // jogo aqui; o alarme vive no Android, mesmo com o app
    // fechado. So identidade do canal, sem URL/credencial.
    inner class AutoGolBridge {
        @JavascriptInterface
        fun schedule(json: String): String {
            return try {
                val obj = JSONObject(json)
                val schedule = AutoGolSchedule(
                    id = obj.optString("id"),
                    triggerAtMs = obj.optLong("triggerAtMs"),
                    channelId = obj.optString("channelId"),
                    channelName = obj.optString("channelName"),
                    title = obj.optString("title"))
                if (schedule.id.isBlank() ||
                    schedule.channelId.isBlank()) {
                    return JSONObject().put("ok", false)
                        .put("error", "dados").toString()
                }
                requestNotificationPermission()
                val mode = AutoGolAlarmManager.schedule(
                    this@SiteActivity, schedule)
                JSONObject().put("ok", mode != "past" &&
                    mode != "error").put("mode", mode)
                    .put("exact",
                        AutoGolAlarmManager.canScheduleExact(
                            this@SiteActivity)).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false)
                    .put("error", "falha").toString()
            }
        }

        @JavascriptInterface
        fun cancel(id: String): Boolean {
            AutoGolAlarmManager.cancel(this@SiteActivity, id)
            AutoGolLaunchController.dismiss(this@SiteActivity, id)
            return true
        }

        @JavascriptInterface
        fun list(): String {
            val array = JSONArray()
            AutoGolStore.all(this@SiteActivity).forEach {
                array.put(it.toJson())
            }
            return array.toString()
        }

        @JavascriptInterface
        fun status(): String = JSONObject()
            .put("exact", AutoGolAlarmManager
                .canScheduleExact(this@SiteActivity))
            .put("launcher", AutoGolLaunchController
                .isDefaultLauncher(this@SiteActivity))
            .put("deviceOwner", AutoGolLaunchController
                .isDeviceOwner(this@SiteActivity))
            .toString()

        @JavascriptInterface
        fun openExactAlarmSettings(): Boolean {
            if (android.os.Build.VERSION.SDK_INT < 31) {
                return true
            }
            return try {
                startActivity(Intent(
                    android.provider.Settings
                        .ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + packageName)))
                true
            } catch (e: Exception) { false }
        }
    }

    private fun autoGolParams(intent: Intent?): String {
        val channelId = intent?.getStringExtra(
            AutoGolAlarmManager.EXTRA_CHANNEL_ID) ?: ""
        if (channelId.isBlank()) return ""
        val scheduleId = intent?.getStringExtra(
            AutoGolAlarmManager.EXTRA_SCHEDULE_ID) ?: ""
        val channelName = intent?.getStringExtra(
            AutoGolAlarmManager.EXTRA_CHANNEL_NAME) ?: ""
        val title = intent?.getStringExtra(
            AutoGolAlarmManager.EXTRA_TITLE) ?: ""
        if (scheduleId.isNotBlank()) {
            AutoGolLaunchController.dismiss(this, scheduleId)
        }
        return "&autogol=" + Uri.encode(scheduleId) +
            "&autogolChannel=" + Uri.encode(channelId) +
            "&autogolName=" + Uri.encode(channelName) +
            "&autogolTitle=" + Uri.encode(title)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val channelId = intent.getStringExtra(
            AutoGolAlarmManager.EXTRA_CHANNEL_ID) ?: ""
        if (channelId.isBlank()) return
        val payload = JSONObject()
            .put("id", intent.getStringExtra(
                AutoGolAlarmManager.EXTRA_SCHEDULE_ID) ?: "")
            .put("channelId", channelId)
            .put("channelName", intent.getStringExtra(
                AutoGolAlarmManager.EXTRA_CHANNEL_NAME) ?: "")
            .put("title", intent.getStringExtra(
                AutoGolAlarmManager.EXTRA_TITLE) ?: "")
        val scheduleId = payload.optString("id")
        if (scheduleId.isNotBlank()) {
            AutoGolLaunchController.dismiss(this, scheduleId)
        }
        runOnUiThread {
            web.evaluateJavascript(
                "window.__nuvioAutoGol&&" +
                    "window.__nuvioAutoGol(" +
                    payload.toString() + ")", null)
        }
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

    // MAC fixo do aparelho (dono, 2026-12-22): quem ja tem
    // MAC salvo mantem o mesmo (ativacao nao quebra). Sem
    // MAC salvo, deriva do ANDROID_ID do aparelho em vez
    // de sortear: desinstalar e instalar de novo (mesma
    // assinatura) devolve o MESMO MAC, entao nao pega
    // teste gratis de novo com MAC novo. So o hash sai
    // daqui, nunca o ANDROID_ID puro. Aparelho sem
    // ANDROID_ID valido cai no sorteio salvo de antes.
    private fun deviceMac(): String {
        val prefs = getSharedPreferences("nuvio", MODE_PRIVATE)
        val saved = prefs.getString("mac", "") ?: ""
        if (saved.isNotBlank()) return saved
        val androidId = try {
            android.provider.Settings.Secure.getString(
                contentResolver,
                android.provider.Settings.Secure.ANDROID_ID)
        } catch (e: Exception) { null }
        val bytes = if (!androidId.isNullOrBlank() &&
            androidId != "9774d56d682e549c") {
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(("nuvio-play-mac|" + androidId)
                    .toByteArray(Charsets.UTF_8))
                .copyOf(6)
        } else {
            ByteArray(6).also { SecureRandom().nextBytes(it) }
        }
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
        // Atualizacao por cima: limpa so cache HTTP uma vez por
        // versao do APK. DOM storage (MAC, favoritos, sessao)
        // fica intacto; era o cache velho que segurava a
        // versao anterior sem atualizar tudo.
        try {
            val prefs = getSharedPreferences("nuvio", MODE_PRIVATE)
            if (prefs.getInt("cacheClearedFor", 0) < 228) {
                web.clearCache(true)
                prefs.edit().putInt("cacheClearedFor", 228).apply()
            }
        } catch (e: Exception) { }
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
        // Horizontal tela toda (video dono 2026-12-21):
        // overview afastava o zoom e o app virava faixa
        // pequena com preto em cima/baixo. Viewport do
        // site (device-width) manda, escala 1:1.
        settings.useWideViewPort = false
        settings.loadWithOverviewMode = false
        web.setInitialScale(0)
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.textZoom = 100
        // NU FAST PLAYER 2.0 (WebView): aceleracao de
        // hardware explicita na vista principal, sem
        // pre-raster fora da tela (memoria) e prioridade
        // de renderizacao alta enquanto assiste. Canal ao
        // vivo continua no Media3 nativo; isto vale para
        // interface e para o fallback web do player.
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            web.setRendererPriorityPolicy(
                WebView.RENDERER_PRIORITY_IMPORTANT, true)
        }
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            settings.offscreenPreRaster = false
        }
        settings.userAgentString =
            settings.userAgentString + " NuvioPlayAPK/2.0.40"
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
                            when {
                                host.contains("spotify") -> "spotify"
                                host.contains("plex.tv") -> "plex"
                                host.contains("xvideos") -> "xvideos"
                                else -> "youtube"
                            })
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
        web.addJavascriptInterface(AppBridge(), "NuvioApp")
        web.addJavascriptInterface(
            OfficialAppsBridge(), "NuvioOfficialApps")
        web.addJavascriptInterface(RadioBridge(), "NuvioRadio")
        web.addJavascriptInterface(AutoGolBridge(), "NuvioAutoGol")
        web.addJavascriptInterface(
            NativePlayerBridge(), "NuvioNativePlayer")
        RadioService.stateListener = { json ->
            runOnUiThread {
                web.evaluateJavascript(
                    "window.__nuvioRadioNativeEvent&&" +
                    "window.__nuvioRadioNativeEvent(" +
                    json + ")", null)
            }
        }
        if (savedInstanceState == null) {
            updateNativeHost(
                "https://nuvio-play.aotvzx.workers.dev/")
            web.loadUrl(
                "https://nuvio-play.aotvzx.workers.dev/" +
                "?apk=1&mac=" + Uri.encode(deviceMac()) +
                autoGolParams(intent))
        } else {
            web.restoreState(savedInstanceState)
        }
        web.requestFocus()
        try {
            AutoGolAlarmManager.rescheduleAll(this)
        } catch (e: Exception) { }
    }

    // Controles TV Box/retroprojetor: CH, media, menu/guia e
    // coloridas nem sempre chegam ao WebView como keydown.
    // Entrega uma vez ao site; setas/OK/Voltar/volume seguem
    // pelo caminho normal do Android (sem duplicar).
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            !officialInternalVisible()) {
            val key = when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP -> "ChannelUp"
                KeyEvent.KEYCODE_CHANNEL_DOWN -> "ChannelDown"
                KeyEvent.KEYCODE_MEDIA_PLAY -> "MediaPlay"
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "MediaPause"
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "MediaPlayPause"
                KeyEvent.KEYCODE_MEDIA_STOP -> "MediaStop"
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "MediaFastForward"
                KeyEvent.KEYCODE_MEDIA_REWIND -> "MediaRewind"
                KeyEvent.KEYCODE_MEDIA_NEXT -> "MediaTrackNext"
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "MediaTrackPrevious"
                KeyEvent.KEYCODE_MENU -> "ContextMenu"
                KeyEvent.KEYCODE_GUIDE -> "Guide"
                KeyEvent.KEYCODE_PROG_RED -> "ColorRed"
                KeyEvent.KEYCODE_PROG_GREEN -> "ColorGreen"
                KeyEvent.KEYCODE_PROG_YELLOW -> "ColorYellow"
                KeyEvent.KEYCODE_PROG_BLUE -> "ColorBlue"
                else -> ""
            }
            if (key.isNotEmpty() && ::web.isInitialized) {
                web.evaluateJavascript(
                    "document.dispatchEvent(new KeyboardEvent(" +
                    "'keydown',{key:'" + key + "',bubbles:true}))",
                    null)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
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
            updateNativeHost(
                "https://nuvio-play.aotvzx.workers.dev/")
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
        nativeWasPlaying = nativeWantedVisible
        if (nativeWasPlaying) multiprotocol.pause()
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
        if (nativeWasPlaying) {
            nativeWasPlaying = false
            multiprotocol.resume()
        }
    }

    override fun onDestroy() {
        RadioService.stateListener = null
        nativeView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }
        nativeView = null
        multiprotocol.release()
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
