package com.mbox.app.repositories

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.tasks.await

/**
 * Movie / Anime / Series requests.
 *
 * Shared Firebase Realtime Database schema (also used by the admin panel):
 *  - movie_requests/{pushId}: title, type ("movie"|"anime"|"series"), uid,
 *    userName, userEmail, status ("pending"|"approved"|"rejected"),
 *    createdAt, updatedAt (epoch ms), adminNote (optional)
 *  - user_notifications/{uid}/{pushId}: title, message,
 *    type ("movie_request_approved"|"movie_request_rejected"), requestId,
 *    movieTitle, createdAt (epoch ms), read (boolean)
 */
data class MovieRequest(
    val id: String = "",
    val title: String = "",
    val type: String = "movie",
    val uid: String = "",
    val userName: String = "",
    val userEmail: String = "",
    val status: String = "pending",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val adminNote: String = ""
)

data class UserNotification(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val type: String = "",
    val requestId: String = "",
    val movieTitle: String = "",
    val createdAt: Long = 0L,
    val read: Boolean = false
)

class MovieRequestRepository(private val database: FirebaseDatabase) {

    private val listeners = mutableListOf<Pair<Query, ValueEventListener>>()

    /** Realtime list of the signed-in user's own requests, newest first. */
    fun observeMyRequests(uid: String, onUpdate: (List<MovieRequest>) -> Unit) {
        if (uid.isBlank()) {
            onUpdate(emptyList())
            return
        }
        val query = database.getReference("movie_requests")
            .orderByChild("uid")
            .equalTo(uid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val requests = snapshot.children.map { parseRequest(it) }
                    .sortedByDescending { it.createdAt }
                onUpdate(requests)
            }

            override fun onCancelled(error: DatabaseError) {
                // Rules not published yet or offline: show an empty list instead of crashing.
                onUpdate(emptyList())
            }
        }
        query.addValueEventListener(listener)
        listeners += query to listener
    }

    /** Realtime list of the signed-in user's notifications, newest first. */
    fun observeUserNotifications(uid: String, onUpdate: (List<UserNotification>) -> Unit) {
        if (uid.isBlank()) {
            onUpdate(emptyList())
            return
        }
        val ref = database.getReference("user_notifications/$uid")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val notifications = snapshot.children.map { parseNotification(it) }
                    .sortedByDescending { it.createdAt }
                onUpdate(notifications)
            }

            override fun onCancelled(error: DatabaseError) {
                onUpdate(emptyList())
            }
        }
        ref.addValueEventListener(listener)
        listeners += ref to listener
    }

    /**
     * Submits a new request with status "pending".
     * Returns failure with a user-facing message for empty titles and for a
     * duplicate pending request with the same title from the same user.
     */
    suspend fun submitRequest(
        uid: String,
        userName: String,
        userEmail: String,
        title: String,
        type: String
    ): Result<Unit> {
        val cleanTitle = title.trim().replace(Regex("\\s+"), " ")
        if (cleanTitle.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter a movie or anime name."))
        }
        if (uid.isBlank()) {
            return Result.failure(IllegalStateException("Please log in first to request a movie."))
        }
        val cleanType = when (type.lowercase()) {
            "anime" -> "anime"
            "series" -> "series"
            else -> "movie"
        }
        return try {
            val existing = database.getReference("movie_requests")
                .orderByChild("uid")
                .equalTo(uid)
                .get()
                .await()
            val duplicate = existing.children
                .map { parseRequest(it) }
                .any {
                    it.status.equals("pending", ignoreCase = true) &&
                        normalizeTitle(it.title) == normalizeTitle(cleanTitle)
                }
            if (duplicate) {
                return Result.failure(
                    IllegalStateException("You already have a pending request for \"$cleanTitle\".")
                )
            }
            val now = System.currentTimeMillis()
            val ref = database.getReference("movie_requests").push()
            ref.setValue(
                mapOf(
                    "title" to cleanTitle,
                    "type" to cleanType,
                    "uid" to uid,
                    "userName" to userName,
                    "userEmail" to userEmail,
                    "status" to "pending",
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun markNotificationRead(uid: String, notificationId: String) {
        if (uid.isBlank() || notificationId.isBlank()) return
        database.getReference("user_notifications/$uid/$notificationId/read").setValue(true)
    }

    fun stop() {
        listeners.forEach { (query, listener) -> query.removeEventListener(listener) }
        listeners.clear()
    }

    private fun normalizeTitle(title: String): String =
        title.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun parseRequest(snapshot: DataSnapshot): MovieRequest = MovieRequest(
        id = snapshot.key.orEmpty(),
        title = snapshot.child("title").getValue(String::class.java).orEmpty(),
        type = snapshot.child("type").getValue(String::class.java).orEmpty().ifBlank { "movie" },
        uid = snapshot.child("uid").getValue(String::class.java).orEmpty(),
        userName = snapshot.child("userName").getValue(String::class.java).orEmpty(),
        userEmail = snapshot.child("userEmail").getValue(String::class.java).orEmpty(),
        status = snapshot.child("status").getValue(String::class.java).orEmpty().ifBlank { "pending" },
        createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: 0L,
        updatedAt = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L,
        adminNote = snapshot.child("adminNote").getValue(String::class.java).orEmpty()
    )

    private fun parseNotification(snapshot: DataSnapshot): UserNotification = UserNotification(
        id = snapshot.key.orEmpty(),
        title = snapshot.child("title").getValue(String::class.java).orEmpty(),
        message = snapshot.child("message").getValue(String::class.java).orEmpty(),
        type = snapshot.child("type").getValue(String::class.java).orEmpty(),
        requestId = snapshot.child("requestId").getValue(String::class.java).orEmpty(),
        movieTitle = snapshot.child("movieTitle").getValue(String::class.java).orEmpty(),
        createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: 0L,
        read = snapshot.child("read").getValue(Boolean::class.java) ?: false
    )
}
