package com.nexustools.genericui.ext.mediacontrols.swing

import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlButtonConfig
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlListener
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import javax.swing.JPanel

@JestSuite
val wave7SwingMediaControlsSuite: JestSuiteNode = jestSuite("Wave7SwingMediaControlsTest") {

    it("testSwingMediaControlsPropertiesInactiveGatingAndTransportActions", timeoutMs = 10_000L) {
        val impl = SwingMediaControlsImpl()
        val window = Window("SwingMediaTest")
        val events = mutableListOf<MediaControlEvent>()
        try {
            impl.bindWindow(window)
            expect(impl.boundWindow === window).toBe(true)

            val meta = MediaControlMetadata(
                title = "Track A",
                artist = "Artist B",
                durationMs = 180_000L,
                positionMs = 12_000L,
                playbackRate = 1.5f
            )
            impl.updateMetadata(meta)
            expect(impl.currentMetadata.title).toEqual("Track A")
            expect(impl.currentDurationMs).toEqual(180_000L)
            expect(impl.currentPositionMs).toEqual(12_000L)
            expect(impl.currentPlaybackRate).toEqual(1.5f)

            impl.updatePlaybackStatus(MediaPlaybackStatus.PLAYING, 30_000L, 180_000L, 1.25f)
            expect(impl.currentPlaybackStatus).toEqual(MediaPlaybackStatus.PLAYING)
            expect(impl.currentPositionMs).toEqual(30_000L)
            expect(impl.currentPlaybackRate).toEqual(1.25f)

            val btnCfg = MediaControlButtonConfig(
                playPauseEnabled = true,
                previousEnabled = true,
                nextEnabled = true,
                stopEnabled = true,
                seekEnabled = true
            )
            impl.updateButtonConfig(btnCfg)
            expect(impl.currentButtonConfig).toEqual(btnCfg)

            impl.setListener(MediaControlListener { events.add(it) })

            // Inactive guards
            expect(impl.handleAwtKeyCodes(SwingMediaControlsImpl.RAW_VK_MEDIA_PLAY_PAUSE)).toBe(false)
            expect(impl.dispatchTransportAction(MediaControlAction.PLAY)).toBe(false)

            // Activate & test all transport actions enabled
            impl.setActive(true)
            impl.setActive(true) // already registered in activeSessions
            expect(impl.dispatchTransportAction(MediaControlAction.PLAY)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.PAUSE)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.PLAY_PAUSE)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.NEXT)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.PREVIOUS)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.SEEK_TO, 45_000L)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.FAST_FORWARD)).toBe(true)
            expect(impl.dispatchTransportAction(MediaControlAction.REWIND)).toBe(true)
            expect(events.size).toEqual(8)

            // simulateMediaKeyEvent delegation
            impl.simulateMediaKeyEvent(
                MediaControlAction.STOP,
                MediaControlEventSource.SYSTEM_TRANSPORT,
                null
            )
            expect(events.size).toEqual(9)

            // Toggle enabled surfaces back and forth
            impl.setEnabledSurfaces(setOf(MediaControlSurface.SYSTEM_TRANSPORT))
            impl.setEnabledSurfaces(MediaControlSurface.entries.toSet())

            // Dispatch AWT KeyEvent if not headless so KeyEventDispatcher lambda is exercised
            if (!GraphicsEnvironment.isHeadless()) {
                val panel = JPanel()
                val pressed = KeyEvent(
                    panel,
                    KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(),
                    0,
                    KeyEvent.VK_AGAIN,
                    KeyEvent.CHAR_UNDEFINED
                )
                val released = KeyEvent(
                    panel,
                    KeyEvent.KEY_RELEASED,
                    System.currentTimeMillis(),
                    0,
                    KeyEvent.VK_AGAIN,
                    KeyEvent.CHAR_UNDEFINED
                )
                val kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                kfm.dispatchKeyEvent(pressed)
                kfm.dispatchKeyEvent(released)
            }

            impl.setActive(false)
            expect(impl.isActive()).toBe(false)

            // Dispose and verify idempotency + post-dispose setActive guard
            impl.dispose()
            impl.dispose()
            expect(impl.isDisposed).toBe(true)
            impl.setActive(true)
            expect(impl.isActive()).toBe(false)
        } finally {
            impl.dispose()
        }
    }
}
