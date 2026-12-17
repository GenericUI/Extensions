package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class DeepCaptureTestProvider(
    override val backendId: String = "deep-test-cap"
) : MediaCaptureProvider {
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = true
    var disposedCount = 0

    override fun enumerateDevices(): List<MediaDeviceDescriptor> = listOf(
        MediaDeviceDescriptor("m1", MediaDeviceKind.AUDIO_INPUT, "Mic"),
        MediaDeviceDescriptor("c1", MediaDeviceKind.VIDEO_INPUT, "Cam", facingMode = "user")
    )

    override fun checkAudioPermission(): PermissionStatus = PermissionStatus.GRANTED
    override fun checkVideoPermission(): PermissionStatus = PermissionStatus.GRANTED

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val out = ArrayList<CapturedMediaTrack>()
        if (constraints.audioEnabled) {
            out.add(CapturedMediaTrack("a-1", CapturedTrackKind.AUDIO, "Mic", "m1", sampleRate = 48000, channelCount = 2))
        }
        if (constraints.videoEnabled) {
            out.add(CapturedMediaTrack("v-1", CapturedTrackKind.VIDEO, "Cam", "c1", width = 640, height = 480, facingMode = "user"))
        }
        return out
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> =
        listOf(CapturedMediaTrack("d-1", CapturedTrackKind.VIDEO, "Disp", "disp", width = 800, height = 600))

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable = object : Disposable {
        override var isDisposed: Boolean = false
        override fun dispose() {
            isDisposed = true
        }
    }

    override fun dispose() {
        disposedCount++
    }
}

