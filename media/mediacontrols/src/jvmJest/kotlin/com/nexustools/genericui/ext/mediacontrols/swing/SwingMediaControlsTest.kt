package com.nexustools.genericui.ext.mediacontrols.swing

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlButtonConfig
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingMediaControlsSuite: JestSuiteNode = jestSuite("SwingMediaControlsTest") {

    it("testSwingMultimediaKeyHandling", timeoutMs = 10_000L) {

        val session = SwingMediaControlsProvider.createSession()
        val impl = session.nativeImpl as SwingMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_NEXT)).toBe(true)

        expect(events.size).toEqual(2)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(events[1].action).toEqual(MediaControlAction.NEXT)

        // All remaining RAW_VK_* and XF86_AUDIO_* key codes
        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_MEDIA_PREV_TRACK)).toBe(true)
        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_MEDIA_STOP)).toBe(true)
        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_VOLUME_MUTE)).toBe(true)
        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_VOLUME_UP)).toBe(true)
        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_VOLUME_DOWN)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_PLAY)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_PAUSE)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_STOP)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_PREV)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_MUTE)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_RAISE_VOLUME)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, SwingMediaControlsImpl.XF86_AUDIO_LOWER_VOLUME)).toBe(true)
        expect(impl.handleAwtKeyCodes(0, 0)).toBe(false)

        // Transport action gating via buttonConfig & activeSessions registry
        expect(impl in SwingMediaControlsImpl.activeSessions()).toBe(true)
        session.updateButtonConfig(
            MediaControlButtonConfig(
                playPauseEnabled = false,
                previousEnabled = false,
                nextEnabled = false,
                stopEnabled = true,
                seekEnabled = false
            )
        )
        expect(impl.dispatchTransportAction(MediaControlAction.PLAY)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.PAUSE)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.PLAY_PAUSE)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.PREVIOUS)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.NEXT)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.SEEK_TO, 5000L)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.FAST_FORWARD)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.REWIND)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.STOP)).toBe(true)
        expect(impl.dispatchTransportAction(MediaControlAction.MUTE_TOGGLE)).toBe(true)
        expect(impl.dispatchTransportAction(MediaControlAction.VOLUME_UP)).toBe(true)
        expect(impl.dispatchTransportAction(MediaControlAction.VOLUME_DOWN)).toBe(true)

        // Disabling HARDWARE_KEYS surface suppresses handleAwtKeyCodes
        session.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT)
        expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_MEDIA_PLAY_PAUSE)).toBe(false)

        session.dispose()
        expect(impl in SwingMediaControlsImpl.activeSessions()).toBe(false)

    }
}
