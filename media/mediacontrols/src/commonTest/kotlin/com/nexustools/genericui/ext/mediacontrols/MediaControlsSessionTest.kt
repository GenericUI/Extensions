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
    override fun setKeyboardMediaKeysEnabled(enabled: Boolean) = state.setKeyboardMediaKeysEnabled(enabled)
    override fun setTaskbarPreviewControlsEnabled(enabled: Boolean) = state.setTaskbarPreviewControlsEnabled(enabled)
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


    it("testRegistryDefaultsToPlatformFactoryAndFailsFastWhenUninstalled") {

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


    it("testSessionLifecycleAndWindowBinding") {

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


    it("testMetadataPlaybackStateAndButtonConfigUpdates") {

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


    it("testEventDispatchAcrossAllSourcesAndToggleFlags") {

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

        session.keyboardMediaKeysEnabled = false
        session.simulateMediaKey(MediaControlAction.NEXT, MediaControlEventSource.KEYBOARD_MEDIA_KEY)
        expect(received.size).toEqual(1)
        session.keyboardMediaKeysEnabled = true

        session.simulateMediaKey(
            action = MediaControlAction.PREVIOUS,
            source = MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR
        )
        expect(received.size).toEqual(2)
        expect(received.last().action).toEqual(MediaControlAction.PREVIOUS)
        expect(received.last().source).toEqual(MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR)

        session.taskbarPreviewControlsEnabled = false
        session.simulateMediaKey(
            action = MediaControlAction.STOP,
            source = MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR
        )
        expect(received.size).toEqual(2)
        session.taskbarPreviewControlsEnabled = true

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


    it("testMediaControlsRegistryFactory") {

        val customCapabilities = MediaControlsCapabilities(
            supportsSystemTransportControls = true,
            supportsTaskbarThumbnailButtons = true,
            supportsKeyboardMediaKeyHook = true
        )
        MediaControlsRegistry.factory = {
            TestMediaControlsNativeImpl(capabilities = customCapabilities)
        }
        val session = MediaControlsSession()
        expect(session.nativeImpl).toBeNotNull()
        expect(session.capabilities.supportsSystemTransportControls).toBe(true)
        expect(session.capabilities.supportsTaskbarThumbnailButtons).toBe(true)
        expect(session.capabilities.supportsKeyboardMediaKeyHook).toBe(true)
        session.dispose()

    }
}
