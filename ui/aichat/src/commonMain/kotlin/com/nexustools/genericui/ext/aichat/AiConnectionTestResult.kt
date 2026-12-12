package com.nexustools.genericui.ext.aichat

/**
 * Result of running a minimal live connection test prompt from [AiProviderSetupPanel].
 */
data class AiConnectionTestResult(
    val success: Boolean,
    val providerDisplayName: String,
    val modelName: String,
    val message: String,
    val responsePreview: String = ""
)
