package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.databinding.ActivityMovieDetailBinding
import com.mbox.app.utils.DownloadsManager
import com.mbox.app.models.Movie
import com.mbox.app.utils.Constants
import com.mbox.app.utils.ImageUtils
import com.mbox.app.utils.TimeUtils
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MovieDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMovieDetailBinding
    private lateinit var app: MBoxApplication
    private var movieId: String = ""
    private var movieIds: ArrayList<String> = arrayListOf()
    private var currentMovie: Movie? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMovieDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        movieId = intent.getStringExtra(Constants.EXTRA_MOVIE_ID).orEmpty()
        movieIds = intent.getStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS) ?: arrayListOf()

        binding.btnBack.setOnClickListener { finish() }

        binding.btnFavMovie.setOnClickListener {
            if (movieId.isNotBlank()) app.userRepository.toggleFavoriteMovie(movieId)
        }

        binding.btnPlayMovie.setOnClickListener {
            openPlayer(forceRestart = false)
        }
        binding.btnRestartMovie.setOnClickListener {
            openPlayer(forceRestart = true)
        }

        binding.btnWishlist.setOnClickListener {
            if (movieId.isNotBlank()) {
                app.userRepository.toggleFavoriteMovie(movieId)
                Toast.makeText(this, "My List updated", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnShare.setOnClickListener {
            val title = currentMovie?.title ?: "M BOX"
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, "Watch \"$title\" on M BOX.\n${Constants.OFFICIAL_SITE_URL}")
            }
            startActivity(Intent.createChooser(share, "Share"))
        }
        binding.btnDownload.setOnClickListener {
            val m = currentMovie ?: return@setOnClickListener
            if (!DownloadsManager.isDownloadableUrl(m.videoUrl)) {
                Toast.makeText(
                    this,
                    "This stream cannot be downloaded offline. Only direct video files support download.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val path = DownloadsManager.startDownload(
                this, app.cryptoPrefs, m.id, m.title,
                m.posterUrl.ifBlank { m.bannerUrl }, m.videoUrl
            )
            Toast.makeText(
                this,
                if (path != null) "Download started — see Vault → Downloads" else "Could not start download",
                Toast.LENGTH_LONG
            ).show()
        }
        binding.btnRemind.setOnClickListener {
            val m = currentMovie ?: return@setOnClickListener
            val set = DownloadsManager.toggleReminder(
                app.cryptoPrefs,
                DownloadsManager.ReminderItem(
                    m.id, m.title, m.posterUrl.ifBlank { m.bannerUrl }, "Movie",
                    System.currentTimeMillis()
                )
            )
            Toast.makeText(
                this,
                if (set) "Release reminder set" else "Release reminder removed",
                Toast.LENGTH_SHORT
            ).show()
        }
        val moreAdapter = MoviePosterAdapter(
            onClick = { m ->
                movieId = m.id
                startActivity(
                    Intent(this, MovieDetailActivity::class.java)
                        .putExtra(Constants.EXTRA_MOVIE_ID, m.id)
                        .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, movieIds)
                )
                finish()
            },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvMoreLikeThis.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvMoreLikeThis.adapter = moreAdapter
        binding.btnPrevMovie.setOnClickListener { stepMovie(-1) }
        binding.btnNextMovie.setOnClickListener { stepMovie(1) }

        lifecycleScope.launch {
            combine(app.contentRepository.movies, app.userRepository.userProfile) { movies, profile ->
                val list = if (movieIds.isNotEmpty()) movieIds else movies.map { it.id }
                movieIds = ArrayList(list)
                val movie = movies.find { it.id == movieId }
                val isFav = profile?.favoriteMovies?.get(movieId) == true
                val progress = profile?.watchProgress?.get(movieId)
                Triple(movie, isFav, progress)
            }.collect { (movie, isFav, progress) ->
                if (movie == null) return@collect
                bindMovie(movie, isFav, progress?.positionMs ?: 0L)
            }
        }
    }

    private fun bindMovie(movie: Movie, isFav: Boolean, remotePosMs: Long) {
        currentMovie = movie
        ImageUtils.loadRemoteImage(
            binding.ivBackdrop,
            movie.bannerUrl.ifBlank { movie.posterUrl },
            R.drawable.bg_card_glass
        )
        binding.tvMovieTitle.text = movie.title
        val metaParts = listOfNotNull(
            movie.rating.takeIf { it.isNotBlank() }?.let { "★ $it" },
            movie.language.ifBlank { movie.audioLanguage }.takeIf { it.isNotBlank() },
            movie.genre.takeIf { it.isNotBlank() },
            movie.releaseYear.takeIf { it > 0 }?.toString(),
            movie.duration.takeIf { it.isNotBlank() }
                ?: movie.durationMinutes.takeIf { it > 0 }?.let { "${it} min" }
        )
        binding.tvMovieMeta.text = metaParts.joinToString(" • ")
        binding.tvMovieDescription.text = movie.description.ifBlank { "No description available." }

        binding.btnFavMovie.setImageResource(
            if (isFav) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border
        )

        val qualities = movie.qualityUrls.filterValues { it.isNotBlank() }.keys
        binding.tvQualityBadges.text = if (qualities.isNotEmpty()) {
            "Available qualities: ${qualities.joinToString(", ")}"
        } else {
            "Adaptive / Original Stream"
        }

        val (localPos, _) = app.cryptoPrefs.getWatchPosition(movie.id)
        val resumeMs = maxOf(remotePosMs, localPos)
        if (resumeMs > 10_000L) {
            binding.btnPlayMovie.text = "▶  Resume (${TimeUtils.formatDurationMs(resumeMs)})"
            binding.btnRestartMovie.visibility = View.VISIBLE
        } else {
            binding.btnPlayMovie.text = "▶  Watch Now"
            binding.btnRestartMovie.visibility = View.GONE
        }

        val moreAdapter = binding.rvMoreLikeThis.adapter as? MoviePosterAdapter
        val favs = app.userRepository.userProfile.value
            ?.favoriteMovies?.filterValues { it }?.keys.orEmpty()
        moreAdapter?.submitList(
            app.contentRepository.movies.value.filter { it.id != movie.id }.take(15), favs
        )
        val idx = movieIds.indexOf(movie.id)
        binding.btnPrevMovie.isEnabled = idx > 0
        binding.btnNextMovie.isEnabled = idx >= 0 && idx < movieIds.lastIndex
    }

    private fun stepMovie(delta: Int) {
        val idx = movieIds.indexOf(movieId)
        val nextIdx = idx + delta
        if (nextIdx in movieIds.indices) {
            movieId = movieIds[nextIdx]
            startActivity(
                Intent(this, MovieDetailActivity::class.java)
                    .putExtra(Constants.EXTRA_MOVIE_ID, movieId)
                    .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, movieIds)
            )
            finish()
        }
    }

    private fun openPlayer(forceRestart: Boolean) {
        startActivity(
            Intent(this, MoviePlayerActivity::class.java)
                .putExtra(Constants.EXTRA_MOVIE_ID, movieId)
                .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, movieIds)
                .putExtra(Constants.EXTRA_FORCE_RESTART, forceRestart)
        )
    }
}
