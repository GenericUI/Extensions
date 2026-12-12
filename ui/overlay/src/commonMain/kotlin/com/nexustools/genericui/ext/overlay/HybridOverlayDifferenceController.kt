package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.window.WindowConfiguration
import kotlin.math.min

/**
 * Coordinates responsive layout transitions on any [ResponsiveOverlayLayoutTarget] between
 * [HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT] and [HybridOverlayLayoutMode.MEDIUM_LARGE]
 * using `:common`'s [HybridBreakpointSpec], container dimensions, and active [BackendTarget].
 */
class HybridOverlayDifferenceController(
    val target: ResponsiveOverlayLayoutTarget,
    var spec: HybridOverlayDifferenceSpec = HybridOverlayDifferenceSpec(),
    initialMode: HybridOverlayLayoutMode? = null,
    val forcedMode: HybridOverlayLayoutMode? = null,
    bindToTargetResize: Boolean = true,
    var onLayoutModeChanged: ((HybridOverlayLayoutMode) -> Unit)? = null
) {

    var currentMode: HybridOverlayLayoutMode = forcedMode ?: initialMode ?: resolveInitialMode()
        private set

    val isCompactMode: Boolean
        get() = currentMode == HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT

    private var resizeSubscription: Disposable? = null

    init {
        applyMode(currentMode, force = true)
        if (bindToTargetResize && target is AbstractOverlay) {
            resizeSubscription = target.addTargetResizeListener { widthPx, heightPx ->
                if (forcedMode == null && widthPx > 0 && heightPx > 0) {
                    updateForSize(widthPx = widthPx, heightPx = heightPx)
                }
            }
        }
    }

    fun evaluateMode(
        viewportWidthDp: Int,
        viewportHeightDp: Int,
        smallestScreenWidthDp: Int = min(viewportWidthDp, viewportHeightDp),
        backendTarget: BackendTarget? = GenericUI.activeFactory?.backendTarget
    ): HybridOverlayLayoutMode {
        forcedMode?.let { return it }
        if (backendTarget != null && backendTarget.isMobile) {
            if (spec.breakpointSpec.isSmallScreenMobile(smallestScreenWidthDp)) {
                val isPortrait = viewportWidthDp <= viewportHeightDp
                if (spec.compactOnMobileLandscape || isPortrait || viewportWidthDp < spec.compactWidthBreakpointDp) {
                    return HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT
                }
            }
            return if (viewportWidthDp < spec.compactWidthBreakpointDp) {
                HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT
            } else {
                HybridOverlayLayoutMode.MEDIUM_LARGE
            }
        }
        return if (viewportWidthDp < spec.compactWidthBreakpointDp) {
            HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT
        } else {
            HybridOverlayLayoutMode.MEDIUM_LARGE
        }
    }

    fun updateForViewport(
        viewportWidthDp: Int,
        viewportHeightDp: Int,
        smallestScreenWidthDp: Int = min(viewportWidthDp, viewportHeightDp),
        backendTarget: BackendTarget? = GenericUI.activeFactory?.backendTarget
    ): HybridOverlayLayoutMode {
        val next = evaluateMode(
            viewportWidthDp = viewportWidthDp,
            viewportHeightDp = viewportHeightDp,
            smallestScreenWidthDp = smallestScreenWidthDp,
            backendTarget = backendTarget
        )
        setMode(next)
        return next
    }

    fun updateForSize(
        widthPx: Int,
        heightPx: Int,
        densityScale: Float = 1.0f,
        smallestScreenWidthDp: Int? = null,
        backendTarget: BackendTarget? = GenericUI.activeFactory?.backendTarget
    ): HybridOverlayLayoutMode {
        if (widthPx <= 0 || heightPx <= 0) {
            return currentMode
        }
        val widthDp = spec.breakpointSpec.toDp(widthPx, densityScale)
        val heightDp = spec.breakpointSpec.toDp(heightPx, densityScale)
        val effectiveSmallest = smallestScreenWidthDp ?: min(widthDp, heightDp)
        return updateForViewport(
            viewportWidthDp = widthDp,
            viewportHeightDp = heightDp,
            smallestScreenWidthDp = effectiveSmallest,
            backendTarget = backendTarget
        )
    }

    fun updateForWindow(
        config: WindowConfiguration,
        backendTarget: BackendTarget? = GenericUI.activeFactory?.backendTarget
    ): HybridOverlayLayoutMode = updateForSize(
        widthPx = config.widthPx,
        heightPx = config.heightPx,
        densityScale = config.densityScale,
        smallestScreenWidthDp = config.smallestScreenWidthDp,
        backendTarget = backendTarget
    )

    fun setMode(mode: HybridOverlayLayoutMode, force: Boolean = false) {
        val resolved = forcedMode ?: mode
        if (!force && resolved == currentMode) {
            return
        }
        applyMode(resolved, force = true)
    }

    fun detach() {
        resizeSubscription?.dispose()
        resizeSubscription = null
    }

    private fun resolveInitialMode(): HybridOverlayLayoutMode {
        if (target is AbstractOverlay && target.targetWidthPx > 0 && target.targetHeightPx > 0) {
            return evaluateMode(
                viewportWidthDp = target.targetWidthPx,
                viewportHeightDp = target.targetHeightPx
            )
        }
        val backend = GenericUI.activeFactory?.backendTarget
        if (backend != null && backend.isMobile && backend != BackendTarget.IPadOS) {
            return HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT
        }
        return HybridOverlayLayoutMode.MEDIUM_LARGE
    }

    private fun applyMode(mode: HybridOverlayLayoutMode, force: Boolean) {
        if (!force && currentMode == mode) return
        currentMode = mode
        if (target is AbstractComponent) {
            target.setAttribute("data-overlay-layout-mode", mode.name)
        }
        if (target is YoutubePlayerOverlay) {
            target.responsiveDifferenceSpec = spec
        }
        target.applyResponsiveLayoutMode(mode)
        onLayoutModeChanged?.invoke(mode)
    }
}
