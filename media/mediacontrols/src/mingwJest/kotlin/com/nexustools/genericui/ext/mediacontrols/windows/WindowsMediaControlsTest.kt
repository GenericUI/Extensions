@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.mediacontrols.windows

import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlButtonConfig
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import platform.windows.Sleep
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsMediaControlsSuite: JestSuiteNode = jestSuite("WindowsMediaControlsTest") {

    it("testWindowsCapabilitiesAndMediaKeyHandling", timeoutMs = 10_000L) {

        val session = WindowsMediaControlsProvider.createSession()
        val impl = session.nativeImpl as WindowsMediaControlsImpl
        expect(session.capabilities.supports(MediaControlSurface.SYSTEM_TRANSPORT)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.WINDOW_PREVIEW)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.HARDWARE_KEYS)).toBe(true)

        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }

        session.activate()
        expect(impl.handleVirtualKey(WindowsMediaControlsImpl.VK_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(impl.handleVirtualKey(WindowsMediaControlsImpl.VK_MEDIA_NEXT_TRACK)).toBe(true)
        expect(impl.handleAppCommand(WindowsMediaControlsImpl.APPCOMMAND_MEDIA_FAST_FORWARD)).toBe(true)

        expect(events.size).toEqual(3)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(events[1].action).toEqual(MediaControlAction.NEXT)
        expect(events[2].action).toEqual(MediaControlAction.FAST_FORWARD)
        expect(events[2].source).toEqual(MediaControlEventSource.SYSTEM_TRANSPORT)

        session.dispose()

    }


    it("testWindowsTaskbarButtonSnapshotAndClicks", timeoutMs = 10_000L) {

        val session = WindowsMediaControlsProvider.createSession()
        val impl = session.nativeImpl as WindowsMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        val initialSnapshot = impl.resolveTaskbarButtonsSnapshot()
        expect(initialSnapshot.size).toEqual(4)
        expect(initialSnapshot[1].first).toEqual(WindowsMediaControlsImpl.THUMB_BUTTON_PLAY_PAUSE_ID)
        expect(initialSnapshot[1].second).toEqual("")

        session.updateButtonConfig(MediaControlButtonConfig(playTooltip = "Play", pauseTooltip = "Pause"))
        expect(impl.resolveTaskbarButtonsSnapshot()[1].second).toEqual("Play")

        // Click Play/Pause while STOPPED -> dispatches PLAY
        expect(impl.handleTaskbarButtonClick(WindowsMediaControlsImpl.THUMB_BUTTON_PLAY_PAUSE_ID)).toBe(true)
        expect(events.last().action).toEqual(MediaControlAction.PLAY)
        expect(events.last().source).toEqual(MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR)

        // Update state to PLAYING -> tooltip changes to Pause and click dispatches PAUSE
        session.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 10_000L, durationMs = 60_000L)
        val playingSnapshot = impl.resolveTaskbarButtonsSnapshot()
        expect(playingSnapshot[1].second).toEqual("Pause")
        expect(impl.handleTaskbarButtonClick(WindowsMediaControlsImpl.THUMB_BUTTON_PLAY_PAUSE_ID)).toBe(true)
        expect(events.last().action).toEqual(MediaControlAction.PAUSE)

        // Stop button disabled by default -> click returns false
        expect(impl.handleTaskbarButtonClick(WindowsMediaControlsImpl.THUMB_BUTTON_STOP_ID)).toBe(false)

        // Enable stop button in config -> click dispatches STOP
        session.updateButtonConfig(MediaControlButtonConfig(stopEnabled = true, stopTooltip = "Stop Playback"))
        val updatedSnapshot = impl.resolveTaskbarButtonsSnapshot()
        expect(updatedSnapshot[3].second).toEqual("Stop Playback")
        expect(updatedSnapshot[3].third).toEqual(WindowsMediaControlsImpl.THBF_ENABLED)
        expect(impl.handleTaskbarButtonClick(WindowsMediaControlsImpl.THUMB_BUTTON_STOP_ID)).toBe(true)
        expect(events.last().action).toEqual(MediaControlAction.STOP)

        session.dispose()

    }


    it("testWin32MediaThumbIconFactoryAndButtonIconResolution", timeoutMs = 10_000L) {

        val session = WindowsMediaControlsProvider.createSession()
        val impl = session.nativeImpl as WindowsMediaControlsImpl
        session.activate()

        val prevIcon = impl.resolveTaskbarButtonIcon(WindowsMediaControlsImpl.THUMB_BUTTON_PREVIOUS_ID)
        val playIcon = impl.resolveTaskbarButtonIcon(WindowsMediaControlsImpl.THUMB_BUTTON_PLAY_PAUSE_ID)
        val nextIcon = impl.resolveTaskbarButtonIcon(WindowsMediaControlsImpl.THUMB_BUTTON_NEXT_ID)
        val stopIcon = impl.resolveTaskbarButtonIcon(WindowsMediaControlsImpl.THUMB_BUTTON_STOP_ID)

        expect(prevIcon).toBeNotNull(); if (prevIcon == null) throw AssertionError("Expected prevIcon to be non-null")
        expect(playIcon).toBeNotNull(); if (playIcon == null) throw AssertionError("Expected playIcon to be non-null")
        expect(nextIcon).toBeNotNull(); if (nextIcon == null) throw AssertionError("Expected nextIcon to be non-null")
        expect(stopIcon).toBeNotNull(); if (stopIcon == null) throw AssertionError("Expected stopIcon to be non-null")
        expect(impl.resolveTaskbarButtonIcon(WindowsMediaControlsImpl.THUMB_BUTTON_PREVIOUS_ID)).toEqual(prevIcon)

        session.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 5_000L, durationMs = 30_000L)
        val pauseIcon = impl.resolveTaskbarButtonIcon(WindowsMediaControlsImpl.THUMB_BUTTON_PLAY_PAUSE_ID)
        expect(pauseIcon).toBeNotNull(); if (pauseIcon == null) throw AssertionError("Expected pauseIcon to be non-null")
        expect(pauseIcon).not.toEqual(playIcon)

        session.dispose()

    }


    it("testWindowsCrossSourceDeduplicationBetweenKeyboardHookAndAppCommand", timeoutMs = 10_000L) {

        val session = WindowsMediaControlsProvider.createSession()
        val impl = session.nativeImpl as WindowsMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        session.addListener { events.add(it) }
        session.activate()

        // Same-source rapid virtual key presses are not suppressed.
        expect(impl.handleVirtualKey(WindowsMediaControlsImpl.VK_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(impl.handleVirtualKey(WindowsMediaControlsImpl.VK_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(events.size).toEqual(2)

        // Opposite-source WM_APPCOMMAND within 150ms across {PLAY, PAUSE, PLAY_PAUSE} is dropped.
        expect(impl.handleAppCommand(WindowsMediaControlsImpl.APPCOMMAND_MEDIA_PLAY_PAUSE)).toBe(false)
        expect(impl.handleAppCommand(WindowsMediaControlsImpl.APPCOMMAND_MEDIA_PLAY)).toBe(false)
        expect(impl.handleAppCommand(WindowsMediaControlsImpl.APPCOMMAND_MEDIA_PAUSE)).toBe(false)
        expect(events.size).toEqual(2)

        // simulateMediaKeyEvent bypasses cross-source dedupe.
        session.simulateMediaKey(MediaControlAction.PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)
        expect(events.size).toEqual(3)

        // Distinct action from WM_APPCOMMAND succeeds, and duplicate virtual key within 150ms is dropped.
        expect(impl.handleAppCommand(WindowsMediaControlsImpl.APPCOMMAND_MEDIA_NEXTTRACK)).toBe(true)
        expect(impl.handleVirtualKey(WindowsMediaControlsImpl.VK_MEDIA_NEXT_TRACK)).toBe(false)
        expect(events.size).toEqual(4)

        // After >150ms, opposite-source WM_APPCOMMAND play/pause succeeds again.
        Sleep(170u)
        expect(impl.handleAppCommand(WindowsMediaControlsImpl.APPCOMMAND_MEDIA_PLAY_PAUSE)).toBe(true)
        expect(events.size).toEqual(5)

        session.dispose()

    }
}
