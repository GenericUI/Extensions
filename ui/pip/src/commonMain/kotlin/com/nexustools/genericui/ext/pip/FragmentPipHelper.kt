package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.WindowPresentationMode

/**
 * Coordinates Picture-in-Picture configuration, delegation, presentation mode updates,
 * window binding, and lifecycle state for an owning [Fragment].
 */
class FragmentPipHelper(val fragment: Fragment) : Disposable {

    var pipTarget: AbstractComponent? = null
    var pipTargetProvider: (() -> AbstractComponent?)? = null
    var childDelegateResolver: (() -> FragmentPipHelper?)? = null

    var configProvider: () -> PipSessionConfig = { PipSessionConfig() }
    var isEnabledProvider: () -> Boolean = { true }
    var shouldAutoEnterProvider: () -> Boolean = { false }
    var aspectRatioProvider: () -> Pair<Int, Int> = {
        val cfg = configProvider()
        cfg.aspectRatioNumerator to cfg.aspectRatioDenominator
    }
    var actionsProvider: () -> List<PipAction> = { emptyList() }

    var onCloseRequested: (() -> Unit)? = null
    var onPrimarySurfaceAction: (() -> Unit)? = null
    var onDoubleClickRequested: (() -> Unit)? = null
    var onPipModeChanged: ((Boolean) -> Unit)? = null

    var isInPipMode: Boolean = false
        private set

    var isEnteringPip: Boolean = false
        internal set

    override var isDisposed: Boolean = false
        private set

    private var boundWindow: IWindow? = null
    private var backend: PipBackend? = null
    private var suppressedPresentationTargets: List<AbstractComponent> = emptyList()

    val capabilities: PipCapabilities
        get() = backend?.capabilities ?: PipRegistry.capabilities()

    val reparentsTargetOutOfHostWindow: Boolean
        get() = (backend ?: rootController().backend)?.reparentsTargetOutOfHostWindow == true

    init {
        if (fragment is PipSessionSource) {
            pipTargetProvider = { fragment.pipTarget }
            shouldAutoEnterProvider = { fragment.shouldAutoEnterPip }
            aspectRatioProvider = { fragment.pipAspectRatio }
            configProvider = {
                val (num, den) = fragment.pipAspectRatio
                PipSessionConfig(
                    aspectRatioNumerator = num,
                    aspectRatioDenominator = den,
                    title = fragment.pipTitle
                )
            }
            onPrimarySurfaceAction = {
                fragment.onPipPrimaryAction()
                notifyStateChanged()
            }
            onCloseRequested = {
                fragment.onPipCloseRequested()
                notifyStateChanged()
            }
            onDoubleClickRequested = {
                fragment.onPipDoubleClickRequested()
            }
            actionsProvider = { fragment.pipActions }
        }
        FragmentPipRegistry.register(fragment, this)
    }

    fun markEnteringPip(entering: Boolean) {
        isEnteringPip = entering
    }

    fun effectiveHelper(): FragmentPipHelper {
        val visited = mutableListOf(this)
        var current = this
        while (true) {
            val next = current.childDelegateResolver?.invoke() ?: break
            if (next.isDisposed || visited.any { it === next }) break
            visited.add(next)
            current = next
        }
        return current
    }

    /**
     * Walks [Fragment.fragmentHost] upward to resolve the outermost registered
     * [FragmentPipHelper] controller, or returns `this` if already at the root.
     */
    fun rootController(): FragmentPipHelper {
        var root: FragmentPipHelper = this
        val visited = mutableListOf(fragment)
        var curFrag: Fragment? = fragment
        while (curFrag != null) {
            val host = curFrag.fragmentHost
            val parentFrag = when (host) {
                is Fragment -> host
                is AbstractComponent -> findEnclosingFragment(host)
                else -> findEnclosingFragment(curFrag)
            }
            if (parentFrag == null || visited.any { it === parentFrag }) break
            visited.add(parentFrag)
            FragmentPipRegistry.findForFragment(parentFrag)?.let { root = it }
            curFrag = parentFrag
        }
        return root
    }

    fun resolveEffectiveTarget(): AbstractComponent? {
        val effective = effectiveHelper()
        return effective.pipTargetProvider?.invoke() ?: effective.pipTarget
    }

