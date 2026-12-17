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

    it("testMediaRecordingSessionEmptyReturnsNullAndUnsupportedWebm", timeoutMs = 10_000L) {
        val wavTrack = CapturedMediaTrack(
            id = "a-wav",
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
        var capturedErr: MediaCaptureException? = null
        wavSession.onError = { capturedErr = it }
        expect(wavSession.onError).toBeNotNull()
        capturedErr?.let {}

        wavSession.start()
        // Empty track with no real frames returns null rather than synthesizing silence
        expect(wavSession.requestData()).toBeNull()
        // Real pushed PCM16 frame produces valid WAV chunk
        wavSession.recordFrame(
            CapturedMediaFrame(
                trackId = wavTrack.id,
                kind = CapturedTrackKind.AUDIO,
                timestampUs = 1_000L,
                pcm16Samples = shortArrayOf(120, -120),
                sampleRate = 22050,
                channelCount = 2
            )
        )
        val wavChunk = wavSession.stop()
        expect(wavChunk).toBeNotNull()
        expect(wavChunk!!.isFinal).toBe(true)
        expect(wavChunk.data.size).toEqual(48)
        wavTrack.stop()

        val videoTrack = CapturedMediaTrack(
            id = "v-unsupported",
            kind = CapturedTrackKind.VIDEO,
            label = "Cam",
            deviceId = "d-v",
            width = 32,
            height = 24
        )
        var threwUnsupported = false
        try {
            MediaRecordingSession(
                tracks = listOf(videoTrack),
                options = MediaRecordingOptions(mimeType = "video/webm;codecs=vp8")
            )
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            threwUnsupported = true
        }
        expect(threwUnsupported).toBe(true)
        videoTrack.stop()
    }

    it("testMediaStreamRecorderEncoderRejectsWebmWithoutCodec", timeoutMs = 10_000L) {
        val frames = listOf(
            CapturedMediaFrame(
                trackId = "v1",
                kind = CapturedTrackKind.VIDEO,
                timestampUs = 1_000_000L,
                width = 16,
                height = 16,
                rgbaBytes = ByteArray(16)
            )
        )
        var webmThrew = false
        try {
            MediaStreamRecorderEncoder.encodeWebm(frames)
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            webmThrew = true
        }
        expect(webmThrew).toBe(true)

        var docThrew = false
        try {
            MediaStreamRecorderEncoder.encodeWebmDocument(hasVideo = true, hasAudio = true)
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            docThrew = true
        }
        expect(docThrew).toBe(true)
    }
}
