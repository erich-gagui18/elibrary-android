package com.erich.elibrary

/**
 * Firebase settings for email confirmation. Copy the three values from google-services.json
 * (downloaded from Firebase console > Project settings > Your apps > Android app):
 *   API_KEY    = client[0].api_key[0].current_key
 *   APP_ID     = client[0].client_info.mobilesdk_app_id
 *   PROJECT_ID = project_info.project_id
 * They are public identifiers, not secrets. While they are empty the app simply skips email
 * confirmation, so everything else keeps working.
 */
object FirebaseConfig {
    const val API_KEY = "AIzaSyBzl0Kq0FHngkVlmQ1KZOcnbmX1CQWRE1Q"
    const val APP_ID = "1:765627759503:android:d9f4d9aa00fb2b5f56a9fa"
    const val PROJECT_ID = "elibrary-ai"

    val configured get() = API_KEY.isNotBlank() && APP_ID.isNotBlank() && PROJECT_ID.isNotBlank()
}
