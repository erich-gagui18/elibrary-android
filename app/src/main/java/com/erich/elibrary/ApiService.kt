package com.erich.elibrary

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {
    @POST("guest/start") suspend fun startGuest(): GuestResponse
    @POST("register") suspend fun register(@Body body: RegisterRequest): AuthResponse
    @POST("login") suspend fun login(@Body body: LoginRequest): AuthResponse
    @POST("logout") suspend fun logout(): ApiMessage
    @GET("me") suspend fun me(): MeResponse
    @POST("auth/verify-email") suspend fun verifyEmail(@Body body: VerifyEmailRequest): VerifyEmailResponse

    @GET("books") suspend fun books(
        @Query("q") q: String?,
        @Query("category") category: String?,
        @Query("page") page: Int,
        @Query("per_page") perPage: Int = 20,
    ): BookPage

    @GET("categories") suspend fun categories(): List<Category>
    @GET("books/{id}/read") suspend fun readBook(
        @Path("id") id: Int,
        @Query("page") page: Int,
        @Query("chars") chars: Int = 3000, // same page size as the website, so bookmarks match on both
    ): ReadPage
    @GET("books/{id}/text") suspend fun bookText(@Path("id") id: Int): BookText
    @GET("books/{id}/download") suspend fun download(@Path("id") id: Int): DownloadResponse
    @GET("downloads/status") suspend fun status(): DownloadStatus

    // AI assistant (members and guests). Tools run on the server against the real library data.
    @POST("agent/chat") suspend fun agentChat(@Body body: AgentRequest): AgentResponse
    @GET("agent/usage") suspend fun agentUsage(): AgentUsage

    // My Library (members only). The favorite and delete calls take the BOOK id.
    @GET("library") suspend fun library(): List<LibraryItem>
    @POST("library") suspend fun saveToLibrary(@Body body: SaveRequest): LibraryItem
    @PATCH("library/{bookId}/favorite") suspend fun toggleFavorite(@Path("bookId") bookId: Int): LibraryItem
    @DELETE("library/{bookId}") suspend fun removeFromLibrary(@Path("bookId") bookId: Int): ApiMessage

    // Bookmarks (members only) and the Account page summary
    @GET("bookmarks") suspend fun allBookmarks(): List<Bookmark>
    @GET("books/{id}/bookmarks") suspend fun bookmarks(@Path("id") id: Int): List<Bookmark>
    @POST("books/{id}/bookmarks") suspend fun addBookmark(@Path("id") id: Int, @Body body: BookmarkRequest): Bookmark
    @DELETE("bookmarks/{id}") suspend fun deleteBookmark(@Path("id") id: Int): ApiMessage
    @GET("account/summary") suspend fun accountSummary(): AccountSummary
}
