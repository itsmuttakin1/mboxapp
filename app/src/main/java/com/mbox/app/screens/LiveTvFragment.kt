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
import com.mbox.app.activities.LivePlayerActivity
import com.mbox.app.adapters.CategoryChipAdapter
import com.mbox.app.adapters.ChannelAdapter
import com.mbox.app.databinding.FragmentLiveTvBinding
import com.mbox.app.models.Category
import com.mbox.app.models.Channel
import com.mbox.app.repositories.ContentRepository
import com.mbox.app.utils.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class LiveTvFragment : Fragment() {

    private var _binding: FragmentLiveTvBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    private val selectedCategory = MutableStateFlow("all")
    private val searchQuery = MutableStateFlow("")
    private val favOnly = MutableStateFlow(false)

    fun selectCategory(categoryId: String) {
        selectedCategory.value = categoryId.ifBlank { "all" }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLiveTvBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication
        app.contentRepository.refreshLiveTv()
        binding.tvLiveStatus.setOnClickListener {
            app.contentRepository.refreshLiveTv(force = true)
        }
        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.liveTvState.collect { state ->
                val msg = when (state) {
                    is ContentRepository.LiveTvState.NoKey ->
                        "Live TV API key is not set yet.\n\nAdmin: open the admin panel → App Settings → \"M BOX App API Key\" and save the Android App key.\n\nTap here to retry."
                    is ContentRepository.LiveTvState.Maintenance ->
                        "🛠 ${state.message}\n\nTap here to retry."
                    is ContentRepository.LiveTvState.PausedOrExpired ->
                        "Live TV is unavailable.\nContact itsmuttakinofficial.pages.dev"
                    is ContentRepository.LiveTvState.Error -> "${state.message}\n\nTap here to retry."
                    is ContentRepository.LiveTvState.Loading -> "Loading live channels…"
                    is ContentRepository.LiveTvState.Ready -> null
                }
                binding.tvLiveStatus.text = msg.orEmpty()
                binding.tvLiveStatus.visibility = if (msg == null) View.GONE else View.VISIBLE
            }
        }

        val catAdapter = CategoryChipAdapter { cat ->
            selectedCategory.value = cat.id
        }
        binding.rvChannelCategories.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvChannelCategories.adapter = catAdapter

        val recentAdapter = ChannelAdapter(
            onClick = { launchChannel(it, app.contentRepository.channels.value) },
            onFavToggle = { app.userRepository.toggleFavoriteChannel(it.id) }
        )
        binding.rvRecentChannels.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecentChannels.adapter = recentAdapter

        val channelAdapter = ChannelAdapter(
            matchParentWidth = true,
            onClick = { ch -> launchChannel(ch, currentFilteredList) },
            onFavToggle = { app.userRepository.toggleFavoriteChannel(it.id) }
        )
        binding.rvChannels.layoutManager = GridLayoutManager(requireContext(), 2)
        binding.rvChannels.adapter = channelAdapter

        binding.etSearchChannels.doAfterTextChanged {
            searchQuery.value = it?.toString().orEmpty().trim()
        }

        binding.btnFavOnly.setOnClickListener {
            favOnly.value = !favOnly.value
            binding.btnFavOnly.text = if (favOnly.value) "All" else "Fav"
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.liveCategories,
                app.contentRepository.channels,
                selectedCategory
            ) { cats, channels, sel ->
                val seenNames = linkedSetOf<String>()
                val mergedCats = buildList {
                    cats.forEach { c ->
                        val key = c.name.trim().lowercase()
                        if (key.isNotBlank() && seenNames.add(key)) {
                            add(c.copy(id = c.name.trim(), name = c.name.trim()))
                        }
                    }
                    channels.map { it.categoryName.trim() }
                        .filter { it.isNotBlank() }
                        .sortedBy { it.lowercase() }
                        .forEachIndexed { idx, name ->
                            if (seenNames.add(name.lowercase())) {
                                add(Category(id = name, name = name, type = "live", order = 100 + idx))
                            }
                        }
                }
                val list = listOf(Category(id = "all", name = "All Channels", type = "live")) + mergedCats
                list to sel
            }.collect { (cats, sel) ->
                catAdapter.submitList(cats, sel)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                app.contentRepository.channels,
                app.userRepository.userProfile,
                app.contentRepository.recentChannelIds,
                selectedCategory,
                searchQuery,
                favOnly
            ) { arr ->
                @Suppress("UNCHECKED_CAST")
                val channels = arr[0] as List<Channel>
                val profile = arr[1] as? com.mbox.app.models.UserProfile
                @Suppress("UNCHECKED_CAST")
                val recentIds = arr[2] as List<String>
                val catId = arr[3] as String
                val query = arr[4] as String
                val onlyFav = arr[5] as Boolean
                val favSet = profile?.favoriteChannels?.filterValues { it }?.keys.orEmpty()

                val channelMap = channels.associateBy { it.id }
                val recents = recentIds.mapNotNull { channelMap[it] }

                val filtered = channels.filter { ch ->
                    val matchesCat = catId == "all" ||
                        ch.categoryName.trim().equals(catId.trim(), ignoreCase = true) ||
                        ch.categoryId == catId
                    val matchesQuery = query.isBlank() ||
                        ch.name.contains(query, ignoreCase = true) ||
                        ch.categoryName.contains(query, ignoreCase = true)
                    val matchesFav = !onlyFav || ch.id in favSet
                    matchesCat && matchesQuery && matchesFav
                }

                Triple(recents, filtered, favSet)
            }.collect { (recents, filtered, favSet) ->
                currentFilteredList = filtered
                binding.tvRecentChannelsLabel.visibility = if (recents.isEmpty()) View.GONE else View.VISIBLE
                binding.rvRecentChannels.visibility = if (recents.isEmpty()) View.GONE else View.VISIBLE
                recentAdapter.submitList(recents, favSet)

                channelAdapter.submitList(filtered, favSet)
                binding.tvEmptyChannels.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private var currentFilteredList: List<Channel> = emptyList()

    private fun launchChannel(channel: Channel, list: List<Channel>) {
        val ids = ArrayList(list.map { it.id }.ifEmpty { listOf(channel.id) })
        startActivity(
            Intent(requireContext(), LivePlayerActivity::class.java)
                .putExtra(Constants.EXTRA_CHANNEL_ID, channel.id)
                .putStringArrayListExtra(Constants.EXTRA_CHANNEL_LIST_IDS, ids)
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
