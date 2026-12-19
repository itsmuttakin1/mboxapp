package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.ads.SmartLinkAdManager
import com.mbox.app.databinding.ActivitySplashBinding
import com.mbox.app.models.AdsConfig
import com.mbox.app.models.AppConfig
import com.mbox.app.security.IntegrityVerifier
import com.mbox.app.updates.UpdateManager
import com.mbox.app.utils.TimeUtils
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private lateinit var app: MBoxApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        app = application as MBoxApplication
        if (!IntegrityVerifier.isExpectedPackage(this)) {
            showBlocked(
                title = "App Integrity Error",
                message = "This build has an unrecognized package signature.",
                primaryLabel = "Exit",
                secondaryLabel = null,
                onPrimary = { finishAffinity() },
                onSecondary = null
            )
            return
        }

        bootstrapStartup()
    }

    private fun bootstrapStartup() {
        binding.progressBar.visibility = View.VISIBLE
        binding.cardBlocked.visibility = View.GONE

        lifecycleScope.launch {
            val (appConfig, adsConfig) = app.contentRepository.fetchStartupConfigs()

            if (appConfig.maintenanceMode) {
                showBlocked(
                    title = getString(R.string.maintenance_title),
                    message = appConfig.maintenanceMessage.ifBlank {
                        "M BOX is currently undergoing scheduled maintenance."
                    },
                    primaryLabel = "Retry",
                    secondaryLabel = "Exit",
                    onPrimary = { bootstrapStartup() },
                    onSecondary = { finishAffinity() }
                )
                return@launch
            }

            val currentUser = app.authManager.currentUser()
            if (currentUser == null) {
                startActivity(Intent(this@SplashActivity, AuthActivity::class.java))
                finish()
                return@launch
            }

            val profile = app.userRepository.fetchUserProfileOnce()
            val isBanned = app.userRepository.isBanned.value || (profile?.isBanned == true)
            if (isBanned) {
                val reason = profile?.banReason?.ifBlank { null } ?: "Policy violation"
                val bannedOn = if ((profile?.bannedAt ?: 0L) > 0L) {
                    "\nDate: ${TimeUtils.formatDateTime(profile!!.bannedAt)}"
                } else ""
                showBlocked(
                    title = getString(R.string.account_restricted_title),
                    message = "Your M BOX account has been restricted from accessing streaming services.\n\nReason: $reason$bannedOn",
                    primaryLabel = getString(R.string.switch_account),
                    secondaryLabel = getString(R.string.sign_out),
                    onPrimary = {
                        lifecycleScope.launch {
                            app.authManager.signOut()
                            app.userRepository.stopObserving()
                            startActivity(Intent(this@SplashActivity, AuthActivity::class.java))
                            finish()
                        }
                    },
                    onSecondary = {
                        lifecycleScope.launch {
                            app.authManager.signOut()
                            app.userRepository.stopObserving()
                            startActivity(Intent(this@SplashActivity, AuthActivity::class.java))
                            finish()
                        }
                    }
                )
                return@launch
            }

            if (profile == null || !profile.isComplete) {
                startActivity(Intent(this@SplashActivity, ProfileSetupActivity::class.java))
                finish()
                return@launch
            }

            proceedWithUpdateAndAds(appConfig, adsConfig)
        }
    }

    private fun proceedWithUpdateAndAds(appConfig: AppConfig, adsConfig: AdsConfig) {
        if (appConfig.forceUpdate && UpdateManager.isUpdateAvailable(appConfig)) {
            UpdateManager.showUpdateDialog(this, appConfig, lifecycleScope) {
                // Force update never skips unless user updates
            }
            return
        }

        if (SmartLinkAdManager.shouldShowStartupAd(adsConfig)) {
            startActivity(SmartLinkAdManager.createLaunchIntent(this, adsConfig))
        } else {
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }

    private fun showBlocked(
        title: String,
        message: String,
        primaryLabel: String,
        secondaryLabel: String?,
        onPrimary: () -> Unit,
        onSecondary: (() -> Unit)?
    ) {
        binding.progressBar.visibility = View.GONE
        binding.cardBlocked.visibility = View.VISIBLE
        binding.tvBlockedTitle.text = title
        binding.tvBlockedMessage.text = message
        binding.btnBlockedPrimary.text = primaryLabel
        binding.btnBlockedPrimary.setOnClickListener { onPrimary() }

        if (secondaryLabel != null && onSecondary != null) {
            binding.btnBlockedSecondary.visibility = View.VISIBLE
            binding.btnBlockedSecondary.text = secondaryLabel
            binding.btnBlockedSecondary.setOnClickListener { onSecondary() }
        } else {
            binding.btnBlockedSecondary.visibility = View.GONE
        }
    }
}
