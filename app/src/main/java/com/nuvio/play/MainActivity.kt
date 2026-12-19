package com.nuvio.play

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.text.CueGroup
import androidx.media3.common.VideoSize
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.SubtitleView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import android.util.LruCache
import java.lang.ref.WeakReference
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Nuvio Play NATIVO (sem WebView).
 * Azul TV, formato horizontal, controle remoto, categorias a
 * esquerda + lista no meio + previa 16:9 a direita, ampliar sem
 * recarregar (mesmo player), motor Media3 com .ts direto e
 * anti-travamento que reconecta no mesmo canal/servidor.
 * Ativacao somente pelo MAC, no mesmo servidor do
 * Nuvio Play atual.
 */
class MainActivity : AppCompatActivity() {

    private val navy = Color.parseColor("#04122E")
    private val navy2 = Color.parseColor("#0A2148")
    private val cyan = Color.parseColor("#22D3EE")
    private val silver = Color.parseColor("#C7D2E0")
    private val green = Color.parseColor("#2ECC71")
    private val red = Color.parseColor("#E62117")
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private var tabBar: LinearLayout? = null
    private var topBar: LinearLayout? = null
    private var tabButtons: List<TextView> = emptyList()
    private var bodyHolder: FrameLayout? = null
    private var playToken = 0
    private var serverLabelView: TextView? = null
    private var currentTab = "inicio"
    private var entered = false

    private var mac = ""
    private var serverLabel = ""
    private var clientName = ""
    private var expiresText = ""
    private var adultUnlocked = false

    private var player: ExoPlayer? = null
    // Superficie TextureView dentro de AspectRatioFrameLayout
    // (FIT): SurfaceView colapsava ao mover previa->tela cheia
    // e o filme virava faixa vertical no centro (foto 19/12).
    private var playerView: AspectRatioFrameLayout? = null
    private var textureView: TextureView? = null
    private var subtitleView: SubtitleView? = null
    private var lastVideoAspect = 16f / 9f
    private var previewHolder: FrameLayout? = null
    private var previewName: TextView? = null
    private var fullscreenHolder: FrameLayout? = null
    private var fullscreenTitle: TextView? = null
    private var channelGridHolder: FrameLayout? = null
    private var loadingView: TextView? = null
    // Controles filme/serie + aviso contagem do teste.
    private var vodControls: LinearLayout? = null
    private var vodSeek: SeekBar? = null
    private var vodTimeNow: TextView? = null
    private var vodTimeTotal: TextView? = null
    private var vodPlayBtn: TextView? = null
    private var vodCenterBtn: TextView? = null
    private var vodCenterFlashUntil = 0L
    private var vodSubsBtn: TextView? = null
    private var vodFavBtn: TextView? = null
    private var vodBackBtn: TextView? = null
    private var vodChromeVisible = false
    private var vodHideRunnable: Runnable? = null
    private var vodScrubbing = false
    private var entryGeneration = 0
    private var expiryBanner: TextView? = null
    private var expiryLoopRunning = false

    private var currentItem: Item? = null
    private var channelQueue: List<Item> = emptyList()
    private var candidates: List<String> = emptyList()
    // URLs resolvidas so em memoria (5 min): pular de canal
    // nao espera assinatura/direto de novo. Nunca guardadas.
    private val candidateCache =
        ConcurrentHashMap<String, Pair<Long, List<String>>>()
    private var candidateIndex = 0
    private var reconnects = 0
    private var lastPosition = 0L
    private var stallSeconds = 0
    private var bufferingSeconds = 0
    private var wantPlay = false

    // Cache LRU de capas limitado por memoria (KB) + pool
    // maior com fila limitada: grade cheia nao trava a tela
    // nem estoura memoria com capa original gigante.
    private val imageCache = object : LruCache<String, Bitmap>(
        minOf(16 * 1024,
            (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
                .coerceAtLeast(4 * 1024))) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            maxOf(1, value.byteCount / 1024)
    }
    private val imagePool = ThreadPoolExecutor(
        3, 4, 60, TimeUnit.SECONDS, LinkedBlockingQueue(96),
        ThreadPoolExecutor.DiscardOldestPolicy())
    private val imageInflight =
        ConcurrentHashMap<String,
            Pair<Long, MutableList<WeakReference<ImageView>>>>()
    private val imageFailures = ConcurrentHashMap<String, Long>()

