package com.example.data.firebase

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class GoogleVaultUser(
    val uid: String,
    val displayName: String,
    val email: String
)

interface GoogleAuthProviderContract {
    fun observeAuthUser(): Flow<GoogleVaultUser?>
    fun currentUser(): GoogleVaultUser?
    suspend fun signInInteractive(activityContext: Context): Result<GoogleVaultUser>
    suspend fun signInSilently(activityContext: Context): Result<GoogleVaultUser?>
    suspend fun signOut(context: Context): Result<Unit>
}

class GoogleAuthManager : GoogleAuthProviderContract {

    private val firebaseAuth: FirebaseAuth? by lazy {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    }

    override fun observeAuthUser(): Flow<GoogleVaultUser?> = callbackFlow {
        val auth = firebaseAuth
        if (auth == null) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val listener = FirebaseAuth.AuthStateListener { fa ->
            trySend(fa.currentUser?.toVaultUser())
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    override fun currentUser(): GoogleVaultUser? = firebaseAuth?.currentUser?.toVaultUser()

    override suspend fun signInInteractive(activityContext: Context): Result<GoogleVaultUser> {
        val credentialManager = CredentialManager.create(activityContext)
        val serverClientId = activityContext.getString(R.string.default_web_client_id)

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val result = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            exchangeGoogleCredentialForFirebaseUser(result.credential)
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "User cancelled Google Sign-In", e)
            Result.failure(e)
        } catch (e: Exception) {
            Log.e("Auth", "Interactive Google Sign-In failed", e)
            Result.failure(e)
        }
    }

    override suspend fun signInSilently(activityContext: Context): Result<GoogleVaultUser?> {
        val existing = currentUser()
        if (existing != null) return Result.success(existing)

        val credentialManager = CredentialManager.create(activityContext)
        val serverClientId = activityContext.getString(R.string.default_web_client_id)

        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(serverClientId)
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val result = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            exchangeGoogleCredentialForFirebaseUser(result.credential)
        } catch (e: NoCredentialException) {
            Log.i("Auth", "No previously authorized Google credential found for silent sign-in", e)
            Result.success(null)
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "User cancelled silent Google Sign-In", e)
            Result.success(null)
        } catch (e: Exception) {
            Log.w("Auth", "Silent Google Sign-In did not complete", e)
            Result.success(null)
        }
    }

    override suspend fun signOut(context: Context): Result<Unit> = runCatching {
        val credentialManager = CredentialManager.create(context)
        withContext(NonCancellable) {
            firebaseAuth?.signOut()
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        }
    }

    private suspend fun exchangeGoogleCredentialForFirebaseUser(
        credential: androidx.credentials.Credential
    ): Result<GoogleVaultUser> {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val auth = firebaseAuth
                ?: return Result.failure(IllegalStateException("FirebaseAuth is unavailable"))
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user?.toVaultUser()
                ?: return Result.failure(IllegalStateException("Firebase user missing after Google Sign-In"))
            return Result.success(user)
        }
        return Result.failure(IllegalArgumentException("Unexpected credential type: ${credential.type}"))
    }

    private fun FirebaseUser.toVaultUser(): GoogleVaultUser = GoogleVaultUser(
        uid = uid,
        displayName = displayName?.takeIf { it.isNotBlank() } ?: "PulseNet Cloud User",
        email = email?.takeIf { it.isNotBlank() } ?: uid.take(12)
    )
}
