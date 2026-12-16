package com.raihanx.myra.connectors

import androidx.annotation.DrawableRes
import com.raihanx.myra.R

enum class ConnectorCategory(val label: String) {
    ALL("All"),
    COMMUNICATION("Communication"),
    PRODUCTIVITY("Productivity"),
    AI_SERVICES("AI Services"),
    CLOUD_SERVICES("Cloud Services"),
    DEVELOPER_TOOLS("Developer Tools"),
    ENTERTAINMENT("Entertainment")
}

enum class ConnectorAuthType {
    APP_INTENT,
    OAUTH2_PKCE,
    API_TOKEN
}

data class ConnectorDefinition(
    val id: String,
    val name: String,
    val category: ConnectorCategory,
    val authType: ConnectorAuthType,
    @DrawableRes val logoRes: Int,
    val description: String,
    val targetPackage: String? = null,
    val oauthAuthUrl: String? = null,
    val oauthTokenUrl: String? = null,
    val oauthScopes: String = "",
    val requiredAndroidPermission: String? = null
)

data class ConnectorRuntimeState(
    val definition: ConnectorDefinition,
    val isConnected: Boolean,
    val statusText: String,
    val detailText: String,
    val lastError: String = ""
)

/**
 * Modular registry for all Universal Connectors Hub integrations.
 * New connectors can be registered cleanly without changing core UI or dispatchers.
 *
 * Created by Raihan Sir.
 */
object ConnectorRegistry {

    val ALL_CONNECTORS: List<ConnectorDefinition> = listOf(
        ConnectorDefinition(
            id = "whatsapp",
            name = "WhatsApp",
            category = ConnectorCategory.COMMUNICATION,
            authType = ConnectorAuthType.APP_INTENT,
            logoRes = R.drawable.ic_conn_whatsapp,
            description = "Messaging, calls, and AI auto-reply listener",
            targetPackage = "com.whatsapp",
            requiredAndroidPermission = android.Manifest.permission.READ_CONTACTS
        ),
        ConnectorDefinition(
            id = "telegram",
            name = "Telegram",
            category = ConnectorCategory.COMMUNICATION,
            authType = ConnectorAuthType.APP_INTENT,
            logoRes = R.drawable.ic_conn_telegram,
            description = "Direct Telegram chats, channels & voice launches",
            targetPackage = "org.telegram.messenger"
        ),
        ConnectorDefinition(
            id = "gmail",
            name = "Gmail",
            category = ConnectorCategory.PRODUCTIVITY,
            authType = ConnectorAuthType.OAUTH2_PKCE,
            logoRes = R.drawable.ic_conn_gmail,
            description = "Google OAuth 2.0 PKCE & Gmail composer intents",
            targetPackage = "com.google.android.gm",
            oauthAuthUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            oauthTokenUrl = "https://oauth2.googleapis.com/token",
            oauthScopes = "https://www.googleapis.com/auth/gmail.readonly"
        ),
        ConnectorDefinition(
            id = "google_drive",
            name = "Google Drive",
            category = ConnectorCategory.CLOUD_SERVICES,
            authType = ConnectorAuthType.OAUTH2_PKCE,
            logoRes = R.drawable.ic_conn_drive,
            description = "Google Drive OAuth 2.0 cloud file search & app integration",
            targetPackage = "com.google.android.apps.docs",
            oauthAuthUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            oauthTokenUrl = "https://oauth2.googleapis.com/token",
            oauthScopes = "https://www.googleapis.com/auth/drive.metadata.readonly"
        ),
        ConnectorDefinition(
            id = "google_calendar",
            name = "Google Calendar",
            category = ConnectorCategory.PRODUCTIVITY,
            authType = ConnectorAuthType.OAUTH2_PKCE,
            logoRes = R.drawable.ic_conn_calendar,
            description = "Google Calendar OAuth 2.0 events & system calendar intents",
            targetPackage = "com.google.android.calendar",
            oauthAuthUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            oauthTokenUrl = "https://oauth2.googleapis.com/token",
            oauthScopes = "https://www.googleapis.com/auth/calendar.readonly"
        ),
        ConnectorDefinition(
            id = "spotify",
            name = "Spotify",
            category = ConnectorCategory.ENTERTAINMENT,
            authType = ConnectorAuthType.OAUTH2_PKCE,
            logoRes = R.drawable.ic_conn_spotify,
            description = "Spotify OAuth 2.0 PKCE + playback deep-links",
            targetPackage = "com.spotify.music",
            oauthAuthUrl = "https://accounts.spotify.com/authorize",
            oauthTokenUrl = "https://accounts.spotify.com/api/token",
            oauthScopes = "user-read-currently-playing user-read-playback-state"
        ),
        ConnectorDefinition(
            id = "youtube",
            name = "YouTube",
            category = ConnectorCategory.ENTERTAINMENT,
            authType = ConnectorAuthType.OAUTH2_PKCE,
            logoRes = R.drawable.ic_conn_youtube,
            description = "YouTube Data OAuth 2.0 & Android media automation",
            targetPackage = "com.google.android.youtube",
            oauthAuthUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            oauthTokenUrl = "https://oauth2.googleapis.com/token",
            oauthScopes = "https://www.googleapis.com/auth/youtube.readonly"
        ),
        ConnectorDefinition(
            id = "github",
            name = "GitHub",
            category = ConnectorCategory.DEVELOPER_TOOLS,
            authType = ConnectorAuthType.OAUTH2_PKCE,
            logoRes = R.drawable.ic_conn_github,
            description = "Repositories, Actions & Pages via OAuth or verified PAT",
            oauthAuthUrl = "https://github.com/login/oauth/authorize",
            oauthTokenUrl = "https://github.com/login/oauth/access_token",
            oauthScopes = "repo read:user"
        ),
        ConnectorDefinition(
            id = "cloudflare",
            name = "Cloudflare",
            category = ConnectorCategory.CLOUD_SERVICES,
            authType = ConnectorAuthType.API_TOKEN,
            logoRes = R.drawable.ic_conn_cloudflare,
            description = "Verified Cloudflare API Token for DNS, Workers & Pages"
        ),
        ConnectorDefinition(
            id = "gemini",
            name = "Gemini",
            category = ConnectorCategory.AI_SERVICES,
            authType = ConnectorAuthType.API_TOKEN,
            logoRes = R.drawable.ic_conn_gemini,
            description = "Google Gemini Multimodal Live & Pro API key"
        ),
        ConnectorDefinition(
            id = "elevenlabs",
            name = "ElevenLabs",
            category = ConnectorCategory.AI_SERVICES,
            authType = ConnectorAuthType.API_TOKEN,
            logoRes = R.drawable.ic_conn_elevenlabs,
            description = "ElevenLabs Neural Voice synthesis API token"
        ),
        ConnectorDefinition(
            id = "google_maps",
            name = "Google Maps",
            category = ConnectorCategory.PRODUCTIVITY,
            authType = ConnectorAuthType.APP_INTENT,
            logoRes = R.drawable.ic_conn_maps,
            description = "Turn-by-turn navigation & place search intents",
            targetPackage = "com.google.android.apps.maps",
            requiredAndroidPermission = android.Manifest.permission.ACCESS_FINE_LOCATION
        )
    )
}
