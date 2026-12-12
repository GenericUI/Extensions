@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.mediacontrols.macos

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.genericui.ext.mediacontrols.MediaControlsRegistry
import com.nexustools.genericui.ext.mediacontrols.MediaControlsSession
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import com.nexustools.genericui.macos.MacosApplicationNativeImpl
import platform.Foundation.NSNumber
import platform.MediaPlayer.MPMediaItemPropertyAlbumTitle
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyDefaultPlaybackRate
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPNowPlayingPlaybackStatePlaying
import platform.MediaPlayer.MPNowPlayingPlaybackStateStopped
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.posix.usleep
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun encodeSystemDefinedData1(
    keyCode: Int,
    keyState: Int,
    isRepeat: Boolean = false
): Int = ((keyCode and 0xFFFF) shl 16) or ((keyState and 0xFF) shl 8) or (if (isRepeat) 1 else 0)
private fun extractDouble(value: Any?): Double? = when (value) {
    is Double -> value
    is Number -> value.toDouble()
    is NSNumber -> value.doubleValue
    else -> null
}

@JestSuite
val macosMediaControlsSuite: JestSuiteNode = jestSuite("MacosMediaControlsTest") {
    afterEach {

        MacosApplicationNativeImpl.systemDefinedEventHook = null
        MediaControlsRegistry.resetToPlatformDefault()

    }


    it("testProviderRegistrationAndNowPlayingMetadataAndLoadingState", timeoutMs = 10_000L) {

        MacosMediaControlsProvider.register()
        val session = MediaControlsSession()
        expect(session.nativeImpl is MacosMediaControlsImpl).toBe(true)
        val impl = session.nativeImpl as MacosMediaControlsImpl

        expect(session.capabilities.supports(MediaControlSurface.SYSTEM_TRANSPORT)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.HARDWARE_KEYS)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.WINDOW_PREVIEW)).toBe(false)

        session.activate()
        session.updateMetadata(
            MediaControlMetadata(
                title = "   ",
                artist = "",
                album = "   ",
                durationMs = 90_000L
            )
        )
        session.updatePlaybackState(MediaPlaybackStatus.LOADING, positionMs = 5_000L, durationMs = 90_000L)

        // Blank title gets a non-empty active fallback; blank artist/album are omitted.
        expect(impl.nowPlayingInfoDictionary["MPMediaItemPropertyTitle"]).toEqual("Media Playing")
        expect(impl.nowPlayingInfoDictionary.containsKey("MPMediaItemPropertyArtist")).toBe(false)
        expect(impl.nowPlayingInfoDictionary.containsKey("MPMediaItemPropertyAlbumTitle")).toBe(false)
        expect(impl.nowPlayingInfoDictionary["MPNowPlayingInfoPropertyDefaultPlaybackRate"]).toEqual(1.0)
        expect(impl.nowPlayingInfoDictionary["MPNowPlayingInfoPropertyPlaybackRate"]).toEqual(0.0)
        expect(impl.nowPlayingInfoDictionary["MPNowPlayingPlaybackState"]).toEqual("PLAYING")

        val infoCenter = MPNowPlayingInfoCenter.defaultCenter()
        expect(infoCenter.playbackState).toEqual(MPNowPlayingPlaybackStatePlaying)
        val centerInfo = infoCenter.nowPlayingInfo
        expect(centerInfo).toBeNotNull(); if (centerInfo == null) throw AssertionError("Expected centerInfo to be non-null")
        expect(centerInfo[MPMediaItemPropertyTitle]).toEqual("Media Playing")
        expect(centerInfo[MPMediaItemPropertyArtist]).toBeNull()
        expect(centerInfo[MPMediaItemPropertyAlbumTitle]).toBeNull()
        expect(extractDouble(centerInfo[MPNowPlayingInfoPropertyDefaultPlaybackRate])).toEqual(1.0)
        expect(extractDouble(centerInfo[MPNowPlayingInfoPropertyPlaybackRate])).toEqual(0.0)

        // Transitioning to STOPPED drops playbackState to Stopped.
        session.updatePlaybackState(MediaPlaybackStatus.STOPPED, positionMs = 0L, durationMs = 90_000L)
        expect(infoCenter.playbackState).toEqual(MPNowPlayingPlaybackStateStopped)

        session.dispose()

    }


    it("testSystemDefinedEventDownUpRepeatAndToggle", timeoutMs = 10_000L) {

        val session = MacosMediaControlsProvider.createSession()
        val impl = session.nativeImpl as MacosMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        val downData1 = encodeSystemDefinedData1(
            keyCode = MacosMediaControlsImpl.NX_KEYTYPE_PLAY,
            keyState = MacosMediaControlsImpl.NX_KEYSTATE_DOWN,
            isRepeat = false
        )
        val repeatData1 = encodeSystemDefinedData1(
            keyCode = MacosMediaControlsImpl.NX_KEYTYPE_PLAY,
            keyState = MacosMediaControlsImpl.NX_KEYSTATE_DOWN,
            isRepeat = true
        )
        val upData1 = encodeSystemDefinedData1(
            keyCode = MacosMediaControlsImpl.NX_KEYTYPE_PLAY,
            keyState = MacosMediaControlsImpl.NX_KEYSTATE_UP,
            isRepeat = false
        )

        expect(impl.handleSystemDefinedEvent(MacosMediaControlsImpl.NSEVENT_SUBTYPE_AUX_CONTROL_BUTTONS, downData1)).toBe(true)
        expect(impl.handleSystemDefinedEvent(MacosMediaControlsImpl.NSEVENT_SUBTYPE_AUX_CONTROL_BUTTONS, repeatData1)).toBe(false)
        expect(impl.handleSystemDefinedEvent(MacosMediaControlsImpl.NSEVENT_SUBTYPE_AUX_CONTROL_BUTTONS, upData1)).toBe(false)
        expect(impl.handleSystemDefinedEvent(0, downData1)).toBe(false)

        expect(events.size).toEqual(1)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)

        // Respects HARDWARE_KEYS disabled in enabledSurfaces
        session.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT)
        expect(impl.handleSystemDefinedEvent(MacosMediaControlsImpl.NSEVENT_SUBTYPE_AUX_CONTROL_BUTTONS, downData1)).toBe(false)
        expect(events.size).toEqual(1)

        // Hook integration via MacosApplicationNativeImpl.systemDefinedEventHook
        session.enabledSurfaces = MediaControlSurface.entries.toSet()
        val hook = MacosApplicationNativeImpl.systemDefinedEventHook
        expect(hook).toBeNotNull(); if (hook == null) throw AssertionError("Expected hook to be non-null")
        val nextDown = encodeSystemDefinedData1(
            keyCode = MacosMediaControlsImpl.NX_KEYTYPE_NEXT,
            keyState = MacosMediaControlsImpl.NX_KEYSTATE_DOWN
        )
        val nextUp = encodeSystemDefinedData1(
            keyCode = MacosMediaControlsImpl.NX_KEYTYPE_NEXT,
            keyState = MacosMediaControlsImpl.NX_KEYSTATE_UP
        )
        expect(hook(MacosMediaControlsImpl.NSEVENT_SUBTYPE_AUX_CONTROL_BUTTONS, nextDown)).toBe(true)
        expect(hook(MacosMediaControlsImpl.NSEVENT_SUBTYPE_AUX_CONTROL_BUTTONS, nextUp)).toBe(true)
        expect(events.size).toEqual(2)
        expect(events[1].action).toEqual(MediaControlAction.NEXT)

        session.dispose()
        expect(MacosApplicationNativeImpl.systemDefinedEventHook).toBeNull()

    }


    it("testCrossSourceDeduplicationAndSimulateBypass", timeoutMs = 10_000L) {

        val session = MacosMediaControlsProvider.createSession()
        val impl = session.nativeImpl as MacosMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        // Same-source rapid presses are NOT suppressed.
        expect(impl.handleNxKeyType(MacosMediaControlsImpl.NX_KEYTYPE_PLAY)).toBe(true)
        expect(impl.handleNxKeyType(MacosMediaControlsImpl.NX_KEYTYPE_PLAY)).toBe(true)
        expect(events.size).toEqual(2)

        // Opposite-source duplicate within 150ms across {PLAY, PAUSE, PLAY_PAUSE} is dropped.
        expect(impl.handleRemoteCommand(MediaControlAction.PAUSE)).toBe(false)
        expect(impl.handleRemoteCommand(MediaControlAction.PLAY)).toBe(false)
        expect(impl.handleRemoteCommand(MediaControlAction.PLAY_PAUSE)).toBe(false)
        expect(events.size).toEqual(2)

        // simulateMediaKeyEvent is never suppressed.
        session.simulateMediaKey(MediaControlAction.PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)
        expect(events.size).toEqual(3)
        expect(events[2].action).toEqual(MediaControlAction.PAUSE)

        // Unrelated action from opposite source is not suppressed.
        expect(impl.handleRemoteCommand(MediaControlAction.NEXT)).toBe(true)
        expect(events.size).toEqual(4)
        // Duplicate NEXT from keyboard within 150ms IS suppressed.
        expect(impl.handleNxKeyType(MacosMediaControlsImpl.NX_KEYTYPE_NEXT)).toBe(false)
        expect(events.size).toEqual(4)

        // After 150ms window elapses, opposite-source PLAY is accepted again.
        usleep(170_000u)
        expect(impl.handleRemoteCommand(MediaControlAction.PLAY)).toBe(true)
        expect(events.size).toEqual(5)

        session.dispose()

    }


    it("testDisposeRemovesOnlyOwnTargetsWithoutClobberingSecondActiveSession", timeoutMs = 10_000L) {

        val session1 = MacosMediaControlsProvider.createSession()
        val session2 = MacosMediaControlsProvider.createSession()
        val impl2 = session2.nativeImpl as MacosMediaControlsImpl
        val events2 = mutableListOf<MediaControlEvent>()
        session2.addListener { events2.add(it) }

        session1.activate()
        session1.updateMetadata(MediaControlMetadata(title = "Track 1"))
        session1.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 1_000L, durationMs = 30_000L)

        session2.activate()
        session2.updateMetadata(MediaControlMetadata(title = "Track 2"))
        session2.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 5_000L, durationMs = 60_000L)

        // Disposing session1 must not disable shared remote commands or wipe session2's Now Playing state.
        session1.dispose()

        val commandCenter = MPRemoteCommandCenter.sharedCommandCenter()
        expect(commandCenter.playCommand.enabled).toBe(true)
        expect(commandCenter.pauseCommand.enabled).toBe(true)
        expect(commandCenter.togglePlayPauseCommand.enabled).toBe(true)
        expect(MPNowPlayingInfoCenter.defaultCenter().playbackState).toEqual(MPNowPlayingPlaybackStatePlaying)
        expect(impl2.nowPlayingInfoDictionary["MPMediaItemPropertyTitle"]).toEqual("Track 2")
        expect(impl2.handleRemoteCommand(MediaControlAction.PAUSE)).toBe(true)
        expect(events2.size).toEqual(1)
        expect(events2[0].action).toEqual(MediaControlAction.PAUSE)

        // Disposing the last active session cleans up shared state.
        session2.dispose()
        expect(commandCenter.playCommand.enabled).toBe(false)
        expect(MPNowPlayingInfoCenter.defaultCenter().playbackState).toEqual(MPNowPlayingPlaybackStateStopped)

    }
}
