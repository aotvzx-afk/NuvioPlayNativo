package com.nuvio.play

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * NUVIO SMART PLAYER 2.0 - MODULO MULTIPROTOCOLO IPTV
 * HLS + MPEG-TS (marca Nuvio, dono 21/12/2026; ajuste
 * 23/12/2026: buffer adaptativo pela RAM do aparelho e
 * wake de rede durante a reproducao, sem servico em
 * segundo plano novo).
 *
 * Substitui o player antigo de canais do APK: uma unica
 * instancia ExoPlayer reutilizada nas trocas, deteccao
 * automatica do protocolo (extensao, query, hint da
 * interface e, so para URL dinamica sem extensao, sonda
 * curta de Content-Type + primeiros bytes), HlsMediaSource
 * para HLS, ProgressiveMediaSource/TsExtractor para
 * MPEG-TS continuo, Dash/Rtsp quando o formato pedir.
 * Erro de formato antes do primeiro frame tenta uma vez
 * o protocolo alternativo na mesma URL; erro de rede/
 * servidor nao vira troca de protocolo. Sem URL/token/
 * credencial em log ou evento. Filmes/series nao passam
 * por aqui.
 */
enum class NuvioProtocol { HLS, MPEG_TS, DASH, RTSP, UNKNOWN }

object NuvioStreamDetector {
    // hint da interface: 0=ts/desconhecido 1=hls 2=dash 3=rtsp
    fun detect(uri: Uri, hint: Int): NuvioProtocol {
        val scheme = (uri.scheme ?: "").lowercase()
        if (scheme == "rtsp") return NuvioProtocol.RTSP
        val path = (uri.path ?: "").lowercase()
        val query = (uri.query ?: "").lowercase()
        when {
            path.endsWith(".m3u8") || path.contains(".m3u8/") ->
                return NuvioProtocol.HLS
            path.endsWith(".mpd") -> return NuvioProtocol.DASH
            path.endsWith(".ts") || path.endsWith(".m2ts") ||
                path.endsWith(".mts") ->
                return NuvioProtocol.MPEG_TS
            query.contains("output=m3u8") ||
                query.contains("output=hls") ||
                query.contains("type=m3u8") ->
                return NuvioProtocol.HLS
            query.contains("output=ts") ||
                query.contains("output=mpegts") ->
                return NuvioProtocol.MPEG_TS
        }
        return when (hint) {
            1 -> NuvioProtocol.HLS
            2 -> NuvioProtocol.DASH
            3 -> NuvioProtocol.RTSP
            else -> NuvioProtocol.UNKNOWN
        }
    }

    fun fromContentType(contentType: String?): NuvioProtocol {
        val type = (contentType ?: "").lowercase()
        return when {
            type.contains("mpegurl") || type.contains("m3u8") ->
                NuvioProtocol.HLS
            type.contains("dash+xml") -> NuvioProtocol.DASH
            type.contains("mp2t") || type.contains("mpeg-ts") ||
                type.contains("video/ts") ||
                type.contains("video/mp4") ->
                // ProgressiveMediaSource: TsExtractor e
                // Mp4Extractor decidem pelo conteudo real.
                NuvioProtocol.MPEG_TS
            else -> NuvioProtocol.UNKNOWN
        }
    }

    // #EXTM3U = HLS; sync byte 0x47 a cada 188 = MPEG-TS.
    fun sniff(bytes: ByteArray, length: Int): NuvioProtocol {
        if (length <= 0) return NuvioProtocol.UNKNOWN
        val head = String(
            bytes, 0, minOf(length, 64), Charsets.UTF_8)
            .trimStart('﻿', ' ', '\n', '\r', '\t')
        if (head.startsWith("#EXTM3U")) return NuvioProtocol.HLS
        // Infinix: variante .ts entrega MP4 (ftyp/mdat).
        // Progressive abre; nao e HLS nem TS de verdade.
        if (length >= 8 &&
            String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp") {
            return NuvioProtocol.MPEG_TS
        }
        if (length >= 189 &&
            bytes[0] == 0x47.toByte() &&
            bytes[188] == 0x47.toByte()) {
            return NuvioProtocol.MPEG_TS
        }
        if (bytes[0] == 0x47.toByte()) {
            return NuvioProtocol.MPEG_TS
        }
        return NuvioProtocol.UNKNOWN
    }
}

