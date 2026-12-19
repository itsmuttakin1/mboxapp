package com.mbox.app.screens

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mbox.app.BuildConfig
import com.mbox.app.MBoxApplication
import com.mbox.app.activities.AuthActivity
import com.mbox.app.activities.ProfileActivity
import com.mbox.app.ads.SmartLinkAdManager
import com.mbox.app.databinding.FragmentSettingsBinding
import com.mbox.app.updates.UpdateManager
import com.mbox.app.utils.ImageUtils
import com.mbox.app.utils.TimeUtils
import kotlinx.coroutines.launch
import org.json.JSONArray

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        binding.tvAppVersion.text = "M BOX v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        binding.tvPreferredQuality.text = app.cryptoPrefs.preferredQuality.uppercase()
        binding.switchAutoReconnect.isChecked = app.cryptoPrefs.autoReconnect
        binding.switchSubtitles.isChecked = app.cryptoPrefs.subtitlesEnabled

        binding.switchAutoReconnect.setOnCheckedChangeListener { _, isChecked ->
            app.cryptoPrefs.autoReconnect = isChecked
        }
        binding.switchSubtitles.setOnCheckedChangeListener { _, isChecked ->
            app.cryptoPrefs.subtitlesEnabled = isChecked
        }

        binding.rowPreferredQuality.setOnClickListener {
            val options = arrayOf("auto", "2160p", "1080p", "720p", "480p", "360p")
            val labels = arrayOf("Auto (Recommended)", "2160p / 4K", "1080p Full HD", "720p HD", "480p SD", "360p Low")
            val currentIdx = options.indexOf(app.cryptoPrefs.preferredQuality).coerceAtLeast(0)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Preferred Playback Quality")
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    app.cryptoPrefs.preferredQuality = options[which]
                    binding.tvPreferredQuality.text = options[which].uppercase()
                    dialog.dismiss()
                }
                .show()
        }

        binding.cardProfileSummary.setOnClickListener {
            startActivity(Intent(requireContext(), ProfileActivity::class.java))
        }

        binding.btnViewNotificationHistory.setOnClickListener {
            showNotificationHistoryDialog()
        }

        binding.btnCheckUpdates.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val (appCfg, _) = app.contentRepository.fetchStartupConfigs()
                if (UpdateManager.isUpdateAvailable(appCfg)) {
                    UpdateManager.showUpdateDialog(requireActivity(), appCfg, viewLifecycleOwner.lifecycleScope) {}
                } else {
                    Toast.makeText(requireContext(), "You are on the latest version (${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnSettingsSignOut.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                app.presenceManager.goOffline(app.authManager.currentUser()?.uid)
                app.userRepository.stopObserving()
                app.contentRepository.stopRealtimeSync()
                app.cryptoPrefs.clearSessionCache()
                app.authManager.signOut()
                SmartLinkAdManager.resetSessionFlag()
                val intent = Intent(requireContext(), AuthActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                requireActivity().finish()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            app.userRepository.userProfile.collect { profile ->
                if (profile == null) return@collect
                binding.tvSettingsName.text = profile.name
                binding.tvSettingsUsername.text = "@${profile.username}"
                ImageUtils.loadAvatar(binding.ivSettingsAvatar, profile.photoBase64)
            }
        }
    }

    private fun showNotificationHistoryDialog() {
        val remote = app.contentRepository.notifications.value
        val localItems = try {
            val arr = JSONArray(app.cryptoPrefs.notificationHistoryJson)
            List(arr.length()) { idx ->
                val obj = arr.optJSONObject(idx)
                val t = obj?.optString("title").orEmpty()
                val m = obj?.optString("message").orEmpty()
                val ts = obj?.optLong("sentAt") ?: 0L
                "$t\n$m\n(${TimeUtils.formatDateTime(ts)})"
            }
        } catch (_: Exception) {
            emptyList()
        }

        val combined = if (remote.isNotEmpty()) {
            remote.map { "${it.title}\n${it.message}\n(${TimeUtils.formatDateTime(it.sentAt)})" }
        } else {
            localItems
        }

        val message = if (combined.isEmpty()) {
            "No notifications received yet."
        } else {
            combined.joinToString("\n\n──────────────\n\n")
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Notification History")
            .setMessage(message)
            .setPositiveButton("Close", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
