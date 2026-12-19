package com.mbox.app.firebase

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.mbox.app.BuildConfig
import com.mbox.app.R
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.UUID

sealed class GoogleSignInResult {
    data class Success(val user: FirebaseUser) : GoogleSignInResult()
    data object Cancelled : GoogleSignInResult()
    data object NoAccountsAvailable : GoogleSignInResult()
    data class Error(val message: String) : GoogleSignInResult()
}

class FirebaseAuthManager(
    private val appContext: Context,
    private val auth: FirebaseAuth
) {

    private val credentialManager = CredentialManager.create(appContext)

    fun currentUser(): FirebaseUser? = auth.currentUser

    private fun resolveWebClientId(): String {
        val fromRes = try {
            appContext.getString(R.string.default_web_client_id).trim()
        } catch (_: Exception) {
            ""
        }
        if (fromRes.isNotBlank()) return fromRes
        val fromBuildConfig = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        if (fromBuildConfig.isNotBlank()) return fromBuildConfig
        return "577800510502-d7tt99sh5k9oiajif3ajlf15b3gfqt4b.apps.googleusercontent.com"
    }

    suspend fun signInWithGoogle(activityContext: Context, forceAccountChooser: Boolean = true): GoogleSignInResult {
        val webClientId = resolveWebClientId()
        if (webClientId.isBlank()) {
            return GoogleSignInResult.Error(
                "Google Sign-In is not configured yet. Enable Google provider in Firebase Console, add your SHA-1/SHA-256 fingerprints, and update app/google-services.json."
            )
        }

        val rawNonce = UUID.randomUUID().toString()
        val hashedNonce = sha256Hex(rawNonce)

        return try {
            if (forceAccountChooser) {
                // Opens the full Google "Choose an account" dialog listing all device accounts + "Add another account"
                val signInOption = GetSignInWithGoogleOption.Builder(webClientId)
                    .setNonce(hashedNonce)
                    .build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(signInOption)
                    .build()
                val result = credentialManager.getCredential(activityContext, request)
                handleCredential(result.credential)
            } else {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(false)
                    .setNonce(hashedNonce)
                    .build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()
                val result = credentialManager.getCredential(activityContext, request)
                handleCredential(result.credential)
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.NoAccountsAvailable
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Error(e.errorMessage?.toString() ?: "Google Sign-In failed.")
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.localizedMessage ?: "Network or authentication error.")
        }
    }

    private suspend fun handleCredential(credential: androidx.credentials.Credential): GoogleSignInResult {
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return GoogleSignInResult.Error("Unexpected credential type received.")
        }

        return try {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return GoogleSignInResult.Error("Firebase authentication returned no user.")
            GoogleSignInResult.Success(user)
        } catch (e: GoogleIdTokenParsingException) {
            GoogleSignInResult.Error("Invalid Google ID token: ${e.localizedMessage}")
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.localizedMessage ?: "Firebase Google authentication failed.")
        }
    }

    suspend fun signOut() {
        auth.signOut()
        try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Exception) {
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
