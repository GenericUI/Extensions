package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl

/**
 * Server-side [FileBrowserDialogNativeImpl] failing honestly when the Remote UI host does not relay
 * OS-local file browser dialogs.
 */
internal class RemoteFileBrowserDialogNativeImpl(
    private val backendName: String = "Remote"
) : FileBrowserDialogNativeImpl {
    override fun showFileBrowser(
        parentWindow: WindowNativeImpl<*>?,
        request: FileBrowserRequest,
        callback: FileBrowserCallback
    ) {
        throw UnsupportedBackendCapabilityException("fileBrowserDialog", backendName)
    }

    override fun dispose() {}
}
