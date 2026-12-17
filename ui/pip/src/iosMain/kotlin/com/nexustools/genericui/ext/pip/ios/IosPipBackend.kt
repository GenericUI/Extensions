@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.pip.ios

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.ComponentWrapper
import com.nexustools.genericui.ext.pip.FragmentPipHelper
import com.nexustools.genericui.ext.pip.PipBackend
import com.nexustools.genericui.ext.pip.PipCapabilities
import com.nexustools.genericui.ext.pip.PipContentKind
import com.nexustools.genericui.window.IWindow
import kotlinx.coroutines.CancellationException
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.objc.sel_registerName

/**
 * iOS & iPadOS [PipBackend] backed by `AVPictureInPictureController` and `AVAudioSession`.
 *
 * Automatically locates an `AVPlayerLayer` in `pipTarget`'s `UIView`/`CALayer` subtree via
 * [IosPipLayerFinder] without depending on `:extensions:media:media`.
 */
class IosPipBackend : PipBackend {

    private var attachedWindow: IWindow? = null
    private var attachedFragment: Fragment? = null
    private var attachedHelper: FragmentPipHelper? = null

    private var activePlayerLayer: AVPlayerLayer? = null
    var pipController: AVPictureInPictureController? = null
        private set

    private var restoreRequestedForStop: Boolean = false
    private var programmaticStopRequested: Boolean = false

    val controllerDelegate: IosPipControllerDelegate = IosPipControllerDelegate(
        onWillStart = {
            restoreRequestedForStop = false
            programmaticStopRequested = false
            attachedHelper?.markEnteringPip(true)
        },
        onDidStart = {
            restoreRequestedForStop = false
            programmaticStopRequested = false
            isInPipMode = true
            attachedHelper?.dispatchPipModeChangedFromBackend(true)
            attachedHelper?.markEnteringPip(false)
        },
        onFailedToStart = { _ ->
            restoreRequestedForStop = false
            programmaticStopRequested = false
            val wasActive = isInPipMode
            isInPipMode = false
            attachedHelper?.markEnteringPip(false)
            if (wasActive) {
                attachedHelper?.dispatchPipModeChangedFromBackend(false)
            }
        },
        onWillStop = {},
        onDidStop = {
            val wasInPip = isInPipMode
            isInPipMode = false
            attachedHelper?.markEnteringPip(false)
            attachedHelper?.dispatchPipModeChangedFromBackend(false)
            if (wasInPip && !restoreRequestedForStop && !programmaticStopRequested) {
                attachedHelper?.dispatchCloseRequestedFromBackend()
            }
            restoreRequestedForStop = false
            programmaticStopRequested = false
        },
        onRestoreUserInterface = { completionHandler ->
            restoreRequestedForStop = true
            completionHandler(true)
        }
    )

    override val capabilities: PipCapabilities
        get() {
            val supported = isPipSupportedBySystem()
            return PipCapabilities(
                isSupported = supported,
                supportedContentKinds = if (supported) setOf(PipContentKind.VIDEO) else emptySet(),
                supportsCustomControlOverlay = false,
                supportsInPlaceWindowPip = false,
                supportsAutoEnterOnMinimize = false,
                supportsAutoEnterOnBackground = supported,
                supportsAutoEnterOnTabSwitch = false
            )
        }

    override var isInPipMode: Boolean = false
        private set

    override fun supportsComponent(component: AbstractComponent): Boolean {
        var cur: AbstractComponent? = component
        val visited = mutableListOf<AbstractComponent>()
        while (cur != null && visited.none { it === cur }) {
            visited.add(cur)
            if (IosPipLayerFinder.findPlayerLayer(cur) != null) return true
            cur = (cur as? ComponentWrapper)?.wrappedComponent
        }
        return false
    }

    override fun attachHost(
        window: IWindow?,
        fragment: Fragment?,
        helper: FragmentPipHelper
    ) {
        attachedWindow = window
        attachedFragment = fragment
        attachedHelper = helper
        syncSessionState()
    }

    override fun detachHost() {
        pipController?.delegate = null
        pipController = null
        activePlayerLayer = null
        attachedWindow = null
        attachedFragment = null
        attachedHelper = null
        isInPipMode = false
        restoreRequestedForStop = false
        programmaticStopRequested = false
    }

    override fun syncSessionState() {
        val helper = attachedHelper ?: return
        ensureControllerForTarget(helper.resolveEffectiveTarget())
        val ctrl = pipController ?: return
        val enabled = helper.isEffectivelyEnabled()
        val config = helper.resolveEffectiveConfig()
        val supportsAutoInline = try {
            ctrl.respondsToSelector(sel_registerName("setCanStartPictureInPictureAutomaticallyFromInline:"))
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
        if (supportsAutoInline) {
            try {
                ctrl.canStartPictureInPictureAutomaticallyFromInline =
                    config.autoEnterOnBackground && enabled
            } catch (err: Exception) {
                if (err is CancellationException) throw err
            }
        }
    }

    override fun enterPip(): Boolean {
        if (!isPipSupportedBySystem()) return false
        val helper = attachedHelper ?: return false
        if (!helper.isEffectivelyEnabled()) return false

        configurePlaybackAudioSession()
        ensureControllerForTarget(helper.resolveEffectiveTarget())

        val ctrl = pipController ?: return false
        val ctrlActive = try {
            ctrl.pictureInPictureActive
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
        if (isInPipMode || ctrlActive) {
            return true
        }
        val possible = try {
            ctrl.pictureInPicturePossible
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
        if (!possible) {
            return false
        }

        restoreRequestedForStop = false
        programmaticStopRequested = false
        helper.markEnteringPip(true)
        return try {
            ctrl.startPictureInPicture()
            true
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            helper.markEnteringPip(false)
            false
        }
    }

    override fun exitPip(): Boolean {
        val ctrl = pipController ?: return false
        val ctrlActive = try {
            ctrl.pictureInPictureActive
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
        val active = isInPipMode || ctrlActive
        if (!active) return false
        programmaticStopRequested = true
        return try {
            ctrl.stopPictureInPicture()
            true
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            programmaticStopRequested = false
            false
        }
    }

    private fun ensureControllerForTarget(target: AbstractComponent?) {
        var layer: AVPlayerLayer? = null
        var cur: AbstractComponent? = target
        val visited = mutableListOf<AbstractComponent>()
        while (cur != null && visited.none { it === cur }) {
            visited.add(cur)
            layer = IosPipLayerFinder.findPlayerLayer(cur)
            if (layer != null) break
            cur = (cur as? ComponentWrapper)?.wrappedComponent
        }
        if (layer == null) {
            if (!isInPipMode) {
                pipController?.delegate = null
                pipController = null
                activePlayerLayer = null
            }
            return
        }
        if (layer === activePlayerLayer && pipController != null) {
            return
        }

        pipController?.delegate = null
        pipController = null
        activePlayerLayer = layer

        if (!isPipSupportedBySystem()) {
            return
        }
        configurePlaybackAudioSession()
        val created = try {
            val c = AVPictureInPictureController(playerLayer = layer)
            if ((c as Any?) != null) {
                c.delegate = controllerDelegate
                c
            } else {
                null
            }
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            null
        }
        pipController = created
    }

    private fun configurePlaybackAudioSession() {
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, error = null)
            session.setActive(true, error = null)
        } catch (err: Exception) {
            if (err is CancellationException) throw err
        }
    }

    private fun isPipSupportedBySystem(): Boolean =
        try {
            AVPictureInPictureController.isPictureInPictureSupported()
        } catch (err: Exception) {
            if (err is CancellationException) throw err
            false
        }
}
