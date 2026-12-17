package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class DeepDisposable(private val onDispose: () -> Unit) : Disposable {
    override var isDisposed: Boolean = false
        private set

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        onDispose()
    }
}

private class DeepFakeCaptureProvider(
    override val isSupported: Boolean = true,
    override val supportsDisplayCapture: Boolean = true,
    var audioPermission: PermissionStatus = PermissionStatus.GRANTED,
    var videoPermission: PermissionStatus = PermissionStatus.GRANTED
) : MediaCaptureProvider {
    override val backendId: String = "deep-fake-capture"
    var disposeCount: Int = 0
    var hookDisposedCount: Int = 0
    var lastDisplayConstraints: MediaCaptureConstraints? = null
    private val listeners = ArrayList<() -> Unit>()

    override fun enumerateDevices(): List<MediaDeviceDescriptor> = listOf(
        MediaDeviceDescriptor(deviceId = "d-mic", kind = MediaDeviceKind.AUDIO_INPUT, label = "Mic"),
        MediaDeviceDescriptor(deviceId = "d-cam", kind = MediaDeviceKind.VIDEO_INPUT, label = "Cam", facingMode = "environment")
    )

    override fun checkAudioPermission(): PermissionStatus = audioPermission

    override fun checkVideoPermission(): PermissionStatus = videoPermission

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val out = ArrayList<CapturedMediaTrack>()
        if (constraints.audioEnabled) {
            out.add(
                CapturedMediaTrack(
                    id = "deep-a-1",
                    kind = CapturedTrackKind.AUDIO,
                    label = "Mic",
                    deviceId = "d-mic",
                    sampleRate = constraints.sampleRate ?: 48000,
                    channelCount = constraints.channelCount ?: 2
                )
            )
        }
        if (constraints.videoEnabled) {
            out.add(
                CapturedMediaTrack(
                    id = "deep-v-1",
                    kind = CapturedTrackKind.VIDEO,
                    label = "Cam",
                    deviceId = "d-cam",
                    width = constraints.width ?: 640,
                    height = constraints.height ?: 480,
                    facingMode = "environment"
                )
            )
        }
        return out
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        lastDisplayConstraints = constraints
        return listOf(
            CapturedMediaTrack(
                id = "deep-disp-1",
                kind = CapturedTrackKind.VIDEO,
                label = "Display",
                deviceId = "disp-0",
                width = 1280,
                height = 720,
                displaySurface = "window"
            )
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        listeners.add(listener)
        return DeepDisposable {
            hookDisposedCount++
            listeners.remove(listener)
        }
    }

    fun emitChange() {
        for (l in listeners.toList()) l()
    }

    override fun dispose() {
        disposeCount++
        listeners.clear()
    }
}

