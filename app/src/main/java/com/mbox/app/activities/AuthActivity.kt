package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.ads.SmartLinkAdManager
import com.mbox.app.databinding.ActivityAuthBinding
import com.mbox.app.firebase.GoogleSignInResult
import kotlinx.coroutines.launch

class AuthActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAuthBinding
    private lateinit var app: MBoxApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAuthBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        binding.btnGoogleSignIn.setOnClickListener {
            launchGoogleAccountChooser()
        }
    }

    private fun launchGoogleAccountChooser() {
        setLoading(true)
        binding.tvAuthError.visibility = View.GONE

        lifecycleScope.launch {
            when (val res = app.authManager.signInWithGoogle(this@AuthActivity, forceAccountChooser = true)) {
                is GoogleSignInResult.Success -> {
                    routeSignedInUser()
                }
                GoogleSignInResult.Cancelled -> {
                    setLoading(false)
                    showError("Sign-in cancelled. Select a Google account when you are ready.")
                }
                GoogleSignInResult.NoAccountsAvailable -> {
                    setLoading(false)
                    showError("No Google account found on this device. Add a Google account in Android Settings and try again.")
                }
                is GoogleSignInResult.Error -> {
                    setLoading(false)
                    showError(res.message)
                }
            }
        }
    }

    private suspend fun routeSignedInUser() {
        val profile = app.userRepository.fetchUserProfileOnce()
        val isBanned = app.userRepository.isBanned.value || (profile?.isBanned == true)
        if (isBanned) {
            setLoading(false)
            app.authManager.signOut()
            val reason = profile?.banReason?.ifBlank { null } ?: "Policy violation"
            showError("Account Restricted: This account has been suspended ($reason). Please sign in with a different account.")
            return
        }

        if (profile == null || !profile.isComplete) {
            startActivity(Intent(this, ProfileSetupActivity::class.java))
            finish()
            return
        }

        val (_, adsConfig) = app.contentRepository.fetchStartupConfigs()
        if (SmartLinkAdManager.shouldShowStartupAd(adsConfig)) {
            startActivity(SmartLinkAdManager.createLaunchIntent(this, adsConfig))
        } else {
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }

    private fun setLoading(loading: Boolean) {
        binding.btnGoogleSignIn.isEnabled = !loading
        binding.progressAuth.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun showError(msg: String) {
        binding.tvAuthError.visibility = View.VISIBLE
        binding.tvAuthError.text = msg
    }
}
