package com.mbox.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.mbox.app.models.PlayerConfig
import com.mbox.app.security.CryptoPrefs
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.DownloadsManager
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URLDecoder

@OptIn(UnstableApi::class)
class UniversalPlayerManager(
    private val context: Context,
    private val playerConfig: PlayerConfig
) {

    val trackSelector = DefaultTrackSelector(context)
    var player: ExoPlayer? = null
        private set

    fun buildPlayer(preferredAudioLang: String = "", subtitlesEnabled: Boolean = true): ExoPlayer {
        release()
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 18_000, 400, 900)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val paramsBuilder = trackSelector.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled)
        if (preferredAudioLang.isNotBlank()) {
            paramsBuilder.setPreferredAudioLanguage(preferredAudioLang)
        }
        trackSelector.setParameters(paramsBuilder)

        val extractorsFactory = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
            .setConstantBitrateSeekingEnabled(true)

        val exo = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context, extractorsFactory))
            .build()

        player = exo
        return exo
    }

    fun prepareStream(
        streamUrl: String,
        userAgent: String = "",
        referer: String = "",
        subtitleUrl: String = "",
        startPositionMs: Long = 0L,
        isLive: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
        cryptoPrefs: CryptoPrefs? = null
    ): Boolean {
        val exo = player ?: return false

        // Encrypted offline vault video playback (private internal storage, AES-256-CTR).
        if (DownloadsManager.isEncryptedUri(streamUrl)) {
            if (cryptoPrefs == null) return false
            val encFactory = EncryptedFileDataSource.Factory(context, cryptoPrefs)
            val extractorsFactory = DefaultExtractorsFactory()
                .setTsExtractorFlags(
                    DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                        DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
                )
                .setConstantBitrateSeekingEnabled(true)
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(streamUrl.trim()))
                .build()
            val mediaSource = DefaultMediaSourceFactory(encFactory, extractorsFactory)
                .createMediaSource(mediaItem)
            exo.setMediaSource(mediaSource)
            if (startPositionMs > 0L) exo.seekTo(startPositionMs)
            exo.prepare()
            exo.playWhenReady = true
            return true
        }

        if (!InputValidator.isSafeStreamUrl(streamUrl)) return false

        ensureCookieHandler()

        val rawTrimmed = streamUrl.trim()
        val pipeParts = rawTrimmed.split('|', limit = 2)
        val cleanUrl = pipeParts[0].trim()
        val headers = mutableMapOf<String, String>(
            "Accept" to "*/*",
            "Connection" to "keep-alive"
        )
        var effectiveUa = userAgent.trim()
        var effectiveRef = referer.trim()

        if (pipeParts.size > 1) {
            pipeParts[1].split('&').forEach { kv ->
                val idx = kv.indexOf('=')
                if (idx > 0) {
                    val k = kv.substring(0, idx).trim()
                    val v = try {
                        URLDecoder.decode(kv.substring(idx + 1).trim(), "UTF-8")
                    } catch (_: Exception) {
                        kv.substring(idx + 1).trim()
                    }
                    when {
                        k.equals("User-Agent", ignoreCase = true) -> effectiveUa = v
                        k.equals("Referer", ignoreCase = true) || k.equals("Referrer", ignoreCase = true) -> effectiveRef = v
                        k.isNotBlank() && v.isNotBlank() -> headers[k] = v
                    }
                }
            }
        }

        // M BOX API app-key streams: x-api-key + x-mbox-app on every request
        // (incl. HLS segments via the data source default headers), and
        // never Origin/Referer (the API blocks app keys that send them).
        val isMBoxApiStream = cleanUrl.contains("mbox.itsmuttakin.workers.dev") ||
            extraHeaders.containsKey("x-mbox-app")
        if (isMBoxApiStream) {
            headers.putAll(extraHeaders)
            headers.remove("Origin")
            headers.remove("Referer")
            effectiveRef = ""
        } else if (effectiveRef.isNotBlank()) {
            headers["Referer"] = effectiveRef
        }
        extractMacAddress(cleanUrl)?.let { mac ->
            if (!headers.containsKey("Cookie")) {
                headers["Cookie"] = "mac=$mac; stb_lang=en; timezone=GMT"
            }
            if (!headers.containsKey("X-User-Agent")) {
                headers["X-User-Agent"] = "Model: MAG250; Link: WiFi"
            }
            if (effectiveUa.isBlank()) {
                effectiveUa = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
            }
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(effectiveUa.ifBlank { "VLC/3.0.20 LibVLC/3.0.20" })
            .setConnectTimeoutMs(playerConfig.connectTimeoutMs.coerceIn(5000, 30000))
            .setReadTimeoutMs(playerConfig.connectTimeoutMs.coerceIn(5000, 30000))
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)
            .setDefaultRequestProperties(headers)

        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val extractorsFactory = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(!isLive)

        val inferredMime = inferMimeType(cleanUrl)
        val itemBuilder = MediaItem.Builder().setUri(Uri.parse(cleanUrl))
        inferredMime?.let { itemBuilder.setMimeType(it) }

        if (isLive) {
            itemBuilder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setMaxPlaybackSpeed(1.04f)
                    .build()
            )
        }

        if (subtitleUrl.isNotBlank() && InputValidator.isSafeWebUrl(subtitleUrl)) {
            val subMime = when {
                subtitleUrl.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
                subtitleUrl.contains(".ass", ignoreCase = true) ||
                    subtitleUrl.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitleUrl.trim()))
                .setMimeType(subMime)
                .setLanguage("en")
                .setLabel("External Subtitles")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            itemBuilder.setSubtitleConfigurations(listOf(subConfig))
        }

        val builtItem = itemBuilder.build()
        val mediaSource = if (inferredMime == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setAllowChunklessPreparation(true)
                .createMediaSource(builtItem)
        } else {
            DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                .createMediaSource(builtItem)
        }
        exo.setMediaSource(mediaSource)
        if (startPositionMs > 0L && !isLive) {
            exo.seekTo(startPositionMs)
        }
        exo.prepare()
        exo.playWhenReady = true
        return true
    }

    private fun inferMimeType(url: String): String? {
        val clean = url.lowercase().substringBefore('?').substringBefore('#')
        return when {
            clean.endsWith(".m3u8") || clean.contains("/m3u8") -> MimeTypes.APPLICATION_M3U8
            clean.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            clean.startsWith("rtsp://") -> MimeTypes.APPLICATION_RTSP
            else -> null // Sniff MP4, MKV, TS, M2TS, WebM, MOV, and extensionless IPTV streams automatically
        }
    }

    fun describePlaybackError(error: PlaybackException): String {
        val cause = error.cause
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            return when (cause.responseCode) {
                401, 403 -> "Stream access denied (HTTP ${cause.responseCode}). Authorization or headers may have expired."
                404, 410 -> "Stream unavailable or expired (HTTP ${cause.responseCode})."
                else -> "Server returned HTTP ${cause.responseCode}. Retrying…"
            }
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Network timeout or connection lost. Checking connection…"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                "This device does not support the stream's video/audio codec or container."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "Stream link rejected by server."
            else -> error.localizedMessage ?: "Playback interrupted. Tap retry."
        }
    }

    fun isRecoverableError(error: PlaybackException): Boolean {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> false
            else -> true
        }
    }

    private fun ensureCookieHandler() {
        if (CookieHandler.getDefault() == null) {
            CookieHandler.setDefault(CookieManager(null, CookiePolicy.ACCEPT_ALL))
        }
    }

    private fun extractMacAddress(url: String): String? {
        val match = Regex("""(?:^|[?&#])mac=([0-9A-Fa-f:]{11,17})""").find(url)
        return match?.groupValues?.getOrNull(1)
    }

    fun release() {
        player?.release()
        player = null
    }
}
