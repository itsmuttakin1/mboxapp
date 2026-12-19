package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.adapters.PlaylistItemAdapter
import com.mbox.app.databinding.ActivityPlaylistDetailBinding
import com.mbox.app.utils.Constants
import kotlinx.coroutines.launch

class PlaylistDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlaylistDetailBinding
    private lateinit var app: MBoxApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlaylistDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        val playlistId = intent.getStringExtra(Constants.EXTRA_PLAYLIST_ID).orEmpty()
        binding.btnBack.setOnClickListener { finish() }

        val adapter = PlaylistItemAdapter { item ->
            val targetCls = if (item.type.equals("movie", ignoreCase = true)) {
                MoviePlayerActivity::class.java
            } else {
                LivePlayerActivity::class.java
            }
            startActivity(
                Intent(this, targetCls)
                    .putExtra(Constants.EXTRA_STREAM_TITLE, item.title)
                    .putExtra(Constants.EXTRA_STREAM_URL, item.streamUrl)
                    .putExtra(Constants.EXTRA_STREAM_USER_AGENT, item.userAgent)
                    .putExtra(Constants.EXTRA_STREAM_REFERER, item.referer)
            )
        }
        binding.rvPlaylistItems.layoutManager = LinearLayoutManager(this)
        binding.rvPlaylistItems.adapter = adapter

        lifecycleScope.launch {
            app.contentRepository.playlists.collect { list ->
                val pl = list.find { it.id == playlistId } ?: return@collect
                binding.tvPlaylistTitle.text = pl.name
                val directItems = pl.orderedItems()
                if (directItems.isNotEmpty()) {
                    adapter.submitList(directItems)
                } else if (pl.sourceUrl.isNotBlank()) {
                    val fetched = app.contentRepository.resolvePlaylistItems(pl)
                    adapter.submitList(fetched)
                } else {
                    adapter.submitList(emptyList())
                }
            }
        }
    }
}
