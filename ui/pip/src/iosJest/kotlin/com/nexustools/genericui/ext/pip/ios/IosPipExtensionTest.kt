@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.pip.ios

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.FragmentPipRegistry
import com.nexustools.genericui.ext.pip.PipContentKind
import com.nexustools.genericui.ext.pip.PipRegistry
import com.nexustools.genericui.ext.pip.PipSessionConfig
import com.nexustools.genericui.ios.IosBaseNativeImpl
import com.nexustools.genericui.ios.IosNativeFactory
import com.nexustools.genericui.ios.UikitEnvironment
import com.nexustools.genericui.ios.UikitViewHandle
import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CALayer
import platform.UIKit.UIView
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class TestVideoTargetComponent(
    private val customView: UIView
) : AbstractComponent("video-player") {
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        IosBaseNativeImpl(UikitViewHandle(customView), "video-player")
}
private class TestVideoFragment(
    target: AbstractComponent
) : Fragment() {
    val pipHelper = FragmentPipHelper(this).apply {
        pipTarget = target
    }

    init {
        addChild(target)
    }
}

@JestSuite
val iosPipExtensionSuite: JestSuiteNode = jestSuite("IosPipExtensionTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {

        savedFactory = GenericUI.activeFactory
        Application.current?.dispose()
        UikitEnvironment.registeredKeyWindow = null
        UikitEnvironment.registeredRootViewController = null
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()

    }

    afterEach {

        Application.current?.dispose()
        UikitEnvironment.registeredKeyWindow = null
        UikitEnvironment.registeredRootViewController = null
        FragmentPipRegistry.clearForTest()
        PipRegistry.resetForTest()
        GenericUI.activeFactory = savedFactory

    }


    it("iosPipProviderRegistersBackendAndReportsDeviceCapabilitiesSafely", timeoutMs = 10_000L) {

        IosPipProvider.register()
        IosPipProvider.register()
        expect(PipRegistry.hasRegisteredFactory()).toBe(true)

        val backend = PipRegistry.createBackend()
        expect(backend).toBeNotNull(); if (backend == null) throw AssertionError("Expected backend to be non-null")
        expect(backend is IosPipBackend).toBe(true)

        val expectedSupported = try {
            AVPictureInPictureController.isPictureInPictureSupported()
        } catch (_: Throwable) {
            false
        }

        val caps = PipRegistry.capabilities()
        expect(caps.isSupported).toEqual(expectedSupported)
        expect(caps.supportsInPlaceWindowPip).toBe(false)
        expect(caps.supportsCustomControlOverlay).toBe(false)
        expect(caps.supportsAutoEnterOnBackground).toEqual(expectedSupported)
        if (expectedSupported) {
            expect(caps.supportedContentKinds).toEqual(setOf(PipContentKind.VIDEO))
        } else {
            expect(caps.supportedContentKinds.isEmpty()).toBe(true)
        }

    }


    it("layerFinderDiscoversNestedAvPlayerLayerAndRejectsNonVideoComponents", timeoutMs = 10_000L) {

        IosPipProvider.register()
        val factory = IosNativeFactory()
        GenericUI.initialize(factory)

        val outerView = UIView(CGRectMake(0.0, 0.0, 320.0, 180.0))
        val innerView = UIView(CGRectMake(0.0, 0.0, 320.0, 180.0))
        val intermediateLayer = CALayer()
        val playerLayer = AVPlayerLayer()
        intermediateLayer.addSublayer(playerLayer)
        innerView.layer.addSublayer(intermediateLayer)
        outerView.addSubview(innerView)

        expect(IosPipLayerFinder.findPlayerLayer(outerView) === playerLayer).toBe(true)
        expect(IosPipLayerFinder.findPlayerLayer(innerView.layer) === playerLayer).toBe(true)

        val plainView = UIView(CGRectMake(0.0, 0.0, 100.0, 100.0))
        plainView.layer.addSublayer(CALayer())
        expect(IosPipLayerFinder.findPlayerLayer(plainView)).toBeNull()

        val videoTarget = TestVideoTargetComponent(outerView)
        val nonVideoButton = Button("Not a Video")
        val rootContainer = Container().apply {
            addChild(videoTarget)
            addChild(nonVideoButton)
        }
        val window = Window(title = "iOS PiP Layer Test")
        window.setContent(rootContainer)
        window.show(factory)

        val backend = IosPipBackend()
        expect(backend.supportsComponent(videoTarget)).toBe(true)
        expect(backend.supportsComponent(nonVideoButton)).toBe(false)
        expect(backend.supportsComponent(rootContainer)).toBe(false)

        // Unsupported non-video target must fail enterPip gracefully
        val nonVideoFragment = TestVideoFragment(Button("Static"))
        val nonVideoBackend = IosPipBackend()
        nonVideoBackend.attachHost(window, nonVideoFragment, nonVideoFragment.pipHelper)
        expect(nonVideoBackend.enterPip()).toBe(false)
        nonVideoBackend.detachHost()

        window.close()
        window.dispose()

    }


    it("controllerDelegateTransitionsModeAndDistinguishesRestoreFromClose", timeoutMs = 10_000L) {

        IosPipProvider.register()
        val factory = IosNativeFactory()
        GenericUI.initialize(factory)

        val hostView = UIView(CGRectMake(0.0, 0.0, 320.0, 180.0))
        val playerLayer = AVPlayerLayer()
        hostView.layer.addSublayer(playerLayer)

        val videoTarget = TestVideoTargetComponent(hostView)
        val fragment = TestVideoFragment(videoTarget)
        var closeRequests = 0
        val modeChanges = mutableListOf<Boolean>()
        fragment.pipHelper.configProvider = { PipSessionConfig(enabled = true, dispatchCloseActionOnDismiss = true) }
        fragment.pipHelper.onCloseRequested = { closeRequests++ }
        fragment.pipHelper.onPipModeChanged = { modeChanges.add(it) }

        val window = Window(title = "iOS PiP Delegate Test")
        window.setContent(fragment)
        window.show(factory)
        fragment.pipHelper.bindWindow(window)

        val supported = try {
            AVPictureInPictureController.isPictureInPictureSupported()
        } catch (_: Throwable) {
            false
        }
        val controller = if (supported) {
            try {
                AVPictureInPictureController(playerLayer = playerLayer)
            } catch (_: Throwable) {
                null
            }?.takeIf { (it as Any?) != null }
        } else {
            null
        }

        if (controller != null) {
            val backend = IosPipBackend()
            backend.attachHost(window, fragment, fragment.pipHelper)

            // Start -> Restore path should NOT trigger dispatchCloseActionOnDismiss / onCloseRequested
            backend.controllerDelegate.pictureInPictureControllerWillStartPictureInPicture(controller)
            backend.controllerDelegate.pictureInPictureControllerDidStartPictureInPicture(controller)
            expect(backend.isInPipMode).toBe(true)
            expect(fragment.pipHelper.isInPipMode).toBe(true)

            var completionResult: Boolean? = null
            backend.controllerDelegate.pictureInPictureController(
                controller,
                restoreUserInterfaceForPictureInPictureStopWithCompletionHandler = { restored ->
                    completionResult = restored
                }
            )
            expect(completionResult).toEqual(true)
            backend.controllerDelegate.pictureInPictureControllerWillStopPictureInPicture(controller)
            backend.controllerDelegate.pictureInPictureControllerDidStopPictureInPicture(controller)
            expect(backend.isInPipMode).toBe(false)
            expect(fragment.pipHelper.isInPipMode).toBe(false)
            expect(closeRequests).toEqual(0)

            // Start -> Close (no restoreUserInterface callback) SHOULD dispatch close -> onCloseRequested
            backend.controllerDelegate.pictureInPictureControllerWillStartPictureInPicture(controller)
            backend.controllerDelegate.pictureInPictureControllerDidStartPictureInPicture(controller)
            expect(backend.isInPipMode).toBe(true)
            backend.controllerDelegate.pictureInPictureControllerWillStopPictureInPicture(controller)
            backend.controllerDelegate.pictureInPictureControllerDidStopPictureInPicture(controller)
            expect(backend.isInPipMode).toBe(false)
            expect(closeRequests).toEqual(1)
            expect(modeChanges).toEqual(listOf(true, false, true, false))
            backend.detachHost()
        }

        fragment.pipHelper.unbindWindow()
        fragment.pipHelper.dispose()
        window.close()
        window.dispose()

    }
}
