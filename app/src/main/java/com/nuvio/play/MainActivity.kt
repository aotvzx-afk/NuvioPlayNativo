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
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Nuvio Play NATIVO (sem WebView).
 * Azul TV, formato horizontal, controle remoto, categorias a
 * esquerda + lista no meio + previa 16:9 a direita, ampliar sem
 * recarregar (mesmo player), motor Media3 com .ts direto e
 * anti-travamento que reconecta no mesmo canal/servidor.
 * Ativacao so pelo MAC, no mesmo servidor do Nuvio Play atual.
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
    private var playerView: PlayerView? = null
    private var previewHolder: FrameLayout? = null
    private var previewName: TextView? = null
    private var fullscreenHolder: FrameLayout? = null
    private var fullscreenTitle: TextView? = null
    private var channelGridHolder: FrameLayout? = null
    private var loadingView: TextView? = null

    private var currentItem: Item? = null
    private var channelQueue: List<Item> = emptyList()
    private var candidates: List<String> = emptyList()
    private var candidateIndex = 0
    private var reconnects = 0
    private var lastPosition = 0L
    private var stallSeconds = 0
    private var bufferingSeconds = 0
    private var wantPlay = false

    private val imageCache = ConcurrentHashMap<String, Bitmap>()
    private val imagePool = Executors.newFixedThreadPool(4)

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

    // ---------- entrada (so ENTRAR, pelo MAC) ----------
    private fun showEntry(autoTry: Boolean) {
        entered = false
        stopPlayback()
        content.removeAllViews()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(32), dp(24), dp(32), dp(24))

        val logo = text("N PLAY", 54f, Color.WHITE, true)
        logo.gravity = Gravity.CENTER
        col.addView(logo)
        val sub = text("NUVIO IA", 20f, red, true)
        sub.gravity = Gravity.CENTER
        col.addView(sub)
        val phrase = text("Assista tudo. Sem complicação.", 18f, silver)
        phrase.gravity = Gravity.CENTER
        phrase.setPadding(0, dp(10), 0, dp(18))
        col.addView(phrase)

        val status = text("Carregando...", 15f, silver)
        status.gravity = Gravity.CENTER

        val enter = text("ENTRAR", 30f, Color.WHITE, true)
        enter.gravity = Gravity.CENTER
        enter.isFocusable = true
        enter.isClickable = true
        enter.setPadding(dp(40), dp(10), dp(40), dp(10))
        enter.setOnFocusChangeListener { v, has ->
            (v as TextView).setTextColor(if (has) cyan else Color.WHITE)
        }
        var canEnter = false
        var trying = false
        lateinit var tryLogin: () -> Unit
        enter.setOnClickListener {
            if (canEnter) showCatalog("inicio") else tryLogin()
        }
        col.addView(enter)
        col.addView(status)

        val macCard = LinearLayout(this)
        macCard.orientation = LinearLayout.VERTICAL
        macCard.gravity = Gravity.CENTER_HORIZONTAL
        macCard.background = bg(navy2, 12)
        macCard.setPadding(dp(20), dp(12), dp(20), dp(12))
        val macTitle = text("Envie este MAC para ativar", 13f, silver)
        macTitle.gravity = Gravity.CENTER
        macCard.addView(macTitle)
        val macView = text(mac, 26f, Color.WHITE, true)
        macView.gravity = Gravity.CENTER
        macCard.addView(macView)
        val copy = focusable("COPIAR MAC", 14f) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("MAC", mac))
            toast("MAC copiado")
        }
        macCard.addView(copy)
        val lp = LinearLayout.LayoutParams(-2, -2)
        lp.topMargin = dp(20)
        col.addView(macCard, lp)

        val footer = LinearLayout(this)
        footer.orientation = LinearLayout.HORIZONTAL
        footer.gravity = Gravity.CENTER
        val flp = LinearLayout.LayoutParams(-2, -2)
        flp.topMargin = dp(18)
        footer.addView(focusable("Usar MAC já ativado", 13f) { askExistingMac() })
        footer.addView(focusable("SAIR", 13f) { confirmExit() })
        col.addView(footer, flp)

        val scroll = ScrollView(this)
        scroll.addView(col)
        content.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        enter.requestFocus()

        tryLogin = {
            if (!entered && !canEnter && !trying) {
                trying = true
                status.text = "Carregando..."
                Api.post("/api/login-mac", JSONObject().put("mac", mac)) { result ->
            runOnUiThread {
                trying = false
                if (entered) return@runOnUiThread
                if (result != null && result.optBoolean("ok")) {
                    Api.token = result.optString("token")
                    serverLabel = result.optString("serverLabel")
                    clientName = result.optString("clientName")
                    expiresText = result.optString("listExpiresAt")
                        .ifBlank { result.optString("expiresAt") }
                    canEnter = true
                    status.text = "Servidor " + serverLabel +
                        if (clientName.isNotBlank()) " · " + clientName else ""
                    status.setTextColor(green)
                    // Lista ativa entra sozinha, como no aplicativo atual.
                    handler.postDelayed({
                        if (!entered && canEnter) showCatalog("inicio")
                    }, 1500)
                } else {
                    status.text = result?.optString("message")
                        ?.ifBlank { "Este aparelho ainda não foi ativado. Envie o MAC que aparece na tela para ativar." }
                        ?: "Sem conexão. Confira a internet e aperte ENTRAR."
                    // Se ativar com o aplicativo aberto, entra sozinho sem fechar.
                    handler.postDelayed({ tryLogin() }, 5000)
                }
            }
                }
            }
        }
        if (!autoTry) {
            status.text = "Envie este MAC para ativar"
        } else tryLogin()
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
        "inicio" to "INÍCIO", "live" to "VIVO", "movie" to "FILMES",
        "series" to "SÉRIES", "kids" to "INFANTIL", "anime" to "ANIMES",
        "novelas" to "NOVELAS", "doramas" to "DORAMAS", "explorar" to "EXPLORAR"
    )

    private fun showCatalog(tab: String) {
        entered = true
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
            "movie", "series" -> renderVod(body, tab)
            "explorar" -> renderSearch(body)
            else -> renderTheme(body, tab)
        }
        // Foco nasce no conteudo, nao vazio (controle remoto).
        handler.postDelayed({
            val first = findFirstFocusable(body)
            first?.requestFocus()
        }, 350)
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
            (if (expiresText.isNotBlank()) " · vence ${expiresText.take(10)}" else ""),
            13f, silver)
        info.setPadding(dp(8), dp(14), 0, 0)
        col.addView(info)
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    // ---------- canais: categorias | lista | previa 16:9 ----------
    private fun renderLive(body: FrameLayout) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL

        val catList = RecyclerView(this)
        catList.layoutManager = LinearLayoutManager(this)
        val chanList = RecyclerView(this)
        chanList.layoutManager = LinearLayoutManager(this)

        val previewCol = LinearLayout(this)
        previewCol.orientation = LinearLayout.VERTICAL
        previewHolder = FrameLayout(this)
        previewHolder!!.setBackgroundColor(Color.BLACK)
        previewHolder!!.isFocusable = true
        previewHolder!!.isClickable = true
        previewHolder!!.setOnClickListener {
            // OK do controle remoto amplia. No dedo, ampliar e
            // com dois toques (gesto abaixo consome o toque).
            currentItem?.let { openFullscreen(it) }
        }
        installPlayerGestures(previewHolder!!)
        previewName = text("Toque num canal", 16f, Color.WHITE, true)
        previewName!!.setPadding(dp(8), dp(8), dp(8), dp(4))
        val hint = text("Um toque: prévia · Dois toques: tela cheia", 12f, silver)
        hint.setPadding(dp(8), 0, dp(8), dp(8))
        // Previa quadrada 16:9 pela largura da coluna.
        previewCol.addView(previewHolder,
            LinearLayout.LayoutParams(-1, dp(240)))
        previewCol.addView(previewName)
        previewCol.addView(hint)

        row.addView(catList, LinearLayout.LayoutParams(0, -1, 0.22f))
        row.addView(chanList, LinearLayout.LayoutParams(0, -1, 0.36f))
        row.addView(previewCol, LinearLayout.LayoutParams(0, -1, 0.42f))
        body.addView(row, FrameLayout.LayoutParams(-1, -1))

        var allChannels: List<Item> = emptyList()
        fun showChannels(list: List<Item>) {
            val visible = list.filter { !it.adult || adultUnlocked }
            channelQueue = visible
            chanList.adapter = ChannelAdapter(visible,
                onFocus = { item -> previewChannel(item) },
                onClick = { item ->
                    if (currentItem?.ref == item.ref && wantPlay) {
                        openFullscreen(item)
                    } else previewChannel(item)
                })
        }
        chanList.adapter = ChannelAdapter(emptyList(), {}, {})
        val loading = text("Carregando...", 16f, silver)
        previewName!!.text = "Carregando..."

        Api.get("/api/catalog?kind=live&mode=categories&counts=1") { catJson ->
            val cats = parseCategories(catJson)
                .filter { adultUnlocked || !isAdultText(it.name) }
            runOnUiThread {
                if (currentTab != "live") return@runOnUiThread
                val entries = listOf(Category("", "Todos", 0)) + cats
                catList.adapter = CategoryAdapter(entries) { cat ->
                    if (cat.id.isBlank()) {
                        showChannels(allChannels)
                    } else {
                        previewName!!.text = "Carregando..."
                        Api.get("/api/catalog?kind=live&mode=items&limit=600" +
                            "&categoryId=" + Api.enc(cat.id)) { json ->
                            val items = parseItems(json, "live")
                            runOnUiThread {
                                if (currentTab == "live") showChannels(items)
                            }
                        }
                    }
                }
            }
        }
        Api.get("/api/catalog?kind=live&mode=items&limit=600&offset=0") { json ->
            val items = parseItems(json, "live")
            runOnUiThread {
                if (currentTab != "live") return@runOnUiThread
                allChannels = items
                previewName!!.text = "Toque num canal"
                showChannels(items)
                handler.postDelayed({
                    chanList.getChildAt(0)?.requestFocus()
                }, 200)
            }
        }
    }

    // ---------- filmes / series ----------
    private fun renderVod(body: FrameLayout, kind: String) {
        stopPlayback()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val catList = RecyclerView(this)
        catList.layoutManager = LinearLayoutManager(this)
        val grid = RecyclerView(this)
        grid.layoutManager = GridLayoutManager(this, 5)
        row.addView(catList, LinearLayout.LayoutParams(0, -1, 0.22f))
        row.addView(grid, LinearLayout.LayoutParams(0, -1, 0.78f))
        body.addView(row, FrameLayout.LayoutParams(-1, -1))

        fun loadItems(categoryId: String) {
            val path = "/api/catalog?kind=$kind&mode=items&limit=300" +
                if (categoryId.isNotBlank())
                    "&categoryId=" + Api.enc(categoryId) else ""
            Api.get(path) { json ->
                val items = parseItems(json, kind)
                    .filter { !it.adult || adultUnlocked }
                runOnUiThread {
                    if (currentTab != kind) return@runOnUiThread
                    grid.adapter = PosterAdapter(items) { openDetails(it) }
                }
            }
        }
        Api.get("/api/catalog?kind=$kind&mode=categories&counts=1") { json ->
            val cats = parseCategories(json)
                .filter { adultUnlocked || !isAdultText(it.name) }
            runOnUiThread {
                if (currentTab != kind) return@runOnUiThread
                catList.adapter = CategoryAdapter(
                    listOf(Category("", "Todos", 0)) + cats) { loadItems(it.id) }
            }
        }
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
        val grid = RecyclerView(this)
        grid.layoutManager = GridLayoutManager(this, 5)
        row.addView(catList, LinearLayout.LayoutParams(0, -1, 0.22f))
        row.addView(grid, LinearLayout.LayoutParams(0, -1, 0.78f))
        body.addView(row, FrameLayout.LayoutParams(-1, -1))
        catList.adapter = CategoryAdapter(
            listOf(Category("", "Carregando...", 0))) {}

        val found = mutableListOf<Item>()
        var pending = 0
        var finished = false

        fun showItems(list: List<Item>) {
            grid.adapter = PosterAdapter(list) {
                if (it.kind == "live") openFullscreen(it)
                else openDetails(it)
            }
        }
        fun finish() {
            if (finished || currentTab != theme) return
            finished = true
            val kindOrder = mapOf("series" to 0, "movie" to 1, "live" to 2)
            val items = synchronized(found) { found.toList() }
                .filter { !it.adult }
                .distinctBy { it.kind + ":" + it.id + ":" +
                    it.name.lowercase() }
                .sortedWith(compareBy<Item>(
                    { kindOrder[it.kind] ?: 9 },
                    { it.name.lowercase() }))
            if (items.isEmpty()) {
                toast("Nada nesta aba neste servidor")
                showItems(emptyList())
                return
            }
            val entries = mutableListOf(
                Category("all", "Todas", items.size))
            for ((kind, label) in listOf(
                    "series" to "Séries", "movie" to "Filmes",
                    "live" to "Canais")) {
                val total = items.count { it.kind == kind }
                if (total > 0) entries.add(
                    Category("kind:$kind", label, total))
            }
            items.groupingBy { it.categoryName }
                .eachCount()
                .filterKeys { it.isNotBlank() }
                .toSortedMap()
                .forEach { (name, total) ->
                    entries.add(Category("cat:$name", name, total))
                }
            catList.adapter = CategoryAdapter(entries) { cat ->
                val filtered = when {
                    cat.id.startsWith("kind:") -> items.filter {
                        it.kind == cat.id.removePrefix("kind:") }
                    cat.id.startsWith("cat:") -> items.filter {
                        it.categoryName ==
                            cat.id.removePrefix("cat:") }
                    else -> items
                }
                showItems(filtered)
            }
            showItems(items)
        }
        fun jobDone() {
            runOnUiThread {
                pending--
                if (pending <= 0) finish()
            }
        }
        fun addItems(items: List<Item>) {
            synchronized(found) { found.addAll(items) }
        }

        val mode = when (theme) {
            "anime" -> "animes"
            "novelas" -> "novelas"
            "doramas" -> "doramas"
            else -> null
        }
        if (mode != null) {
            for (kind in listOf("series", "movie", "live")) {
                pending++
                Api.get("/api/catalog?kind=$kind&mode=$mode" +
                        "&limit=480&offset=0") { json ->
                    addItems(parseItems(json, kind))
                    val total = json?.optInt("total") ?: 0
                    var offset = 480
                    val extra = mutableListOf<Int>()
                    while (offset < total && offset < 4800) {
                        extra.add(offset)
                        offset += 480
                    }
                    if (extra.isEmpty()) {
                        jobDone()
                    } else {
                        runOnUiThread { pending += extra.size }
                        for (off in extra) {
                            Api.get("/api/catalog?kind=$kind" +
                                    "&mode=$mode&limit=480" +
                                    "&offset=$off") { page ->
                                addItems(parseItems(page, kind))
                                jobDone()
                            }
                        }
                        jobDone()
                    }
                }
            }
            return
        }
        // Infantil: categorias reais da lista que combinam.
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
                            "&limit=480&categoryId=" +
                            Api.enc(cat.id)) { itemJson ->
                        addItems(parseItems(itemJson, kind))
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
        val go = focusable("Buscar", 16f) {
            val q = input.text.toString().trim()
            if (q.length < 2) { toast("Digite pelo menos 2 letras"); return@focusable }
            Api.get("/api/search?q=" + Api.enc(q)) { json ->
                val items = parseItems(json, "movie")
                    .filter { !it.adult || adultUnlocked }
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
        if (item.adult && !adultUnlocked) { askPin { openDetails(item) }; return }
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

    private fun showAccount() {
        val (_, list) = overlayPanel("Minha Conta")
        list.addView(text("Cliente: " + clientName.ifBlank { "—" }, 17f))
        list.addView(text("MAC: $mac", 17f))
        list.addView(text("Servidor: " + serverLabel.ifBlank { "—" }, 17f, green))
        if (expiresText.isNotBlank()) {
            list.addView(text("Vence: ${expiresText.take(10)}", 17f))
        }
        list.addView(focusable("Trocar Servidor", 16f) {
            closeOverlays(); showServers()
        })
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
            .setBufferDurationsMs(5000, 30000, 700, 1500)
            .setTargetBufferBytes(32 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android TV) NuvioPlayNativo")
            .setConnectTimeoutMs(5000)
            .setReadTimeoutMs(10000)
            .setAllowCrossProtocolRedirects(true)
        val p = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                handler.post { tryNextCandidate("erro") }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    reconnects = 0
                    bufferingSeconds = 0
                    loadingView?.visibility = View.GONE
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
        var view = playerView
        if (view == null) {
            view = PlayerView(this)
            view.useController = false
            view.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            playerView = view
            installPlayerGestures(view)
        }
        (view.parent as? ViewGroup)?.removeView(view)
        view.player = p
        holder.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (loadingView == null) {
            loadingView = text("Carregando...", 16f, silver)
            loadingView!!.gravity = Gravity.CENTER
        }
        (loadingView!!.parent as? ViewGroup)?.removeView(loadingView)
        holder.addView(loadingView, FrameLayout.LayoutParams(-1, -1))
    }


    // ---------- gestos do dedo (celular/tablet) ----------
    // Previa: dois toques ampliam sem recarregar.
    // Tela cheia: arrastar para a esquerda volta para a grade
    // (sem tela preta) e dois toques abrem a grade de canais
    // por cima, para trocar de canal sem sair da tela cheia.
    private fun installPlayerGestures(target: View) {
        var downX = 0f
        var downY = 0f
        var swiped = false
        val detector = GestureDetector(this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (fullscreenHolder != null) showFullscreenTitle()
                    return true
                }
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (fullscreenHolder != null) {
                        if (channelGridHolder != null) closeChannelGrid()
                        else openChannelGrid()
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
        fullscreenTitle?.visibility = View.VISIBLE
        handler.postDelayed(
            { fullscreenTitle?.visibility = View.GONE }, 3000)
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

    /** Grade de canais por cima da tela cheia (dois toques).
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
        grid.adapter = ChannelAdapter(channelQueue,
            onFocus = {},
            onClick = { next ->
                closeChannelGrid()
                fullscreenTitle?.text = next.name
                showFullscreenTitle()
                if (next.ref != currentItem?.ref) playItem(next)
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
        if (item.adult && !adultUnlocked) { askPin { previewChannel(item) }; return }
        val holder = previewHolder ?: return
        previewName?.text = item.name
        attachPlayerView(holder)
        playItem(item)
    }

    private fun openFullscreen(item: Item) {
        if (item.adult && !adultUnlocked) { askPin { openFullscreen(item) }; return }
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
        }
        holder.addView(fav, FrameLayout.LayoutParams(
            -2, -2, Gravity.BOTTOM or Gravity.START))
        // Voltar sempre visivel no dedo (filmes, series e
        // canais), alem do arrasto e do gesto do Android.
        val back = focusable("‹ Voltar", 14f) { exitFullscreen() }
        holder.addView(back, FrameLayout.LayoutParams(
            -2, -2, Gravity.BOTTOM or Gravity.END))
        root.addView(holder, FrameLayout.LayoutParams(-1, -1))
        holder.requestFocus()
        handler.postDelayed({ fullscreenTitle?.visibility = View.GONE }, 4000)
    }

    private fun playItem(item: Item) {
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
        // Direto primeiro (.ts nativo, sem proxy e sem conteudo
        // misto): toca assim que a URL direta chega, sem esperar
        // a assinatura do proxy. O proxy entra depois so como
        // reserva. A URL so vive em memoria, nunca guardada.
        val token = ++playToken
        var directDone = false
        var signDone = false
        var started = false
        fun maybeFail() {
            if (directDone && signDone && !started &&
                token == playToken) {
                loadingView?.visibility = View.GONE
                toast("Canal não abriu neste servidor")
            }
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
            // .ts primeiro no ao vivo: e o caminho que abre rapido.
            val ordered = if (item.kind == "live") {
                urls.sortedBy { if (it.contains(".ts")) 0 else 1 }
            } else urls
            runOnUiThread {
                if (token != playToken || currentItem?.ref != item.ref) {
                    return@runOnUiThread
                }
                directDone = true
                if (ordered.isNotEmpty() && !started) {
                    candidates = ordered + candidates
                    started = true
                    startCandidate(0)
                }
                maybeFail()
            }
        }
        Api.post("/api/stream-proxy/sign",
            JSONObject().put("ref", item.ref)) { signed ->
            val proxy = signed?.optString("url") ?: ""
            runOnUiThread {
                if (token != playToken || currentItem?.ref != item.ref) {
                    return@runOnUiThread
                }
                signDone = true
                if (proxy.isNotBlank()) {
                    val full = if (proxy.startsWith("http")) proxy
                               else Api.BASE + proxy
                    if (full !in candidates) candidates = candidates + full
                    if (!started) {
                        started = true
                        startCandidate(0)
                    }
                }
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
                    .setTargetOffsetMs(3000)
                    .setMinOffsetMs(1500)
                    .setMaxOffsetMs(8000)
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

    private fun tryNextCandidate(reason: String) {
        if (!wantPlay) return
        if (candidateIndex + 1 < candidates.size) {
            startCandidate(candidateIndex + 1)
        } else if (reconnects < 2 && candidates.isNotEmpty()) {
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
        val p = player
        if (p != null && wantPlay) {
            when (p.playbackState) {
                Player.STATE_BUFFERING -> {
                    bufferingSeconds++
                    if (bufferingSeconds >= 9) {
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
                            if (stallSeconds >= 7) {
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
                player?.let { it.seekTo(it.currentPosition + 30000) }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                player?.let {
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
                val p = player
                if (p != null) {
                    if (p.isPlaying) p.pause() else p.play()
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                handleBackNavigation()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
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
                if (inFullscreen) {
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
    fun loadImage(url: String, view: ImageView) {
        if (url.isBlank()) { view.setImageDrawable(null); return }
        imageCache[url]?.let { view.setImageBitmap(it); return }
        view.tag = url
        imagePool.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 6000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", "NuvioPlayNativo/2.0")
                conn.inputStream.use { input ->
                    val bmp = BitmapFactory.decodeStream(input)
                    if (bmp != null) {
                        if (imageCache.size > 240) imageCache.clear()
                        imageCache[url] = bmp
                        runOnUiThread {
                            if (view.tag == url) view.setImageBitmap(bmp)
                        }
                    }
                }
                conn.disconnect()
            } catch (e: Exception) { /* capa quebrada: fica o fundo */ }
        }
    }

    // ---------- adaptadores ----------
    inner class CategoryAdapter(
        private val items: List<Category>,
        private val onClick: (Category) -> Unit
    ) : RecyclerView.Adapter<CategoryAdapter.Holder>() {
        inner class Holder(val view: TextView) : RecyclerView.ViewHolder(view)
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val t = text("", 15f, silver, true)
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
            holder.view.background = bg(navy2, 8)
            holder.view.setOnFocusChangeListener { v, has ->
                v.background = if (has)
                    bg(Color.parseColor("#0E3A6E"), 8, cyan) else bg(navy2, 8)
                (v as TextView).setTextColor(if (has) Color.WHITE else silver)
            }
            holder.view.setOnClickListener { onClick(cat) }
        }
    }

    inner class ChannelAdapter(
        private val items: List<Item>,
        private val onFocus: (Item) -> Unit,
        private val onClick: (Item) -> Unit
    ) : RecyclerView.Adapter<ChannelAdapter.Holder>() {
        inner class Holder(val row: LinearLayout, val logo: ImageView,
                           val label: TextView) : RecyclerView.ViewHolder(row)
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.isFocusable = true
            row.isClickable = true
            row.setPadding(dp(10), dp(8), dp(10), dp(8))
            row.layoutParams = RecyclerView.LayoutParams(-1, -2)
            val logo = ImageView(this@MainActivity)
            row.addView(logo, LinearLayout.LayoutParams(dp(52), dp(36)))
            val label = text("", 16f, Color.WHITE)
            label.setPadding(dp(10), 0, 0, 0)
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            return Holder(row, logo, label)
        }
        override fun getItemCount() = items.size
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.label.text = "${position + 1}  ${item.name}"
            holder.row.background = bg(navy2, 8)
            loadImage(item.cover, holder.logo)
            var focusTimer: Runnable? = null
            holder.row.setOnFocusChangeListener { v, has ->
                v.background = if (has)
                    bg(Color.parseColor("#0E3A6E"), 8, cyan) else bg(navy2, 8)
                if (has) {
                    // Previa ao focar, com respiro para nao abrir
                    // canal atras de canal ao segurar a seta.
                    focusTimer = Runnable { onFocus(item) }
                    handler.postDelayed(focusTimer!!, 450)
                } else {
                    focusTimer?.let { handler.removeCallbacks(it) }
                }
            }
            holder.row.setOnClickListener { onClick(item) }
        }
    }

    inner class PosterAdapter(
        private val items: List<Item>,
        private val onClick: (Item) -> Unit
    ) : RecyclerView.Adapter<PosterAdapter.Holder>() {
        inner class Holder(val col: LinearLayout, val cover: ImageView,
                           val label: TextView) : RecyclerView.ViewHolder(col)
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
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.label.text = item.name
            holder.col.background = bg(navy, 8)
            loadImage(item.cover, holder.cover)
            holder.col.setOnFocusChangeListener { v, has ->
                v.background = if (has)
                    bg(Color.parseColor("#0E3A6E"), 8, cyan) else bg(navy, 8)
            }
            holder.col.setOnClickListener { onClick(item) }
        }
    }
}
