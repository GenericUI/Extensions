package com.nexustools.genericui.ext.pip.web

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.FragmentPipRegistry
import com.nexustools.genericui.ext.pip.PipContentKind
import com.nexustools.genericui.ext.pip.PipRegistry
import com.nexustools.genericui.ext.pip.PipSessionConfig
import com.nexustools.genericui.ext.pip.PipTarget
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.window.WindowPresentationMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class WebFakeVideoComponent : Container("web-video"), PipTarget {
    override val pipContentKind: PipContentKind = PipContentKind.VIDEO
}

@JestSuite
val webPipBackendSuite: JestSuiteNode = jestSuite("WebPipBackendTest") {
    beforeEach {
        PipRegistry.resetForTest()
        FragmentPipRegistry.clearForTest()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        UiTimerScheduler.clearAllTimers()
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()
    }

    it("webBackendEntersInPlaceFallbackAndRestoresComponentOnExit", timeoutMs = 10_000L) {
        WebPipProvider.register()
        expect(PipRegistry.hasRegisteredFactory()).toBe(true)

        val backend = WebPipBackend()
        PipRegistry.registerBackendFactory { backend }

        val caps = backend.capabilities
        expect(caps.isSupported).toBe(true)
        expect(caps.supportsInPlaceWindowPip).toBe(true)
        expect(caps.supportsAutoEnterOnTabSwitch).toBe(true)
        expect(caps.supportsCustomControlOverlay).toBe(true)
        expect(PipContentKind.VIDEO in caps.supportedContentKinds).toBe(true)

        val window = Window("Web Player", Size(1024, 600))
        val stageWrapper = Container("web-stage-wrapper")
        val fragment = Fragment()
        val stack = VStack(gapPx = 8)
        val videoComp = WebFakeVideoComponent()
        stack.addChild(videoComp)
        stageWrapper.addChild(stack)
        fragment.addChild(stageWrapper)
        window.setContent(fragment)

        var closeDismissDispatched = false
        val helper = FragmentPipHelper(fragment).apply {
            pipTarget = videoComp
            configProvider = { PipSessionConfig(title = "Web Stream") }
            onCloseRequested = { closeDismissDispatched = true }
        }

        try {
            helper.bindWindow(window)
            expect(helper.enterPip()).toBe(true)
            expect(helper.isInPipMode).toBe(true)
            expect(backend.activeFloatingRoot).toBeNotNull()
            expect(stageWrapper.getAttribute("data-presentation-mode")).toEqual(WindowPresentationMode.COMPACT_FLOATING.name)
            expect(stack.children.any { it === videoComp }).toBe(false)
            expect(stack.children[0].getAttribute("data-pip-placeholder")).toEqual("true")

            val overlay = (backend.activeControlOverlay).also { expect(it).toBeNotNull() }!!
            expect(overlay.titleText).toEqual("Web Stream")
            overlay.closeButton.onClick?.invoke()

            expect(closeDismissDispatched).toBe(true)
            expect(helper.isInPipMode).toBe(false)
            expect(stageWrapper.getAttribute("data-presentation-mode")).toEqual(WindowPresentationMode.NORMAL.name)
            expect(backend.activeFloatingRoot).toBeNull()
            expect(videoComp.parent === stack).toBe(true)
            expect(stack.children[0] === videoComp).toBe(true)
        } finally {
            helper.dispose()
            window.close()
        }
    }
}
