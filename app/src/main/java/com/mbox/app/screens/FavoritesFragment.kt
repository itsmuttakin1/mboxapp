package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.tabs.TabLayout
import com.mbox.app.MBoxApplication
import com.mbox.app.activities.LivePlayerActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.adapters.ChannelAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.databinding.FragmentFavoritesBinding
import com.mbox.app.utils.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class FavoritesFragment : Fragment() {

    private var _binding: FragmentFavoritesBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication
    private val selectedTab = MutableStateFlow(0)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFavoritesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val channelAdapter = ChannelAdapter(
            matchParentWidth = true,
            onClick = { ch ->
                val ids = ArrayList(app.contentRepository.channels.value.map { it.id })
                startActivity(
                    Intent(requireContext(), LivePlayerActivity::class.java)
                        .putExtra(Constants.EXTRA_CHANNEL_ID, ch.id)
                        .putStringArrayListExtra(Constants.EXTRA_CHANNEL_LIST_IDS, ids)
                )
            },
            onFavToggle = { app.userRepository.toggleFavoriteChannel(it.id) }
        )

        val movieAdapter = MoviePosterAdapter(
            matchParentWidth = true,
            onClick = { m ->
                val ids = ArrayList(app.contentRepository.movies.value.map { it.id })
                startActivity(
                    Intent(requireContext(), MovieDetailActivity::class.java)
                        .putExtra(Constants.EXTRA_MOVIE_ID, m.id)
                        .putStringArrayListExtra(Constants.EXTRA_MOVIE_LIST_IDS, ids)
                )
            },
            onFavToggle = { app.userRepository.toggleFavoriteMovie(it.id) }
        )

        binding.tabFavorites.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                selectedTab.value = tab?.position ?: 0
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit
            override fun onTabReselected(tab: TabLayout.Tab?) = Unit
        })

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.channels,
                app.contentRepository.movies,
                app.userRepository.userProfile,
                selectedTab
            ) { channels, movies, profile, tabIdx ->
                val favChannels = profile?.favoriteChannels?.filterValues { it }?.keys.orEmpty()
                val favMovies = profile?.favoriteMovies?.filterValues { it }?.keys.orEmpty()
                Triple(
                    channels.filter { it.id in favChannels },
                    movies.filter { it.id in favMovies },
                    Triple(tabIdx, favChannels, favMovies)
                )
            }.collect { (favChannelList, favMovieList, meta) ->
                val (tabIdx, favChSet, favMvSet) = meta
                if (tabIdx == 0) {
                    binding.rvFavorites.layoutManager = GridLayoutManager(requireContext(), 2)
                    binding.rvFavorites.adapter = channelAdapter
                    channelAdapter.submitList(favChannelList, favChSet)
                    binding.tvEmptyFavorites.visibility =
                        if (favChannelList.isEmpty()) View.VISIBLE else View.GONE
                } else {
                    binding.rvFavorites.layoutManager = GridLayoutManager(requireContext(), 3)
                    binding.rvFavorites.adapter = movieAdapter
                    movieAdapter.submitList(favMovieList, favMvSet)
                    binding.tvEmptyFavorites.visibility =
                        if (favMovieList.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