/**
 * SmartMediaResolver (dono 23/12/2026): unico ponto que
 * monta o MediaItem. Valida http/https/rtsp, mime pela
 * dica declarada/protocolo detectado (extensao .m3u8/.mpd,
 * query, hint): HLS = APPLICATION_M3U8, DASH =
 * APPLICATION_MPD, MPEG-TS direto = video/mp2t (ANCONECT
 * nunca forca HLS). Protocolo conhecido nao espera sonda.
 * Headers NAO vao em RequestMetadata vazio: vao ligados
 * de verdade na fonte HTTP (DefaultHttpDataSource
 * defaultRequestProperties por reproducao, em httpFactory),
 * preservando User-Agent/Referer/Authorization da lista
 * sem expor em log/metrica.
 */
object SmartMediaResolver {
    fun isSupportedScheme(uri: Uri): Boolean {
        return when ((uri.scheme ?: "").lowercase()) {
            "http", "https", "rtsp" -> true
            else -> false
        }
    }

    fun mimeType(protocol: NuvioProtocol): String? {
        return when (protocol) {
            NuvioProtocol.HLS -> MimeTypes.APPLICATION_M3U8
            NuvioProtocol.DASH -> MimeTypes.APPLICATION_MPD
            NuvioProtocol.MPEG_TS -> MimeTypes.VIDEO_MP2T
            else -> null
        }
    }

    fun createMediaItem(
        uri: Uri, protocol: NuvioProtocol
    ): MediaItem {
        val builder = MediaItem.Builder().setUri(uri)
        mimeType(protocol)?.let { builder.setMimeType(it) }
        // Ao vivo longe da borda: alvo 10s atras evita
        // stall por segmento ainda nao publicado.
        builder.setLiveConfiguration(
            MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(10000)
                .setMinOffsetMs(6000)
                .setMaxOffsetMs(20000)
                .setMinPlaybackSpeed(0.97f)
                .setMaxPlaybackSpeed(1.03f)
                .build())
        return builder.build()
    }
}

