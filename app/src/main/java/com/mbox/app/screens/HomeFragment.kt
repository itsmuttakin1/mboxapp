package com.mbox.app.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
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
import com.mbox.app.adapters.FeaturedCardAdapter
import com.mbox.app.adapters.FeaturedCardItem
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.R
import com.mbox.app.databinding.FragmentHomeBinding
import com.mbox.app.models.Banner
import com.mbox.app.models.Category
import com.mbox.app.models.Movie
import com.mbox.app.repositories.ContentRepository
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication
    private var autoSlideJob: Job? = null
    private val trendingGenre = MutableStateFlow("all")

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
        app.contentRepository.refreshLiveTv()

        binding.tvNewReleasesTitle.text =
            "New Releases ${Calendar.getInstance().get(Calendar.YEAR)}"

        // Search bar -> Explore
        val openExplore = View.OnClickListener {
            (activity as? MainActivity)?.navigateToSection(MainActivity.Section.EXPLORE)
        }
        binding.searchBar.setOnClickListener(openExplore)
        binding.btnSearchGo.setOnClickListener(openExplore)

        // Top chips
        val topChips = listOf(
            Category(id = "trending", name = "Trending", type = "home"),
            Category(id = "movies", name = "Movies", type = "home"),
            Category(id = "live", name = "Live TV", type = "home"),
            Category(id = "series", name = "Series", type = "home"),
            Category(id = "anime", name = "Anime", type = "home"),
            Category(id = "drama", name = "Drama", type = "home")
        )
        val topChipAdapter = CategoryChipAdapter { cat ->
            when (cat.id) {
                "movies" -> (activity as? MainActivity)?.navigateToSection(MainActivity.Section.MOVIES)
                "live" -> (activity as? MainActivity)?.navigateToSection(MainActivity.Section.LIVE_TV)
                "series", "anime" -> (activity as? MainActivity)?.navigateToSection(MainActivity.Section.MOVIES)
                "drama" -> trendingGenre.value = "Drama"
                else -> trendingGenre.value = "all"
            }
        }
        binding.rvTopChips.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvTopChips.adapter = topChipAdapter
        topChipAdapter.submitList(topChips, "trending")

        // Featured hero pager
        val bannerAdapter = BannerSliderAdapter { banner -> onBannerClick(banner) }
        binding.vpBanners.adapter = bannerAdapter
        binding.vpBanners.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = renderDots(bannerAdapter.itemCount, position)
        })

        val featuredCardAdapter = FeaturedCardAdapter(
            onClick = { item -> openFeatured(item) },
            onBookmark = { item ->
                when (item.type) {
                    "movie" -> app.userRepository.toggleFavoriteMovie(item.id)
                    "channel" -> app.userRepository.toggleFavoriteChannel(item.id)
                }
            }
        )
        binding.rvFeaturedCards.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvFeaturedCards.adapter = featuredCardAdapter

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

        val channelAdapter = ChannelAdapter(
            onClick = { openLiveChannel(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteChannel(it.id) }
        )
        binding.rvFeaturedChannels.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvFeaturedChannels.adapter = channelAdapter

        fun posterAdapter() = MoviePosterAdapter(
            onClick = { openMovieDetail(it.id) },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        val newAdapter = posterAdapter()
        binding.rvRecentMovies.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecentMovies.adapter = newAdapter

        val trendingAdapter = posterAdapter()
        binding.rvPopularMovies.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvPopularMovies.adapter = trendingAdapter

        val trendingCatAdapter = CategoryChipAdapter { cat -> trendingGenre.value = cat.id }
        binding.rvTrendingCats.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvTrendingCats.adapter = trendingCatAdapter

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

        val recommendedAdapter = posterAdapter()
        binding.rvRecommended.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecommended.adapter = recommendedAdapter

        binding.btnAllLive.setOnClickListener {
            (activity as? MainActivity)?.navigateToSection(MainActivity.Section.LIVE_TV)
        }
        val openMovies = View.OnClickListener {
            (activity as? MainActivity)?.navigateToSection(MainActivity.Section.MOVIES)
        }
        binding.btnAllNew.setOnClickListener(openMovies)
        binding.btnAllTrending.setOnClickListener(openMovies)
        binding.tvLiveStatus.setOnClickListener { app.contentRepository.refreshLiveTv(force = true) }

        binding.swipeHome.setOnRefreshListener {
            viewLifecycleOwner.lifecycleScope.launch {
                app.contentRepository.fetchStartupConfigs()
                app.contentRepository.refreshLiveTv(force = true)
                binding.swipeHome.isRefreshing = false
            }
        }

        // Live TV state message (no key / maintenance / paused / error)
        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.liveTvState.collect { state ->
                val msg = when (state) {
                    is ContentRepository.LiveTvState.NoKey ->
                        "Live TV API key is not set yet. Admin: open the admin panel → App Settings → \"M BOX App API Key\" and save the key. Tap to retry."
                    is ContentRepository.LiveTvState.Maintenance ->
                        "🛠 ${state.message}\nTap to retry."
                    is ContentRepository.LiveTvState.PausedOrExpired ->
                        "Live TV is unavailable. Contact itsmuttakinofficial.pages.dev"
                    is ContentRepository.LiveTvState.Error -> "${state.message}\nTap to retry."
                    is ContentRepository.LiveTvState.Loading -> "Loading live channels…"
                    is ContentRepository.LiveTvState.Ready -> null
                }
                binding.tvLiveStatus.text = msg.orEmpty()
                binding.tvLiveStatus.visibility = if (msg == null) View.GONE else View.VISIBLE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.banners,
                app.contentRepository.movies,
                app.contentRepository.animeList,
                app.contentRepository.channels
            ) { banners, movies, anime, channels ->
                FeaturedData(banners, movies, anime, channels)
            }.collect { data ->
                val hero = buildHeroItems(data)
                bannerAdapter.submitList(hero)
                renderDots(hero.size, binding.vpBanners.currentItem.coerceAtMost((hero.size - 1).coerceAtLeast(0)))
                startAutoSlide(hero.size)

                val favMovies = app.userRepository.userProfile.value
                    ?.favoriteMovies?.filterValues { it }?.keys.orEmpty()
                val favChannels = app.userRepository.userProfile.value
                    ?.favoriteChannels?.filterValues { it }?.keys.orEmpty()
                featuredCardAdapter.submitList(
                    buildFeaturedCards(data),
                    favMovies + favChannels
                )
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.liveCategories,
                app.contentRepository.channels
            ) { apiCats, channels ->
                val names = linkedSetOf<String>()
                val cats = buildList {
                    apiCats.forEach { if (names.add(it.name.lowercase())) add(it) }
                    channels.map { it.categoryName.trim() }.filter { it.isNotBlank() }
                        .forEach { name ->
                            if (names.add(name.lowercase())) {
                                add(Category(id = name, name = name, type = "live"))
                            }
                        }
                }
                cats
            }.collect { cats ->
                liveCatAdapter.submitList(
                    listOf(Category(id = "all", name = "All Channels", type = "live")) + cats,
                    "all"
                )
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.channels,
                app.contentRepository.movies,
                app.userRepository.userProfile,
                trendingGenre
            ) { channels, movies, profile, genre ->
                HomeSnapshot(
                    channels = channels,
                    movies = movies,
                    favChannels = profile?.favoriteChannels?.filterValues { it }?.keys.orEmpty(),
                    favMovies = profile?.favoriteMovies?.filterValues { it }?.keys.orEmpty(),
                    watchProgress = profile?.watchProgress?.values
                        ?.filter { it.positionMs > 5000L }
                        ?.sortedByDescending { it.updatedAt }
                        .orEmpty(),
                    genre = genre
                )
            }.collect { snap ->
                val featuredChannels = snap.channels.filter { it.featured }
                    .ifEmpty { snap.channels.take(14) }
                channelAdapter.submitList(featuredChannels, snap.favChannels)
                binding.rvFeaturedChannels.visibility =
                    if (featuredChannels.isEmpty()) View.GONE else View.VISIBLE
                binding.rvLiveCategories.visibility =
                    if (snap.channels.isEmpty()) View.GONE else View.VISIBLE

                binding.sectionContinue.visibility =
                    if (snap.watchProgress.isEmpty()) View.GONE else View.VISIBLE
                continueAdapter.submitList(snap.watchProgress)

                val newReleases = snap.movies.sortedByDescending { it.createdAt }.take(15)
                newAdapter.submitList(newReleases, snap.favMovies, showNew = true)
                binding.sectionNew.visibility =
                    if (newReleases.isEmpty()) View.GONE else View.VISIBLE

                // Trending genre chips from real data
                val genres = snap.movies.map { it.genre.trim() }
                    .filter { it.isNotBlank() }
                    .flatMap { it.split(",").map { g -> g.trim() } }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(8)
                trendingCatAdapter.submitList(
                    listOf(Category(id = "all", name = "Cinema", type = "movie")) +
                        genres.map { Category(id = it, name = it, type = "movie") },
                    snap.genre
                )
                val trending = snap.movies
                    .filter { snap.genre == "all" || it.genre.contains(snap.genre, ignoreCase = true) }
                    .sortedWith(
                        compareByDescending<Movie> { it.popular || it.featured }
                            .thenByDescending { it.createdAt }
                    )
                    .take(15)
                trendingAdapter.submitList(trending, snap.favMovies)
                binding.sectionTrending.visibility =
                    if (snap.movies.isEmpty()) View.GONE else View.VISIBLE

                val recommended = snap.movies.filter { it.featured }
                    .ifEmpty { snap.movies.reversed().take(12) }
                recommendedAdapter.submitList(recommended, snap.favMovies)
                binding.sectionRecommended.visibility =
                    if (recommended.isEmpty()) View.GONE else View.VISIBLE

                binding.tvHomeEmpty.visibility =
                    if (snap.channels.isEmpty() && snap.movies.isEmpty() &&
                        app.contentRepository.animeList.value.isEmpty()
                    ) View.VISIBLE else View.GONE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.animeList.collect { anime ->
                binding.sectionAnime.visibility = if (anime.isEmpty()) View.GONE else View.VISIBLE
                animeAdapter.submitList(
                    anime.map { a ->
                        Movie(
                            id = a.id, title = a.title, genre = a.genre,
                            releaseYear = a.releaseYear, posterUrl = a.posterUrl,
                            bannerUrl = a.bannerUrl, createdAt = a.createdAt
                        )
                    },
                    emptySet()
                )
            }
        }
    }

    private data class FeaturedData(
        val banners: List<Banner>,
        val movies: List<Movie>,
        val anime: List<com.mbox.app.models.AnimeSeries>,
        val channels: List<com.mbox.app.models.Channel>
    )

    private fun buildHeroItems(data: FeaturedData): List<Banner> {
        val fromMovies = data.movies.filter { it.featured }
            .ifEmpty { data.movies.sortedByDescending { it.createdAt }.take(6) }
            .take(6)
            .map { m ->
                Banner(
                    id = "mv_${m.id}", title = m.title,
                    subtitle = "${m.releaseYear} • Movie",
                    imageUrl = m.bannerUrl.ifBlank { m.posterUrl },
                    actionType = "FEATURED", actionTarget = m.id
                )
            }
        val fromAnime = data.anime.filter { it.featured }.take(3).map { a ->
            Banner(
                id = "an_${a.id}", title = a.title,
                subtitle = "${a.releaseYear} • Anime",
                imageUrl = a.bannerUrl.ifBlank { a.posterUrl },
                actionType = "FEATURED", actionTarget = "anime:${a.id}"
            )
        }
        val fromBanners = data.banners.map { b ->
            b.copy(actionType = "FEATURED")
        }
        val hero = (fromMovies + fromAnime).ifEmpty { fromBanners }
        return hero.ifEmpty {
            listOf(
                Banner(
                    id = "mbox", title = "M BOX",
                    subtitle = "Live TV • Movies • Anime",
                    imageUrl = "", actionType = "FEATURED", actionTarget = ""
                )
            )
        }
    }

    private fun buildFeaturedCards(data: FeaturedData): List<FeaturedCardItem> {
        val movies = data.movies.filter { it.featured || it.popular }
            .ifEmpty { data.movies.take(8) }
            .take(8)
            .map { m ->
                FeaturedCardItem(
                    id = m.id, title = m.title,
                    meta = "${m.releaseYear} • Movie",
                    posterUrl = m.posterUrl.ifBlank { m.bannerUrl },
                    type = "movie"
                )
            }
        val anime = data.anime.take(4).map { a ->
            FeaturedCardItem(
                id = a.id, title = a.title,
                meta = "${a.releaseYear} • Anime",
                posterUrl = a.posterUrl.ifBlank { a.bannerUrl },
                type = "anime"
            )
        }
        val channels = data.channels.filter { it.featured }.take(4).map { c ->
            FeaturedCardItem(
                id = c.id, title = c.name,
                meta = "${c.categoryName} • Live TV",
                posterUrl = c.logoUrl, type = "channel"
            )
        }
        return movies + anime + channels
    }

    private fun onBannerClick(banner: Banner) {
        val target = banner.actionTarget
        when {
            target.startsWith("anime:") -> startActivity(
                Intent(requireContext(), AnimeDetailActivity::class.java)
                    .putExtra(Constants.EXTRA_ANIME_ID, target.removePrefix("anime:"))
            )
            target.isNotBlank() && app.contentRepository.movies.value.any { it.id == target } ->
                openMovieDetail(target)
            target.isNotBlank() && InputValidator.isSafeWebUrl(target) ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
        }
    }

    private fun openFeatured(item: FeaturedCardItem) {
        when (item.type) {
            "movie" -> openMovieDetail(item.id)
            "anime" -> startActivity(
                Intent(requireContext(), AnimeDetailActivity::class.java)
                    .putExtra(Constants.EXTRA_ANIME_ID, item.id)
            )
            "channel" -> openLiveChannel(item.id)
        }
    }

    private fun renderDots(count: Int, selected: Int) {
        if (_binding == null) return
        val container = binding.bannerDots
        container.removeAllViews()
        if (count <= 1) return
        val density = resources.displayMetrics.density
        for (i in 0 until count) {
            val dot = View(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ((if (i == selected) 22 else 7) * density).toInt(),
                    (4 * density).toInt()
                ).apply { marginEnd = (5 * density).toInt() }
                setBackgroundResource(
                    if (i == selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_dark
                )
            }
            container.addView(dot)
        }
    }

    private fun startAutoSlide(count: Int) {
        autoSlideJob?.cancel()
        if (count <= 1) return
        autoSlideJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                delay(4500L)
                if (_binding == null) break
                val next = (binding.vpBanners.currentItem + 1) % count
                binding.vpBanners.setCurrentItem(next, true)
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
        autoSlideJob?.cancel()
        super.onDestroyView()
        _binding = null
    }

    private data class HomeSnapshot(
        val channels: List<com.mbox.app.models.Channel>,
        val movies: List<Movie>,
        val favChannels: Set<String>,
        val favMovies: Set<String>,
        val watchProgress: List<com.mbox.app.models.WatchProgress>,
        val genre: String
    )
}
