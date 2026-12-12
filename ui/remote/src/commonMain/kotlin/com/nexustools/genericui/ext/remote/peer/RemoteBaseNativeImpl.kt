package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.protocol.RemoteStylePayload
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationKind
import com.nexustools.genericui.ext.remote.protocol.RemoteTreeMutationMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdatePropsMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteUpdateStyleMessage
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.StyledVisualSpec

/**
 * Base server-side [NativeImpl] backed by a remote client peer via [RemoteServerSessionBridge].
 * Emits component creation on instantiation and synchronizes props, styles, attributes, and
 * incoming UI/pointer/key events across the binary transport without streaming pixels.
 */
open class RemoteBaseNativeImpl(
    val componentId: String,
    val kind: RemoteComponentKind,
    override val componentClassPrefix: String,
    val htmlTag: String,
    val session: RemoteServerSessionBridge,
    initialProps: List<RemotePropEntry> = emptyList(),
    val extensionKey: String? = null
) : NativeImpl<String> {

    override val nativeWidget: String
        get() = componentId

    private var classString: String = ""
    private var visibleState: Boolean = true
    private var enabledState: Boolean = true
    private var focusableState: Boolean = true
    private var hoveredState: Boolean = false
    private var focusedState: Boolean = false
    private var activePressedState: Boolean = false
    private var tooltipTextState: String? = null
    private val attributeMap = linkedMapOf<String, String>()
    private var lastStylePayload: RemoteStylePayload? = null
    private var disposed: Boolean = false

    private var onClickListener: (() -> Unit)? = null
    private var onDoubleClickListener: (() -> Unit)? = null
    private var onContextMenuListener: ((PointerEvent) -> Unit)? = null
    private var onPointerDownListener: ((PointerEvent) -> Unit)? = null
    private var onPointerMoveListener: ((PointerEvent) -> Unit)? = null
    private var onPointerUpListener: ((PointerEvent) -> Unit)? = null
    private var onPointerEnterListener: ((PointerEvent) -> Unit)? = null
    private var onPointerLeaveListener: ((PointerEvent) -> Unit)? = null
    private var onWheelListener: ((WheelEvent) -> Unit)? = null
    private var onKeyDownListener: ((KeyEvent) -> Unit)? = null
    private var onKeyUpListener: ((KeyEvent) -> Unit)? = null

    init {
        session.emitCreateComponent(
            componentId = componentId,
            kind = kind,
            classPrefix = componentClassPrefix,
            htmlTag = htmlTag,
            extensionKey = extensionKey,
            initProps = initialProps
        )
        session.registerEventListener(componentId) { event ->
            dispatchRemoteEvent(event)
        }
    }

    protected fun emitProps(vararg entries: RemotePropEntry) {
        if (disposed || entries.isEmpty()) return
        session.send(RemoteUpdatePropsMessage(componentId = componentId, props = entries.toList()))
    }

    protected fun emitStyleUpdate(overridePayload: RemoteStylePayload? = lastStylePayload) {
        if (disposed) return
        lastStylePayload = overridePayload
        session.send(
            RemoteUpdateStyleMessage(
                componentId = componentId,
                customClasses = classString,
                visible = visibleState,
                enabled = enabledState,
                focusable = focusableState,
                tooltipText = tooltipTextState,
                attributes = LinkedHashMap(attributeMap),
                stylePayload = overridePayload
            )
        )
    }

    protected fun syncVisualStates(
        base: StyledVisualSpec?,
        hover: StyledVisualSpec?,
        focus: StyledVisualSpec?,
        active: StyledVisualSpec?,
        disabled: StyledVisualSpec?
    ) {
        val current = lastStylePayload ?: RemoteStylePayload()
        emitStyleUpdate(
            current.copy(
                styledBaseVisuals = RemoteStyleMapper.toVisualSnapshot(base) ?: current.styledBaseVisuals,
                styledHoverVisuals = RemoteStyleMapper.toVisualSnapshot(hover) ?: current.styledHoverVisuals,
                styledFocusVisuals = RemoteStyleMapper.toVisualSnapshot(focus) ?: current.styledFocusVisuals,
                styledActiveVisuals = RemoteStyleMapper.toVisualSnapshot(active) ?: current.styledActiveVisuals,
                styledDisabledVisuals = RemoteStyleMapper.toVisualSnapshot(disabled) ?: current.styledDisabledVisuals
            )
        )
    }

    override fun setClass(className: String) {
        classString = className.trim()
        emitStyleUpdate()
    }

    override fun getClass(): String = classString

    override fun addClass(className: String) {
        val tokens = getClasses().toMutableSet()
        val incoming = className.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.addAll(incoming)) {
            classString = tokens.joinToString(" ")
            emitStyleUpdate()
        }
    }

    override fun removeClass(className: String) {
        val tokens = getClasses().toMutableSet()
        val target = className.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()
        if (tokens.removeAll(target)) {
            classString = tokens.joinToString(" ")
            emitStyleUpdate()
        }
    }

    override fun hasClass(className: String): Boolean = className in getClasses()

    override fun setVisible(visible: Boolean) {
        if (visibleState != visible) {
            visibleState = visible
            emitStyleUpdate()
        }
    }

    override fun isVisible(): Boolean = visibleState

    override fun setEnabled(enabled: Boolean) {
        if (enabledState != enabled) {
            enabledState = enabled
            emitStyleUpdate()
        }
    }

    override fun isEnabled(): Boolean = enabledState

    override fun setFocusable(focusable: Boolean) {
        if (focusableState != focusable) {
            focusableState = focusable
            emitStyleUpdate()
        }
    }

    override fun isFocusable(): Boolean = focusableState

    override fun setHoveredState(hovered: Boolean) {
        hoveredState = hovered
    }

    override fun isHoveredState(): Boolean = hoveredState

    override fun setFocusedState(focused: Boolean) {
        focusedState = focused
    }

    override fun isFocusedState(): Boolean = focusedState

    override fun setActivePressedState(active: Boolean) {
        activePressedState = active
    }

    override fun isActivePressedState(): Boolean = activePressedState

    override fun setTooltipText(tooltip: String?) {
        if (tooltipTextState != tooltip) {
            tooltipTextState = tooltip
            emitStyleUpdate()
        }
    }

    override fun getTooltipText(): String? = tooltipTextState

    override fun setAttribute(name: String, value: String?) {
        val changed = if (value == null) {
            attributeMap.remove(name) != null
        } else {
            attributeMap.put(name, value) != value
        }
        if (changed) {
            emitStyleUpdate()
        }
    }

    override fun getBounds(): Rect = Rect.ZERO

    override fun applyComputedStyle(style: ComputedStyle) {
        val merged = RemoteStyleMapper.mergeComputed(lastStylePayload, style)
        emitStyleUpdate(merged)
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        val merged = RemoteStyleMapper.mergeComponentStyle(lastStylePayload, style)
        emitStyleUpdate(merged)
    }

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        val merged = RemoteStyleMapper.mergeBootstrap(lastStylePayload, bootstrap)
        emitStyleUpdate(merged)
    }

    override fun setOnClick(listener: (() -> Unit)?) {
        onClickListener = listener
    }

    override fun setOnDoubleClick(listener: (() -> Unit)?) {
        onDoubleClickListener = listener
    }

    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {
        onContextMenuListener = listener
    }

    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {
        onPointerDownListener = listener
    }

    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {
        onPointerMoveListener = listener
    }

    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {
        onPointerUpListener = listener
    }

    override fun setOnPointerEnter(listener: ((PointerEvent) -> Unit)?) {
        onPointerEnterListener = listener
    }

    override fun setOnPointerLeave(listener: ((PointerEvent) -> Unit)?) {
        onPointerLeaveListener = listener
    }

    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {
        onWheelListener = listener
    }

    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {
        onKeyDownListener = listener
    }

    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {
        onKeyUpListener = listener
    }

    private fun toPointerEvent(event: RemoteEventMessage): PointerEvent = PointerEvent(
        x = event.x,
        y = event.y,
        button = event.button,
        shiftKey = event.shiftKey,
        ctrlKey = event.ctrlKey,
        altKey = event.altKey,
        metaKey = event.metaKey
    )

    private fun toKeyEvent(event: RemoteEventMessage): KeyEvent = KeyEvent(
        key = event.key,
        code = event.key,
        keyCode = event.keyCode,
        shiftKey = event.shiftKey,
        ctrlKey = event.ctrlKey,
        altKey = event.altKey,
        metaKey = event.metaKey
    )

    fun dispatchRemoteEvent(event: RemoteEventMessage) {
        if (disposed) return
        when (event.eventKind) {
            RemoteEventKind.CLICK -> {
                if (event.stringValue != null) {
                    handleSpecificEvent(event)
                } else {
                    onClickListener?.invoke()
                }
            }
            RemoteEventKind.DOUBLE_CLICK -> onDoubleClickListener?.invoke()
            RemoteEventKind.CONTEXT_MENU -> onContextMenuListener?.invoke(toPointerEvent(event))
            RemoteEventKind.POINTER_DOWN -> onPointerDownListener?.invoke(toPointerEvent(event))
            RemoteEventKind.POINTER_MOVE -> onPointerMoveListener?.invoke(toPointerEvent(event))
            RemoteEventKind.POINTER_UP -> onPointerUpListener?.invoke(toPointerEvent(event))
            RemoteEventKind.POINTER_ENTER -> onPointerEnterListener?.invoke(toPointerEvent(event))
            RemoteEventKind.POINTER_LEAVE -> onPointerLeaveListener?.invoke(toPointerEvent(event))
            RemoteEventKind.WHEEL -> onWheelListener?.invoke(
                WheelEvent(
                    x = event.x,
                    y = event.y,
                    deltaX = event.deltaX,
                    deltaY = event.deltaY,
                    shiftKey = event.shiftKey,
                    ctrlKey = event.ctrlKey,
                    altKey = event.altKey,
                    metaKey = event.metaKey
                )
            )
            RemoteEventKind.KEY_DOWN -> onKeyDownListener?.invoke(toKeyEvent(event))
            RemoteEventKind.KEY_UP -> onKeyUpListener?.invoke(toKeyEvent(event))
            else -> handleSpecificEvent(event)
        }
    }

    protected open fun handleSpecificEvent(event: RemoteEventMessage) {}

    override fun dispose() {
        if (disposed) return
        disposed = true
        session.unregisterEventListener(componentId)
        session.send(
            RemoteTreeMutationMessage(
                mutationKind = RemoteTreeMutationKind.DISPOSE,
                parentId = componentId
            )
        )
    }
}
