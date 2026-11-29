package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl

/**
 * Server-side [FileBrowserDialogNativeImpl].
 */
class RemoteFileBrowserDialogNativeImpl : FileBrowserDialogNativeImpl {
    override fun showFileBrowser(
        parentWindow: WindowNativeImpl<*>?,
        request: FileBrowserRequest,
        callback: FileBrowserCallback
    ) {
        callback.onCancelled()
    }

    override fun dispose() {}
}
