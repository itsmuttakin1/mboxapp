package com.mbox.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.functions.FirebaseFunctions
import com.mbox.app.firebase.AppCheckInstaller
import com.mbox.app.firebase.FirebaseAuthManager
import com.mbox.app.firebase.PresenceManager
import com.mbox.app.repositories.ContentRepository
import com.mbox.app.repositories.UserRepository
import com.mbox.app.security.CryptoPrefs
import com.mbox.app.security.IntegrityVerifier
import com.mbox.app.security.SecretVault
import com.mbox.app.utils.NetworkMonitor

class MBoxApplication : Application() {

    lateinit var cryptoPrefs: CryptoPrefs
        private set
    lateinit var networkMonitor: NetworkMonitor
        private set
    lateinit var firebaseDatabase: FirebaseDatabase
        private set
    lateinit var firebaseAuth: FirebaseAuth
        private set
    lateinit var firebaseFunctions: FirebaseFunctions
        private set
    lateinit var authManager: FirebaseAuthManager
        private set
    lateinit var presenceManager: PresenceManager
        private set
    lateinit var userRepository: UserRepository
        private set
    lateinit var contentRepository: ContentRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        FirebaseApp.initializeApp(this)
        AppCheckInstaller.install()

        firebaseDatabase = FirebaseDatabase.getInstance(SecretVault.firebaseDbUrl()).apply {
            try {
                setPersistenceEnabled(true)
            } catch (_: Exception) {
                // Already initialized in same process
            }
        }
        firebaseAuth = FirebaseAuth.getInstance()
        firebaseFunctions = FirebaseFunctions.getInstance(SecretVault.functionsRegion())

        cryptoPrefs = CryptoPrefs(this)
        networkMonitor = NetworkMonitor(this)
        authManager = FirebaseAuthManager(this, firebaseAuth)
        presenceManager = PresenceManager(firebaseDatabase, firebaseAuth)
        userRepository = UserRepository(firebaseDatabase, firebaseAuth, firebaseFunctions, cryptoPrefs)
        contentRepository = ContentRepository(firebaseDatabase, cryptoPrefs)

        presenceManager.registerLifecycle()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val general = NotificationChannel(
                getString(R.string.notification_channel_general_id),
                getString(R.string.notification_channel_general_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "New movies, live channels, and M BOX announcements"
            }
            val warnings = NotificationChannel(
                getString(R.string.notification_channel_warnings_id),
                getString(R.string.notification_channel_warnings_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Important account warnings and policy notices"
            }
            nm.createNotificationChannel(general)
            nm.createNotificationChannel(warnings)
        }
    }

    companion object {
        lateinit var instance: MBoxApplication
            private set
    }
}
