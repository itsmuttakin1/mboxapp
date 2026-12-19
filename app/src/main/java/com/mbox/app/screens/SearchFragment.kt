package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.activities.LivePlayerActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.activities.PlaylistDetailActivity
import com.mbox.app.adapters.PlaylistItemAdapter
import com.mbox.app.databinding.FragmentSearchBinding
import com.mbox.app.models.PlaylistItem
import com.mbox.app.utils.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class SearchFragment : Fragment() {

    private var _binding: FragmentSearchBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication
    private val queryFlow = MutableStateFlow("")

    private sealed class SearchTarget {
        data class ChannelTarget(val id: String) : SearchTarget()
        data class MovieTarget(val id: String) : SearchTarget()
        data class PlaylistTarget(val id: String) : SearchTarget()
    }

    private val targetLookup = mutableMapOf<String, SearchTarget>()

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

        val adapter = PlaylistItemAdapter { entry ->
            when (val target = targetLookup[entry.id]) {
                is SearchTarget.ChannelTarget -> {
                    val ids = ArrayList(app.contentRepository.channels.value.map { it.id })
                    startActivity(
                        Intent(requireContext(), LivePlayerActivity::class.java)
                            .putExtra(Constants.EXTRA_CHANNEL_ID, target.id)
                            .putStringArrayListExtra(Constants.EXTRA_CHANNEL_LIST_IDS, ids)
                    )
                }
                is SearchTarget.MovieTarget -> {
                    val ids = ArrayList(app.contentRepository.movies.value.map { it.id })
                    startActivity(
                        Intent(requireContext(), MovieDetailActivity::class.java)
                            .putExtra(Constants.EXTRA_MOVIE_ID, target.id)
                            .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, ids)
                    )
                }
                is SearchTarget.PlaylistTarget -> {
                    startActivity(
                        Intent(requireContext(), PlaylistDetailActivity::class.java)
                            .putExtra(Constants.EXTRA_PLAYLIST_ID, target.id)
                    )
                }
                null -> Unit
            }
        }

        binding.rvSearchResults.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSearchResults.adapter = adapter

        binding.etGlobalSearch.doAfterTextChanged {
            queryFlow.value = it?.toString().orEmpty().trim()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.channels,
                app.contentRepository.movies,
                app.contentRepository.playlists,
                queryFlow
            ) { channels, movies, playlists, q ->
                if (q.isBlank()) return@combine emptyList<PlaylistItem>()
                targetLookup.clear()
                val results = mutableListOf<PlaylistItem>()

                channels.filter {
                    it.name.contains(q, true) || it.categoryName.contains(q, true)
                }.forEach { ch ->
                    val key = "ch_${ch.id}"
                    targetLookup[key] = SearchTarget.ChannelTarget(ch.id)
                    results += PlaylistItem(
                        id = key,
                        title = ch.name,
                        streamUrl = ch.streamUrl,
                        logoUrl = ch.logoUrl,
                        group = ch.categoryName.ifBlank { "Live TV" },
                        type = "live"
                    )
                }

                movies.filter {
                    it.title.contains(q, true) || it.genre.contains(q, true) || it.releaseYear.toString().contains(q)
                }.forEach { m ->
                    val key = "mv_${m.id}"
                    targetLookup[key] = SearchTarget.MovieTarget(m.id)
                    results += PlaylistItem(
                        id = key,
                        title = m.title,
                        streamUrl = m.videoUrl,
                        logoUrl = m.posterUrl.ifBlank { m.bannerUrl },
                        group = "${m.genre} (${m.releaseYear})",
                        type = "movie"
                    )
                }

                playlists.filter { it.name.contains(q, true) }.forEach { pl ->
                    val key = "pl_${pl.id}"
                    targetLookup[key] = SearchTarget.PlaylistTarget(pl.id)
                    results += PlaylistItem(
                        id = key,
                        title = pl.name,
                        logoUrl = pl.imageUrl,
                        group = "Playlist • ${pl.items.size} items",
                        type = "playlist"
                    )
                }

                results
            }.collect { results ->
                adapter.submitList(results)
                val q = queryFlow.value
                binding.tvSearchEmpty.visibility = if (results.isEmpty()) View.VISIBLE else View.GONE
                binding.tvSearchEmpty.text = if (q.isBlank()) {
                    "Type to search Live TV channels, movies, and playlists."
                } else {
                    "No results found for \"$q\""
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
