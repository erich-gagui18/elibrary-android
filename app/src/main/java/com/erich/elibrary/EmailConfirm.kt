package com.erich.elibrary

import android.app.Application
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Email confirmation through Firebase Authentication.
 *
 * Laravel stays in charge of accounts, tokens and download limits. Firebase only sends the
 * confirmation email and proves the person clicked the link: the app then sends Firebase's ID
 * token to POST /api/auth/verify-email, and the API asks Firebase whether the email is confirmed.
 */
object EmailConfirm {
    var enabled = false
        private set

    fun init(app: Application) {
        if (!FirebaseConfig.configured) {
            Log.w("EmailConfirm", "FirebaseConfig.kt is empty, email confirmation is off")
            return
        }
        runCatching {
            if (FirebaseApp.getApps(app).isEmpty()) {
                FirebaseApp.initializeApp(
                    app,
                    FirebaseOptions.Builder()
                        .setApiKey(FirebaseConfig.API_KEY)
                        .setApplicationId(FirebaseConfig.APP_ID)
                        .setProjectId(FirebaseConfig.PROJECT_ID)
                        .build(),
                )
            }
            enabled = true
        }.onFailure { Log.e("EmailConfirm", "Firebase could not start", it) }
    }

    private val auth get() = FirebaseAuth.getInstance()

    /** Makes sure a Firebase account exists for this email and is signed in on this phone. */
    suspend fun signInOrCreate(email: String, password: String) {
        try {
            auth.signInWithEmailAndPassword(email, password).await()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e !is FirebaseAuthInvalidUserException && e !is FirebaseAuthInvalidCredentialsException) throw e
            try {
                auth.createUserWithEmailAndPassword(email, password).await()
            } catch (e2: FirebaseAuthUserCollisionException) {
                throw IllegalStateException("Email confirmation could not be set up for this address. Ask the administrator for help.")
            }
        }
    }

    suspend fun sendEmail() {
        val user = auth.currentUser
            ?: throw IllegalStateException("Log out and log in again, then press Resend.")
        user.sendEmailVerification().await()
    }

    /** The Firebase ID token if the person has clicked the link, otherwise null. */
    suspend fun confirmedToken(): String? {
        val user = auth.currentUser ?: return null
        user.reload().await()
        if (!user.isEmailVerified) return null
        return user.getIdToken(true).await().token
    }

    fun signOut() {
        if (enabled) runCatching { auth.signOut() }
    }

    /** Plain-language text for Firebase failures. */
    fun message(e: Throwable): String = when (e) {
        is FirebaseTooManyRequestsException -> "Too many attempts. Wait a few minutes, then try again."
        is java.io.IOException -> "Cannot reach Firebase. Check your connection."
        else -> e.message ?: "Email confirmation failed. Try again."
    }

    // Small stand-in for kotlinx-coroutines-play-services, so no extra library is needed.
    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { t ->
            if (t.isSuccessful) cont.resume(t.result)
            else cont.resumeWithException(t.exception ?: IllegalStateException("Firebase request failed"))
        }
    }
}
