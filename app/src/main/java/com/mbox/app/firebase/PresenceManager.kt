package com.mbox.app.firebase

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import java.util.UUID

/**
 * Online/offline presence, exactly the pattern the admin panel reads:
 *
 *  - Foreground + logged in:
 *      presence/{uid}/sessions/{sessionId} = {state:"online", connectedAt}
 *      presence/{uid}/lastSeen = server timestamp (heartbeat every 60s)
 *      users/{uid}/presence = {state:"online", lastSeen, lastChanged}
 *      users/{uid}/lastSeen = server timestamp (heartbeat)
 *  - onDisconnect (app kill / network drop): session is removed and
 *    presence/{uid}/lastSeen + users/{uid}/presence.state="offline" are set.
 *  - Background / logout: session removed, state set offline immediately.
 *
 * Admin rule: a live session means Online; otherwise
 * users/{uid}/presence.state == "online" with lastSeen <= 3 minutes.
 */
class PresenceManager(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth
) : DefaultLifecycleObserver {

    private val sessionId = UUID.randomUUID().toString().replace("-", "").take(16)
    private var isForeground = false
    private var connectedRef: DatabaseReference? = null
    private var connectedListener: ValueEventListener? = null
    private var activeUid: String? = null

    private val heartbeatHandler = Handler(Looper.getMainLooper())
    private val heartbeat = object : Runnable {
        override fun run() {
            val uid = activeUid
            if (isForeground && uid != null && auth.currentUser?.uid == uid) {
                writeHeartbeat(uid)
                heartbeatHandler.postDelayed(this, HEARTBEAT_MS)
            }
        }
    }

    fun registerLifecycle() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        auth.addAuthStateListener { firebaseAuth ->
            val uid = firebaseAuth.currentUser?.uid
            if (uid == null) {
                // Logout: activeUid was already taken offline by the caller
                // (goOffline before signOut); make sure nothing lingers.
                stopHeartbeat()
                detachConnectionListener()
                activeUid = null
            } else if (uid != activeUid) {
                goOffline(activeUid)
                activeUid = uid
                if (isForeground) attachConnectionListener(uid)
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        isForeground = true
        val uid = auth.currentUser?.uid ?: return
        activeUid = uid
        attachConnectionListener(uid)
    }

    override fun onStop(owner: LifecycleOwner) {
        isForeground = false
        stopHeartbeat()
        goOffline(activeUid)
        detachConnectionListener()
    }

    private fun attachConnectionListener(uid: String) {
        detachConnectionListener()
        val ref = database.getReference(".info/connected")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) == true
                if (!connected || !isForeground || auth.currentUser?.uid != uid) return
                goOnline(uid)
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        connectedRef = ref
        connectedListener = listener
        ref.addValueEventListener(listener)
    }

    private fun goOnline(uid: String) {
        val sessionRef = database.getReference("presence/$uid/sessions/$sessionId")
        val presenceLastSeenRef = database.getReference("presence/$uid/lastSeen")
        val userPresenceRef = database.getReference("users/$uid/presence")
        val userLastSeenRef = database.getReference("users/$uid/lastSeen")

        // App kill / disconnect: remove session, stamp lastSeen, go offline.
        sessionRef.onDisconnect().removeValue()
        presenceLastSeenRef.onDisconnect().setValue(ServerValue.TIMESTAMP)
        userPresenceRef.onDisconnect().setValue(
            mapOf(
                "state" to "offline",
                "lastSeen" to ServerValue.TIMESTAMP,
                "lastChanged" to ServerValue.TIMESTAMP
            )
        )
        userLastSeenRef.onDisconnect().setValue(ServerValue.TIMESTAMP)

        sessionRef.setValue(
            mapOf(
                "state" to "online",
                "connectedAt" to ServerValue.TIMESTAMP
            )
        )
        writeHeartbeat(uid)
        startHeartbeat()
    }

    private fun writeHeartbeat(uid: String) {
        try {
            database.getReference("presence/$uid/lastSeen").setValue(ServerValue.TIMESTAMP)
            database.getReference("users/$uid/lastSeen").setValue(ServerValue.TIMESTAMP)
            database.getReference("users/$uid/presence").setValue(
                mapOf(
                    "state" to "online",
                    "lastSeen" to ServerValue.TIMESTAMP,
                    "lastChanged" to ServerValue.TIMESTAMP
                )
            )
        } catch (_: Exception) {
        }
    }

    private fun startHeartbeat() {
        stopHeartbeat()
        heartbeatHandler.postDelayed(heartbeat, HEARTBEAT_MS)
    }

    private fun stopHeartbeat() {
        heartbeatHandler.removeCallbacks(heartbeat)
    }

    private fun detachConnectionListener() {
        val ref = connectedRef
        val listener = connectedListener
        if (ref != null && listener != null) {
            ref.removeEventListener(listener)
        }
        connectedRef = null
        connectedListener = null
    }

    /** Immediate offline (background, logout). Safe to call repeatedly. */
    fun goOffline(uid: String?) {
        stopHeartbeat()
        if (uid.isNullOrBlank()) return
        try {
            val sessionRef = database.getReference("presence/$uid/sessions/$sessionId")
            sessionRef.onDisconnect().cancel()
            sessionRef.removeValue()
            database.getReference("presence/$uid/lastSeen").setValue(ServerValue.TIMESTAMP)
            database.getReference("users/$uid/lastSeen").setValue(ServerValue.TIMESTAMP)
            database.getReference("users/$uid/presence").setValue(
                mapOf(
                    "state" to "offline",
                    "lastSeen" to ServerValue.TIMESTAMP,
                    "lastChanged" to ServerValue.TIMESTAMP
                )
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val HEARTBEAT_MS = 60_000L
    }
}
