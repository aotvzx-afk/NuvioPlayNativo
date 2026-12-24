package com.nuvio.play

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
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
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.util.VLCVideoLayout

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

enum class NuvioEngine { MEDIA3, LIBVLC }

class NuvioMultiprotocolPlayer(
    private val context: Context,
    private val onEvent: (JSONObject) -> Unit,
    private val onTouch: (String, Float, Float) -> Unit
) {
    private var player: ExoPlayer? = null
    private var view: PlayerView? = null
    private var container: FrameLayout? = null
    // HYBRID ENGINE (dono 23/12/2026 22:39): Media3
    // principal; libVLC reserva sob demanda, so em falha
    // recuperavel de formato/decodificacao, uma tentativa,
    // nunca dois motores tocando. Liberado ao trocar/fechar.
    private var engine = NuvioEngine.MEDIA3
    private var libVlc: LibVLC? = null
    private var vlcPlayer: org.videolan.libvlc.MediaPlayer? = null
    private var vlcLayout: VLCVideoLayout? = null
    // COVER NATIVO 2.0.40 (dono 24/12/2026): previa e
    // ampliado preenchem a caixa sem faixa preta, sem
    // deformar e sem tocar motor/buffer/qualidade.
    // Media3 usa RESIZE_MODE_ZOOM; libVLC reserva usa
    // escala proporcional da superficie (mesmo corte).
    private var videoFillCover = true
    private var vlcVideoWidth = 0
    private var vlcVideoHeight = 0
    private var triedVlc = false
    private var vlcFirstFrameSent = false
    private var vlcBufferingCount = 0
    private var engineSwitchReason = ""
    private val diagnostics = ArrayDeque<JSONObject>()
    private var playId: Long = 0
    private var currentUri: Uri? = null
    private var currentProtocol = NuvioProtocol.UNKNOWN
    private var currentHeaders: Map<String, String> = emptyMap()
    private var serverKey: String = ""
    private var triedAlternate = false
    private var hadFirstFrame = false
    // NU SMART PLAYBACK ENGINE 1.0.0 (dono 24/12/2026):
    // router nativo com teto de 2 fallbacks por play
    // (protocolo alternativo + libVLC), deteccao de video
    // tampao finito curto em canal ao vivo e eventos de
    // duracao/primeiro frame/audio p/ a interface.
    private var fallbackAttempts = 0
    private var placeholderSent = false
    private var audioReadySent = false
    private var firstFrameSent = false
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
            if (engine == NuvioEngine.LIBVLC) {
                val vlc = vlcPlayer ?: return
                onEvent(
                    JSONObject()
                        .put("playId", playId)
                        .put("type", "progress")
                        // Sem contador de frames no libVLC:
                        // -1 = JS nao inventa freeze.
                        .put("frames", -1)
                        .put("positionMs", vlc.time)
                        .put("bufferedMs", 0)
                        .put("isPlaying", vlc.isPlaying)
                        .put("state", if (vlc.isPlaying) 3 else 2)
                        .put("engine", "libvlc")
                        .put("durationMs", vlc.length)
                        .put("isLive", vlc.length <= 0)
                        .put("protocol", currentProtocol.name))
                heartbeat.postDelayed(this, 2000)
                return
            }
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
                    .put("engine", "media3")
                    .put("durationMs", exo.duration)
                    .put("isLive", exo.isCurrentMediaItemLive)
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
                    .put("engine",
                        if (engine == NuvioEngine.LIBVLC) {
                            "libvlc"
                        } else {
                            "media3"
                        })
                .put("protocol", currentProtocol.name))
    }

    // Tampao: este player so toca canal ao vivo (filme/
    // serie nao passam aqui). Arquivo finito de 3-90s no
    // lugar do canal (VPLAY: mesmo MP4 de 30s em tudo)
    // nao e canal: avisa a interface p/ avancar de
    // caminho, sem tentar o mesmo tampao no outro motor.
    private fun isPlaceholderDuration(durationMs: Long): Boolean {
        return durationMs in 3001..90000
    }

    private fun reportPlaceholder(durationMs: Long): Boolean {
        if (placeholderSent ||
            !isPlaceholderDuration(durationMs)) {
            return false
        }
        placeholderSent = true
        diagnostic("video-tampao", "formato")
        onEvent(JSONObject()
            .put("playId", playId)
            .put("type", "placeholder")
            .put("durationMs", durationMs)
            .put("isLive", false)
            .put("errorClass", "formato")
            .put("errorCode", "VIDEO_TAMPAO")
            .put("engine",
                if (engine == NuvioEngine.LIBVLC) {
                    "libvlc"
                } else {
                    "media3"
                })
            .put("protocol", currentProtocol.name))
        // Para na hora: nao tocar video de estoque nem
        // segurar a conexao da lista enquanto a interface
        // avanca p/ o proximo caminho.
        if (engine == NuvioEngine.LIBVLC) {
            try { vlcPlayer?.stop() } catch (e: Exception) {}
        } else {
            try {
                player?.stop()
                player?.clearMediaItems()
            } catch (e: Exception) {}
        }
        return true
    }

    private fun reportAudioReady(codec: String) {
        if (audioReadySent) return
        audioReadySent = true
        onEvent(JSONObject()
            .put("playId", playId)
            .put("type", "audioReady")
            .put("audioCodec", codec)
            .put("engine",
                if (engine == NuvioEngine.LIBVLC) {
                    "libvlc"
                } else {
                    "media3"
                })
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

    fun setVideoFillMode(cover: Boolean) {
        videoFillCover = cover
        view?.resizeMode = if (cover) {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        applyVlcFill()
    }

    private fun applyVlcFill() {
        val layout = vlcLayout ?: return
        val box = container ?: return
        if (!videoFillCover || vlcVideoWidth <= 0 ||
            vlcVideoHeight <= 0 || box.width <= 0 ||
            box.height <= 0) {
            val lp = layout.layoutParams
            if (lp == null ||
                lp.width != FrameLayout.LayoutParams.MATCH_PARENT ||
                lp.height != FrameLayout.LayoutParams.MATCH_PARENT) {
                layout.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT)
            }
            return
        }
        // Superficie maior que a caixa, centrada e
        // recortada pela caixa: cover proporcional,
        // mesmo corte minimo do Media3 ZOOM, sem
        // mudar resolucao/bitrate/decodificacao.
        val scale = maxOf(
            box.width.toFloat() / vlcVideoWidth,
            box.height.toFloat() / vlcVideoHeight)
        val width = kotlin.math.ceil(
            vlcVideoWidth * scale).toInt()
            .coerceAtLeast(box.width)
        val height = kotlin.math.ceil(
            vlcVideoHeight * scale).toInt()
            .coerceAtLeast(box.height)
        val lp = layout.layoutParams
        if (lp == null || lp.width != width ||
            lp.height != height) {
            layout.layoutParams = FrameLayout.LayoutParams(
                width, height, Gravity.CENTER)
        }
    }

    fun ensureView(): View {
        container?.let { return it }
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
                if (state == Player.STATE_READY &&
                    reportPlaceholder(player?.duration ?: -1)) {
                    return
                }
                if (state == Player.STATE_BUFFERING) {
                    if (hadFirstFrame) rebufferCount++
                    event("buffering")
                } else if (state == Player.STATE_ENDED) {
                    event("ended")
                }
            }

            override fun onTimelineChanged(
                timeline: Timeline, reason: Int
            ) {
                // Duracao real da resposta (nao da extensao):
                // manifesto/arquivo finito curto = tampao.
                val exo = player ?: return
                if (!exo.isCurrentMediaItemLive) {
                    reportPlaceholder(exo.duration)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_AUDIO &&
                        group.isSelected) {
                        val format = group.getTrackFormat(0)
                        reportAudioReady(
                            format.codecs ?: format.sampleMimeType
                                ?: "")
                        return
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) event("playing")
            }

            override fun onRenderedFirstFrame() {
                if (placeholderSent) return
                if (reportPlaceholder(player?.duration ?: -1)) {
                    return
                }
                hadFirstFrame = true
                firstFrameSent = true
                onEvent(JSONObject()
                    .put("playId", playId)
                    .put("type", "firstFrame")
                    .put("firstFrameMs",
                        System.currentTimeMillis() -
                            playStartedAtMs)
                    .put("rebuffers", rebufferCount)
                    .put("bufferProfile", bufferProfile)
                    .put("durationMs", player?.duration ?: -1)
                    .put("isLive",
                        player?.isCurrentMediaItemLive ?: false)
                    .put("audioReady", audioReadySent)
                    .put("engine", "media3")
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
                    fallbackAttempts < 2 &&
                    errorClass == "formato" &&
                    (currentProtocol == NuvioProtocol.HLS ||
                        currentProtocol ==
                            NuvioProtocol.MPEG_TS)) {
                    triedAlternate = true
                    fallbackAttempts++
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
                // HYBRID: formato/decode que nem o
                // protocolo alternativo abriu vai p/ a
                // reserva libVLC, sem avisar erro p/
                // interface antes (ela avancaria de
                // caminho e derrubaria a tentativa).
                if ((errorClass == "formato" ||
                        errorClass == "desconhecido") &&
                    fallbackAttempts < 2 &&
                    startVlc(
                        "media3-" + errorClass + "-" +
                            PlaybackException.getErrorCodeName(
                                error.errorCode))) {
                    return
                }
                diagnostic("erro", errorClass)
                // Detalhe p/ a web sem credencial: status
                // HTTP (403/404/5xx) e classe da causa,
                // nunca URL/token/header.
                var cause: Throwable? = error.cause
                var httpStatus = 0
                var causeClass = ""
                while (cause != null) {
                    if (causeClass.isEmpty()) {
                        causeClass =
                            cause.javaClass.simpleName
                    }
                    if (cause is
                        HttpDataSource
                            .InvalidResponseCodeException) {
                        httpStatus = cause.responseCode
                        break
                    }
                    cause = cause.cause
                }
                onEvent(JSONObject()
                    .put("playId", playId)
                    .put("type", "error")
                    .put("errorCode",
                        PlaybackException.getErrorCodeName(
                            error.errorCode))
                    .put("errorClass", errorClass)
                    .put("httpStatus", httpStatus)
                    .put("causeClass", causeClass)
                    .put("engine", "media3")
                    .put("protocol", currentProtocol.name))
            }
        })
        val playerView = PlayerView(context)
        playerView.player = exo
        playerView.useController = false
        // Logo/artwork do canal nunca cobre o video.
        playerView.useArtwork = false
        playerView.defaultArtwork = null
        playerView.resizeMode = if (videoFillCover) {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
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
        val box = FrameLayout(context)
        box.setBackgroundColor(Color.BLACK)
        box.visibility = View.GONE
        box.addView(
            playerView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT))
        // Toque fantasma/preview: toque na superficie
        // nativa volta p/ interface igual nos dois motores.
        box.setOnTouchListener { v, motion ->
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
        box.addOnLayoutChangeListener { _, _, _, _, _,
                _, _, _, _ ->
            applyVlcFill()
        }
        container = box
        return box
    }

    private fun diagnostic(
        result: String, errorClass: String = ""
    ) {
        val item = JSONObject()
            .put("playId", playId)
            .put("type", "engineDiagnostic")
            .put("engine",
                if (engine == NuvioEngine.LIBVLC) {
                    "libvlc"
                } else {
                    "media3"
                })
            .put("protocol", currentProtocol.name)
            .put("bufferProfile", bufferProfile)
            .put("switchReason", engineSwitchReason)
            .put("bufferingCount",
                if (engine == NuvioEngine.LIBVLC) {
                    vlcBufferingCount
                } else {
                    rebufferCount
                })
            .put("firstFrameMs",
                if (hadFirstFrame) {
                    System.currentTimeMillis() - playStartedAtMs
                } else {
                    -1
                })
            .put("errorClass", errorClass)
            .put("fallbackAttempts", fallbackAttempts)
            .put("audioReady", audioReadySent)
            .put("placeholder", placeholderSent)
            .put("durationMs",
                if (engine == NuvioEngine.LIBVLC) {
                    vlcPlayer?.length ?: -1
                } else {
                    player?.duration ?: -1
                })
            .put("result", result)
        diagnostics.addLast(item)
        while (diagnostics.size > 20) diagnostics.removeFirst()
        onEvent(item)
    }

    private fun releaseVlc() {
        try { vlcPlayer?.stop() } catch (e: Exception) {}
        try { vlcPlayer?.detachViews() } catch (e: Exception) {}
        try { vlcPlayer?.release() } catch (e: Exception) {}
        vlcPlayer = null
        try { libVlc?.release() } catch (e: Exception) {}
        libVlc = null
        vlcVideoWidth = 0
        vlcVideoHeight = 0
        vlcLayout?.visibility = View.GONE
        if (engine == NuvioEngine.LIBVLC) {
            engine = NuvioEngine.MEDIA3
        }
    }

    // Reserva libVLC: inicializa so aqui, depois que o
    // Media3 falhou por formato/decode e o protocolo
    // alternativo ja foi tentado. Uma tentativa por play.
    private fun startVlc(reason: String): Boolean {
        val uri = currentUri ?: return false
        if (triedVlc || fallbackAttempts >= 2) return false
        triedVlc = true
        fallbackAttempts++
        engineSwitchReason = reason
        val box = container ?: return false
        // Nunca dois tocando: Media3 para e limpa antes.
        try {
            player?.stop()
            player?.clearMediaItems()
        } catch (e: Exception) {}
        view?.visibility = View.GONE
        return try {
            val caching = when (bufferProfile) {
                "tvbox-basico" -> 1500
                "potente" -> 3000
                else -> 2000
            }
            val options = arrayListOf(
                "--network-caching=$caching",
                "--live-caching=$caching",
                "--file-caching=$caching",
                "--http-reconnect",
                "--clock-jitter=0",
                "--clock-synchro=0")
            val vlc = LibVLC(context, options)
            libVlc = vlc
            val layout = vlcLayout ?: VLCVideoLayout(context).also {
                it.setBackgroundColor(Color.BLACK)
                box.addView(
                    it,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT))
                vlcLayout = it
            }
            layout.visibility = View.VISIBLE
            val mp = org.videolan.libvlc.MediaPlayer(vlc)
            vlcPlayer = mp
            engine = NuvioEngine.LIBVLC
            vlcFirstFrameSent = false
            vlcBufferingCount = 0
            mp.attachViews(layout, null, false, false)
            mp.setEventListener { ev ->
                when (ev.type) {
                    org.videolan.libvlc.MediaPlayer.Event.LengthChanged -> {
                        reportPlaceholder(ev.lengthChanged)
                    }
                    org.videolan.libvlc.MediaPlayer.Event.Playing -> {
                        if (reportPlaceholder(
                                vlcPlayer?.length ?: -1)) {
                            return@setEventListener
                        }
                        if ((vlcPlayer?.audioTracksCount ?: 0) > 0) {
                            reportAudioReady("libvlc")
                        }
                        event("playing")
                        // Canal so de audio: sem Vout em 3s,
                        // libera a interface do mesmo jeito.
                        heartbeat.postDelayed({
                            if (engine == NuvioEngine.LIBVLC &&
                                !vlcFirstFrameSent) {
                                vlcFirstFrameSent = true
                                hadFirstFrame = true
                                diagnostic("tocando")
                                onEvent(JSONObject()
                                    .put("playId", playId)
                                    .put("type", "firstFrame")
                                    .put("firstFrameMs",
                                        System.currentTimeMillis() -
                                            playStartedAtMs)
                                    .put("engine", "libvlc")
                                    .put("durationMs",
                                        vlcPlayer?.length ?: -1)
                                    .put("isLive",
                                        (vlcPlayer?.length ?: -1) <= 0)
                                    .put("audioReady",
                                        audioReadySent)
                                    .put("protocol",
                                        currentProtocol.name))
                            }
                        }, 3000)
                    }
                    org.videolan.libvlc.MediaPlayer.Event.Vout -> {
                        try {
                            val track = vlcPlayer
                                ?.currentVideoTrack
                            if (track != null &&
                                track.width > 0 &&
                                track.height > 0) {
                                vlcVideoWidth = track.width
                                vlcVideoHeight = track.height
                                container?.post {
                                    applyVlcFill()
                                }
                            }
                        } catch (e: Exception) {}
                        if (reportPlaceholder(
                                vlcPlayer?.length ?: -1)) {
                            return@setEventListener
                        }
                        if (ev.voutCount > 0 && !vlcFirstFrameSent) {
                            vlcFirstFrameSent = true
                            hadFirstFrame = true
                            diagnostic("tocando")
                            onEvent(JSONObject()
                                .put("playId", playId)
                                .put("type", "firstFrame")
                                .put("firstFrameMs",
                                    System.currentTimeMillis() -
                                        playStartedAtMs)
                                .put("engine", "libvlc")
                                .put("durationMs",
                                    vlcPlayer?.length ?: -1)
                                .put("isLive",
                                    (vlcPlayer?.length ?: -1) <= 0)
                                .put("audioReady", audioReadySent)
                                .put("protocol",
                                    currentProtocol.name))
                        }
                    }
                    org.videolan.libvlc.MediaPlayer.Event.Buffering -> {
                        if (hadFirstFrame) vlcBufferingCount++
                        event("buffering")
                    }
                    org.videolan.libvlc.MediaPlayer.Event.EncounteredError -> {
                        diagnostic("erro", "formato")
                        event("error", "LIBVLC_ERROR", "formato")
                    }
                    org.videolan.libvlc.MediaPlayer.Event.EndReached -> {
                        diagnostic("terminou")
                        event("ended")
                    }
                }
            }
            val media = Media(vlc, uri)
            media.setHWDecoderEnabled(true, false)
            media.addOption(":network-caching=$caching")
            media.addOption(":live-caching=$caching")
            val userAgent = currentHeaders["User-Agent"]
                ?: "NuvioPlayer/1.0"
            media.addOption(":http-user-agent=$userAgent")
            currentHeaders.forEach { (key, value) ->
                when {
                    key.equals("Referer", true) ->
                        media.addOption(":http-referrer=$value")
                    key.equals("User-Agent", true) -> Unit
                    else ->
                        media.addOption(":http-header=$key: $value")
                }
            }
            mp.media = media
            media.release()
            mp.play()
            diagnostic("reserva-iniciada")
            true
        } catch (e: Exception) {
            diagnostic("erro", "desconhecido")
            releaseVlc()
            view?.visibility = View.VISIBLE
            false
        }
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
                .setLoadErrorHandlingPolicy(
                    DefaultLoadErrorHandlingPolicy(3))
                .createMediaSource(item)
            NuvioProtocol.DASH -> DashMediaSource.Factory(http)
                .setLoadErrorHandlingPolicy(
                    DefaultLoadErrorHandlingPolicy(3))
                .createMediaSource(item)
            NuvioProtocol.RTSP -> RtspMediaSource.Factory()
                .createMediaSource(item)
            else -> ProgressiveMediaSource.Factory(
                http,
                DefaultExtractorsFactory())
                .setLoadErrorHandlingPolicy(
                    DefaultLoadErrorHandlingPolicy(3))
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
        // Troca de canal: reserva anterior libera a
        // memoria e o Media3 volta a ser o principal.
        releaseVlc()
        view?.visibility = View.VISIBLE
        engine = NuvioEngine.MEDIA3
        engineSwitchReason = ""
        currentUri = uri
        triedAlternate = false
        triedVlc = false
        hadFirstFrame = false
        fallbackAttempts = 0
        placeholderSent = false
        audioReadySent = false
        firstFrameSent = false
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
                container?.post {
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
        if (engine == NuvioEngine.LIBVLC) {
            val vlc = vlcPlayer ?: return false
            return try {
                if (!vlc.isPlaying) vlc.play()
                true
            } catch (e: Exception) { false }
        }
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
        releaseVlc()
        container?.visibility = View.GONE
        player?.stop()
        player?.clearMediaItems()
    }

    fun pause() {
        if (engine == NuvioEngine.LIBVLC) {
            try { vlcPlayer?.pause() } catch (e: Exception) {}
        } else {
            player?.pause()
        }
    }

    fun resume() {
        if (engine == NuvioEngine.LIBVLC) {
            try { vlcPlayer?.play() } catch (e: Exception) {}
        } else {
            player?.playWhenReady = true
            player?.play()
        }
    }

    fun setVolume(volume: Double) {
        val v = volume.coerceIn(0.0, 1.0)
        if (engine == NuvioEngine.LIBVLC) {
            try {
                vlcPlayer?.volume = (v * 100).toInt()
            } catch (e: Exception) {}
        } else {
            player?.volume = v.toFloat()
        }
    }

    fun release() {
        generation++
        heartbeat.removeCallbacks(heartbeatTick)
        releaseVlc()
        try { probePool.shutdownNow() } catch (e: Exception) {}
        try { view?.player = null } catch (e: Exception) {}
        player?.release()
        player = null
        view = null
        container = null
        vlcLayout = null
        diagnostics.clear()
        serverHeaders.clear()
    }
}
