package com.nexustools.genericui.ext.overlay.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayerSizingMode
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.overlay.HybridOverlayLayoutMode
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayActions
import com.nexustools.genericui.ext.overlay.OverlayButtonVariant
import com.nexustools.genericui.ext.overlay.OverlayIconType
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.genericui.ext.overlay.YoutubeOverlayConfig
import com.nexustools.genericui.ext.overlay.YoutubeTimelinePlacement
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayDslExtendedSuite: JestSuiteNode = jestSuite("OverlayDslExtendedTest") {

    it("supports OverlayLayerDsl positioning and YoutubeOverlayDsl above-controls timeline placement", timeoutMs = 10_000L) {
        val child = Container("badge-layer")
        val fillChild = Container("fill-layer")
        val elChild = Container("el-layer").apply { id = "el-id" }
        var overlayBlockRan = false
        val titleCfg = OverlayWindowTitleBarConfig(enabled = false)
        val overlay = buildOverlay(
            state = OverlayState(title = "Test"),
            actions = OverlayActions(),
            themeColorHex = "#336699",
            windowTitleBarEnabled = true,
            windowTitleBarConfig = titleCfg,
            id = "ov-root",
            classes = "ov-cls"
        ) {
            overlayBlockRan = true
            floatingLayer(
                component = child,
                alignment = LayerAlignment.BOTTOM_START,
                offsetXPx = 12,
                offsetYPx = -8,
                leftPercent = 10f,
                topPercent = 20f,
                rightPx = 4,
                bottomPx = 6,
                zIndex = 3,
                passThroughPointerEvents = false
            )
            fillLayer(fillChild, zIndex = 1, passThroughPointerEvents = true)
            overlayElement(elChild, constraint = LayerConstraint.fill(zIndex = 2))
        }
        expect(overlayBlockRan).toBe(true)
        expect(overlay.id).toBe("ov-root")
        expect(overlay.hasClass("ov-cls")).toBe(true)
        expect(overlay.windowTitleBarConfig.enabled).toBe(true)
        val constraint = overlay.getLayerConstraint(child)
        expect(constraint?.sizingMode).toBe(LayerSizingMode.FLOAT)
        expect(constraint?.alignment).toBe(LayerAlignment.BOTTOM_START)
        expect(constraint?.offsetXPx).toBe(12)
        expect(constraint?.offsetYPx).toBe(-8)
        expect(overlay.getLayerConstraint(fillChild)?.passThroughPointerEvents).toBe(true)
        expect(overlay.getLayerConstraint(elChild)?.zIndex).toBe(2)

        val yt = buildYoutubePlayerOverlay(
            config = YoutubeOverlayConfig(timelinePlacement = YoutubeTimelinePlacement.ABOVE_CONTROLS),
            state = MediaOverlayState.applyTo(
                OverlayState(title = "Above"),
                MediaOverlayState(positionSec = 30.0, durationSec = 90.0)
            ),
            themeColorHex = "#112233",
            windowTitleBarEnabled = true,
            id = "yt-above",
            classes = "yt-cls"
        )
        expect(yt.timelinePlacement).toBe(YoutubeTimelinePlacement.ABOVE_CONTROLS)
        expect(yt.timeReadoutLabel.text).toBe("0:30 / 1:30")
        expect(yt.hasClass("yt-cls")).toBe(true)

        var hybridChangedTo: HybridOverlayLayoutMode? = null
        val hybridCtrl = yt.hybridOverlayDifference(
            initialMode = HybridOverlayLayoutMode.MEDIUM_LARGE,
            bindToOverlayResize = false,
            onLayoutModeChanged = { hybridChangedTo = it }
        ) {
            updateForViewport(viewportWidthDp = 400, viewportHeightDp = 700)
        }
        expect(hybridCtrl.currentMode).toBe(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        expect(hybridChangedTo).toBe(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)

        var hostBoxRan = false
        val root = buildDiv {
            val host = overlayHostBox(
                themeColorHex = "#abcdef",
                windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = false),
                windowTitleBarEnabled = true,
                id = "host-1",
                classes = "host-cls"
            ) {
                hostBoxRan = true
            }
            expect(host.id).toBe("host-1")
            expect(host.hasClass("host-cls")).toBe(true)

            val attachedPure = host.attachPureOverlay(
                themeColorHex = "#224466",
                windowTitleBarEnabled = true
            ) {
                id = "attached-pure"
            }
            expect(attachedPure.id).toBe("attached-pure")

            val attachedYt = host.attachYoutubePlayerOverlay(
                themeColorHex = "#556677",
                windowTitleBarEnabled = true,
                id = "attached-yt",
                classes = "attached-yt-cls"
            ) {
                isVisible = true
            }
            expect(attachedYt.id).toBe("attached-yt")

            val mountedOverlay = overlay(id = "ov-child", classes = "ov-child-cls", windowTitleBarEnabled = true)
            expect(mountedOverlay.id).toBe("ov-child")

            val mountedYt = youtubePlayerOverlay(
                id = "yt-child",
                classes = "yt-child-cls",
                windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true)
            )
            expect(mountedYt.id).toBe("yt-child")

            var playToggled = 0
            var fsToggled = false
            var ctrlClicked = 0
            val cBtn = overlayControlButton(
                iconType = OverlayIconType.REWIND,
                variant = OverlayButtonVariant.CIRCLE_PILL,
                accentColor = RgbaColor.BLUE,
                backdropFilter = CssFilter.NONE,
                tooltipText = "Settings",
                id = "btn-c",
                classes = "cls-c",
                onClick = { ctrlClicked++ }
            ) { isVisible = true }
            cBtn.onClick?.invoke()
            expect(ctrlClicked).toBe(1)

            val ppBtn = overlayPlayPauseButton(
                isPlaying = false,
                tooltipText = "Play",
                id = "btn-pp",
                classes = "cls-pp",
                onPlayPauseToggle = { playToggled++ }
            ) { isVisible = true }
            expect(ppBtn.id).toBe("btn-pp")

            val fsBtn = overlayFullscreenButton(
                isFullscreen = false,
                tooltipText = "Full",
                id = "btn-fs",
                classes = "cls-fs",
                onFullscreenToggle = { fsToggled = it }
            ) { isVisible = true }
            expect(fsBtn.id).toBe("btn-fs")
        }
        expect(hostBoxRan).toBe(true)
        expect(root.children.size).toBe(6)

        overlay.dispose()
        yt.dispose()
    }
}
