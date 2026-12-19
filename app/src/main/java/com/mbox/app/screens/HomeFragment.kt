package com.mbox.app.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.activities.AnimeDetailActivity
import com.mbox.app.activities.LivePlayerActivity
import com.mbox.app.activities.MainActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.activities.MoviePlayerActivity
import com.mbox.app.adapters.BannerSliderAdapter
import com.mbox.app.adapters.CategoryChipAdapter
import com.mbox.app.adapters.ChannelAdapter
import com.mbox.app.adapters.ContinueWatchingAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.databinding.FragmentHomeBinding
import com.mbox.app.models.Category
import com.mbox.app.models.Channel
import com.mbox.app.models.Movie
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val bannerAdapter = BannerSliderAdapter { banner ->
            when (banner.actionType) {
                "movie" -> startActivity(
                    Intent(requireContext(), MovieDetailActivity::class.java)
                        .putExtra(Constants.EXTRA_MOVIE_ID, banner.actionTarget)
                )
                "channel" -> openLiveChannel(banner.actionTarget)
                "notice" -> (activity as? MainActivity)?.navigateToSection(MainActivity.Section.NOTICES)
                "url" -> if (InputValidator.isSafeWebUrl(banner.actionTarget)) {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(banner.actionTarget)))
                }
            }
        }
        binding.vpBanners.adapter = bannerAdapter

        val continueAdapter = ContinueWatchingAdapter { progress ->
            startActivity(
                Intent(requireContext(), MoviePlayerActivity::class.java)
                    .putExtra(Constants.EXTRA_MOVIE_ID, progress.movieId)
            )
        }
        binding.rvContinueWatching.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvContinueWatching.adapter = continueAdapter

        val liveCatAdapter = CategoryChipAdapter { cat ->
            (activity as? MainActivity)?.openLiveTvWithCategory(cat.id)
        }
        binding.rvLiveCategories.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvLiveCategories.adapter = liveCatAdapter

        val featuredChannelAdapter = ChannelAdapter(
            onClick = { openLiveChannel(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteChannel(it.id) }
        )
        binding.rvFeaturedChannels.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvFeaturedChannels.adapter = featuredChannelAdapter

        val recentMovieWatchedAdapter = MoviePosterAdapter(
            onClick = { openMovieDetail(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvRecentlyWatched.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecentlyWatched.adapter = recentMovieWatchedAdapter

        val recentMoviesAdapter = MoviePosterAdapter(
            onClick = { openMovieDetail(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvRecentMovies.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecentMovies.adapter = recentMoviesAdapter

        val popularMoviesAdapter = MoviePosterAdapter(
            onClick = { openMovieDetail(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvPopularMovies.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvPopularMovies.adapter = popularMoviesAdapter

        val animeAdapter = MoviePosterAdapter(
            onClick = {
                startActivity(
                    Intent(requireContext(), AnimeDetailActivity::class.java)
                        .putExtra(Constants.EXTRA_ANIME_ID, it.id)
                )
            },
            onFavToggle = {}
        )
        binding.rvAnimeSeries.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvAnimeSeries.adapter = animeAdapter

        val recommendedAdapter = MoviePosterAdapter(
            onClick = { openMovieDetail(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvRecommended.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecommended.adapter = recommendedAdapter

        binding.cardQuickSearch.setOnClickListener {
            (activity as? MainActivity)?.navigateToSection(MainActivity.Section.SEARCH)
        }

        binding.swipeHome.setOnRefreshListener {
            viewLifecycleOwner.lifecycleScope.launch {
                app.contentRepository.fetchStartupConfigs()
                binding.swipeHome.isRefreshing = false
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.banners.collect { list ->
                binding.vpBanners.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
                bannerAdapter.submitList(list)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.categories.collect { cats ->
                val liveCats = listOf(Category(id = "all", name = "All Live", type = "live")) +
                    cats.filter { it.type == "live" || it.type == "all" }
                liveCatAdapter.submitList(liveCats, "all")
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.channels,
                app.contentRepository.movies,
                app.userRepository.userProfile,
                app.contentRepository.recentMovieIds
            ) { channels, movies, profile, recentMovieIds ->
                HomeSnapshot(
                    channels = channels,
                    movies = movies,
                    favChannels = profile?.favoriteChannels?.filterValues { it }?.keys.orEmpty(),
                    favMovies = profile?.favoriteMovies?.filterValues { it }?.keys.orEmpty(),
                    watchProgress = profile?.watchProgress?.values
                        ?.filter { it.positionMs > 5000L }
                        ?.sortedByDescending { it.updatedAt }
                        .orEmpty(),
                    recentMovieIds = recentMovieIds
                )
            }.collect { snap ->
                val featuredChannels = snap.channels.filter { it.featured }.ifEmpty { snap.channels.take(12) }
                featuredChannelAdapter.submitList(featuredChannels, snap.favChannels)

                val cwList = snap.watchProgress
                binding.tvHeaderContinue.visibility = if (cwList.isEmpty()) View.GONE else View.VISIBLE
                binding.rvContinueWatching.visibility = if (cwList.isEmpty()) View.GONE else View.VISIBLE
                continueAdapter.submitList(cwList)

                val movieMap = snap.movies.associateBy { it.id }
                val recentWatched = snap.recentMovieIds.mapNotNull { movieMap[it] }
                binding.tvHeaderRecentlyWatched.visibility = if (recentWatched.isEmpty()) View.GONE else View.VISIBLE
                binding.rvRecentlyWatched.visibility = if (recentWatched.isEmpty()) View.GONE else View.VISIBLE
                recentMovieWatchedAdapter.submitList(recentWatched, snap.favMovies)

                val recentlyAdded = snap.movies.sortedByDescending { it.createdAt }.take(15)
                recentMoviesAdapter.submitList(recentlyAdded, snap.favMovies)

                val popular = snap.movies.filter { it.popular || it.featured }.ifEmpty { snap.movies.take(12) }
                popularMoviesAdapter.submitList(popular, snap.favMovies)

                val recommended = snap.movies.filter { it.featured }.ifEmpty { snap.movies.reversed().take(12) }
                recommendedAdapter.submitList(recommended, snap.favMovies)

                binding.tvHomeEmpty.visibility =
                    if (snap.channels.isEmpty() && snap.movies.isEmpty() && app.contentRepository.animeList.value.isEmpty()) View.VISIBLE else View.GONE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.animeList.collect { anime ->
                val vis = if (anime.isEmpty()) View.GONE else View.VISIBLE
                binding.tvHeaderAnime.visibility = vis
                binding.rvAnimeSeries.visibility = vis
                animeAdapter.submitList(
                    anime.map { a ->
                        Movie(
                            id = a.id,
                            title = a.title,
                            genre = a.genre,
                            releaseYear = a.releaseYear,
                            posterUrl = a.posterUrl,
                            bannerUrl = a.bannerUrl,
                            createdAt = a.createdAt
                        )
                    },
                    emptySet()
                )
            }
        }
    }

    private fun openLiveChannel(channelId: String) {
        val ids = ArrayList(app.contentRepository.channels.value.map { it.id })
        startActivity(
            Intent(requireContext(), LivePlayerActivity::class.java)
                .putExtra(Constants.EXTRA_CHANNEL_ID, channelId)
                .putStringArrayListExtra(Constants.EXTRA_CHANNEL_LIST_IDS, ids)
        )
    }

    private fun openMovieDetail(movieId: String) {
        val ids = ArrayList(app.contentRepository.movies.value.map { it.id })
        startActivity(
            Intent(requireContext(), MovieDetailActivity::class.java)
                .putExtra(Constants.EXTRA_MOVIE_ID, movieId)
                .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, ids)
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class HomeSnapshot(
        val channels: List<Channel>,
        val movies: List<Movie>,
        val favChannels: Set<String>,
        val favMovies: Set<String>,
        val watchProgress: List<com.mbox.app.models.WatchProgress>,
        val recentMovieIds: List<String>
    )
}
