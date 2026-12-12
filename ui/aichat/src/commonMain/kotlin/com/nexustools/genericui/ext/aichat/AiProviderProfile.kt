package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.util.ConfigDirectory
import com.nexustools.genericui.util.SecureCredentialStore
import com.nexustools.knode.aitooling.config.AiConfigStorage
import com.nexustools.knode.aitooling.config.AiSecretStore
import com.nexustools.knode.aitooling.config.AppConfig
import com.nexustools.knode.aitooling.config.ConfigManager
import com.nexustools.knode.aitooling.config.PlainConfigSecretStore
import com.nexustools.knode.aitooling.providers.AiProviderRegistry
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamClientHostContext
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.aitooling.providers.MultiProviderClientConfig
import com.nexustools.knode.aitooling.tools.OpenAiToolSchema

/**
 * Scoped AI provider configuration profile managing [ConfigManager] over a [ConfigDirectory]
 * (`aichat/<profileId>`) and OS [SecureCredentialStore] (`<appName>.aichat.<profileId>`) when
 * supported by the active backend, falling back transparently to [PlainConfigSecretStore].
 */
class AiProviderProfile(
    val profileId: String = DEFAULT_PROFILE_ID,
    val appName: String = GenericUI.applicationName,
    val factory: NativeFactory? = null,
    storage: AiConfigStorage? = null,
    credentialStore: SecureCredentialStore? = null,
    secretStore: AiSecretStore? = null
) {
    init {
        require(profileId.isNotBlank()) { "AiProviderProfile profileId must not be blank." }
        require(appName.isNotBlank()) { "AiProviderProfile appName must not be blank." }
    }

    val configDirectory: ConfigDirectory = ConfigDirectory(
        appName = appName,
        subdirectory = "aichat/$profileId",
        factory = factory
    )

    val storage: AiConfigStorage = storage ?: ConfigDirectoryAiConfigStorage(configDirectory)

    val credentialStore: SecureCredentialStore =
        credentialStore ?: SecureCredentialStore("$appName.aichat.$profileId", factory)

    val secretStore: AiSecretStore = secretStore ?: if (this.credentialStore.isAvailable) {
        SecureCredentialStoreAiSecretStore(this.credentialStore)
    } else {
        PlainConfigSecretStore()
    }

    val configManager: ConfigManager = ConfigManager(
        storage = this.storage,
        secretStore = this.secretStore
    )

    /**
     * `true` when secrets are stored in an OS-backed credential store rather than plain config JSON.
     */
    val isUsingSecureStorage: Boolean
        get() = secretStore !is PlainConfigSecretStore

    private var hasLoadedOnce: Boolean = false
    private var transientConfigOverride: AppConfig? = null

    fun currentConfig(): AppConfig =
        transientConfigOverride ?: configManager.getConfig()

    internal fun setTransientConfig(config: AppConfig) {
        transientConfigOverride = config
    }

    suspend fun loadConfig(): AppConfig {
        val loaded = configManager.load()
        hasLoadedOnce = true
        transientConfigOverride = null
        return loaded
    }

    suspend fun saveConfig(config: AppConfig): AppConfig {
        val saved = configManager.updateConfig(config)
        hasLoadedOnce = true
        transientConfigOverride = null
        return saved
    }

    suspend fun updateConfig(patch: Map<String, Any?>): AppConfig {
        val saved = configManager.updateConfig(patch)
        hasLoadedOnce = true
        transientConfigOverride = null
        return saved
    }

    fun isConfigReady(config: AppConfig = currentConfig()): Boolean {
        val provider = config.activeProvider.trim()
        if (provider.isEmpty()) return false
        return when (provider) {
            "openai" -> config.openai.apiKey.isNotBlank()
            "claude" -> config.claude.apiKey.isNotBlank()
            "gemini" -> config.gemini.apiKey.isNotBlank() ||
                !config.gemini.oauthTokens?.accessToken.isNullOrBlank() ||
                !config.gemini.oauthTokens?.refreshToken.isNullOrBlank()
            "gemini-googleone" -> !config.gemini.oauthTokens?.accessToken.isNullOrBlank() ||
                !config.gemini.oauthTokens?.refreshToken.isNullOrBlank()
            "grok" -> config.grok.apiKey.isNotBlank()
            "lmstudio" -> true
            "custom-openai" -> config.customOpenAITargets.any { it.baseUrl.isNotBlank() }
            "custom-claude" -> config.customClaudeTargets.any { it.baseUrl.isNotBlank() }
            else -> AiProviderRegistry.getProvider(provider) != null
        }
    }

    suspend fun isConfigured(): Boolean {
        if (!hasLoadedOnce && transientConfigOverride == null) {
            loadConfig()
        }
        return isConfigReady(currentConfig())
    }

    fun createHostContext(): AiStreamClientHostContext = object : AiStreamClientHostContext {
        override val configManager: ConfigManager
            get() = this@AiProviderProfile.configManager

        override fun getClientConfig(): MultiProviderClientConfig =
            MultiProviderClientConfig.fromAppConfig(currentConfig())
    }

    fun createClient(
        hostContext: AiStreamClientHostContext = createHostContext(),
        urlOverrideGetter: (() -> String?)? = null,
        toolsSchemaGetter: ((AiStreamClientHostContext) -> List<OpenAiToolSchema>)? = null,
        systemPromptBuilder: ((AiStreamClientHostContext, AiReasoningMode) -> String)? = null
    ): LmStudioAiClient<AiStreamClientHostContext> = LmStudioAiClient(
        state = hostContext,
        urlOverrideGetter = urlOverrideGetter,
        toolsSchemaGetter = toolsSchemaGetter,
        systemPromptBuilder = systemPromptBuilder
    )

    companion object {
        const val DEFAULT_PROFILE_ID: String = "default"
    }
}
