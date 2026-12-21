package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.activities.AnimeDetailActivity
import com.mbox.app.activities.AuthActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.adapters.CategoryChipAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.databinding.FragmentMoviesBinding
import com.mbox.app.models.Category
import com.mbox.app.models.Movie
import com.mbox.app.repositories.MovieRequest
import com.mbox.app.repositories.MovieRequestRepository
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

    private var movieRequestRepository: MovieRequestRepository? = null
    private var selectedRequestType = "movie"
    private var submittingRequest = false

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

        setupMovieRequest()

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

    private fun setupMovieRequest() {
        val repository = MovieRequestRepository(app.firebaseDatabase)
        movieRequestRepository = repository

        val chips = listOf(
            "movie" to binding.chipRequestMovie,
            "anime" to binding.chipRequestAnime,
            "series" to binding.chipRequestSeries
        )
        fun renderChips() {
            chips.forEach { (type, chip) ->
                val selected = type == selectedRequestType
                chip.setBackgroundResource(
                    if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_dark
                )
                chip.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (selected) R.color.mbox_black else R.color.mbox_white
                    )
                )
            }
        }
        chips.forEach { (type, chip) ->
            chip.setOnClickListener {
                selectedRequestType = type
                renderChips()
            }
        }
        renderChips()

        binding.btnSubmitRequest.setOnClickListener { submitMovieRequest(repository) }

        val user = app.authManager.currentUser()
        if (user == null) {
            binding.tvMyRequestsEmpty.text = "Please log in to request a movie."
            binding.tvMyRequestsEmpty.visibility = View.VISIBLE
        } else {
            repository.observeMyRequests(user.uid) { requests ->
                if (_binding != null) renderMyRequests(requests)
            }
        }
    }

    private fun submitMovieRequest(repository: MovieRequestRepository) {
        if (submittingRequest) return
        val title = binding.etRequestTitle.text?.toString().orEmpty().trim()
        if (title.isBlank()) {
            Toast.makeText(requireContext(), "Please enter a movie or anime name.", Toast.LENGTH_SHORT).show()
            return
        }
        val user = app.authManager.currentUser()
        if (user == null) {
            Toast.makeText(requireContext(), "Please log in first to request a movie.", Toast.LENGTH_LONG).show()
            startActivity(Intent(requireContext(), AuthActivity::class.java))
            return
        }
        val profile = app.userRepository.userProfile.value
        val userName = user.displayName?.takeIf { it.isNotBlank() }
            ?: profile?.name?.takeIf { it.isNotBlank() }
            ?: ""
        val userEmail = user.email?.takeIf { it.isNotBlank() }
            ?: profile?.email?.takeIf { it.isNotBlank() }
            ?: ""

        submittingRequest = true
        binding.btnSubmitRequest.isEnabled = false
        binding.btnSubmitRequest.alpha = 0.6f
        viewLifecycleOwner.lifecycleScope.launch {
            val result = repository.submitRequest(
                uid = user.uid,
                userName = userName,
                userEmail = userEmail,
                title = title,
                type = selectedRequestType
            )
            submittingRequest = false
            if (_binding == null) return@launch
            binding.btnSubmitRequest.isEnabled = true
            binding.btnSubmitRequest.alpha = 1f
            result.onSuccess {
                binding.etRequestTitle.text?.clear()
                Toast.makeText(
                    requireContext(),
                    "Request submitted. Thank you!",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    requireContext(),
                    error.message ?: "Could not submit your request. Please try again.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun renderMyRequests(requests: List<MovieRequest>) {
        val container = binding.llMyRequests
        container.removeAllViews()
        // Keep the card compact so the movie grid below stays usable.
        val visible = requests.take(5)
        binding.tvMyRequestsEmpty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        if (visible.isNotEmpty()) {
            binding.tvMyRequestsEmpty.text = "No requests yet."
        }
        visible.forEach { request ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val typeLabel = when (request.type.lowercase()) {
                "anime" -> "Anime"
                "series" -> "Series"
                else -> "Movie"
            }
            val titleView = TextView(requireContext()).apply {
                text = "${request.title}  •  $typeLabel"
                setTextColor(ContextCompat.getColor(requireContext(), R.color.mbox_text_secondary))
                textSize = 13f
                maxLines = 2
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val (statusLabel, statusColor) = when (request.status.lowercase()) {
                "approved" -> "Approved" to R.color.mbox_success
                "rejected" -> "Rejected" to R.color.mbox_danger
                else -> "Pending" to R.color.mbox_warning
            }
            val statusView = TextView(requireContext()).apply {
                text = statusLabel
                setTextColor(ContextCompat.getColor(requireContext(), statusColor))
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(10) }
            }
            row.addView(titleView)
            row.addView(statusView)
            container.addView(row)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        movieRequestRepository?.stop()
        movieRequestRepository = null
        super.onDestroyView()
        _binding = null
    }
}
