package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.databinding.ActivityMovieDetailBinding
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
        ImageUtils.loadRemoteImage(
            binding.ivBackdrop,
            movie.bannerUrl.ifBlank { movie.posterUrl },
            R.drawable.bg_card_glass
        )
        binding.tvMovieTitle.text = movie.title
        val metaParts = listOfNotNull(
            movie.genre.takeIf { it.isNotBlank() },
            movie.releaseYear.takeIf { it > 0 }?.toString(),
            movie.duration.takeIf { it.isNotBlank() }
                ?: movie.durationMinutes.takeIf { it > 0 }?.let { "${it} min" }
        )
        binding.tvMovieMeta.text = metaParts.joinToString(" • ")
        binding.tvMovieDescription.text = movie.description.ifBlank { "No description available." }

        binding.btnFavMovie.setImageResource(
            if (isFav) R.drawable.ic_favorite else R.drawable.ic_favorite_border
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
            binding.btnPlayMovie.text = "Resume (${TimeUtils.formatDurationMs(resumeMs)})"
            binding.btnRestartMovie.visibility = View.VISIBLE
        } else {
            binding.btnPlayMovie.text = "Watch Now"
            binding.btnRestartMovie.visibility = View.GONE
        }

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
