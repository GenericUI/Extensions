package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.capture.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.capture.res.R
import com.nexustools.genericui.ext.capture.res.RC
import com.nexustools.genericui.ext.capture.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Rectangle
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.Control
import javax.sound.sampled.DataLine
import javax.sound.sampled.Line
import javax.sound.sampled.LineListener
import javax.sound.sampled.Mixer
import javax.sound.sampled.Port
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

private class W11MixerInfo(
    name: String,
    vendor: String
) : Mixer.Info(name, vendor, "W11 Mixer", "1.0")

private class W11FakeTargetDataLine(
    private val throwOnOpen: Boolean = false,
    private val throwOnStop: Boolean = false,
    private val throwOnClose: Boolean = false,
    private val payload: ByteArray = byteArrayOf(0x10, 0x00, 0x20, 0x00)
) : TargetDataLine {
    private var openFlag = false
    private var runningFlag = false
    private var fmt = AudioFormat(44100f, 16, 1, true, false)

    override fun open(format: AudioFormat, bufferSize: Int) {
        if (throwOnOpen) throw IllegalStateException("open boom")
        fmt = format
        openFlag = true
    }

    override fun open(format: AudioFormat) = open(format, 4096)
    override fun open() { openFlag = true }
    override fun close() {
        openFlag = false
        if (throwOnClose) throw IllegalStateException("close boom")
    }
    override fun isOpen(): Boolean = openFlag
    override fun start() { runningFlag = true }
    override fun stop() {
        runningFlag = false
        if (throwOnStop) throw IllegalStateException("stop boom")
    }
    override fun drain() {}
    override fun flush() {}
    override fun isRunning(): Boolean = runningFlag
    override fun isActive(): Boolean = runningFlag
    override fun getFormat(): AudioFormat = fmt
    override fun getBufferSize(): Int = 4096
    override fun available(): Int = payload.size
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = minOf(len, payload.size)
        payload.copyInto(b, off, 0, count)
        return count
    }
    override fun getFramePosition(): Int = 0
    override fun getLongFramePosition(): Long = 0L
    override fun getMicrosecondPosition(): Long = 0L
    override fun getLevel(): Float = 0.0f
    override fun getLineInfo(): Line.Info = DataLine.Info(TargetDataLine::class.java, fmt)
    override fun getControls(): Array<Control> = emptyArray()
    override fun isControlSupported(control: Control.Type): Boolean = false
    override fun getControl(control: Control.Type): Control = throw IllegalArgumentException()
    override fun addLineListener(listener: LineListener) {}
    override fun removeLineListener(listener: LineListener) {}
}

private class W11FakePortLine : Port {
    override fun getLineInfo(): Line.Info = Port.Info.MICROPHONE
    override fun open() {}
    override fun close() {}
    override fun isOpen(): Boolean = false
    override fun getControls(): Array<Control> = emptyArray()
    override fun isControlSupported(control: Control.Type): Boolean = false
    override fun getControl(control: Control.Type): Control = throw IllegalArgumentException()
    override fun addLineListener(listener: LineListener) {}
    override fun removeLineListener(listener: LineListener) {}
}

private class W11FakeMixer(
    private val info: Mixer.Info,
    private val targetProvider: () -> Array<Line.Info>,
    private val sourceProvider: () -> Array<Line.Info>,
    private val lineSupported: Boolean = false,
    private val lineFactory: ((Line.Info) -> Line)? = null
) : Mixer {
    override fun getMixerInfo(): Mixer.Info = info
    override fun getSourceLineInfo(): Array<Line.Info> = sourceProvider()
    override fun getSourceLineInfo(info: Line.Info): Array<Line.Info> = sourceProvider()
    override fun getTargetLineInfo(): Array<Line.Info> = targetProvider()
    override fun getTargetLineInfo(info: Line.Info): Array<Line.Info> = targetProvider()
    override fun isLineSupported(info: Line.Info): Boolean = lineSupported
    override fun getLine(info: Line.Info): Line = lineFactory?.invoke(info) ?: throw IllegalStateException("line fail")
    override fun getMaxLines(info: Line.Info): Int = 1
    override fun getSourceLines(): Array<Line> = emptyArray()
    override fun getTargetLines(): Array<Line> = emptyArray()
    override fun synchronize(lines: Array<out Line>, maintainSync: Boolean) {}
    override fun unsynchronize(lines: Array<out Line>) {}
    override fun isSynchronizationSupported(lines: Array<out Line>, maintainSync: Boolean): Boolean = false
    override fun getLineInfo(): Line.Info = Line.Info(Mixer::class.java)
    override fun open() {}
    override fun close() {}
    override fun isOpen(): Boolean = false
    override fun getControls(): Array<Control> = emptyArray()
    override fun isControlSupported(control: Control.Type): Boolean = false
    override fun getControl(control: Control.Type): Control = throw IllegalArgumentException()
    override fun addLineListener(listener: LineListener) {}
    override fun removeLineListener(listener: LineListener) {}
}

