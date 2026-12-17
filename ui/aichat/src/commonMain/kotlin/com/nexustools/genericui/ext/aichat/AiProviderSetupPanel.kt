package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.feedback.Alert
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.ext.schema.SchemaForm
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.aitooling.auth.GoogleOAuthManager
import com.nexustools.knode.aitooling.config.AiToolingSettingsSchema
import com.nexustools.knode.aitooling.config.AppConfig
import com.nexustools.knode.aitooling.config.ConfigManager
import com.nexustools.knode.aitooling.config.GeminiOAuthTokens
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamClientHostContext
import com.nexustools.knode.aitooling.providers.AiStreamEvent
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.aitooling.providers.MultiProviderClientConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Schema-driven AI provider configuration panel (`Composite`) rendering
 * [AiToolingSettingsSchema.objectSchema] directly through GenericUI's [SchemaForm], paired with
 * OS secure-storage status indicators, Save/Reset persistence, live Test Connection streaming,
 * and optional Google One OAuth sign-in.
 */
class AiProviderSetupPanel(
    val profile: AiProviderProfile,
    val googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
    var onSaved: ((AppConfig) -> Unit)? = null,
    var onReset: ((AppConfig) -> Unit)? = null,
    var onAuthUrlLaunch: ((String) -> Unit)? = null,
    layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
    private val oauthManagerFactory: ((GoogleOAuthClientCredentials) -> GoogleOAuthManager)? = null
) : Composite(classPrefix = "ai-provider-setup-panel") {

    private val asyncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val rootStack = VStack(SpacingScale.S3)

    val storageStatusRow: HStack = HStack(SpacingScale.S2).apply {
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.flexWrap = FlexWrap.WRAP
    }

    val storageStatusBadge: Badge = Badge(
        text = if (profile.isUsingSecureStorage) {
            "🔒 Keys stored in OS Secure Credential Store"
        } else {
            "⚠️ Keys stored in plain config JSON"
        },
        type = if (profile.isUsingSecureStorage) BootstrapType.SUCCESS else BootstrapType.WARNING,
        pill = true
    )

    val insecureStorageWarningAlert: Alert = Alert(
        message = INSECURE_STORAGE_WARNING_TEXT,
        type = BootstrapType.WARNING,
        dismissible = false
    ).apply {
        isVisible = !profile.isUsingSecureStorage
    }

    val schemaForm: SchemaForm = SchemaForm(
        schema = AiToolingSettingsSchema.objectSchema,
        layoutMode = layoutMode,
        initialData = AiToolingSettingsSchema.toValueMap(profile.currentConfig()),
        showHeader = true
    )

    val statusAlert: Alert = Alert(
        message = "",
        type = BootstrapType.INFO,
        dismissible = false
    ).apply {
        isVisible = false
    }

    val actionsToolbar: HStack = HStack(SpacingScale.S2).apply {
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.flexWrap = FlexWrap.WRAP
    }

    val saveButton: Button = Button("Save", BootstrapType.PRIMARY, BootstrapSize.SM)
    val resetButton: Button = Button("Reset", BootstrapType.SECONDARY, BootstrapSize.SM)
    val testConnectionButton: Button = Button("Test Connection", BootstrapType.INFO, BootstrapSize.SM)
    val googleSignInButton: Button? = googleOAuthCredentials?.let {
        Button("Sign in with Google", BootstrapType.SECONDARY, BootstrapSize.SM)
    }

    init {
        AiChatExtension.ensureStyleSheetRegistered()
        AiToolingSettingsSchema.registerBuiltins()
        addClass("ai-provider-setup-panel")

        restoreSavedDefaultModel(profile.currentConfig())

        storageStatusRow.addChild(storageStatusBadge)

        saveButton.setOnClick {
            asyncScope.launch {
                try {
                    saveAsync()
                } catch (err: Throwable) {
                    if (err is CancellationException || err is Error) throw err
                    GenericUI.runOnUiThread {
                        setStatusMessage(
                            "Failed to save AI configuration: ${err.message ?: err}",
                            BootstrapType.DANGER
                        )
                    }
                }
            }
        }

        resetButton.setOnClick {
            resetToSaved()
        }

        testConnectionButton.setOnClick {
            asyncScope.launch {
                try {
                    testConnectionAsync()
                } catch (err: Throwable) {
                    if (err is CancellationException || err is Error) throw err
                    GenericUI.runOnUiThread {
                        setStatusMessage(
                            "Connection test failed: ${err.message ?: err}",
                            BootstrapType.DANGER
                        )
                    }
                }
            }
        }

        actionsToolbar.addChild(saveButton)
        actionsToolbar.addChild(resetButton)
        actionsToolbar.addChild(testConnectionButton)
        googleSignInButton?.let { btn ->
            btn.setOnClick {
                asyncScope.launch {
                    try {
                        signInWithGoogleAsync()
                    } catch (err: Throwable) {
                        if (err is CancellationException || err is Error) throw err
                        GenericUI.runOnUiThread {
                            setStatusMessage(
                                "Google sign-in failed: ${err.message ?: err}",
                                BootstrapType.DANGER
                            )
                        }
                    }
                }
            }
            actionsToolbar.addChild(btn)
        }

        rootStack.addChild(storageStatusRow)
        rootStack.addChild(insecureStorageWarningAlert)
        rootStack.addChild(schemaForm)
        rootStack.addChild(statusAlert)
        rootStack.addChild(actionsToolbar)
        addCompositeChild(rootStack)
    }

    fun buildConfigFromForm(): AppConfig {
        val base = profile.currentConfig()
        val decoded = AiToolingSettingsSchema.fromValueMap(schemaForm.getData())
        return decoded.copy(
            lmStudioModelContextSizes = base.lmStudioModelContextSizes,
            openProjects = base.openProjects,
            extra = base.extra
        )
    }

    fun bindConfig(config: AppConfig, markAsSaved: Boolean = true) {
        val map = AiToolingSettingsSchema.toValueMap(config)
        schemaForm.setData(map, markAsSaved = markAsSaved)
        if (markAsSaved) {
            restoreSavedDefaultModel(config)
        } else {
            val selectedModel = map["defaultModel"]?.toString()?.trim().orEmpty()
            if (selectedModel.isNotEmpty()) {
                val modelCtrl = schemaForm.findField("defaultModel")
                if (modelCtrl != null && modelCtrl.value?.toString()?.trim() != selectedModel) {
                    modelCtrl.value = selectedModel
                }
            }
        }
        schemaForm.hideBannerMessage()
    }

    suspend fun loadFromProfileAsync(): AppConfig {
        val loaded = profile.loadConfig()
        GenericUI.withUiThread {
            bindConfig(loaded, markAsSaved = true)
            refreshStorageIndicator()
        }
        return loaded
    }

    suspend fun saveAsync(): AppConfig? {
        val validation = GenericUI.withUiThread {
            schemaForm.validateDetailed()
        }
        if (!validation.isValid) {
            GenericUI.withUiThread {
                schemaForm.setError("Please fix the highlighted configuration errors.")
                setStatusMessage("Please resolve validation errors before saving.", BootstrapType.DANGER)
            }
            return null
        }

        val candidate = GenericUI.withUiThread {
            buildConfigFromForm()
        }
        val saved = profile.saveConfig(candidate)
        GenericUI.withUiThread {
            schemaForm.hideBannerMessage()
            schemaForm.save()
            setStatusMessage("AI provider configuration saved.", BootstrapType.SUCCESS)
            onSaved?.invoke(saved)
        }
        return saved
    }

    fun resetToSaved(): AppConfig {
        schemaForm.reset()
        val current = profile.currentConfig()
        restoreSavedDefaultModel(current)
        schemaForm.hideBannerMessage()
        setStatusMessage("Reverted unsaved configuration changes.", BootstrapType.INFO)
        onReset?.invoke(current)
        return current
    }

    suspend fun resetAsync(): AppConfig {
        val reloaded = profile.loadConfig()
        GenericUI.withUiThread {
            bindConfig(reloaded, markAsSaved = true)
            setStatusMessage("Configuration reset to saved values.", BootstrapType.INFO)
            onReset?.invoke(reloaded)
        }
        return reloaded
    }

    suspend fun testConnectionAsync(): AiConnectionTestResult {
        val validation = GenericUI.withUiThread {
            schemaForm.validateDetailed()
        }
        if (!validation.isValid) {
            val msg = "Please fix validation errors before testing the connection."
            GenericUI.withUiThread {
                schemaForm.setError(msg)
                setStatusMessage(msg, BootstrapType.DANGER)
            }
            return AiConnectionTestResult(
                success = false,
                providerDisplayName = "",
                modelName = "",
                message = msg
            )
        }

        val candidate = GenericUI.withUiThread {
            buildConfigFromForm()
        }
        if (!profile.isConfigReady(candidate)) {
            val msg = "Select an AI provider and configure credentials before testing the connection."
            GenericUI.withUiThread {
                setStatusMessage(msg, BootstrapType.WARNING)
            }
            return AiConnectionTestResult(
                success = false,
                providerDisplayName = candidate.activeProvider,
                modelName = "",
                message = msg
            )
        }

        val hostCtx = object : AiStreamClientHostContext {
            override val configManager: ConfigManager
                get() = profile.configManager

            override fun getClientConfig(): MultiProviderClientConfig =
                MultiProviderClientConfig.fromAppConfig(candidate)
        }
        val client = LmStudioAiClient(hostCtx)
        val displayName = client.getProviderDisplayName()
        val modelName = client.getModelName()

        GenericUI.withUiThread {
            setStatusMessage("Testing connection to $displayName ($modelName)...", BootstrapType.INFO)
        }

        val responseText = StringBuilder()
        var streamError: String? = null
        client.streamChatCompletion(
            messages = listOf(AiChatMessage(role = "user", content = TEST_PROMPT)),
            reasoningMode = AiReasoningMode.NONE,
            onEvent = { event ->
                when (event) {
                    is AiStreamEvent.Delta -> event.content?.let { responseText.append(it) }
                    is AiStreamEvent.Error -> streamError = event.message
                    is AiStreamEvent.Done -> Unit
                }
            }
        )

        val err = streamError
        val result = if (err != null) {
            AiConnectionTestResult(
                success = false,
                providerDisplayName = displayName,
                modelName = modelName,
                message = err
            )
        } else {
            val preview = responseText.toString().trim()
            val detail = if (preview.isNotEmpty()) " Response: ${preview.take(80)}" else ""
            AiConnectionTestResult(
                success = true,
                providerDisplayName = displayName,
                modelName = modelName,
                message = "Connected to $displayName ($modelName).$detail",
                responsePreview = preview
            )
        }

        GenericUI.withUiThread {
            setStatusMessage(
                result.message,
                if (result.success) BootstrapType.SUCCESS else BootstrapType.DANGER
            )
        }
        return result
    }

    suspend fun signInWithGoogleAsync(): GeminiOAuthTokens {
        val creds = googleOAuthCredentials ?: throw IllegalStateException(
            "Google OAuth client credentials were not provided to AiProviderSetupPanel."
        )
        val manager = oauthManagerFactory?.invoke(creds) ?: GoogleOAuthManager(
            clientId = creds.clientId,
            clientSecret = creds.clientSecret,
            redirectPort = creds.redirectPort,
            webStartUrl = creds.webStartUrl,
            tokenUrl = creds.tokenUrl,
            authUrl = creds.authUrl
        )

        GenericUI.withUiThread {
            setStatusMessage("Starting Google OAuth sign-in...", BootstrapType.INFO)
        }

        val tokens = manager.startOAuthFlow { authUrl ->
            GenericUI.runOnUiThread {
                onAuthUrlLaunch?.invoke(authUrl)
                setStatusMessage("Open browser to sign in with Google: $authUrl", BootstrapType.INFO)
            }
        }

        val current = GenericUI.withUiThread {
            buildConfigFromForm()
        }
        val updated = current.copy(
            activeProvider = ProviderType.GEMINI_GOOGLE_ONE.wireId,
            gemini = current.gemini.copy(oauthTokens = tokens)
        )
        val saved = profile.saveConfig(updated)
        GenericUI.withUiThread {
            bindConfig(saved, markAsSaved = true)
            setStatusMessage("Signed in with Google (${ProviderType.GEMINI_GOOGLE_ONE.wireId}).", BootstrapType.SUCCESS)
            onSaved?.invoke(saved)
        }
        return tokens
    }

    fun setStatusMessage(message: String, type: BootstrapType = BootstrapType.INFO) {
        statusAlert.messageText.text = message
        statusAlert.bootstrap.type = type
        statusAlert.isVisible = message.isNotBlank()
    }

    fun clearStatusMessage() {
        statusAlert.messageText.text = ""
        statusAlert.isVisible = false
    }

    fun refreshStorageIndicator() {
        val secure = profile.isUsingSecureStorage
        storageStatusBadge.text = if (secure) {
            "🔒 Keys stored in OS Secure Credential Store"
        } else {
            "⚠️ Keys stored in plain config JSON"
        }
        storageStatusBadge.bootstrap.type = if (secure) BootstrapType.SUCCESS else BootstrapType.WARNING
        insecureStorageWarningAlert.isVisible = !secure
    }

    private fun restoreSavedDefaultModel(config: AppConfig) {
        val savedMap = AiToolingSettingsSchema.toValueMap(config)
        val savedModel = savedMap["defaultModel"]?.toString()?.trim().orEmpty()
        if (savedModel.isNotEmpty()) {
            val modelCtrl = schemaForm.findField("defaultModel")
            if (modelCtrl != null && modelCtrl.value?.toString()?.trim() != savedModel) {
                modelCtrl.setValueAndSaved(savedModel)
            }
        }
    }

    override fun dispose() {
        if (isDisposed) return
        asyncScope.cancel()
        super.dispose()
    }

    companion object {
        const val TEST_PROMPT: String = "Reply with OK."
        const val INSECURE_STORAGE_WARNING_TEXT: String =
            "OS secure credential storage is unavailable on this backend. API keys and OAuth tokens are stored in plain config JSON."
    }
}