    fun resolveEffectiveConfig(): PipSessionConfig =
        effectiveHelper().configProvider()

    fun resolveEffectiveActions(): List<PipAction> =
        effectiveHelper().actionsProvider()

    fun resolveEffectivePrimaryAction(): (() -> Unit)? {
        val effective = effectiveHelper()
        effective.onPrimarySurfaceAction?.let { return it }
        onPrimarySurfaceAction?.let { return it }
        val primaryAction = resolveEffectiveActions().firstOrNull { action ->
            action.enabled && action.isPrimary
        } ?: return null
        return {
            primaryAction.onTrigger()
            notifyStateChanged()
        }
    }

    fun resolveEffectiveDoubleClickAction(): (() -> Unit)? {
        val effective = effectiveHelper()
        return effective.onDoubleClickRequested ?: onDoubleClickRequested
    }

    fun resolveEffectiveAspectRatio(): Pair<Int, Int> {
        val effective = effectiveHelper()
        val raw = effective.aspectRatioProvider()
        if (raw.first > 0 && raw.second > 0) {
            return raw
        }
        val cfg = effective.configProvider()
        return if (cfg.aspectRatioNumerator > 0 && cfg.aspectRatioDenominator > 0) {
            cfg.aspectRatioNumerator to cfg.aspectRatioDenominator
        } else {
            16 to 9
        }
    }

    fun isEffectivelyEnabled(): Boolean {
        val effective = effectiveHelper()
        return !isDisposed && effective.isEnabledProvider() && effective.configProvider().enabled
    }

    fun shouldAutoEnter(): Boolean =
        effectiveHelper().shouldAutoEnterProvider()

    fun isTargetSupported(): Boolean {
        val target = resolveEffectiveTarget() ?: return false
        val active = backend ?: PipRegistry.createBackend()
        return active?.supportsComponent(target) ?: PipRegistry.supportsComponent(target)
    }

    fun bindWindow(
        window: IWindow? = resolveHostWindow()
    ) {
        if (isDisposed) return
        val previous = boundWindow
        if (previous != null && previous !== window) {
            FragmentPipRegistry.unregisterWindow(previous, this)
            backend?.detachHost()
        }
        boundWindow = window
        if (window == null) {
            backend?.detachHost()
            return
        }
        FragmentPipRegistry.registerWindow(window, this)
        val active = ensureBackend() ?: return
        active.attachHost(window, fragment, this)
        active.syncSessionState()
    }

    fun unbindWindow() {
        val previous = boundWindow
        boundWindow = null
        if (previous != null) {
            FragmentPipRegistry.unregisterWindow(previous, this)
        }
        backend?.detachHost()
    }

    fun enterPip(): Boolean {
        if (isDisposed || fragment.isDisposed) return false
        if (!isEffectivelyEnabled()) return false
        val target = resolveEffectiveTarget() ?: return false

        if (boundWindow == null) {
            resolveHostWindow()?.let { bindWindow(it) }
        }

        val active = ensureBackend() ?: return false
        if (!active.supportsComponent(target)) return false
        if (active.isInPipMode || isInPipMode) return true

        suppressedPresentationTargets = collectPresentationTargets(target)

        active.attachHost(boundWindow, fragment, this)
        active.syncSessionState()

        markEnteringPip(true)
        val effective = effectiveHelper()
        if (effective !== this) {
            effective.markEnteringPip(true)
        }

        val entered = active.enterPip()
        if (!entered) {
            suppressedPresentationTargets = emptyList()
            markEnteringPip(false)
            if (effective !== this) {
                effective.markEnteringPip(false)
            }
        }
        return entered
    }

    fun exitPip(restoreWindow: Boolean = false): Boolean {
        val active = backend ?: return false
        markEnteringPip(false)
        val effective = effectiveHelper()
        if (effective !== this) {
            effective.markEnteringPip(false)
        }
        if (restoreWindow) {
            resolveHostWindow()?.let { win ->
                if (!win.isDisposed) {
                    if (win.getWindowState() == WindowState.MINIMIZED) {
                        win.restore()
                    }
                    if ((win as? com.nexustools.genericui.component.shell.Window)?.isWindowShown ?: win.isVisible) {
                        win.bringToFront()
                        win.focus()
                    }
                }
            }
        }
        return active.exitPip()
    }

