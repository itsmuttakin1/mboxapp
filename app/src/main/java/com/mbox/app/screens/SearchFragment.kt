package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.activities.AnimeDetailActivity
import com.mbox.app.activities.LivePlayerActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.activities.PlaylistDetailActivity
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.adapters.RankedAdapter
import com.mbox.app.adapters.RankedItem
import com.mbox.app.adapters.TrendingChipAdapter
import com.mbox.app.databinding.FragmentSearchBinding
import com.mbox.app.models.Movie
import com.mbox.app.utils.Constants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.json.JSONArray

/** Explore tab: search + Recommended + Trending Searches + ranked tabs. */
@OptIn(FlowPreview::class)
class SearchFragment : Fragment() {

    private var _binding: FragmentSearchBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication
    private val queryFlow = MutableStateFlow("")
    private val tabFlow = MutableStateFlow("movie")
    private var movieRequestCard: MovieRequestCard? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val recommendedAdapter = MoviePosterAdapter(
            onClick = { openMovie(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvRecommended.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecommended.itemAnimator = null
        binding.rvRecommended.adapter = recommendedAdapter

        val trendingAdapter = TrendingChipAdapter { title ->
            binding.etGlobalSearch.setText(title)
            binding.etGlobalSearch.setSelection(title.length)
        }
        binding.rvTrendingSearches.layoutManager = GridLayoutManager(requireContext(), 2)
        binding.rvTrendingSearches.itemAnimator = null
        binding.rvTrendingSearches.adapter = trendingAdapter

        val rankedAdapter = RankedAdapter { item -> openRanked(item) }
        binding.rvRanked.layoutManager = LinearLayoutManager(requireContext())
        binding.rvRanked.itemAnimator = null
        binding.rvRanked.adapter = rankedAdapter

        val resultsAdapter = RankedAdapter { item -> openRanked(item) }
        binding.rvSearchResults.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSearchResults.itemAnimator = null
        binding.rvSearchResults.adapter = resultsAdapter

        val tabs = listOf(
            "movie" to binding.tabMovie,
            "series" to binding.tabSeries,
            "anime" to binding.tabAnime,
            "drama" to binding.tabDrama,
            "live" to binding.tabLive
        )
        tabs.forEach { (key, tv) ->
            tv.setOnClickListener {
                tabFlow.value = key
                renderTabs(tabs, key)
            }
        }
        renderTabs(tabs, "movie")

        binding.btnExploreFilter.setOnClickListener {
            val options = arrayOf("Movie", "Series", "Anime", "Drama", "Live TV")
            val keys = arrayOf("movie", "series", "anime", "drama", "live")
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Explore")
                .setItems(options) { _, which ->
                    tabFlow.value = keys[which]
                    renderTabs(tabs, keys[which])
                }
                .show()
        }

        // Same Request Movie / Anime card as the Movies tab.
        movieRequestCard = MovieRequestCard(this, app, binding.cardMovieRequest)
            .also { it.setup() }

        binding.etGlobalSearch.doAfterTextChanged {
            queryFlow.value = it?.toString().orEmpty().trim()
        }

        val baseDataFlow = combine(
            app.contentRepository.movies,
            app.contentRepository.animeList,
            app.contentRepository.channels,
            app.contentRepository.playlists,
            app.userRepository.userProfile,
            tabFlow
        ) { arr ->
            @Suppress("UNCHECKED_CAST")
            ExploreData(
                movies = arr[0] as List<Movie>,
                anime = arr[1] as List<com.mbox.app.models.AnimeSeries>,
                channels = arr[2] as List<com.mbox.app.models.Channel>,
                playlists = arr[3] as List<com.mbox.app.models.Playlist>,
                favMovies = (arr[4] as? com.mbox.app.models.UserProfile)
                    ?.favoriteMovies?.filterValues { it }?.keys.orEmpty(),
                tab = arr[5] as String,
                query = ""
            )
        }

        // Default Explore content (only updates when data or tab changes, NOT on every keystroke)
        viewLifecycleOwner.lifecycleScope.launch {
            baseDataFlow.collect { data ->
                val recommended = data.movies.filter { it.featured || it.popular }
                    .ifEmpty { data.movies.take(10) }
                recommendedAdapter.submitList(recommended, data.favMovies)

                val trendingTitles = (
                    data.movies.filter { it.popular || it.featured }.map { it.title } +
                        data.anime.map { it.title } +
                        data.movies.map { it.title }
                    ).distinct().take(6)
                trendingAdapter.submitList(trendingTitles)

                rankedAdapter.submitList(rankedForTab(data))
            }
        }

        // Instant background-threaded search filtering
        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                baseDataFlow,
                queryFlow.debounce(100L).distinctUntilChanged()
            ) { data, q ->
                val trimmed = q.trim()
                if (trimmed.isBlank()) trimmed to emptyList()
                else trimmed to searchAll(data.copy(query = trimmed))
            }
                .flowOn(Dispatchers.Default)
                .collect { (q, results) ->
                    val searching = q.isNotBlank()
                    binding.sectionExploreDefault.visibility = if (searching) View.GONE else View.VISIBLE
                    binding.rvSearchResults.visibility = if (searching) View.VISIBLE else View.GONE
                    if (searching) {
                        resultsAdapter.submitList(results)
                        binding.tvSearchEmpty.visibility =
                            if (results.isEmpty()) View.VISIBLE else View.GONE
                        binding.tvSearchEmpty.text = "No results found for \"$q\""
                    } else {
                        binding.tvSearchEmpty.visibility = View.GONE
                    }
                }
        }
    }

