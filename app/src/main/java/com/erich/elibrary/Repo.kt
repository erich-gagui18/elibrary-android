package com.erich.elibrary

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import retrofit2.HttpException

/** Shared app state: who is logged in and how many downloads are left. */
object Repo {
    private val api get() = ApiClient.api

    val user = MutableStateFlow<User?>(null)
    val status = MutableStateFlow<DownloadStatus?>(null)
    val library = MutableStateFlow<List<LibraryItem>>(emptyList())
    var initialized = false
        private set

    suspend fun init() {
        if (Session.token != null) {
            try {
                user.value = api.me().user
            } catch (e: HttpException) {
                if (e.code() == 401) Session.token = null else throw e
            }
        }
        if (Session.token == null && Session.guestToken == null) startGuest()
        refreshStatus()
        runCatching { loadLibrary() }
        initialized = true
    }

    private suspend fun startGuest() {
        Session.guestToken = api.startGuest().token
    }

    suspend fun refreshStatus() {
        try {
            status.value = api.status()
        } catch (e: HttpException) {
            // Stale guest token: start a fresh guest session once and retry.
            if (Session.token == null && e.code() == 401) {
                startGuest()
                status.value = api.status()
            } else throw e
        }
    }

    suspend fun login(email: String, password: String) = applyAuth(api.login(LoginRequest(email, password)))

    suspend fun register(name: String, email: String, password: String, confirmation: String) =
        applyAuth(api.register(RegisterRequest(name, email, password, confirmation)))

    private suspend fun applyAuth(response: AuthResponse) {
        Session.token = response.token
        user.value = response.user
        refreshStatus()
        runCatching { loadLibrary() }
    }

    // ---------- Email confirmation (Firebase sends the email; the API records the result) ----------

    /** Called right after register / login. Never blocks the login if Firebase is unreachable. */
    suspend fun startEmailConfirmation(email: String, password: String, sendNow: Boolean) {
        val u = user.value
        if (!EmailConfirm.enabled || u?.needsConfirmation != true) {
            // Logcat filter: EmailConfirm. Tells which of the three conditions stopped it.
            Log.i(
                "EmailConfirm",
                "Skipped. firebaseReady=${EmailConfirm.enabled} (configured=${FirebaseConfig.configured}), " +
                    "server verification_required=${u?.verificationRequired}, email_verified=${u?.emailVerified}",
            )
            return
        }
        Log.i("EmailConfirm", "Starting: signing in to Firebase for $email, sendNow=$sendNow")
        EmailConfirm.signInOrCreate(email, password)
        if (sendNow) EmailConfirm.sendEmail()
        Log.i("EmailConfirm", "Firebase accepted the request")
    }

    /** True when the email is now confirmed. */
    suspend fun checkEmailConfirmed(): Boolean {
        if (!EmailConfirm.enabled || user.value?.needsConfirmation != true) return false
        val token = EmailConfirm.confirmedToken() ?: return false
        user.value = api.verifyEmail(VerifyEmailRequest(token)).user
        return true
    }

    suspend fun resendConfirmationEmail() = EmailConfirm.sendEmail()

    suspend fun logout() {
        EmailConfirm.signOut()
        runCatching { api.logout() } // token may already be invalid: still clear it locally
        Session.token = null
        user.value = null
        library.value = emptyList()
        runCatching { refreshStatus() }
    }

    // ---------- My Library (members only; the API keeps it in sync across devices) ----------

    suspend fun loadLibrary() {
        library.value = if (user.value == null) emptyList() else api.library()
    }

    suspend fun saveBook(book: Book) {
        val item = api.saveToLibrary(SaveRequest(book.id))
        library.value = listOf(item) + library.value.filter { it.bookId != item.bookId }
    }

    /** Used by the AI assistant's Confirm button, which only knows the book id. */
    suspend fun saveBookById(bookId: Int) {
        val item = api.saveToLibrary(SaveRequest(bookId))
        library.value = listOf(item) + library.value.filter { it.bookId != item.bookId }
    }

    suspend fun toggleFavorite(bookId: Int) {
        val item = api.toggleFavorite(bookId)
        library.value = library.value.map { if (it.bookId == bookId) item else it }
    }

    suspend fun removeBook(bookId: Int) {
        api.removeFromLibrary(bookId)
        library.value = library.value.filter { it.bookId != bookId }
    }

    /** Limits are enforced by the API (HTTP 429), never in the app. */
    suspend fun download(book: Book): DownloadResponse {
        try {
            val d = api.download(book.id)
            status.value = DownloadStatus(d.limit, d.used, d.remaining)
            return d
        } catch (e: HttpException) {
            if (e.code() == 429) runCatching { refreshStatus() }
            throw e
        }
    }
}
