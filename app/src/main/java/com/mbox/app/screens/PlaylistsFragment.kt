package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mbox.app.MBoxApplication
import com.mbox.app.activities.PlaylistDetailActivity
import com.mbox.app.adapters.PlaylistAdapter
import com.mbox.app.databinding.FragmentPlaylistsBinding
import com.mbox.app.models.Playlist
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants
import com.mbox.app.utils.M3uParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class PlaylistsFragment : Fragment() {

    private var _binding: FragmentPlaylistsBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    private val pickM3uFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                requireContext().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.orEmpty()
            importRawM3u("Imported M3U File", text)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPlaylistsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val adapter = PlaylistAdapter(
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
        binding.rvPlaylists.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPlaylists.adapter = adapter

        binding.btnImportM3u.setOnClickListener {
            showImportChoiceDialog()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.playlists.collect { list ->
                val userOwned = list.filter { it.isLocal }
                adapter.submitList(userOwned)
                binding.tvEmptyPlaylists.visibility = if (userOwned.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun showImportChoiceDialog() {
        val options = arrayOf("Import from M3U URL", "Paste M3U / M3U8 Text", "Choose .m3u / .m3u8 File")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Import M3U Playlist")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showUrlImportDialog()
                    1 -> showTextImportDialog()
                    2 -> pickM3uFile.launch(arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "*/*"))
                }
            }
            .show()
    }

    private fun showUrlImportDialog() {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etName = EditText(requireContext()).apply { hint = "Playlist Name" }
        val etUrl = EditText(requireContext()).apply { hint = "https://example.com/playlist.m3u" }
        container.addView(etName)
        container.addView(etUrl)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Import M3U URL")
            .setView(container)
            .setPositiveButton("Import") { _, _ ->
                val name = etName.text.toString().trim().ifBlank { "My M3U Playlist" }
                val url = etUrl.text.toString().trim()
                if (!InputValidator.isSafeWebUrl(url)) {
                    Toast.makeText(requireContext(), "Enter a valid HTTP/HTTPS M3U URL", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val content = withContext(Dispatchers.IO) { downloadText(url) }
                    if (content == null) {
                        Toast.makeText(requireContext(), "Failed to download M3U URL", Toast.LENGTH_LONG).show()
                    } else {
                        importRawM3u(name, content, url)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTextImportDialog() {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etName = EditText(requireContext()).apply { hint = "Playlist Name" }
        val etRaw = EditText(requireContext()).apply {
            hint = "#EXTM3U\n#EXTINF:-1,Channel Name\nhttps://..."
            minLines = 5
        }
        container.addView(etName)
        container.addView(etRaw)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Paste M3U Content")
            .setView(container)
            .setPositiveButton("Import") { _, _ ->
                val name = etName.text.toString().trim().ifBlank { "Custom M3U" }
                importRawM3u(name, etRaw.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun importRawM3u(name: String, raw: String, sourceUrl: String = "") {
        val parsed = M3uParser.parse(raw)
        if (parsed.items.isEmpty()) {
            Toast.makeText(
                requireContext(),
                "No valid stream URLs found in this M3U playlist.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val itemMap = linkedMapOf<String, com.mbox.app.models.PlaylistItem>()
        parsed.items.forEach { itemMap[it.id] = it }

        val playlist = Playlist(
            id = "local_${UUID.randomUUID().toString().take(8)}",
            name = name,
            description = "${parsed.items.size} entries",
            sourceUrl = sourceUrl,
            enabled = true,
            isLocal = true,
            createdAt = System.currentTimeMillis(),
            items = itemMap
        )
        app.contentRepository.saveLocalPlaylist(playlist)
        app.authManager.currentUser()?.uid?.let { uid ->
            app.contentRepository.submitUserPlaylist(uid, playlist)
        }
        val extra = if (parsed.skippedCount > 0) " (${parsed.skippedCount} invalid skipped)" else ""
        Toast.makeText(
            requireContext(),
            "Imported ${parsed.items.size} streams$extra",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun downloadText(urlString: String): String? {
        return try {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
