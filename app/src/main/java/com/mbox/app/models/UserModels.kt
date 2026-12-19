package com.mbox.app.models

import com.google.firebase.database.IgnoreExtraProperties

@IgnoreExtraProperties
data class UserPresence(
    val state: String = "offline",
    val lastChanged: Long = 0L
)

@IgnoreExtraProperties
data class WatchProgress(
    val movieId: String = "",
    val title: String = "",
    val posterUrl: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L
) {
    fun progressPercent(): Int {
        if (durationMs <= 0L) return 0
        return ((positionMs * 100L) / durationMs).toInt().coerceIn(0, 100)
    }
}

@IgnoreExtraProperties
data class UserProfile(
    val uid: String = "",
    val name: String = "",
    val username: String = "",
    val email: String = "",
    val photoBase64: String = "",
    val profileCompleted: Boolean = false,
    val accountStatus: String = "active", // active | banned
    val banReason: String = "",
    val bannedAt: Long = 0L,
    val bannedBy: String = "",
    val warningCount: Int = 0,
    val createdAt: Long = 0L,
    val lastSeen: Long = 0L,
    val presence: UserPresence = UserPresence(),
    val fcmToken: String = "",
    val favoriteChannels: Map<String, Boolean> = emptyMap(),
    val favoriteMovies: Map<String, Boolean> = emptyMap(),
    val watchProgress: Map<String, WatchProgress> = emptyMap()
) {
    val isBanned: Boolean
        get() = accountStatus.equals("banned", ignoreCase = true)

    val isComplete: Boolean
        get() = profileCompleted && name.isNotBlank() && username.isNotBlank()
}

@IgnoreExtraProperties
data class UserWarning(
    val id: String = "",
    val reason: String = "",
    val adminNote: String = "",
    val issuedBy: String = "",
    val status: String = "active", // active | resolved
    val createdAt: Long = 0L,
    val resolvedAt: Long = 0L
)

@IgnoreExtraProperties
data class AppNotificationItem(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val imageUrl: String = "",
    val actionType: String = "",
    val actionTarget: String = "",
    val sentAt: Long = 0L
)