private class W11DefaultCaptureProvider(
    private val onAddHook: ((MediaCaptureProvider) -> Disposable)? = null
) : MediaCaptureProvider {
    override val backendId: String = "w11-default-cap"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = true
    var lastDisplayConstraints: MediaCaptureConstraints? = null

    override fun enumerateDevices(): List<MediaDeviceDescriptor> = listOf(
        MediaDeviceDescriptor("w11-mic", MediaDeviceKind.AUDIO_INPUT, "W11 Mic")
    )

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> = listOf(
        CapturedMediaTrack("w11-a1", CapturedTrackKind.AUDIO, "W11 Mic", "w11-mic")
    )

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        lastDisplayConstraints = constraints
        return listOf(
            CapturedMediaTrack("w11-v1", CapturedTrackKind.VIDEO, "W11 Screen", "w11-scr", width = 16, height = 16)
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable =
        onAddHook?.invoke(this) ?: object : Disposable {
            override val isDisposed: Boolean = false
            override fun dispose() {}
        }

    override fun dispose() {}
}

@JestSuite
val wave11JvmMediaCaptureSuite: JestSuiteNode = jestSuite("Wave11JvmMediaCaptureTest") {

    afterEach {
        MediaCaptureExtension.resetForTesting()
    }

    it("covers model properties, enums, exceptions, and frame equality branches", timeoutMs = 10_000L) {
        // MediaCaptureProvider default methods
        val defaultProv = W11DefaultCaptureProvider()
        expect(defaultProv.checkAudioPermission()).toBe(PermissionStatus.PROMPT_REQUIRED)
        expect(defaultProv.checkVideoPermission()).toBe(PermissionStatus.PROMPT_REQUIRED)

        // CapturedTrackKind, MediaDeviceKind, CapturedTrackState
        expect(CapturedTrackKind.AUDIO.w3cName).toEqual("audio")
        expect(CapturedTrackKind.VIDEO.w3cName).toEqual("video")
        expect(CapturedTrackKind.fromW3cName("AUDIO")).toBe(CapturedTrackKind.AUDIO)
        expect(CapturedTrackKind.fromW3cName("video")).toBe(CapturedTrackKind.VIDEO)
        expect(CapturedTrackKind.fromW3cName("other")).toBeNull()

        expect(MediaDeviceKind.AUDIO_INPUT.w3cName).toEqual("audioinput")
        expect(MediaDeviceKind.VIDEO_INPUT.w3cName).toEqual("videoinput")
        expect(MediaDeviceKind.AUDIO_OUTPUT.w3cName).toEqual("audiooutput")
        expect(MediaDeviceKind.fromW3cName("VIDEOINPUT")).toBe(MediaDeviceKind.VIDEO_INPUT)
        expect(MediaDeviceKind.fromW3cName("invalid")).toBeNull()

        expect(CapturedTrackState.LIVE.w3cName).toEqual("live")
        expect(CapturedTrackState.ENDED.w3cName).toEqual("ended")

        // MediaCaptureException default args and properties
        val cause = IllegalArgumentException("bad arg")
        val exDefault = MediaCaptureException("CustomError", "msg")
        expect(exDefault.errorName).toEqual("CustomError")
        expect(exDefault.constraintName).toBeNull()
        val exFull = MediaCaptureException("OverconstrainedError", "msg", "width", cause)
        expect(exFull.constraintName).toEqual("width")
        expect(exFull.cause).toBe(cause)

        // MediaDeviceDescriptor getters
        val vidDev = MediaDeviceDescriptor(
            deviceId = "cam1",
            kind = MediaDeviceKind.VIDEO_INPUT,
            label = "Cam 1",
            groupId = "grp1",
            isDefault = true
        )
        expect(vidDev.groupId).toEqual("grp1")
        expect(vidDev.isDefault).toBe(true)
        expect(vidDev.supportedHeights).toEqual(listOf(480, 720, 1080))
        expect(vidDev.maxFrameRate).toBe(30.0)

        // MediaRecordingChunk default args & getters
        val chunkDefault = MediaRecordingChunk(byteArrayOf(1, 2), "audio/wav", 123L, 0)
        expect(chunkDefault.data.size).toBe(2)
        expect(chunkDefault.timestampMs).toBe(123L)
        expect(chunkDefault.isFinal).toBe(false)

        // MediaCaptureConstraints getters
        val constraints = MediaCaptureConstraints(
            videoDeviceIdExact = true,
            minWidth = 320,
            maxWidth = 1920,
            minHeight = 240,
            maxHeight = 1080,
            facingMode = "user",
            facingModeExact = true,
            systemAudio = true
        )
        expect(constraints.videoDeviceIdExact).toBe(true)
        expect(constraints.minWidth).toBe(320)
        expect(constraints.maxWidth).toBe(1920)
        expect(constraints.minHeight).toBe(240)
        expect(constraints.maxHeight).toBe(1080)
        expect(constraints.facingMode).toEqual("user")
        expect(constraints.facingModeExact).toBe(true)
        expect(constraints.systemAudio).toBe(true)

        // CapturedMediaFrame equality & trackId
        val f1 = CapturedMediaFrame(
            trackId = "t1",
            kind = CapturedTrackKind.AUDIO,
            timestampUs = 10L,
            pcm16Samples = shortArrayOf(1, 2),
            sampleRate = 16000,
            channelCount = 1,
            width = 0,
            height = 0,
            rgbaBytes = null
        )
        expect(f1.trackId).toEqual("t1")
        expect(f1 == f1).toBe(true)
        expect(f1.equals("not-a-frame")).toBe(false)
        expect(f1 == f1.copy(trackId = "t2")).toBe(false)
        expect(f1 == f1.copy(kind = CapturedTrackKind.VIDEO)).toBe(false)
        expect(f1 == f1.copy(timestampUs = 20L)).toBe(false)
        expect(f1 == f1.copy(sampleRate = 48000)).toBe(false)
        expect(f1 == f1.copy(channelCount = 2)).toBe(false)
        expect(f1 == f1.copy(width = 4)).toBe(false)
        expect(f1 == f1.copy(height = 4)).toBe(false)
        expect(f1 == f1.copy(pcm16Samples = null)).toBe(false)
        expect(f1 == f1.copy(pcm16Samples = shortArrayOf(3, 4))).toBe(false)
        expect(f1.copy(pcm16Samples = null) == f1).toBe(false)
        expect(f1 == f1.copy(rgbaBytes = byteArrayOf(1, 2, 3, 4))).toBe(false)
        val fVid = CapturedMediaFrame("v1", CapturedTrackKind.VIDEO, 0L, width = 1, height = 1, rgbaBytes = byteArrayOf(1, 2, 3, 4))
        expect(fVid == fVid.copy(rgbaBytes = null)).toBe(false)
        expect(fVid == fVid.copy(rgbaBytes = byteArrayOf(9, 8, 7, 6))).toBe(false)
        expect(fVid.copy(rgbaBytes = null) == fVid).toBe(false)
        expect(fVid == fVid.copy()).toBe(true)
    }

    it("covers CapturedMediaTrack mute/null copies, listener dedup/dispose, cloneFactory, and settings/capabilities branches", timeoutMs = 10_000L) {
        val audioTrack = CapturedMediaTrack(
            id = "a-w11",
            kind = CapturedTrackKind.AUDIO,
            label = "Audio Label",
            deviceId = "dev-a",
            echoCancellation = true,
            noiseSuppression = true,
            autoGainControl = true,
            frameReader = {
                CapturedMediaFrame("a-w11", CapturedTrackKind.AUDIO, 0L, pcm16Samples = null)
            }
        )
        expect(audioTrack.label).toEqual("Audio Label")
        expect(audioTrack.deviceId).toEqual("dev-a")
        expect(audioTrack.echoCancellation).toBe(true)
        expect(audioTrack.noiseSuppression).toBe(true)
        expect(audioTrack.autoGainControl).toBe(true)
        expect(audioTrack.frameRate).toBe(0.0)
        expect(audioTrack.facingMode).toBeNull()

        // Muted audio frame with null pcm16Samples
        audioTrack.muted = true
        val mutedNullAudio = audioTrack.readFrame()
        expect(mutedNullAudio).toBeNotNull()
        expect(mutedNullAudio!!.pcm16Samples!!.size).toBe(0)

        // Duplicate frame & ended listeners + double dispose
        val frameListener: (CapturedMediaFrame) -> Unit = {}
        val fDisp = audioTrack.addFrameListener(frameListener)
        val fDispDup = audioTrack.addFrameListener(frameListener)
        fDisp.dispose()
        fDisp.dispose()
        fDispDup.dispose()

        val endedListener: () -> Unit = {}
        val eDisp = audioTrack.addEndedListener(endedListener)
        val eDispDup = audioTrack.addEndedListener(endedListener)
        eDisp.dispose()
        eDisp.dispose()
        eDispDup.dispose()

        // Video track with zero dimensions/frameRate/null facingMode/displaySurface
        val zeroVideoTrack = CapturedMediaTrack(
            id = "v-zero",
            kind = CapturedTrackKind.VIDEO,
            label = "Zero Cam",
            deviceId = "dev-v0",
            width = 0,
            height = 0,
            frameRate = 0.0,
            facingMode = null,
            displaySurface = null,
            frameReader = {
                CapturedMediaFrame("v-zero", CapturedTrackKind.VIDEO, 0L, rgbaBytes = null)
            }
        )
        zeroVideoTrack.muted = true
        val mutedNullVid = zeroVideoTrack.readFrame()
        expect(mutedNullVid).toBeNotNull()
        expect(mutedNullVid!!.rgbaBytes!!.size).toBe(0)
        val zeroSettings = zeroVideoTrack.getSettingsMap()
        expect(zeroSettings.containsKey("width")).toBe(false)
        expect(zeroSettings.containsKey("height")).toBe(false)
        expect(zeroSettings.containsKey("frameRate")).toBe(false)
        expect(zeroSettings.containsKey("facingMode")).toBe(false)
        expect(zeroSettings.containsKey("displaySurface")).toBe(false)
        val zeroCaps = zeroVideoTrack.getCapabilitiesMap()
        expect(zeroCaps.containsKey("facingMode")).toBe(false)

        // Video track with populated fields
        val fullVideoTrack = CapturedMediaTrack(
            id = "v-full",
            kind = CapturedTrackKind.VIDEO,
            label = "Full Cam",
            deviceId = "dev-vf",
            width = 640,
            height = 480,
            frameRate = 30.0,
            facingMode = "environment",
            displaySurface = "window"
        )
        val fullSettings = fullVideoTrack.getSettingsMap()
        expect(fullSettings["width"]).toBe(640)
        expect(fullSettings["facingMode"]).toEqual("environment")
        expect(fullSettings["displaySurface"]).toEqual("window")
        val fullCaps = fullVideoTrack.getCapabilitiesMap()
        expect(fullCaps["facingMode"]).toEqual(listOf("environment"))

        // cloneFactory when track is ENDED returning LIVE vs ALREADY ENDED clone
        val endedCustomLiveClone = CapturedMediaTrack(
            id = "ended-src",
            kind = CapturedTrackKind.AUDIO,
            label = "Src",
            deviceId = "d-src",
            initialState = CapturedTrackState.ENDED,
            cloneFactory = { newId ->
                CapturedMediaTrack(newId, CapturedTrackKind.AUDIO, "LiveClone", "d-src")
            }
        )
        val c1 = endedCustomLiveClone.clone()
        expect(c1.state).toBe(CapturedTrackState.ENDED)

        val endedCustomEndedClone = CapturedMediaTrack(
            id = "ended-src2",
            kind = CapturedTrackKind.AUDIO,
            label = "Src2",
            deviceId = "d-src2",
            initialState = CapturedTrackState.ENDED,
            cloneFactory = { newId ->
                CapturedMediaTrack(
                    newId,
                    CapturedTrackKind.AUDIO,
                    "EndedClone",
                    "d-src2",
                    initialState = CapturedTrackState.ENDED
                )
            }
        )
        val c2 = endedCustomEndedClone.clone()
        expect(c2.state).toBe(CapturedTrackState.ENDED)
        audioTrack.stop()
        zeroVideoTrack.stop()
    }

    it("covers MediaCaptureManager default args, re-entrant hook disposal, and MediaCaptureExtension.getDisplayMedia defaults", timeoutMs = 10_000L) {
        expect(MediaCaptureManager.SUPPORTED_CONSTRAINTS.contains("width")).toBe(true)

        var staleHookDisposed = false
        val mgr = MediaCaptureManager()
        lateinit var p1: W11DefaultCaptureProvider
        val p2 = W11DefaultCaptureProvider()
        p1 = W11DefaultCaptureProvider(onAddHook = {
            // Re-entrantly swap provider override so p1 is no longer currentProviderUnsafe(),
            // hitting attachProviderDeviceChangeHook's stale = hook and catching dispose exception.
            mgr.setProviderOverride(p2)
            object : Disposable {
                override val isDisposed: Boolean = false
                override fun dispose() {
                    staleHookDisposed = true
                    throw IllegalStateException("stale dispose boom")
                }
            }
        })
        mgr.setProviderOverride(p1)
        expect(staleHookDisposed).toBe(true)

        // getUserMedia() default arg, getDisplayMedia() default/variant args, createRecorder() default arg
        val userTracks = mgr.getUserMedia()
        expect(userTracks.size).toBe(1)
        val dispDefault = mgr.getDisplayMedia()
        expect(dispDefault.size).toBe(1)
        expect(p2.lastDisplayConstraints?.videoEnabled).toBe(true)
        val dispAudioOnly = mgr.getDisplayMedia(MediaCaptureConstraints(videoEnabled = false, audioEnabled = true))
        expect(dispAudioOnly.size).toBe(1)
        expect(p2.lastDisplayConstraints?.audioEnabled).toBe(true)
        val recDefault = mgr.createRecorder(userTracks)
        expect(recDefault.options).toEqual(MediaRecordingOptions())
        userTracks.forEach { it.stop() }
        dispDefault.forEach { it.stop() }
        dispAudioOnly.forEach { it.stop() }

        // Duplicate device change listener
        val devListener: () -> Unit = {}
        val d1 = mgr.addDeviceChangeListener(devListener)
        val d2 = mgr.addDeviceChangeListener(devListener)
        d1.dispose()
        d2.dispose()
        mgr.dispose()

        // MediaCaptureExtension.getDisplayMedia() with default args
        val extProv = W11DefaultCaptureProvider()
        MediaCaptureExtension.install(extProv)
        val extDisp = MediaCaptureExtension.getDisplayMedia()
        expect(extDisp.size).toBe(1)
        extDisp.forEach { it.stop() }
    }

    it("covers MediaRecordingSession and MediaStreamRecorderEncoder missed branches and VINT/UInt sizes", timeoutMs = 10_000L) {
        // MediaRecordingSession default options, callback getters, empty/all-ended start errors
        val emptySess = MediaRecordingSession(emptyList())
        expect(emptySess.options).toEqual(MediaRecordingOptions())
        expect(emptySess.onStart).toBeNull()
        expect(emptySess.onStop).toBeNull()
        expect(emptySess.onPause).toBeNull()
        expect(emptySess.onResume).toBeNull()
        expect(emptySess.onDataAvailable).toBeNull()
        expect(emptySess.onError).toBeNull()

        var emptyStartErr: MediaCaptureException? = null
        try {
            emptySess.start()
        } catch (e: MediaCaptureException) {
            emptyStartErr = e
        }
        expect(emptyStartErr?.errorName).toEqual(MediaCaptureException.INVALID_STATE_ERROR)

        // Mix of ENDED and LIVE track, plus frameReader stopping session mid-flush
        val endedTrack = CapturedMediaTrack("ended-t", CapturedTrackKind.AUDIO, "Ended", "d-e", initialState = CapturedTrackState.ENDED)
        var reentrantSess: MediaRecordingSession? = null
        var stoppedOnce = false
        val reentrantTrack = CapturedMediaTrack(
            id = "reentrant-t",
            kind = CapturedTrackKind.AUDIO,
            label = "Reentrant",
            deviceId = "d-r",
            frameReader = {
                if (!stoppedOnce) {
                    stoppedOnce = true
                    reentrantSess?.stop()
                }
                CapturedMediaFrame("reentrant-t", CapturedTrackKind.AUDIO, 5000L, pcm16Samples = shortArrayOf(10))
            }
        )
        reentrantSess = MediaRecordingSession(listOf(endedTrack, reentrantTrack), MediaRecordingOptions(mimeType = "audio/wav"))
        reentrantSess.start()
        val reqChunk = reentrantSess.requestData()
        expect(reqChunk).toBeNotNull()
        reentrantTrack.stop()

        // WAV fallback sampleRate/channels when video-only track & audioTrack == null
        val zeroVid = CapturedMediaTrack("zv", CapturedTrackKind.VIDEO, "ZV", "d-zv", width = 0, height = 0)
        val wavNoAudioSess = MediaRecordingSession(listOf(zeroVid), MediaRecordingOptions(mimeType = "audio/wav"))
        wavNoAudioSess.start()
        val wavHeaderChunk = wavNoAudioSess.requestData()
        expect(wavHeaderChunk).toBeNotNull()
        expect(wavHeaderChunk!!.data.size).toBe(44)
        // Second chunk emits raw merged bytes without header (includeContainerHeader = false)
        val wavRawChunk = wavNoAudioSess.stop()
        expect(wavRawChunk).toBeNotNull()
        expect(wavRawChunk!!.data.size).toBe(0)

        // WAV with audioTrack present but only VIDEO frame pushed -> falls back to audioTrack sampleRate/channels
        val aTrack2 = CapturedMediaTrack("a2", CapturedTrackKind.AUDIO, "A2", "d-a2", sampleRate = 22050, channelCount = 2)
        val wavAudioFallbackSess = MediaRecordingSession(listOf(aTrack2), MediaRecordingOptions(mimeType = "audio/wav"))
        wavAudioFallbackSess.start()
        wavAudioFallbackSess.recordFrame(CapturedMediaFrame("v", CapturedTrackKind.VIDEO, 1000L, width = 2, height = 2, rgbaBytes = byteArrayOf(1, 2, 3, 4)))
        val wavChunk2 = wavAudioFallbackSess.stop()
        expect(wavChunk2).toBeNotNull()
        expect(wavChunk2!!.data.size).toBe(44)
        aTrack2.stop()

        // WebM subsequent cluster chunk (includeContainerHeader = false) with empty audio & video frames
        val webmSess = MediaRecordingSession(listOf(zeroVid), MediaRecordingOptions(mimeType = "video/webm"))
        webmSess.start()
        val firstWebm = webmSess.requestData()
        expect(firstWebm).toBeNotNull()
        webmSess.recordFrame(CapturedMediaFrame("a-empty", CapturedTrackKind.AUDIO, 2000L, pcm16Samples = shortArrayOf()))
        webmSess.recordFrame(CapturedMediaFrame("v-empty", CapturedTrackKind.VIDEO, 3000L, width = 1, height = 1, rgbaBytes = byteArrayOf()))
        val secondWebm = webmSess.stop()
        expect(secondWebm).toBeNotNull()
        expect(secondWebm!!.isFinal).toBe(true)

        // requestData after track stopped hits fallback primaryTrack = tracks.firstOrNull()
        val stoppedVid = CapturedMediaTrack("sv", CapturedTrackKind.VIDEO, "SV", "d-sv", width = 0, height = 0)
        val fallbackStoppedSess = MediaRecordingSession(listOf(stoppedVid))
        fallbackStoppedSess.start()
        stoppedVid.stop()
        val fbChunk = fallbackStoppedSess.stop()
        expect(fbChunk).toBeNotNull()

        // MediaStreamRecorderEncoder: WebmBlock equality & keyframe=false
        val bDefault = MediaStreamRecorderEncoder.WebmBlock(1, 5, byteArrayOf(1, 2))
        val bNonKey = MediaStreamRecorderEncoder.WebmBlock(1, 5, byteArrayOf(1, 2), keyframe = false)
        expect(bDefault == bDefault).toBe(true)
        expect(bDefault.equals("other")).toBe(false)
        expect(bDefault == bDefault.copy(trackNumber = 2)).toBe(false)
        expect(bDefault == bDefault.copy(relativeTimestampMs = 6)).toBe(false)
        expect(bDefault == bNonKey).toBe(false)
        expect(bDefault == bDefault.copy(payload = byteArrayOf(3, 4))).toBe(false)
        expect(bDefault == bDefault.copy()).toBe(true)

        // isMimeTypeSupported edge cases
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported(";")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;foo=bar")).toBe(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=opus,")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=vp9")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/wave;codecs=opus")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/x-wav;codecs=opus")).toBe(false)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/wav;codecs=lpcm")).toBe(true)
        expect(MediaStreamRecorderEncoder.isWavMimeType("audio/x-wav")).toBe(true)
        expect(MediaStreamRecorderEncoder.isWavMimeType("audio/wave")).toBe(true)
        expect(MediaStreamRecorderEncoder.isWavMimeType("audio/pcm")).toBe(true)
        expect(MediaStreamRecorderEncoder.isWavMimeType("audio/l16")).toBe(true)

        // encodeWebm edge branches (null payloads, empty frames, audio-only/video-only)
        val w1 = MediaStreamRecorderEncoder.encodeWebm(
            frames = listOf(
                CapturedMediaFrame("v", CapturedTrackKind.VIDEO, 0L, width = 2, height = 2, rgbaBytes = null),
                CapturedMediaFrame("a", CapturedTrackKind.AUDIO, 1000L, pcm16Samples = null)
            )
        )
        expect(w1.isNotEmpty()).toBe(true)
        val wVideoOnlyEmpty = MediaStreamRecorderEncoder.encodeWebm(
            frames = emptyList(),
            hasVideoTrack = true,
            hasAudioTrack = false
        )
        expect(wVideoOnlyEmpty.isNotEmpty()).toBe(true)
        val wAudioOnlyEmpty = MediaStreamRecorderEncoder.encodeWebm(
            frames = emptyList(),
            hasVideoTrack = false,
            hasAudioTrack = false
        )
        expect(wAudioOnlyEmpty.isNotEmpty()).toBe(true)
        val wDropAudio = MediaStreamRecorderEncoder.encodeWebm(
            frames = listOf(CapturedMediaFrame("a", CapturedTrackKind.AUDIO, 0L, pcm16Samples = shortArrayOf(1))),
            hasVideoTrack = true,
            hasAudioTrack = false
        )
        expect(wDropAudio.isNotEmpty()).toBe(true)
        val wDocVideoOnly = MediaStreamRecorderEncoder.encodeWebmDocument(hasVideo = true, hasAudio = false)
        expect(wDocVideoOnly.isNotEmpty()).toBe(true)

        // ebmlUIntElement 3, 4, 8 byte sizes & 4-byte VINT size (>= 0x1FFFFF)
        val c3 = MediaStreamRecorderEncoder.encodeWebmCluster(0x10000L, listOf(bNonKey))
        val c4 = MediaStreamRecorderEncoder.encodeWebmCluster(0x1000000L, listOf(bNonKey))
        val c8 = MediaStreamRecorderEncoder.encodeWebmCluster(0x100000000L, listOf(bNonKey))
        val bigBlock = MediaStreamRecorderEncoder.WebmBlock(1, 0, ByteArray(0x200000), keyframe = false)
        val cBig = MediaStreamRecorderEncoder.encodeWebmCluster(0L, listOf(bigBlock))
        expect(c3.isNotEmpty()).toBe(true)
        expect(c4.isNotEmpty()).toBe(true)
        expect(c8.isNotEmpty()).toBe(true)
        expect(cBig.size > 0x200000).toBe(true)
    }

    it("covers JvmMediaCaptureProvider enumerateDevices error/port branches, line fallback, and display capture defaults", timeoutMs = 10_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            // Read test hook properties to cover getters
            expect(provider.headlessOverrideForTests).toBeNull()
            expect(provider.screenCaptureForTests).toBeNull()
            expect(provider.screenBoundsProviderForTests).toBeNull()
            expect(provider.mixerInfosProviderForTests).toBeNull()
            expect(provider.mixerLookupForTests).toBeNull()
            expect(provider.defaultSystemLineLookupForTests).toBeNull()

            // getMixerInfosSafely throwing returns empty list
            provider.mixerInfosProviderForTests = { throw IllegalStateException("no mixers") }
            expect(provider.enumerateDevices()).toEqual(emptyList<MediaDeviceDescriptor>())

            // Mixer branches: throwing targetLineInfo/sourceLineInfo, LINE_IN, HEADPHONE, SourceDataLine in target, TargetDataLine in source, channels > 8
            val infoPort = W11MixerInfo("PortMix", "Vendor")
            val infoThrow = W11MixerInfo("ThrowMix", "Vendor")
            val fmt12 = AudioFormat(48000f, 16, 12, true, false)
            val portMixer = W11FakeMixer(
                info = infoPort,
                targetProvider = { arrayOf(DataLine.Info(SourceDataLine::class.java, fmt12), Port.Info.LINE_IN) },
                sourceProvider = { arrayOf(DataLine.Info(TargetDataLine::class.java, fmt12), Port.Info.HEADPHONE) },
                lineSupported = false
            )
            val throwingLinesMixer = W11FakeMixer(
                info = infoThrow,
                targetProvider = { throw IllegalStateException("target boom") },
                sourceProvider = { throw IllegalStateException("source boom") }
            )
            provider.mixerInfosProviderForTests = { arrayOf(infoPort, infoThrow) }
            provider.mixerLookupForTests = { info ->
                if (info == infoPort) portMixer else throwingLinesMixer
            }
            val devs = provider.enumerateDevices()
            expect(devs.size).toBe(2)

            // requestUserMedia with both disabled returns emptyList
            expect(provider.requestUserMedia(MediaCaptureConstraints(audioEnabled = false, videoEnabled = false))).toEqual(emptyList<CapturedMediaTrack>())

            // Open audio fallback chain:
            // 1. desc1 (unsupported) -> 2. desc2 (getMixerSafely throws on 2nd lookup) ->
            // 3. desc3 (getLine throws) -> 4. desc4 (getLine returns Port instead of TargetDataLine) ->
            // 5. defaultSystemLineLookupForTests returns line whose stop() & close() throw
            val fmt2 = AudioFormat(44100f, 16, 2, true, false)
            val m1Info = W11MixerInfo("M1", "V")
            val m2Info = W11MixerInfo("M2", "V")
            val m3Info = W11MixerInfo("M3", "V")
            val m4Info = W11MixerInfo("M4", "V")
            val m1 = W11FakeMixer(m1Info, { arrayOf(DataLine.Info(TargetDataLine::class.java, fmt2)) }, { emptyArray() }, lineSupported = false)
            val m2 = W11FakeMixer(m2Info, { arrayOf(DataLine.Info(TargetDataLine::class.java, fmt2)) }, { emptyArray() }, lineSupported = true)
            val m3 = W11FakeMixer(m3Info, { arrayOf(DataLine.Info(TargetDataLine::class.java, fmt2)) }, { emptyArray() }, lineSupported = true) { throw IllegalStateException("getLine fail") }
            val m4 = W11FakeMixer(m4Info, { arrayOf(DataLine.Info(TargetDataLine::class.java, fmt2)) }, { emptyArray() }, lineSupported = true) { W11FakePortLine() }
            var m2LookupCount = 0
            provider.mixerInfosProviderForTests = { arrayOf(m1Info, m2Info, m3Info, m4Info) }
            provider.mixerLookupForTests = { info ->
                when (info) {
                    m1Info -> m1
                    m2Info -> {
                        m2LookupCount++
                        if (m2LookupCount >= 2) throw IllegalStateException("2nd lookup fail") else m2
                    }
                    m3Info -> m3
                    else -> m4
                }
            }
            val throwStopCloseLine = W11FakeTargetDataLine(throwOnStop = true, throwOnClose = true)
            provider.defaultSystemLineLookupForTests = { throwStopCloseLine }
            val tracks = provider.requestUserMedia(
                MediaCaptureConstraints(
                    audioEnabled = true,
                    audioDeviceId = "non-existent",
                    audioDeviceIdExact = false,
                    echoCancellation = true,
                    noiseSuppression = true,
                    autoGainControl = true
                )
            )
            expect(tracks.size).toBe(1)
            expect(tracks[0].echoCancellation).toBe(true)
            expect(tracks[0].noiseSuppression).toBe(true)
            expect(tracks[0].autoGainControl).toBe(true)
            tracks[0].stop()

            // Blank audioDeviceId + open() throws AND close() throws
            val failOpenCloseLine = W11FakeTargetDataLine(throwOnOpen = true, throwOnClose = true)
            provider.mixerInfosProviderForTests = { throw IllegalStateException("enum fail") }
            provider.defaultSystemLineLookupForTests = { failOpenCloseLine }
            var notReadableErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(audioEnabled = true, audioDeviceId = "   "))
            } catch (e: MediaCaptureException) {
                notReadableErr = e
            }
            expect(notReadableErr?.errorName).toEqual(MediaCaptureException.NOT_READABLE_ERROR)

            // defaultSystemLineLookupForTests throwing -> NOT_FOUND_ERROR
            provider.defaultSystemLineLookupForTests = { throw IllegalStateException("default lookup boom") }
            var notFoundErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(audioEnabled = true))
            } catch (e: MediaCaptureException) {
                notFoundErr = e
            }
            expect(notFoundErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

            // Disappearing mixerInfos between enumerateDevices and openTargetDataLine hits line 327 ?: continue
            var infoCall = 0
            provider.mixerInfosProviderForTests = {
                infoCall++
                if (infoCall == 1) arrayOf(m1Info) else emptyArray()
            }
            provider.mixerLookupForTests = { m1 }
            provider.defaultSystemLineLookupForTests = null
            try {
                val sysTracks = provider.requestUserMedia(MediaCaptureConstraints(audioEnabled = true))
                sysTracks.forEach { it.stop() }
            } catch (e: MediaCaptureException) {
                expect(
                    e.errorName == MediaCaptureException.NOT_FOUND_ERROR ||
                        e.errorName == MediaCaptureException.NOT_READABLE_ERROR
                ).toBe(true)
            }

            // Duplicate deviceChangeListener
            val l: () -> Unit = {}
            val ld1 = provider.addDeviceChangeListener(l)
            val ld2 = provider.addDeviceChangeListener(l)
            ld1.dispose()
            ld2.dispose()

            // requestDisplayMedia with screenBoundsProvider throwing + null screenCaptureForTests return + default width/height/fps
            provider.headlessOverrideForTests = false
            provider.screenBoundsProviderForTests = { throw IllegalStateException("bounds fail") }
            provider.screenCaptureForTests = { null }
            val dispTracks = provider.requestDisplayMedia(MediaCaptureConstraints(videoEnabled = true))
            expect(dispTracks.size).toBe(1)
            expect(dispTracks[0].readFrame()).toBeNull()
            dispTracks[0].stop()

            // requestDisplayMedia without screenCaptureForTests (either succeeds or throws notAllowed in headless)
            provider.screenCaptureForTests = null
            try {
                val realDisp = provider.requestDisplayMedia(MediaCaptureConstraints(videoEnabled = true, width = 8, height = 8))
                realDisp.forEach { it.stop() }
            } catch (e: MediaCaptureException) {
                expect(e.errorName).toEqual(MediaCaptureException.NOT_ALLOWED_ERROR)
            }
        } finally {
            provider.dispose()
        }
    }

    it("covers generated R, RC, Resource, and GeneratedResourceRegistry for capture", timeoutMs = 10_000L) {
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

        val strId = ResourceID(0x709F0911, ResourceType.STRING, "w11_cap_str")
        val rawId = ResourceID(0x709F0912, ResourceType.RAW, "w11_cap_raw")
        expect(Resource.getString(strId)).toEqual("w11_cap_str")
        expect(Resource.getString(strId, "arg1")).toEqual("w11_cap_str")
        expect(RC.getString(strId)).toEqual("w11_cap_str")
        expect(RC.getString(strId, "arg1")).toEqual("w11_cap_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toBe(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toBe(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
