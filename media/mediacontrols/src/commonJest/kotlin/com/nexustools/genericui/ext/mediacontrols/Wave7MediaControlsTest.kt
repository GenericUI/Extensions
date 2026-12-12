package com.nexustools.genericui.ext.mediacontrols

import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.window.IWindow
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave7NativeImpl : MediaControlsNativeImpl {
    val state = MediaControlsStateSupport(
        capabilities = MediaControlsCapabilities(
            supportedSurfaces = MediaControlSurface.entries.toSet()
        )
    )
    override val capabilities: MediaControlsCapabilities get() = state.capabilities
    override val isDisposed: Boolean get() = state.isDisposed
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
val wave7MediaControlsSuite: JestSuiteNode = jestSuite("Wave7MediaControlsTest") {

    it("testDisposedStateGuardsAndNativeDefaults", timeoutMs = 10_000L) {
        val impl = Wave7NativeImpl()
        val session = MediaControlsSession(nativeImpl = impl)
        val events = mutableListOf<MediaControlEvent>()
        val listener = MediaControlListener { events.add(it) }
        try {
            session.addListener(listener)
            session.addListener(listener) // duplicate add no-op
            session.activate()

            // Exercise MediaControlsNativeImpl default parameters on simulateMediaKeyEvent
            val nativeRef: MediaControlsNativeImpl = impl
            nativeRef.simulateMediaKeyEvent(MediaControlAction.PLAY)
            expect(events.size).toEqual(1)
            expect(events[0].source).toEqual(MediaControlEventSource.KEYBOARD_MEDIA_KEY)
            expect(events[0].seekPositionMs).toBeNull()

            // Direct dispatchEvent when surface disabled vs active
            session.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT)
            session.dispatchEvent(
                MediaControlEvent(
                    action = MediaControlAction.PAUSE,
                    source = MediaControlEventSource.KEYBOARD_MEDIA_KEY
                )
            )
            expect(events.size).toEqual(1)
            session.dispatchEvent(
                MediaControlEvent(
                    action = MediaControlAction.PAUSE,
                    source = MediaControlEventSource.SYSTEM_TRANSPORT
                )
            )
            expect(events.size).toEqual(2)

            // Dispose and verify all post-dispose no-op guards
            session.dispose()
            session.dispose() // idempotent

            val w = Window("AfterDispose")
            session.bindWindow(w)
            session.activate()
            session.deactivate()
            session.metadata = MediaControlMetadata(title = "Ignored")
            session.playbackStatus = MediaPlaybackStatus.PLAYING
            session.updatePlaybackState(MediaPlaybackStatus.PAUSED, 100L, 200L, 2.0f)
            session.buttonConfig = MediaControlButtonConfig(stopEnabled = false)
            session.enabledSurfaces = emptySet()
            session.addListener(listener)
            session.dispatchEvent(MediaControlEvent(action = MediaControlAction.STOP))
            session.simulateMediaKey(MediaControlAction.STOP)

            // Direct MediaControlsStateSupport post-dispose guards
            impl.state.bindWindow(w)
            expect(impl.state.setActive(true)).toBe(false)
            impl.state.setEnabledSurfaces(emptySet())
            impl.state.updateMetadata(MediaControlMetadata(title = "Nope"))
            impl.state.updatePlaybackStatus(MediaPlaybackStatus.PLAYING, 1L, 2L, 1.5f)
            impl.state.updateButtonConfig(MediaControlButtonConfig(seekEnabled = false))
            impl.state.markDisposed() // idempotent

            expect(impl.state.boundWindow).toBeNull()
            expect(impl.state.isDisposed).toBe(true)
            expect(events.size).toEqual(2)
        } finally {
            session.dispose()
        }
    }

    it("testStateSupportClockNegativeDeltaAndCrossSourceWindow", timeoutMs = 10_000L) {
        var nowMs = 500.0
        val state = MediaControlsStateSupport(
            capabilities = MediaControlsCapabilities(
                supportedSurfaces = MediaControlSurface.entries.toSet()
            ),
            clockMs = { nowMs }
        )
        val events = mutableListOf<MediaControlEvent>()
        state.setListener(MediaControlListener { events.add(it) })
        state.setActive(true)

        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)
        // Same source within window is NOT deduped
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)
        // Different source with negative clock delta (now < previous) is NOT suppressed
        nowMs = 400.0
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(true)
        // Non-keyboard/non-transport source bypasses dedupe map
        expect(state.dispatchWithCrossSourceDedupe(MediaControlAction.NEXT, MediaControlEventSource.TASKBAR_THUMBNAIL_TOOLBAR)).toBe(true)
        expect(events.size).toEqual(4)
    }
}
