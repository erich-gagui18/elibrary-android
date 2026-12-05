package com.erich.elibrary

import com.google.gson.annotations.SerializedName

// Shapes match the Laravel API (elibrary-api).

data class Book(
    val id: Int,
    val title: String,
    val author: String,
    val category: String,
    @SerializedName("cover_url") val coverUrl: String?,
)

// Laravel paginator: GET /books
data class BookPage(
    val data: List<Book>,
    @SerializedName("last_page") val lastPage: Int,
    val total: Int,
)

data class Category(val category: String, val total: Int)

// My Library: GET /library returns a list of these, each with its book nested.
data class LibraryItem(
    val id: Int,
    @SerializedName("book_id") val bookId: Int,
    @SerializedName("is_favorite") val isFavorite: Boolean,
    val book: Book,
)

data class SaveRequest(@SerializedName("book_id") val bookId: Int)

data class User(
    val id: Int,
    val name: String,
    val email: String,
    // Added with email confirmation. Missing in answers from an older API, which reads as "no confirmation needed".
    @SerializedName("email_verified") val emailVerified: Boolean = false,
    @SerializedName("verification_required") val verificationRequired: Boolean = false,
) {
    val needsConfirmation get() = verificationRequired && !emailVerified
}

data class VerifyEmailRequest(@SerializedName("id_token") val idToken: String)
data class VerifyEmailResponse(val message: String?, val user: User)

data class AuthResponse(val user: User, val token: String)
data class MeResponse(val user: User)
data class GuestResponse(val token: String)

data class DownloadStatus(val limit: Int, val used: Int, val remaining: Int)

// A download is now a PDF built on the phone: the API only authorizes and counts it.
data class DownloadResponse(
    val format: String?,
    val title: String?,
    val limit: Int,
    val used: Int,
    val remaining: Int,
)

data class LoginRequest(val email: String, val password: String)

data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
    @SerializedName("password_confirmation") val passwordConfirmation: String,
)

// Error body: { message } or Laravel validation { message, errors: { field: [..] } }
data class ApiMessage(val message: String?, val errors: Map<String, List<String>>?)

// ---- AI assistant (POST /agent/chat) ----
data class AgentMessage(val role: String, val content: String)
data class AgentRequest(val messages: List<AgentMessage>)
data class AgentAction(val type: String, @SerializedName("book_id") val bookId: Int, val title: String)
data class AgentTool(val name: String)
data class AgentResponse(
    val reply: String,
    val actions: List<AgentAction>?,
    val tools: List<AgentTool>?,
    val usage: AgentUsage? = null,
)

/** Daily assistant questions (GET /agent/usage). The API enforces it; the app only shows it. limit 0 = unlimited. */
data class AgentUsage(val tier: String?, val limit: Int, val used: Int, val remaining: Int?) {
    val isOut: Boolean get() = limit > 0 && (remaining ?: 0) <= 0
}

// ---- Reading in the app (GET /books/{id}/read) ----
data class ReadPage(
    val title: String,
    val author: String,
    val page: Int,
    @SerializedName("total_pages") val totalPages: Int,
    val text: String,
)

// ---- Whole book text (GET /books/{id}/text): the PDF is built from this ----
data class BookText(val title: String, val author: String, val text: String)

// ---- Bookmarks and the Account page ----
data class BookRef(val id: Int, val title: String?, val author: String?)
data class Bookmark(
    val id: Int,
    @SerializedName("book_id") val bookId: Int,
    val page: Int,
    val label: String?,
    val book: BookRef? = null,
)
data class BookmarkRequest(val page: Int, val label: String?)
data class DownloadedBook(
    @SerializedName("book_id") val bookId: Int,
    val title: String?,
    val author: String?,
    val at: String?,
)
data class AccountStats(val saved: Int, val favorites: Int, val bookmarks: Int, val downloads: Int)
data class AccountSummary(
    val name: String,
    val email: String,
    val role: String,
    @SerializedName("member_since") val memberSince: String?,
    @SerializedName("email_confirmed") val emailConfirmed: Boolean,
    val downloads: DownloadStatus,
    val stats: AccountStats,
    @SerializedName("recent_downloads") val recentDownloads: List<DownloadedBook>,
)
