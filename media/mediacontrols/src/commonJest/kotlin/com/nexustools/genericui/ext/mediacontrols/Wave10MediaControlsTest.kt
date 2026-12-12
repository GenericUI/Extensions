package com.nexustools.genericui.ext.mediacontrols

import com.nexustools.genericui.ext.mediacontrols.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.mediacontrols.res.R
import com.nexustools.genericui.ext.mediacontrols.res.RC
import com.nexustools.genericui.ext.mediacontrols.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.window.IWindow
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave10FakeNativeImpl : MediaControlsNativeImpl {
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
val wave10MediaControlsSuite: JestSuiteNode = jestSuite("Wave10MediaControlsTest") {

    it("covers MediaControlsStateSupport properties, MediaControlsSession default args, NativeImpl defaults, and generated resources", timeoutMs = 10_000L) {
        var nowMs = 100.0
        val support = MediaControlsStateSupport(
            capabilities = MediaControlsCapabilities(supportedSurfaces = MediaControlSurface.entries.toSet()),
            clockMs = { nowMs }
        )
        expect(support.active).toBe(false)
        expect(support.listener).toBeNull()

        // Dedupe & dispatch when inactive / disabled surface / null listener
        expect(support.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(false)
        support.setActive(true)
        expect(support.active).toBe(true)
        expect(support.dispatchEvent(MediaControlAction.PLAY, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)

        support.setEnabledSurfaces(setOf(MediaControlSurface.SYSTEM_TRANSPORT))
        expect(support.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(false)
        support.setEnabledSurfaces(MediaControlSurface.entries.toSet())

        val captured = ArrayList<MediaControlEvent>()
        val listener = MediaControlListener { captured.add(it) }
        support.setListener(listener)
        expect(support.listener).toBe(listener)
        expect(support.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY, MediaControlEventSource.KEYBOARD_MEDIA_KEY)).toBe(true)
        nowMs += 50.0
        expect(support.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(false)
        nowMs += 500.0
        expect(support.dispatchWithCrossSourceDedupe(MediaControlAction.PLAY_PAUSE, MediaControlEventSource.SYSTEM_TRANSPORT)).toBe(true)
        expect(captured.size).toEqual(2)

        // MediaControlsNativeImpl default args & MediaControlsSession default args/guards
        val impl: MediaControlsNativeImpl = Wave10FakeNativeImpl()
        val session = MediaControlsSession(nativeImpl = impl)
        val sessionEvents = ArrayList<MediaControlEvent>()
        session.addListener(MediaControlListener { sessionEvents.add(it) })
        // Dispatch while inactive
        session.dispatchEvent(MediaControlEvent(MediaControlAction.PLAY))
        expect(sessionEvents.size).toEqual(0)

        session.activate()
        session.updatePlaybackState(MediaPlaybackStatus.PLAYING)
        expect(session.playbackStatus).toEqual(MediaPlaybackStatus.PLAYING)
        impl.simulateMediaKeyEvent(MediaControlAction.PAUSE)
        expect(sessionEvents.size).toEqual(1)

        // Disabled surface gate on session.dispatchEvent
        session.enabledSurfaces = setOf(MediaControlSurface.SYSTEM_TRANSPORT)
        session.dispatchEvent(MediaControlEvent(MediaControlAction.NEXT, source = MediaControlEventSource.KEYBOARD_MEDIA_KEY))
        expect(sessionEvents.size).toEqual(1)

        session.dispose()
        session.dispatchEvent(MediaControlEvent(MediaControlAction.PLAY, source = MediaControlEventSource.SYSTEM_TRANSPORT))
        expect(sessionEvents.size).toEqual(1)

        // Generated R / RC / Resource / GeneratedResourceRegistry
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0401, ResourceType.STRING, "w10_mc_str")
        val rawId = ResourceID(0x709F0402, ResourceType.RAW, "w10_mc_raw")
        expect(Resource.getString(strId)).toEqual("w10_mc_str")
        expect(RC.getString(strId)).toEqual("w10_mc_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_mc_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
