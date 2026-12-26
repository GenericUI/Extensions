package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.schema.SchemaGroupController
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.DefaultUserDirectoryNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SecureCredentialStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.knode.aitooling.catalog.ModelInfo
import com.nexustools.knode.aitooling.config.AiToolingSettingsSchema
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiProviderRegistry
import com.nexustools.knode.aitooling.providers.AiStreamEvent
import com.nexustools.knode.aitooling.providers.CustomAiServiceAdapter
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.SchemaRegistry

private class InMemorySecureFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "test-secure-factory"
    override val supportsSecureCredentialStore: Boolean = true
    override val supportsDialogWindows: Boolean = false

    val secretsByService: MutableMap<String, MutableMap<String, String>> = LinkedHashMap()
    val directoriesByKey: MutableMap<String, DefaultUserDirectoryNativeImpl> = LinkedHashMap()

    override fun createSecureCredentialStore(serviceName: String): SecureCredentialStoreNativeImpl {
        val bucket = secretsByService.getOrPut(serviceName) { LinkedHashMap() }
        return object : SecureCredentialStoreNativeImpl {
            override val serviceName: String = serviceName
            override var isDisposed: Boolean = false

            override suspend fun get(account: String): String? = bucket[account]

            override suspend fun set(account: String, secret: String) {
                bucket[account] = secret
            }

            override suspend fun delete(account: String): Boolean = bucket.remove(account) != null

            override fun dispose() {
                isDisposed = true
            }
        }
    }

    override fun createConfigDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        directoriesByKey.getOrPut("$appName::$subdirectory") {
            DefaultUserDirectoryNativeImpl(appName = appName, subdirectory = subdirectory, scheme = "config")
        }

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Headless setup test factory")
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = unsupported()
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsupported()
    override fun createMenu(): MenuNativeImpl<*> = unsupported()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unsupported()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsupported()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsupported()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsupported()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsupported()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsupported()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsupported()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsupported()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = unsupported()
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