    // ---------- utilidades de tela ----------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int = Color.WHITE,
                     bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun bg(color: Int, radius: Int = 10, stroke: Int = 0): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radius).toFloat()
        if (stroke != 0) d.setStroke(dp(2), stroke)
        return d
    }

    /** Botao focavel com foco ciano bem visivel de longe (TV). */
    private fun focusable(label: String, size: Float = 16f,
                          onClick: () -> Unit): TextView {
        val t = text(label, size, silver, true)
        t.gravity = Gravity.CENTER
        t.isFocusable = true
        t.isClickable = true
        t.setPadding(dp(14), dp(10), dp(14), dp(10))
        t.background = bg(navy2, 10)
        t.setOnFocusChangeListener { v, has ->
            v.background = if (has) bg(Color.parseColor("#0E3A6E"), 10, cyan)
                           else bg(navy2, 10)
            (v as TextView).setTextColor(if (has) Color.WHITE else silver)
        }
        t.setOnClickListener { onClick() }
        return t
    }

    private fun toast(s: String) =
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun prefs() = getSharedPreferences("nuvio", MODE_PRIVATE)

    private fun deviceMac(): String {
        val saved = prefs().getString("mac", "") ?: ""
        if (saved.isNotBlank()) return saved
        val rnd = SecureRandom()
        val bytes = ByteArray(6)
        rnd.nextBytes(bytes)
        bytes[0] = (bytes[0].toInt() and 0xFE or 0x02).toByte()
        val generated = bytes.joinToString(":") { "%02X".format(it) }
        prefs().edit().putString("mac", generated).apply()
        return generated
    }

    // ---------- ciclo de vida ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Trava horizontal: nao gira no celular.
        requestedOrientation =
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        mac = deviceMac()
        root = FrameLayout(this)
        root.setBackgroundColor(navy)
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        // Gesto de voltar do Android (arrastar da borda) nao passa
        // pelo KEYCODE_BACK: sem isto ele fechava a tela e sobrava
        // a superficie preta do player (bug relatado em 19/12).
        onBackPressedDispatcher.addCallback(this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackNavigation()
                }
            })
        showEntry(autoTry = true)
        handler.postDelayed({ watchdog() }, 1000)
    }

    override fun onPause() {
        super.onPause()
        saveVodPosition()
        player?.pause()
    }

    override fun onResume() {
        super.onResume()
        if (wantPlay) player?.play()
    }

    override fun onDestroy() {
        saveVodPosition()
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun saveVodPosition() {
        val item = currentItem ?: return
        val p = player ?: return
        if (item.kind == "live") return
        val pos = p.currentPosition
        if (pos > 5000) prefs().edit().putLong("pos_" + item.ref.hashCode(), pos).apply()
    }

    // ---------- entrada (somente ENTRAR pelo MAC) ----------
    private fun showEntry(autoTry: Boolean) {
        entered = false
        val generation = ++entryGeneration
        expiryLoopRunning = false
        expiryBanner?.visibility = View.GONE
        stopPlayback()
        content.removeAllViews()
        // Entrada normal, moderna e leve: fundo azul estatico
        // (sem animacao de cinema), so ENTRAR/MAC/copiar/areas.
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(22), dp(10), dp(22), dp(10))
        col.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(navy, navy2, Color.parseColor("#062A5E")))

        val logo = text("N PLAY", 40f, Color.WHITE, true)
        logo.gravity = Gravity.CENTER
        col.addView(logo)
        val sub = text("NUVIO IA", 15f, red, true)
        sub.gravity = Gravity.CENTER
        col.addView(sub)
        val phrase = text("Assista tudo. Sem complicação.", 14f, silver)
        phrase.gravity = Gravity.CENTER
        phrase.setPadding(0, dp(5), 0, dp(10))
        col.addView(phrase)

        val status = text(
            if (autoTry) "Carregando..."
            else "Envie este MAC para ativar", 15f, silver)
        status.gravity = Gravity.CENTER
        status.setPadding(0, dp(12), 0, 0)

        val enter = text("ENTRAR", 19f, Color.WHITE, true)
        enter.gravity = Gravity.CENTER
        enter.isFocusable = true
        enter.isClickable = true
        enter.setPadding(dp(28), 0, dp(28), 0)
        enter.background = bg(Color.parseColor("#005FC4"), 14, cyan)
        enter.setOnFocusChangeListener { v, has ->
            v.background = if (has) {
                bg(Color.parseColor("#0E7FE0"), 14, Color.WHITE)
            } else {
                bg(Color.parseColor("#005FC4"), 14, cyan)
            }
        }
        var canEnter = false
        var trying = false
        lateinit var tryLogin: () -> Unit
        enter.setOnClickListener {
            if (canEnter) showCatalog("inicio") else tryLogin()
        }
        // Botao normal: largura fixa proporcional e
        // centralizado, nunca ocupando a tela toda.
        val enterLp = LinearLayout.LayoutParams(dp(240), dp(50))
        enterLp.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(enter, enterLp)
        val statusLp = LinearLayout.LayoutParams(-2, -2)
        statusLp.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(status, statusLp)

        val macCard = LinearLayout(this)
        macCard.orientation = LinearLayout.VERTICAL
        macCard.gravity = Gravity.CENTER_HORIZONTAL
        macCard.background = bg(navy2, 12)
        macCard.setPadding(dp(18), dp(9), dp(18), dp(9))
        val macTitle = text(
            "Passe este código para quem te vendeu para ativar",
            13f, silver)
        macTitle.gravity = Gravity.CENTER
        macCard.addView(macTitle)
        val macView = text(mac, 21f, Color.WHITE, true)
        macView.gravity = Gravity.CENTER
        macCard.addView(macView)
        val copy = focusable("COPIAR MAC", 14f) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("MAC", mac))
            toast("MAC copiado")
        }
        macCard.addView(copy)
        val lp = LinearLayout.LayoutParams(-2, -2)
        lp.topMargin = dp(10)
        lp.gravity = Gravity.CENTER_HORIZONTAL
        col.addView(macCard, lp)

        val footer = LinearLayout(this)
        footer.orientation = LinearLayout.HORIZONTAL
        footer.gravity = Gravity.CENTER
        val flp = LinearLayout.LayoutParams(-2, -2)
        flp.topMargin = dp(8)
        flp.gravity = Gravity.CENTER_HORIZONTAL
        footer.addView(focusable("Usar MAC já ativado", 13f) { askExistingMac() })
        footer.addView(focusable("SAIR", 13f) { confirmExit() })
        col.addView(footer, flp)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.TRANSPARENT)
        scroll.addView(col)
        content.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        enter.requestFocus()

        tryLogin = {
            if (!entered && generation == entryGeneration &&
                !canEnter && !trying) {
                trying = true
                status.text = "Carregando..."
                Api.post("/api/login-mac",
                    JSONObject().put("mac", mac)) { result ->
                    runOnUiThread {
                        trying = false
                        if (entered ||
                            generation != entryGeneration) {
                            return@runOnUiThread
                        }
                        if (result != null &&
                            result.optBoolean("ok")) {
                            Api.token = result.optString("token")
                            serverLabel =
                                result.optString("serverLabel")
                            clientName =
                                result.optString("clientName")
                            expiresText =
                                result.optString("listExpiresAt")
                                    .ifBlank {
                                        result.optString("expiresAt")
                                    }
                            Api.cacheScope = mac + "|" + serverLabel
                            canEnter = true
                            status.text = "Servidor " + serverLabel +
                                if (clientName.isNotBlank()) {
                                    " · " + clientName
                                } else ""
                            status.setTextColor(green)
                            // Lista ativa entra na hora, sem
                            // espera desnecessaria na entrada.
                            showCatalog("inicio")
                            // Pre-busca leve da grade igual ao
                            // site, sem disputar com a entrada.
                            handler.postDelayed({
                                if (entered) Api.get(
                                    "/api/catalog?kind=live&mode=items" +
                                        "&limit=80&offset=0") {}
                            }, 250)
                        } else {
                            status.text = result
                                ?.optString("message")
                                ?.ifBlank {
                                    "Este aparelho ainda não foi " +
                                    "ativado. Envie o MAC que " +
                                    "aparece na tela para ativar."
                                }
                                ?: "Sem conexão. Confira a " +
                                    "internet e aperte ENTRAR."
                            // Se ativar com o aplicativo aberto,
                            // entra sozinho sem fechar.
                            handler.postDelayed({
                                if (generation ==
                                    entryGeneration) tryLogin()
                            }, 5000)
                        }
                    }
                }
            }
        }
        if (autoTry) tryLogin()
    }

    private fun askExistingMac() {
        val input = EditText(this)
        input.hint = "AA:BB:CC:DD:EE:FF"
        input.setText(mac)
        AlertDialog.Builder(this)
            .setTitle("Usar MAC já ativado")
            .setMessage("Cole o MAC que já está ativado no Nuvio Play " +
                "(o da tela do aplicativo atual) para não precisar ativar de novo.")
            .setView(input)
            .setPositiveButton("Usar este MAC") { _, _ ->
                val value = input.text.toString().trim().uppercase()
                if (Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(value)) {
                    mac = value
                    prefs().edit().putString("mac", mac).apply()
                    showEntry(autoTry = true)
                } else toast("MAC inválido")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("Fechar o aplicativo?")
            .setPositiveButton("Sim") { _, _ -> finish() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- catalogo (abas no topo, azul TV) ----------
    private val tabs = listOf(
        "inicio" to "INÍCIO", "live" to "VIVO",
        "rec" to "RECOMENDAÇÕES", "movie" to "FILMES",
        "series" to "SÉRIES", "kids" to "INFANTIL", "anime" to "ANIMES",
        "novelas" to "NOVELAS", "doramas" to "DORAMAS", "explorar" to "EXPLORAR"
    )

    private fun showCatalog(tab: String) {
        entered = true
        startExpiryCountdown()
        currentTab = tab
        content.removeAllViews()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(16), dp(8), dp(16), dp(8))
        top.addView(text("N PLAY", 20f, Color.WHITE, true))
        serverLabelView = text(
            if (serverLabel.isNotBlank()) "  ● $serverLabel" else "",
            14f, green, true)
        top.addView(serverLabelView)
        val spacer = View(this)
        top.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(focusable("⇄ Servidor", 13f) { showServers() })
        top.addView(focusable("Buscar", 13f) { showCatalog("explorar") })
        top.addView(focusable("Conta", 13f) { showAccount() })
        topBar = top
        col.addView(top)

        val tabScroll = HorizontalScrollView(this)
        tabBar = LinearLayout(this)
        tabBar!!.orientation = LinearLayout.HORIZONTAL
        tabBar!!.setPadding(dp(12), dp(2), dp(12), dp(6))
        val builtTabs = mutableListOf<TextView>()
        for ((key, label) in tabs) {
            val b = focusable(label, 15f) { showCatalog(key) }
            builtTabs.add(b)
            if (key == tab) {
                b.setTextColor(cyan)
                b.background = bg(Color.parseColor("#0E3A6E"), 10, cyan)
            }
            tabBar!!.addView(b)
        }
        tabButtons = builtTabs
        tabScroll.addView(tabBar)
        col.addView(tabScroll)

        val body = FrameLayout(this)
        bodyHolder = body
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col, FrameLayout.LayoutParams(-1, -1))

        when (tab) {
            "inicio" -> renderHome(body)
            "live" -> renderLive(body)
            "rec" -> renderRecommendations(body)
            "movie", "series" -> renderVod(body, tab)
            "explorar" -> renderSearch(body)
            else -> renderTheme(body, tab)
        }
        // Foco nasce no conteudo, nao vazio (controle remoto).
        handler.postDelayed({
            val first = findFirstFocusable(body)
            first?.requestFocus()
        }, 60)
    }

    private fun findFirstFocusable(v: View): View? {
        if (v.isFocusable && v.isShown && v is TextView &&
            v.text.toString().isNotBlank()) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val found = findFirstFocusable(v.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    /** Lista leve: sem animacao de item, tamanho fixo e
     *  pre-busca de itens logo abaixo da tela. */
    private fun fastList(rv: RecyclerView) {
        rv.setHasFixedSize(false)
        rv.itemAnimator = null
        rv.setItemViewCacheSize(4)
        rv.overScrollMode = View.OVER_SCROLL_NEVER
        rv.isNestedScrollingEnabled = false
        (rv.layoutManager as? LinearLayoutManager)
            ?.setInitialPrefetchItemCount(4)
    }

    private fun prefetchCovers(items: List<Item>, width: Int,
                               count: Int) {
        items.take(minOf(count, 8)).forEach { prefetchImage(it.cover, width) }
    }

    private fun renderHome(body: FrameLayout) {
        stopPlayback()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(24), dp(12), dp(24), dp(12))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for ((label, tab) in listOf("TV AO VIVO" to "live",
                "FILMES" to "movie", "SÉRIES" to "series")) {
            val card = focusable(label, 24f) { showCatalog(tab) }
            card.setPadding(dp(24), dp(42), dp(24), dp(42))
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(6), dp(6), dp(6), dp(6))
            row.addView(card, lp)
        }
        col.addView(row)
        val rowThemes = LinearLayout(this)
        rowThemes.orientation = LinearLayout.HORIZONTAL
        for ((label, tab) in listOf(
                "RECOMENDAÇÕES" to "rec", "INFANTIL" to "kids",
                "ANIMES" to "anime", "NOVELAS" to "novelas",
                "DORAMAS" to "doramas")) {
            val card = focusable(label, 15f) { showCatalog(tab) }
            card.setPadding(dp(10), dp(22), dp(10), dp(22))
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(6), dp(6), dp(6), dp(6))
            rowThemes.addView(card, lp)
        }
        col.addView(rowThemes)
        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.HORIZONTAL
        row2.addView(focusable("MINHA CONTA", 16f) { showAccount() },
            LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(focusable("AJUSTES", 16f) { showSettings() },
            LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(focusable("ATUALIZAR", 16f) {
            toast("Catálogo atualizado")
            showCatalog("inicio")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row2)
        val info = text(
            (if (clientName.isNotBlank()) "$clientName · " else "") +
            "MAC $mac" +
            (if (expiryFormatted().isNotBlank())
                " · vence ${expiryFormatted()}" else ""),
            13f, silver)
        info.setPadding(dp(8), dp(14), 0, 0)
        col.addView(info)
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
    }


    // Recomendacoes igual ao site: destaques da lista +
    // generos do historico do perfil, adulto nunca entra
    // sem liberacao parental.
    private fun renderRecommendations(body: FrameLayout) {
        stopPlayback()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), dp(8))
        col.addView(text(
            "Para você · destaques e parecidos com o que " +
                "você assistiu", 18f, Color.WHITE, true))
        val grid = RecyclerView(this)
        grid.layoutManager = GridLayoutManager(this, 5)
        fastList(grid)
        val adapter = PosterAdapter(emptyList()) { openDetails(it) }
        grid.adapter = adapter
        col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
        val found = mutableListOf<Item>()
        var pending = 2
        fun publish(final: Boolean) {
            if (currentTab != "rec") return
            val historyNames = historyEntries()
                .map { it.optString("name").lowercase() }
            fun score(item: Item): Int {
                var value = 0
                val cat = item.categoryName.lowercase()
                if (Regex("destaque|top|popular|lançamento|" +
                        "lancamento|tendência|tendencia|" +
                        "recomend").containsMatchIn(cat)) {
                    value += 55
                }
                if (item.cover.isNotBlank()) value += 10
                if (historyNames.any {
                        it.isNotBlank() &&
                            item.name.lowercase().contains(
                                it.take(12)) }) value += 30
                return value
            }
            val items = synchronized(found) { found.toList() }
                .filter { !it.adult || adultAllowed() }
                .distinctBy { it.kind + ":" + it.id + ":" +
                    it.name.lowercase() }
                .sortedByDescending { score(it) }
                .take(120)
            if (items.isEmpty()) {
                if (final) toast("Nada para recomendar agora")
                return
            }
            // Primeira resposta ja mostra; a segunda so anexa
            // os novos (sem roubar foco/rolagem de quem navega).
            if (adapter.itemCount == 0) {
                adapter.setItems(items)
            } else {
                val have = adapter.snapshot().map {
                    it.kind + ":" + it.id + ":" +
                        it.name.lowercase()
                }.toSet()
                adapter.appendItems(items.filter {
                    (it.kind + ":" + it.id + ":" +
                        it.name.lowercase()) !in have
                }.take(maxOf(0, 120 - adapter.itemCount)))
            }
            prefetchCovers(items, 342, 8)
        }
        for (kind in listOf("movie", "series")) {
            Api.get("/api/catalog?kind=$kind&mode=items" +
                    "&limit=80&offset=0") { json ->
                synchronized(found) {
                    found.addAll(parseItems(json, kind))
                }
                runOnUiThread {
                    pending--
                    publish(pending <= 0)
                }
            }
        }
    }

    // ---------- canais: categorias | lista | previa 16:9 ----------
    private fun renderLive(body: FrameLayout) {
        stopPlayback()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL

        val catList = RecyclerView(this)
        catList.layoutManager = LinearLayoutManager(this)
        fastList(catList)
        val chanList = RecyclerView(this)
        val chanLayout = LinearLayoutManager(this)
        chanList.layoutManager = chanLayout
        fastList(chanList)

        val previewCol = LinearLayout(this)
        previewCol.orientation = LinearLayout.VERTICAL
        previewHolder = FrameLayout(this)
        previewHolder!!.setBackgroundColor(Color.BLACK)
        previewHolder!!.isFocusable = true
        previewHolder!!.isClickable = true
        previewHolder!!.setOnClickListener {
            currentItem?.let { openFullscreen(it) }
        }
        installPlayerGestures(previewHolder!!)
        previewName = text("Carregando...", 16f, Color.WHITE, true)
        previewName!!.setPadding(dp(8), dp(8), dp(8), dp(4))
        val hint = text("Um toque: prévia · Dois toques: tela cheia", 12f, silver)
        hint.setPadding(dp(8), 0, dp(8), dp(8))
        previewCol.addView(previewHolder,
            LinearLayout.LayoutParams(-1, dp(240)))
        previewCol.addView(previewName)
        previewCol.addView(hint)

        row.addView(catList, LinearLayout.LayoutParams(0, -1, 0.22f))
        row.addView(chanList, LinearLayout.LayoutParams(0, -1, 0.36f))
        row.addView(previewCol, LinearLayout.LayoutParams(0, -1, 0.42f))
        body.addView(row, FrameLayout.LayoutParams(-1, -1))

        val allChannels = mutableListOf<Item>()
        var showingAll = true
        var selectedCategory = ""
        var categoryOffset = 0
        var categoryLoading = false
        var categoryExhausted = false
        var categoriesShown = false
        val chanAdapter = ChannelAdapter(emptyList(),
            onFocus = { item -> previewChannel(item) },
            onClick = { item ->
                if (currentItem?.ref == item.ref && wantPlay) {
                    openFullscreen(item)
                } else previewChannel(item)
            })
        chanList.adapter = chanAdapter
        fun visibleOf(list: List<Item>) =
            list.filter { !it.adult || adultAllowed() }
        fun showChannels(list: List<Item>) {
            val visible = visibleOf(list)
            channelQueue = visible
            chanAdapter.setItems(visible)
            prefetchCovers(visible, 185, 8)
        }
        fun loadCategoryPage() {
            if (showingAll || categoryLoading ||
                categoryExhausted) return
            categoryLoading = true
            val catId = selectedCategory
            val at = categoryOffset
            Api.get("/api/catalog?kind=live&mode=items&limit=120" +
                "&offset=$at&categoryId=" + Api.enc(catId)) { json ->
                val items = parseItems(json, "live")
                val total = json?.optInt("total") ?: 0
                runOnUiThread {
                    if (currentTab != "live" || showingAll ||
                        selectedCategory != catId) {
                        return@runOnUiThread
                    }
                    categoryLoading = false
                    categoryOffset = at + items.size
                    if (items.size < 120 ||
                        (total > 0 && categoryOffset >= total)) {
                        categoryExhausted = true
                    }
                    previewName!!.text = "Toque num canal"
                    val visible = visibleOf(items)
                    if (at == 0) {
                        channelQueue = visible
                        chanAdapter.setItems(visible)
                    } else {
                        channelQueue = channelQueue + visible
                        chanAdapter.appendItems(visible)
                    }
                    prefetchCovers(visible, 185, 8)
                }
            }
        }
        chanList.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView,
                                        dx: Int, dy: Int) {
                    if (dy <= 0 || showingAll) return
                    val last = chanLayout
                        .findLastVisibleItemPosition()
                    if (last >= chanAdapter.itemCount - 12) {
                        loadCategoryPage()
                    }
                }
            })
        fun showCategories(json: JSONObject?) {
            if (categoriesShown || currentTab != "live") return
            val cats = parseCategories(json)
                .filter { adultAllowed() || !isAdultText(it.name) }
            if (cats.isEmpty()) return
            categoriesShown = true
            val entries = listOf(Category("", "Todos", 0)) + cats
            catList.adapter = CategoryAdapter(entries) { cat ->
                if (cat.id.isBlank()) {
                    showingAll = true
                    selectedCategory = ""
                    showChannels(allChannels)
                } else {
                    showingAll = false
                    selectedCategory = cat.id
                    categoryOffset = 0
                    categoryLoading = false
                    categoryExhausted = false
                    previewName!!.text = "Carregando..."
                    chanAdapter.setItems(emptyList())
                    loadCategoryPage()
                }
            }
            // Foco nasce em Todos, igual ao site: abrir a grade
            // nao dispara previa/player sozinho e nao trava.
            handler.postDelayed({
                catList.getChildAt(0)?.requestFocus()
            }, 80)
        }
        // Uma leitura so: a resposta de itens ja traz as
        // categorias com contagem. Antes eram duas leituras
        // paralelas da lista inteira e a grade demorava.
        // Primeira pagina leve (80) desenha logo; o resto
        // anexa atras, em lotes, sem bloquear a tela.
        fun loadLivePage(offset: Int, limit: Int) {
            Api.get("/api/catalog?kind=live&mode=items" +
                "&limit=$limit&offset=$offset") { json ->
                val items = parseItems(json, "live")
                val total = json?.optInt("total") ?: 0
                runOnUiThread {
                    if (currentTab != "live") return@runOnUiThread
                    showCategories(json)
                    val known = allChannels.map { it.ref }.toSet()
                    val fresh = items.filter { it.ref !in known }
                    allChannels.addAll(fresh)
                    if (offset == 0) {
                        previewName!!.text = "Toque num canal"
                        if (showingAll) showChannels(allChannels)
                    } else if (showingAll) {
                        val visible = visibleOf(fresh)
                        channelQueue = channelQueue + visible
                        chanAdapter.appendItems(visible)
                        prefetchCovers(visible, 185, 8)
                    }
                    val next = offset + items.size
                    if (items.isNotEmpty() && next < 600 &&
                        (total <= 0 || next < total)) {
                        handler.postDelayed({
                            if (currentTab == "live") {
                                loadLivePage(next, 220)
                            }
                        }, 350)
                    }
                }
            }
        }
        loadLivePage(0, 80)
    }

    // ---------- filmes / series ----------
    private fun renderVod(body: FrameLayout, kind: String) {
        stopPlayback()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val catList = RecyclerView(this)
        catList.layoutManager = LinearLayoutManager(this)
        fastList(catList)
        val grid = RecyclerView(this)
        val gridLayout = GridLayoutManager(this, 5)
        grid.layoutManager = gridLayout
        fastList(grid)
        val adapter = PosterAdapter(emptyList()) { openDetails(it) }
        grid.adapter = adapter
        row.addView(catList, LinearLayout.LayoutParams(0, -1, 0.22f))
        row.addView(grid, LinearLayout.LayoutParams(0, -1, 0.78f))
        body.addView(row, FrameLayout.LayoutParams(-1, -1))

        var generation = 0
        var offset = 0
        var loading = false
        var exhausted = false
        var categoryId = ""
        var categoriesShown = false
        lateinit var loadItems: (String) -> Unit
        fun loadPage() {
            if (loading || exhausted) return
            loading = true
            val gen = generation
            val at = offset
            val path = "/api/catalog?kind=$kind&mode=items" +
                "&limit=60&offset=$at" +
                if (categoryId.isNotBlank())
                    "&categoryId=" + Api.enc(categoryId) else ""
            Api.get(path) { json ->
                val raw = parseItems(json, kind)
                val total = json?.optInt("total") ?: 0
                val items = raw.filter {
                    !it.adult || adultAllowed() }
                runOnUiThread {
                    if (currentTab != kind || gen != generation) {
                        return@runOnUiThread
                    }
                    loading = false
                    offset = at + raw.size
                    if (raw.size < 60 ||
                        (total > 0 && offset >= total)) {
                        exhausted = true
                    }
                    // Categorias vem na mesma resposta: sem
                    // segunda leitura paralela da lista.
                    if (!categoriesShown) {
                        val cats = parseCategories(json).filter {
                            adultAllowed() || !isAdultText(it.name)
                        }
                        if (cats.isNotEmpty()) {
                            categoriesShown = true
                            catList.adapter = CategoryAdapter(
                                listOf(Category("", "Todos", 0)) +
                                    cats) { loadItems(it.id) }
                        }
                    }
                    if (at == 0) adapter.setItems(items)
                    else adapter.appendItems(items)
                    prefetchCovers(items, 342, 8)
                }
            }
        }
        loadItems = { catId: String ->
            generation++
            categoryId = catId
            offset = 0
            loading = false
            exhausted = false
            adapter.setItems(emptyList())
            loadPage()
        }
        grid.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView,
                                        dx: Int, dy: Int) {
                    if (dy <= 0) return
                    val last = gridLayout
                        .findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 15) loadPage()
                }
            })
        loadItems("")
    }

    // Infantil/Animes/Novelas/Doramas organizados igual
    // Filmes/Series (dono, 2026-12-19): categorias reais a
    // esquerda com contagem, grade a direita. Novelas,
    // Doramas e Animes vem classificados do servidor
    // (mode=novelas/doramas/animes: a BIT chama anime de
    // "Crunchyroll" e dorama de "Doramas Viki").
    // Serie tem referencia vazia: deduplicar por tipo+id,
    // nunca pela referencia, senao sobra 1 item so.
    private fun renderTheme(body: FrameLayout, theme: String) {
        stopPlayback()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val catList = RecyclerView(this)
        catList.layoutManager = LinearLayoutManager(this)
        fastList(catList)
        val grid = RecyclerView(this)
        grid.layoutManager = GridLayoutManager(this, 5)
        fastList(grid)
        row.addView(catList, LinearLayout.LayoutParams(0, -1, 0.22f))
        row.addView(grid, LinearLayout.LayoutParams(0, -1, 0.78f))
        body.addView(row, FrameLayout.LayoutParams(-1, -1))

        // Catalogo progressivo: a primeira pagina ja aparece
        // na grade; as seguintes anexam atras, sem esperar
        // ate 4800 itens por tipo para mostrar qualquer coisa.
        val allItems = mutableListOf<Item>()
        val seen = mutableSetOf<String>()
        var selected = "all"
        var pending = 0
        var finished = false
        fun matches(item: Item): Boolean = when {
            selected.startsWith("kind:") ->
                item.kind == selected.removePrefix("kind:")
            selected.startsWith("cat:") ->
                item.categoryName == selected.removePrefix("cat:")
            else -> true
        }
        val gridAdapter = PosterAdapter(emptyList()) {
            if (it.kind == "live") openFullscreen(it)
            else openDetails(it)
        }
        grid.adapter = gridAdapter
        val catAdapter = CategoryAdapter(
            listOf(Category("", "Carregando...", 0))) { cat ->
            selected = cat.id
            gridAdapter.setItems(allItems.filter { matches(it) })
            prefetchCovers(gridAdapter.snapshot(), 342, 8)
        }
        catList.adapter = catAdapter

        fun refreshCategories(force: Boolean) {
            if (allItems.isEmpty()) return
            if (!force && catList.hasFocus()) return
            val entries = mutableListOf(
                Category("all", "Todas", allItems.size))
            for ((kind, label) in listOf(
                    "series" to "Séries", "movie" to "Filmes",
                    "live" to "Canais")) {
                val total = allItems.count { it.kind == kind }
                if (total > 0) entries.add(
                    Category("kind:$kind", label, total))
            }
            allItems.groupingBy { it.categoryName }
                .eachCount()
                .filterKeys { it.isNotBlank() }
                .toSortedMap()
                .forEach { (name, total) ->
                    entries.add(Category("cat:$name", name, total))
                }
            catAdapter.setItems(entries)
        }
        fun addPage(items: List<Item>) {
            if (currentTab != theme) return
            val fresh = items.filter { item ->
                !item.adult && seen.add(
                    item.kind + ":" + item.id + ":" +
                        item.name.lowercase())
            }
            if (fresh.isEmpty()) return
            val first = allItems.isEmpty()
            allItems.addAll(fresh)
            gridAdapter.appendItems(fresh.filter { matches(it) })
            prefetchCovers(fresh, 342, 8)
            if (first) refreshCategories(force = true)
        }
        fun finish() {
            if (finished || currentTab != theme) return
            finished = true
            if (allItems.isEmpty()) {
                toast("Nada nesta aba neste servidor")
                catAdapter.setItems(emptyList())
                return
            }
            refreshCategories(force = true)
            // Ordem final igual a de antes, so se ninguem
            // estiver navegando na grade agora.
            if (!grid.hasFocus()) {
                val kindOrder = mapOf(
                    "series" to 0, "movie" to 1, "live" to 2)
                val sorted = allItems.sortedWith(
                    compareBy<Item>(
                        { kindOrder[it.kind] ?: 9 },
                        { it.name.lowercase() }))
                allItems.clear()
                allItems.addAll(sorted)
                gridAdapter.setItems(
                    allItems.filter { matches(it) })
            }
        }
        fun jobDone() {
            runOnUiThread {
                pending--
                if (pending <= 0) finish()
            }
        }

        val mode = when (theme) {
            "anime" -> "animes"
            "novelas" -> "novelas"
            "doramas" -> "doramas"
            else -> null
        }
        if (mode != null) {
            // Paginas em fila por tipo (240, depois 480 ate
            // 4800): mostra a primeira e anexa o resto.
            fun fetchPage(kind: String, offset: Int, limit: Int) {
                Api.get("/api/catalog?kind=$kind&mode=$mode" +
                        "&limit=$limit&offset=$offset") { json ->
                    val items = parseItems(json, kind)
                    val total = json?.optInt("total") ?: 0
                    runOnUiThread { addPage(items) }
                    val next = offset + items.size
                    if (items.size >= limit && next < 4800 &&
                        (total <= 0 || next < total) &&
                        currentTab == theme) {
                        fetchPage(kind, next, 240)
                    } else {
                        jobDone()
                    }
                }
            }
            for (kind in listOf("series", "movie", "live")) {
                pending++
                fetchPage(kind, 0, 120)
            }
            return
        }
        // Infantil: categorias reais da lista que combinam;
        // cada categoria que chega ja entra na grade.
        val pattern = Regex(
            "infantil|crian|kids|desenho|animação|animacao|" +
                "família|familia|cartoon|gloob|tooncast",
            RegexOption.IGNORE_CASE)
        for (kind in listOf("series", "movie", "live")) {
            pending++
            Api.get("/api/catalog?kind=$kind&mode=categories" +
                    "&counts=1") { json ->
                val cats = parseCategories(json).filter {
                    pattern.containsMatchIn(it.name) &&
                        !isAdultText(it.name)
                }
                if (cats.isEmpty()) {
                    jobDone()
                    return@get
                }
                runOnUiThread { pending += cats.size }
                for (cat in cats) {
                    Api.get("/api/catalog?kind=$kind&mode=items" +
                            "&limit=240&categoryId=" +
                            Api.enc(cat.id)) { itemJson ->
                        val items = parseItems(itemJson, kind)
                        runOnUiThread { addPage(items) }
                        jobDone()
                    }
                }
                jobDone()
            }
        }
    }

    private fun renderSearch(body: FrameLayout) {
        stopPlayback()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), dp(8))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val input = EditText(this)
        input.hint = "Pesquisar filmes, séries, canais"
        input.setTextColor(Color.WHITE)
        input.setHintTextColor(silver)
        input.background = bg(navy2, 10)
        input.setPadding(dp(14), dp(10), dp(14), dp(10))
        val grid = RecyclerView(this)
        grid.layoutManager = GridLayoutManager(this, 5)
        fastList(grid)
        val go = focusable("Buscar", 16f) {
            val q = input.text.toString().trim()
            if (q.length < 2) { toast("Digite pelo menos 2 letras"); return@focusable }
            Api.get("/api/search?q=" + Api.enc(q)) { json ->
                val items = parseItems(json, "movie")
                    .filter { !it.adult || adultAllowed() }
                runOnUiThread {
                    if (currentTab != "explorar") return@runOnUiThread
                    grid.adapter = PosterAdapter(items) {
                        if (it.kind == "live") openFullscreen(it) else openDetails(it)
                    }
                    if (items.isEmpty()) toast("Nada encontrado")
                }
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(go)
        col.addView(row)
        col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    // ---------- detalhes / episodios ----------
    private fun openDetails(item: Item) {
        if (item.adult && !adultAllowed()) { askPin { openDetails(item) }; return }
        val overlay = FrameLayout(this)
        overlay.setBackgroundColor(navy)
        overlay.isFocusable = true
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(28), dp(18), dp(28), dp(18))
        col.addView(text(item.name, 28f, Color.WHITE, true))
        val meta = text(listOf(item.categoryName, item.genre)
            .filter { it.isNotBlank() }.joinToString(" · "), 14f, silver)
        col.addView(meta)
        val plot = text("Carregando...", 15f, silver)
        plot.setPadding(0, dp(12), 0, dp(12))
        col.addView(plot)
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        val watch = focusable("ASSISTIR", 18f) {
            if (item.ref.isNotBlank()) {
                root.removeView(overlay)
                openFullscreen(item)
            } else toast("Carregando episódios...")
        }
        actions.addView(watch)
        actions.addView(focusable("Favoritar", 16f) {
            val key = "fav_" + item.ref.hashCode()
            val now = !prefs().getBoolean(key, false)
            prefs().edit().putBoolean(key, now)
                .putString(key + "_name", item.name).apply()
            toast(if (now) "Favoritado" else "Removido dos favoritos")
        })
        actions.addView(focusable("Voltar", 16f) { root.removeView(overlay) })
        col.addView(actions)
        val episodes = RecyclerView(this)
        episodes.layoutManager = LinearLayoutManager(this)
        col.addView(episodes, LinearLayout.LayoutParams(-1, 0, 1f))
        overlay.addView(col, FrameLayout.LayoutParams(-1, -1))
        overlay.tag = "overlay"
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        watch.requestFocus()

        Api.get("/api/details?kind=" + Api.enc(item.kind) +
            "&id=" + Api.enc(item.id)) { json ->
            runOnUiThread {
                if (json == null || !json.optBoolean("ok")) {
                    plot.text = ""
                    return@runOnUiThread
                }
                val d = json.optJSONObject("details") ?: json
                plot.text = d.optString("plot")
                    .ifBlank { d.optString("description") }
                    .ifBlank { d.optString("synopsis") }
                val seasons = d.optJSONArray("seasons") ?: return@runOnUiThread
                val eps = mutableListOf<Item>()
                for (s in 0 until seasons.length()) {
                    val season = seasons.optJSONObject(s) ?: continue
                    val arr = season.optJSONArray("episodes") ?: continue
                    for (e in 0 until arr.length()) {
                        val ep = arr.optJSONObject(e) ?: continue
                        val name = ep.optString("name")
                            .ifBlank { ep.optString("title") }
                            .ifBlank { "Episódio ${e + 1}" }
                        eps.add(Item(ep.optString("id"),
                            "T${s + 1} · $name", item.cover,
                            ep.optString("url"), item.categoryName,
                            item.genre, "episode"))
                    }
                }
                if (eps.isNotEmpty()) {
                    episodes.adapter = ChannelAdapter(eps, {}, { ep ->
                        root.removeView(overlay)
                        openFullscreen(ep)
                    })
                }
            }
        }
    }

    private fun askPin(after: () -> Unit) {
        if (currentProfileKids()) {
            toast("Perfil infantil: adulto escondido.")
            return
        }
        if (!parentalEnabled()) {
            adultUnlocked = true
            after()
            return
        }
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_NUMBER or
            InputType.TYPE_NUMBER_VARIATION_PASSWORD
        input.hint = "PIN"
        AlertDialog.Builder(this)
            .setTitle("Conteúdo com PIN")
            .setView(input)
            .setPositiveButton("Desbloquear") { _, _ ->
                val pin = prefs().getString("pin", "0000") ?: "0000"
                if (input.text.toString() == pin) {
                    adultUnlocked = true
                    after()
                } else toast("PIN incorreto")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- servidores / conta / ajustes ----------
    private fun showServers() {
        val overlay = overlayPanel("Trocar Servidor")
        val list = overlay.second
        list.addView(text("Carregando...", 15f, silver))
        Api.post("/api/servers", JSONObject().put("addedOnly", true)) { json ->
            runOnUiThread {
                list.removeAllViews()
                val arr = json?.optJSONArray("servers")
                if (arr == null || arr.length() == 0) {
                    list.addView(text("Nenhum servidor adicionado.", 15f, silver))
                    return@runOnUiThread
                }
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val name = s.optString("name")
                        .ifBlank { s.optString("label") }
                    val id = s.optString("id")
                    val current = s.optBoolean("current") ||
                        name.equals(serverLabel, true)
                    val status = s.optString("status")
                    val label = (if (current) "● " else "") + name +
                        if (status.isNotBlank()) " · $status" else ""
                    val b = focusable(label, 17f) {
                        if (current) return@focusable
                        toast("Trocando...")
                        Api.post("/api/servers/switch",
                            JSONObject().put("serverId", id)) { switched ->
                            runOnUiThread {
                                if (switched != null &&
                                    switched.optBoolean("ok")) {
                                    serverLabel =
                                        switched.optString("serverLabel")
                                            .ifBlank { name }
                                    serverLabelView?.text = "  ● $serverLabel"
                                    toast("Servidor trocado")
                                    closeOverlays()
                                    showCatalog(currentTab)
                                } else toast("Não consegui trocar agora")
                            }
                        }
                    }
                    if (current) b.setTextColor(green)
                    list.addView(b)
                }
                findFirstFocusable(list)?.requestFocus()
            }
        }
    }

    private fun overlayPanel(title: String): Pair<FrameLayout, LinearLayout> {
        val overlay = FrameLayout(this)
        overlay.setBackgroundColor(navy)
        overlay.tag = "overlay"
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(28), dp(18), dp(28), dp(18))
        col.addView(text(title, 26f, Color.WHITE, true))
        val scroll = ScrollView(this)
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        scroll.addView(list)
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(focusable("Voltar", 16f) { root.removeView(overlay) })
        overlay.addView(col, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        return overlay to list
    }

    private fun closeOverlays() {
        val toRemove = mutableListOf<View>()
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v.tag == "overlay" || v.tag == "fullscreen" ||
                v.tag == "channel-grid") toRemove.add(v)
        }
        toRemove.forEach { root.removeView(it) }
        fullscreenHolder = null
        fullscreenTitle = null
        channelGridHolder = null
    }

    private fun expiryFormatted(): String {
        val ms = expiryAtMs()
        if (ms <= 0) return ""
        val format = java.text.SimpleDateFormat(
            "dd/MM/yyyy 'às' HH:mm", java.util.Locale("pt", "BR"))
        format.timeZone =
            java.util.TimeZone.getTimeZone("America/Bahia")
        return format.format(java.util.Date(ms))
    }

