package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl

/**
 * Server-side [NavbarNativeImpl] synchronizing navigation brand title/icon/visibility to client.
 */
class RemoteNavbarNativeImpl(
    componentId: String,
    session: RemoteServerSessionBridge
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.NAVBAR,
    componentClassPrefix = "",
    htmlTag = "genericui:navbar",
    session = session
), NavbarNativeImpl<String> {

    private var brandTitleState: String = ""
    private var brandIconState: String? = null
    private var showBrandState: Boolean? = null

    override fun setBrandTitle(title: String) {
        brandTitleState = title
        emitProps(RemotePropEntry.ofString("brandTitle", title))
    }

    override fun getBrandTitle(): String = brandTitleState

    override fun setBrandIcon(icon: String?) {
        brandIconState = icon
        emitProps(RemotePropEntry.ofString("brandIcon", icon))
    }

    override fun getBrandIcon(): String? = brandIconState

    override fun setShowBrand(show: Boolean?) {
        showBrandState = show
        if (show == null) {
            emitProps(RemotePropEntry.ofNull("showBrand"))
        } else {
            emitProps(RemotePropEntry.ofBoolean("showBrand", show))
        }
    }

    override fun getShowBrand(): Boolean? = showBrandState
}
