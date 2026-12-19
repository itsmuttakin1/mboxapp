package com.mbox.app.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class CryptoPrefs(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private fun createEncryptedPrefs(appContext: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback only if Keystore throws OEM-specific hardware exception
            appContext.getSharedPreferences(PREFS_FILE_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    var preferredQuality: String
        get() = prefs.getString(KEY_PREFERRED_QUALITY, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_PREFERRED_QUALITY, value).apply()

    var autoReconnect: Boolean
        get() = prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_RECONNECT, value).apply()

    var preferredAudioLanguage: String
        get() = prefs.getString(KEY_AUDIO_LANG, "") ?: ""
        set(value) = prefs.edit().putString(KEY_AUDIO_LANG, value).apply()

    var subtitlesEnabled: Boolean
        get() = prefs.getBoolean(KEY_SUBTITLES_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SUBTITLES_ENABLED, value).apply()

    var recentChannelsJson: String
        get() = prefs.getString(KEY_RECENT_CHANNELS, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_RECENT_CHANNELS, value).apply()

    var recentMoviesJson: String
        get() = prefs.getString(KEY_RECENT_MOVIES, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_RECENT_MOVIES, value).apply()

    var localPlaylistsJson: String
        get() = prefs.getString(KEY_LOCAL_PLAYLISTS, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_LOCAL_PLAYLISTS, value).apply()

    var notificationHistoryJson: String
        get() = prefs.getString(KEY_NOTIF_HISTORY, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_NOTIF_HISTORY, value).apply()

    var lastSeenNotifId: String
        get() = prefs.getString(KEY_LAST_SEEN_NOTIF_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SEEN_NOTIF_ID, value).apply()

    var lastSeenWarningId: String
        get() = prefs.getString(KEY_LAST_SEEN_WARNING_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SEEN_WARNING_ID, value).apply()

    fun saveWatchPosition(movieId: String, positionMs: Long, durationMs: Long) {
        prefs.edit()
            .putLong("wp_pos_$movieId", positionMs)
            .putLong("wp_dur_$movieId", durationMs)
            .apply()
    }

    fun getWatchPosition(movieId: String): Pair<Long, Long> {
        val pos = prefs.getLong("wp_pos_$movieId", 0L)
        val dur = prefs.getLong("wp_dur_$movieId", 0L)
        return pos to dur
    }

    var downloadsJson: String
        get() = prefs.getString(KEY_DOWNLOADS, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_DOWNLOADS, value).apply()

    var downloadMasterKeyB64: String
        get() = prefs.getString(KEY_DOWNLOAD_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DOWNLOAD_KEY, value).apply()

    var remindersJson: String
        get() = prefs.getString(KEY_REMINDERS, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_REMINDERS, value).apply()

    var searchHistoryJson: String
        get() = prefs.getString(KEY_SEARCH_HISTORY, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_SEARCH_HISTORY, value).apply()

    fun clearSessionCache() {
        prefs.edit()
            .remove(KEY_RECENT_CHANNELS)
            .remove(KEY_RECENT_MOVIES)
            .apply()
    }

    companion object {
        private const val PREFS_FILE = "mbox_secure_prefs"
        private const val PREFS_FILE_FALLBACK = "mbox_prefs_fallback"
        private const val KEY_PREFERRED_QUALITY = "preferred_quality"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_AUDIO_LANG = "preferred_audio_lang"
        private const val KEY_SUBTITLES_ENABLED = "subtitles_enabled"
        private const val KEY_RECENT_CHANNELS = "recent_channels"
        private const val KEY_RECENT_MOVIES = "recent_movies"
        private const val KEY_LOCAL_PLAYLISTS = "local_playlists"
        private const val KEY_NOTIF_HISTORY = "notification_history"
        private const val KEY_LAST_SEEN_NOTIF_ID = "last_seen_notif_id"
        private const val KEY_LAST_SEEN_WARNING_ID = "last_seen_warning_id"
        private const val KEY_DOWNLOADS = "offline_downloads"
        private const val KEY_DOWNLOAD_KEY = "offline_download_master_key"
        private const val KEY_REMINDERS = "release_reminders"
        private const val KEY_SEARCH_HISTORY = "search_history"
    }
}