// ---------- perfis / parental / historico ----------
    private fun profiles(): MutableList<JSONObject> {
        val out = mutableListOf<JSONObject>()
        try {
            val arr = org.json.JSONArray(
                prefs().getString("profiles", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { out.add(it) }
            }
        } catch (e: Exception) { }
        if (out.isEmpty()) {
            out.add(JSONObject().put("name",
                clientName.ifBlank { "Principal" })
                .put("kids", false))
            saveProfiles(out)
        }
        return out
    }

    private fun saveProfiles(list: List<JSONObject>) {
        val arr = org.json.JSONArray()
        list.forEach { arr.put(it) }
        prefs().edit().putString("profiles", arr.toString()).apply()
    }

    private fun currentProfile(): JSONObject {
        val list = profiles()
        val name = prefs().getString("profile_current", "") ?: ""
        return list.firstOrNull {
            it.optString("name") == name
        } ?: list[0]
    }

    private fun currentProfileKids(): Boolean =
        currentProfile().optBoolean("kids")

    private fun parentalEnabled(): Boolean =
        prefs().getBoolean("parental_enabled", true)

    private fun adultAllowed(): Boolean =
        !currentProfileKids() &&
            (!parentalEnabled() || adultUnlocked)

    private fun historyKey(): String =
        "history_" + currentProfile().optString("name").hashCode()

    private fun recordHistory(item: Item) {
        try {
            val old = org.json.JSONArray(
                prefs().getString(historyKey(), "[]") ?: "[]")
            val arr = org.json.JSONArray()
            arr.put(JSONObject()
                .put("name", item.name)
                .put("kind", item.kind)
                .put("at", System.currentTimeMillis()))
            var added = 1
            for (i in 0 until old.length()) {
                val entry = old.optJSONObject(i) ?: continue
                if (entry.optString("name") == item.name) continue
                if (added >= 50) break
                arr.put(entry); added++
            }
            prefs().edit().putString(
                historyKey(), arr.toString()).apply()
        } catch (e: Exception) { }
    }

    private fun historyEntries(): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        try {
            val arr = org.json.JSONArray(
                prefs().getString(historyKey(), "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { out.add(it) }
            }
        } catch (e: Exception) { }
        return out
    }

    private fun accountSection(list: LinearLayout, title: String) {
        val header = text(title, 19f, cyan, true)
        header.setPadding(0, dp(20), 0, dp(8))
        list.addView(header)
    }

    private fun addProfileDialog() {
        if (profiles().size >= 6) {
            toast("Limite de 6 perfis neste aparelho.")
            return
        }
        val input = EditText(this)
        input.hint = "Nome do perfil"
        AlertDialog.Builder(this)
            .setTitle("Adicionar perfil")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) {
                    toast("Digite o nome do perfil.")
                    return@setPositiveButton
                }
                val list = profiles()
                if (list.any { it.optString("name") == name }) {
                    toast("Já existe perfil com esse nome.")
                    return@setPositiveButton
                }
                list.add(JSONObject().put("name", name)
                    .put("kids", false))
                saveProfiles(list)
                prefs().edit().putString(
                    "profile_current", name).apply()
                adultUnlocked = false
                closeOverlays(); showAccount()
                toast("Perfil $name criado.")
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun showAccount() {
        val (_, list) = overlayPanel("Minha Conta")
        val profile = currentProfile()
        val profileName = profile.optString("name")

        accountSection(list, "Quem está assistindo?")
        for (entry in profiles()) {
            val name = entry.optString("name")
            val kids = entry.optBoolean("kids")
            val mark = if (name == profileName) "● " else "○ "
            list.addView(focusable(
                mark + name + if (kids) " · Infantil" else "",
                16f) {
                prefs().edit().putString(
                    "profile_current", name).apply()
                adultUnlocked = false
                closeOverlays(); showAccount()
                toast("Assistindo como $name")
            })
        }
        list.addView(focusable("+ Adicionar perfil", 16f) {
            addProfileDialog()
        })
        list.addView(focusable(
            if (profile.optBoolean("kids"))
                "Perfil atual: Infantil (toque p/ normal)"
            else "Perfil atual: Normal (toque p/ infantil)",
            15f) {
            val all = profiles()
            all.forEach {
                if (it.optString("name") == profileName) {
                    it.put("kids", !it.optBoolean("kids"))
                }
            }
            saveProfiles(all)
            adultUnlocked = false
            closeOverlays(); showAccount()
        })
        if (profiles().size > 1) {
            list.addView(focusable("Remover perfil atual", 15f) {
                AlertDialog.Builder(this)
                    .setTitle("Remover perfil $profileName?")
                    .setMessage("O histórico deste perfil " +
                        "também será apagado.")
                    .setPositiveButton("Remover") { _, _ ->
                        prefs().edit().remove(historyKey()).apply()
                        val all = profiles().filter {
                            it.optString("name") != profileName
                        }
                        saveProfiles(all)
                        prefs().edit().putString("profile_current",
                            all.firstOrNull()
                                ?.optString("name") ?: "").apply()
                        closeOverlays(); showAccount()
                    }
                    .setNegativeButton("Cancelar", null).show()
            })
        }

        accountSection(list, "Conta")
        list.addView(text(
            "Cliente: " + clientName.ifBlank { "—" }, 17f))
        list.addView(text("Perfil: $profileName", 17f))
        list.addView(text("MAC: $mac", 17f))
        list.addView(text("Servidor: " +
            serverLabel.ifBlank { "—" }, 17f, green))
        if (expiryFormatted().isNotBlank()) {
            list.addView(text(
                "Vence: ${expiryFormatted()}", 17f))
        }
        list.addView(focusable("Trocar Servidor", 16f) {
            closeOverlays(); showServers()
        })

        accountSection(list, "Controle parental")
        list.addView(text(
            if (currentProfileKids())
                "Perfil infantil: conteúdo adulto escondido."
            else if (!parentalEnabled())
                "Desligado: adulto sem PIN."
            else if (adultUnlocked)
                "Ligado: adulto desbloqueado nesta abertura."
            else "Ligado: adulto pede PIN.",
            15f, silver))
        list.addView(focusable(
            if (parentalEnabled())
                "Desligar controle parental (PIN)"
            else "Ligar controle parental", 16f) {
            if (parentalEnabled()) {
                askPin {
                    prefs().edit().putBoolean(
                        "parental_enabled", false).apply()
                    closeOverlays(); showAccount()
                    toast("Controle parental desligado.")
                }
            } else {
                prefs().edit().putBoolean(
                    "parental_enabled", true).apply()
                adultUnlocked = false
                closeOverlays(); showAccount()
                toast("Controle parental ligado.")
            }
        })
        list.addView(focusable("Desbloquear adulto com PIN", 16f) {
            askPin {
                closeOverlays(); showAccount()
                toast("Adulto desbloqueado nesta abertura")
            }
        })
        list.addView(focusable("Trocar PIN parental", 16f) {
            val input = EditText(this)
            input.inputType = InputType.TYPE_CLASS_NUMBER
            input.hint = "Novo PIN"
            AlertDialog.Builder(this)
                .setTitle("Novo PIN parental")
                .setView(input)
                .setPositiveButton("Salvar") { _, _ ->
                    val v = input.text.toString().trim()
                    if (v.length >= 4) {
                        prefs().edit().putString("pin", v).apply()
                        toast("PIN salvo")
                    } else toast("PIN precisa de 4 números")
                }
                .setNegativeButton("Cancelar", null).show()
        })
        list.addView(focusable("Bloquear adulto agora", 16f) {
            adultUnlocked = false
            closeOverlays(); showAccount()
            toast("Adulto bloqueado.")
        })

        accountSection(list, "Histórico")
        val history = historyEntries()
        if (history.isEmpty()) {
            list.addView(text(
                "Nada assistido ainda neste perfil.",
                15f, silver))
        } else {
            val format = java.text.SimpleDateFormat(
                "dd/MM HH:mm", java.util.Locale("pt", "BR"))
            format.timeZone =
                java.util.TimeZone.getTimeZone("America/Bahia")
            for (entry in history.take(30)) {
                val kind = when (entry.optString("kind")) {
                    "live" -> "Canal"
                    "movie" -> "Filme"
                    "episode", "series" -> "Série"
                    else -> entry.optString("kind")
                }
                val whenText = format.format(
                    java.util.Date(entry.optLong("at")))
                list.addView(text(
                    "• ${entry.optString("name")} · $kind · " +
                        whenText, 15f, silver))
            }
            list.addView(focusable("Limpar histórico", 16f) {
                AlertDialog.Builder(this)
                    .setTitle("Limpar histórico?")
                    .setMessage("Apaga o que $profileName " +
                        "assistiu neste aparelho.")
                    .setPositiveButton("Limpar") { _, _ ->
                        prefs().edit().remove(historyKey()).apply()
                        closeOverlays(); showAccount()
                        toast("Histórico limpo.")
                    }
                    .setNegativeButton("Cancelar", null).show()
            })
        }

        accountSection(list, "Sessão")
        list.addView(focusable("SAIR", 16f) {
            closeOverlays(); showEntry(autoTry = false)
        })
    }

    private fun showSettings() {
        val (_, list) = overlayPanel("Ajustes")
        list.addView(text("Reprodutor: Nativo Media3 · .ts direto · " +
            "anti-travamento ligado", 15f, silver))
        list.addView(focusable("Usar MAC já ativado", 16f) {
            closeOverlays(); askExistingMac()
        })
        list.addView(focusable("Desbloquear adulto com PIN", 16f) {
            askPin { toast("Adulto desbloqueado nesta abertura") }
        })
        list.addView(focusable("Trocar PIN adulto", 16f) {
            val input = EditText(this)
            input.inputType = InputType.TYPE_CLASS_NUMBER
            input.hint = "Novo PIN"
            AlertDialog.Builder(this).setTitle("Novo PIN adulto")
                .setView(input)
                .setPositiveButton("Salvar") { _, _ ->
                    val v = input.text.toString().trim()
                    if (v.length >= 4) {
                        prefs().edit().putString("pin", v).apply()
                        toast("PIN salvo")
                    } else toast("PIN precisa de 4 números")
                }
                .setNegativeButton("Cancelar", null).show()
        })
    }

    // ---------- player nativo Media3 ----------
    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            // Nasce curto para o primeiro quadro sair logo; depois
            // guarda mais para oscilacao nao virar travamento.
            .setBufferDurationsMs(5000, 45000, 500, 1000)
            .setTargetBufferBytes(48 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android TV) NuvioPlayNativo")
            .setConnectTimeoutMs(3500)
            .setReadTimeoutMs(7000)
            .setAllowCrossProtocolRedirects(true)
        val p = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        p.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
        p.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                // Aspect real do video (ex.: 1920x800): reajusta
                // a moldura FIT e forca novo layout, para a
                // superficie nunca ficar colapsada numa faixa.
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val ratio = if (videoSize.pixelWidthHeightRatio > 0) {
                        videoSize.pixelWidthHeightRatio
                    } else 1f
                    lastVideoAspect =
                        videoSize.width * ratio / videoSize.height
                    handler.post {
                        playerView?.setAspectRatio(lastVideoAspect)
                        playerView?.requestLayout()
                        textureView?.requestLayout()
                        (playerView?.parent as? View)?.requestLayout()
                    }
                }
            }
            override fun onCues(cueGroup: CueGroup) {
                subtitleView?.setCues(cueGroup.cues)
            }
            override fun onPlayerError(error: PlaybackException) {
                handler.post { tryNextCandidate("erro") }
            }
            override fun onTracksChanged(tracks: Tracks) {
                handler.post { syncVodControls() }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handler.post { syncVodControls() }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    reconnects = 0
                    bufferingSeconds = 0
                    loadingView?.visibility = View.GONE
                    handler.post { warmZapNeighbors() }
                }
                if (state == Player.STATE_BUFFERING && wantPlay) {
                    loadingView?.visibility = View.VISIBLE
                }
            }
        })
        player = p
        return p
    }

    private fun attachPlayerView(holder: FrameLayout) {
        val p = ensurePlayer()
        var frame = playerView
        if (frame == null) {
            // TextureView (nao SurfaceView) dentro da moldura
            // de aspecto FIT do Media3: mover previa->tela
            // cheia nao colapsa a superficie (faixa vertical
            // vermelha no centro, foto do dono 19/12).
            frame = AspectRatioFrameLayout(this)
            frame.setResizeMode(
                AspectRatioFrameLayout.RESIZE_MODE_FIT)
            frame.setAspectRatio(lastVideoAspect)
            frame.setBackgroundColor(Color.BLACK)
            val texture = TextureView(this)
            texture.isClickable = false
            texture.isFocusable = false
            textureView = texture
            frame.addView(texture, FrameLayout.LayoutParams(-1, -1))
            playerView = frame
            installPlayerGestures(frame)
        }
        frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
        frame.setAspectRatio(lastVideoAspect)
        (frame.parent as? ViewGroup)?.removeView(frame)
        holder.addView(frame, FrameLayout.LayoutParams(
            -1, -1, Gravity.CENTER))
        val texture = textureView!!
        p.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
        p.setVideoTextureView(texture)
        // Reanexar apos o layout do novo pai: garante superficie
        // com tamanho real, sem esperar o proximo quadro.
        holder.post {
            if (textureView === texture &&
                frame.parent === holder) {
                p.setVideoTextureView(texture)
                frame.setAspectRatio(lastVideoAspect)
                frame.requestLayout()
                texture.requestLayout()
                holder.requestLayout()
                frame.invalidate()
            }
        }
        var subs = subtitleView
        if (subs == null) {
            subs = SubtitleView(this)
            subs.isClickable = false
            subs.isFocusable = false
            subtitleView = subs
        }
        (subs.parent as? ViewGroup)?.removeView(subs)
        holder.addView(subs, FrameLayout.LayoutParams(-1, -1))
        if (loadingView == null) {
            loadingView = text("Carregando...", 16f, silver)
            loadingView!!.gravity = Gravity.CENTER
            loadingView!!.isClickable = false
            loadingView!!.isFocusable = false
        }
        (loadingView!!.parent as? ViewGroup)?.removeView(loadingView)
        holder.addView(loadingView, FrameLayout.LayoutParams(-1, -1))
        holder.requestLayout()
    }

    // ---------- gestos do dedo (celular/tablet) ----------
    // Previa: dois toques ampliam sem recarregar.
    // Tela cheia canal: 1 toque abre a lista de canais,
    // 2 toques pulam para o proximo canal; arrastar para a
    // esquerda volta para a grade (sem tela preta).
    private fun installPlayerGestures(target: View) {
        var downX = 0f
        var downY = 0f
        var swiped = false
        val detector = GestureDetector(this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (fullscreenHolder != null) {
                        val item = currentItem
                        if (item != null && item.kind != "live") {
                            if (!vodChromeVisible) {
                                // Controles escondidos: o
                                // primeiro toque SO mostra,
                                // nunca pausa o filme.
                                showVodChrome()
                            } else {
                                // Visivel: toque no meio
                                // pausa/continua; fora do meio
                                // mantem e reinicia o prazo.
                                val w = target.width.coerceAtLeast(1)
                                val h = target.height.coerceAtLeast(1)
                                if (e.x > w * 0.22f &&
                                    e.x < w * 0.78f &&
                                    e.y > h * 0.18f &&
                                    e.y < h * 0.82f) {
                                    toggleVodPlayPause()
                                } else {
                                    showVodChrome()
                                }
                            }
                        } else if (channelGridHolder != null) {
                            closeChannelGrid()
                        } else {
                            showFullscreenTitle()
                            openChannelGrid()
                        }
                    } else if (currentItem?.kind == "live") {
                        // 1 clique na previa: grade de canais.
                        openChannelGrid()
                    }
                    return true
                }
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (fullscreenHolder != null) {
                        val item = currentItem
                        if (item != null && item.kind != "live") {
                            // Filme/serie: dois toques nao abrem
                            // grade nem pausam; mostram/mantem
                            // os controles.
                            showVodChrome()
                        } else {
                            // 2 cliques: alterna ampliar/voltar
                            // para a grade com previa.
                            closeChannelGrid()
                            exitFullscreen()
                        }
                    } else {
                        currentItem?.let { openFullscreen(it) }
                    }
                    return true
                }
            })
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y; swiped = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!swiped && fullscreenHolder != null &&
                        dx < -dp(90) && kotlin.math.abs(dx) >
                        kotlin.math.abs(dy) * 1.5f) {
                        swiped = true
                        if (channelGridHolder != null) closeChannelGrid()
                        else exitFullscreen()
                    }
                }
            }
            detector.onTouchEvent(event)
            true
        }
    }

    private fun showFullscreenTitle() {
        if (isVodPlaying()) {
            showVodChrome()
            return
        }
        fullscreenTitle?.visibility = View.VISIBLE
        handler.postDelayed(
            { fullscreenTitle?.visibility = View.GONE }, 3500)
    }

    /** Sai da tela cheia voltando para a previa/grade, sem
     *  recarregar o canal e sem deixar tela preta: remove
     *  TODAS as telas cheias empilhadas (uma escondida sem o
     *  player era a tela preta) e readota o mesmo player. */
    private fun exitFullscreen() {
        closeChannelGrid()
        val holders = mutableListOf<View>()
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v.tag == "fullscreen") holders.add(v)
        }
        holders.forEach { root.removeView(it) }
        fullscreenHolder = null
        fullscreenTitle = null
        vodHideRunnable?.let { handler.removeCallbacks(it) }
        vodHideRunnable = null
        vodChromeVisible = false
        vodScrubbing = false
        vodControls = null; vodSeek = null
        vodTimeNow = null; vodTimeTotal = null
        vodPlayBtn = null; vodCenterBtn = null; vodSubsBtn = null
        vodFavBtn = null; vodBackBtn = null
        content.visibility = View.VISIBLE
        val preview = previewHolder
        if (preview != null && preview.parent != null &&
            currentTab == "live") {
            attachPlayerView(preview)
            preview.requestFocus()
        } else if (entered && currentTab == "live") {
            // Previa antiga fora da tela: remonta a grade de
            // canais em vez de mostrar o fundo vazio/preto.
            showCatalog("live")
        } else {
            stopPlayback()
        }
    }

    private fun closeChannelGrid() {
        channelGridHolder?.let { root.removeView(it) }
        channelGridHolder = null
        fullscreenHolder?.requestFocus()
    }

    /** Grade de canais por cima da tela cheia (1 toque).
     *  Tocar num canal troca na hora, sem sair da tela cheia. */
    private fun openChannelGrid() {
        if (channelGridHolder != null) return
        val item = currentItem
        if (item == null || item.kind != "live" ||
            channelQueue.isEmpty()) {
            showFullscreenTitle()
            return
        }
        val holder = FrameLayout(this)
        holder.tag = "channel-grid"
        holder.setBackgroundColor(Color.argb(225, 4, 18, 46))
        holder.isFocusable = true
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(14), dp(20), dp(14))
        val title = text("Canais · toque para trocar · " +
            "arraste para a esquerda para fechar", 17f, Color.WHITE, true)
        title.setPadding(0, 0, 0, dp(10))
        col.addView(title)
        val grid = RecyclerView(this)
        grid.layoutManager = GridLayoutManager(this, 3)
        fastList(grid)
        grid.adapter = ChannelAdapter(channelQueue,
            onFocus = {},
            onClick = { next ->
                val wasFullscreen = fullscreenHolder != null
                closeChannelGrid()
                if (wasFullscreen) {
                    fullscreenTitle?.text = next.name
                    showFullscreenTitle()
                    if (next.ref != currentItem?.ref) playItem(next)
                } else {
                    previewChannel(next)
                }
            })
        col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        holder.addView(col, FrameLayout.LayoutParams(-1, -1))
        // Arrastar para a esquerda na grade fecha a grade.
        var downX = 0f
        var downY = 0f
        holder.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx < -dp(90) && kotlin.math.abs(dx) >
                        kotlin.math.abs(dy) * 1.5f) closeChannelGrid()
                }
            }
            false
        }
        // A grade tambem observa o arrasto (sem roubar a rolagem).
        grid.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx < -dp(90) && kotlin.math.abs(dx) >
                        kotlin.math.abs(dy) * 1.5f) closeChannelGrid()
                }
            }
            false
        }
        channelGridHolder = holder
        root.addView(holder, FrameLayout.LayoutParams(-1, -1))
        holder.requestFocus()
        val at = channelQueue.indexOfFirst { it.ref == item.ref }
        if (at >= 0) grid.scrollToPosition(at)
    }

    private fun previewChannel(item: Item) {
        if (item.adult && !adultAllowed()) { askPin { previewChannel(item) }; return }
        val holder = previewHolder ?: return
        previewName?.text = item.name
        attachPlayerView(holder)
        playItem(item)
    }


    // ---------- controles filme/serie ----------
    // Pause no toque no meio (play fica), linha do tempo,
    // -10s/+10s, play/pause e legendas (dono, 2026-12-19).
    private fun vodTimeText(ms: Long): String {
        val total = maxOf(0L, ms / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val sec = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec)
               else "%d:%02d".format(m, sec)
    }

    private fun isVodPlaying(): Boolean {
        val item = currentItem ?: return false
        return item.kind != "live" && fullscreenHolder != null
    }

    private fun syncVodControls() {
        if (!isVodPlaying()) return
        val p = player ?: return
        // Pausado e intencao do cliente (playWhenReady), nao
        // isPlaying: carregando, isPlaying e falso e a bolinha
        // ficava presa no meio mesmo depois do play.
        val paused = !p.playWhenReady
        vodPlayBtn?.text = if (paused) "▶" else "❚❚"
        // Pausado mantem TUDO na tela (titulo, Favoritar,
        // Voltar, barra e centro), sem prazo para sumir.
        if (paused && !vodChromeVisible) showVodChrome()
        val center = vodCenterBtn
        if (center != null &&
            System.currentTimeMillis() >= vodCenterFlashUntil) {
            center.animate().cancel()
            center.alpha = 1f
            center.scaleX = 1f
            center.scaleY = 1f
            center.text = if (paused) "▶" else "❚❚"
            center.visibility =
                if (vodChromeVisible || paused) View.VISIBLE
                else View.GONE
        }
        val duration = p.duration
        vodTimeTotal?.text =
            if (duration > 0) vodTimeText(duration) else "0:00"
        if (!vodScrubbing) {
            vodTimeNow?.text = vodTimeText(p.currentPosition)
            if (duration > 0) {
                vodSeek?.progress =
                    (p.currentPosition * 1000 / duration).toInt()
            }
        }
        updateVodSubtitleButton()
    }

    /** Mostra TUDO do filme/serie (titulo, Favoritar, Voltar,
     *  -10s/+10s, play/pause, timeline, tempos, CC e centro) e,
     *  tocando, agenda sumir tudo em ~3,5s. Pausado nao some.
     *  Cada botao/toque/tecla chama isto e reinicia o prazo. */
    private fun showVodChrome() {
        if (!isVodPlaying()) return
        vodChromeVisible = true
        fullscreenTitle?.visibility = View.VISIBLE
        vodFavBtn?.visibility = View.VISIBLE
        vodBackBtn?.visibility = View.VISIBLE
        vodControls?.visibility = View.VISIBLE
        vodCenterBtn?.visibility = View.VISIBLE
        syncVodControls()
        scheduleVodChromeHide()
    }

    private fun scheduleVodChromeHide() {
        vodHideRunnable?.let { handler.removeCallbacks(it) }
        val p = player ?: return
        if (!p.playWhenReady || vodScrubbing) return
        val hide = Runnable { hideVodChrome() }
        vodHideRunnable = hide
        handler.postDelayed(hide, 3500)
    }

    private fun hideVodChrome() {
        if (!isVodPlaying()) return
        val p = player ?: return
        // Pausado ou arrastando a timeline: nada some.
        if (!p.playWhenReady || vodScrubbing) return
        vodChromeVisible = false
        fullscreenTitle?.visibility = View.GONE
        vodFavBtn?.visibility = View.GONE
        vodBackBtn?.visibility = View.GONE
        vodControls?.visibility = View.GONE
        vodCenterBtn?.animate()?.cancel()
        vodCenterBtn?.alpha = 1f
        vodCenterBtn?.visibility = View.GONE
        // Foco sai dos botoes escondidos: o proximo OK/seta do
        // controle so mostra os controles, sem clicar no escuro.
        val focus = currentFocus
        if (focus != null && focus !== fullscreenHolder &&
            (isDescendant(focus, vodControls) ||
             focus === vodFavBtn || focus === vodBackBtn ||
             focus === vodCenterBtn)) {
            fullscreenHolder?.requestFocus()
        }
    }

    private fun showVodControls() = showVodChrome()

    private fun flashVodCenter(symbol: String) {
        val center = vodCenterBtn ?: return
        center.animate().cancel()
        center.text = symbol
        center.visibility = View.VISIBLE
        center.alpha = 1f
        center.scaleX = 0.86f
        center.scaleY = 0.86f
        vodCenterFlashUntil = System.currentTimeMillis() + 520
        // Play moderno: flash curto que cresce e apaga; tocando,
        // some de vez (mesmo se ainda estiver carregando).
        center.animate().alpha(0f).scaleX(1.28f).scaleY(1.28f)
            .setDuration(520).withEndAction {
                vodCenterFlashUntil = 0L
                syncVodControls()
            }.start()
    }

    private fun toggleVodPlayPause() {
        val p = player ?: return
        if (p.playWhenReady) {
            p.pause()
            flashVodCenter("❚❚")
        } else {
            p.play()
            flashVodCenter("▶")
        }
        showVodChrome()
        syncVodControls()
    }

    private fun seekVodBy(deltaMs: Long) {
        val p = player ?: return
        if (p.duration <= 0) return
        p.seekTo((p.currentPosition + deltaMs)
            .coerceIn(0L, maxOf(0L, p.duration - 1000)))
        showVodControls()
        syncVodControls()
    }

    private data class SubTrack(
        val group: Tracks.Group, val index: Int,
        val label: String, val selected: Boolean)

    private fun vodSubtitleTracks(): List<SubTrack> {
        val p = player ?: return emptyList()
        val out = mutableListOf<SubTrack>()
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                out.add(SubTrack(group, i,
                    format.label ?: format.language
                        ?: "Legenda ${out.size + 1}",
                    group.isTrackSelected(i)))
            }
        }
        return out
    }

    private fun updateVodSubtitleButton() {
        val btn = vodSubsBtn ?: return
        val tracks = vodSubtitleTracks()
        val active = tracks.firstOrNull { it.selected }
        btn.text = when {
            tracks.isEmpty() -> "CC Legendas"
            active != null -> "CC ${active.label}"
            else -> "CC Desligada"
        }
    }

    private fun cycleVodSubtitles() {
        val p = player ?: return
        val tracks = vodSubtitleTracks()
        if (tracks.isEmpty()) {
            toast("Este filme não tem faixa de legenda.")
            showVodControls()
            return
        }
        val activeIndex = tracks.indexOfFirst { it.selected }
        val next = activeIndex + 1
        val builder = p.trackSelectionParameters.buildUpon()
        if (next >= tracks.size) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            toast("Legendas desligadas.")
        } else {
            val track = tracks[next]
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(
                    track.group.mediaTrackGroup, track.index))
            toast("Legenda: ${track.label}")
        }
        p.trackSelectionParameters = builder.build()
        showVodControls()
        handler.postDelayed({ syncVodControls() }, 300)
    }

    private fun buildVodControls(holder: FrameLayout) {
        val center = text("▶", 36f, Color.WHITE, true)
        center.gravity = Gravity.CENTER
        center.setPadding(dp(6), 0, 0, 0)
        center.elevation = dp(14).toFloat()
        val centerBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.argb(150, 14, 116, 144),
                Color.argb(165, 4, 18, 46),
                Color.argb(190, 2, 10, 28)))
        centerBg.shape = GradientDrawable.OVAL
        centerBg.setStroke(dp(1), Color.argb(190, 103, 232, 249))
        center.background = centerBg
        center.isFocusable = true
        center.isClickable = true
        center.visibility = View.GONE
        center.setOnClickListener { toggleVodPlayPause() }
        vodCenterBtn = center
        holder.addView(center, FrameLayout.LayoutParams(
            dp(88), dp(88), Gravity.CENTER))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(14), dp(10), dp(14), dp(12))
        bar.setBackgroundColor(Color.argb(190, 4, 18, 46))
        bar.addView(focusable("⏪ 10s", 14f) { seekVodBy(-10000) })
        val playBtn = focusable("❚❚", 18f) { toggleVodPlayPause() }
        vodPlayBtn = playBtn
        bar.addView(playBtn)
        bar.addView(focusable("10s ⏩", 14f) { seekVodBy(10000) })
        val now = text("0:00", 14f, silver, true)
        now.gravity = Gravity.CENTER
        vodTimeNow = now
        bar.addView(now, LinearLayout.LayoutParams(dp(58), -2))
        val seek = SeekBar(this)
        seek.max = 1000
        seek.isFocusable = true
        vodSeek = seek
        seek.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar2: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val p = player ?: return
                    if (p.duration > 0) {
                        vodTimeNow?.text = vodTimeText(
                            progress.toLong() * p.duration / 1000)
                        // Controle remoto na timeline (sem
                        // arrastar): busca na hora e mantem
                        // os controles na tela.
                        if (!vodScrubbing) {
                            p.seekTo((progress.toLong() *
                                p.duration / 1000).coerceIn(
                                0L, maxOf(0L, p.duration - 1000)))
                            scheduleVodChromeHide()
                        }
                    }
                }
                override fun onStartTrackingTouch(bar2: SeekBar?) {
                    vodScrubbing = true
                    showVodChrome()
                }
                override fun onStopTrackingTouch(bar2: SeekBar?) {
                    val p = player
                    if (p != null && p.duration > 0 && bar2 != null) {
                        p.seekTo((bar2.progress.toLong() *
                            p.duration / 1000).coerceIn(
                            0L, maxOf(0L, p.duration - 1000)))
                    }
                    vodScrubbing = false
                    showVodControls()
                    syncVodControls()
                }
            })
        bar.addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
        val total = text("0:00", 14f, silver, true)
        total.gravity = Gravity.CENTER
        vodTimeTotal = total
        bar.addView(total, LinearLayout.LayoutParams(dp(58), -2))
        val subs = focusable("CC Legendas", 14f) {
            cycleVodSubtitles()
        }
        vodSubsBtn = subs
        bar.addView(subs)
        vodControls = bar
        holder.addView(bar, FrameLayout.LayoutParams(
            -1, -2, Gravity.BOTTOM))
        showVodControls()
    }

    // ---------- aviso de vencimento da lista ----------
    // Ao entrar, horas para vencer contando: aparece 5s,
    // some e volta a cada 1 minuto (dono, 2026-12-19).
    private fun expiryAtMs(): Long {
        val raw = expiresText.trim()
        if (raw.isBlank()) return 0L
        raw.toLongOrNull()?.let {
            return if (it < 100000000000L) it * 1000 else it
        }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd")
        for (pattern in patterns) {
            try {
                val format = java.text.SimpleDateFormat(
                    pattern, java.util.Locale.US)
                format.timeZone =
                    java.util.TimeZone.getTimeZone("America/Bahia")
                val parsed = format.parse(raw)
                if (parsed != null) return parsed.time
            } catch (e: Exception) { }
        }
        return 0L
    }

    private fun startExpiryCountdown() {
        if (expiryLoopRunning) return
        expiryLoopRunning = true
        fun cycle() {
            if (!entered || !expiryLoopRunning) {
                expiryLoopRunning = false
                expiryBanner?.visibility = View.GONE
                return
            }
            val left = expiryAtMs() - System.currentTimeMillis()
            if (left <= 0 || left > 24L * 60 * 60 * 1000) {
                expiryBanner?.visibility = View.GONE
                handler.postDelayed({ cycle() }, 60000)
                return
            }
            var banner = expiryBanner
            if (banner == null) {
                banner = text("", 16f, Color.WHITE, true)
                banner.gravity = Gravity.CENTER
                banner.setPadding(dp(16), dp(10), dp(16), dp(10))
                banner.background = bg(
                    Color.argb(220, 10, 33, 72), 999, cyan)
                banner.isFocusable = false
                banner.isClickable = false
                expiryBanner = banner
                root.addView(banner, FrameLayout.LayoutParams(
                    -2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            }
            // Traz para frente (catalogo/player) sem roubar foco.
            (banner.parent as? ViewGroup)?.removeView(banner)
            root.addView(banner, FrameLayout.LayoutParams(
                -2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            val shownAt = System.currentTimeMillis()
            fun tick() {
                if (!entered || !expiryLoopRunning) {
                    banner.visibility = View.GONE
                    return
                }
                val remaining =
                    expiryAtMs() - System.currentTimeMillis()
                if (remaining <= 0) {
                    banner.visibility = View.GONE
                    handler.postDelayed({ cycle() }, 60000)
                    return
                }
                val totalSec = (remaining + 999) / 1000
                banner.text = "Sua lista vence em %dh%02dm%02ds"
                    .format(totalSec / 3600,
                        (totalSec % 3600) / 60, totalSec % 60)
                banner.visibility = View.VISIBLE
                if (System.currentTimeMillis() - shownAt < 5000) {
                    handler.postDelayed({ tick() }, 1000)
                } else {
                    banner.visibility = View.GONE
                    handler.postDelayed({ cycle() }, 55000)
                }
            }
            tick()
        }
        cycle()
    }

    private fun openFullscreen(item: Item) {
        if (item.adult && !adultAllowed()) { askPin { openFullscreen(item) }; return }
        if (fullscreenHolder != null) {
            // Ja esta em tela cheia: nunca empilhar outra (a de
            // baixo, sem o player, virava a tela preta ao voltar).
            if (currentItem?.ref != item.ref) {
                fullscreenTitle?.text = item.name
                playItem(item)
            }
            showFullscreenTitle()
            return
        }
        if (currentItem?.ref != item.ref || !wantPlay) {
            // Toca primeiro na previa logica; a tela cheia adota o
            // mesmo player, sem recarregar o canal.
            playItem(item)
        }
        val holder = FrameLayout(this)
        // Azul, nao preto: se o player demorar, nunca sobra
        // uma tela preta so com o Favoritar.
        holder.setBackgroundColor(navy)
        holder.tag = "fullscreen"
        holder.isFocusable = true
        fullscreenHolder = holder
        installPlayerGestures(holder)
        attachPlayerView(holder)
        fullscreenTitle = text(item.name, 18f, Color.WHITE, true)
        fullscreenTitle!!.setPadding(dp(18), dp(14), dp(18), dp(14))
        fullscreenTitle!!.setBackgroundColor(Color.argb(140, 0, 0, 0))
        holder.addView(fullscreenTitle,
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        val fav = focusable("♥ Favoritar", 14f) {
            val key = "fav_" + item.ref.hashCode()
            val now = !prefs().getBoolean(key, false)
            prefs().edit().putBoolean(key, now)
                .putString(key + "_name", item.name).apply()
            toast(if (now) "Favoritado" else "Removido dos favoritos")
            if (item.kind != "live") showVodChrome()
        }
        vodFavBtn = if (item.kind != "live") fav else null
        val favParams = FrameLayout.LayoutParams(
            -2, -2, Gravity.BOTTOM or Gravity.START)
        if (item.kind != "live") favParams.bottomMargin = dp(76)
        holder.addView(fav, favParams)
        // Voltar sempre visivel no dedo (filmes, series e
        // canais), alem do arrasto e do gesto do Android.
        val back = focusable("‹ Voltar", 14f) { exitFullscreen() }
        vodBackBtn = if (item.kind != "live") back else null
        val backParams = FrameLayout.LayoutParams(
            -2, -2, Gravity.BOTTOM or Gravity.END)
        if (item.kind != "live") backParams.bottomMargin = dp(76)
        holder.addView(back, backParams)
        root.addView(holder, FrameLayout.LayoutParams(-1, -1))
        if (item.kind != "live") {
            buildVodControls(holder)
            // Nasce mostrando tudo; tocando, some em ~3,5s.
            showVodChrome()
        } else {
            handler.postDelayed(
                { fullscreenTitle?.visibility = View.GONE }, 3500)
        }
        expiryBanner?.bringToFront()
        holder.requestFocus()
    }

    /** Proxy primeiro, direto como reserva: medido no canal
     *  F Play, o manifesto direto levou 2,4-10,5s e o proxy
     *  0,87-0,94s; no filme/serie o direto recusa busca
     *  (403 no range) e o proxy responde 206. Comecar pelo
     *  direto prendia a abertura no watchdog de buffering. */
    private fun orderCandidates(urls: List<String>): List<String> =
        urls.distinct().sortedBy { url ->
            when {
                url.startsWith(Api.BASE) -> 0
                url.contains(".ts") -> 1
                else -> 2
            }
        }

    private fun playItem(item: Item) {
        // Moldura nasce 16:9 (nunca colapsada); o tamanho real
        // do video reajusta no onVideoSizeChanged.
        lastVideoAspect = 16f / 9f
        playerView?.setAspectRatio(lastVideoAspect)
        playerView?.requestLayout()
        recordHistory(item)
        currentItem = item
        wantPlay = true
        reconnects = 0
        candidateIndex = 0
        candidates = emptyList()
        loadingView?.visibility = View.VISIBLE
        if (item.ref.isBlank()) {
            toast("Sem lista neste item")
            return
        }
        // Corrida com preferencia: proxy e direto sao pedidos
        // ao mesmo tempo. Se o proxy chega, toca ele na hora.
        // Se o direto chega antes, espera so uma graca curta
        // (800ms) pelo proxy; sem proxy, toca o direto. Quem
        // nao tocou vira reserva para erro/buffering. As URLs
        // so vivem em memoria, nunca guardadas nem exibidas.
        val token = ++playToken
        var started = false
        var directUrls: List<String> = emptyList()
        var proxyUrl = ""
        var directDone = false
        var signDone = false

        fun publishCandidates() {
            val all = orderCandidates(
                listOf(proxyUrl).filter { it.isNotBlank() } +
                    directUrls)
            if (all.isNotEmpty()) {
                candidateCache[item.ref] =
                    System.currentTimeMillis() to all
            }
            if (!started) {
                candidates = all
            } else {
                // Ja tocando: so anexa reservas novas atras,
                // sem trocar o candidato atual.
                val current = candidates.getOrNull(candidateIndex)
                val rest = all.filter { it != current }
                candidates = listOfNotNull(current) + rest
                candidateIndex = 0
            }
        }
        fun startFirst() {
            if (started || candidates.isEmpty()) return
            started = true
            startCandidate(0)
        }
        fun maybeFail() {
            if (directDone && signDone && !started &&
                token == playToken) {
                loadingView?.visibility = View.GONE
                toast("Canal não abriu neste servidor")
            }
        }

        val cached = candidateCache[item.ref]
        if (cached != null &&
            System.currentTimeMillis() - cached.first < 300000 &&
            cached.second.isNotEmpty()) {
            // Zap repetido: cache ja ordenado proxy-primeiro,
            // toca na hora; as respostas novas so renovam a
            // reserva atras.
            candidates = orderCandidates(cached.second)
            started = true
            startCandidate(0)
        }

        Api.post("/api/stream-proxy/direct",
            JSONObject().put("ref", item.ref)) { direct ->
            val urls = mutableListOf<String>()
            val arr = direct?.optJSONArray("urls")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i)
                    if (u.isNotBlank()) urls.add(u)
                }
            }
            runOnUiThread {
                if (token != playToken ||
                    currentItem?.ref != item.ref) {
                    return@runOnUiThread
                }
                directDone = true
                directUrls = urls
                publishCandidates()
                if (!started) {
                    if (proxyUrl.isNotBlank() || signDone) {
                        startFirst()
                    } else if (directUrls.isNotEmpty()) {
                        // Graca curta pelo proxy (mais rapido
                        // e com busca no VOD); estourar toca
                        // o direto sem perder a reserva.
                        handler.postDelayed({
                            if (token == playToken && !started) {
                                publishCandidates()
                                startFirst()
                            }
                        }, 800)
                    }
                }
                maybeFail()
            }
        }
        Api.post("/api/stream-proxy/sign",
            JSONObject().put("ref", item.ref)) { signed ->
            val proxy = signed?.optString("url") ?: ""
            runOnUiThread {
                if (token != playToken ||
                    currentItem?.ref != item.ref) {
                    return@runOnUiThread
                }
                signDone = true
                if (proxy.isNotBlank()) {
                    proxyUrl = if (proxy.startsWith("http")) proxy
                               else Api.BASE + proxy
                }
                publishCandidates()
                // Proxy chegou: toca ele mesmo se o direto ja
                // estava esperando a graca. Sem proxy, o
                // direto toca ja, sem esperar mais nada.
                if (!started) startFirst()
                maybeFail()
            }
        }
    }

    private fun startCandidate(index: Int) {
        val p = ensurePlayer()
        if (index >= candidates.size) {
            loadingView?.visibility = View.GONE
            toast("Não abriu. Toque em ⇄ Servidor para trocar.")
            return
        }
        candidateIndex = index
        val url = candidates[index]
        val mime = when {
            url.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            url.contains(".ts") -> MimeTypes.VIDEO_MP2T
            url.contains(".mp4") -> MimeTypes.VIDEO_MP4
            url.contains(".mkv") -> MimeTypes.VIDEO_MATROSKA
            else -> null
        }
        val builder = MediaItem.Builder().setUri(url)
        if (mime != null) builder.setMimeType(mime)
        if (currentItem?.kind == "live") {
            builder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(2500)
                    .setMinOffsetMs(1000)
                    .setMaxOffsetMs(6000)
                    .build())
        }
        p.setMediaItem(builder.build())
        val item = currentItem
        if (item != null && item.kind != "live" && index == 0) {
            val pos = prefs().getLong("pos_" + item.ref.hashCode(), 0L)
            if (pos > 5000) p.seekTo(pos)
        }
        p.prepare()
        p.playWhenReady = true
        lastPosition = 0L
        stallSeconds = 0
        bufferingSeconds = 0
    }

    /** Prepara anterior/proximo (so resolve URL, nao toca
     *  video nem gasta tela da lista): pular fica imediato. */
    private fun warmZapNeighbors() {
        val item = currentItem ?: return
        if (item.kind != "live" || channelQueue.size < 2) return
        val idx = channelQueue.indexOfFirst { it.ref == item.ref }
        if (idx < 0) return
        listOf(-1, 1).forEach { step ->
            val next = channelQueue[
                (idx + step + channelQueue.size) % channelQueue.size]
            if (next.ref.isBlank() || next.adult) return@forEach
            val hit = candidateCache[next.ref]
            if (hit != null &&
                System.currentTimeMillis() - hit.first < 240000) {
                return@forEach
            }
            Api.post("/api/stream-proxy/direct",
                JSONObject().put("ref", next.ref)) { direct ->
                val urls = mutableListOf<String>()
                val arr = direct?.optJSONArray("urls")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val u = arr.optString(i)
                        if (u.isNotBlank()) urls.add(u)
                    }
                }
                val ordered = urls.sortedBy {
                    if (it.contains(".ts")) 0 else 1 }
                if (ordered.isNotEmpty()) {
                    val old = candidateCache[next.ref]?.second
                        ?: emptyList()
                    candidateCache[next.ref] =
                        System.currentTimeMillis() to
                        orderCandidates(ordered + old)
                }
            }
            Api.post("/api/stream-proxy/sign",
                JSONObject().put("ref", next.ref)) { signed ->
                val proxy = signed?.optString("url") ?: ""
                if (proxy.isNotBlank()) {
                    val full = if (proxy.startsWith("http")) proxy
                               else Api.BASE + proxy
                    val old = candidateCache[next.ref]?.second
                        ?: emptyList()
                    candidateCache[next.ref] =
                        System.currentTimeMillis() to
                        orderCandidates(old + full)
                }
            }
        }
    }

    private fun tryNextCandidate(reason: String) {
        if (!wantPlay) return
        if (candidateIndex + 1 < candidates.size) {
            startCandidate(candidateIndex + 1)
        } else if (reconnects < 3 && candidates.isNotEmpty()) {
            // Anti-travamento: reconecta no mesmo canal/servidor.
            reconnects++
            startCandidate(0)
        } else {
            loadingView?.visibility = View.GONE
            toast("Não abriu. Toque em ⇄ Servidor para trocar.")
        }
    }

    /** Vigia anti-travamento a cada segundo. */
    private fun watchdog() {
        syncVodControls()
        val p = player
        if (p != null && wantPlay) {
            when (p.playbackState) {
                Player.STATE_BUFFERING -> {
                    bufferingSeconds++
                    if (bufferingSeconds >= 4) {
                        bufferingSeconds = 0
                        tryNextCandidate("buffer")
                    }
                }
                Player.STATE_READY -> {
                    bufferingSeconds = 0
                    if (p.isPlaying) {
                        val pos = p.currentPosition
                        if (pos == lastPosition && currentItem?.kind == "live") {
                            stallSeconds++
                            if (stallSeconds >= 5) {
                                stallSeconds = 0
                                tryNextCandidate("congelou")
                            }
                        } else stallSeconds = 0
                        lastPosition = pos
                    }
                }
            }
        }
        handler.postDelayed({ watchdog() }, 1000)
    }

    private fun stopPlayback() {
        playToken++
        wantPlay = false
        saveVodPosition()
        player?.stop()
        currentItem = null
    }

    private fun zap(delta: Int) {
        val item = currentItem ?: return
        if (channelQueue.isEmpty()) return
        val idx = channelQueue.indexOfFirst { it.ref == item.ref }
        if (idx < 0) return
        val next = channelQueue[(idx + delta + channelQueue.size) %
            channelQueue.size]
        fullscreenTitle?.text = next.name
        showFullscreenTitle()
        playItem(next)
    }

    // ---------- controle remoto / voltar ----------
    private fun isDescendant(v: View?, parent: View?): Boolean {
        var cur: View? = v
        while (cur != null) {
            if (cur === parent) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun focusNearestInRow(row: ViewGroup?, from: View?): Boolean {
        if (row == null) return false
        val items = (0 until row.childCount).map { row.getChildAt(it) }
            .filter { it.isFocusable && it.isShown }
        if (items.isEmpty()) return false
        val cx = if (from != null) {
            val loc = IntArray(2); from.getLocationOnScreen(loc)
            loc[0] + from.width / 2
        } else 0
        val best = items.minByOrNull {
            val loc = IntArray(2); it.getLocationOnScreen(loc)
            kotlin.math.abs(loc[0] + it.width / 2 - cx)
        } ?: items[0]
        return best.requestFocus()
    }


    /** Voltar uma tela por vez: grade de canais, tela cheia,
     *  overlay, aba, entrada, sair. Vale para o botao Voltar
     *  do controle E para o gesto de voltar do Android. */
    private fun handleBackNavigation() {
        if (channelGridHolder != null) {
            closeChannelGrid()
            return
        }
        if (fullscreenHolder != null) {
            exitFullscreen()
            return
        }
        for (i in root.childCount - 1 downTo 0) {
            val v = root.getChildAt(i)
            if (v.tag == "overlay") {
                root.removeView(v)
                return
            }
        }
        if (entered && currentTab != "inicio") {
            showCatalog("inicio")
            return
        }
        if (entered) {
            showEntry(autoTry = false)
            return
        }
        confirmExit()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val inFullscreen = fullscreenHolder != null
        // Segurar OK/Voltar nao pula telas (setas/CH repetem).
        if ((keyCode == KeyEvent.KEYCODE_BACK ||
             keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
             keyCode == KeyEvent.KEYCODE_ENTER) &&
            (event?.repeatCount ?: 0) > 0) return true
        when (keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                if (entered && !inFullscreen) showCatalog("inicio")
                return true
            }
            KeyEvent.KEYCODE_GUIDE -> {
                if (entered && !inFullscreen) showCatalog("live")
                return true
            }
            KeyEvent.KEYCODE_PROG_RED -> {
                if (entered && !inFullscreen) showServers()
                return true
            }
            KeyEvent.KEYCODE_PROG_GREEN -> {
                if (entered && !inFullscreen) showCatalog("explorar")
                return true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> {
                player?.pause(); return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (isVodPlaying()) seekVodBy(30000)
                else player?.let {
                    it.seekTo(it.currentPosition + 30000)
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (isVodPlaying()) seekVodBy(-30000)
                else player?.let {
                    it.seekTo(maxOf(0L, it.currentPosition - 30000))
                }
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                zap(1); return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                zap(-1); return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (isVodPlaying()) toggleVodPlayPause()
                else {
                    val p = player
                    if (p != null) {
                        if (p.isPlaying) p.pause() else p.play()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                handleBackNavigation()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (inFullscreen && isVodPlaying()) {
                    // Escondido ou visivel: mostra/mantem, sem
                    // pausar. Da barra, sobe p/ Favoritar/Voltar;
                    // de fora, leva o foco aos botoes.
                    val wasVisible = vodChromeVisible
                    showVodChrome()
                    if (wasVisible &&
                        isDescendant(currentFocus, vodControls)) {
                        vodBackBtn?.requestFocus()
                    } else {
                        vodPlayBtn?.requestFocus()
                    }
                    return true
                }
                if (inFullscreen) { zap(1); return true }
                val focus = currentFocus
                when {
                    isDescendant(focus, topBar) -> return true
                    isDescendant(focus, tabBar) -> {
                        focusNearestInRow(topBar, focus); return true
                    }
                    entered && focus != null &&
                        isDescendant(focus, bodyHolder) -> {
                        // Primeira linha do conteudo sobe para os
                        // menus; com item acima, a seta anda no
                        // conteudo (foco padrao do Android).
                        val loc = IntArray(2)
                        focus.getLocationOnScreen(loc)
                        val bodyLoc = IntArray(2)
                        bodyHolder?.getLocationOnScreen(bodyLoc)
                        if (loc[1] - bodyLoc[1] < dp(90)) {
                            val active = tabButtons.getOrNull(
                                tabs.indexOfFirst { it.first == currentTab })
                            if (active?.requestFocus() == true) return true
                            if (focusNearestInRow(tabBar, focus)) return true
                        }
                    }
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (inFullscreen && isVodPlaying()) {
                    showVodChrome()
                    if (currentFocus === vodFavBtn ||
                        currentFocus === vodBackBtn) {
                        vodPlayBtn?.requestFocus()
                    } else {
                        vodSeek?.requestFocus()
                    }
                    return true
                }
                if (inFullscreen) { zap(-1); return true }
                val focus = currentFocus
                when {
                    isDescendant(focus, topBar) -> {
                        val active = tabButtons.getOrNull(
                            tabs.indexOfFirst { it.first == currentTab })
                        if (active?.requestFocus() == true) return true
                        if (focusNearestInRow(tabBar, focus)) return true
                    }
                    isDescendant(focus, tabBar) -> {
                        val body = bodyHolder
                        if (body != null) {
                            findFirstFocusable(body)?.requestFocus()
                            return true
                        }
                    }
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val focus = currentFocus
                if (inFullscreen && isVodPlaying() &&
                    !vodChromeVisible) {
                    // Escondido: seta so mostra, nao busca.
                    showVodChrome()
                    vodPlayBtn?.requestFocus()
                    return true
                }
                if (inFullscreen && isVodPlaying() &&
                    !isDescendant(focus, vodControls) &&
                    focus !== vodFavBtn && focus !== vodBackBtn &&
                    focus !== vodCenterBtn) {
                    seekVodBy(if (keyCode ==
                        KeyEvent.KEYCODE_DPAD_RIGHT) 10000 else -10000)
                    return true
                }
                if (inFullscreen && isVodPlaying()) {
                    // Andando entre botoes/timeline: mantem
                    // visivel e reinicia o prazo de sumir.
                    scheduleVodChromeHide()
                }
                val row = when {
                    isDescendant(focus, tabBar) -> tabBar
                    isDescendant(focus, topBar) -> topBar
                    else -> null
                }
                if (row != null && focus != null) {
                    val items = (0 until row.childCount)
                        .map { row.getChildAt(it) }
                        .filter { it.isFocusable && it.isShown }
                    val at = items.indexOf(focus)
                    val next = items.getOrNull(
                        at + if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
                    if (next != null) next.requestFocus()
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (inFullscreen && isVodPlaying() &&
                    !vodChromeVisible) {
                    // Escondido: OK so mostra, nunca pausa.
                    showVodChrome()
                    vodPlayBtn?.requestFocus()
                    return true
                }
                if (inFullscreen && isVodPlaying() &&
                    !isDescendant(currentFocus, vodControls) &&
                    currentFocus !== vodCenterBtn &&
                    currentFocus !== vodFavBtn &&
                    currentFocus !== vodBackBtn) {
                    toggleVodPlayPause()
                    return true
                }
                if (inFullscreen && isVodPlaying()) {
                    scheduleVodChromeHide()
                }
                if (inFullscreen && !isVodPlaying()) {
                    fullscreenTitle?.visibility = View.VISIBLE
                    handler.postDelayed(
                        { fullscreenTitle?.visibility = View.GONE }, 3000)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------- imagens com cache (capas/logos) ----------
    // Capas TMDB vem grandes (original/w500+): baixar a
    // miniatura w342 (grade) ou w185 (logo), decodificar
    // reduzido, cache LRU, sem repetir pedido em voo e sem
    // capa velha na celula reciclada (grade vazia/errada).
    private fun thumbUrl(url: String, width: Int): String {
        if (!url.contains("image.tmdb.org/t/p/")) return url
        return url.replace(
            Regex("image\\.tmdb\\.org/t/p/(original|w\\d+|h\\d+)/"),
            "image.tmdb.org/t/p/w$width/")
    }

    fun loadImage(url: String, view: ImageView, width: Int = 342) {
        if (url.isBlank()) {
            view.tag = null
            view.setImageDrawable(null)
            view.setBackgroundColor(navy2)
            return
        }
        val key = thumbUrl(url, width)
        view.tag = key
        imageCache.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        // Placeholder imediato: nunca sobra a capa do item
        // anterior na celula reciclada enquanto baixa.
        view.setImageDrawable(null)
        view.setBackgroundColor(navy2)
        fetchImage(key, url, width, view)
    }

    private fun prefetchImage(url: String, width: Int) {
        if (url.isBlank()) return
        val key = thumbUrl(url, width)
        if (imageCache.get(key) != null) return
        fetchImage(key, url, width, null)
    }

    private fun fetchImage(key: String, original: String,
                           width: Int, view: ImageView?) {
        val failedAt = imageFailures[key] ?: 0L
        if (System.currentTimeMillis() - failedAt < 20000) return
        val now = System.currentTimeMillis()
        val existing = imageInflight[key]
        if (existing != null && now - existing.first < 25000) {
            if (view != null) {
                synchronized(existing.second) {
                    existing.second.add(WeakReference(view))
                }
            }
            return
        }
        val waiters = mutableListOf<WeakReference<ImageView>>()
        if (view != null) waiters.add(WeakReference(view))
        imageInflight[key] = now to waiters
        imagePool.execute {
            // Miniatura primeiro; se falhar, uma reserva com
            // a URL original (retry leve, sem loop).
            val bmp = downloadBitmap(key, width)
                ?: if (key != original) {
                    downloadBitmap(original, width)
                } else null
            val done = imageInflight.remove(key)
            if (bmp != null) {
                imageCache.put(key, bmp)
                imageFailures.remove(key)
                val targets = done?.second ?: waiters
                runOnUiThread {
                    synchronized(targets) {
                        for (ref in targets) {
                            val target = ref.get() ?: continue
                            if (target.tag == key) {
                                target.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            } else {
                imageFailures[key] = System.currentTimeMillis()
            }
        }
    }

    private fun downloadBitmap(url: String,
                               targetWidth: Int): Bitmap? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 3500
            conn.readTimeout = 5000
            conn.setRequestProperty("User-Agent",
                "NuvioPlayNativo/2.0.14 Android")
            conn.setRequestProperty("Accept-Encoding", "gzip")
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return null
            }
            val raw = if (conn.contentEncoding
                    ?.contains("gzip", true) == true) {
                java.util.zip.GZIPInputStream(conn.inputStream)
            } else conn.inputStream
            val bytes = raw.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > 900 * 1024) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            conn.disconnect()
            if (bytes.isEmpty()) return null
            // Decodifica reduzido perto do tamanho da celula:
            // capa original nao ocupa memoria nem trava a grade.
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetWidth &&
                sample < 16) {
                sample *= 2
            }
            val options = BitmapFactory.Options()
            options.inSampleSize = sample
            options.inPreferredConfig = Bitmap.Config.RGB_565
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, options)
        } catch (e: Exception) {
            null
        }
    }

    // ---------- adaptadores ----------
    inner class CategoryAdapter(
        initial: List<Category>,
        private val onClick: (Category) -> Unit
    ) : RecyclerView.Adapter<CategoryAdapter.Holder>() {
        private val items = initial.toMutableList()
        fun setItems(list: List<Category>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }
        inner class Holder(val view: TextView) :
            RecyclerView.ViewHolder(view) {
            val normalBg = bg(navy2, 8)
            val focusBg = bg(Color.parseColor("#0E3A6E"), 8, cyan)
        }
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val t = text("", 15f, silver, true)
            t.maxLines = 1
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            t.isFocusable = true
            t.isClickable = true
            t.setPadding(dp(14), dp(12), dp(14), dp(12))
            t.layoutParams = RecyclerView.LayoutParams(-1, -2)
            return Holder(t)
        }
        override fun getItemCount() = items.size
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val cat = items[position]
            holder.view.text = cat.name +
                if (cat.count > 0) "  (${cat.count})" else ""
            holder.view.background =
                if (holder.view.hasFocus()) holder.focusBg
                else holder.normalBg
            holder.view.setOnFocusChangeListener { v, has ->
                v.background = if (has) holder.focusBg
                    else holder.normalBg
                (v as TextView).setTextColor(if (has) Color.WHITE else silver)
            }
            holder.view.setOnClickListener { onClick(cat) }
        }
    }

    inner class ChannelAdapter(
        initial: List<Item>,
        private val onFocus: (Item) -> Unit,
        private val onClick: (Item) -> Unit
    ) : RecyclerView.Adapter<ChannelAdapter.Holder>() {
        private val items = initial.toMutableList()
        fun snapshot(): List<Item> = items.toList()
        fun setItems(list: List<Item>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }
        fun appendItems(list: List<Item>) {
            if (list.isEmpty()) return
            val at = items.size
            items.addAll(list)
            notifyItemRangeInserted(at, list.size)
        }
        inner class Holder(val row: LinearLayout, val logo: ImageView,
                           val label: TextView) :
            RecyclerView.ViewHolder(row) {
            var focusTimer: Runnable? = null
            val normalBg = bg(navy2, 8)
            val focusBg = bg(Color.parseColor("#0E3A6E"), 8, cyan)
        }
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.isFocusable = true
            row.isClickable = true
            row.setPadding(dp(10), dp(8), dp(10), dp(8))
            row.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val logo = ImageView(this@MainActivity)
            logo.scaleType = ImageView.ScaleType.FIT_CENTER
            row.addView(logo, LinearLayout.LayoutParams(dp(52), dp(36)))
            val label = text("", 16f, Color.WHITE)
            label.maxLines = 1
            label.ellipsize = android.text.TextUtils.TruncateAt.END
            label.setPadding(dp(10), 0, 0, 0)
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            return Holder(row, logo, label)
        }
        override fun getItemCount() = items.size
        override fun onViewRecycled(holder: Holder) {
            holder.focusTimer?.let { handler.removeCallbacks(it) }
            holder.focusTimer = null
            holder.logo.tag = null
            holder.logo.setImageDrawable(null)
            super.onViewRecycled(holder)
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.label.text = "${position + 1}  ${item.name}"
            holder.row.background =
                if (holder.row.hasFocus()) holder.focusBg
                else holder.normalBg
            loadImage(item.cover, holder.logo, 185)
            holder.focusTimer?.let { handler.removeCallbacks(it) }
            holder.focusTimer = null
            holder.row.setOnFocusChangeListener { v, has ->
                v.background = if (has) holder.focusBg
                    else holder.normalBg
                if (has) {
                    // Previa ao focar, com respiro para nao abrir
                    // canal atras de canal ao segurar a seta.
                    val timer = Runnable { onFocus(item) }
                    holder.focusTimer = timer
                    handler.postDelayed(timer, 450)
                } else {
                    holder.focusTimer?.let {
                        handler.removeCallbacks(it)
                    }
                    holder.focusTimer = null
                }
            }
            holder.row.setOnClickListener { onClick(item) }
        }
    }

    inner class PosterAdapter(
        initial: List<Item>,
        private val onClick: (Item) -> Unit
    ) : RecyclerView.Adapter<PosterAdapter.Holder>() {
        private val items = initial.toMutableList()
        fun snapshot(): List<Item> = items.toList()
        fun setItems(list: List<Item>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }
        fun appendItems(list: List<Item>) {
            if (list.isEmpty()) return
            val at = items.size
            items.addAll(list)
            notifyItemRangeInserted(at, list.size)
        }
        inner class Holder(val col: LinearLayout, val cover: ImageView,
                           val label: TextView) :
            RecyclerView.ViewHolder(col) {
            val normalBg = bg(navy, 8)
            val focusBg = bg(Color.parseColor("#0E3A6E"), 8, cyan)
        }
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val col = LinearLayout(this@MainActivity)
            col.orientation = LinearLayout.VERTICAL
            col.isFocusable = true
            col.isClickable = true
            col.setPadding(dp(6), dp(6), dp(6), dp(6))
            col.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val cover = ImageView(this@MainActivity)
            cover.scaleType = ImageView.ScaleType.CENTER_CROP
            cover.setBackgroundColor(navy2)
            col.addView(cover, LinearLayout.LayoutParams(-1, dp(150)))
            val label = text("", 13f, Color.WHITE)
            label.maxLines = 2
            label.setPadding(0, dp(4), 0, 0)
            col.addView(label)
            return Holder(col, cover, label)
        }
        override fun getItemCount() = items.size
        override fun onViewRecycled(holder: Holder) {
            holder.cover.tag = null
            holder.cover.setImageDrawable(null)
            super.onViewRecycled(holder)
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.label.text = item.name
            holder.col.background =
                if (holder.col.hasFocus()) holder.focusBg
                else holder.normalBg
            loadImage(item.cover, holder.cover, 342)
            holder.col.setOnFocusChangeListener { v, has ->
                v.background = if (has) holder.focusBg
                    else holder.normalBg
            }
            holder.col.setOnClickListener { onClick(item) }
        }
    }
}
