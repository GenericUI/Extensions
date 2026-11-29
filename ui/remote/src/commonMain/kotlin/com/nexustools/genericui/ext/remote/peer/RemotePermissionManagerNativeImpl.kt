package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.enums.system.PermissionType
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl

/**
 * Server-side [PermissionManagerNativeImpl].
 */
class RemotePermissionManagerNativeImpl : PermissionManagerNativeImpl {
    override fun checkPermission(permission: PermissionType): PermissionStatus = PermissionStatus.DENIED

    override fun requestPermission(permission: PermissionType, onResult: (PermissionStatus) -> Unit) {
        onResult(PermissionStatus.DENIED)
    }

    override fun dispose() {}
}
