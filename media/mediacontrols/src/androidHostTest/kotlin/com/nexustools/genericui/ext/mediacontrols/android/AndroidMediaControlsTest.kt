package com.nexustools.genericui.ext.mediacontrols.android

import android.media.session.PlaybackState
import android.view.KeyEvent
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlButtonConfig
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlsRegistry
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val androidMediaControlsSuite: JestSuiteNode = jestSuite("AndroidMediaControlsTest") {
    afterEach {

        MediaControlsRegistry.resetToPlatformDefault()

    }


    it("testAndroidMediaControlsSessionAndKeyEvents") {

        expect(AndroidMediaControlsProvider.supportsTarget(BackendTarget.Android)).toBe(true)
        expect(AndroidMediaControlsProvider.supportsTarget(BackendTarget.IOS)).toBe(false)

        val session = AndroidMediaControlsProvider.createSession()
        val impl = session.nativeImpl as AndroidMediaControlsImpl
        expect(session.capabilities.supportsSystemTransportControls).toBe(true)
        expect(session.capabilities.supportsKeyboardMediaKeyHook).toBe(true)
        expect(session.capabilities.supportsTaskbarThumbnailButtons).toBe(false)

        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }

        expect(impl.handleAndroidKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)).toBe(false)
        session.activate()

        session.updateMetadata(
            MediaControlMetadata(
                title = "Android Track",
                artist = "GenericUI",
                durationMs = 90_000L
            )
        )
        session.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 12_000L)
        expect(impl.toAndroidPlaybackStateCode(MediaPlaybackStatus.PLAYING)).toEqual(PlaybackState.STATE_PLAYING)

        expect(impl.handleAndroidKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(impl.handleAndroidKeyCode(KeyEvent.KEYCODE_HEADSETHOOK)).toBe(true)
        expect(impl.handleAndroidKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT)).toBe(true)
        expect(impl.handleAndroidKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_UP)).toBe(false)

        expect(impl.dispatchTransportAction(MediaControlAction.SEEK_TO, 30_000L)).toBe(true)
        session.updateButtonConfig(MediaControlButtonConfig(stopEnabled = false, nextEnabled = false))
        expect(impl.dispatchTransportAction(MediaControlAction.STOP)).toBe(false)
        expect(impl.dispatchTransportAction(MediaControlAction.NEXT)).toBe(false)
        expect((impl.computeAllowedPlaybackActions() and PlaybackState.ACTION_SKIP_TO_NEXT) == 0L).toBe(true)

        expect(events.size).toEqual(4)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(events[3].action).toEqual(MediaControlAction.SEEK_TO)
        expect(events[3].seekPositionMs).toEqual(30_000L)
        expect(events[3].source).toEqual(MediaControlEventSource.SYSTEM_TRANSPORT)

        session.dispose()
        expect(session.isDisposed).toBe(true)

    }
}
