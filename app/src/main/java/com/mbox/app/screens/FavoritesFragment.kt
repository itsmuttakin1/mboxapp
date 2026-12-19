package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.activities.LivePlayerActivity
import com.mbox.app.activities.MainActivity
import com.mbox.app.activities.MovieDetailActivity
import com.mbox.app.activities.MoviePlayerActivity
import com.mbox.app.activities.PlaylistDetailActivity
import com.mbox.app.adapters.ChannelAdapter
import com.mbox.app.adapters.MoviePosterAdapter
import com.mbox.app.adapters.PlaylistAdapter
import com.mbox.app.adapters.RankedAdapter
import com.mbox.app.adapters.RankedItem
import com.mbox.app.databinding.FragmentFavoritesBinding
import com.mbox.app.utils.Constants
import com.mbox.app.utils.DownloadsManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File

/** Vault tab: My List (favorites) + Playlists + Offline Downloads. */
class FavoritesFragment : Fragment() {

    private var _binding: FragmentFavoritesBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication
    private val selectedTab = MutableStateFlow(0)
    private var downloadsAdapter: RankedAdapter? = null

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

        val tabs = listOf(binding.tabMyList, binding.tabPlaylists, binding.tabDownloads)
        tabs.forEachIndexed { index, tv ->
            tv.setOnClickListener {
                selectedTab.value = index
                renderTabs(tabs, index)
                if (index == 2) refreshDownloads()
            }
        }
        renderTabs(tabs, 0)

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
        binding.rvFavMovies.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.rvFavMovies.adapter = movieAdapter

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
        binding.rvFavChannels.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.rvFavChannels.adapter = channelAdapter

        val playlistAdapter = PlaylistAdapter(
            onClick = { pl ->
                startActivity(
                    Intent(requireContext(), PlaylistDetailActivity::class.java)
                        .putExtra(Constants.EXTRA_PLAYLIST_ID, pl.id)
                )
            },
            onDeleteLocal = { pl ->
                app.contentRepository.deleteLocalPlaylist(pl.id)
                Toast.makeText(requireContext(), "Removed ${pl.name}", Toast.LENGTH_SHORT).show()
            }
        )
        binding.rvVaultPlaylists.layoutManager = LinearLayoutManager(requireContext())
        binding.rvVaultPlaylists.adapter = playlistAdapter

        binding.btnOpenPlaylists.setOnClickListener {
            (activity as? MainActivity)?.navigateToSection(MainActivity.Section.PLAYLISTS)
        }

        val dlAdapter = RankedAdapter { item ->
            val download = DownloadsManager.listDownloads(app.cryptoPrefs)
                .find { it.id == item.id } ?: return@RankedAdapter
            val file = File(download.filePath)
            if (!file.exists()) {
                Toast.makeText(requireContext(), "File not found (still downloading?)", Toast.LENGTH_LONG).show()
                return@RankedAdapter
            }
            startActivity(
                Intent(requireContext(), MoviePlayerActivity::class.java)
                    .putExtra(Constants.EXTRA_STREAM_TITLE, download.title)
                    .putExtra(Constants.EXTRA_STREAM_URL, file.toURI().toString())
            )
        }
        downloadsAdapter = dlAdapter
        binding.rvDownloads.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDownloads.adapter = dlAdapter
        refreshDownloads()

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.channels,
                app.contentRepository.movies,
                app.contentRepository.playlists,
                app.userRepository.userProfile
            ) { channels, movies, playlists, profile ->
                VaultData(
                    favChannels = channels.filter {
                        it.id in (profile?.favoriteChannels?.filterValues { v -> v }?.keys.orEmpty())
                    },
                    favMovies = movies.filter {
                        it.id in (profile?.favoriteMovies?.filterValues { v -> v }?.keys.orEmpty())
                    },
                    favChannelIds = profile?.favoriteChannels?.filterValues { it }?.keys.orEmpty(),
                    favMovieIds = profile?.favoriteMovies?.filterValues { it }?.keys.orEmpty(),
                    playlists = playlists
                )
            }.collect { data ->
                movieAdapter.submitList(data.favMovies, data.favMovieIds)
                channelAdapter.submitList(data.favChannels, data.favChannelIds)
                binding.tvEmptyFavorites.visibility =
                    if (data.favMovies.isEmpty() && data.favChannels.isEmpty()) View.VISIBLE else View.GONE
                playlistAdapter.submitList(data.playlists)
                binding.tvEmptyPlaylists.visibility =
                    if (data.playlists.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private data class VaultData(
        val favChannels: List<com.mbox.app.models.Channel>,
        val favMovies: List<com.mbox.app.models.Movie>,
        val favChannelIds: Set<String>,
        val favMovieIds: Set<String>,
        val playlists: List<com.mbox.app.models.Playlist>
    )

    private fun refreshDownloads() {
        val downloads = DownloadsManager.listDownloads(app.cryptoPrefs)
        downloadsAdapter?.submitList(
            downloads.map { d ->
                val exists = File(d.filePath).exists()
                RankedItem(
                    id = d.id, title = d.title,
                    meta = if (exists) "Downloaded • Tap to play offline" else "Downloading…",
                    posterUrl = d.posterUrl, badge = "Offline", type = "download"
                )
            }
        )
        binding.tvEmptyDownloads.visibility =
            if (downloads.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun renderTabs(tabs: List<TextView>, selected: Int) {
        tabs.forEachIndexed { index, tv ->
            val active = index == selected
            tv.setBackgroundResource(if (active) R.drawable.bg_nav_selected else 0)
            tv.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (active) R.color.mbox_white else R.color.mbox_text_muted
                )
            )
        }
        binding.sectionMyList.visibility = if (selected == 0) View.VISIBLE else View.GONE
        binding.sectionPlaylists.visibility = if (selected == 1) View.VISIBLE else View.GONE
        binding.sectionDownloads.visibility = if (selected == 2) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null && selectedTab.value == 2) refreshDownloads()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
