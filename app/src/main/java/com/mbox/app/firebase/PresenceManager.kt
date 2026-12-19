package com.mbox.app.firebase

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

class PresenceManager(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth
) : DefaultLifecycleObserver {

    private val sessionId = UUID.randomUUID().toString().replace("-", "").take(16)
    private var isForeground = false
    private var connectedRef: DatabaseReference? = null
    private var connectedListener: ValueEventListener? = null
    private var activeUid: String? = null

    fun registerLifecycle() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        auth.addAuthStateListener { firebaseAuth ->
            val uid = firebaseAuth.currentUser?.uid
            if (uid == null) {
                goOffline(activeUid)
                detachConnectionListener()
                activeUid = null
            } else if (uid != activeUid) {
                goOffline(activeUid)
                activeUid = uid
                if (isForeground) {
                    attachConnectionListener(uid)
                }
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

                val sessionRef = database.getReference("presence/$uid/sessions/$sessionId")
                val lastSeenRef = database.getReference("presence/$uid/lastSeen")

                sessionRef.onDisconnect().removeValue()
                lastSeenRef.onDisconnect().setValue(ServerValue.TIMESTAMP)

                sessionRef.setValue(
                    mapOf(
                        "state" to "online",
                        "connectedAt" to ServerValue.TIMESTAMP
                    )
                )
                lastSeenRef.setValue(ServerValue.TIMESTAMP)
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        connectedRef = ref
        connectedListener = listener
        ref.addValueEventListener(listener)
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

    fun goOffline(uid: String?) {
        if (uid.isNullOrBlank()) return
        try {
            val sessionRef = database.getReference("presence/$uid/sessions/$sessionId")
            val lastSeenRef = database.getReference("presence/$uid/lastSeen")
            sessionRef.removeValue()
            lastSeenRef.setValue(ServerValue.TIMESTAMP)
        } catch (_: Exception) {
        }
    }
}
