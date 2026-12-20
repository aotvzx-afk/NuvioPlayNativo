package com.nuvio.play

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata as ExoMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray
import org.json.JSONObject

/**
 * RADIO ENGINE 2.0 — servico nativo exclusivo do modulo
 * de radios (dono, 2026-12-19).
 *
 * Um unico player (ExoPlayer ja presente no APK) dentro
 * de um Foreground Service mediaPlayback com MediaSession
 * do sistema: continua com tela bloqueada, app minimizado
 * e navegando entre abas, com notificacao persistente
 * Play/Pause/Stop/anterior/proxima. Nao toca em canais,
 * filmes, series, catalogo ou autenticacao: a fila chega
 * pronta da ponte NuvioRadio e e independente da lista.
 *
 * Anti-interrupcao: erro de transmissao, perda de rede e
 * audio parado (watchdog) reconectam com backoff limitado
 * preservando a emissora; esgotadas as tentativas o
 * estado vira "unavailable" em vez de ficar preso
 * "tocando" sem audio. Audio focus (chamada, outro app),
 * fone/Bluetooth desconectado (becoming noisy) e wake
 * lock de rede so enquanto toca sao do ExoPlayer/sistema.
 *
 * RADIO GUARDIAO 3.0: fingerprint local por emissora,
 * perfil adaptativo (stall/tentativas/backoff/buffer),
 * recuperacao preditiva por buffer sem avanco, handover
 * Wi-Fi/dados com uma recuperacao, memoria da ultima
 * emissora/estado e diagnostico interno. Isolado do
 * catalogo/player principal; silencio natural com tempo
 * avancando nao e falha e recuperacao so conta apos
 * avanco real de audio confirmado.
 */
class RadioService : Service() {

    data class Station(
        val id: String, val name: String, val url: String,
        val cover: String, val meta: String,
        val codec: String = "", val bitrate: Int = 0,
        val protocol: String = "progressive"
    )

    data class GuardiaoProfile(
        val bufferSec: Int, val maxAttempts: Int,
        val stallMs: Long, val backoffScale: Double
    )

    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var queue: List<Station> = emptyList()
    private var index = 0
    private var state = "idle"
    private var wantPlay = false
    private var attempt = 0
    private var retryScheduled = false
    private var lastProgressAt = 0L
    private var lastPosition = 0L
    private var foregroundStarted = false
    private var startedAt = 0L
    private var reconnectAt = 0L
    private var pendingConfirm = false
    private var riskChecks = 0
    private var lastNetworkKind = ""
    private var handoverScheduled = false
    private var selectionSeq = 0L

    private val handoverRunnable = Runnable {
        handoverScheduled = false
        if (wantPlay && (state == "reconnecting" ||
                state == "unavailable")) {
            handler.removeCallbacks(retryRunnable)
            retryScheduled = false
            attempt = 0
            startStream()
        }
    }

