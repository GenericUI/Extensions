package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W9FakeCaptureProvider(
    override val backendId: String = "w9-fake",
    override val isSupported: Boolean = true,
    override val supportsDisplayCapture: Boolean = true,
    private val audioPerm: PermissionStatus = PermissionStatus.GRANTED,
    private val videoPerm: PermissionStatus = PermissionStatus.GRANTED
) : MediaCaptureProvider {
    var listenerRef: (() -> Unit)? = null
    var lastDisplayConstraints: MediaCaptureConstraints? = null
    override fun enumerateDevices(): List<MediaDeviceDescriptor> = listOf(
        MediaDeviceDescriptor("d1", MediaDeviceKind.AUDIO_INPUT, "Mic 1", isDefault = true)
    )
    override fun checkAudioPermission(): PermissionStatus = audioPerm
    override fun checkVideoPermission(): PermissionStatus = videoPerm
    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> = listOf(
        CapturedMediaTrack(id = "a1", kind = CapturedTrackKind.AUDIO, label = "Mic 1", deviceId = "d1")
    )
    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        lastDisplayConstraints = constraints
        return listOf(
            CapturedMediaTrack(id = "v1", kind = CapturedTrackKind.VIDEO, label = "Screen", deviceId = "s1", width = 16, height = 16)
        )
    }
    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        listenerRef = listener
        return object : Disposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
                listenerRef = null
            }
        }
    }
    override fun dispose() {}
}

@JestSuite
val wave9MediaCaptureCommonSuite: JestSuiteNode = jestSuite("Wave9MediaCaptureCommonTest") {

    afterEach {
        MediaCaptureExtension.resetForTesting()
    }

    it("covers MediaCaptureManager error catching, provider reset, display constraints normalization, and MediaCaptureExtension delegates", timeoutMs = 10_000L) {
        val throwingFactoryMgr = MediaCaptureManager(defaultProviderFactory = { throw IllegalStateException("no provider") })
        expect(throwingFactoryMgr.isSupported).toBe(false)
        expect(throwingFactoryMgr.supportsDisplayCapture).toBe(false)
        throwingFactoryMgr.dispose()

        val fakeProvider = W9FakeCaptureProvider()
        MediaCaptureExtension.install(fakeProvider)
        expect(MediaCaptureExtension.isSupported).toBe(true)
        expect(MediaCaptureExtension.supportsDisplayCapture).toBe(true)
        expect(MediaCaptureExtension.enumerateDevices().size).toEqual(1)

        var changeCalls = 0
        val disp = MediaCaptureExtension.addDeviceChangeListener { changeCalls++ }
        fakeProvider.listenerRef?.invoke()
        expect(changeCalls).toEqual(1)
        disp.dispose()
        disp.dispose()
        expect(disp.isDisposed).toBe(true)

        val userTracks = MediaCaptureExtension.getUserMedia()
        expect(userTracks.size).toEqual(1)
        userTracks.forEach { it.stop() }

        // getDisplayMedia with both videoEnabled=false & audioEnabled=false defaults videoEnabled=true
        val dispTracks = MediaCaptureExtension.getDisplayMedia(MediaCaptureConstraints(videoEnabled = false, audioEnabled = false))
        expect(dispTracks.size).toEqual(1)
        expect(fakeProvider.lastDisplayConstraints?.videoEnabled).toBe(true)
        expect(fakeProvider.lastDisplayConstraints?.displayMedia).toBe(true)
        dispTracks.forEach { it.stop() }

        MediaCaptureExtension.manager().resetProviderOverride()

        // Denied video permission throws notAllowed
        val deniedVideoMgr = MediaCaptureManager(defaultProviderFactory = {
            W9FakeCaptureProvider(videoPerm = PermissionStatus.PERMANENTLY_DENIED)
        })
        var deniedErr: MediaCaptureException? = null
        try {
            deniedVideoMgr.getUserMedia(MediaCaptureConstraints(audioEnabled = false, videoEnabled = true))
        } catch (e: MediaCaptureException) {
            deniedErr = e
        }
        expect(deniedErr?.errorName).toEqual(MediaCaptureException.NOT_ALLOWED_ERROR)
        deniedVideoMgr.dispose()
    }

    it("covers MediaRecordingChunk toString/data properties and MediaRecordingSession error/pause/resume edge branches", timeoutMs = 10_000L) {
        val audioTrack = CapturedMediaTrack(
            id = "a-w9",
            kind = CapturedTrackKind.AUDIO,
            label = "Mic",
            deviceId = "d-a",
            sampleRate = 16000,
            channelCount = 1
        )
        val session = MediaRecordingSession(
            tracks = listOf(audioTrack),
            options = MediaRecordingOptions(mimeType = "audio/wav")
        )
        // Before start: requestData/pause/resume throw InvalidStateError; stop returns null
        var reqErr: MediaCaptureException? = null
        try {
            session.requestData()
        } catch (e: MediaCaptureException) {
            reqErr = e
        }
        expect(reqErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)

        var pauseErr: MediaCaptureException? = null
        try {
            session.pause()
        } catch (e: MediaCaptureException) {
            pauseErr = e
        }
        expect(pauseErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)

        var resumeErr: MediaCaptureException? = null
        try {
            session.resume()
        } catch (e: MediaCaptureException) {
            resumeErr = e
        }
        expect(resumeErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)
        expect(session.stop()).toBeNull()

        session.start()
        session.pause()
        expect(session.state).toEqual(MediaRecordingSession.State.PAUSED)
        session.resume()
        expect(session.state).toEqual(MediaRecordingSession.State.RECORDING)

        session.recordFrame(
            CapturedMediaFrame(
                trackId = audioTrack.id,
                kind = CapturedTrackKind.AUDIO,
                timestampUs = 0L,
                pcm16Samples = shortArrayOf(100, -100, 200, -200),
                sampleRate = 16000,
                channelCount = 1
            )
        )
        val liveChunk = session.requestData()!!
        expect(liveChunk.isFinal).toBe(false)
        expect(liveChunk.mimeType).toEqual("audio/wav")
        expect(liveChunk.data.size > 44).toBe(true)

        session.recordFrame(
            CapturedMediaFrame(
                trackId = audioTrack.id,
                kind = CapturedTrackKind.AUDIO,
                timestampUs = 250L,
                pcm16Samples = shortArrayOf(300, -300, 400, -400),
                sampleRate = 16000,
                channelCount = 1
            )
        )
        val chunk = session.stop()!!
        expect(chunk.isFinal).toBe(true)
        expect(chunk.mimeType).toEqual("audio/wav")
        expect(chunk.data.size).toEqual(8)
        audioTrack.stop()
    }
}
