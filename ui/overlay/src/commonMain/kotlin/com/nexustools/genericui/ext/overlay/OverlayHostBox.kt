package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ContainerStackingMode
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.ComponentWrapper
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.WindowPresentationMode
import kotlin.math.roundToInt

/**
 * Pure, background-free [LayeredContainer] implementing [OverlayHost] and [ComponentWrapper].
 *
 * Mounts [targetComponent] as a full-bleed base layer (`zIndex = 0`), mounts persistent
 * non-fading stage items (such as captions and buffering indicators) inside [persistentOverlayRoot]
 * (`zIndex = 5`) at `opacity = 1` strictly below interactive HUD chrome, and mounts the active
 * fading [overlay] inside [overlayRoot] (`zIndex = 10`).
 */
open class OverlayHostBox(
    content: AbstractComponent? = null,
    initialOverlay: AbstractOverlay? = null
) : LayeredContainer("genericui:overlay-host", "gui-overlay-host"), OverlayHost, ComponentWrapper {

    private var fallbackTarget: Container? = if (content == null) {
        Container("genericui-overlay-host-target").apply {
            addClass("genericui-overlay-host-target")
        }
    } else {
        null
    }

    var contentComponent: AbstractComponent? = content
        private set

    override val targetComponent: AbstractComponent
        get() = contentComponent ?: fallbackTarget!!

    override val wrappedComponent: AbstractComponent
        get() = targetComponent

    override val overlayRoot: LayeredContainer = LayeredContainer(
        tagName = "genericui:overlay-host-root",
        classPrefix = "gui-overlay-host-root"
    ).apply {
        addClass("gui-overlay-host-root")
    }

    override val persistentOverlayRoot: LayeredContainer = LayeredContainer(
        tagName = "genericui:overlay-persistent-root",
        classPrefix = "gui-overlay-persistent-root"
    ).apply {
        addClass("gui-overlay-persistent-root")
    }

    private var disposedState: Boolean = false

    override val isDisposed: Boolean
        get() = disposedState || super<LayeredContainer>.isDisposed

    private var overlayBacking: AbstractOverlay? = null
    private var defaultTitleBarOverlay: DefaultWindowTitleBarOverlay? = null
    private var windowTitleBarConfigBacking: OverlayWindowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = false)
    private var explicitWindowTitleBarConfigOnHost: Boolean = false
    private var windowDragEnabledBacking: Boolean = false
    private var onWindowDragMoveBacking: (() -> Unit)? = null

    val windowTitleBar: OverlayWindowTitleBar
        get() = (overlayBacking?.windowTitleBar ?: ensureDefaultTitleBarOverlay().windowTitleBar).also {
            it.syncIfWindowStateChanged()
        }

    override var windowTitleBarConfig: OverlayWindowTitleBarConfig
        get() = overlayBacking?.windowTitleBarConfig
            ?: defaultTitleBarOverlay?.windowTitleBarConfig
            ?: windowTitleBarConfigBacking
        set(value) {
            explicitWindowTitleBarConfigOnHost = true
            windowTitleBarConfigBacking = value
            applyWindowTitleBarConfigToActiveOverlay()
        }

    override var windowTitleBarEnabled: Boolean
        get() = windowTitleBarConfig.enabled
        set(value) {
            explicitWindowTitleBarConfigOnHost = true
            windowTitleBarConfigBacking = windowTitleBarConfig.copy(enabled = value)
            applyWindowTitleBarConfigToActiveOverlay()
        }

    override var windowDragEnabled: Boolean
        get() = overlayBacking?.windowDragEnabled
            ?: defaultTitleBarOverlay?.windowDragEnabled
            ?: windowDragEnabledBacking
        set(value) {
            windowDragEnabledBacking = value
            applyWindowDragConfigToActiveOverlay()
        }

    override var onWindowDragMove: (() -> Unit)?
        get() = overlayBacking?.onWindowDragMove
            ?: defaultTitleBarOverlay?.onWindowDragMove
            ?: onWindowDragMoveBacking
        set(value) {
            onWindowDragMoveBacking = value
            applyWindowDragConfigToActiveOverlay()
        }

    override var overlay: AbstractOverlay?
        get() = overlayBacking
        set(value) {
            if (overlayBacking === value) return
            if (value == null) {
                detachOverlay()
            } else {
                attachOverlay(value)
            }
        }

    private var fullscreenTargetBacking: AbstractComponent? = null
    override var fullscreenTarget: AbstractComponent?
        get() = fullscreenTargetBacking ?: targetComponent
        set(value) {
            if (fullscreenTargetBacking === value) return
            explicitFullscreenDisposable?.dispose()
            explicitFullscreenDisposable = null
            fullscreenTargetBacking = value
            targetComponent.fullscreenDelegate = value
            if (value != null && value !== targetComponent && !value.isDisposed) {
                explicitFullscreenDisposable = value.addFullscreenListener { fs ->
                    propagateFullscreenChange(fs)
                }
            }
        }

    private var stateBacking: OverlayState = OverlayState()
    override var state: OverlayState
        get() = stateBacking
        set(value) {
            stateBacking = value
            overlay?.updateState(value)
            if (overlay == null) {
                defaultTitleBarOverlay?.updateState(value)
            }
        }

    private var actionsBacking: OverlayActions = OverlayActions()
    override var actions: OverlayActions
        get() = actionsBacking
        set(value) {
            actionsBacking = value
            overlay?.updateActions(value)
            if (overlay == null) {
                defaultTitleBarOverlay?.updateActions(value)
            }
        }

    private var forcedVisibilityBacking: Boolean? = null
    private var applyingForcedVisibility: Boolean = false
    override var forcedVisibility: Boolean?
        get() = forcedVisibilityBacking
        set(value) {
            val wasHidden = (forcedVisibilityBacking == false)
            forcedVisibilityBacking = value
            overlayRoot.isVisible = (value != false)
            persistentOverlayRoot.isVisible = true
            applyingForcedVisibility = true
            try {
                overlay?.forcedVisibility = value
                if (overlay == null) {
                    defaultTitleBarOverlay?.forcedVisibility = value
                }
            } finally {
                applyingForcedVisibility = false
            }
            syncCursorHiddenClassFromOverlay()
            if (wasHidden && value != false && lastLayoutNotifiedW > 0 && lastLayoutNotifiedH > 0) {
                (overlay ?: defaultTitleBarOverlay)?.notifyTargetResize(lastLayoutNotifiedW, lastLayoutNotifiedH)
            }
        }

    private var themeColorHexBacking: String? = null
    override var themeColorHex: String?
        get() = themeColorHexBacking ?: OverlayExtension.effectiveDefaultThemeColorHex()
        set(value) {
            themeColorHexBacking = value
            overlay?.themeColorHex = value
        }

    private var boundPresentTarget: FramePresentTarget? = null
    private var boundViewportProvider: ViewportSurfaceProvider? = null
    private var viewportDisposable: Disposable? = null
    private var targetFullscreenDisposable: Disposable? = null
    private var explicitFullscreenDisposable: Disposable? = null
    private var forwardedTargetComponent: AbstractComponent? = null
    private var savedTargetPointerDown: ((PointerEvent) -> Unit)? = null
    private var savedTargetPointerMove: ((PointerEvent) -> Unit)? = null
    private var savedTargetPointerUp: ((PointerEvent) -> Unit)? = null
    private var savedTargetClick: (() -> Unit)? = null
    private var savedTargetDoubleClick: (() -> Unit)? = null
    private var savedTargetPointerEnter: ((PointerEvent) -> Unit)? = null
    private var savedTargetPointerLeave: ((PointerEvent) -> Unit)? = null
    private var presentationModeSavedForcedVisibility: Boolean? = null
    private var presentationModeSuppressed: Boolean = false
    private var lastSyncedTargetW: Int = -1
    private var lastSyncedTargetH: Int = -1
    private var lastLayoutNotifiedW: Int = -1
    private var lastLayoutNotifiedH: Int = -1
    private val beforePresentListener: (Long, Double) -> Unit = { frameIndex, timestampMs ->
        dispatchBeforeTargetFramePresent(frameIndex, timestampMs)
    }
    private var observedAutoHideController: AutoHideController? = null
    private val autoHideVisibilityObserver: (Boolean, Float) -> Unit = { _, _ ->
        syncCursorHiddenClassFromOverlay()
    }
    private val autoHideForcedVisibilityObserver: (Boolean?) -> Unit = { forced ->
        if (!applyingForcedVisibility) {
            val wasHidden = (forcedVisibilityBacking == false)
            forcedVisibilityBacking = forced
            overlayRoot.isVisible = (forced != false)
            persistentOverlayRoot.isVisible = true
            syncCursorHiddenClassFromOverlay()
            if (wasHidden && forced != false && lastLayoutNotifiedW > 0 && lastLayoutNotifiedH > 0) {
                (overlay ?: defaultTitleBarOverlay)?.notifyTargetResize(lastLayoutNotifiedW, lastLayoutNotifiedH)
            }
        }
    }

    init {
        val initW = content?.style?.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 } ?: 0
        val initH = content?.style?.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 } ?: 0
        OverlayExtension.ensureStyleSheetRegistered()
        stackingMode = ContainerStackingMode.LAYERED
        surfaceThemeOverride = ThemeMode.DARK
        addClass("gui-overlay-host")
        setAttribute("data-overlay-host", "true")
        overlayRoot.setAttribute("data-overlay-host-root", "true")
        persistentOverlayRoot.setAttribute("data-overlay-persistent-root", "true")
        addLayer(targetComponent, LayerConstraint.fill(zIndex = 0))
        addLayer(persistentOverlayRoot, LayerConstraint.fill(zIndex = 5, passThroughPointerEvents = true))
        addLayer(overlayRoot, LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = true))
        val wakeActiveOverlay: (PointerEvent) -> Unit = { _ ->
            val target = overlayBacking ?: defaultTitleBarOverlay
            if (target != null &&
                forcedVisibilityBacking != false &&
                target.autoHideController.forcedVisibility != false &&
                !target.inputRouter.isTouchPrimaryMode &&
                !target.autoHideController.isOverlayVisible
            ) {
                target.autoHideController.notifyUserActivity()
            }
        }
        val prevMove = this.onPointerMove
        val prevDown = this.onPointerDown
        this.onPointerMove = { event ->
            wakeActiveOverlay(event)
            prevMove?.invoke(event)
        }
        this.onPointerDown = { event ->
            wakeActiveOverlay(event)
            prevDown?.invoke(event)
        }
        if (initW > 0 && initH > 0) {
            overlayRoot.style.width = CssLength.px(initW)
            overlayRoot.style.height = CssLength.px(initH)
            persistentOverlayRoot.style.width = CssLength.px(initW)
            persistentOverlayRoot.style.height = CssLength.px(initH)
        }
        bindTargetCapabilities(targetComponent)
        if (initialOverlay != null) {
            attachOverlay(initialOverlay)
        }
    }

    override fun setAttribute(name: String, value: String) {
        super.setAttribute(name, value)
        if (name == PRESENTATION_MODE_ATTR) {
            handlePresentationModeChanged(value)
        }
    }

    protected override fun onAttachNative(impl: NativeImpl<*>) {
        super.onAttachNative(impl)
        impl.setOnBeforeTargetFramePresent { sc, ts ->
            dispatchBeforeTargetFramePresent(sc, ts ?: 0.0)
        }
        impl.setOnLayoutSizeChanged { widthDp, heightDp ->
            notifyOverlayBoundsFromLayout(widthDp, heightDp)
        }
        overlayRoot.ensureNativeImpl()?.setOnBeforeTargetFramePresent { sc, ts ->
            dispatchBeforeTargetFramePresent(sc, ts ?: 0.0)
        }
        syncWindowTitleBar()
    }

    override fun onResize(viewportWidth: Int, viewportHeight: Int) {
        super.onResize(viewportWidth, viewportHeight)
        val viewportProvider = contentComponent as? ViewportSurfaceProvider
        if (viewportProvider != null &&
            viewportProvider.viewportExcludesScrollbars &&
            viewportProvider.viewportWidth > 0 &&
            viewportProvider.viewportHeight > 0
        ) {
            syncWithTargetResize(viewportProvider.viewportWidth, viewportProvider.viewportHeight)
        } else {
            syncWithTargetResize(viewportWidth, viewportHeight)
        }
    }

    fun setContent(component: AbstractComponent?) {
        val currentTarget = targetComponent
        unbindTargetCapabilities()
        clearCursorHiddenClassesFromTarget(currentTarget)
        removeLayer(currentTarget)
        contentComponent = component
        if (component == null && fallbackTarget == null) {
            fallbackTarget = Container("genericui-overlay-host-target").apply {
                addClass("genericui-overlay-host-target")
            }
        }
        targetComponent.fullscreenDelegate = fullscreenTargetBacking
        addLayer(targetComponent, LayerConstraint.fill(zIndex = 0))
        bindTargetCapabilities(targetComponent)
        setLayerConstraint(
            overlayRoot,
            LayerConstraint.fill(
                zIndex = 10,
                passThroughPointerEvents = (overlay == null && !shouldMountDefaultTitleBarOverlay())
            )
        )
        syncCursorHiddenClassFromOverlay()
        val viewportProvider = component as? ViewportSurfaceProvider
        if (viewportProvider != null &&
            viewportProvider.viewportExcludesScrollbars &&
            viewportProvider.viewportWidth > 0 &&
            viewportProvider.viewportHeight > 0
        ) {
            syncWithTargetResize(viewportProvider.viewportWidth, viewportProvider.viewportHeight)
        } else {
            val w = component?.style?.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 } ?: 0
            val h = component?.style?.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 } ?: 0
            if (w > 0 && h > 0) {
                syncWithTargetResize(w, h)
            }
        }
    }

    override fun attachOverlay(overlay: AbstractOverlay) {
        val current = this.overlayBacking
        if (current === overlay) return
        if (current != null) {
            detachOverlayInternal(remountDefaultTitleBar = false)
        }
        unmountDefaultTitleBarOverlay()
        overlayBacking = overlay
        if (themeColorHexBacking != null) {
            overlay.themeColorHex = themeColorHexBacking
        }
        if (explicitWindowTitleBarConfigOnHost) {
            val targetConfig = if (overlay.explicitWindowTitleBarConfig) {
                overlay.windowTitleBarConfig.copy(enabled = windowTitleBarConfigBacking.enabled)
            } else {
                windowTitleBarConfigBacking
            }
            overlay.applyWindowTitleBarConfigFromHost(targetConfig)
        } else if (overlay.windowTitleBarEnabled) {
            windowTitleBarConfigBacking = overlay.windowTitleBarConfig
        }
        if (!overlay.explicitWindowDragConfig) {
            overlay.applyWindowDragFromHost(windowDragEnabledBacking, onWindowDragMoveBacking)
        }
        val targetW = overlayRoot.style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: contentComponent?.style?.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: 0
        val targetH = overlayRoot.style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: contentComponent?.style?.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: 0
        overlayRoot.addLayer(overlay, LayerConstraint.fill(zIndex = 10))
        if (targetW > 0 && targetH > 0) {
            overlay.notifyTargetResize(targetW, targetH)
        } else if (lastLayoutNotifiedW > 0 && lastLayoutNotifiedH > 0) {
            overlay.notifyTargetResize(lastLayoutNotifiedW, lastLayoutNotifiedH)
        }
        setLayerConstraint(
            overlayRoot,
            LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = false)
        )
        overlay.onAttachToHost(this)
        bindAutoHideObserver(overlay.autoHideController)
        val initialForced = forcedVisibilityBacking ?: overlay.forcedVisibility
        if (initialForced != null) {
            forcedVisibility = initialForced
        } else {
            overlayRoot.isVisible = true
            persistentOverlayRoot.isVisible = true
        }
        syncCursorHiddenClassFromOverlay()
    }

    override fun detachOverlay() {
        detachOverlayInternal(remountDefaultTitleBar = true)
    }

    private fun detachOverlayInternal(remountDefaultTitleBar: Boolean) {
        val current = this.overlayBacking ?: return
        overlayBacking = null
        unbindAutoHideObserver()
        current.onDetachFromHost()
        overlayRoot.removeLayer(current)
        if (remountDefaultTitleBar && shouldMountDefaultTitleBarOverlay()) {
            mountDefaultTitleBarOverlayIfNeeded()
        } else {
            setLayerConstraint(
                overlayRoot,
                LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = true)
            )
        }
        clearCursorHiddenClasses()
    }

    override fun syncWithTargetRender(frameTimestampMs: Long) {
        val targetW = overlayRoot.style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: contentComponent?.style?.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: 0
        val targetH = overlayRoot.style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: contentComponent?.style?.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: 0
        val target = overlay ?: defaultTitleBarOverlay
        target?.notifyTargetRenderFrame(frameTimestampMs, targetW, targetH)
    }

    override fun dispatchBeforeTargetFramePresent(frameIndex: Long, timestampMs: Double) {
        val target = overlay ?: defaultTitleBarOverlay
        target?.onBeforeTargetFramePresent(frameIndex, timestampMs)
        syncWithTargetRender(timestampMs.toLong().coerceAtLeast(0L))
    }

    override fun bindToFramePresentTarget(target: FramePresentTarget) {
        if (boundPresentTarget === target) return
        boundPresentTarget?.removeBeforeFramePresentListener(beforePresentListener)
        boundPresentTarget = target
        target.addBeforeFramePresentListener(beforePresentListener)
    }

    private fun notifyOverlayBoundsFromLayout(widthDp: Int, heightDp: Int) {
        if (widthDp <= 0 || heightDp <= 0) return
        val provider = boundViewportProvider
        val effectiveW = if (provider != null && provider.viewportExcludesScrollbars && provider.viewportWidth > 0) {
            provider.viewportWidth
        } else {
            widthDp
        }
        val effectiveH = if (provider != null && provider.viewportExcludesScrollbars && provider.viewportHeight > 0) {
            provider.viewportHeight
        } else {
            heightDp
        }
        if (lastLayoutNotifiedW == effectiveW && lastLayoutNotifiedH == effectiveH) return
        lastLayoutNotifiedW = effectiveW
        lastLayoutNotifiedH = effectiveH
        if (forcedVisibilityBacking == false) return
        (overlay ?: defaultTitleBarOverlay)?.notifyTargetResize(effectiveW, effectiveH)
    }

    override fun syncWithTargetResize(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            if (lastSyncedTargetW == widthPx && lastSyncedTargetH == heightPx) {
                return
            }
            lastSyncedTargetW = widthPx
            lastSyncedTargetH = heightPx
            overlayRoot.style.width = CssLength.px(widthPx)
            overlayRoot.style.height = CssLength.px(heightPx)
            persistentOverlayRoot.style.width = CssLength.px(widthPx)
            persistentOverlayRoot.style.height = CssLength.px(heightPx)
        }
        overlay?.notifyTargetResize(widthPx, heightPx)
        if (overlay == null) {
            defaultTitleBarOverlay?.notifyTargetResize(widthPx, heightPx)
        }
    }

    fun syncWindowTitleBar(window: IWindow? = null) {
        (overlayBacking ?: defaultTitleBarOverlay)?.syncWindowTitleBar(window)
    }

    override fun updateState(transform: (OverlayState) -> OverlayState) {
        state = transform(state)
    }

    private fun shouldMountDefaultTitleBarOverlay(): Boolean =
        windowTitleBarConfigBacking.enabled || windowDragEnabledBacking

    private fun ensureDefaultTitleBarOverlay(): DefaultWindowTitleBarOverlay {
        val existing = defaultTitleBarOverlay
        if (existing != null && !existing.isDisposed) return existing
        return DefaultWindowTitleBarOverlay(titleBarConfig = windowTitleBarConfigBacking).also { created ->
            created.applyWindowDragFromHost(windowDragEnabledBacking, onWindowDragMoveBacking)
            defaultTitleBarOverlay = created
        }
    }

    private fun applyWindowTitleBarConfigToActiveOverlay() {
        val userOverlay = overlayBacking
        if (userOverlay != null) {
            userOverlay.applyWindowTitleBarConfigFromHost(windowTitleBarConfigBacking)
            return
        }
        syncDefaultTitleBarOverlayPresence()
    }

    private fun applyWindowDragConfigToActiveOverlay() {
        val userOverlay = overlayBacking
        if (userOverlay != null) {
            if (!userOverlay.explicitWindowDragConfig) {
                userOverlay.applyWindowDragFromHost(windowDragEnabledBacking, onWindowDragMoveBacking)
            }
            return
        }
        syncDefaultTitleBarOverlayPresence()
    }

    private fun syncDefaultTitleBarOverlayPresence() {
        if (shouldMountDefaultTitleBarOverlay()) {
            mountDefaultTitleBarOverlayIfNeeded()
        } else {
            unmountDefaultTitleBarOverlay()
            setLayerConstraint(
                overlayRoot,
                LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = true)
            )
        }
    }

    private fun mountDefaultTitleBarOverlayIfNeeded() {
        if (overlayBacking != null || !shouldMountDefaultTitleBarOverlay()) return
        val defOverlay = ensureDefaultTitleBarOverlay()
        defOverlay.applyWindowTitleBarConfigFromHost(windowTitleBarConfigBacking)
        defOverlay.applyWindowDragFromHost(windowDragEnabledBacking, onWindowDragMoveBacking)
        if (themeColorHexBacking != null) {
            defOverlay.themeColorHex = themeColorHexBacking
        }
        val targetW = overlayRoot.style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: contentComponent?.style?.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: style.width?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: 0
        val targetH = overlayRoot.style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: contentComponent?.style?.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: style.height?.resolvePx()?.roundToInt()?.takeIf { it > 0 }
            ?: 0
        if (targetW > 0 && targetH > 0) {
            defOverlay.notifyTargetResize(targetW, targetH)
        }
        if (!overlayRoot.layers.contains(defOverlay)) {
            overlayRoot.addLayer(defOverlay, LayerConstraint.fill(zIndex = 10))
            defOverlay.onAttachToHost(this)
        } else {
            defOverlay.syncWindowTitleBar()
        }
        setLayerConstraint(
            overlayRoot,
            LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = false)
        )
        if (forcedVisibilityBacking != null) {
            defOverlay.forcedVisibility = forcedVisibilityBacking
            overlayRoot.isVisible = (forcedVisibilityBacking != false)
        }
    }

    private fun unmountDefaultTitleBarOverlay() {
        val defOverlay = defaultTitleBarOverlay ?: return
        if (overlayRoot.layers.contains(defOverlay)) {
            defOverlay.onDetachFromHost()
            overlayRoot.removeLayer(defOverlay)
        }
    }

    private fun bindAutoHideObserver(controller: AutoHideController) {
        if (observedAutoHideController === controller) return
        unbindAutoHideObserver()
        observedAutoHideController = controller
        if (!controller.visibilityObservers.contains(autoHideVisibilityObserver)) {
            controller.visibilityObservers.add(autoHideVisibilityObserver)
        }
        if (!controller.forcedVisibilityObservers.contains(autoHideForcedVisibilityObserver)) {
            controller.forcedVisibilityObservers.add(autoHideForcedVisibilityObserver)
        }
    }

    private fun unbindAutoHideObserver() {
        observedAutoHideController?.visibilityObservers?.remove(autoHideVisibilityObserver)
        observedAutoHideController?.forcedVisibilityObservers?.remove(autoHideForcedVisibilityObserver)
        observedAutoHideController = null
    }

    private fun syncCursorHiddenClassFromOverlay() {
        val currentOverlay = overlayBacking
        val hideCursor = !disposedState &&
            currentOverlay != null &&
            forcedVisibilityBacking == null &&
            currentOverlay.autoHideController.forcedVisibility == null &&
            !currentOverlay.autoHideController.isOverlayVisible &&
            currentOverlay.autoHideController.spec.hideCursorWhenOverlayHidden &&
            !currentOverlay.hasClass(AutoHideController.KEEP_CURSOR_CLASS)
        setClassPresent(this, CURSOR_HIDDEN_CLASS, hideCursor)
        setClassPresent(overlayRoot, CURSOR_HIDDEN_CLASS, hideCursor)
        setClassPresent(targetComponent, TARGET_CURSOR_HIDDEN_CLASS, hideCursor)
        if (currentOverlay != null) {
            setClassPresent(currentOverlay, HUD_CURSOR_HIDDEN_CLASS, hideCursor)
        }
        if (contentComponent != null && fallbackTarget != null && fallbackTarget !== contentComponent) {
            clearCursorHiddenClassesFromTarget(fallbackTarget)
        }
    }

    private fun clearCursorHiddenClasses() {
        setClassPresent(this, CURSOR_HIDDEN_CLASS, false)
        setClassPresent(overlayRoot, CURSOR_HIDDEN_CLASS, false)
        clearCursorHiddenClassesFromTarget(contentComponent)
        clearCursorHiddenClassesFromTarget(fallbackTarget)
    }

    private fun clearCursorHiddenClassesFromTarget(target: AbstractComponent?) {
        setClassPresent(target, TARGET_CURSOR_HIDDEN_CLASS, false)
    }

    private fun setClassPresent(component: AbstractComponent?, className: String, present: Boolean) {
        if (component == null) return
        if (present) {
            if (!component.hasClass(className)) {
                component.addClass(className)
            }
        } else if (component.hasClass(className)) {
            component.removeClass(className)
        }
    }

    private fun bindTargetCapabilities(target: AbstractComponent) {
        if (target is FramePresentTarget) {
            bindToFramePresentTarget(target)
        } else {
            boundPresentTarget?.removeBeforeFramePresentListener(beforePresentListener)
            boundPresentTarget = null
        }

        if (target is ViewportSurfaceProvider) {
            boundViewportProvider = target
            viewportDisposable = target.addViewportSizeListener { widthPx, heightPx ->
                syncViewportSurfaceBounds(target, widthPx, heightPx)
            }
            if (target.viewportWidth > 0 && target.viewportHeight > 0) {
                syncViewportSurfaceBounds(target, target.viewportWidth, target.viewportHeight)
            }
        }

        if (!target.isDisposed) {
            targetFullscreenDisposable = target.addFullscreenListener { fs ->
                propagateFullscreenChange(fs)
            }
        }
        bindTargetStageForwarding(target)
    }

    private fun unbindTargetCapabilities() {
        viewportDisposable?.dispose()
        viewportDisposable = null
        boundViewportProvider = null

        targetFullscreenDisposable?.dispose()
        targetFullscreenDisposable = null

        boundPresentTarget?.removeBeforeFramePresentListener(beforePresentListener)
        boundPresentTarget = null

        detachTargetStageForwarding()
    }

    private fun syncViewportSurfaceBounds(
        provider: ViewportSurfaceProvider,
        widthPx: Int,
        heightPx: Int
    ) {
        if (disposedState || widthPx <= 0 || heightPx <= 0) return
        if (provider.viewportExcludesScrollbars) {
            syncWithTargetResize(widthPx, heightPx)
        }
    }

    private fun propagateFullscreenChange(isFullscreen: Boolean) {
        if (disposedState) return
        if (stateBacking.isFullscreen != isFullscreen) {
            stateBacking = stateBacking.copy(isFullscreen = isFullscreen)
        }
        val active = overlayBacking
        if (active != null) {
            if (active.state.isFullscreen != isFullscreen) {
                active.updateState { it.copy(isFullscreen = isFullscreen) }
            } else {
                active.syncFullscreenTargets(isFullscreen)
            }
        } else {
            defaultTitleBarOverlay?.updateState { it.copy(isFullscreen = isFullscreen) }
        }
    }

    private fun handlePresentationModeChanged(value: String) {
        val compact = value == WindowPresentationMode.COMPACT_FLOATING.name
        if (compact) {
            if (!presentationModeSuppressed) {
                presentationModeSavedForcedVisibility = forcedVisibilityBacking
                presentationModeSuppressed = true
            }
            forcedVisibility = false
        } else if (presentationModeSuppressed) {
            val restored = presentationModeSavedForcedVisibility
            presentationModeSavedForcedVisibility = null
            presentationModeSuppressed = false
            forcedVisibility = restored
        }
    }

    private fun bindTargetStageForwarding(target: AbstractComponent) {
        if (forwardedTargetComponent === target) return
        detachTargetStageForwarding()
        forwardedTargetComponent = target

        val prevDown = target.onPointerDown
        val prevMove = target.onPointerMove
        val prevUp = target.onPointerUp
        val prevClick = target.onClick
        val prevDoubleClick = target.onDoubleClick
        val prevEnter = target.onPointerEnter
        val prevLeave = target.onPointerLeave

        savedTargetPointerDown = prevDown
        savedTargetPointerMove = prevMove
        savedTargetPointerUp = prevUp
        savedTargetClick = prevClick
        savedTargetDoubleClick = prevDoubleClick
        savedTargetPointerEnter = prevEnter
        savedTargetPointerLeave = prevLeave

        target.onPointerDown = { event ->
            prevDown?.invoke(event)
            activeTargetOverlay()?.inputRouter?.handlePointerDown(event)
        }
        target.onPointerMove = { event ->
            prevMove?.invoke(event)
            activeTargetOverlay()?.inputRouter?.handlePointerMove(event)
        }
        target.onPointerUp = { event ->
            prevUp?.invoke(event)
            activeTargetOverlay()?.inputRouter?.handlePointerUp(event)
        }
        target.onClick = {
            prevClick?.invoke()
            activeTargetOverlay()?.let { ov ->
                ov.inputRouter.handlePointerClick(
                    stateProvider = { ov.state },
                    actionsProvider = { ov.actions }
                )
            }
        }
        target.onDoubleClick = {
            prevDoubleClick?.invoke()
            activeTargetOverlay()?.let { ov ->
                ov.inputRouter.handlePointerDoubleClick(
                    stateProvider = { ov.state },
                    actionsProvider = { ov.actions }
                )
            }
        }
        target.onPointerEnter = { event ->
            prevEnter?.invoke(event)
            activeTargetOverlay()?.inputRouter?.handlePointerEnter(event)
        }
        target.onPointerLeave = { event ->
            prevLeave?.invoke(event)
            activeTargetOverlay()?.inputRouter?.handlePointerLeave(event)
        }
    }

    private fun detachTargetStageForwarding() {
        val target = forwardedTargetComponent ?: return
        target.onPointerDown = savedTargetPointerDown
        target.onPointerMove = savedTargetPointerMove
        target.onPointerUp = savedTargetPointerUp
        target.onClick = savedTargetClick
        target.onDoubleClick = savedTargetDoubleClick
        target.onPointerEnter = savedTargetPointerEnter
        target.onPointerLeave = savedTargetPointerLeave
        forwardedTargetComponent = null
        savedTargetPointerDown = null
        savedTargetPointerMove = null
        savedTargetPointerUp = null
        savedTargetClick = null
        savedTargetDoubleClick = null
        savedTargetPointerEnter = null
        savedTargetPointerLeave = null
    }

    private fun activeTargetOverlay(): AbstractOverlay? =
        if (disposedState || forcedVisibilityBacking == false) null else overlayBacking ?: defaultTitleBarOverlay

    override fun dispose() {
        disposedState = true
        unbindAutoHideObserver()
        unbindTargetCapabilities()
        explicitFullscreenDisposable?.dispose()
        explicitFullscreenDisposable = null
        fullscreenTargetBacking = null
        val current = overlay
        detachOverlayInternal(remountDefaultTitleBar = false)
        unmountDefaultTitleBarOverlay()
        defaultTitleBarOverlay?.dispose()
        defaultTitleBarOverlay = null
        current?.dispose()
        clearCursorHiddenClasses()
        super.dispose()
    }

    companion object {
        private const val CURSOR_HIDDEN_CLASS: String = "gui-overlay-cursor-hidden"
        private const val TARGET_CURSOR_HIDDEN_CLASS: String = "gui-overlay-host-target-cursor-hidden"
        private const val HUD_CURSOR_HIDDEN_CLASS: String = "hud-cursor-hidden"
        private const val PRESENTATION_MODE_ATTR: String = "data-presentation-mode"
    }
}