    private data class ExploreData(
        val movies: List<Movie>,
        val anime: List<com.mbox.app.models.AnimeSeries>,
        val channels: List<com.mbox.app.models.Channel>,
        val playlists: List<com.mbox.app.models.Playlist>,
        val favMovies: Set<String>,
        val tab: String,
        val query: String
    )

    private fun movieMeta(m: Movie): String {
        val rating = if (m.rating.isNotBlank()) "★ ${m.rating} • " else ""
        return "$rating${m.releaseYear} • ${m.genre.ifBlank { "Movie" }}"
    }

    private fun languageOf(m: Movie): String =
        m.language.ifBlank { m.audioLanguage }.ifBlank { m.audioTracks.keys.firstOrNull().orEmpty() }

    private fun rankedForTab(data: ExploreData): List<RankedItem> = when (data.tab) {
        "anime", "series" -> data.anime.take(20).map { a ->
            RankedItem(
                id = a.id, title = a.title,
                meta = "${a.releaseYear} • ${a.genre} • ${a.orderedEpisodes().size} Episodes",
                posterUrl = a.posterUrl.ifBlank { a.bannerUrl }, badge = "Anime", type = "anime"
            )
        }
        "drama" -> data.movies
            .filter { it.genre.contains("drama", ignoreCase = true) }
            .ifEmpty { data.movies }
            .take(20).map { m ->
                RankedItem(m.id, m.title, movieMeta(m), m.posterUrl.ifBlank { m.bannerUrl }, languageOf(m), "movie")
            }
        "live" -> data.channels.take(30).map { c ->
            RankedItem(c.id, c.name, "${c.categoryName} • Live TV", c.logoUrl, "LIVE", "channel")
        }
        else -> data.movies
            .sortedWith(compareByDescending<Movie> { it.popular || it.featured }.thenByDescending { it.createdAt })
            .take(20).map { m ->
                RankedItem(m.id, m.title, movieMeta(m), m.posterUrl.ifBlank { m.bannerUrl }, languageOf(m), "movie")
            }
    }

    private fun searchAll(data: ExploreData): List<RankedItem> {
        val q = data.query
        val out = mutableListOf<RankedItem>()
        data.movies.filter {
            it.title.contains(q, true) || it.genre.contains(q, true) ||
                it.releaseYear.toString().contains(q)
        }.forEach { m ->
            out += RankedItem(m.id, m.title, movieMeta(m), m.posterUrl.ifBlank { m.bannerUrl }, languageOf(m), "movie")
        }
        data.anime.filter { it.title.contains(q, true) || it.genre.contains(q, true) }
            .forEach { a ->
                out += RankedItem(
                    a.id, a.title, "${a.releaseYear} • ${a.genre}",
                    a.posterUrl.ifBlank { a.bannerUrl }, "Anime", "anime"
                )
            }
        data.channels.filter { it.name.contains(q, true) || it.categoryName.contains(q, true) }
            .forEach { c ->
                out += RankedItem(c.id, c.name, "${c.categoryName} • Live TV", c.logoUrl, "LIVE", "channel")
            }
        data.playlists.filter { it.name.contains(q, true) }.forEach { pl ->
            out += RankedItem(
                pl.id, pl.name, "Playlist • ${pl.items.size} items", pl.imageUrl, "Playlist", "playlist"
            )
        }
        return out
    }

    private fun renderTabs(tabs: List<Pair<String, TextView>>, selected: String) {
        tabs.forEach { (key, tv) ->
            val active = key == selected
            tv.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (active) R.color.mbox_white else R.color.mbox_text_muted
                )
            )
            tv.typeface = if (active) {
                android.graphics.Typeface.DEFAULT_BOLD
            } else {
                android.graphics.Typeface.DEFAULT
            }
        }
    }

    private fun openRanked(item: RankedItem) {
        saveSearchHistory(item.title)
        when (item.type) {
            "movie" -> openMovie(item.id)
            "anime" -> startActivity(
                Intent(requireContext(), AnimeDetailActivity::class.java)
                    .putExtra(Constants.EXTRA_ANIME_ID, item.id)
            )
            "channel" -> {
                val ids = ArrayList(app.contentRepository.channels.value.map { it.id })
                startActivity(
                    Intent(requireContext(), LivePlayerActivity::class.java)
                        .putExtra(Constants.EXTRA_CHANNEL_ID, item.id)
                        .putStringArrayListExtra(Constants.EXTRA_CHANNEL_LIST_IDS, ids)
                )
            }
            "playlist" -> startActivity(
                Intent(requireContext(), PlaylistDetailActivity::class.java)
                    .putExtra(Constants.EXTRA_PLAYLIST_ID, item.id)
            )
        }
    }

    private fun openMovie(movieId: String) {
        val ids = ArrayList(app.contentRepository.movies.value.map { it.id })
        startActivity(
            Intent(requireContext(), MovieDetailActivity::class.java)
                .putExtra(Constants.EXTRA_MOVIE_ID, movieId)
                .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, ids)
        )
    }

    private fun saveSearchHistory(title: String) {
        try {
            val arr = JSONArray(app.cryptoPrefs.searchHistoryJson)
            val titles = mutableListOf(title)
            for (i in 0 until arr.length()) {
                val t = arr.optString(i)
                if (t.isNotBlank() && t != title) titles += t
            }
            app.cryptoPrefs.searchHistoryJson = JSONArray(titles.take(20)).toString()
        } catch (_: Exception) {
        }
    }

    override fun onDestroyView() {
        movieRequestCard?.stop()
        movieRequestCard = null
        super.onDestroyView()
        _binding = null
    }
}
