package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.permission.PermissionId

/**
 * Server-side [PermissionManagerNativeImpl] failing honestly when the Remote UI host does not relay
 * OS-local permission queries or prompts.
 */
internal class RemotePermissionManagerNativeImpl(
    private val backendName: String = "Remote"
) : PermissionManagerNativeImpl {
    override fun checkPermission(permission: PermissionId): PermissionStatus {
        throw UnsupportedBackendCapabilityException("permissions", backendName)
    }

    override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
        throw UnsupportedBackendCapabilityException("permissions", backendName)
    }

    override fun dispose() {}
}
