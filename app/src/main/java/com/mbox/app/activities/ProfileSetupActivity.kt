package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.ads.SmartLinkAdManager
import com.mbox.app.databinding.ActivityProfileSetupBinding
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileSetupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileSetupBinding
    private lateinit var app: MBoxApplication

    private var selectedPhotoBase64: String = ""
    private var usernameCheckJob: Job? = null
    private var lastCheckedUsername: String = ""
    private var lastUsernameAvailable: Boolean = false

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                ImageUtils.encodeUriToSafeBase64(this@ProfileSetupActivity, uri)
            }
            encoded.onSuccess { b64 ->
                selectedPhotoBase64 = b64
                ImageUtils.loadAvatar(binding.ivAvatarPreview, b64)
                binding.btnRemovePhoto.visibility = View.VISIBLE
                binding.tvSetupError.visibility = View.GONE
            }.onFailure { err ->
                showError(err.localizedMessage ?: "Failed to process selected image")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProfileSetupBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        val user = app.authManager.currentUser()
        if (user == null) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }

        // Prevent skipping mandatory onboarding via Back button
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })

        binding.etFullName.setText(user.displayName.orEmpty())
        binding.etEmailReadOnly.setText(user.email.orEmpty())

        binding.btnPickPhoto.setOnClickListener {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        binding.btnRemovePhoto.setOnClickListener {
            selectedPhotoBase64 = ""
            binding.ivAvatarPreview.setImageResource(R.drawable.ic_default_avatar)
            binding.btnRemovePhoto.visibility = View.GONE
        }

        binding.btnSwitchAccount.setOnClickListener {
            lifecycleScope.launch {
                app.authManager.signOut()
                app.userRepository.stopObserving()
                startActivity(Intent(this@ProfileSetupActivity, AuthActivity::class.java))
                finish()
            }
        }

        binding.etUsername.doAfterTextChanged { editable ->
            val raw = editable?.toString().orEmpty()
            val normalized = InputValidator.normalizeUsername(raw)
            lastCheckedUsername = ""
            lastUsernameAvailable = false
            usernameCheckJob?.cancel()

            if (normalized.isEmpty()) {
                binding.tvUsernameStatus.visibility = View.GONE
                return@doAfterTextChanged
            }

            val format = InputValidator.validateUsernameFormat(normalized)
            if (!format.isValid) {
                showUsernameStatus(format.errorMessage, isOk = false)
                return@doAfterTextChanged
            }

            showUsernameStatus("Checking availability…", isNeutral = true)
            usernameCheckJob = lifecycleScope.launch {
                delay(450L)
                val check = app.userRepository.checkUsernameAvailability(normalized)
                if (InputValidator.normalizeUsername(binding.etUsername.text?.toString().orEmpty()) == normalized) {
                    lastCheckedUsername = normalized
                    lastUsernameAvailable = check.valid && check.available
                    showUsernameStatus(check.message, isOk = lastUsernameAvailable)
                }
            }
        }

        binding.btnCompleteProfile.setOnClickListener {
            submitProfile()
        }
    }

    private fun submitProfile() {
        val fullName = binding.etFullName.text?.toString().orEmpty()
        val username = InputValidator.normalizeUsername(binding.etUsername.text?.toString().orEmpty())

        val nameCheck = InputValidator.validateFullName(fullName)
        if (!nameCheck.isValid) {
            binding.tilFullName.error = nameCheck.errorMessage
            return
        }
        binding.tilFullName.error = null

        val formatCheck = InputValidator.validateUsernameFormat(username)
        if (!formatCheck.isValid) {
            showUsernameStatus(formatCheck.errorMessage, isOk = false)
            return
        }

        setLoading(true)
        binding.tvSetupError.visibility = View.GONE

        lifecycleScope.launch {
            // Re-check availability right before submission
            val liveCheck = app.userRepository.checkUsernameAvailability(username)
            if (!liveCheck.valid || !liveCheck.available) {
                setLoading(false)
                showUsernameStatus(liveCheck.message, isOk = false)
                return@launch
            }

            val result = app.userRepository.completeUserProfile(fullName, username, selectedPhotoBase64)
            result.onSuccess {
                val (_, adsConfig) = app.contentRepository.fetchStartupConfigs()
                if (SmartLinkAdManager.shouldShowStartupAd(adsConfig)) {
                    startActivity(SmartLinkAdManager.createLaunchIntent(this@ProfileSetupActivity, adsConfig))
                } else {
                    startActivity(Intent(this@ProfileSetupActivity, MainActivity::class.java))
                }
                finish()
            }.onFailure { err ->
                setLoading(false)
                val msg = err.localizedMessage ?: "Failed to save profile"
                if (msg.contains("Taken", ignoreCase = true)) {
                    showUsernameStatus(getString(R.string.username_taken), isOk = false)
                } else {
                    showError(msg)
                }
            }
        }
    }

    private fun showUsernameStatus(message: String, isOk: Boolean = false, isNeutral: Boolean = false) {
        binding.tvUsernameStatus.visibility = View.VISIBLE
        binding.tvUsernameStatus.text = message
        val colorRes = when {
            isNeutral -> R.color.mbox_text_secondary
            isOk -> R.color.mbox_success
            else -> R.color.mbox_danger
        }
        binding.tvUsernameStatus.setTextColor(ContextCompat.getColor(this, colorRes))
    }

    private fun showError(msg: String) {
        binding.tvSetupError.visibility = View.VISIBLE
        binding.tvSetupError.text = msg
    }

    private fun setLoading(loading: Boolean) {
        binding.btnCompleteProfile.isEnabled = !loading
        binding.progressSetup.visibility = if (loading) View.VISIBLE else View.GONE
    }
}
