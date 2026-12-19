package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.adapters.CategoryChipAdapter
import com.mbox.app.adapters.EpisodeButtonAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.models.Movie
import com.mbox.app.utils.DownloadsManager
import com.mbox.app.adapters.PlaylistItemAdapter
import com.mbox.app.databinding.ActivityAnimeDetailBinding
import com.mbox.app.models.AnimeEpisode
import com.mbox.app.models.AnimeSeries
import com.mbox.app.models.Category
import com.mbox.app.models.PlaylistItem
import com.mbox.app.utils.Constants
import com.mbox.app.utils.ImageUtils
import kotlinx.coroutines.launch

class AnimeDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAnimeDetailBinding
    private lateinit var app: MBoxApplication
    private var selectedSeason: Int = 1
    private var currentSeries: AnimeSeries? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAnimeDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        val animeId = intent.getStringExtra(Constants.EXTRA_ANIME_ID).orEmpty()
        binding.btnBack.setOnClickListener { finish() }

        val seasonAdapter = CategoryChipAdapter { cat ->
            selectedSeason = cat.id.toIntOrNull() ?: 1
            currentSeries?.let { renderEpisodes(it) }
        }
        binding.rvSeasons.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvSeasons.adapter = seasonAdapter

        binding.btnShare.setOnClickListener {
            val title = currentSeries?.title ?: "M BOX Anime"
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, "Watch \"$title\" on M BOX.\n${Constants.OFFICIAL_SITE_URL}")
            }
            startActivity(Intent.createChooser(share, "Share"))
        }
        binding.btnRemind.setOnClickListener {
            val series = currentSeries ?: return@setOnClickListener
            val set = DownloadsManager.toggleReminder(
                app.cryptoPrefs,
                DownloadsManager.ReminderItem(
                    series.id, series.title,
                    series.posterUrl.ifBlank { series.bannerUrl }, "Anime",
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
                startActivity(
                    Intent(this, AnimeDetailActivity::class.java)
                        .putExtra(Constants.EXTRA_ANIME_ID, m.id)
                )
                finish()
            },
            onFavToggle = {}
        )
        binding.rvMoreLikeThis.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvMoreLikeThis.adapter = moreAdapter

        val epAdapter = PlaylistItemAdapter { item ->
            val series = currentSeries ?: return@PlaylistItemAdapter
            val ep = series.orderedEpisodes().find { it.id == item.id } ?: return@PlaylistItemAdapter
            openEpisodePlayer(series, ep)
        }
        binding.rvEpisodes.layoutManager = LinearLayoutManager(this)
        binding.rvEpisodes.adapter = epAdapter

        lifecycleScope.launch {
            app.contentRepository.animeList.collect { list ->
                val series = list.find { it.id == animeId } ?: return@collect
                currentSeries = series
                binding.tvAnimeTitle.text = series.title
                val eps = series.orderedEpisodes()
                val seasons = eps.map { it.seasonNumber }.distinct().sorted().ifEmpty { listOf(1) }
                if (selectedSeason !in seasons) selectedSeason = seasons.first()

                binding.tvAnimeMeta.text = "${series.genre} • ${series.releaseYear} • ${seasons.size} Seasons • ${eps.size} Episodes"
                binding.tvAnimeDesc.text = series.description.ifBlank { "Watch all seasons and episodes on M BOX." }
                ImageUtils.loadRemoteImage(binding.ivAnimeBanner, series.bannerUrl.ifBlank { series.posterUrl })

                seasonAdapter.submitList(
                    seasons.map { s -> Category(id = s.toString(), name = "Season $s", type = "anime") },
                    selectedSeason.toString()
                )
                renderEpisodes(series)
                val more = app.contentRepository.animeList.value
                    .filter { it.id != series.id }
                    .map { a ->
                        Movie(
                            id = a.id, title = a.title, genre = a.genre,
                            releaseYear = a.releaseYear, posterUrl = a.posterUrl,
                            bannerUrl = a.bannerUrl, createdAt = a.createdAt
                        )
                    }
                (binding.rvMoreLikeThis.adapter as? MoviePosterAdapter)
                    ?.submitList(more.take(15), emptySet())
            }
        }
    }

    private fun renderEpisodes(series: AnimeSeries) {
        val adapter = binding.rvEpisodes.adapter as? PlaylistItemAdapter ?: return
        val seasonEps = series.orderedEpisodes().filter { it.seasonNumber == selectedSeason }
        val buttonAdapter = EpisodeButtonAdapter { ref ->
            val ep = series.orderedEpisodes().find { it.id == ref.id }
                ?: return@EpisodeButtonAdapter
            openEpisodePlayer(series, ep)
        }
        binding.rvEpisodeButtons.layoutManager =
            androidx.recyclerview.widget.GridLayoutManager(this, 5)
        binding.rvEpisodeButtons.adapter = buttonAdapter
        buttonAdapter.submitList(
            seasonEps.map { EpisodeButtonAdapter.AnimeEpisodeRef(it.id, it.episodeNumber) }
        )
        adapter.submitList(
            seasonEps.mapIndexed { idx, ep ->
                val dualTag = if (ep.audioTracks.size > 1) " • Dual Audio (${ep.audioTracks.keys.joinToString("/")})" else ""
                PlaylistItem(
                    id = ep.id,
                    title = "Ep ${ep.episodeNumber}: ${ep.title.ifBlank { "Episode ${ep.episodeNumber}" }}",
                    streamUrl = ep.videoUrl,
                    logoUrl = series.posterUrl,
                    group = "Season ${ep.seasonNumber}$dualTag",
                    type = "movie",
                    order = idx
                )
            }
        )
    }

    private fun openEpisodePlayer(series: AnimeSeries, ep: AnimeEpisode) {
        val intent = Intent(this, MoviePlayerActivity::class.java)
            .putExtra(Constants.EXTRA_ANIME_ID, series.id)
            .putExtra(Constants.EXTRA_ANIME_EP_ID, ep.id)
            .putExtra(Constants.EXTRA_STREAM_TITLE, "${series.title} • S${ep.seasonNumber} E${ep.episodeNumber}")
            .putExtra(Constants.EXTRA_STREAM_URL, ep.videoUrl)
            .putExtra(Constants.EXTRA_SUBTITLE_URL, ep.subtitleUrl)

        if (ep.audioTracks.isNotEmpty()) {
            intent.putStringArrayListExtra(Constants.EXTRA_AUDIO_TRACK_NAMES, ArrayList(ep.audioTracks.keys))
            intent.putStringArrayListExtra(Constants.EXTRA_AUDIO_TRACK_URLS, ArrayList(ep.audioTracks.values))
        }
        startActivity(intent)
    }
}
