package com.nexustools.genericui.ext.mediacontrols.linux

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.ext.mediacontrols.MediaControlEvent
import com.nexustools.genericui.ext.mediacontrols.MediaControlEventSource
import com.nexustools.genericui.ext.mediacontrols.MediaControlMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlSurface
import com.nexustools.genericui.ext.mediacontrols.MediaControlsRegistry
import com.nexustools.genericui.ext.mediacontrols.MediaPlaybackStatus
import com.nexustools.genericui.ext.mediacontrols.gtk.GtkMediaControlsImpl
import com.nexustools.genericui.ext.mediacontrols.gtk.GtkMediaControlsProvider
import com.nexustools.genericui.ext.mediacontrols.kde.KdeMediaControlsImpl
import com.nexustools.genericui.ext.mediacontrols.kde.KdeMediaControlsProvider
import com.nexustools.genericui.gtk.GtkWindowNativeImpl
import com.nexustools.genericui.kde.KdeWindowNativeImpl
import platform.posix.usleep
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val linuxMediaControlsSuite: JestSuiteNode = jestSuite("LinuxMediaControlsTest") {
    afterEach {

        MediaControlsRegistry.resetToPlatformDefault()

    }


    it("testGtkAndKdeMediaKeysAndSessionLifecycle", timeoutMs = 10_000L) {

        val gtkSession = GtkMediaControlsProvider.createSession()
        val gtkImpl = gtkSession.nativeImpl as GtkMediaControlsImpl
        val gtkEvents = mutableListOf<MediaControlEvent>()
        gtkSession.addListener { gtkEvents.add(it) }
        gtkSession.activate()
        gtkSession.updateMetadata(MediaControlMetadata(title = "GTK Song", artist = "GenericUI"))
        gtkSession.updatePlaybackState(MediaPlaybackStatus.PLAYING, positionMs = 4_000L, durationMs = 60_000L)

        expect(gtkImpl.handleGdkKeySym(GtkMediaControlsImpl.GDK_KEY_AUDIO_PLAY)).toBe(true)
        expect(gtkImpl.handleXf86AudioKeyName("XF86AudioNext")).toBe(true)
        expect(gtkEvents.size).toEqual(2)
        expect(gtkEvents[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(gtkEvents[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(gtkEvents[1].action).toEqual(MediaControlAction.NEXT)
        gtkSession.dispose()

        val kdeSession = KdeMediaControlsProvider.createSession()
        val kdeImpl = kdeSession.nativeImpl as KdeMediaControlsImpl
        val kdeEvents = mutableListOf<MediaControlEvent>()
        kdeSession.addListener { kdeEvents.add(it) }
        kdeSession.activate()

        expect(kdeImpl.handleKdeKeyCode(KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE)).toBe(true)
        expect(kdeImpl.handleXf86AudioKeyName("XF86AudioStop")).toBe(true)
        expect(kdeEvents.size).toEqual(2)
        expect(kdeEvents[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(kdeEvents[1].action).toEqual(MediaControlAction.STOP)
        kdeSession.dispose()

    }


    it("testGtkWindowKeyHookDispatchAndCrossSourceDeduplication", timeoutMs = 10_000L) {

        val gtkWindow = GtkWindowNativeImpl()
        val gtkSession = GtkMediaControlsProvider.createSession()
        val gtkImpl = gtkSession.nativeImpl as GtkMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        gtkSession.addListener { events.add(it) }
        gtkSession.activate()

        // Dispatches XF86AudioPlay from GtkWindowNativeImpl key press
        gtkWindow.dispatchKeyDown(KeyEvent(key = "XF86AudioPlay", code = "XF86AudioPlay", keyCode = 172))
        expect(events.size).toEqual(1)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)

        // Repeat key event is ignored
        gtkWindow.dispatchKeyDown(KeyEvent(key = "XF86AudioPlay", code = "XF86AudioPlay", keyCode = 172, isRepeat = true))
        expect(events.size).toEqual(1)

        // MPRIS transport Play/Pause within 150ms is deduplicated
        expect(gtkImpl.handleMprisTransportAction(MediaControlAction.PAUSE)).toBe(false)
        expect(gtkImpl.handleMprisTransportAction(MediaControlAction.PLAY)).toBe(false)
        expect(events.size).toEqual(1)

        // Disabling HARDWARE_KEYS surface prevents window hook dispatch
        gtkSession.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT)
        gtkWindow.dispatchKeyDown(KeyEvent(key = "XF86AudioNext", code = "XF86AudioNext", keyCode = 171))
        expect(events.size).toEqual(1)
        gtkSession.enabledSurfaces = MediaControlSurface.entries.toSet()

        // After >150ms, opposite-source MPRIS transport succeeds
        usleep(170_000u)
        expect(gtkImpl.handleMprisTransportAction(MediaControlAction.PLAY)).toBe(true)
        expect(events.size).toEqual(2)
        expect(events[1].source).toEqual(MediaControlEventSource.SYSTEM_TRANSPORT)

        // Disposing session unregisters hook
        gtkSession.dispose()
        gtkWindow.dispatchKeyDown(KeyEvent(key = "XF86AudioStop", code = "XF86AudioStop", keyCode = 174))
        expect(events.size).toEqual(2)
        gtkWindow.dispose()

    }


    it("testKdeWindowKeyHookDispatchAndCrossSourceDeduplication", timeoutMs = 10_000L) {

        val kdeWindow = KdeWindowNativeImpl()
        val kdeSession = KdeMediaControlsProvider.createSession()
        val kdeImpl = kdeSession.nativeImpl as KdeMediaControlsImpl
        val events = mutableListOf<MediaControlEvent>()
        kdeSession.addListener { events.add(it) }
        kdeSession.activate()

        // Dispatches Qt::Key_MediaTogglePlayPause from KdeWindowNativeImpl key press
        kdeWindow.dispatchKeyDown(
            KeyEvent(
                key = "Key_${KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE}",
                code = "Key_${KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE}",
                keyCode = KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE
            )
        )
        expect(events.size).toEqual(1)
        expect(events[0].action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)

        // Repeat key event is ignored
        kdeWindow.dispatchKeyDown(
            KeyEvent(
                key = "Key_${KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE}",
                code = "Key_${KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE}",
                keyCode = KdeMediaControlsImpl.KDE_KEY_MEDIA_TOGGLE_PLAY_PAUSE,
                isRepeat = true
            )
        )
        expect(events.size).toEqual(1)

        // MPRIS transport Pause within 150ms is deduplicated
        expect(kdeImpl.handleMprisTransportAction(MediaControlAction.PAUSE)).toBe(false)
        expect(events.size).toEqual(1)

        // After >150ms, MPRIS transport succeeds
        usleep(170_000u)
        expect(kdeImpl.handleMprisTransportAction(MediaControlAction.PAUSE)).toBe(true)
        expect(events.size).toEqual(2)
        expect(events[1].source).toEqual(MediaControlEventSource.SYSTEM_TRANSPORT)

        // Disposing session unregisters hook
        kdeSession.dispose()
        kdeWindow.dispatchKeyDown(
            KeyEvent(
                key = "Key_${KdeMediaControlsImpl.KDE_KEY_MEDIA_NEXT}",
                code = "Key_${KdeMediaControlsImpl.KDE_KEY_MEDIA_NEXT}",
                keyCode = KdeMediaControlsImpl.KDE_KEY_MEDIA_NEXT
            )
        )
        expect(events.size).toEqual(2)
        kdeWindow.dispose()

    }
}
