package com.mbox.app.activities

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.messaging.FirebaseMessaging
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.databinding.ActivityMainBinding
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
import com.mbox.app.utils.ImageUtils
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    enum class Section {
        HOME, LIVE_TV, MOVIES, PLAYLISTS, FAVORITES, NOTICES, SEARCH, SETTINGS
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: MBoxApplication
    private var currentSection: Section = Section.HOME
    private var lastPromptedUpdateKey: String? = null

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

        if (savedInstanceState == null) {
            val openTab = intent.getStringExtra("open_tab")
            val initial = if (openTab == "notices") Section.NOTICES else Section.HOME
            navigateToSection(initial)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.drawerLayout.isDrawerOpen(GravityCompat.START) ->
                        binding.drawerLayout.closeDrawer(GravityCompat.START)
                    currentSection != Section.HOME ->
                        navigateToSection(Section.HOME)
                    else -> finish()
                }
            }
        })
    }

    private fun setupNavigation() {
        binding.btnMenu.setOnClickListener {
            binding.drawerLayout.openDrawer(GravityCompat.START)
        }
        binding.btnTopSearch.setOnClickListener {
            navigateToSection(Section.SEARCH)
        }
        binding.btnTopNotices.setOnClickListener {
            navigateToSection(Section.NOTICES)
        }
        binding.ivTopAvatar.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        binding.bannerWarning.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> navigateToSection(Section.HOME)
                R.id.nav_live_tv -> navigateToSection(Section.LIVE_TV)
                R.id.nav_movies -> navigateToSection(Section.MOVIES)
                R.id.nav_playlists -> navigateToSection(Section.PLAYLISTS)
                R.id.nav_favorites -> navigateToSection(Section.FAVORITES)
            }
            true
        }

        binding.navigationView.setNavigationItemSelectedListener { item ->
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            when (item.itemId) {
                R.id.drawer_home -> navigateToSection(Section.HOME)
                R.id.drawer_live_tv -> navigateToSection(Section.LIVE_TV)
                R.id.drawer_movies -> navigateToSection(Section.MOVIES)
                R.id.drawer_playlists -> navigateToSection(Section.PLAYLISTS)
                R.id.drawer_favorites -> navigateToSection(Section.FAVORITES)
                R.id.drawer_notices -> navigateToSection(Section.NOTICES)
                R.id.drawer_search -> navigateToSection(Section.SEARCH)
                R.id.drawer_settings -> navigateToSection(Section.SETTINGS)
            }
            true
        }
    }

    fun navigateToSection(section: Section) {
        currentSection = section
        val fragment: Fragment = when (section) {
            Section.HOME -> HomeFragment()
            Section.LIVE_TV -> LiveTvFragment()
            Section.MOVIES -> MoviesFragment()
            Section.PLAYLISTS -> PlaylistsFragment()
            Section.FAVORITES -> FavoritesFragment()
            Section.NOTICES -> NoticesFragment()
            Section.SEARCH -> SearchFragment()
            Section.SETTINGS -> SettingsFragment()
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()

        val bottomId = when (section) {
            Section.HOME -> R.id.nav_home
            Section.LIVE_TV -> R.id.nav_live_tv
            Section.MOVIES -> R.id.nav_movies
            Section.PLAYLISTS -> R.id.nav_playlists
            Section.FAVORITES -> R.id.nav_favorites
            else -> null
        }
        if (bottomId != null && binding.bottomNav.selectedItemId != bottomId) {
            binding.bottomNav.menu.findItem(bottomId)?.isChecked = true
        }

        val drawerId = when (section) {
            Section.HOME -> R.id.drawer_home
            Section.LIVE_TV -> R.id.drawer_live_tv
            Section.MOVIES -> R.id.drawer_movies
            Section.PLAYLISTS -> R.id.drawer_playlists
            Section.FAVORITES -> R.id.drawer_favorites
            Section.NOTICES -> R.id.drawer_notices
            Section.SEARCH -> R.id.drawer_search
            Section.SETTINGS -> R.id.drawer_settings
        }
        binding.navigationView.setCheckedItem(drawerId)
    }

    fun openLiveTvWithCategory(categoryId: String) {
        currentSection = Section.LIVE_TV
        val frag = LiveTvFragment().apply { selectCategory(categoryId) }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, frag)
            .commit()
        binding.bottomNav.menu.findItem(R.id.nav_live_tv)?.isChecked = true
        binding.navigationView.setCheckedItem(R.id.drawer_live_tv)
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
        val headerView = binding.navigationView.getHeaderView(0)
        val ivDrawerAvatar = headerView.findViewById<ImageView>(R.id.ivDrawerAvatar)
        val tvDrawerName = headerView.findViewById<TextView>(R.id.tvDrawerName)
        val tvDrawerUsername = headerView.findViewById<TextView>(R.id.tvDrawerUsername)

        lifecycleScope.launch {
            app.userRepository.userProfile.collect { profile ->
                if (profile == null) return@collect
                ImageUtils.loadAvatar(binding.ivTopAvatar, profile.photoBase64)
                ImageUtils.loadAvatar(ivDrawerAvatar, profile.photoBase64)
                tvDrawerName.text = profile.name
                tvDrawerUsername.text = "@${profile.username}"
            }
        }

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
