package com.mbox.app.screens

import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.activities.AuthActivity
import com.mbox.app.databinding.ViewMovieRequestCardBinding
import com.mbox.app.repositories.MovieRequest
import com.mbox.app.repositories.MovieRequestRepository
import kotlinx.coroutines.launch

/**
 * Shared controller for the "Request Movie / Anime" card
 * (layout/view_movie_request_card.xml), used by both the Movies tab and the
 * Explore tab so the two places behave exactly the same.
 *
 * Call [stop] from the host fragment's onDestroyView.
 */
class MovieRequestCard(
    private val fragment: Fragment,
    private val app: MBoxApplication,
    private val binding: ViewMovieRequestCardBinding
) {

    private val repository = MovieRequestRepository(app.firebaseDatabase)
    private var selectedRequestType = "movie"
    private var submittingRequest = false
    private var stopped = false

    fun setup() {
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
                        fragment.requireContext(),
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

        binding.btnSubmitRequest.setOnClickListener { submitMovieRequest() }

        val user = app.authManager.currentUser()
        if (user == null) {
            binding.tvMyRequestsEmpty.text = "Please log in to request a movie."
            binding.tvMyRequestsEmpty.visibility = View.VISIBLE
        } else {
            repository.observeMyRequests(user.uid) { requests ->
                if (!stopped) renderMyRequests(requests)
            }
        }
    }

    fun stop() {
        stopped = true
        repository.stop()
    }

    private fun submitMovieRequest() {
        if (submittingRequest) return
        val title = binding.etRequestTitle.text?.toString().orEmpty().trim()
        if (title.isBlank()) {
            Toast.makeText(
                fragment.requireContext(),
                "Please enter a movie or anime name.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val user = app.authManager.currentUser()
        if (user == null) {
            Toast.makeText(
                fragment.requireContext(),
                "Please log in first to request a movie.",
                Toast.LENGTH_LONG
            ).show()
            fragment.startActivity(Intent(fragment.requireContext(), AuthActivity::class.java))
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
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val result = repository.submitRequest(
                uid = user.uid,
                userName = userName,
                userEmail = userEmail,
                title = title,
                type = selectedRequestType
            )
            submittingRequest = false
            if (stopped) return@launch
            binding.btnSubmitRequest.isEnabled = true
            binding.btnSubmitRequest.alpha = 1f
            result.onSuccess {
                binding.etRequestTitle.text?.clear()
                Toast.makeText(
                    fragment.requireContext(),
                    "Request submitted. Thank you!",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    fragment.requireContext(),
                    error.message ?: "Could not submit your request. Please try again.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun renderMyRequests(requests: List<MovieRequest>) {
        val context = fragment.requireContext()
        val container = binding.llMyRequests
        container.removeAllViews()
        // Keep the card compact so the content below stays usable.
        val visible = requests.take(5)
        binding.tvMyRequestsEmpty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        if (visible.isNotEmpty()) {
            binding.tvMyRequestsEmpty.text = "No requests yet."
        }
        visible.forEach { request ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val typeLabel = when (request.type.lowercase()) {
                "anime" -> "Anime"
                "series" -> "Series"
                else -> "Movie"
            }
            val titleView = TextView(context).apply {
                text = "${request.title}  •  $typeLabel"
                setTextColor(ContextCompat.getColor(context, R.color.mbox_text_secondary))
                textSize = 13f
                maxLines = 2
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val (statusLabel, statusColor) = when (request.status.lowercase()) {
                "approved" -> "Approved" to R.color.mbox_success
                "rejected" -> "Rejected" to R.color.mbox_danger
                else -> "Pending" to R.color.mbox_warning
            }
            val statusView = TextView(context).apply {
                text = statusLabel
                setTextColor(ContextCompat.getColor(context, statusColor))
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
        (value * fragment.resources.displayMetrics.density).toInt()
}
