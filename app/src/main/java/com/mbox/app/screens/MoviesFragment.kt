package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.activities.AnimeDetailActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.adapters.CategoryChipAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.databinding.FragmentMoviesBinding
import com.mbox.app.models.Category
import com.mbox.app.models.Movie
import com.mbox.app.utils.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MoviesFragment : Fragment() {

    private var _binding: FragmentMoviesBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    private val selectedCategory = MutableStateFlow("all")
    private val searchQuery = MutableStateFlow("")
    private var currentFiltered: List<Movie> = emptyList()

    private var movieRequestCard: MovieRequestCard? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMoviesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val catAdapter = CategoryChipAdapter { cat ->
            selectedCategory.value = cat.id
        }
        binding.rvMovieCategories.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvMovieCategories.adapter = catAdapter

        val movieAdapter = MoviePosterAdapter(
            matchParentWidth = true,
            onClick = { movie ->
                if (selectedCategory.value == "__anime__") {
                    startActivity(
                        Intent(requireContext(), AnimeDetailActivity::class.java)
                            .putExtra(Constants.EXTRA_ANIME_ID, movie.id)
                    )
                } else {
                    val ids = ArrayList(currentFiltered.map { it.id })
                    startActivity(
                        Intent(requireContext(), MovieDetailActivity::class.java)
                            .putExtra(Constants.EXTRA_MOVIE_ID, movie.id)
                            .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, ids)
                    )
                }
            },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )
        binding.rvMoviesGrid.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.rvMoviesGrid.adapter = movieAdapter

        binding.etSearchMovies.doAfterTextChanged {
            searchQuery.value = it?.toString().orEmpty().trim()
        }

        movieRequestCard = MovieRequestCard(this, app, binding.cardMovieRequest)
            .also { it.setup() }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(app.contentRepository.categories, selectedCategory) { cats, sel ->
                val list = listOf(
                    Category(id = "all", name = "All Movies", type = "movie"),
                    Category(id = "__anime__", name = "Anime & Series", type = "movie")
                ) + cats.filter { it.type == "movie" || it.type == "all" }
                list to sel
            }.collect { (cats, sel) ->
                catAdapter.submitList(cats, sel)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.movies,
                app.contentRepository.animeList,
                app.userRepository.userProfile,
                selectedCategory,
                searchQuery
            ) { movies, animeList, profile, catId, query ->
                val favs = profile?.favoriteMovies?.filterValues { it }?.keys.orEmpty()
                val sourceList = if (catId == "__anime__") {
                    animeList.map { a ->
                        Movie(
                            id = a.id,
                            title = a.title,
                            genre = a.genre,
                            releaseYear = a.releaseYear,
                            posterUrl = a.posterUrl,
                            bannerUrl = a.bannerUrl,
                            createdAt = a.createdAt
                        )
                    }
                } else {
                    movies
                }
                val filtered = sourceList.filter { m ->
                    val matchesCat = catId == "all" || catId == "__anime__" || m.categoryId == catId ||
                        m.genre.contains(catId, ignoreCase = true)
                    val matchesQuery = query.isBlank() ||
                        m.title.contains(query, ignoreCase = true) ||
                        m.genre.contains(query, ignoreCase = true) ||
                        m.releaseYear.toString().contains(query)
                    matchesCat && matchesQuery
                }
                filtered to favs
            }.collect { (filtered, favs) ->
                currentFiltered = filtered
                movieAdapter.submitList(filtered, favs)
                binding.tvEmptyMovies.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    override fun onDestroyView() {
        movieRequestCard?.stop()
        movieRequestCard = null
        super.onDestroyView()
        _binding = null
    }
}
