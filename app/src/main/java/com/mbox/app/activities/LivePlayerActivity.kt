package com.mbox.app.activities

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.util.Rational
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.adapters.PlaylistItemAdapter
import com.mbox.app.databinding.ActivityLivePlayerBinding
import com.mbox.app.models.Channel
import com.mbox.app.models.PlaylistItem
import com.mbox.app.player.PlayerDialogsHelper
import com.mbox.app.player.PlayerGestureHelper
import com.mbox.app.player.UniversalPlayerManager
import com.mbox.app.player.WatermarkOverlayController
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class LivePlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLivePlayerBinding
    private lateinit var app: MBoxApplication
    private lateinit var playerManager: UniversalPlayerManager

    private var channelList: List<Channel> = emptyList()
    private var currentChannel: Channel? = null
    private var directTitle: String = ""
    private var directUrl: String = ""
    private var directUa: String = ""
    private var directRef: String = ""

    private var currentUrlKey: String = "auto"
    private var activeStreamUrl: String = ""
    private var dbFallbackTriedForId: String = ""
    private var isFullscreen = false
    private var isLocked = false
    private var retryCount = 0
    private var hideControlsJob: Job? = null
    private var reconnectJob: Job? = null
    private var drawerAdapter: PlaylistItemAdapter? = null
    private var belowAdapter: PlaylistItemAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLivePlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        val playerConfig = app.contentRepository.playerConfig.value
        playerManager = UniversalPlayerManager(this, playerConfig)
        val exo = playerManager.buildPlayer(
            preferredAudioLang = app.cryptoPrefs.preferredAudioLanguage,
            subtitlesEnabled = app.cryptoPrefs.subtitlesEnabled
        )
        binding.playerView.player = exo
        WatermarkOverlayController.bindToPlayer(
            binding.tvWatermark,
            binding.playerView,
            exo
        ) { app.contentRepository.playerConfig.value }
        attachPlayerListener(exo)

        val channelId = intent.getStringExtra(Constants.EXTRA_CHANNEL_ID).orEmpty()
        val listIds = intent.getStringArrayListExtra(Constants.EXTRA_CHANNEL_LIST_IDS).orEmpty()
        directTitle = intent.getStringExtra(Constants.EXTRA_STREAM_TITLE).orEmpty()
        directUrl = intent.getStringExtra(Constants.EXTRA_STREAM_URL).orEmpty()
        directUa = intent.getStringExtra(Constants.EXTRA_STREAM_USER_AGENT).orEmpty()
        directRef = intent.getStringExtra(Constants.EXTRA_STREAM_REFERER).orEmpty()

        val allChannels = app.contentRepository.channels.value
        channelList = if (listIds.isNotEmpty()) {
            val map = allChannels.associateBy { it.id }
            listIds.mapNotNull { map[it] }.ifEmpty { allChannels }
        } else {
            allChannels
        }

        setupQuickChannelDrawer()
        setupControls()
        setupGestures()
        observeConfigsAndNetwork()

        if (channelId.isNotBlank()) {
            val found = channelList.find { it.id == channelId } ?: allChannels.find { it.id == channelId }
            if (found != null) {
                playChannel(found)
            } else {
                showStreamError("Channel not found")
            }
        } else if (directUrl.isNotBlank()) {
            binding.tvChannelTitle.text = directTitle.ifBlank { "Live Stream" }
            binding.btnPrevChannel.visibility = View.GONE
            binding.btnNextChannel.visibility = View.GONE
            binding.btnFavoriteChannel.visibility = View.GONE
            binding.btnQuickChannelList.visibility = View.GONE
            loadStream(directUrl, directUa, directRef)
        } else {
            showStreamError("No stream URL provided")
        }

        scheduleAutoHide()
    }

    private fun setupQuickChannelDrawer() {
        val items = channelList.mapIndexed { idx, ch ->
            PlaylistItem(
                id = ch.id,
                title = ch.name,
                streamUrl = ch.streamUrl,
                logoUrl = ch.logoUrl,
                group = ch.categoryName.ifBlank { "Live TV" },
                type = "live",
                order = idx
            )
        }
        val dAdapter = PlaylistItemAdapter { item ->
            binding.playerDrawerLayout.closeDrawer(GravityCompat.END)
            val ch = channelList.find { it.id == item.id } ?: return@PlaylistItemAdapter
            playChannel(ch)
        }
        drawerAdapter = dAdapter
        binding.rvQuickChannels.layoutManager = LinearLayoutManager(this)
        binding.rvQuickChannels.adapter = dAdapter
        dAdapter.submitList(items, currentChannel?.id.orEmpty())

        val bAdapter = PlaylistItemAdapter { item ->
            val ch = channelList.find { it.id == item.id } ?: return@PlaylistItemAdapter
            playChannel(ch)
        }
        belowAdapter = bAdapter
        binding.rvBelowChannels.layoutManager = LinearLayoutManager(this)
        binding.rvBelowChannels.adapter = bAdapter
        bAdapter.submitList(items, currentChannel?.id.orEmpty())
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnPlayPause.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            if (exo.isPlaying) exo.pause() else exo.play()
            scheduleAutoHide()
        }
        binding.btnPrevChannel.setOnClickListener { switchChannel(-1) }
        binding.btnNextChannel.setOnClickListener { switchChannel(1) }
        binding.btnQuickChannelList.setOnClickListener {
            binding.playerDrawerLayout.openDrawer(GravityCompat.END)
        }
        binding.btnFavoriteChannel.setOnClickListener {
            currentChannel?.let { app.userRepository.toggleFavoriteChannel(it.id) }
        }
        binding.btnPip.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    enterPictureInPictureMode(
                        PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                    )
                } catch (_: Exception) {
                    Toast.makeText(this, "Picture-in-Picture is not available", Toast.LENGTH_SHORT).show()
                }
            }
        }
        binding.btnWishlist.setOnClickListener {
            currentChannel?.let {
                app.userRepository.toggleFavoriteChannel(it.id)
                Toast.makeText(this, "My List updated", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnShare.setOnClickListener {
            val title = currentChannel?.name ?: directTitle.ifBlank { "M BOX Live TV" }
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Watch \"$title\" live on M BOX.\n${Constants.OFFICIAL_SITE_URL}"
                )
            }
            startActivity(Intent.createChooser(share, "Share"))
        }
        binding.btnAllChannels.setOnClickListener {
            binding.playerDrawerLayout.openDrawer(GravityCompat.END)
        }
        binding.btnSelQuality.setOnClickListener { binding.btnQuality.performClick() }
        binding.btnSelAudio.setOnClickListener { binding.btnAudioTrack.performClick() }
        binding.btnSelCc.setOnClickListener { binding.btnSubtitles.performClick() }
        binding.btnRetryStream.setOnClickListener { retryCurrentStream() }
        binding.btnRetryBottom.setOnClickListener { retryCurrentStream() }
        binding.btnRotateScreen.setOnClickListener { toggleFullscreen() }
        binding.btnFullscreen.setOnClickListener { toggleFullscreen() }
        binding.btnLockScreen.setOnClickListener { setScreenLock(true) }
        binding.btnUnlockScreen.setOnClickListener { setScreenLock(false) }

        binding.btnQuality.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            PlayerDialogsHelper.showQualitySelector(
                activity = this,
                player = exo,
                trackSelector = playerManager.trackSelector,
                separateQualityUrls = currentChannel?.qualityUrls.orEmpty(),
                currentUrlKey = currentUrlKey,
                preferredQuality = app.cryptoPrefs.preferredQuality,
                onSavePreferred = { app.cryptoPrefs.preferredQuality = it },
                onSwitchUrl = { key, url ->
                    currentUrlKey = key
                    val ch = currentChannel
                    loadStream(url, ch?.userAgent.orEmpty(), ch?.referer.orEmpty())
                }
            )
        }
        binding.btnAudioTrack.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            PlayerDialogsHelper.showAudioTrackSelector(this, exo, playerManager.trackSelector)
        }
        binding.btnSubtitles.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            PlayerDialogsHelper.showSubtitleSelector(this, exo, playerManager.trackSelector) { enabled ->
                app.cryptoPrefs.subtitlesEnabled = enabled
            }
        }
        binding.btnPlaybackInfo.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            PlayerDialogsHelper.showPlaybackInfo(this, exo, activeStreamUrl)
        }
    }

    private fun setupGestures() {
        val gestureHelper = PlayerGestureHelper(
            activity = this,
            container = binding.playerRootContainer,
            allowSeekGestures = false,
            isLocked = { isLocked },
            onSingleTap = { toggleControlsVisibility() },
            onSeekDelta = {},
            onHudUpdate = { label, pct, isBrightness ->
                binding.hudGesture.visibility = View.VISIBLE
                binding.ivHudIcon.setImageResource(
                    if (isBrightness) R.drawable.ic_brightness else R.drawable.ic_volume
                )
                binding.tvHudText.text = "$label $pct%"
            },
            onGestureEnd = { binding.hudGesture.visibility = View.GONE }
        )
        binding.playerRootContainer.setOnTouchListener(gestureHelper)
    }

    private fun observeConfigsAndNetwork() {
        lifecycleScope.launch {
            app.contentRepository.playerConfig.collect { cfg ->
                WatermarkOverlayController.apply(
                    binding.tvWatermark,
                    cfg,
                    binding.playerView,
                    playerManager.player?.videoSize
                )
            }
        }
        lifecycleScope.launch {
            app.userRepository.userProfile.collect { profile ->
                val chId = currentChannel?.id ?: return@collect
                val isFav = profile?.favoriteChannels?.get(chId) == true
                binding.btnFavoriteChannel.setImageResource(
                    if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
                )
                binding.ivWishlist.setImageResource(
                    if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
                )
            }
        }
        lifecycleScope.launch {
            app.networkMonitor.isConnected.collect { online ->
                if (online && binding.layoutStreamError.visibility == View.VISIBLE &&
                    app.cryptoPrefs.autoReconnect && activeStreamUrl.isNotBlank()
                ) {
                    retryCurrentStream()
                }
            }
        }
    }

    private fun playChannel(channel: Channel) {
        currentChannel = channel
        retryCount = 0
        drawerAdapter?.setActiveId(channel.id)
        belowAdapter?.setActiveId(channel.id)
        binding.tvChannelTitle.text = channel.name
        binding.tvNowPlayingTitle.text = channel.name
        binding.tvNowPlayingCategory.text =
            "LIVE  |  ${channel.categoryName.ifBlank { "Live TV" }}"
        app.contentRepository.recordRecentChannel(channel.id)

        val isFav = app.userRepository.userProfile.value?.favoriteChannels?.get(channel.id) == true
        binding.btnFavoriteChannel.setImageResource(
            if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
        )

        val prefQ = app.cryptoPrefs.preferredQuality
        val chosenUrl = channel.qualityUrls[prefQ]?.takeIf { it.isNotBlank() } ?: channel.streamUrl
        currentUrlKey = if (channel.qualityUrls[prefQ]?.isNotBlank() == true) prefQ else "auto"

        if (channel.defaultAudioLanguage.isNotBlank()) {
            playerManager.trackSelector.setParameters(
                playerManager.trackSelector.buildUponParameters()
                    .setPreferredAudioLanguage(channel.defaultAudioLanguage)
            )
        }
        binding.tvSelQuality.text = currentUrlKey.replaceFirstChar { it.uppercase() }
        loadStream(chosenUrl, channel.userAgent, channel.referer)
    }

    private fun loadStream(url: String, ua: String, ref: String) {
        activeStreamUrl = url
        binding.layoutStreamError.visibility = View.GONE
        binding.progressBuffer.visibility = View.VISIBLE

        if (!InputValidator.isSafeStreamUrl(url)) {
            showStreamError("Invalid or unsupported stream URL.")
            return
        }
        val ok = playerManager.prepareStream(
            streamUrl = url, userAgent = ua, referer = ref, isLive = true,
            extraHeaders = app.contentRepository.liveTvStreamHeaders()
        )
        if (!ok) {
            showStreamError("Could not initialize playback for this URL.")
        }
    }

    private fun retryCurrentStream() {
        val ch = currentChannel
        if (ch != null) {
            loadStream(activeStreamUrl.ifBlank { ch.streamUrl }, ch.userAgent, ch.referer)
        } else if (directUrl.isNotBlank()) {
            loadStream(directUrl, directUa, directRef)
        }
    }

    private fun switchChannel(delta: Int) {
        val cur = currentChannel ?: return
        if (channelList.size <= 1) return
        val idx = channelList.indexOfFirst { it.id == cur.id }.coerceAtLeast(0)
        val nextIdx = (idx + delta + channelList.size) % channelList.size
        playChannel(channelList[nextIdx])
    }

    private fun attachPlayerListener(exo: androidx.media3.exoplayer.ExoPlayer) {
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                binding.progressBuffer.visibility =
                    if (playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                if (playbackState == Player.STATE_READY) {
                    retryCount = 0
                    binding.layoutStreamError.visibility = View.GONE
                    scheduleAutoHide()
                }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.height > 0) {
                    binding.tvQualityBadge.text = "LIVE • ${videoSize.height}p"
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                binding.btnPlayPause.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
                if (isPlaying) scheduleAutoHide()
            }

            override fun onPlayerError(error: PlaybackException) {
                binding.progressBuffer.visibility = View.GONE
                val ch = currentChannel
                if (ch != null && dbFallbackTriedForId != ch.id) {
                    val fallback = app.contentRepository.findDbChannelFallback(ch)
                    if (fallback != null && fallback.streamUrl.isNotBlank()) {
                        dbFallbackTriedForId = ch.id
                        retryCount = 0
                        currentChannel = fallback.copy(id = ch.id)
                        loadStream(fallback.streamUrl, fallback.userAgent, fallback.referer)
                        return
                    }
                }
                val desc = playerManager.describePlaybackError(error)
                val maxRetries = app.contentRepository.playerConfig.value.maxRetryCount.coerceIn(0, 5)
                if (app.cryptoPrefs.autoReconnect &&
                    playerManager.isRecoverableError(error) &&
                    retryCount < maxRetries
                ) {
                    retryCount++
                    showStreamError("$desc\nAuto-reconnecting ($retryCount/$maxRetries)…")
                    reconnectJob?.cancel()
                    reconnectJob = lifecycleScope.launch {
                        delay(2000L * retryCount)
                        retryCurrentStream()
                    }
                } else {
                    showStreamError(desc)
                }
            }
        })
    }

    private fun showStreamError(msg: String) {
        binding.progressBuffer.visibility = View.GONE
        binding.layoutStreamError.visibility = View.VISIBLE
        binding.tvStreamErrorMessage.text = msg
    }

    private fun setScreenLock(locked: Boolean) {
        isLocked = locked
        if (locked) {
            binding.controlsOverlay.visibility = View.GONE
            binding.btnUnlockScreen.visibility = View.VISIBLE
        } else {
            binding.btnUnlockScreen.visibility = View.GONE
            binding.controlsOverlay.visibility = View.VISIBLE
            scheduleAutoHide()
        }
    }

    private fun toggleControlsVisibility() {
        if (isLocked) {
            binding.btnUnlockScreen.visibility =
                if (binding.btnUnlockScreen.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            return
        }
        val show = binding.controlsOverlay.visibility != View.VISIBLE
        binding.controlsOverlay.visibility = if (show) View.VISIBLE else View.GONE
        if (show) scheduleAutoHide()
    }

    private fun scheduleAutoHide() {
        hideControlsJob?.cancel()
        hideControlsJob = lifecycleScope.launch {
            delay(3000L)
            if (!isLocked && playerManager.player?.isPlaying == true) {
                binding.controlsOverlay.visibility = View.GONE
            }
        }
    }

    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        applyFullscreenUi(isFullscreen)
        requestedOrientation = if (isFullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun applyFullscreenUi(fullscreen: Boolean) {
        isFullscreen = fullscreen
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val params = binding.playerRootContainer.layoutParams
        if (fullscreen) {
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            binding.playerRootContainer.layoutParams = params
            binding.belowChannelsPanel.visibility = View.GONE
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            binding.btnFullscreen.setImageResource(R.drawable.ic_fullscreen_exit)
        } else {
            val portraitHeightPx = (240 * resources.displayMetrics.density).toInt()
            params.height = portraitHeightPx
            binding.playerRootContainer.layoutParams = params
            binding.belowChannelsPanel.visibility = View.VISIBLE
            controller.show(WindowInsetsCompat.Type.systemBars())
            binding.btnFullscreen.setImageResource(R.drawable.ic_fullscreen)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isLand = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLand != isFullscreen) {
            applyFullscreenUi(isLand)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> {
                switchChannel(1); true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> {
                switchChannel(-1); true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        playerManager.player?.pause()
    }

    override fun onDestroy() {
        hideControlsJob?.cancel()
        reconnectJob?.cancel()
        playerManager.release()
        super.onDestroy()
    }
}
