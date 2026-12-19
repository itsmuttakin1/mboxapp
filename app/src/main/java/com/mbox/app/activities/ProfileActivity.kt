package com.mbox.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.ads.SmartLinkAdManager
import com.mbox.app.databinding.ActivityProfileBinding
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.ImageUtils
import com.mbox.app.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding
    private lateinit var app: MBoxApplication

    private var currentUsername: String = ""
    private var pendingPhotoBase64: String? = null
    private var removePhotoRequested: Boolean = false
    private var usernameCheckJob: Job? = null

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                ImageUtils.encodeUriToSafeBase64(this@ProfileActivity, uri)
            }
            encoded.onSuccess { b64 ->
                pendingPhotoBase64 = b64
                removePhotoRequested = false
                ImageUtils.loadAvatar(binding.ivProfileAvatar, b64)
            }.onFailure { err ->
                Toast.makeText(this@ProfileActivity, err.localizedMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = application as MBoxApplication

        binding.btnBack.setOnClickListener { finish() }

        binding.btnChangeAvatar.setOnClickListener {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        binding.btnRemoveAvatar.setOnClickListener {
            pendingPhotoBase64 = ""
            removePhotoRequested = true
            binding.ivProfileAvatar.setImageResource(R.drawable.ic_default_avatar)
        }

        binding.etProfileUsername.doAfterTextChanged { editable ->
            val candidate = InputValidator.normalizeUsername(editable?.toString().orEmpty())
            usernameCheckJob?.cancel()
            if (candidate.isEmpty() || candidate == currentUsername) {
                binding.tvProfileUsernameCheck.visibility = View.GONE
                return@doAfterTextChanged
            }
            val fmt = InputValidator.validateUsernameFormat(candidate)
            if (!fmt.isValid) {
                showUsernameCheck(fmt.errorMessage, isOk = false)
                return@doAfterTextChanged
            }
            showUsernameCheck("Checking availability…", isNeutral = true)
            usernameCheckJob = lifecycleScope.launch {
                delay(450L)
                val res = app.userRepository.checkUsernameAvailability(candidate)
                if (InputValidator.normalizeUsername(binding.etProfileUsername.text?.toString().orEmpty()) == candidate) {
                    showUsernameCheck(res.message, isOk = res.valid && res.available)
                }
            }
        }

        binding.btnSaveProfile.setOnClickListener { saveChanges() }
        binding.btnSignOut.setOnClickListener { signOutAndGoAuth() }
        binding.btnSwitchGoogleAccount.setOnClickListener { signOutAndGoAuth() }

        observeProfile()
    }

    private fun observeProfile() {
        app.userRepository.startObservingCurrentUser()
        lifecycleScope.launch {
            app.userRepository.userProfile.collect { profile ->
                if (profile == null) return@collect
                currentUsername = profile.username
                if (binding.etProfileName.text.isNullOrBlank()) {
                    binding.etProfileName.setText(profile.name)
                }
                if (binding.etProfileUsername.text.isNullOrBlank()) {
                    binding.etProfileUsername.setText(profile.username)
                }
                binding.etProfileEmail.setText(profile.email)
                if (pendingPhotoBase64 == null && !removePhotoRequested) {
                    ImageUtils.loadAvatar(binding.ivProfileAvatar, profile.photoBase64)
                }
                binding.tvCreatedAt.text = "Member since ${TimeUtils.formatDateShort(profile.createdAt)}"
                binding.tvProfileStatusBadge.text = if (profile.isBanned) "Status: Banned" else "Status: Active"
                binding.tvProfileStatusBadge.setTextColor(
                    ContextCompat.getColor(
                        this@ProfileActivity,
                        if (profile.isBanned) R.color.mbox_danger else R.color.mbox_success
                    )
                )
            }
        }

        lifecycleScope.launch {
            app.userRepository.warnings.collect { warnings ->
                if (warnings.isEmpty()) {
                    binding.tvWarningsSummary.text = "No warnings on your account."
                } else {
                    binding.tvWarningsSummary.text = warnings.joinToString("\n\n") { w ->
                        val statusTag = if (w.status == "resolved") "[Resolved]" else "[Active]"
                        "$statusTag ${w.reason} (${TimeUtils.formatDateShort(w.createdAt)})" +
                            if (w.adminNote.isNotBlank()) "\nNote: ${w.adminNote}" else ""
                    }
                }
            }
        }
    }

    private fun saveChanges() {
        val name = binding.etProfileName.text?.toString().orEmpty()
        val username = InputValidator.normalizeUsername(binding.etProfileUsername.text?.toString().orEmpty())
        binding.progressProfile.visibility = View.VISIBLE
        binding.btnSaveProfile.isEnabled = false

        lifecycleScope.launch {
            val res = app.userRepository.updateUserProfile(
                fullName = name,
                username = username,
                photoBase64 = pendingPhotoBase64,
                removePhoto = removePhotoRequested
            )
            binding.progressProfile.visibility = View.GONE
            binding.btnSaveProfile.isEnabled = true
            res.onSuccess {
                pendingPhotoBase64 = null
                removePhotoRequested = false
                Toast.makeText(this@ProfileActivity, "Profile updated", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    this@ProfileActivity,
                    err.localizedMessage ?: "Failed to update profile",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun signOutAndGoAuth() {
        lifecycleScope.launch {
            app.presenceManager.goOffline(app.authManager.currentUser()?.uid)
            app.userRepository.stopObserving()
            app.contentRepository.stopRealtimeSync()
            app.cryptoPrefs.clearSessionCache()
            app.authManager.signOut()
            SmartLinkAdManager.resetSessionFlag()
            val intent = Intent(this@ProfileActivity, AuthActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
            finish()
        }
    }

    private fun showUsernameCheck(message: String, isOk: Boolean = false, isNeutral: Boolean = false) {
        binding.tvProfileUsernameCheck.visibility = View.VISIBLE
        binding.tvProfileUsernameCheck.text = message
        val colorRes = when {
            isNeutral -> R.color.mbox_text_secondary
            isOk -> R.color.mbox_success
            else -> R.color.mbox_danger
        }
        binding.tvProfileUsernameCheck.setTextColor(ContextCompat.getColor(this, colorRes))
    }
}
