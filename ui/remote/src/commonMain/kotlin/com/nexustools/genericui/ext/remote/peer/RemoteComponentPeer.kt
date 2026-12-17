package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Shared interactive [StyledVisualSpec] state holder used by styled remote peer implementations.
 */
internal class RemoteInteractiveVisualsState(
    private val syncFn: (
        base: StyledVisualSpec?,
        hover: StyledVisualSpec?,
        focus: StyledVisualSpec?,
        active: StyledVisualSpec?,
        disabled: StyledVisualSpec?
    ) -> Unit
) {
    var baseVisuals: StyledVisualSpec = StyledVisualSpec()
    var hoverVisuals: StyledVisualSpec? = null
    var focusVisuals: StyledVisualSpec? = null
    var activeVisuals: StyledVisualSpec? = null
    var disabledVisuals: StyledVisualSpec? = null

    fun sync() {
        syncFn(baseVisuals, hoverVisuals, focusVisuals, activeVisuals, disabledVisuals)
    }

    fun updateBase(visuals: StyledVisualSpec) {
        baseVisuals = visuals
        sync()
    }

    fun updateHover(visuals: StyledVisualSpec?) {
        hoverVisuals = visuals
        sync()
    }

    fun updateFocus(visuals: StyledVisualSpec?) {
        focusVisuals = visuals
        sync()
    }

    fun updateActive(visuals: StyledVisualSpec?) {
        activeVisuals = visuals
        sync()
    }

    fun updateDisabled(visuals: StyledVisualSpec?) {
        disabledVisuals = visuals
        sync()
    }
}

/**
 * Unified internal peer collapsing boilerplate property-forwarding remote widgets (`Container`,
 * `Divider`, `MenuBar`, `ScrollView`, `Button`, `Checkbox`, and shared visual/prop helpers for
 * specialized peers) onto one implementation while preserving the exact wire protocol.
 */
internal open class RemoteComponentPeer(
    componentId: String,
    kind: RemoteComponentKind,
    componentClassPrefix: String,
    htmlTag: String,
    session: RemoteServerSessionBridge,
    initialProps: List<RemotePropEntry> = emptyList()
) : RemoteBaseContainerNativeImpl(
    componentId = componentId,
    kind = kind,
    componentClassPrefix = componentClassPrefix,
    htmlTag = htmlTag,
    session = session,
    initialProps = initialProps
), ContainerNativeImpl<String>,
    DividerNativeImpl<String>,
    MenuBarNativeImpl<String>,
    ScrollViewNativeImpl<String>,
    ButtonNativeImpl<String>,
    CheckboxNativeImpl<String> {

    private var textState: String = ""
    private var iconState: String? = null
    private var labelState: String = ""
    private var checkedState: Boolean = false
    private var onCheckedChangedListener: ((Boolean) -> Unit)? = null

    protected val visualState = RemoteInteractiveVisualsState { base, hover, focus, active, disabled ->
        syncVisualStates(base, hover, focus, active, disabled)
    }

    protected fun emitBoolProp(key: String, value: Boolean) =
        emitProps(RemotePropEntry.ofBoolean(key, value))

    protected fun emitIntProp(key: String, value: Int) =
        emitProps(RemotePropEntry.ofInt(key, value))

    protected fun emitNullableIntProp(key: String, value: Int?) {
        if (value == null) emitProps(RemotePropEntry.ofNull(key)) else emitProps(RemotePropEntry.ofInt(key, value))
    }

    protected fun emitFloatProp(key: String, value: Float) =
        emitProps(RemotePropEntry.ofFloat(key, value))

    protected fun emitDoubleProp(key: String, value: Double) =
        emitProps(RemotePropEntry.ofDouble(key, value))

    protected fun emitStringProp(key: String, value: String?) =
        emitProps(RemotePropEntry.ofString(key, value))

    protected fun emitNullableBoolProp(key: String, value: Boolean?) {
        if (value == null) emitProps(RemotePropEntry.ofNull(key)) else emitProps(RemotePropEntry.ofBoolean(key, value))
    }

    override fun scrollToBottom() {
        emitBoolProp("scrollToBottom", true)
    }

    override fun setText(text: String) {
        textState = text
        emitStringProp("text", text)
    }

    override fun getText(): String = textState

    override fun setIcon(icon: String?) {
        iconState = icon
        emitStringProp("icon", icon)
    }

    override fun getIcon(): String? = iconState

    override fun setLabel(label: String) {
        labelState = label
        emitStringProp("label", label)
    }

    override fun getLabel(): String = labelState

    override fun setChecked(checked: Boolean) {
        checkedState = checked
        emitBoolProp("checked", checked)
    }

    override fun isChecked(): Boolean = checkedState

    override fun setOnCheckedChanged(listener: ((Boolean) -> Unit)?) {
        onCheckedChangedListener = listener
    }

    override fun handleSpecificEvent(event: RemoteEventMessage) {
        if (event.eventKind == RemoteEventKind.CHECKED_CHANGED) {
            checkedState = event.boolValue
            onCheckedChangedListener?.invoke(event.boolValue)
        } else {
            super.handleSpecificEvent(event)
        }
    }
}
