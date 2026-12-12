package com.nexustools.genericui.ext.aichat

import com.nexustools.knode.aitooling.auth.GoogleOAuthManager

/**
 * Host-supplied Google OAuth 2.0 client credentials passed into [AiProviderSetupPanel] and
 * [AiProviderSetupModal] to enable Google One / Gemini OAuth sign-in.
 */
data class GoogleOAuthClientCredentials(
    val clientId: String,
    val clientSecret: String,
    val redirectPort: Int = GoogleOAuthManager.DEFAULT_REDIRECT_PORT,
    val webStartUrl: String? = null,
    val tokenUrl: String = GoogleOAuthManager.DEFAULT_TOKEN_URL,
    val authUrl: String = GoogleOAuthManager.DEFAULT_AUTH_URL
) {
    init {
        require(clientId.isNotBlank()) { "Google OAuth clientId must not be blank." }
        require(clientSecret.isNotBlank()) { "Google OAuth clientSecret must not be blank." }
        require(redirectPort in 0..65535) { "Google OAuth redirectPort must be in 0..65535." }
    }
}