@JestSuite
val mediaCaptureDeepCoverageSuite: JestSuiteNode = jestSuite("MediaCaptureDeepCoverageTest") {

    beforeEach {
        MediaCaptureExtension.resetForTesting()
    }

    afterEach {
        MediaCaptureExtension.resetForTesting()
    }

    it("covers MediaCaptureExtension, MediaCaptureManager overrides, and track capability maps", timeoutMs = 15_000L) {
        val p1 = DeepCaptureTestProvider("p1")
        val p2 = DeepCaptureTestProvider("p2")
        val mgr = MediaCaptureManager { p1 }
        try {
            expect(mgr.currentProvider().backendId).toEqual("p1")
            mgr.setProviderOverride(p2)
            expect(mgr.currentProvider().backendId).toEqual("p2")
            mgr.setProviderOverride(p1) // disposes previous providerChangeDisposable cleanly
            expect(mgr.getSupportedConstraints().contains("sampleRate")).toBe(true)

            var notFoundErr: MediaCaptureException? = null
            try {
                mgr.getUserMedia(MediaCaptureConstraints(audioEnabled = false, videoEnabled = false))
            } catch (e: MediaCaptureException) {
                notFoundErr = e
            }
            expect(notFoundErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

            val dispTracks = mgr.getDisplayMedia(MediaCaptureConstraints(audioEnabled = false, videoEnabled = false))
            expect(dispTracks.size).toEqual(1)
            dispTracks.forEach { it.stop() }
        } finally {
            mgr.reset()
        }

        // MediaCaptureExtension entrypoints
        MediaCaptureExtension.install(p1)
        expect(MediaCaptureExtension.isSupported).toBe(true)
        expect(MediaCaptureExtension.supportsDisplayCapture).toBe(true)
        expect(MediaCaptureExtension.enumerateDevices().size).toEqual(2)
        val tracks = MediaCaptureExtension.getUserMedia(MediaCaptureConstraints(audioEnabled = true, videoEnabled = true))
        expect(tracks.size).toEqual(2)

        val audioCaps = tracks[0].getCapabilitiesMap()
        expect(audioCaps["deviceId"]).toEqual("m1")
        expect(audioCaps["sampleRate"]).toBeNotNull()
        val videoCaps = tracks[1].getCapabilitiesMap()
        expect(videoCaps["facingMode"]).toEqual(listOf("user"))

        val rec = MediaCaptureExtension.createRecorder(listOf(tracks[0]), MediaRecordingOptions(mimeType = "audio/wav"))
        expect(rec.mimeType).toEqual("audio/wav")
        var videoWavErr: UnsupportedBackendCapabilityException? = null
        try {
            MediaCaptureExtension.createRecorder(tracks, MediaRecordingOptions(mimeType = "audio/wav"))
        } catch (e: UnsupportedBackendCapabilityException) {
            videoWavErr = e
        }
        expect(videoWavErr).toBeNotNull()
        tracks.forEach { it.stop() }
    }

    it("covers MediaRecordingSession real PCM WAV multi-chunk, null when empty, MediaRecordingChunk, and unsupported codec fail-fast", timeoutMs = 15_000L) {
        val audioTrack = CapturedMediaTrack("fa-1", CapturedTrackKind.AUDIO, "Test Mic", "m1", sampleRate = 48000, channelCount = 1)
        val videoTrack = CapturedMediaTrack("fv-1", CapturedTrackKind.VIDEO, "Test Cam", "c1", width = 320, height = 240)

        var stopCallbacks = 0
        val wavSession = MediaRecordingSession(listOf(audioTrack), MediaRecordingOptions(mimeType = "audio/wav"))
        wavSession.onStop = { stopCallbacks++ }
        wavSession.start()
        // Empty track without captured frames returns null (no fabricated fallback frame)
        expect(wavSession.requestData()).toBeNull()
        // Push genuine PCM16 frames for chunk 0 (RIFF header + PCM) and chunk 1 (raw continuation PCM)
        wavSession.recordFrame(CapturedMediaFrame("fa-1", CapturedTrackKind.AUDIO, 0L, pcm16Samples = shortArrayOf(100, -100), sampleRate = 48000, channelCount = 1))
        val wavChunk1 = wavSession.requestData()
        expect(wavChunk1).toBeNotNull()
        expect(wavChunk1!!.data.size).toEqual(48)
        wavSession.recordFrame(CapturedMediaFrame("fa-1", CapturedTrackKind.AUDIO, 1000L, pcm16Samples = shortArrayOf(200, -200), sampleRate = 48000, channelCount = 1))
        val wavChunk2 = wavSession.stop()
        expect(wavChunk2).toBeNotNull()
        expect(wavChunk2!!.data.size).toEqual(4)
        expect(stopCallbacks).toEqual(1)

        var webmUnsupported = false
        try {
            MediaRecordingSession(listOf(audioTrack, videoTrack), MediaRecordingOptions(mimeType = "video/webm;codecs=vp9,vorbis"))
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            webmUnsupported = true
        }
        expect(webmUnsupported).toBe(true)

        // MediaRecordingChunk equals/hashCode branches
        val baseChunk = MediaRecordingChunk(byteArrayOf(1, 2), "audio/wav", 100L, 0, isFinal = false)
        expect(baseChunk == baseChunk).toBe(true)
        expect(baseChunk.equals("other")).toBe(false)
        expect(baseChunk == baseChunk.copy(data = byteArrayOf(1, 3))).toBe(false)
        expect(baseChunk == baseChunk.copy(mimeType = "audio/pcm")).toBe(false)
        expect(baseChunk == baseChunk.copy(timestampMs = 200L)).toBe(false)
        expect(baseChunk == baseChunk.copy(sequenceIndex = 1)).toBe(false)
        expect(baseChunk == baseChunk.copy(isFinal = true)).toBe(false)
        expect(baseChunk == MediaRecordingChunk(byteArrayOf(1, 2), "audio/wav", 100L, 0, isFinal = false)).toBe(true)
        expect(baseChunk.hashCode() != 0).toBe(true)

        // CapturedMediaFrame equals branches
        val f1 = CapturedMediaFrame("t", CapturedTrackKind.AUDIO, 1L, pcm16Samples = null, rgbaBytes = null)
        val f2 = CapturedMediaFrame("t", CapturedTrackKind.AUDIO, 1L, pcm16Samples = shortArrayOf(1), rgbaBytes = byteArrayOf(2))
        expect(f1 == f2).toBe(false)
        expect(f1.copy(pcm16Samples = shortArrayOf(1)) == f2).toBe(false)

        // MediaStreamRecorderEncoder genuine WAV encoding & fail-fast WebM rejection
        expect(MediaStreamRecorderEncoder.encodeWav(shortArrayOf(10, -10)).size).toEqual(48)
        expect(MediaStreamRecorderEncoder.encodeWavFromPcmBytes(byteArrayOf(1, 2, 3, 4)).size).toEqual(48)
        expect(MediaStreamRecorderEncoder.encodeWavHeader(4).size).toEqual(44)

        var encWebmThrew = false
        try {
            MediaStreamRecorderEncoder.encodeWebm(
                frames = listOf(CapturedMediaFrame("v", CapturedTrackKind.VIDEO, 1_000_000L, width = 64, height = 64, rgbaBytes = ByteArray(16))),
                mimeType = "video/webm;codecs=vp8",
                hasAudioTrack = false,
                hasVideoTrack = true
            )
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            encWebmThrew = true
        }
        expect(encWebmThrew).toBe(true)

        var encDocThrew = false
        try {
            MediaStreamRecorderEncoder.encodeWebmDocument(hasVideo = true, hasAudio = true)
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            encDocThrew = true
        }
        expect(encDocThrew).toBe(true)

        audioTrack.stop()
        videoTrack.stop()
    }
}
