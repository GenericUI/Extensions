package com.nexustools.genericui.ext.mediacontrols

import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.window.IWindow
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class TestMediaControlsNativeImpl(
    override val capabilities: MediaControlsCapabilities = MediaControlsCapabilities()
) : MediaControlsNativeImpl {
    private val state = MediaControlsStateSupport(capabilities)

    val boundWindow: IWindow?
        get() = state.boundWindow
    val currentMetadata: MediaControlMetadata
        get() = state.currentMetadata
    val currentPlaybackStatus: MediaPlaybackStatus
        get() = state.currentPlaybackStatus
    val currentPositionMs: Long
        get() = state.currentPositionMs
    val currentDurationMs: Long
        get() = state.currentDurationMs
    val currentPlaybackRate: Float
        get() = state.currentPlaybackRate
    val currentButtonConfig: MediaControlButtonConfig
        get() = state.currentButtonConfig

    override val isDisposed: Boolean
        get() = state.isDisposed

    override fun bindWindow(window: IWindow?) = state.bindWindow(window)
    override fun setActive(active: Boolean) { state.setActive(active) }
    override fun isActive(): Boolean = state.isActive()
    override fun setEnabledSurfaces(surfaces: Set<MediaControlSurface>) = state.setEnabledSurfaces(surfaces)
    override fun updateMetadata(metadata: MediaControlMetadata) = state.updateMetadata(metadata)
    override fun updatePlaybackStatus(
        status: MediaPlaybackStatus,
        positionMs: Long,
        durationMs: Long,
        playbackRate: Float
    ) = state.updatePlaybackStatus(status, positionMs, durationMs, playbackRate)
    override fun updateButtonConfig(config: MediaControlButtonConfig) = state.updateButtonConfig(config)
    override fun setListener(listener: MediaControlListener?) = state.setListener(listener)
    override fun simulateMediaKeyEvent(
        action: MediaControlAction,
        source: MediaControlEventSource,
        seekPositionMs: Long?
    ) {
        state.dispatchEvent(action, source, seekPositionMs)
    }
    override fun dispose() = state.markDisposed()
}

