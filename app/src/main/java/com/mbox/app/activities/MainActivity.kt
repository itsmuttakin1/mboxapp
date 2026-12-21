package com.mbox.app.activities

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.messaging.FirebaseMessaging
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.databinding.ActivityMainBinding
import com.mbox.app.repositories.MovieRequestRepository
import com.mbox.app.repositories.UserNotification
import com.mbox.app.screens.FavoritesFragment
import com.mbox.app.screens.HomeFragment
import com.mbox.app.screens.LiveTvFragment
import com.mbox.app.screens.MoviesFragment
import com.mbox.app.screens.NoticesFragment
import com.mbox.app.screens.PlaylistsFragment
import com.mbox.app.screens.SearchFragment
import com.mbox.app.screens.SettingsFragment
import com.mbox.app.updates.UpdateManager
import com.mbox.app.utils.Constants
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    enum class Section {
        HOME, EXPLORE, VAULT, ME,
        LIVE_TV, MOVIES, PLAYLISTS, FAVORITES, NOTICES, SEARCH, SETTINGS
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: MBoxApplication
    private var currentSection: Section = Section.HOME
    private var lastPromptedUpdateKey: String? = null

    private var movieRequestRepository: MovieRequestRepository? = null
    private val pendingUserNotifications = ArrayDeque<UserNotification>()
    private val queuedUserNotificationIds = mutableSetOf<String>()
    private var showingUserNotification = false

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Permission granted or denied gracefully */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        if (app.authManager.currentUser() == null) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }

        app.userRepository.startObservingCurrentUser()
        app.contentRepository.startRealtimeSync()
        lifecycleScope.launch { app.userRepository.updateUserIpAndLocation() }

        setupNavigation()
        setupPushNotifications()
        observeUserAndAppStatus()
        observeMovieRequestNotifications()

        if (savedInstanceState == null) {
            val openTab = intent.getStringExtra("open_tab")
            val initial = if (openTab == "notices") Section.NOTICES else Section.HOME
            navigateToSection(initial)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentSection != Section.HOME) {
                    navigateToSection(Section.HOME)
                } else {
                    finish()
                }
            }
        })
    }

    private fun setupNavigation() {
        binding.navHome.setOnClickListener { navigateToSection(Section.HOME) }
        binding.navExplore.setOnClickListener { navigateToSection(Section.EXPLORE) }
        binding.navVault.setOnClickListener { navigateToSection(Section.VAULT) }
        binding.navMe.setOnClickListener { navigateToSection(Section.ME) }
        binding.bannerWarning.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
    }

    fun navigateToSection(section: Section) {
        currentSection = section
        val normalized = when (section) {
            Section.SEARCH -> Section.EXPLORE
            Section.FAVORITES -> Section.VAULT
            Section.SETTINGS -> Section.ME
            else -> section
        }
        val tag = "sec_${normalized.name}"
        val fm = supportFragmentManager
        val tx = fm.beginTransaction().setReorderingAllowed(true)

        fm.fragments.forEach { f ->
            if (f.tag != tag && !f.isHidden) {
                tx.hide(f)
            }
        }

        val existing = fm.findFragmentByTag(tag)
        if (existing != null) {
            tx.show(existing)
        } else {
            val fragment: Fragment = when (normalized) {
                Section.HOME -> HomeFragment()
                Section.EXPLORE -> SearchFragment()
                Section.VAULT -> FavoritesFragment()
                Section.ME -> SettingsFragment()
                Section.LIVE_TV -> LiveTvFragment()
                Section.MOVIES -> MoviesFragment()
                Section.PLAYLISTS -> PlaylistsFragment()
                Section.NOTICES -> NoticesFragment()
                else -> HomeFragment()
            }
            tx.add(R.id.fragmentContainer, fragment, tag)
        }
        tx.commitAllowingStateLoss()
        updateBottomPill(section)
    }

    private fun updateBottomPill(section: Section) {
        val tabs = listOf(
            Section.HOME to binding.navHome,
            Section.EXPLORE to binding.navExplore,
            Section.VAULT to binding.navVault,
            Section.ME to binding.navMe
        )
        val active = when (section) {
            Section.SEARCH -> Section.EXPLORE
            Section.FAVORITES, Section.PLAYLISTS -> Section.VAULT
            Section.SETTINGS, Section.NOTICES -> Section.ME
            else -> section
        }
        tabs.forEach { (tab, view) ->
            val selected = tab == active
            view.setBackgroundResource(if (selected) R.drawable.bg_nav_selected else 0)
            val icon = view.getChildAt(0) as? android.widget.ImageView
            val label = view.getChildAt(1) as? TextView
            val color = ContextCompat.getColor(
                this, if (selected) R.color.mbox_white else R.color.mbox_text_secondary
            )
            icon?.setColorFilter(color)
            label?.setTextColor(color)
        }
    }

    fun openLiveTvWithCategory(categoryId: String) {
        currentSection = Section.LIVE_TV
        val tag = "sec_${Section.LIVE_TV.name}"
        val fm = supportFragmentManager
        val tx = fm.beginTransaction().setReorderingAllowed(true)

        fm.fragments.forEach { f ->
            if (f.tag != tag && !f.isHidden) {
                tx.hide(f)
            }
        }

        val existing = fm.findFragmentByTag(tag) as? LiveTvFragment
        if (existing != null) {
            existing.selectCategory(categoryId)
            tx.show(existing)
        } else {
            val frag = LiveTvFragment().apply { selectCategory(categoryId) }
            tx.add(R.id.fragmentContainer, frag, tag)
        }
        tx.commitAllowingStateLoss()
        updateBottomPill(Section.LIVE_TV)
    }

    private fun setupPushNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        FirebaseMessaging.getInstance().subscribeToTopic(Constants.FCM_TOPIC_ALL)
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            if (!token.isNullOrBlank()) {
                app.userRepository.updateFcmToken(token)
            }
        }
    }

    private fun observeUserAndAppStatus() {

        lifecycleScope.launch {
            app.userRepository.isBanned.collect { banned ->
                if (banned) {
                    app.contentRepository.stopRealtimeSync()
                    val reason = app.userRepository.userProfile.value?.banReason?.ifBlank { null } ?: "Policy violation"
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle(getString(R.string.account_restricted_title))
                        .setMessage("Your M BOX account has been banned by an administrator.\n\nReason: $reason")
                        .setCancelable(false)
                        .setPositiveButton("OK") { _, _ ->
                            startActivity(
                                Intent(this@MainActivity, SplashActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                }
                            )
                            finish()
                        }
                        .show()
                }
            }
        }

        lifecycleScope.launch {
            app.userRepository.warnings.collect { warnings ->
                val active = warnings.filter { it.status != "resolved" }
                if (active.isNotEmpty()) {
                    binding.bannerWarning.visibility = View.VISIBLE
                    binding.tvBannerWarningText.text =
                        "Account Warning (${active.size}): ${active.first().reason}"
                    val latest = active.first()
                    if (latest.id.isNotBlank() && latest.id != app.cryptoPrefs.lastSeenWarningId) {
                        app.cryptoPrefs.lastSeenWarningId = latest.id
                        val noteLine = if (latest.adminNote.isNotBlank()) "\n\nNote: ${latest.adminNote}" else ""
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Account Warning (${active.size})")
                            .setMessage("You have received a warning from M BOX Admin:\n\nReason: ${latest.reason}$noteLine")
                            .setPositiveButton("View Profile") { _, _ ->
                                startActivity(Intent(this@MainActivity, ProfileActivity::class.java))
                            }
                            .setNegativeButton("Dismiss", null)
                            .show()
                    }
                } else {
                    binding.bannerWarning.visibility = View.GONE
                }
            }
        }

        lifecycleScope.launch {
            app.contentRepository.appConfig.collect { cfg ->
                if (cfg.maintenanceMode) {
                    startActivity(
                        Intent(this@MainActivity, SplashActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                    )
                    finish()
                    return@collect
                }
                val updateKey = "${cfg.latestVersionCode}_${cfg.latestVersion}_${cfg.forceUpdate}_${cfg.updateUrl}"
                if (UpdateManager.isUpdateAvailable(cfg) &&
                    (cfg.forceUpdate || cfg.optionalUpdate) &&
                    updateKey != lastPromptedUpdateKey
                ) {
                    lastPromptedUpdateKey = updateKey
                    UpdateManager.showUpdateDialog(this@MainActivity, cfg, lifecycleScope) {}
                }
            }
        }

        lifecycleScope.launch {
            app.contentRepository.notifications.collect { list ->
                val latest = list.firstOrNull() ?: return@collect
                if (latest.id.isBlank() || latest.id == app.cryptoPrefs.lastSeenNotifId) return@collect
                app.cryptoPrefs.lastSeenNotifId = latest.id
                showRealtimeLocalNotification(latest.title, latest.message)
            }
        }
    }

    /**
     * Personal notifications from user_notifications/{uid} (movie request
     * approved / rejected). Each unread one is shown once as a dialog, in
     * order, and marked read when dismissed. They also stay in Notices.
     */
    private fun observeMovieRequestNotifications() {
        val user = app.authManager.currentUser() ?: return
        val repository = MovieRequestRepository(app.firebaseDatabase)
        movieRequestRepository = repository
        repository.observeUserNotifications(user.uid) { notifications ->
            notifications
                .filter { !it.read && it.id.isNotBlank() && it.id !in queuedUserNotificationIds }
                .sortedBy { it.createdAt }
                .forEach { notification ->
                    queuedUserNotificationIds += notification.id
                    pendingUserNotifications.addLast(notification)
                }
            showNextUserNotification()
        }
    }

    private fun showNextUserNotification() {
        if (showingUserNotification || isFinishing || isDestroyed) return
        val notification = pendingUserNotifications.firstOrNull() ?: return
        val user = app.authManager.currentUser() ?: return
        showingUserNotification = true
        val movieLine = notification.movieTitle.takeIf { it.isNotBlank() }
            ?.takeIf { !notification.message.contains(it, ignoreCase = true) }
            ?.let { "\n\n🎬 $it" }
            .orEmpty()
        MaterialAlertDialogBuilder(this)
            .setTitle(notification.title.ifBlank { "M BOX Notification" })
            .setMessage(notification.message + movieLine)
            .setPositiveButton("OK", null)
            .setNegativeButton("View Notices") { _, _ ->
                navigateToSection(Section.NOTICES)
            }
            .setOnDismissListener {
                showingUserNotification = false
                pendingUserNotifications.removeFirstOrNull()
                movieRequestRepository?.markNotificationRead(user.uid, notification.id)
                showNextUserNotification()
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        showNextUserNotification()
    }

    override fun onDestroy() {
        movieRequestRepository?.stop()
        movieRequestRepository = null
        super.onDestroy()
    }

    private fun showRealtimeLocalNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val channelId = getString(R.string.notification_channel_general_id)
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("open_tab", "notices")
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            System.currentTimeMillis().toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(title.ifBlank { getString(R.string.app_name) })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(this)
            .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }
}