@JestSuite
val wave2MediaCaptureDeepSuite: JestSuiteNode = jestSuite("Wave2MediaCaptureDeepTest") {

    beforeEach {
        MediaCaptureExtension.resetForTesting()
    }

    afterEach {
        MediaCaptureExtension.resetForTesting()
    }

    it("covers MediaCaptureManager permission, support, override, and MediaCaptureExtension guards", timeoutMs = 15_000L) {
        val throwingMgr = MediaCaptureManager(defaultProviderFactory = {
            throw IllegalStateException("provider init failed")
        })
        expect(throwingMgr.isSupported).toBe(false)
        expect(throwingMgr.supportsDisplayCapture).toBe(false)
        throwingMgr.dispose()

        val fake = DeepFakeCaptureProvider()
        val mgr = MediaCaptureManager { fake }
        expect(mgr.isSupported).toBe(true)
        expect(mgr.supportsDisplayCapture).toBe(true)
        expect(mgr.checkAudioPermission()).toEqual(PermissionStatus.GRANTED)
        expect(mgr.checkVideoPermission()).toEqual(PermissionStatus.GRANTED)

        // Empty constraints throw NOT_FOUND_ERROR
        var emptyErr: MediaCaptureException? = null
        try {
            mgr.getUserMedia(MediaCaptureConstraints(audioEnabled = false, videoEnabled = false))
        } catch (e: MediaCaptureException) {
            emptyErr = e
        }
        expect(emptyErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

        // PERMANENTLY_DENIED audio / video permissions
        fake.audioPermission = PermissionStatus.PERMANENTLY_DENIED
        var audioPermErr: MediaCaptureException? = null
        try {
            mgr.getUserMedia(MediaCaptureConstraints(audioEnabled = true))
        } catch (e: MediaCaptureException) {
            audioPermErr = e
        }
        expect(audioPermErr?.errorName).toEqual(MediaCaptureException.NOT_ALLOWED_ERROR)

        fake.audioPermission = PermissionStatus.GRANTED
        fake.videoPermission = PermissionStatus.DENIED
        var videoPermErr: MediaCaptureException? = null
        try {
            mgr.getUserMedia(MediaCaptureConstraints(videoEnabled = true))
        } catch (e: MediaCaptureException) {
            videoPermErr = e
        }
        expect(videoPermErr?.errorName).toEqual(MediaCaptureException.NOT_ALLOWED_ERROR)
        fake.videoPermission = PermissionStatus.GRANTED

        // getDisplayMedia defaults videoEnabled=true when both flags are false
        val dispTracks = mgr.getDisplayMedia(MediaCaptureConstraints(audioEnabled = false, videoEnabled = false))
        expect(dispTracks.size).toEqual(1)
        expect(fake.lastDisplayConstraints?.videoEnabled).toBe(true)
        expect(fake.lastDisplayConstraints?.displayMedia).toBe(true)

        var changeCount = 0
        val disp = mgr.addDeviceChangeListener { changeCount++ }
        fake.emitChange()
        expect(changeCount).toEqual(1)

        // Override switching & resetProviderOverride
        val overrideProv = DeepFakeCaptureProvider(isSupported = false, supportsDisplayCapture = false)
        mgr.setProviderOverride(overrideProv)
        expect(mgr.isSupported).toBe(false)
        expect(mgr.supportsDisplayCapture).toBe(false)
        overrideProv.emitChange()
        expect(changeCount).toEqual(2)
        fake.emitChange()
        expect(changeCount).toEqual(2)

        var unsupUserErr: MediaCaptureException? = null
        try {
            mgr.getUserMedia(MediaCaptureConstraints(audioEnabled = true))
        } catch (e: MediaCaptureException) {
            unsupUserErr = e
        }
        expect(unsupUserErr?.errorName).toEqual(MediaCaptureException.NOT_SUPPORTED_ERROR)

        var unsupDispErr: MediaCaptureException? = null
        try {
            mgr.getDisplayMedia()
        } catch (e: MediaCaptureException) {
            unsupDispErr = e
        }
        expect(unsupDispErr?.errorName).toEqual(MediaCaptureException.NOT_SUPPORTED_ERROR)

        mgr.resetProviderOverride()
        expect(mgr.currentProvider()).toBe(fake)
        mgr.notifyDeviceChange()
        expect(changeCount).toEqual(3)
        disp.dispose()
        mgr.notifyDeviceChange()
        expect(changeCount).toEqual(3)

        mgr.dispose()
        expect(fake.disposeCount).toEqual(1)

        // MediaCaptureExtension convenience probes
        MediaCaptureExtension.install(DeepFakeCaptureProvider())
        expect(MediaCaptureExtension.manager()).toBe(MediaCaptureManager.shared)
        expect(MediaCaptureExtension.isSupported).toBe(true)
        expect(MediaCaptureExtension.supportsDisplayCapture).toBe(true)
        MediaCaptureExtension.install(null)
    }

    it("covers CapturedMediaTrack buffering, overflow, muting, cloning, ended listeners, and models", timeoutMs = 15_000L) {
        val sampleAudio = CapturedMediaFrame(
            trackId = "t-a",
            kind = CapturedTrackKind.AUDIO,
            timestampUs = 1000L,
            pcm16Samples = shortArrayOf(100, -200, 300),
            sampleRate = 48000,
            channelCount = 1
        )
        val sameAudio = sampleAudio.copy(pcm16Samples = shortArrayOf(100, -200, 300))
        val diffAudio = sampleAudio.copy(pcm16Samples = shortArrayOf(1, 2, 3))
        expect(sampleAudio == sameAudio).toBe(true)
        expect(sampleAudio.hashCode()).toEqual(sameAudio.hashCode())
        expect(sampleAudio == diffAudio).toBe(false)
        expect(CapturedMediaFrame("t-a", CapturedTrackKind.AUDIO, 0L).pcmLittleEndianBytes().size).toEqual(0)

        val videoFrame1 = CapturedMediaFrame(
            trackId = "t-v",
            kind = CapturedTrackKind.VIDEO,
            timestampUs = 2000L,
            width = 4,
            height = 4,
            rgbaBytes = ByteArray(64) { 0x55.toByte() }
        )
        val videoFrame2 = videoFrame1.copy(rgbaBytes = ByteArray(64) { 0x55.toByte() })
        val videoFrameDiff = videoFrame1.copy(rgbaBytes = ByteArray(64) { 0x11.toByte() })
        expect(videoFrame1 == videoFrame2).toBe(true)
        expect(videoFrame1.hashCode()).toEqual(videoFrame2.hashCode())
        expect(videoFrame1 == videoFrameDiff).toBe(false)

        val audioDesc = MediaDeviceDescriptor("a1", MediaDeviceKind.AUDIO_INPUT, "Mic")
        val videoDesc = MediaDeviceDescriptor("v1", MediaDeviceKind.VIDEO_INPUT, "Cam")
        expect(audioDesc.supportedSampleRates.isNotEmpty()).toBe(true)
        expect(videoDesc.supportedWidths.isNotEmpty()).toBe(true)
        expect(videoDesc.maxChannelCount).toEqual(0)

        var stopActionCount = 0
        var pullShouldThrow = false
        val videoTrack = CapturedMediaTrack(
            id = "v-track",
            kind = CapturedTrackKind.VIDEO,
            label = "Test Cam",
            deviceId = "cam-0",
            width = 800,
            height = 600,
            frameRate = 60.0,
            facingMode = "user",
            displaySurface = "browser",
            frameReader = {
                if (pullShouldThrow) throw IllegalStateException("camera busy")
                videoFrame1
            },
            onStopAction = {
                stopActionCount++
                throw RuntimeException("ignore cleanup error")
            }
        )

        val pushedFrames = ArrayList<CapturedMediaFrame>()
        val frameDisp = videoTrack.addFrameListener { pushedFrames.add(it) }

        // Push >64 frames to trigger queue eviction of oldest frame
        for (i in 0 until 70) {
            videoTrack.pushFrame(
                CapturedMediaFrame(
                    trackId = "v-track",
                    kind = CapturedTrackKind.VIDEO,
                    timestampUs = i.toLong(),
                    width = 2,
                    height = 2,
                    rgbaBytes = byteArrayOf(i.toByte(), 0, 0, -1)
                )
            )
        }
        expect(pushedFrames.size).toEqual(70)
        // Oldest 6 frames (0..5) were evicted, so first read is timestampUs=6
        val firstRead = videoTrack.readFrame()
        expect(firstRead?.timestampUs).toEqual(6L)

        // Muting blanks queued and pulled video frames
        videoTrack.muted = true
        val mutedQueued = videoTrack.readFrame()
        expect(mutedQueued?.rgbaBytes?.all { it.toInt() == 0 }).toBe(true)

        // Disabling returns null without draining frameReader
        videoTrack.enabled = false
        expect(videoTrack.readFrame()).toBeNull()
        videoTrack.enabled = true

        // Pulling from frameReader: muting blanks RGBA bytes, throwing returns null safely
        val pullTrack = CapturedMediaTrack(
            id = "pull-v",
            kind = CapturedTrackKind.VIDEO,
            label = "Pull Cam",
            deviceId = "cam-p",
            width = 16,
            height = 16,
            frameReader = {
                if (pullShouldThrow) throw IllegalStateException("fail")
                videoFrame1
            }
        )
        pullTrack.muted = true
        val mutedPulled = pullTrack.readFrame()
        expect(mutedPulled?.rgbaBytes?.all { it.toInt() == 0 }).toBe(true)
        pullShouldThrow = true
        expect(pullTrack.readFrame()).toBeNull()

        val vSettings = videoTrack.getSettingsMap()
        expect(vSettings["facingMode"]).toEqual("user")
        expect(vSettings["displaySurface"]).toEqual("browser")
        val vCaps = videoTrack.getCapabilitiesMap()
        expect(vCaps["facingMode"]).toEqual(listOf("user"))

        // Custom cloneFactory preserves enabled/muted & ended state
        val customBase = CapturedMediaTrack(
            id = "base-c",
            kind = CapturedTrackKind.AUDIO,
            label = "Base",
            deviceId = "d-1",
            cloneFactory = { newId ->
                CapturedMediaTrack(id = newId, kind = CapturedTrackKind.AUDIO, label = "Custom", deviceId = "d-1")
            }
        )
        customBase.muted = true
        customBase.enabled = false
        val customCloneLive = customBase.clone()
        expect(customCloneLive.muted).toBe(true)
        expect(customCloneLive.enabled).toBe(false)
        customBase.stop()
        val customCloneEnded = customBase.clone()
        expect(customCloneEnded.state).toEqual(CapturedTrackState.ENDED)

        // stop() is idempotent and addEndedListener after stop fires immediately
        frameDisp.dispose()
        videoTrack.stop()
        videoTrack.stop()
        expect(stopActionCount).toEqual(1)
        expect(videoTrack.readFrame()).toBeNull()
        videoTrack.pushFrame(videoFrame1) // ignored when ENDED

        var lateEnded = 0
        val lateDisp = videoTrack.addEndedListener { lateEnded++ }
        expect(lateEnded).toEqual(1)
        lateDisp.dispose()

        val endedClone = videoTrack.clone()
        expect(endedClone.state).toEqual(CapturedTrackState.ENDED)
        expect(endedClone.readFrame()).toBeNull()
    }

    it("covers MediaStreamRecorderEncoder MIME matrix and multi-chunk WAV MediaRecordingSession", timeoutMs = 15_000L) {
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("")).toBe(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/wave")).toBe(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/x-wav;codecs=pcm")).toBe(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/pcm")).toBe(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/l16")).toBe(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("video/webm;codecs=vp9,vorbis")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=vp8")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/wav;codecs=opus")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=aac")).toBe(false)

        expect(MediaStreamRecorderEncoder.resolveMimeType(hasAudio = true, hasVideo = false)).toEqual("audio/wav;codecs=pcm")

        var videoUnsupported = false
        try {
            MediaStreamRecorderEncoder.resolveMimeType(hasAudio = false, hasVideo = true)
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            videoUnsupported = true
        }
        expect(videoUnsupported).toBe(true)

        var badMimeErr: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException? = null
        try {
            MediaStreamRecorderEncoder.resolveMimeType(hasAudio = true, hasVideo = false, requestedMimeType = "video/mp4")
        } catch (e: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            badMimeErr = e
        }
        expect(badMimeErr).toBeNotNull()

        expect(MediaStreamRecorderEncoder.isWavMimeType("audio/l16")).toBe(true)
        expect(MediaStreamRecorderEncoder.isWavMimeType("audio/webm")).toBe(false)

        val mediumBlock = MediaStreamRecorderEncoder.WebmBlock(
            trackNumber = 1,
            relativeTimestampMs = 10,
            payload = ByteArray(16_600) { 0x2A.toByte() },
            keyframe = false
        )
        val mediumBlockCopy = mediumBlock.copy(payload = ByteArray(16_600) { 0x2A.toByte() })
        expect(mediumBlock == mediumBlockCopy).toBe(true)
        expect(mediumBlock.hashCode()).toEqual(mediumBlockCopy.hashCode())

        var encodeWebmThrew = false
        try {
            MediaStreamRecorderEncoder.encodeWebm(emptyList(), mimeType = "audio/webm")
        } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
            encodeWebmThrew = true
        }
        expect(encodeWebmThrew).toBe(true)

        // MediaRecordingSession invalid state guards
        val idleAudio = CapturedMediaTrack("rec-a", CapturedTrackKind.AUDIO, "Mic", "m0", sampleRate = 44100, channelCount = 1)
        val wavSession = MediaRecordingSession(
            tracks = listOf(idleAudio),
            options = MediaRecordingOptions(mimeType = "audio/wav", bitsPerSecond = 256_000)
        )
        expect(wavSession.audioBitsPerSecond).toEqual(256_000)
        expect(wavSession.videoBitsPerSecond).toEqual(256_000)
        expect(wavSession.stop()).toBeNull()

        for (action in listOf(
            { wavSession.pause() },
            { wavSession.resume() },
            { wavSession.requestData() }
        )) {
            var stateErr: MediaCaptureException? = null
            try {
                action()
            } catch (e: MediaCaptureException) {
                stateErr = e
            }
            expect(stateErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)
        }

        val wavChunks = ArrayList<MediaRecordingChunk>()
        wavSession.onDataAvailable = { wavChunks.add(it) }
        wavSession.start()

        var doubleStartErr: MediaCaptureException? = null
        try {
            wavSession.start()
        } catch (e: MediaCaptureException) {
            doubleStartErr = e
        }
        expect(doubleStartErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)

        // Pushing while PAUSED is ignored, while RECORDING is recorded
        idleAudio.pushFrame(
            CapturedMediaFrame("rec-a", CapturedTrackKind.AUDIO, 0L, pcm16Samples = shortArrayOf(10, 20, 30, 40), sampleRate = 44100, channelCount = 1)
        )
        val wavChunk1 = wavSession.requestData()!!
        expect(wavChunk1.data.decodeToString(0, 4)).toEqual("RIFF")
        expect(wavChunk1.sequenceIndex).toEqual(0)
        expect(wavChunk1.isFinal).toBe(false)

        var pauseCallbacks = 0
        var resumeCallbacks = 0
        wavSession.onPause = { pauseCallbacks++ }
        wavSession.onResume = { resumeCallbacks++ }
        wavSession.pause()
        wavSession.pause() // idempotent
        expect(pauseCallbacks).toEqual(1)
        idleAudio.pushFrame(
            CapturedMediaFrame("rec-a", CapturedTrackKind.AUDIO, 1000L, pcm16Samples = shortArrayOf(99, 99), sampleRate = 44100, channelCount = 1)
        )
        wavSession.resume()
        wavSession.resume() // idempotent
        expect(resumeCallbacks).toEqual(1)

        // Final WAV chunk has no duplicate RIFF header after pushing real continuation frame
        idleAudio.pushFrame(
            CapturedMediaFrame("rec-a", CapturedTrackKind.AUDIO, 2000L, pcm16Samples = shortArrayOf(50, -50), sampleRate = 44100, channelCount = 1)
        )
        val wavFinal = wavSession.stop()!!
        expect(wavFinal.isFinal).toBe(true)
        expect(wavFinal.sequenceIndex).toEqual(1)
        expect(wavFinal.data.size >= 4 && wavFinal.data.decodeToString(0, 4) != "RIFF").toBe(true)

        // Starting with ended tracks fails with INVALID_STATE_ERROR
        idleAudio.stop()
        val endedSession = MediaRecordingSession(listOf(idleAudio), MediaRecordingOptions(mimeType = "audio/wav"))
        var endedErr: MediaCaptureException? = null
        try {
            endedSession.start()
        } catch (e: MediaCaptureException) {
            endedErr = e
        }
        expect(endedErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)
    }
}
