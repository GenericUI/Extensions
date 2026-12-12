package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.window.IWindow

interface PipBackend {
    val capabilities: PipCapabilities
    val isInPipMode: Boolean
    /**
     * `true` when this backend reparents the PiP target into a separate floating container or
     * Document PiP window while leaving the host window at its normal size.
     */
    val reparentsTargetOutOfHostWindow: Boolean
        get() = false
    fun supportsComponent(component: AbstractComponent): Boolean
    fun attachHost(window: IWindow?, fragment: Fragment?, helper: FragmentPipHelper)
    fun detachHost()
    fun syncSessionState()
    fun enterPip(): Boolean
    fun exitPip(): Boolean
}