@JestSuite
val aiProviderSetupSuite: JestSuiteNode = jestSuite("AiProviderSetupTest") {

    var savedStreamHandler: (suspend (
        com.nexustools.knode.aitooling.providers.AiStreamRequestPayload,
        String,
        suspend (AiStreamEvent) -> Unit,
        com.nexustools.knode.events.KNodeAbortSignal?
    ) -> Unit)? = null
    var previousOpenAiAdapter: CustomAiServiceAdapter? = null
    var previousLmStudioAdapter: CustomAiServiceAdapter? = null

    beforeEach {
        savedStreamHandler = LmStudioAiClient.customStreamHandler
        previousOpenAiAdapter = AiProviderRegistry.getProvider(ProviderType.OPENAI.wireId)
        previousLmStudioAdapter = AiProviderRegistry.getProvider(ProviderType.LM_STUDIO.wireId)
        AiProviderRegistry.register(object : CustomAiServiceAdapter {
            override val providerId: String = ProviderType.OPENAI.wireId
            override val displayName: String = "OpenAI"
            override val defaultModel: String = "gpt-4o"
            override val requiresApiKey: Boolean = true
            override val fallbackModels: List<ModelInfo> = listOf(
                ModelInfo(id = "gpt-4o", name = "GPT-4o", contextWindow = 128000),
                ModelInfo(id = "gpt-4o-mini", name = "GPT-4o Mini", contextWindow = 128000)
            )
        })
        AiProviderRegistry.register(object : CustomAiServiceAdapter {
            override val providerId: String = ProviderType.LM_STUDIO.wireId
            override val displayName: String = "LM Studio"
            override val defaultBaseUrl: String = "http://localhost:1234"
            override val supportsBaseUrl: Boolean = true
        })
    }

    afterEach {
        LmStudioAiClient.customStreamHandler = savedStreamHandler
        previousOpenAiAdapter?.let(AiProviderRegistry::register)
            ?: AiProviderRegistry.unregister(ProviderType.OPENAI.wireId)
        previousLmStudioAdapter?.let(AiProviderRegistry::register)
            ?: AiProviderRegistry.unregister(ProviderType.LM_STUDIO.wireId)
        GenericUI.resetForTests()
    }

    it("AiProviderSetupPanel renders AiToolingSettingsSchema via SchemaForm with conditional sections and plain fallback warning", timeoutMs = 8000L) {
        val plainFactory = object : NativeFactory by InMemorySecureFactory() {
            override val supportsSecureCredentialStore: Boolean = false
        }
        val profile = AiProviderProfile(
            profileId = "plain-setup",
            appName = "SetupSuite",
            factory = plainFactory
        )
        expect(profile.isUsingSecureStorage).toBe(false)

        val panel = AiProviderSetupPanel(profile = profile)
        expect(panel.schemaForm.schema.id).toBe(AiToolingSettingsSchema.SCHEMA_ID)
        expect(SchemaRegistry.getById(AiToolingSettingsSchema.SCHEMA_ID)).toBeNotNull()
        expect(panel.insecureStorageWarningAlert.isVisible).toBe(true)
        expect(panel.storageStatusBadge.text).toContain("plain config JSON")

        val providerField = panel.schemaForm.findField("activeProvider")
        val modelField = panel.schemaForm.findField("defaultModel")
        val openaiGroup = panel.schemaForm.findField("openai") as SchemaGroupController
        val claudeGroup = panel.schemaForm.findField("claude") as SchemaGroupController
        val geminiGroup = panel.schemaForm.findField("gemini") as SchemaGroupController
        val lmStudioGroup = panel.schemaForm.findField("lmStudioTarget") as SchemaGroupController
        expect(providerField).toBeNotNull()
        expect(modelField).toBeNotNull()
        expect(panel.schemaForm.findField("defaultReasoningLevel")).toBeNotNull()
        expect(panel.schemaForm.findField("customPricing")).toBeNotNull()

        // Initially unconfigured: provider groups are hidden
        expect(openaiGroup.isVisible).toBe(false)
        expect(claudeGroup.isVisible).toBe(false)
        expect(lmStudioGroup.isVisible).toBe(false)

        // Switching activeProvider toggles conditional SchemaGroupSpec visibility
        providerField!!.value = ProviderType.OPENAI.wireId
        expect(openaiGroup.isVisible).toBe(true)
        expect(claudeGroup.isVisible).toBe(false)
        expect(modelField!!.value).toBe("gpt-4o")

        providerField.value = ProviderType.GEMINI.wireId
        expect(openaiGroup.isVisible).toBe(false)
        expect(geminiGroup.isVisible).toBe(true)

        // Edit OpenAI credentials, save via plain config store, edit again, and reset
        providerField.value = ProviderType.OPENAI.wireId
        panel.schemaForm.findField("openai.apiKey")?.value = "sk-plain-123"
        modelField.value = "gpt-4o-mini"

        val saved = panel.saveAsync()
        expect(saved).toBeNotNull()
        expect(saved?.activeProvider).toBe("openai")
        expect(saved?.openai?.apiKey).toBe("sk-plain-123")
        expect(saved?.openai?.model).toBe("gpt-4o-mini")
        expect(panel.statusAlert.isVisible).toBe(true)

        val persistedJson = profile.storage.readText().orEmpty()
        expect(persistedJson).toContain("sk-plain-123")

        // Modify unsaved state and click Reset
        panel.schemaForm.findField("openai.apiKey")?.value = "sk-unsaved-edit"
        panel.resetButton.triggerClick()
        expect(panel.schemaForm.findField("openai.apiKey")?.value).toBe("sk-plain-123")
        expect(panel.schemaForm.findField("defaultModel")?.value).toBe("gpt-4o-mini")
    }

    it("AiProviderSetupPanel routes secrets through SecureCredentialStore when available and hides warning badge", timeoutMs = 8000L) {
        val secureFactory = InMemorySecureFactory()
        val profile = AiProviderProfile(
            profileId = "secure-setup",
            appName = "SetupSuite",
            factory = secureFactory
        )
        expect(profile.isUsingSecureStorage).toBe(true)

        val panel = AiProviderSetupPanel(
            profile = profile
        )
        expect(panel.insecureStorageWarningAlert.isVisible).toBe(false)
        expect(panel.storageStatusBadge.text).toContain("Secure Credential Store")

        panel.schemaForm.findField("activeProvider")?.value = ProviderType.OPENAI.wireId
        panel.schemaForm.findField("openai.apiKey")?.value = "sk-vault-secret-999"
        panel.schemaForm.findField("defaultModel")?.value = "gpt-4o-mini"

        val saved = panel.saveAsync()
        expect(saved?.openai?.apiKey).toBe("sk-vault-secret-999")

        // Secret was stored in SecureCredentialStore and redacted from config JSON
        val serviceSecrets = secureFactory.secretsByService["SetupSuite.aichat.secure-setup"]
        expect(serviceSecrets?.get("openai.apiKey")).toBe("sk-vault-secret-999")
        val rawConfigJson = profile.storage.readText().orEmpty()
        expect(rawConfigJson.contains("sk-vault-secret-999")).toBe(false)

        // Reload into a fresh AiProviderProfile and AiProviderSetupPanel
        val reloadedProfile = AiProviderProfile(
            profileId = "secure-setup",
            appName = "SetupSuite",
            factory = secureFactory
        )
        val reloaded = reloadedProfile.loadConfig()
        expect(reloaded.activeProvider).toBe("openai")
        expect(reloaded.openai.apiKey).toBe("sk-vault-secret-999")
        expect(reloaded.openai.model).toBe("gpt-4o-mini")

        val reloadedPanel = AiProviderSetupPanel(profile = reloadedProfile)
        expect(reloadedPanel.schemaForm.findField("openai.apiKey")?.value).toBe("sk-vault-secret-999")
        expect(reloadedPanel.schemaForm.findField("defaultModel")?.value).toBe("gpt-4o-mini")
    }

    it("AiProviderSetupPanel Test Connection executes a minimal streamed prompt and reports success or failure", timeoutMs = 8000L) {
        val profile = AiProviderProfile(
            profileId = "conn-test",
            appName = "SetupSuite",
            factory = InMemorySecureFactory()
        )
        val panel = AiProviderSetupPanel(profile = profile)

        // Unconfigured connection test returns false cleanly
        val unconfiguredResult = panel.testConnectionAsync()
        expect(unconfiguredResult.success).toBe(false)
        expect(panel.statusAlert.isVisible).toBe(true)

        panel.schemaForm.findField("activeProvider")?.value = ProviderType.OPENAI.wireId
        panel.schemaForm.findField("openai.apiKey")?.value = "sk-conn-ok"

        LmStudioAiClient.customStreamHandler = { payload, _, onEvent, _ ->
            expect(payload.reasoningEffort).toBe("none")
            onEvent(AiStreamEvent.Delta(content = "OK"))
            onEvent(AiStreamEvent.Done)
        }
        val okRes = panel.testConnectionAsync()
        expect(okRes.success).toBe(true)
        expect(okRes.responsePreview).toBe("OK")
        expect(panel.statusAlert.messageText.text).toContain("Connected")

        LmStudioAiClient.customStreamHandler = { _, _, onEvent, _ ->
            onEvent(AiStreamEvent.Error("401 Unauthorized"))
        }
        val errRes = panel.testConnectionAsync()
        expect(errRes.success).toBe(false)
        expect(errRes.message).toContain("401 Unauthorized")
        expect(panel.statusAlert.messageText.text).toContain("401 Unauthorized")
    }

    it("Unconfigured AiChatContainer shows Configure AI provider CTA with zero canned reply and opens AiProviderSetupModal", timeoutMs = 8000L) {
        val profile = AiProviderProfile(
            profileId = "unconfigured-cta",
            appName = "SetupSuite",
            factory = InMemorySecureFactory()
        )
        val chat = AiChatContainer(profile = profile)
        expect(chat.isProviderConfigured).toBe(false)
        expect(chat.unconfiguredBanner.isVisible).toBe(true)
        expect(chat.configureProviderButton.text).toBe("Configure AI provider")

        // Zero canned fallback reply when unconfigured
        LmStudioAiClient.customStreamHandler = null
        val result = chat.submitPrompt("Hello without config")
        expect(result).toBeNull()
        expect(chat.getTimelineEntries().last().isError).toBe(true)
        expect(chat.getTimelineEntries().last().content).toContain("not configured")

        // Verify AiProviderSetupModal wraps AiProviderSetupPanel and updates chat upon saving
        val modal = AiProviderSetupModal(
            profile = profile,
            closeOnSave = false,
            onSaved = {
                chat.refreshToolbarSummary()
            }
        )
        modal.setupPanel.schemaForm.findField("activeProvider")?.value = ProviderType.LM_STUDIO.wireId
        modal.setupPanel.schemaForm.findField("lmStudioTarget.baseUrl")?.value = "http://localhost:1234"
        modal.setupPanel.saveAsync()

        expect(chat.isProviderConfigured).toBe(true)
        expect(chat.unconfiguredBanner.isVisible).toBe(false)
        expect(chat.connectionStatusBadge.text).toContain("LM Studio")
    }
}