@JestSuite
val mediaControlsSessionSuite: JestSuiteNode = jestSuite("MediaControlsSessionTest") {
    afterEach {

        MediaControlsRegistry.resetToPlatformDefault()

    }


    it("testRegistryDefaultsToPlatformFactoryAndFailsFastWhenUninstalled", timeoutMs = 10_000L) {

        MediaControlsRegistry.resetToPlatformDefault()
        expect(MediaControlsRegistry.factory).toBeNotNull()
        val defaultSession = MediaControlsSession()
        expect(defaultSession.nativeImpl).toBeNotNull()
        defaultSession.dispose()

        MediaControlsRegistry.factory = null
        var caughtFailure1: Throwable? = null
        try {
            MediaControlsRegistry.createNativeImpl()
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is IllegalStateException).toBe(true)
        var caughtFailure2: Throwable? = null
        try {
            MediaControlsSession()
        } catch (t: Throwable) {
            caughtFailure2 = t
        }
        expect(caughtFailure2 is IllegalStateException).toBe(true)

    }


    it("testSessionLifecycleAndWindowBinding", timeoutMs = 10_000L) {

        val window = Window("Media Player")
        val impl = TestMediaControlsNativeImpl()
        val session = MediaControlsSession(window = window, nativeImpl = impl)

        expect(session.boundWindow === window).toBe(true)
        expect(impl.boundWindow === window).toBe(true)
        expect(session.isActive).toBe(false)
        expect(session.isDisposed).toBe(false)

        session.activate()
        expect(session.isActive).toBe(true)
        expect(impl.isActive()).toBe(true)

        session.deactivate()
        expect(session.isActive).toBe(false)
        expect(impl.isActive()).toBe(false)

        session.activate()
        session.dispose()
        expect(session.isDisposed).toBe(true)
        expect(session.isActive).toBe(false)
        expect(session.boundWindow).toBeNull()
        expect(impl.boundWindow).toBeNull()

    }


    it("testMetadataPlaybackStateAndButtonConfigUpdates", timeoutMs = 10_000L) {

        val impl = TestMediaControlsNativeImpl()
        val session = MediaControlsSession(nativeImpl = impl)
        val artwork = ImageBuffer(16, 16)

        val meta = MediaControlMetadata(
            title = "Symphony No. 9",
            subtitle = "Movement IV",
            artist = "Beethoven",
            album = "Choral",
            artwork = artwork,
            artworkUrl = "https://example.com/art.png",
            durationMs = 240_000L,
            positionMs = 15_000L,
            playbackRate = 1.0f
        )
        session.updateMetadata(meta)
        expect(impl.currentMetadata.title).toEqual("Symphony No. 9")
        expect(impl.currentMetadata.artist).toEqual("Beethoven")
        expect(impl.currentDurationMs).toEqual(240_000L)
        expect(impl.currentPositionMs).toEqual(15_000L)

        session.updatePlaybackState(
            status = MediaPlaybackStatus.PLAYING,
            positionMs = 42_500L,
            durationMs = 240_000L,
            playbackRate = 1.25f
        )
        expect(session.playbackStatus).toEqual(MediaPlaybackStatus.PLAYING)
        expect(impl.currentPlaybackStatus).toEqual(MediaPlaybackStatus.PLAYING)
        expect(session.metadata.positionMs).toEqual(42_500L)
        expect(impl.currentPositionMs).toEqual(42_500L)
        expect(session.metadata.playbackRate).toEqual(1.25f)
        expect(impl.currentPlaybackRate).toEqual(1.25f)

        val btnCfg = MediaControlButtonConfig(
            playPauseEnabled = true,
            previousEnabled = false,
            nextEnabled = true,
            stopEnabled = true,
            seekEnabled = false,
            previousTooltip = "Prev Track",
            playTooltip = "Resume",
            pauseTooltip = "Hold",
            nextTooltip = "Skip",
            stopTooltip = "Halt"
        )
        session.updateButtonConfig(btnCfg)
        expect(session.buttonConfig).toEqual(btnCfg)
        expect(impl.currentButtonConfig).toEqual(btnCfg)

    }


    it("testEventDispatchAcrossAllSourcesAndToggleFlags", timeoutMs = 10_000L) {

        MediaControlsRegistry.factory = { TestMediaControlsNativeImpl() }
        val received = mutableListOf<MediaControlEvent>()
        val session = MediaControlsSession()
        val listener = MediaControlListener { event -> received.add(event) }
        session.addListener(listener)

        session.simulateMediaKey(MediaControlAction.PLAY_PAUSE)
        expect(received.isEmpty()).toBe(true)

        session.activate()

        session.simulateMediaKey(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(received.size).toEqual(1)
        expect(received.last().action).toEqual(MediaControlAction.PLAY_PAUSE)
        expect(received.last().source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)

        session.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT, MediaControlSurface.WINDOW_PREVIEW)
        session.simulateMediaKey(MediaControlAction.NEXT, MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(received.size).toEqual(1)
        session.enabledSurfaces = MediaControlSurface.entries.toSet()

        session.simulateMediaKey(
            action = MediaControlAction.PREVIOUS,
            source = MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR
        )
        expect(received.size).toEqual(2)
        expect(received.last().action).toEqual(MediaControlAction.PREVIOUS)
        expect(received.last().source).toEqual(MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR)

        session.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT, MediaControlSurface.HARDWARE_KEYS)
        session.simulateMediaKey(
            action = MediaControlAction.STOP,
            source = MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR
        )
        expect(received.size).toEqual(2)
        session.enabledSurfaces = MediaControlSurface.entries.toSet()

        session.simulateMediaKey(
            action = MediaControlAction.SEEK_TO,
            source = MediaControlEventSource.SYSTEM_TRANSPORT,
            seekPositionMs = 95_000L
        )
        expect(received.size).toEqual(3)
        expect(received.last().action).toEqual(MediaControlAction.SEEK_TO)
        expect(received.last().seekPositionMs).toEqual(95_000L)
        expect(received.last().source).toEqual(MediaControlEventSource.SYSTEM_TRANSPORT)

        session.removeListener(listener)
        session.simulateMediaKey(MediaControlAction.PLAY)
        expect(received.size).toEqual(3)
        session.dispose()

    }

    it("testMediaControlsStateSupportCrossSourceDedupeAndAllPlaybackStatuses", timeoutMs = 10_000L) {
        var nowMs = 100.0
        val state = MediaControlsStateSupport(
            capabilities = MediaControlsCapabilities(
                supportedSurfaces = setOf(
                    MediaControlSurface.SYSTEM_TRANSPORT,
                    MediaControlSurface.WINDOW_PREVIEW,
                    MediaControlSurface.HARDWARE_KEYS
                )
            ),
            clockMs = { nowMs }
        )
        val events = mutableListOf<MediaControlEvent>()
        state.setListener(MediaControlListener { events.add(it) })

        // Inactive state suppresses dispatch
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(false)
        state.setActive(true)

        // Keyboard PLAY_PAUSE suppresses duplicate SYSTEM_TRANSPORT PLAY/PAUSE/PLAY_PAUSE within 150ms
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)
        nowMs += 50.0
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(false)
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(false)

        // Same source within window is NOT suppressed; after window expires, cross-source dispatches succeed
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)
        nowMs += 200.0
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(true)

        // Other actions dedupe independently and TASKBAR_THUMBNAIL_TOOLBAR bypasses keyboard/system dedupe
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.NEXT, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.NEXT, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(false)
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.NEXT, MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR)).toBe(true)
        expect(events.size).toEqual(5)

        // Playback status & disposed guards
        for (status in MediaPlaybackStatus.entries) {
            state.updatePlaybackStatus(status, positionMs = 1000L, durationMs = 5000L, playbackRate = 1.5f)
            expect(state.currentPlaybackStatus).toEqual(status)
        }
        state.markDisposed()
        state.markDisposed() // idempotent
        expect(state.isDisposed).toBe(true)
        expect(state.isActive()).toBe(false)
        expect(state.dispatchEvent(MediaControlAction.PLAY, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(false)
    }

    it("testDisposedSessionIgnoresMutationsAndAllActionEnums", timeoutMs = 10_000L) {
        val impl = TestMediaControlsNativeImpl()
        val session = MediaControlsSession(nativeImpl = impl)
        val received = mutableListOf<MediaControlEvent>()
        session.addListener { received.add(it) }
        session.activate()

        for (action in MediaControlAction.entries) {
            session.dispatchEvent(MediaControlEvent(action = action, seekPositionMs = if (action == MediaControlAction.SEEK_TO) 5000L else null))
        }
        expect(received.size).toEqual(MediaControlAction.entries.size)

        session.dispose()
        session.dispose() // idempotent
        session.activate()
        session.deactivate()
        session.updateMetadata(MediaControlMetadata(title = "Ignored"))
        session.updatePlaybackState(MediaPlaybackStatus.PLAYING, 123L)
        session.updateButtonConfig(MediaControlButtonConfig(stopEnabled = true))
        session.simulateMediaKey(MediaControlAction.STOP)
        session.dispatchEvent(MediaControlEvent(MediaControlAction.PLAY))
        expect(received.size).toEqual(MediaControlAction.entries.size)
        expect(session.isActive).toBe(false)
    }


    it("testMediaControlsRegistryFactory", timeoutMs = 10_000L) {

        val customCapabilities = MediaControlsCapabilities(
            supportedSurfaces = setOf(
                MediaControlSurface.SYSTEM_TRANSPORT,
                MediaControlSurface.WINDOW_PREVIEW,
                MediaControlSurface.HARDWARE_KEYS
            )
        )
        MediaControlsRegistry.factory = {
            TestMediaControlsNativeImpl(capabilities = customCapabilities)
        }
        val session = MediaControlsSession()
        expect(session.nativeImpl).toBeNotNull()
        expect(session.capabilities.supports(MediaControlSurface.SYSTEM_TRANSPORT)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.WINDOW_PREVIEW)).toBe(true)
        expect(session.capabilities.supports(MediaControlSurface.HARDWARE_KEYS)).toBe(true)
        session.dispose()

    }
}
