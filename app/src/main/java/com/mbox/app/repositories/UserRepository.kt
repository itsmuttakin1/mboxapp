package com.mbox.app.repositories

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.mbox.app.models.UserProfile
import com.mbox.app.models.UserWarning
import com.mbox.app.models.WatchProgress
import com.mbox.app.security.CryptoPrefs
import com.mbox.app.security.InputValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

data class UsernameCheckResult(
    val valid: Boolean,
    val available: Boolean,
    val message: String
)

class UserRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth,
    private val functions: FirebaseFunctions,
    private val cryptoPrefs: CryptoPrefs
) {

    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private val _warnings = MutableStateFlow<List<UserWarning>>(emptyList())
    val warnings: StateFlow<List<UserWarning>> = _warnings.asStateFlow()

    private val _isBanned = MutableStateFlow(false)
    val isBanned: StateFlow<Boolean> = _isBanned.asStateFlow()

    private var currentUid: String? = null
    private var profileListener: ValueEventListener? = null
    private var warningsListener: ValueEventListener? = null
    private var bannedListener: ValueEventListener? = null

    fun startObservingCurrentUser() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            stopObserving()
            return
        }
        if (uid == currentUid && profileListener != null) return
        stopObserving()
        currentUid = uid

        val userRef = database.getReference("users/$uid")
        val pListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val profile = snapshot.getValue(UserProfile::class.java)
                _userProfile.value = profile
                if (profile?.isBanned == true) {
                    _isBanned.value = true
                }
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        profileListener = pListener
        userRef.addValueEventListener(pListener)

        val banRef = database.getReference("banned_users/$uid")
        val bListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val bannedFlag = snapshot.exists()
                _isBanned.value = bannedFlag || (_userProfile.value?.isBanned == true)
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        bannedListener = bListener
        banRef.addValueEventListener(bListener)

        val warnRef = database.getReference("warnings/$uid")
        val wListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = snapshot.children.mapNotNull { child ->
                    child.getValue(UserWarning::class.java)?.copy(id = child.key.orEmpty())
                }.sortedByDescending { it.createdAt }
                _warnings.value = list
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        warningsListener = wListener
        warnRef.addValueEventListener(wListener)
    }

    fun stopObserving() {
        currentUid?.let { uid ->
            profileListener?.let { database.getReference("users/$uid").removeEventListener(it) }
            bannedListener?.let { database.getReference("banned_users/$uid").removeEventListener(it) }
            warningsListener?.let { database.getReference("warnings/$uid").removeEventListener(it) }
        }
        profileListener = null
        bannedListener = null
        warningsListener = null
        currentUid = null
        _userProfile.value = null
        _warnings.value = emptyList()
        _isBanned.value = false
    }

    suspend fun fetchUserProfileOnce(): UserProfile? {
        val uid = auth.currentUser?.uid ?: return null
        return try {
            val snap = database.getReference("users/$uid").get().await()
            val profile = snap.getValue(UserProfile::class.java)
            _userProfile.value = profile
            val banSnap = database.getReference("banned_users/$uid").get().await()
            _isBanned.value = banSnap.exists() || (profile?.isBanned == true)
            profile
        } catch (_: Exception) {
            null
        }
    }

    suspend fun checkUsernameAvailability(rawUsername: String): UsernameCheckResult {
        val format = InputValidator.validateUsernameFormat(rawUsername)
        if (!format.isValid) {
            return UsernameCheckResult(valid = false, available = false, message = format.errorMessage)
        }
        val normalized = InputValidator.normalizeUsername(rawUsername)
        val uid = auth.currentUser?.uid
        return try {
            val result = functions
                .getHttpsCallable("checkUsernameAvailability")
                .call(mapOf("username" to normalized))
                .await()
            @Suppress("UNCHECKED_CAST")
            val data = result.getData() as? Map<String, Any?> ?: emptyMap()
            val available = data["available"] as? Boolean ?: false
            val valid = data["valid"] as? Boolean ?: true
            val message = data["message"] as? String
                ?: if (available) "Username Available" else "Username Already Taken"
            UsernameCheckResult(valid = valid, available = available, message = message)
        } catch (e: Exception) {
            if (isFunctionsUnavailable(e)) {
                return checkUsernameViaRtdb(normalized, uid)
            }
            UsernameCheckResult(
                valid = false,
                available = false,
                message = e.localizedMessage ?: "Unable to verify username right now"
            )
        }
    }

    private suspend fun checkUsernameViaRtdb(normalized: String, currentUid: String?): UsernameCheckResult {
        return try {
            val snap = database.getReference("usernames/$normalized").get().await()
            val ownerUid = snap.getValue(String::class.java)
            val available = ownerUid.isNullOrBlank() || (currentUid != null && ownerUid == currentUid)
            UsernameCheckResult(
                valid = true,
                available = available,
                message = if (available) "Username Available" else "Username Already Taken"
            )
        } catch (e: Exception) {
            UsernameCheckResult(
                valid = false,
                available = false,
                message = e.localizedMessage ?: "Unable to verify username right now"
            )
        }
    }

    suspend fun completeUserProfile(
        fullName: String,
        username: String,
        photoBase64: String
    ): Result<UserProfile> {
        val nameCheck = InputValidator.validateFullName(fullName)
        if (!nameCheck.isValid) return Result.failure(IllegalArgumentException(nameCheck.errorMessage))

        val userCheck = InputValidator.validateUsernameFormat(username)
        if (!userCheck.isValid) return Result.failure(IllegalArgumentException(userCheck.errorMessage))

        if (!InputValidator.isValidImageBase64(photoBase64)) {
            return Result.failure(IllegalArgumentException("Invalid or oversized profile image"))
        }

        val normalized = InputValidator.normalizeUsername(username)
        return try {
            val payload = hashMapOf(
                "name" to fullName.trim(),
                "username" to normalized,
                "photoBase64" to photoBase64
            )
            functions.getHttpsCallable("completeUserProfile").call(payload).await()
            val refreshed = fetchUserProfileOnce()
                ?: return Result.failure(IllegalStateException("Profile saved, but reload failed"))
            Result.success(refreshed)
        } catch (e: Exception) {
            if (isFunctionsUnavailable(e)) {
                completeProfileViaRtdb(fullName.trim(), normalized, photoBase64)
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun updateUserProfile(
        fullName: String,
        username: String,
        photoBase64: String?,
        removePhoto: Boolean
    ): Result<UserProfile> {
        val nameCheck = InputValidator.validateFullName(fullName)
        if (!nameCheck.isValid) return Result.failure(IllegalArgumentException(nameCheck.errorMessage))

        val userCheck = InputValidator.validateUsernameFormat(username)
        if (!userCheck.isValid) return Result.failure(IllegalArgumentException(userCheck.errorMessage))

        if (photoBase64 != null && !InputValidator.isValidImageBase64(photoBase64)) {
            return Result.failure(IllegalArgumentException("Invalid or oversized profile image"))
        }

        val normalized = InputValidator.normalizeUsername(username)
        return try {
            val payload = hashMapOf<String, Any?>(
                "name" to fullName.trim(),
                "username" to normalized,
                "removePhoto" to removePhoto
            )
            if (photoBase64 != null) {
                payload["photoBase64"] = photoBase64
            }
            functions.getHttpsCallable("updateUserProfile").call(payload).await()
            val refreshed = fetchUserProfileOnce()
                ?: return Result.failure(IllegalStateException("Profile updated, but reload failed"))
            Result.success(refreshed)
        } catch (e: Exception) {
            if (isFunctionsUnavailable(e)) {
                updateProfileViaRtdb(fullName.trim(), normalized, photoBase64, removePhoto)
            } else {
                Result.failure(e)
            }
        }
    }

    private suspend fun completeProfileViaRtdb(
        fullName: String,
        normalizedUsername: String,
        photoBase64: String
    ): Result<UserProfile> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        return try {
            val reserved = reserveUsernameTransaction(normalizedUsername, uid)
            if (!reserved) {
                return Result.failure(IllegalStateException("Username Already Taken"))
            }

            val existing = fetchUserProfileOnce()
            val oldUsername = existing?.username.orEmpty()
            val now = System.currentTimeMillis()

            val updates = hashMapOf<String, Any>(
                "uid" to uid,
                "name" to fullName,
                "username" to normalizedUsername,
                "email" to (user.email ?: ""),
                "photoBase64" to photoBase64,
                "profileCompleted" to true,
                "accountStatus" to (existing?.accountStatus?.ifBlank { "active" } ?: "active"),
                "warningCount" to (existing?.warningCount ?: 0),
                "createdAt" to (existing?.createdAt?.takeIf { it > 0L } ?: now),
                "lastSeen" to now,
                "presence" to mapOf("state" to "online", "lastChanged" to now)
            )
            database.getReference("users/$uid").updateChildren(updates).await()

            if (oldUsername.isNotBlank() && oldUsername != normalizedUsername) {
                val oldRef = database.getReference("usernames/$oldUsername")
                if (oldRef.get().await().getValue(String::class.java) == uid) {
                    oldRef.removeValue().await()
                }
            }
            val refreshed = fetchUserProfileOnce()
                ?: return Result.failure(IllegalStateException("Profile saved, but reload failed"))
            Result.success(refreshed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun updateProfileViaRtdb(
        fullName: String,
        normalizedUsername: String,
        photoBase64: String?,
        removePhoto: Boolean
    ): Result<UserProfile> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        return try {
            val existing = fetchUserProfileOnce()
                ?: return Result.failure(IllegalStateException("User profile not found"))
            val oldUsername = existing.username
            if (oldUsername != normalizedUsername) {
                val reserved = reserveUsernameTransaction(normalizedUsername, uid)
                if (!reserved) {
                    return Result.failure(IllegalStateException("Username Already Taken"))
                }
            }

            val updates = hashMapOf<String, Any>(
                "name" to fullName,
                "username" to normalizedUsername
            )
            if (removePhoto) {
                updates["photoBase64"] = ""
            } else if (photoBase64 != null) {
                updates["photoBase64"] = photoBase64
            }
            database.getReference("users/$uid").updateChildren(updates).await()

            if (oldUsername.isNotBlank() && oldUsername != normalizedUsername) {
                val oldRef = database.getReference("usernames/$oldUsername")
                if (oldRef.get().await().getValue(String::class.java) == uid) {
                    oldRef.removeValue().await()
                }
            }
            val refreshed = fetchUserProfileOnce()
                ?: return Result.failure(IllegalStateException("Profile updated, but reload failed"))
            Result.success(refreshed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun reserveUsernameTransaction(username: String, uid: String): Boolean =
        suspendCancellableCoroutine { cont ->
            database.getReference("usernames/$username").runTransaction(object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
                    val owner = currentData.getValue(String::class.java)
                    if (owner.isNullOrBlank() || owner == uid) {
                        currentData.value = uid
                        return Transaction.success(currentData)
                    }
                    return Transaction.abort()
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?
                ) {
                    if (cont.isActive) {
                        cont.resume(error == null && committed && currentData?.getValue(String::class.java) == uid)
                    }
                }
            })
        }

    private fun isFunctionsUnavailable(e: Exception): Boolean {
        val code = (e as? FirebaseFunctionsException)?.code
        return code == FirebaseFunctionsException.Code.NOT_FOUND ||
            code == FirebaseFunctionsException.Code.UNIMPLEMENTED ||
            e.message?.contains("NOT_FOUND", ignoreCase = true) == true
    }

    fun toggleFavoriteChannel(channelId: String) {
        val uid = auth.currentUser?.uid ?: return
        val currentlyFav = _userProfile.value?.favoriteChannels?.get(channelId) == true
        val ref = database.getReference("users/$uid/favoriteChannels/$channelId")
        if (currentlyFav) ref.removeValue() else ref.setValue(true)
    }

    fun toggleFavoriteMovie(movieId: String) {
        val uid = auth.currentUser?.uid ?: return
        val currentlyFav = _userProfile.value?.favoriteMovies?.get(movieId) == true
        val ref = database.getReference("users/$uid/favoriteMovies/$movieId")
        if (currentlyFav) ref.removeValue() else ref.setValue(true)
    }

    fun saveMovieWatchProgress(progress: WatchProgress) {
        cryptoPrefs.saveWatchPosition(progress.movieId, progress.positionMs, progress.durationMs)
        val uid = auth.currentUser?.uid ?: return
        if (progress.movieId.isBlank()) return
        database.getReference("users/$uid/watchProgress/${progress.movieId}").setValue(progress)
    }

    fun updateFcmToken(token: String) {
        val uid = auth.currentUser?.uid ?: return
        if (token.isBlank()) return
        database.getReference("users/$uid/fcmToken").setValue(token)
    }

    suspend fun updateUserIpAndLocation() {
        val uid = auth.currentUser?.uid ?: return
        val result = withContext(Dispatchers.IO) {
            try {
                val conn = (URL("https://ipwho.is/").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                conn.connect()
                if (conn.responseCode in 200..299) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    if (json.optBoolean("success", true)) {
                        val ip = json.optString("ip", "")
                        val city = json.optString("city", "")
                        val region = json.optString("region", "")
                        val country = json.optString("country", "")
                        val isp = json.optJSONObject("connection")?.optString("isp", "").orEmpty()
                        val loc = listOf(city, region, country).filter { it.isNotBlank() }.joinToString(", ") +
                            if (isp.isNotBlank()) " ($isp)" else ""
                        if (ip.isNotBlank()) ip to loc.trim() else null
                    } else null
                } else null
            } catch (_: Exception) {
                null
            }
        } ?: return

        try {
            database.getReference("users/$uid").updateChildren(
                mapOf(
                    "lastIp" to result.first.take(64),
                    "ipLocation" to result.second.take(160)
                )
            ).await()
        } catch (_: Exception) {
            // Non-fatal if user is banned or offline
        }
    }
}
