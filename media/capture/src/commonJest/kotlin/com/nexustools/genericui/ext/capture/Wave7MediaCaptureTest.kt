package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite

private class ThrowingHookProvider : MediaCaptureProvider {
    override val backendId: String = "throwing-hook"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = false
    override fun enumerateDevices(): List<MediaDeviceDescriptor> = emptyList()
    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> = emptyList()
    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> = emptyList()
    override fun addDeviceChangeListener(listener: () -> Unit): Disposable = object : Disposable {
        override val isDisposed: Boolean = false
        override fun dispose() {
            throw IllegalStateException("hook dispose boom")
        }
    }
    override fun dispose() {
        throw IllegalStateException("provider dispose boom")
    }
}

@JestSuite
val wave7MediaCaptureSuite: JestSuiteNode = jestSuite("Wave7MediaCaptureTest") {
    afterEach {
        MediaCaptureExtension.resetForTesting()
    }

    it("testMediaCaptureExtensionAndManagerDefaultPathsAndDisposeSafety", timeoutMs = 10_000L) {
        // MediaCaptureProvider default checkAudioPermission/checkVideoPermission
        val p = ThrowingHookProvider()
        expect(p.checkAudioPermission()).toEqual(PermissionStatus.PROMPT_REQUIRED)
        expect(p.checkVideoPermission()).toEqual(PermissionStatus.PROMPT_REQUIRED)

        // MediaCaptureManager default ctor and throwing dispose guards
        val mgr = MediaCaptureManager(defaultProviderFactory = { ThrowingHookProvider() })
        expect(mgr.isSupported).toBe(true)
        mgr.setProviderOverride(ThrowingHookProvider())
        mgr.reset()

        // MediaCaptureExtension convenience defaults
        MediaCaptureExtension.install()
        MediaCaptureExtension.install(ThrowingHookProvider())
        val dummyTrack = CapturedMediaTrack(id = "t1", kind = CapturedTrackKind.AUDIO, label = "A", deviceId = "d-a")
        val rec = MediaCaptureExtension.createRecorder(listOf(dummyTrack))
        expect(rec.tracks.size).toEqual(1)
        dummyTrack.stop()

        // MediaCaptureException.notReadable
        val ex = MediaCaptureException.notReadable("line busy")
        expect(ex.errorName).toEqual(MediaCaptureException.NOT_READABLE_ERROR)
    }

    it("testMediaRecordingSessionVideoFallbackEmptyClusterAndWavFallback", timeoutMs = 10_000L) {
        // Video-only track with no pushed frames uses createFallbackFrameForTrack(VIDEO)
        val videoTrack = CapturedMediaTrack(
            id = "v-fallback",
            kind = CapturedTrackKind.VIDEO,
            label = "Virtual Cam",
            deviceId = "d-v",
            width = 32,
            height = 24
        )
        val videoSession = MediaRecordingSession(
            tracks = listOf(videoTrack),
            options = MediaRecordingOptions(mimeType = "video/webm;codecs=vp8")
        )
        var capturedErr: MediaCaptureException? = null
        videoSession.onError = { capturedErr = it }
        expect(videoSession.onError).toBeNotNull()
        capturedErr?.let {}

        videoSession.start()
        // First requestData emits EBML header + fallback video frame
        val firstChunk = videoSession.requestData()
        expect(firstChunk).toBeNotNull()
        expect(firstChunk!!.sequenceIndex).toEqual(0)

        // Second requestData with a video frame whose rgbaBytes is null hits cluster fallback ByteArray(4)
        videoSession.recordFrame(
            CapturedMediaFrame(
                trackId = videoTrack.id,
                kind = CapturedTrackKind.VIDEO,
                timestampUs = 50_000L,
                width = 32,
                height = 24,
                rgbaBytes = null
            )
        )
        val clusterChunk = videoSession.requestData()
        expect(clusterChunk).toBeNotNull()
        expect(clusterChunk!!.sequenceIndex).toEqual(1)

        val finalChunk = videoSession.stop()
        expect(finalChunk).toBeNotNull()
        expect(finalChunk!!.isFinal).toBe(true)
        videoTrack.stop()

        // WAV recording session with only a video frame pushed -> hits audioTrack?.sampleRate ?: 44100 fallback
        val wavTrack = CapturedMediaTrack(
            id = "a-wav-fallback",
            kind = CapturedTrackKind.AUDIO,
            label = "Mic",
            deviceId = "d-mic",
            sampleRate = 22050,
            channelCount = 2
        )
        val wavSession = MediaRecordingSession(
            tracks = listOf(wavTrack),
            options = MediaRecordingOptions(mimeType = "audio/wav")
        )
        wavSession.start()
        wavSession.recordFrame(
            CapturedMediaFrame(
                trackId = "v-ignore",
                kind = CapturedTrackKind.VIDEO,
                timestampUs = 1_000L,
                width = 4,
                height = 4,
                rgbaBytes = ByteArray(64)
            )
        )
        val wavChunk = wavSession.stop()
        expect(wavChunk).toBeNotNull()
        expect(wavChunk!!.data.size >= 44).toBe(true)
        wavTrack.stop()
    }

    it("testMediaStreamRecorderEncoderLargeTimestampsAndDefaults", timeoutMs = 10_000L) {
        // Large timestamp spans > 0xFFFFFFFFL ms to exercise 4-byte & 8-byte ebmlUIntElement branches
        val frames = listOf(
            CapturedMediaFrame(
                trackId = "v1",
                kind = CapturedTrackKind.VIDEO,
                timestampUs = 1_000_000L,
                width = 16,
                height = 16,
                rgbaBytes = ByteArray(16)
            ),
            CapturedMediaFrame(
                trackId = "v1",
                kind = CapturedTrackKind.VIDEO,
                timestampUs = 5_000_000_000_000L,
                width = 16,
                height = 16,
                rgbaBytes = ByteArray(16)
            )
        )
        val webmDefault = MediaStreamRecorderEncoder.encodeWebm(frames)
        expect(webmDefault.size > 40).toBe(true)

        val docDefault = MediaStreamRecorderEncoder.encodeWebmDocument(hasVideo = true, hasAudio = true)
        expect(docDefault.size > 20).toBe(true)
    }
}
