package com.nexustools.genericui.ext.overlay.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerSizingMode
import com.nexustools.genericui.ext.overlay.MediaOverlayState
import com.nexustools.genericui.ext.overlay.OverlayExtension
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayDslSuite: JestSuiteNode = jestSuite("OverlayDslTest") {

    it("testPureOverlayAndOverlayHostBoxDslBuilders", timeoutMs = 10_000L) {

        val target = Container("gui-target")
        val fillChild = Container("gui-fill-layer")
        val floatChild = Container("gui-float-layer")

        val standaloneOverlay = buildOverlay(
            state = MediaOverlayState.applyTo(
                OverlayState(title = "Overlay Title"),
                MediaOverlayState(durationSec = 60.0)
            ),
            themeColorHex = "#38bdf8"
        ) {
            fillLayer(fillChild, zIndex = 1, passThroughPointerEvents = true)
            floatingLayer(
                component = floatChild,
                alignment = LayerAlignment.TOP_END,
                offsetXPx = -16,
                offsetYPx = 16,
                zIndex = 4
            )
        }

        standaloneOverlay.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(standaloneOverlay.state.title).toEqual("Overlay Title")
        expect(MediaOverlayState.from(standaloneOverlay.state).durationSec).toEqual(60.0)
        expect(standaloneOverlay.themeColorHex).toEqual("#38bdf8")
        expect(standaloneOverlay.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)
        expect(standaloneOverlay.elements.size).toEqual(2)
        expect(standaloneOverlay.getLayerConstraint(fillChild)?.sizingMode).toEqual(LayerSizingMode.FILL)
        expect(standaloneOverlay.getLayerConstraint(floatChild)?.sizingMode).toEqual(LayerSizingMode.FLOAT)
        expect(standaloneOverlay.getLayerConstraint(floatChild)?.alignment).toEqual(LayerAlignment.TOP_END)

        val root = Container("root")
        val emptyHost = root.overlayHostBox(
            content = target,
            id = "emptyHost"
        )
        val boundHost = root.overlayHostBox(
            content = Container("gui-video"),
            initialOverlay = standaloneOverlay,
            themeColorHex = "#38bdf8",
            id = "boundHost"
        )
        val inlineOverlay = root.overlay(id = "inlineOverlay")
        inlineOverlay.applyStyleSheet(OverlayExtension.defaultStyleSheet())

        expect(root.children.size).toEqual(3)
        expect(emptyHost.overlay).toBeNull()
        expect(emptyHost.targetComponent === target).toBe(true)
        expect(boundHost.overlay === standaloneOverlay).toBe(true)
        expect(boundHost.themeColorHex).toEqual("#38bdf8")
        expect(inlineOverlay.elements.isEmpty()).toBe(true)
        expect(inlineOverlay.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)

        boundHost.dispose()
        emptyHost.dispose()
        inlineOverlay.dispose()

        val titleBarHost = root.overlayHostBox(
            content = Container("gui-titlebar-target"),
            windowTitleBarEnabled = true,
            windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                heightPx = 36,
                title = "DSL Window Title"
            ),
            id = "titleBarHost"
        )
        expect(titleBarHost.windowTitleBarEnabled).toBe(true)
        expect(titleBarHost.windowTitleBar.config.enabled).toBe(true)
        expect(titleBarHost.windowTitleBarConfig.heightPx).toEqual(36)
        expect(titleBarHost.windowTitleBarConfig.title).toEqual("DSL Window Title")
        expect(titleBarHost.overlayRoot.children.firstOrNull() != null).toBe(true)
        val titledOverlay = root.overlay(windowTitleBarEnabled = true, id = "titledOverlay")
        expect(titledOverlay.windowTitleBarEnabled).toBe(true)
        titleBarHost.dispose()
        titledOverlay.dispose()
    }
}