    fun togglePip(): Boolean =
        if (isInPipMode || backend?.isInPipMode == true) exitPip() else enterPip()

    fun notifyStateChanged() {
        if (isDisposed || fragment.isDisposed) return
        val active = backend ?: run {
            resolveHostWindow()?.let { bindWindow(it) }
            backend
        }
        active?.syncSessionState()
    }

    fun dispatchPipModeChangedFromBackend(inPip: Boolean) {
        isInPipMode = inPip
        isEnteringPip = false
        val isolatesHostWindow = backend?.reparentsTargetOutOfHostWindow != true
        updatePresentationMode(inPip, updateFragmentPresentationMode = isolatesHostWindow)
        onPipModeChanged?.invoke(inPip)

        val effective = effectiveHelper()
        if (effective !== this) {
            effective.isInPipMode = inPip
            effective.isEnteringPip = false
            effective.fragment.presentationMode = if (inPip && isolatesHostWindow) {
                WindowPresentationMode.COMPACT_FLOATING
            } else {
                WindowPresentationMode.NORMAL
            }
            effective.onPipModeChanged?.invoke(inPip)
        }
    }

    fun dispatchCloseRequestedFromBackend() {
        if (!resolveEffectiveConfig().dispatchCloseActionOnDismiss) return
        val effective = effectiveHelper()
        val closeHandler = effective.onCloseRequested ?: onCloseRequested
        closeHandler?.invoke()
    }

    override fun dispose() {
        if (isDisposed) return
        if (isInPipMode || backend?.isInPipMode == true) {
            exitPip()
        }
        isDisposed = true
        suppressedPresentationTargets = emptyList()
        unbindWindow()
        FragmentPipRegistry.unregister(fragment, this)
        backend = null
    }

    private fun updatePresentationMode(inPip: Boolean, updateFragmentPresentationMode: Boolean = true) {
        val mode = if (inPip) WindowPresentationMode.COMPACT_FLOATING else WindowPresentationMode.NORMAL
        if (updateFragmentPresentationMode || !inPip) {
            fragment.presentationMode = mode
        } else if (fragment.presentationMode != WindowPresentationMode.NORMAL) {
            fragment.presentationMode = WindowPresentationMode.NORMAL
        }
        if (inPip) {
            if (suppressedPresentationTargets.isEmpty()) {
                suppressedPresentationTargets = collectPresentationTargets(resolveEffectiveTarget())
            }
            for (comp in suppressedPresentationTargets) {
                if (!comp.isDisposed && comp.getAttribute(PRESENTATION_MODE_ATTR) != mode.name) {
                    comp.setAttribute(PRESENTATION_MODE_ATTR, mode.name)
                }
            }
        } else {
            val targets = if (suppressedPresentationTargets.isNotEmpty()) {
                suppressedPresentationTargets
            } else {
                collectPresentationTargets(resolveEffectiveTarget())
            }
            suppressedPresentationTargets = emptyList()
            for (comp in targets) {
                if (!comp.isDisposed && comp.getAttribute(PRESENTATION_MODE_ATTR) != mode.name) {
                    comp.setAttribute(PRESENTATION_MODE_ATTR, mode.name)
                }
            }
        }
    }

    private fun collectPresentationTargets(target: AbstractComponent?): List<AbstractComponent> {
        val result = mutableListOf<AbstractComponent>()
        var cur = target
        while (cur != null && result.none { it === cur }) {
            result.add(cur)
            cur = cur.parent
        }
        val windowContent = resolveHostWindow()?.getContent()
        if (windowContent != null && result.none { it === windowContent }) {
            result.add(windowContent)
        }
        return result
    }

    private fun resolveHostWindow(): IWindow? =
        boundWindow ?: fragment.hostingWindow ?: (fragment.application ?: Application.current)?.mainWindow

    private fun findEnclosingFragment(component: AbstractComponent): Fragment? {
        var cur = component.parent
        while (cur != null) {
            if (cur is Fragment) return cur
            cur = cur.parent
        }
        return null
    }

    private fun ensureBackend(): PipBackend? {
        val existing = backend
        if (existing != null) return existing
        val created = PipRegistry.createBackend() ?: return null
        backend = created
        return created
    }

    private companion object {
        const val PRESENTATION_MODE_ATTR: String = "data-presentation-mode"
    }
}
