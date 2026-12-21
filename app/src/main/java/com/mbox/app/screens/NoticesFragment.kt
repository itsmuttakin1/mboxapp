package com.mbox.app.screens

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mbox.app.MBoxApplication
import com.mbox.app.adapters.NoticeAdapter
import com.mbox.app.databinding.FragmentNoticesBinding
import com.mbox.app.models.Notice
import com.mbox.app.repositories.MovieRequestRepository
import com.mbox.app.repositories.UserNotification
import kotlinx.coroutines.launch

class NoticesFragment : Fragment() {

    private var _binding: FragmentNoticesBinding? = null
    private val binding get() = _binding!!
    private lateinit var app: MBoxApplication

    private var movieRequestRepository: MovieRequestRepository? = null
    private var noticeAdapter: NoticeAdapter? = null
    private var globalNotices: List<Notice> = emptyList()
    private var userNotifications: List<UserNotification> = emptyList()
    private val markedReadIds = mutableSetOf<String>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNoticesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as MBoxApplication

        val adapter = NoticeAdapter()
        noticeAdapter = adapter
        binding.rvNotices.layoutManager = LinearLayoutManager(requireContext())
        binding.rvNotices.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            app.contentRepository.notices.collect { notices ->
                globalNotices = notices
                renderNotices()
            }
        }

        // Personal notifications (e.g. movie request approved / rejected)
        // appear at the top of Notices, newest first, and are marked read
        // once the user has seen them here.
        val user = app.authManager.currentUser()
        if (user != null) {
            val repository = MovieRequestRepository(app.firebaseDatabase)
            movieRequestRepository = repository
            repository.observeUserNotifications(user.uid) { notifications ->
                if (_binding == null) return@observeUserNotifications
                userNotifications = notifications
                renderNotices()
                markVisibleNotificationsRead()
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) {
            renderNotices()
            markVisibleNotificationsRead()
        }
    }

    private fun markVisibleNotificationsRead() {
        // Fragments stay alive while hidden in MainActivity, so only mark
        // notifications read when Notices is actually on screen.
        if (isHidden || _binding == null || !::app.isInitialized) return
        val user = app.authManager.currentUser() ?: return
        val repository = movieRequestRepository ?: return
        userNotifications.filter { !it.read && it.id.isNotBlank() && it.id !in markedReadIds }
            .forEach { notification ->
                markedReadIds += notification.id
                repository.markNotificationRead(user.uid, notification.id)
            }
    }

    private fun renderNotices() {
        val adapter = noticeAdapter ?: return
        if (_binding == null) return
        val personal = userNotifications.map { notification ->
            val movieLine = notification.movieTitle.takeIf { it.isNotBlank() }
                ?.takeIf { !notification.message.contains(it, ignoreCase = true) }
                ?.let { "\n\n🎬 $it" }
                .orEmpty()
            Notice(
                id = "user_${notification.id}",
                title = notification.title.ifBlank { "M BOX Notification" },
                description = notification.message + movieLine,
                important = !notification.read,
                enabled = true,
                createdAt = notification.createdAt
            )
        }
        val merged = (personal + globalNotices).sortedByDescending { it.createdAt }
        adapter.submitList(merged)
        binding.tvEmptyNotices.visibility = if (merged.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        movieRequestRepository?.stop()
        movieRequestRepository = null
        noticeAdapter = null
        super.onDestroyView()
        _binding = null
    }
}
