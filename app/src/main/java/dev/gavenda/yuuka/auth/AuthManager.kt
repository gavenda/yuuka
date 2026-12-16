package dev.gavenda.yuuka.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import dev.gavenda.yuuka.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private const val TAG = "AuthManager"

sealed interface AuthState {
    data object Loading : AuthState
    data object Unauthenticated : AuthState
    data class Authenticated(val uid: String, val claims: IdTokenClaims) : AuthState
}

/**
 * Owns the Firebase Authentication session using Android Credential Manager
 * Google Sign-In. A Koin singleton so every screen and Firestore sync layer
 * observe the same session state.
 */
class AuthManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val auth: FirebaseAuth = Firebase.auth
    private val credentialManager: CredentialManager by lazy { CredentialManager.create(context) }

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _signingIn = MutableStateFlow(false)
    val signingIn: StateFlow<Boolean> = _signingIn.asStateFlow()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val errors: SharedFlow<String> = _errors

    private val _signedOut = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val signedOut: SharedFlow<Unit> = _signedOut

    val currentUid: String? get() = auth.currentUser?.uid

    private val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        _authState.value = if (user != null) {
            AuthState.Authenticated(uid = user.uid, claims = user.toClaims())
        } else {
            AuthState.Unauthenticated
        }
    }

    init {
        auth.addAuthStateListener(listener)
    }

    fun login(activity: Activity) {
        if (_signingIn.value) return
        scope.launch {
            _signingIn.value = true
            try {
                val webClientId = activity.getString(R.string.default_web_client_id)
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(true)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                    val firebaseCredential = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
                    auth.signInWithCredential(firebaseCredential).await()
                } else {
                    _errors.tryEmit("Unexpected sign-in credential type.")
                }
            } catch (_: GetCredentialCancellationException) {
                // User dismissed the Google Sign-In sheet.
            } catch (e: GetCredentialException) {
                Log.w(TAG, "Google Sign-In failed", e)
                _errors.tryEmit(e.errorMessage?.toString() ?: "Google Sign-In failed.")
            } catch (e: Exception) {
                Log.w(TAG, "Firebase sign-in failed", e)
                _errors.tryEmit(e.message ?: "Sign-in failed.")
            } finally {
                _signingIn.value = false
            }
        }
    }

    fun logout(activity: Activity) {
        scope.launch {
            auth.signOut()
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
            _signedOut.tryEmit(Unit)
        }
    }
}
