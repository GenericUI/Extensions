package com.nexustools.genericui.ext.mediacontrols.ios

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlButtonConfig
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.genericui.ext.mediacontrols.MediaControlsRegistry
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val iosMediaControlsSuite: JestSuiteNode = jestSuite("IosMediaControlsTest") {
    afterEach {

        MediaControlsRegistry.resetToPlatformDefault()

    }


    it("testIosAndIpadOsNowPlayingAndRemoteCommands", timeoutMs = 10_000L) {

        expect(IosMediaControlsProvider.supportsTarget(BackendTarget.IOS)).toBe(true)
        expect(IosMediaControlsProvider.supportsTarget(BackendTarget.IPadOS)).toBe(true)
        expect(IosMediaControlsProvider.supportsTarget(BackendTarget.Android)).toBe(false)

        val session = IosMediaControlsProvider.createSession()
        val impl = session.nativeImpl as IosMediaControlsImpl
        expect(session.capabilities.supports(MediaControlSurface.SYSTEM_TRANSPORT)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.HARDWARE_KEYS)).toBe(true)

        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        session.updateMetadata(
            MediaControlMetadata(
                title = "iPadOS Track",
                artist = "Composer",
                album = "Studio",
                durationMs = 120_000L
            )
        )
        session.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 15_000L)
        expect(impl.nowPlayingInfoDictionary.isNotEmpty()).toBe(true)

        expect(impl.handleRemoteControlEventSubtype(IosMediaControlsImpl.UI_EVENT_SUBTYPE_REMOTE_TOGGLE_PLAY_PAUSE)).toBe(true)
        expect(impl.handleHardwareMediaKeyInput("MediaTrackNext")).toBe(true)
        expect(impl.handleRemoteCommand(MediaControlAction.SEEK_TO, 45_000L)).toBe(true)
        session.updateButtonConfig(MediaControlButtonConfig(stopEnabled = false))
        expect(impl.handleHardwareMediaKeyInput("UnknownKey")).toBe(false)

        expect(events.size).toEqual(3)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.SYSTEM_TRANSPORT)
        expect(events[1].action).toEqual(MediaControlAction.NEXT)
        expect(events[1].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(events[2].action).toEqual(MediaControlAction.SEEK_TO)
        expect(events[2].seekPositionMs).toEqual(45_000L)

        session.dispose()

    }
}