class NuvioMultiprotocolPlayer(
    private val context: Context,
    private val onEvent: (JSONObject) -> Unit,
    private val onTouch: (String, Float, Float) -> Unit
) {
    private var player: ExoPlayer? = null
    private var view: PlayerView? = null
    private var playId: Long = 0
    private var currentUri: Uri? = null
    private var currentProtocol = NuvioProtocol.UNKNOWN
    private var currentHeaders: Map<String, String> = emptyMap()
    private var serverKey: String = ""
    private var triedAlternate = false
    private var hadFirstFrame = false
    private var generation = 0
    // TURBO metricas locais: selecao->primeiro quadro e
    // rebufferings desta selecao (sem URL/credencial).
    private var playStartedAtMs = 0L
    private var rebufferCount = 0
    private var bufferProfile = ""
    // DEEP PLAYER: frames realmente renderizados. Audio
    // seguindo com imagem congelada = posicao avanca e
    // este contador para; o JS recebe heartbeat 2s.
    @Volatile private var renderedFrames = 0L
    private val heartbeat = Handler(Looper.getMainLooper())
    private val heartbeatTick = object : Runnable {
        override fun run() {
            val exo = player ?: return
            onEvent(
                JSONObject()
                    .put("playId", playId)
                    .put("type", "progress")
                    .put("frames", renderedFrames)
                    .put("positionMs", exo.currentPosition)
                    .put("bufferedMs", exo.totalBufferedDuration)
                    .put("isPlaying", exo.isPlaying)
                    .put("state", exo.playbackState)
                    .put("protocol", currentProtocol.name))
            heartbeat.postDelayed(this, 2000)
        }
    }
    private val probePool = Executors.newSingleThreadExecutor()
    // Configuracao por servidor: host -> headers ja usados.
    private val serverHeaders =
        mutableMapOf<String, Map<String, String>>()

    private fun event(
        type: String, errorCode: String = "",
        errorClass: String = ""
    ) {
        onEvent(
            JSONObject()
                .put("playId", playId)
                .put("type", type)
                .put("errorCode", errorCode)
                .put("errorClass", errorClass)
                .put("protocol", currentProtocol.name))
    }

    private fun httpFactory(
        headers: Map<String, String>
    ): DefaultHttpDataSource.Factory {
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(
                headers["User-Agent"] ?: "NuvioPlayer/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8000)
            .setReadTimeoutMs(12000)
        val extra = headers.filterKeys {
            !it.equals("User-Agent", ignoreCase = true)
        }
        if (extra.isNotEmpty()) {
            factory.setDefaultRequestProperties(extra)
        }
        return factory
    }

    fun ensureView(): PlayerView {
        view?.let { return it }
        // Buffer estavel p/ retroprojetor fraco: comeca
        // rapido (0,8s), mantem colchao de 8-30s e depois
        // de travar so retoma com 1,5s guardados (igual NOVA), em vez
        // de voltar com 1s e congelar de novo em ciclo.
        // Buffer adaptativo (Smart Player 2.0): TV Box/
        // Fire Stick fraco (low-RAM ou heap <=128 MB) usa
        // colchao menor e teto de 12 MB p/ o Android nao
        // matar o app; aparelho normal mantem 8-30s/20 MB.
        // Inicio rapido nos dois: 0,7-0,8s p/ 1o quadro.
        val activityManager = context.getSystemService(
            Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryClassMb = activityManager?.memoryClass ?: 0
        val weakDevice = activityManager != null &&
            (activityManager.isLowRamDevice ||
                memoryClassMb <= 128)
        // NU PLAYER ENGINE (23/12/2026): 3 perfis nomeados.
        // tvbox-basico = buffer do dono 1500/12000/500/1000
        // (inicio 0,5s, retomada 1,0s: mais rapido que os
        // 0,7-0,8s/1,2-1,5s anteriores), teto 12 MB p/ TV
        // Box fraca. intermediario: colchao 6-20s/16 MB.
        // potente (heap >=256 MB): 8-30s/24 MB adaptativo.
        // Inicio/retomada rapidos do dono valem nos tres.
        val strongDevice = !weakDevice && memoryClassMb >= 256
        bufferProfile = when {
            weakDevice -> "tvbox-basico"
            strongDevice -> "potente"
            else -> "intermediario"
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                when (bufferProfile) {
                    "tvbox-basico" -> 1500
                    "potente" -> 8000
                    else -> 6000
                },
                when (bufferProfile) {
                    "tvbox-basico" -> 12000
                    "potente" -> 30000
                    else -> 20000
                },
                500,
                1000)
            .setTargetBufferBytes(
                (when (bufferProfile) {
                    "tvbox-basico" -> 12
                    "potente" -> 24
                    else -> 16
                }) * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(0, false)
            .build()
        val trackSelector = DefaultTrackSelector(context)
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setPreferredAudioLanguage("pt")
                .setForceHighestSupportedBitrate(false)
                // Teto 1080p: ABR nao sobe p/ 4K que o
                // decoder do projetor nao sustenta (audio
                // segue, imagem congela). Troca de codec/
                // mime no meio forca reinit do decoder:
                // desligada p/ nao congelar na adaptacao.
                .setMaxVideoSize(1920, 1080)
                .setAllowVideoMixedMimeTypeAdaptiveness(false)
                .setAllowVideoNonSeamlessAdaptiveness(false)
                .build())
        val renderers = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        val exo = ExoPlayer.Builder(context, renderers)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
        // Wi-Fi nao dorme no meio do canal (WAKE_LOCK ja
        // existe no manifesto p/ o radio; nenhum servico
        // em segundo plano novo).
        exo.setWakeMode(C.WAKE_MODE_NETWORK)
        exo.repeatMode = Player.REPEAT_MODE_OFF
        exo.playWhenReady = true
        exo.setVideoFrameMetadataListener { _, _, _, _ ->
            renderedFrames++
        }
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_BUFFERING) {
                    if (hadFirstFrame) rebufferCount++
                    event("buffering")
                } else if (state == Player.STATE_ENDED) {
                    event("ended")
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) event("playing")
            }

            override fun onRenderedFirstFrame() {
                hadFirstFrame = true
                onEvent(JSONObject()
                    .put("playId", playId)
                    .put("type", "firstFrame")
                    .put("firstFrameMs",
                        System.currentTimeMillis() -
                            playStartedAtMs)
                    .put("rebuffers", rebufferCount)
                    .put("bufferProfile", bufferProfile)
                    .put("protocol", currentProtocol.name))
            }

            override fun onPlayerError(
                error: PlaybackException
            ) {
                val errorClass = classify(error)
                // Formato errado (.ts que nao e TS, .m3u8
                // que nao e HLS): uma tentativa com o
                // protocolo alternativo, mesma URL/servidor.
                if (!hadFirstFrame && !triedAlternate &&
                    errorClass == "formato" &&
                    (currentProtocol == NuvioProtocol.HLS ||
                        currentProtocol ==
                            NuvioProtocol.MPEG_TS)) {
                    triedAlternate = true
                    val alternate =
                        if (currentProtocol == NuvioProtocol.HLS) {
                            NuvioProtocol.MPEG_TS
                        } else {
                            NuvioProtocol.HLS
                        }
                    currentUri?.let { uri ->
                        startSource(uri, alternate)
                        return
                    }
                }
                event(
                    "error",
                    PlaybackException.getErrorCodeName(
                        error.errorCode),
                    errorClass)
            }
        })
        val playerView = PlayerView(context)
        playerView.player = exo
        playerView.useController = false
        // Logo/artwork do canal nunca cobre o video.
        playerView.useArtwork = false
        playerView.defaultArtwork = null
        playerView.resizeMode =
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        playerView.keepScreenOn = true
        playerView.isFocusable = false
        playerView.isFocusableInTouchMode = false
        playerView.setBackgroundColor(Color.BLACK)
        playerView.visibility = View.GONE
        playerView.setOnTouchListener { v, motion ->
            val density = context.resources.displayMetrics
                .density.coerceAtLeast(0.5f)
            val action = when (motion.actionMasked) {
                MotionEvent.ACTION_DOWN -> "down"
                MotionEvent.ACTION_UP -> "up"
                MotionEvent.ACTION_CANCEL -> "cancel"
                else -> ""
            }
            if (action.isNotEmpty()) {
                onTouch(
                    action,
                    v.left / density + motion.x / density,
                    v.top / density + motion.y / density)
            }
            true
        }
        player = exo
        view = playerView
        return playerView
    }

    // formato x rede x servidor: nao confundir protocolo
    // com falha de conexao.
    private fun classify(error: PlaybackException): String {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "formato"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                "servidor"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT -> "rede"
            else -> "desconhecido"
        }
    }

    private fun mediaSource(
        uri: Uri, protocol: NuvioProtocol
    ): MediaSource {
        val item = SmartMediaResolver.createMediaItem(
            uri, protocol)
        val http = httpFactory(currentHeaders)
        return when (protocol) {
            NuvioProtocol.HLS -> HlsMediaSource.Factory(http)
                .setAllowChunklessPreparation(true)
                .createMediaSource(item)
            NuvioProtocol.DASH -> DashMediaSource.Factory(http)
                .createMediaSource(item)
            NuvioProtocol.RTSP -> RtspMediaSource.Factory()
                .createMediaSource(item)
            else -> ProgressiveMediaSource.Factory(
                http,
                DefaultExtractorsFactory())
                .createMediaSource(item)
        }
    }

    private fun startSource(uri: Uri, protocol: NuvioProtocol) {
        val exo = player ?: return
        currentProtocol = protocol
        exo.setMediaSource(mediaSource(uri, protocol))
        exo.playWhenReady = true
        exo.prepare()
    }

    /**
     * URL dinamica sem extensao: sonda curta fora da
     * thread principal (Content-Type + primeiros bytes).
     * URL conhecida (.m3u8/.ts) nao espera sonda nenhuma.
     */
    private fun probe(
        uri: Uri, gen: Int, done: (NuvioProtocol) -> Unit
    ) {
        probePool.execute {
            var found = NuvioProtocol.UNKNOWN
            var connection: HttpURLConnection? = null
            try {
                connection = URL(uri.toString())
                    .openConnection() as HttpURLConnection
                connection.connectTimeout = 2500
                connection.readTimeout = 2500
                connection.instanceFollowRedirects = true
                connection.setRequestProperty(
                    "User-Agent",
                    currentHeaders["User-Agent"]
                        ?: "NuvioPlayer/1.0")
                currentHeaders.forEach { (key, value) ->
                    if (!key.equals(
                            "User-Agent", ignoreCase = true)) {
                        connection.setRequestProperty(key, value)
                    }
                }
                found = NuvioStreamDetector.fromContentType(
                    connection.contentType)
                if (found == NuvioProtocol.UNKNOWN) {
                    val buffer = ByteArray(1024)
                    val read = connection.inputStream.use {
                        it.read(buffer)
                    }
                    found = NuvioStreamDetector.sniff(
                        buffer, read)
                }
            } catch (e: Exception) {
                // Sonda falhou: Progressive/TS e o padrao
                // IPTV; erro real classifica depois.
                found = NuvioProtocol.UNKNOWN
            } finally {
                try { connection?.disconnect() } catch (e: Exception) {}
            }
            if (gen == generation) {
                done(
                    if (found == NuvioProtocol.UNKNOWN) {
                        NuvioProtocol.MPEG_TS
                    } else {
                        found
                    })
            }
        }
    }

    fun play(
        id: Long, url: String, hint: Int,
        headers: Map<String, String>, server: String
    ): Boolean {
        val uri = try { Uri.parse(url) } catch (e: Exception) {
            return false
        }
        if (!SmartMediaResolver.isSupportedScheme(uri)) {
            return false
        }
        playId = id
        renderedFrames = 0
        playStartedAtMs = System.currentTimeMillis()
        rebufferCount = 0
        currentUri = uri
        triedAlternate = false
        hadFirstFrame = false
        val gen = ++generation
        serverKey = server.ifBlank { uri.host ?: "" }
        currentHeaders = headers.ifEmpty {
            serverHeaders[serverKey] ?: emptyMap()
        }
        if (headers.isNotEmpty()) {
            serverHeaders[serverKey] = headers
        }
        ensureView()
        heartbeat.removeCallbacks(heartbeatTick)
        heartbeat.postDelayed(heartbeatTick, 2000)
        val protocol = NuvioStreamDetector.detect(uri, hint)
        if (protocol == NuvioProtocol.UNKNOWN) {
            probe(uri, gen) { detected ->
                // Volta para a thread principal via view.
                view?.post {
                    if (gen == generation) {
                        startSource(uri, detected)
                    }
                }
            }
        } else {
            startSource(uri, protocol)
        }
        return true
    }

    // Recuperacao leve: volta p/ borda ao vivo sem
    // derrubar a conexao nem trocar de canal/caminho.
    fun recover(): Boolean {
        val exo = player ?: return false
        return try {
            if (exo.playbackState == Player.STATE_IDLE ||
                exo.playbackState == Player.STATE_ENDED) {
                exo.prepare()
            } else if (exo.isCurrentMediaItemLive) {
                exo.seekToDefaultPosition()
            }
            exo.playWhenReady = true
            exo.play()
            true
        } catch (e: Exception) { false }
    }

    fun stop() {
        generation++
        heartbeat.removeCallbacks(heartbeatTick)
        view?.visibility = View.GONE
        player?.stop()
        player?.clearMediaItems()
    }

    fun pause() {
        player?.pause()
    }

    fun resume() {
        player?.playWhenReady = true
        player?.play()
    }

    fun setVolume(volume: Double) {
        player?.volume = volume.coerceIn(0.0, 1.0).toFloat()
    }

    fun release() {
        generation++
        heartbeat.removeCallbacks(heartbeatTick)
        player?.release()
        player = null
        view = null
    }
}
