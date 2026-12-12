package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.overlay.Modal
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.aitooling.config.AppConfig

/**
 * Modal dialog wrapping [AiProviderSetupPanel] so applications and [AiChatContainer] can present
 * the full `AiToolingSettingsSchema`-driven configuration flow on demand.
 */
open class AiProviderSetupModal(
    val profile: AiProviderProfile,
    googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
    title: String = DEFAULT_TITLE,
    layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
    var closeOnSave: Boolean = false,
    var onSaved: ((AppConfig) -> Unit)? = null,
    onAuthUrlLaunch: ((String) -> Unit)? = null
) : Modal(title = title) {

    val setupPanel: AiProviderSetupPanel = AiProviderSetupPanel(
        profile = profile,
        googleOAuthCredentials = googleOAuthCredentials,
        layoutMode = layoutMode,
        onAuthUrlLaunch = onAuthUrlLaunch
    )

    private val bodyScrollView: ScrollView = ScrollView().apply {
        addChild(setupPanel)
    }

    init {
        addClass("ai-provider-setup-modal")
        setupPanel.onSaved = { saved ->
            onSaved?.invoke(saved)
            if (closeOnSave) {
                close()
            }
        }
        addChild(bodyScrollView)
        addCloseButton("Close")
    }

    companion object {
        const val DEFAULT_TITLE: String = "Configure AI Provider"
    }
}
