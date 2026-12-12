package com.nexustools.genericui.ext.media

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider

internal actual fun installPlatformDefaultMediaProvidersIfNeeded() {
    val factory = GenericUI.activeFactory ?: return
    if (factory.backendTarget == BackendTarget.Swing || factory.unwrapHostFactory().backendTarget == BackendTarget.Swing) {
        SwingMediaExtensionProvider.install()
    }
}
