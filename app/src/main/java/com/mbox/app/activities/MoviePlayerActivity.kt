package com.mbox.app.activities

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.util.Rational
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.adapters.EpisodeButtonAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.adapters.PlaylistItemAdapter
import com.mbox.app.databinding.ActivityMoviePlayerBinding
import com.mbox.app.models.Movie
import com.mbox.app.models.PlaylistItem
import com.mbox.app.models.WatchProgress
import com.mbox.app.player.PlayerDialogsHelper
import com.mbox.app.player.PlayerGestureHelper
import com.mbox.app.player.UniversalPlayerManager
import com.mbox.app.player.WatermarkOverlayController
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants
import com.mbox.app.utils.DownloadsManager
import com.mbox.app.utils.TimeUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class MoviePlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMoviePlayerBinding
    private lateinit var app: MBoxApplication
    private lateinit var playerManager: UniversalPlayerManager

    private var movieList: List<Movie> = emptyList()
    private var currentMovie: Movie? = null
    private var directTitle: String = ""
    private var directUrl: String = ""
    private var directUa: String = ""
    private var directRef: String = ""
    private var directSubUrl: String = ""
    private var activeAnimeId: String = ""
    private var activeAudioTracks: Map<String, String> = emptyMap()
    private var currentAudioLang: String = ""

    private var currentUrlKey: String = "auto"
    private var activeStreamUrl: String = ""
    private var isFullscreen = false
    private var isLocked = false
    private var isUserSeeking = false
    private var currentSpeed = 1.0f
    private var activeSeason: Int = 1
    private var activeEpisodeId: String = ""
    private var hideControlsJob: Job? = null
    private var progressLoopJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMoviePlayerBinding.inflate(layoutInflater)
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

        val movieId = intent.getStringExtra(Constants.EXTRA_MOVIE_ID).orEmpty()
        val listIds = intent.getStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS).orEmpty()
        val forceRestart = intent.getBooleanExtra(Constants.EXTRA_FORCE_RESTART, false)
        directTitle = intent.getStringExtra(Constants.EXTRA_STREAM_TITLE).orEmpty()
        directUrl = intent.getStringExtra(Constants.EXTRA_STREAM_URL).orEmpty()
        directUa = intent.getStringExtra(Constants.EXTRA_STREAM_USER_AGENT).orEmpty()
        directRef = intent.getStringExtra(Constants.EXTRA_STREAM_REFERER).orEmpty()
        directSubUrl = intent.getStringExtra(Constants.EXTRA_SUBTITLE_URL).orEmpty()
        activeAnimeId = intent.getStringExtra(Constants.EXTRA_ANIME_ID).orEmpty()
        activeEpisodeId = intent.getStringExtra(Constants.EXTRA_ANIME_EP_ID).orEmpty()

        val audioNames = intent.getStringArrayListExtra(Constants.EXTRA_AUDIO_TRACK_NAMES).orEmpty()
        val audioUrls = intent.getStringArrayListExtra(Constants.EXTRA_AUDIO_TRACK_URLS).orEmpty()
        if (audioNames.isNotEmpty() && audioNames.size == audioUrls.size) {
            activeAudioTracks = audioNames.zip(audioUrls).toMap()
            currentAudioLang = audioNames.firstOrNull().orEmpty()
        }

        val allMovies = app.contentRepository.movies.value
        movieList = if (listIds.isNotEmpty()) {
            val map = allMovies.associateBy { it.id }
            listIds.mapNotNull { map[it] }.ifEmpty { allMovies }
        } else {
            allMovies
        }

        setupBelowMoviesList()
        setupControls()
        setupBelowPanelActions()
        setupGestures()
        observeConfigs()
        startProgressLoop()

        if (movieId.isNotBlank()) {
            val found = movieList.find { it.id == movieId } ?: allMovies.find { it.id == movieId }
            if (found != null) {
                playMovie(found, forceRestart)
            } else {
                showStreamError("Movie not found")
            }
        } else if (directUrl.isNotBlank()) {
            binding.tvMovieTitle.text = directTitle.ifBlank { "Video" }
            binding.tvNowPlayingMovieTitle.text = directTitle.ifBlank { "Video" }
            binding.tvNowPlayingMovieMeta.text = if (activeAudioTracks.size > 1) {
                "Dual Audio (${activeAudioTracks.keys.joinToString(" / ")})"
            } else {
                "Stream"
            }
            binding.btnPrevMovie.visibility = View.GONE
            binding.btnNextMovie.visibility = View.GONE
            loadStream(directUrl, directUa, directRef, directSubUrl, 0L)
        } else {
            showStreamError("No video URL provided")
        }

        scheduleAutoHide()
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnPlayPause.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            if (exo.isPlaying) exo.pause() else exo.play()
            scheduleAutoHide()
        }
        binding.btnSeekBack.setOnClickListener { seekBy(-10_000L) }
        binding.btnSeekForward.setOnClickListener { seekBy(10_000L) }
        binding.btnRestartMovie.setOnClickListener {
            playerManager.player?.seekTo(0L)
            playerManager.player?.play()
            Toast.makeText(this, "Restarted", Toast.LENGTH_SHORT).show()
        }
        binding.btnPrevMovie.setOnClickListener { stepMovie(-1) }
        binding.btnNextMovie.setOnClickListener { stepMovie(1) }
        binding.btnRetryStream.setOnClickListener {
            val m = currentMovie
            if (m != null) playMovie(m, forceRestart = false)
            else if (directUrl.isNotBlank()) loadStream(directUrl, directUa, directRef, "", 0L)
        }
        binding.btnLockScreen.setOnClickListener { setScreenLock(true) }
        binding.btnUnlockScreen.setOnClickListener { setScreenLock(false) }
        binding.btnRotateScreen.setOnClickListener { toggleFullscreen() }
        binding.btnFullscreen.setOnClickListener { toggleFullscreen() }

        binding.btnSpeed.setOnClickListener { showSpeedDialog() }
        binding.btnQuality.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            PlayerDialogsHelper.showQualitySelector(
                activity = this,
                player = exo,
                trackSelector = playerManager.trackSelector,
                separateQualityUrls = currentMovie?.qualityUrls.orEmpty(),
                currentUrlKey = currentUrlKey,
                preferredQuality = app.cryptoPrefs.preferredQuality,
                onSavePreferred = { app.cryptoPrefs.preferredQuality = it },
                onSwitchUrl = { key, url ->
                    currentUrlKey = key
                    val pos = exo.currentPosition
                    val m = currentMovie
                    loadStream(url, m?.userAgent.orEmpty(), m?.referer.orEmpty(), m?.subtitleUrl.orEmpty(), pos)
                }
            )
        }
        binding.btnAudioTrack.setOnClickListener {
            val exo = playerManager.player ?: return@setOnClickListener
            val tracksMap = currentMovie?.audioTracks?.takeIf { it.isNotEmpty() } ?: activeAudioTracks
            PlayerDialogsHelper.showAudioTrackSelector(
                activity = this,
                player = exo,
                trackSelector = playerManager.trackSelector,
                separateAudioUrls = tracksMap,
                currentAudioLang = currentAudioLang,
                onSwitchAudioUrl = { lang, url ->
                    currentAudioLang = lang
                    val pos = exo.currentPosition
                    val m = currentMovie
                    loadStream(
                        url,
                        m?.userAgent ?: directUa,
                        m?.referer ?: directRef,
                        m?.subtitleUrl ?: directSubUrl,
                        pos
                    )
                    Toast.makeText(this, "Audio: $lang", Toast.LENGTH_SHORT).show()
                }
            )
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

        binding.seekBarMovie.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tvPosition.text = TimeUtils.formatDurationMs(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = false
                val target = seekBar?.progress?.toLong() ?: 0L
                playerManager.player?.seekTo(target)
                scheduleAutoHide()
            }
        })
    }

    private fun setupGestures() {
        val gestureHelper = PlayerGestureHelper(
            activity = this,
            container = binding.playerRootContainer,
            allowSeekGestures = true,
            isLocked = { isLocked },
            onSingleTap = { toggleControlsVisibility() },
            onSeekDelta = { delta -> seekBy(delta) },
            onHudUpdate = { label, pct, isBrightness ->
                binding.hudGesture.visibility = View.VISIBLE
                binding.ivHudIcon.setImageResource(
                    if (isBrightness) R.drawable.ic_brightness else R.drawable.ic_volume
                )
                binding.tvHudText.text = "$label $pct%"
            },
            onGestureEnd = { binding.hudGesture.visibility = View.GONE },
            onHorizontalSeekPreview = { deltaMs ->
                val exo = playerManager.player ?: return@PlayerGestureHelper
                val dur = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                val target = (exo.currentPosition + deltaMs).coerceIn(0L, dur)
                val sec = deltaMs / 1000L
                val sign = if (sec >= 0) "+" else ""
                binding.hudGesture.visibility = View.VISIBLE
                binding.ivHudIcon.setImageResource(
                    if (sec >= 0) R.drawable.ic_forward_10 else R.drawable.ic_replay_10
                )
                binding.tvHudText.text = "${sign}${sec}s • ${TimeUtils.formatDurationMs(target)}"
            },
            onHorizontalSeekCommit = { deltaMs -> seekBy(deltaMs) },
            onHoldSpeedStart = {
                playerManager.player?.setPlaybackSpeed(2.0f)
                binding.hudGesture.visibility = View.VISIBLE
                binding.ivHudIcon.setImageResource(R.drawable.ic_speed)
                binding.tvHudText.text = "2.0x Speed >>"
            },
            onHoldSpeedEnd = {
                playerManager.player?.setPlaybackSpeed(currentSpeed)
                binding.hudGesture.visibility = View.GONE
            }
        )
        binding.playerRootContainer.setOnTouchListener(gestureHelper)
    }

    private fun observeConfigs() {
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
    }

    private fun playMovie(movie: Movie, forceRestart: Boolean) {
        saveCurrentWatchProgress()
        currentMovie = movie
        binding.tvMovieTitle.text = movie.title
        binding.tvNowPlayingMovieTitle.text = movie.title
        binding.tvNowPlayingMovieMeta.text = listOf(
            if (movie.rating.isNotBlank()) "★ ${movie.rating}" else "",
            movie.releaseYear.toString(),
            movie.language.ifBlank { movie.audioLanguage },
            movie.genre.ifBlank { "Movie" },
            movie.duration
        ).filter { it.isNotBlank() }.joinToString("  |  ")
        binding.tvSelAudio.text = movie.audioLanguage.ifBlank {
            movie.audioTracks.keys.firstOrNull() ?: "Audio"
        }
        binding.tvSelQuality.text = currentUrlKey.replaceFirstChar { it.uppercase() }
        binding.tvQualityBadge.text = currentUrlKey.replaceFirstChar { it.uppercase() }
        refreshWishlistIcon()
        app.contentRepository.recordRecentMovie(movie.id)

        val prefQ = app.cryptoPrefs.preferredQuality
        val chosenUrl = movie.qualityUrls[prefQ]?.takeIf { it.isNotBlank() } ?: movie.videoUrl
        currentUrlKey = if (movie.qualityUrls[prefQ]?.isNotBlank() == true) prefQ else "auto"

        if (movie.audioLanguage.isNotBlank()) {
            playerManager.trackSelector.setParameters(
                playerManager.trackSelector.buildUponParameters()
                    .setPreferredAudioLanguage(movie.audioLanguage)
            )
        }

        val resumePos = if (forceRestart) {
            0L
        } else {
            val remotePos = app.userRepository.userProfile.value?.watchProgress?.get(movie.id)?.positionMs ?: 0L
            val (localPos, _) = app.cryptoPrefs.getWatchPosition(movie.id)
            maxOf(remotePos, localPos).takeIf { it > 10_000L } ?: 0L
        }

        loadStream(chosenUrl, movie.userAgent, movie.referer, movie.subtitleUrl, resumePos)
    }

    private fun loadStream(url: String, ua: String, ref: String, subtitleUrl: String, startPosMs: Long) {
        activeStreamUrl = url
        binding.layoutStreamError.visibility = View.GONE
        binding.progressBuffer.visibility = View.VISIBLE

        val isEncryptedOffline = com.mbox.app.utils.DownloadsManager.isEncryptedUri(url)
        if (!isEncryptedOffline && !InputValidator.isSafeStreamUrl(url)) {
            showStreamError("Invalid or unsupported video URL.")
            return
        }
        val ok = playerManager.prepareStream(
            streamUrl = url,
            userAgent = ua,
            referer = ref,
            subtitleUrl = subtitleUrl,
            startPositionMs = startPosMs,
            isLive = false,
            cryptoPrefs = app.cryptoPrefs
        )
        if (!ok) {
            showStreamError("Could not initialize playback for this video.")
        }
    }

    private fun stepMovie(delta: Int) {
        val cur = currentMovie ?: return
        val idx = movieList.indexOfFirst { it.id == cur.id }
        val nextIdx = idx + delta
        if (nextIdx in movieList.indices) {
            playMovie(movieList[nextIdx], forceRestart = false)
        } else {
            Toast.makeText(this, "No more movies in this list", Toast.LENGTH_SHORT).show()
        }
    }

    private fun seekBy(deltaMs: Long) {
        val exo = playerManager.player ?: return
        val dur = exo.duration.coerceAtLeast(0L)
        val next = (exo.currentPosition + deltaMs).coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
        exo.seekTo(next)
        scheduleAutoHide()
        Toast.makeText(
            this,
            if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val labels = arrayOf("0.5x", "0.75x", "1.0x (Normal)", "1.25x", "1.5x", "2.0x")
        val checked = speeds.indexOfFirst { it == currentSpeed }.coerceAtLeast(2)
        MaterialAlertDialogBuilder(this)
            .setTitle("Playback Speed")
            .setSingleChoiceItems(labels, checked) { dialog, idx ->
                currentSpeed = speeds[idx]
                playerManager.player?.setPlaybackSpeed(currentSpeed)
                dialog.dismiss()
            }
            .show()
    }

    private fun attachPlayerListener(exo: androidx.media3.exoplayer.ExoPlayer) {
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                binding.progressBuffer.visibility =
                    if (playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                if (playbackState == Player.STATE_READY) {
                    binding.layoutStreamError.visibility = View.GONE
                    scheduleAutoHide()
                }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.height > 0) {
                    binding.tvQualityBadge.text = "${videoSize.height}p"
                    if (currentUrlKey == "auto") binding.tvSelQuality.text = "${videoSize.height}p"
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                binding.btnPlayPause.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
                if (isPlaying) {
                    scheduleAutoHide()
                } else {
                    hideControlsJob?.cancel()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                binding.progressBuffer.visibility = View.GONE
                showStreamError(playerManager.describePlaybackError(error))
            }
        })
    }

    private fun startProgressLoop() {
        progressLoopJob = lifecycleScope.launch {
            var tick = 0
            while (isActive) {
                val exo = playerManager.player
                if (exo != null) {
                    val dur = exo.duration.coerceAtLeast(0L)
                    val pos = exo.currentPosition.coerceAtLeast(0L)
                    if (!isUserSeeking && dur > 0L) {
                        binding.seekBarMovie.max = dur.toInt()
                        binding.seekBarMovie.progress = pos.toInt()
                        binding.tvPosition.text = TimeUtils.formatDurationMs(pos)
                        binding.tvDuration.text = TimeUtils.formatDurationMs(dur)
                    }
                    if (++tick % 5 == 0 && exo.isPlaying) {
                        saveCurrentWatchProgress()
                    }
                }
                delay(1000L)
            }
        }
    }

    private fun saveCurrentWatchProgress() {
        val m = currentMovie ?: return
        val exo = playerManager.player ?: return
        val pos = exo.currentPosition.coerceAtLeast(0L)
        val dur = exo.duration.coerceAtLeast(0L)
        if (pos > 3000L && dur > 0L) {
            app.userRepository.saveMovieWatchProgress(
                WatchProgress(
                    movieId = m.id,
                    title = m.title,
                    posterUrl = m.posterUrl.ifBlank { m.bannerUrl },
                    positionMs = pos,
                    durationMs = dur,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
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

    private fun setupBelowMoviesList() {
        val animeSeries = if (activeAnimeId.isNotBlank()) {
            app.contentRepository.animeList.value.find { it.id == activeAnimeId }
        } else null

        if (animeSeries != null) {
            val eps = animeSeries.orderedEpisodes()
            val currentEp = eps.find { it.id == activeEpisodeId } ?: eps.firstOrNull()
            if (currentEp != null) {
                activeSeason = currentEp.seasonNumber
                if (activeEpisodeId.isBlank()) activeEpisodeId = currentEp.id
            }
            binding.tvSelSeason.text = "Season %02d".format(activeSeason)
            binding.tvNowPlayingMovieTitle.text = animeSeries.title
            binding.tvNowPlayingMovieMeta.text =
                "${animeSeries.releaseYear}  |  ${animeSeries.genre}  |  ${eps.size} Episodes"
            renderEpisodeButtons()
            val adapter = PlaylistItemAdapter { item ->
                val ep = eps.find { it.id == item.id } ?: return@PlaylistItemAdapter
                directTitle = "${animeSeries.title} • S${ep.seasonNumber} E${ep.episodeNumber}"
                directUrl = ep.videoUrl
                directSubUrl = ep.subtitleUrl
                activeAudioTracks = ep.audioTracks
                currentAudioLang = ep.audioTracks.keys.firstOrNull().orEmpty()
                binding.tvMovieTitle.text = directTitle
                binding.tvNowPlayingMovieTitle.text = directTitle
                binding.tvNowPlayingMovieMeta.text = if (ep.audioTracks.size > 1) {
                    "Season ${ep.seasonNumber} • Dual Audio (${ep.audioTracks.keys.joinToString(" / ")})"
                } else {
                    "Season ${ep.seasonNumber} • Episode ${ep.episodeNumber}"
                }
                loadStream(ep.videoUrl, "", "", ep.subtitleUrl, 0L)
            }
            binding.rvBelowMovies.layoutManager = LinearLayoutManager(this)
            binding.rvBelowMovies.adapter = adapter
            adapter.submitList(
                eps.mapIndexed { idx, ep ->
                    val dual = if (ep.audioTracks.size > 1) " • Dual Audio" else ""
                    PlaylistItem(
                        id = ep.id,
                        title = "S${ep.seasonNumber} E${ep.episodeNumber}: ${ep.title.ifBlank { "Episode ${ep.episodeNumber}" }}",
                        streamUrl = ep.videoUrl,
                        logoUrl = animeSeries.posterUrl,
                        group = "Season ${ep.seasonNumber}$dual",
                        type = "movie",
                        order = idx
                    )
                }
            )
            return
        }

        val adapter = PlaylistItemAdapter { item ->
            val m = movieList.find { it.id == item.id } ?: return@PlaylistItemAdapter
            playMovie(m, forceRestart = false)
        }
        binding.rvBelowMovies.layoutManager = LinearLayoutManager(this)
        binding.rvBelowMovies.adapter = adapter
        adapter.submitList(
            movieList.mapIndexed { idx, m ->
                PlaylistItem(
                    id = m.id,
                    title = m.title,
                    streamUrl = m.videoUrl,
                    logoUrl = m.posterUrl,
                    group = "${m.genre.ifBlank { "Movie" }} • ${m.releaseYear}",
                    type = "movie",
                    order = idx
                )
            }
        )
    }


    private fun refreshWishlistIcon() {
        val m = currentMovie
        val isFav = m != null &&
            app.userRepository.userProfile.value?.favoriteMovies?.get(m.id) == true
        binding.ivWishlist.setImageResource(
            if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
        )
    }

    private fun setupBelowPanelActions() {
        binding.btnPip.setOnClickListener { enterPip() }
        binding.btnCcBadge.setOnClickListener { binding.btnSubtitles.performClick() }
        binding.btnSelAudio.setOnClickListener { binding.btnAudioTrack.performClick() }
        binding.btnSelQuality.setOnClickListener { binding.btnQuality.performClick() }
        binding.btnSelCc.setOnClickListener { binding.btnSubtitles.performClick() }
        binding.btnSelSeason.setOnClickListener { showSeasonSelector() }
        binding.btnWishlist.setOnClickListener {
            val m = currentMovie
            if (m != null) {
                app.userRepository.toggleFavoriteMovie(m.id)
                Toast.makeText(this, "My List updated", Toast.LENGTH_SHORT).show()
                binding.root.postDelayed({ refreshWishlistIcon() }, 400L)
            } else {
                Toast.makeText(this, "Wishlist is available for movies", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnShare.setOnClickListener {
            val title = currentMovie?.title ?: directTitle.ifBlank { "M BOX" }
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Watch \"$title\" on M BOX — Live TV, Movies & Anime.\n${Constants.OFFICIAL_SITE_URL}"
                )
            }
            startActivity(Intent.createChooser(share, "Share"))
        }
        binding.btnDownload.setOnClickListener { startDownload() }
        binding.btnInfo.setOnClickListener {
            val m = currentMovie
            val message = when {
                m != null -> m.description.ifBlank { "No description available." }
                activeAnimeId.isNotBlank() ->
                    app.contentRepository.animeList.value.find { it.id == activeAnimeId }
                        ?.description?.ifBlank { "No description available." }
                        ?: "No description available."
                else -> "No description available."
            }
            MaterialAlertDialogBuilder(this)
                .setTitle(binding.tvNowPlayingMovieTitle.text)
                .setMessage(message)
                .setPositiveButton("Close", null)
                .show()
        }
        // More Like This poster row
        val moreAdapter = MoviePosterAdapter(
            onClick = { movie -> playMovie(movie, forceRestart = false) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvMoreLikeThis.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvMoreLikeThis.adapter = moreAdapter
        val favs = app.userRepository.userProfile.value
            ?.favoriteMovies?.filterValues { it }?.keys.orEmpty()
        val more = if (activeAnimeId.isNotBlank()) {
            app.contentRepository.animeList.value
                .filter { it.id != activeAnimeId }
                .map { a ->
                    Movie(
                        id = a.id, title = a.title, genre = a.genre,
                        releaseYear = a.releaseYear, posterUrl = a.posterUrl,
                        bannerUrl = a.bannerUrl, createdAt = a.createdAt
                    )
                }
        } else {
            movieList
        }
        moreAdapter.submitList(more.take(15), favs)
        binding.rvMoreLikeThis.visibility = if (more.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
                Toast.makeText(this, "Picture-in-Picture is not available", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startDownload() {
        val m = currentMovie
        val url = activeStreamUrl.ifBlank { m?.videoUrl.orEmpty() }.ifBlank { directUrl }
        val title = m?.title ?: directTitle.ifBlank { "M BOX Video" }
        val poster = m?.posterUrl?.ifBlank { m.bannerUrl }.orEmpty()
        val id = m?.id ?: "direct_${title.hashCode()}"
        if (!DownloadsManager.isDownloadableUrl(url)) {
            Toast.makeText(
                this,
                "This stream cannot be downloaded offline. Only direct video files support download.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val path = DownloadsManager.startDownload(this, app.cryptoPrefs, id, title, poster, url)
        Toast.makeText(
            this,
            if (path != null) "Download started — see Vault → Downloads" else "Could not start download",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun showSeasonSelector() {
        val series = app.contentRepository.animeList.value.find { it.id == activeAnimeId }
        if (series == null) {
            Toast.makeText(this, "Season selection is available for anime/series", Toast.LENGTH_SHORT).show()
            return
        }
        val seasons = series.orderedEpisodes().map { it.seasonNumber }.distinct().sorted()
        if (seasons.isEmpty()) return
        val labels = seasons.map { "Season %02d".format(it) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Select Season")
            .setSingleChoiceItems(labels, seasons.indexOf(activeSeason).coerceAtLeast(0)) { dialog, which ->
                activeSeason = seasons[which]
                binding.tvSelSeason.text = "Season %02d".format(activeSeason)
                renderEpisodeButtons()
                dialog.dismiss()
            }
            .show()
    }

    private fun renderEpisodeButtons() {
        val series = app.contentRepository.animeList.value.find { it.id == activeAnimeId } ?: return
        val eps = series.orderedEpisodes().filter { it.seasonNumber == activeSeason }
        binding.rvEpisodes.visibility = if (eps.isEmpty()) View.GONE else View.VISIBLE
        val adapter = EpisodeButtonAdapter { ref ->
            val ep = series.orderedEpisodes().find { it.id == ref.id } ?: return@EpisodeButtonAdapter
            playAnimeEpisode(series, ep)
        }
        binding.rvEpisodes.layoutManager =
            androidx.recyclerview.widget.GridLayoutManager(this, 5)
        binding.rvEpisodes.adapter = adapter
        adapter.submitList(
            eps.map { EpisodeButtonAdapter.AnimeEpisodeRef(it.id, it.episodeNumber) },
            activeEpisodeId
        )
    }

    private fun playAnimeEpisode(
        series: com.mbox.app.models.AnimeSeries,
        ep: com.mbox.app.models.AnimeEpisode
    ) {
        activeEpisodeId = ep.id
        activeSeason = ep.seasonNumber
        directTitle = "${series.title} • S${ep.seasonNumber} E${ep.episodeNumber}"
        directUrl = ep.videoUrl
        directSubUrl = ep.subtitleUrl
        activeAudioTracks = ep.audioTracks
        currentAudioLang = ep.audioTracks.keys.firstOrNull().orEmpty()
        binding.tvMovieTitle.text = directTitle
        binding.tvNowPlayingMovieTitle.text = series.title
        binding.tvNowPlayingMovieMeta.text =
            "${series.releaseYear}  |  ${series.genre}  |  Season ${ep.seasonNumber}  |  Episode ${ep.episodeNumber}"
        binding.tvSelSeason.text = "Season %02d".format(ep.seasonNumber)
        binding.tvSelAudio.text = currentAudioLang.ifBlank { "Audio" }
        loadStream(ep.videoUrl, "", "", ep.subtitleUrl, 0L)
        renderEpisodeButtons()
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
            binding.belowMoviesPanel.visibility = View.GONE
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            binding.btnFullscreen.setImageResource(R.drawable.ic_fullscreen_exit)
        } else {
            val portraitHeightPx = (240 * resources.displayMetrics.density).toInt()
            params.height = portraitHeightPx
            binding.playerRootContainer.layoutParams = params
            binding.belowMoviesPanel.visibility = View.VISIBLE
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

    override fun onPause() {
        saveCurrentWatchProgress()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        playerManager.player?.pause()
    }

    override fun onDestroy() {
        hideControlsJob?.cancel()
        progressLoopJob?.cancel()
        saveCurrentWatchProgress()
        playerManager.release()
        super.onDestroy()
    }
}
