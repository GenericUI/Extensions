package com.nexustools.genericui.ext.overlay.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.overlay.OverlayWindowTitleBarConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave7OverlayDslSuite: JestSuiteNode = jestSuite("Wave7OverlayDslTest") {

    it("covers all default-argument and optional-branch paths in OverlayHostDsl, OverlayLayerDsl, and YoutubeOverlayDsl") {
        val standaloneOverlay = buildOverlay()
        expect(standaloneOverlay.id).toBeNull()
        val fillChild = Container("fill-default")
        val floatChild = Container("float-default")
        val elemChild = Container("elem-default")
        standaloneOverlay.fillLayer(fillChild)
        standaloneOverlay.floatingLayer(floatChild)
        val el = standaloneOverlay.overlayElement(elemChild)
        expect(el.elementId).toEqual("overlay-element")

        val defaultHostBox = buildOverlayHostBox()
        expect(defaultHostBox.id).toBeNull()
        expect(defaultHostBox.windowTitleBarEnabled).toBe(false)

        val enabledHostBox = buildOverlayHostBox(
            windowTitleBarEnabled = true,
            windowTitleBarConfig = null
        )
        expect(enabledHostBox.windowTitleBarEnabled).toBe(true)

        val pureAttachedDefault = defaultHostBox.attachPureOverlay()
        expect(pureAttachedDefault.windowTitleBarEnabled).toBe(false)

        val pureAttachedWithConfig = enabledHostBox.attachPureOverlay(
            themeColorHex = "#112233",
            windowTitleBarEnabled = true,
            windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = false)
        ) {
            fillLayer(Container("inner-fill"))
        }
        expect(pureAttachedWithConfig.themeColorHex).toEqual("#112233")
        expect(pureAttachedWithConfig.windowTitleBarConfig.enabled).toBe(true)

        val standaloneYt = buildYoutubePlayerOverlay()
        expect(standaloneYt.id).toBeNull()
        val hybrid = standaloneYt.hybridOverlayDifference()
        expect(hybrid.currentMode).toBeNotNull()

        val root = buildDiv {
            val mountedOverlay = overlay()
            expect(mountedOverlay.id).toBeNull()

            val mountedHost = overlayHostBox(windowTitleBarEnabled = true)
            expect(mountedHost.id).toBeNull()
            expect(mountedHost.windowTitleBarEnabled).toBe(true)

            val attachedYtDefault = mountedHost.attachYoutubePlayerOverlay()
            expect(attachedYtDefault.id).toBeNull()

            val attachedYtCustom = mountedHost.attachYoutubePlayerOverlay(
                themeColorHex = "#ff0000",
                windowTitleBarEnabled = true,
                windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = false),
                id = "yt-attached-id",
                classes = "yt-attached-cls"
            )
            expect(attachedYtCustom.id).toEqual("yt-attached-id")
            expect(attachedYtCustom.hasClass("yt-attached-cls")).toBe(true)
            expect(attachedYtCustom.windowTitleBarConfig.enabled).toBe(true)

            val mountedYt = youtubePlayerOverlay()
            expect(mountedYt.id).toBeNull()

            val ctrlBtn = overlayControlButton()
            expect(ctrlBtn.id).toBeNull()

            var ppBlockRan = false
            val ppBtn = overlayPlayPauseButton {
                ppBlockRan = true
            }
            expect(ppBlockRan).toBe(true)
            expect(ppBtn.id).toBeNull()

            var fsToggled: Boolean? = null
            val fsBtn = overlayFullscreenButton(onFullscreenToggle = { fsToggled = it })
            expect(fsBtn.id).toBeNull()
            fsBtn.onClick?.invoke()
            expect(fsToggled).toBe(true)
        }
        expect(root.children.size).toEqual(6)
    }
}
