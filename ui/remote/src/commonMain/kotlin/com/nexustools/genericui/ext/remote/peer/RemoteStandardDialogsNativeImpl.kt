package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Server-side [StandardDialogsNativeImpl] failing honestly when the Remote UI host does not relay
 * standard OS dialogs.
 */
internal class RemoteStandardDialogsNativeImpl(
    private val backendName: String = "Remote"
) : StandardDialogsNativeImpl {
    override fun showAlert(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        type: BootstrapType,
        okButtonText: String,
        onDismissed: () -> Unit
    ) {
        throw UnsupportedBackendCapabilityException("standardDialogs", backendName)
    }

    override fun showConfirm(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        confirmText: String,
        cancelText: String,
        type: BootstrapType,
        onResult: (Boolean) -> Unit
    ) {
        throw UnsupportedBackendCapabilityException("standardDialogs", backendName)
    }

    override fun showPrompt(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        defaultValue: String,
        placeholder: String,
        confirmText: String,
        cancelText: String,
        onResult: (String?) -> Unit
    ) {
        throw UnsupportedBackendCapabilityException("standardDialogs", backendName)
    }

    override fun showChoice(
        owner: WindowNativeImpl<*>?,
        title: String,
        message: String,
        options: List<String>,
        selectedIndex: Int,
        onResult: (Int?) -> Unit
    ) {
        throw UnsupportedBackendCapabilityException("standardDialogs", backendName)
    }

    override fun showColorChooser(
        owner: WindowNativeImpl<*>?,
        title: String,
        initialColor: RgbaColor,
        onResult: (RgbaColor?) -> Unit
    ) {
        throw UnsupportedBackendCapabilityException("standardDialogs", backendName)
    }

    override fun dispose() {}
}