    private val retryRunnable = Runnable {
        retryScheduled = false
        if (wantPlay && queue.isNotEmpty()) startStream()
    }

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            val current = player
            if (wantPlay && current != null &&
                state != "unavailable") {
                val now = System.currentTimeMillis()
                val position = current.currentPosition
                val bufferedAhead =
                    current.bufferedPosition - position
                if (state == "playing" &&
                    bufferedAhead in 1..1500) {
                    riskChecks++
                    if (riskChecks == 2) {
                        guardiaoEvent("risk", bufferedAhead)
                    }
                } else {
                    riskChecks = 0
                }
                if (position > lastPosition + 500) {
                    lastPosition = position
                    lastProgressAt = now
                    if (pendingConfirm) {
                        pendingConfirm = false
                        guardiaoConfirm()
                    }
                    if (state != "playing" && current.isPlaying) {
                        attempt = 0
                        setState("playing")
                    }
                } else if (now - lastProgressAt >
                    guardiaoProfile().stallMs) {
                    guardiaoFail("no-data")
                    scheduleRetry(immediate = true)
                }
            }
            if (wantPlay) handler.postDelayed(this, 2000)
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Fone/Bluetooth saiu: pausa, nao joga no alto-
            // falante sem o usuario pedir.
            if (intent.action ==
                AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pausePlayback()
            }
        }
    }

    private var networkCallback:
        ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSession(this, "NuvioRadio").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback()
                override fun onStop() = stopPlayback()
                override fun onSkipToNext() = step(1)
                override fun onSkipToPrevious() = step(-1)
            })
            setPlaybackToLocal(
                PlatformAudioAttributes.Builder()
                    .setUsage(
                        PlatformAudioAttributes.USAGE_MEDIA)
                    .setContentType(
                        PlatformAudioAttributes
                            .CONTENT_TYPE_MUSIC)
                    .build())
            isActive = true
        }
        val loadControl = DefaultLoadControl.Builder()
            // Buffer adaptativo de audio ao vivo: guarda o
            // bastante para nao cortar, sem segurar minutos
            // de memoria nem atrasar a troca de emissora.
            // HLS e progressivo usam o mesmo teto de tempo;
            // nenhuma configuracao de video entra aqui.
            .setBufferDurationsMs(
                15_000, 50_000, 2_500, 5_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                // Audio focus do sistema: chamada e outro
                // app pausam/abaixam; ao voltar, retoma.
                true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(
                        playbackState: Int
                    ) {
                        when (playbackState) {
                            Player.STATE_READY -> {
                                if (wantPlay) {
                                    // Ready nao confirma audio:
                                    // watchdog confirma avanco.
                                    pendingConfirm = true
                                    lastProgressAt =
                                        System.currentTimeMillis()
                                    lastPosition =
                                        currentPosition
                                    setState(
                                        if (attempt > 0)
                                            "reconnecting"
                                        else "loading")
                                }
                            }
                            Player.STATE_BUFFERING -> {
                                if (wantPlay) {
                                    if (state == "playing") {
                                        guardiaoInterruption()
                                    }
                                    setState(
                                        if (attempt > 0)
                                            "reconnecting"
                                        else "loading")
                                }
                            }
                            Player.STATE_ENDED -> {
                                // Radio ao vivo nao termina:
                                // transmissao caiu.
                                if (wantPlay) {
                                    guardiaoFail("ended")
                                    scheduleRetry()
                                }
                            }
                        }
                    }

                    override fun onPlayerError(
                        error: PlaybackException
                    ) {
                        if (wantPlay) {
                            val name = error.errorCodeName
                            guardiaoFail(when {
                                name.contains("DECODER") ->
                                    "decode"
                                name.contains("FORMAT") ->
                                    "format"
                                name.contains("NETWORK") ||
                                    name.contains("IO") ->
                                    "network"
                                else -> "stream"
                            })
                            scheduleRetry()
                        }
                    }

                    override fun onMediaItemTransition(
                        mediaItem: MediaItem?, reason: Int
                    ) {
                        // Um item so no player: o indice dele
                        // e sempre 0 e NAO e o indice da fila.
                        // Mapear um no outro publicava a
                        // primeira emissora (Jovem Pan) com o
                        // audio de outra. Quem manda no indice
                        // e ACTION_PLAY/step, nunca o player.
                        publish()
                    }
                })
            }
        ContextCompat.registerReceiver(
            this, noisyReceiver,
            IntentFilter(
                AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        val connectivity = ContextCompat.getSystemService(
            this, ConnectivityManager::class.java)
        networkCallback = object :
            ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handler.post { networkHandover("online") }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                val kind = when {
                    capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_WIFI) ->
                        "wifi"
                    capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_CELLULAR) ->
                        "cellular"
                    capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_ETHERNET) ->
                        "ethernet"
                    else -> "other"
                }
                handler.post {
                    if (kind != lastNetworkKind) {
                        val first = lastNetworkKind.isEmpty()
                        lastNetworkKind = kind
                        if (!first) networkHandover(kind)
                    }
                }
            }

            override fun onLost(network: Network) {
                handler.post {
                    guardiaoEvent("handover", 0)
                    if (wantPlay && state == "playing") {
                        if (reconnectAt == 0L) {
                            reconnectAt =
                                System.currentTimeMillis()
                        }
                        setState("reconnecting")
                    }
                }
            }
        }
        // Android 5/6 (API 21-23) nao tem callback da rede
        // padrao (API 24): registra pedido de rede com
        // internet, mesmo handover, sem custo extra.
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.N) {
            connectivity?.registerDefaultNetworkCallback(
                networkCallback!!)
        } else {
            connectivity?.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(
                        NetworkCapabilities
                            .NET_CAPABILITY_INTERNET)
                    .build(),
                networkCallback!!)
        }
        isActive = true
    }

    override fun onStartCommand(
        intent: Intent?, flags: Int, startId: Int
    ): Int {
        if (intent?.action != null) startForegroundNow()
        when (intent?.action) {
            ACTION_PLAY -> {
                val parsed = parseQueue(
                    intent.getStringExtra(EXTRA_QUEUE) ?: "[]")
                if (parsed.isNotEmpty()) {
                    queue = parsed
                    index = intent.getIntExtra(EXTRA_INDEX, 0)
                        .coerceIn(0, queue.lastIndex)
                }
                if (queue.isEmpty()) {
                    stopPlayback()
                    return START_STICKY
                }
                wantPlay = true
                attempt = 0
                selectionSeq++
                startedAt = System.currentTimeMillis()
                reconnectAt = 0
                guardiaoPlay()
                saveState()
                startStream()
            }
            ACTION_PAUSE -> pausePlayback()
            ACTION_RESUME -> resumePlayback()
            ACTION_NEXT -> step(1)
            ACTION_PREVIOUS -> step(-1)
            ACTION_STOP -> stopPlayback()
            else -> {
                // Processo morto pelo sistema/fabricante e
                // servico reiniciado: retoma a ultima
                // emissora se o usuario estava ouvindo.
                if (restoreState() && wantPlay) {
                    startForegroundNow()
                    startStream()
                } else {
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun parseQueue(json: String): List<Station> {
        val result = mutableListOf<Station>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (url.isBlank()) continue
                result.add(Station(
                    id = item.optString("id"),
                    name = item.optString("name", "Rádio"),
                    url = url,
                    cover = item.optString("cover"),
                    meta = item.optString("meta", "Rádio Brasil"),
                    codec = item.optString("codec"),
                    bitrate = item.optInt("bitrate"),
                    protocol = item.optString(
                        "protocol", "progressive")
                ))
            }
        } catch (e: Exception) {
            // Fila invalida nao derruba o servico.
        }
        return result
    }

    private fun currentStation(): Station? =
        queue.getOrNull(index)

    private fun startStream() {
        val station = currentStation() ?: return
        val current = player ?: return
        handler.removeCallbacks(retryRunnable)
        retryScheduled = false
        // Troca ultrarrapida: encerra a conexao anterior
        // antes de abrir a nova; um stream por vez.
        current.stop()
        current.clearMediaItems()
        // Um item so: se a transmissao cair, o player nao
        // avanca sozinho para outra emissora; quem decide
        // e a reconexao com backoff ou o usuario.
        current.setMediaItem(
            MediaItem.Builder()
                .setUri(station.url)
                .setMediaId(station.id)
                .setMediaMetadata(
                    ExoMetadata.Builder()
                        .setTitle(station.name)
                        .setArtist(station.meta)
                        .setAlbumTitle("Rádio Brasil")
                        .apply {
                            if (station.cover.isNotBlank()) {
                                setArtworkUri(
                                    Uri.parse(station.cover))
                            }
                        }
                        .build())
                .build())
        if (startedAt == 0L) {
            startedAt = System.currentTimeMillis()
        }
        pendingConfirm = false
        current.playWhenReady = true
        current.prepare()
        lastProgressAt = System.currentTimeMillis()
        lastPosition = 0
        setState(if (attempt > 0) "reconnecting" else "loading")
        startWatchdog()
    }

    private fun scheduleRetry(immediate: Boolean = false) {
        if (!wantPlay || retryScheduled) return
        attempt++
        val profile = guardiaoProfile()
        guardiaoRetry()
        if (reconnectAt == 0L) {
            reconnectAt = System.currentTimeMillis()
        }
        if (attempt > profile.maxAttempts) {
            // Desiste sem prender a interface: estado real
            // de indisponivel, usuario troca ou tenta de
            // novo pelo play.
            player?.playWhenReady = false
            guardiaoUnavailable()
            setState("unavailable")
            return
        }
        setState("reconnecting")
        retryScheduled = true
        val delay = if (immediate) 0L else
            (backoffMs(attempt) * profile.backoffScale)
                .toLong()
        handler.postDelayed(retryRunnable, delay)
    }

    private fun backoffMs(attempt: Int): Long {
        val table = longArrayOf(
            1000, 2000, 4000, 8000, 16000, 30000)
        return table[(attempt - 1)
            .coerceIn(0, table.lastIndex)]
    }

    private fun resumePlayback() {
        if (queue.isEmpty()) {
            if (!restoreState()) {
                stopPlayback()
                return
            }
        }
        wantPlay = true
        attempt = 0
        startedAt = System.currentTimeMillis()
        reconnectAt = 0
        guardiaoPlay()
        saveState()
        // Ao vivo: retomar entra no ponto atual da
        // transmissao, nao no buffer velho.
        startStream()
    }

    private fun pausePlayback() {
        if (state == "idle") {
            stopPlayback()
            return
        }
        wantPlay = false
        handler.removeCallbacks(retryRunnable)
        retryScheduled = false
        player?.pause()
        saveState()
        setState("paused")
    }

    private fun step(delta: Int) {
        if (queue.isEmpty()) {
            if (!restoreState()) {
                stopPlayback()
                return
            }
        }
        index = (index + delta + queue.size) % queue.size
        selectionSeq++
        wantPlay = true
        attempt = 0
        startedAt = System.currentTimeMillis()
        reconnectAt = 0
        guardiaoPlay()
        saveState()
        startStream()
    }

    private fun stopPlayback() {
        wantPlay = false
        attempt = 0
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(watchdogRunnable)
        retryScheduled = false
        player?.stop()
        player?.clearMediaItems()
        saveState()
        state = "idle"
        publish()
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun startWatchdog() {
        handler.removeCallbacks(watchdogRunnable)
        handler.postDelayed(watchdogRunnable, 2000)
    }

    private fun setState(next: String) {
        state = next
        publish()
    }

    private fun stateJson(): String {
        val station = currentStation()
        val runtime = Runtime.getRuntime()
        return JSONObject()
            .put("state", state)
            .put("id", station?.id ?: "")
            .put("name", station?.name ?: "")
            .put("attempt", attempt)
            .put("stationIndex", index)
            .put("queueSize", queue.size)
            .put("selectionSeq", selectionSeq)
            .put("guardiao", JSONObject()
                .put("version", 3)
                .put("stations", guardiaoStations().length())
                .put("memoryMb",
                    (runtime.totalMemory() -
                        runtime.freeMemory()) / 1048576)
                .put("network", lastNetworkKind))
            .toString()
    }

    private fun publish() {
        lastStateJson = stateJson()
        updateSession()
        if (foregroundStarted) {
            val manager = ContextCompat.getSystemService(
                this, NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotification())
        }
        stateListener?.invoke(lastStateJson)
    }

    private fun updateSession() {
        val station = currentStation()
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(
                    MediaMetadata.METADATA_KEY_TITLE,
                    station?.name ?: "Rádio")
                .putString(
                    MediaMetadata.METADATA_KEY_ARTIST,
                    station?.meta ?: "Rádio Brasil")
                .putString(
                    MediaMetadata.METADATA_KEY_ALBUM,
                    "Rádio Brasil")
                .apply {
                    if (!station?.cover.isNullOrBlank()) {
                        putString(
                            MediaMetadata
                                .METADATA_KEY_ALBUM_ART_URI,
                            station!!.cover)
                    }
                }
                .build())
        val playbackState = when (state) {
            "playing" -> PlaybackState.STATE_PLAYING
            "paused" -> PlaybackState.STATE_PAUSED
            "loading", "reconnecting" ->
                PlaybackState.STATE_BUFFERING
            "unavailable" -> PlaybackState.STATE_ERROR
            else -> PlaybackState.STATE_STOPPED
        }
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setState(
                    playbackState,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (state == "playing") 1f else 0f)
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .build())
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }
        val manager = ContextCompat.getSystemService(
            this, NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) {
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Rádio",
                NotificationManager.IMPORTANCE_LOW).apply {
                description =
                    "Reprodução de rádio em segundo plano"
                setShowBadge(false)
            })
    }

    private fun pendingFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE
            } else {
                0
            }

    private fun actionIntent(
        action: String, requestCode: Int
    ): PendingIntent {
        val intent = Intent(this, RadioService::class.java)
            .setAction(action)
        val flags = pendingFlags()
        // Anterior/próxima/pausar da notificação chegam com o
        // app em segundo plano (tela bloqueada/minimizado).
        // getService comum é barrado pelas restrições de
        // background do Android 12+ quando o processo foi
        // encerrado e só a notificação restou: o toque não
        // fazia nada ou a estação divergia da tela. Como o
        // serviço é foreground de mídia, o PendingIntent
        // certo é o de foreground service (API 26+); abaixo
        // disso, getService continua valendo.
        return if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this, requestCode, intent, flags)
        } else {
            PendingIntent.getService(
                this, requestCode, intent, flags)
        }
    }

    private fun buildNotification(): Notification {
        val station = currentStation()
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, SiteActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            pendingFlags())
        val statusText = when (state) {
            "playing" -> station?.meta ?: "Tocando agora"
            "paused" -> "Pausado"
            "reconnecting" -> "Reconectando..."
            "unavailable" -> "Indisponível agora"
            else -> "Carregando..."
        }
        val builder = if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(station?.name ?: "Rádio")
            .setContentText(statusText)
            .setContentIntent(openApp)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(state != "paused" &&
                state != "unavailable")
            .addAction(
                android.R.drawable.ic_media_previous,
                "Anterior",
                actionIntent(ACTION_PREVIOUS, 1))
            .addAction(
                if (state == "playing")
                    android.R.drawable.ic_media_pause
                else android.R.drawable.ic_media_play,
                if (state == "playing") "Pausar" else "Tocar",
                actionIntent(
                    if (state == "playing") ACTION_PAUSE
                    else ACTION_RESUME, 2))
            .addAction(
                android.R.drawable.ic_media_next,
                "Próxima",
                actionIntent(ACTION_NEXT, 3))
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Parar",
                actionIntent(ACTION_STOP, 4))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2))
        return builder.build()
    }

    private fun startForegroundNow() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID, notification,
                    ServiceInfo
                        .FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        } catch (e: Exception) {
            // Sem foreground o Android pode encerrar o
            // processo; o estado continua honesto na tela.
            foregroundStarted = false
        }
    }

    private fun saveState() {
        val array = JSONArray()
        queue.forEach { station ->
            array.put(JSONObject()
                .put("id", station.id)
                .put("name", station.name)
                .put("url", station.url)
                .put("cover", station.cover)
                .put("meta", station.meta)
                .put("codec", station.codec)
                .put("bitrate", station.bitrate)
                .put("protocol", station.protocol))
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString("queue", array.toString())
            .putInt("index", index)
            .putBoolean("wantPlay", wantPlay)
            .putString("lastStationId",
                currentStation()?.id ?: "")
            .putString("playbackState", state)
            .putFloat("volume", player?.volume ?: 1f)
            .apply()
    }

    private fun restoreState(): Boolean {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val parsed = parseQueue(
            prefs.getString("queue", "[]") ?: "[]")
        if (parsed.isEmpty()) return false
        queue = parsed
        index = prefs.getInt("index", 0)
            .coerceIn(0, queue.lastIndex)
        wantPlay = prefs.getBoolean("wantPlay", false)
        player?.volume = prefs.getFloat("volume", 1f)
            .coerceIn(0f, 1f)
        return true
    }


    // ----- RADIO GUARDIAO 3.0 (interno, sem UI) -----
    private fun guardiaoPrefs() = getSharedPreferences(
        "nuvio-radio-guardiao", MODE_PRIVATE)

    private fun guardiaoStations(): JSONObject {
        return try {
            JSONObject(guardiaoPrefs().getString(
                "stations", "{}") ?: "{}")
        } catch (e: Exception) { JSONObject() }
    }

    private fun guardiaoKey(station: Station): String {
        if (station.id.isNotBlank()) return "id:" + station.id
        return "h:" + (station.url + "|" + station.name)
            .hashCode().toString(36)
    }

    private fun guardiaoFingerprint(
        create: Boolean = true
    ): JSONObject? {
        val station = currentStation() ?: return null
        val stations = guardiaoStations()
        val key = guardiaoKey(station)
        var fp = stations.optJSONObject(key)
        if (fp == null) {
            if (!create) return null
            fp = JSONObject()
                .put("plays", 0).put("successes", 0)
                .put("failures", 0).put("interruptions", 0)
                .put("recoveries", 0)
                .put("reconnectAttempts", 0)
                .put("unavailable", 0)
                .put("avgConnectMs", 0)
            stations.put(key, fp)
        }
        fp.put("protocol", station.protocol)
            .put("codec", station.codec.take(24))
            .put("bitrate", station.bitrate)
        return fp
    }

    private fun saveGuardiaoStations(stations: JSONObject) {
        // Teto de 80 emissoras: remove as mais antigas.
        while (stations.length() > 80) {
            var oldestKey: String? = null
            var oldestAt = Long.MAX_VALUE
            val keys = stations.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val at = stations.optJSONObject(key)
                    ?.optLong("lastSeenAt") ?: 0
                if (at < oldestAt) {
                    oldestAt = at
                    oldestKey = key
                }
            }
            if (oldestKey == null) break
            stations.remove(oldestKey)
        }
        guardiaoPrefs().edit()
            .putString("stations", stations.toString())
            .apply()
    }

    private fun updateFingerprint(
        change: (JSONObject) -> Unit
    ) {
        val station = currentStation() ?: return
        val stations = guardiaoStations()
        val key = guardiaoKey(station)
        val fp = stations.optJSONObject(key) ?: JSONObject()
            .put("plays", 0).put("successes", 0)
            .put("failures", 0).put("interruptions", 0)
            .put("recoveries", 0)
            .put("reconnectAttempts", 0)
            .put("unavailable", 0).put("avgConnectMs", 0)
        fp.put("protocol", station.protocol)
            .put("codec", station.codec.take(24))
            .put("bitrate", station.bitrate)
            .put("lastSeenAt", System.currentTimeMillis())
        change(fp)
        stations.put(key, fp)
        saveGuardiaoStations(stations)
    }

    private fun guardiaoProfile(): GuardiaoProfile {
        val station = currentStation()
        val fp = guardiaoFingerprint(create = false)
        val failures = fp?.optInt("failures") ?: 0
        val interruptions = fp?.optInt("interruptions") ?: 0
        val avgConnect = fp?.optLong("avgConnectMs") ?: 0
        val unstable = failures + interruptions >= 4
        val slowStation = avgConnect >= 6000
        val protocol = station?.protocol ?: "progressive"
        val bufferSec = if (protocol == "hls") {
            if (unstable) 45 else 30
        } else {
            if (unstable) 50 else 35
        }
        return GuardiaoProfile(
            bufferSec = bufferSec,
            maxAttempts = if (unstable) 10 else MAX_ATTEMPTS,
            stallMs = when {
                slowStation -> 20_000L
                unstable -> 15_000L
                else -> STALL_MS
            },
            backoffScale = if (slowStation) 1.5 else 1.0
        )
    }

    private fun guardiaoEvent(type: String, value: Long) {
        val prefs = guardiaoPrefs()
        val events = try {
            JSONArray(prefs.getString("events", "[]") ?: "[]")
        } catch (e: Exception) { JSONArray() }
        events.put(JSONObject()
            .put("type", type)
            .put("at", System.currentTimeMillis())
            .put("station", currentStation()?.let {
                guardiaoKey(it)
            } ?: "")
            .put("value", value))
        val trimmed = JSONArray()
        val from = maxOf(0, events.length() - 120)
        for (i in from until events.length()) {
            trimmed.put(events.opt(i))
        }
        prefs.edit().putString("events", trimmed.toString())
            .apply()
    }

    private fun guardiaoPlay() {
        updateFingerprint {
            it.put("plays", it.optInt("plays") + 1)
                .put("bufferSec", guardiaoProfile().bufferSec)
        }
    }

    private fun guardiaoConfirm() {
        val now = System.currentTimeMillis()
        val connectMs = if (startedAt > 0) {
            maxOf(0, now - startedAt)
        } else 0
        val reconnectMs = if (reconnectAt > 0) {
            maxOf(0, now - reconnectAt)
        } else 0
        updateFingerprint { fp ->
            fp.put("successes", fp.optInt("successes") + 1)
            if (connectMs > 0) {
                val avg = fp.optLong("avgConnectMs")
                fp.put("lastConnectMs", connectMs)
                    .put("avgConnectMs", if (avg > 0) {
                        (avg * 0.7 + connectMs * 0.3).toLong()
                    } else connectMs)
            }
            if (reconnectMs > 0) {
                fp.put("recoveries",
                    fp.optInt("recoveries") + 1)
            }
        }
        if (reconnectMs > 0) {
            guardiaoEvent("recovered", reconnectMs)
        }
        startedAt = 0
        reconnectAt = 0
    }

    private fun guardiaoFail(kind: String) {
        updateFingerprint {
            it.put("failures", it.optInt("failures") + 1)
                .put("lastFailureAt",
                    System.currentTimeMillis())
                .put("lastError", kind.take(40))
        }
        guardiaoEvent("failure", 0)
    }

    private fun guardiaoInterruption() {
        updateFingerprint {
            it.put("interruptions",
                it.optInt("interruptions") + 1)
        }
        if (reconnectAt == 0L) {
            reconnectAt = System.currentTimeMillis()
        }
        guardiaoEvent("interruption", 0)
    }

    private fun guardiaoRetry() {
        updateFingerprint {
            it.put("reconnectAttempts",
                it.optInt("reconnectAttempts") + 1)
        }
        guardiaoEvent("reconnect", attempt.toLong())
    }

    private fun guardiaoUnavailable() {
        updateFingerprint {
            it.put("unavailable",
                it.optInt("unavailable") + 1)
        }
        guardiaoEvent("unavailable", 0)
    }

    private fun networkHandover(kind: String) {
        guardiaoEvent("handover", 0)
        if (!wantPlay || handoverScheduled) return
        if (state != "reconnecting" &&
            state != "unavailable") return
        // Uma recuperacao por transicao, mesma emissora.
        handoverScheduled = true
        handler.postDelayed(handoverRunnable, 600)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(noisyReceiver) }
        catch (e: Exception) { }
        networkCallback?.let { callback ->
            try {
                ContextCompat.getSystemService(
                    this, ConnectivityManager::class.java)
                    ?.unregisterNetworkCallback(callback)
            } catch (e: Exception) { }
        }
        player?.release()
        player = null
        session?.release()
        session = null
        isActive = false
        if (state != "idle") {
            state = "idle"
            lastStateJson = stateJson()
            stateListener?.invoke(lastStateJson)
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "com.nuvio.play.radio.PLAY"
        const val ACTION_PAUSE = "com.nuvio.play.radio.PAUSE"
        const val ACTION_RESUME = "com.nuvio.play.radio.RESUME"
        const val ACTION_NEXT = "com.nuvio.play.radio.NEXT"
        const val ACTION_PREVIOUS =
            "com.nuvio.play.radio.PREVIOUS"
        const val ACTION_STOP = "com.nuvio.play.radio.STOP"
        const val EXTRA_QUEUE = "queue"
        const val EXTRA_INDEX = "index"
        private const val CHANNEL_ID = "nuvio-radio"
        private const val NOTIFICATION_ID = 4201
        private const val PREFS = "nuvio-radio"
        private const val MAX_ATTEMPTS = 8
        private const val STALL_MS = 12_000L

        @Volatile var isActive = false
        @Volatile var lastStateJson = "{\"state\":\"idle\"}"
        @Volatile var stateListener: ((String) -> Unit)? = null

        fun send(
            context: Context, action: String,
            queueJson: String? = null, index: Int = 0
        ) {
            val intent = Intent(context, RadioService::class.java)
                .setAction(action)
            if (queueJson != null) {
                intent.putExtra(EXTRA_QUEUE, queueJson)
                intent.putExtra(EXTRA_INDEX, index)
            }
            // Play/resume/next/previous nascem de toque do
            // usuario com o app na frente: foreground
            // service de midia permitido. Pause/stop tambem
            // sobem pelo mesmo caminho sem restricao nova.
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
