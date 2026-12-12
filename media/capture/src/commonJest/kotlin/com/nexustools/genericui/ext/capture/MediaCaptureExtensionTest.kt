package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class TestDisposable(private val onDispose: () -> Unit) : Disposable {
    override var isDisposed: Boolean = false
        private set

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        onDispose()
    }
}

private class FakeMediaCaptureProvider(
    override val isSupported: Boolean = true,
    override val supportsDisplayCapture: Boolean = true,
    var audioPermission: PermissionStatus = PermissionStatus.GRANTED,
    var videoPermission: PermissionStatus = PermissionStatus.GRANTED,
    var devices: MutableList<MediaDeviceDescriptor> = mutableListOf(
        MediaDeviceDescriptor(
            deviceId = "mic-1",
            kind = MediaDeviceKind.AUDIO_INPUT,
            label = "Studio USB Microphone",
            groupId = "grp-audio-1",
            isDefault = true,
            supportedSampleRates = listOf(44100, 48000),
            maxChannelCount = 2
        ),
        MediaDeviceDescriptor(
            deviceId = "cam-1",
            kind = MediaDeviceKind.VIDEO_INPUT,
            label = "HD Webcam",
            groupId = "grp-video-1",
            isDefault = true,
            facingMode = "user"
        ),
        MediaDeviceDescriptor(
            deviceId = "spk-1",
            kind = MediaDeviceKind.AUDIO_OUTPUT,
            label = "Desktop Speakers",
            groupId = "grp-audio-1",
            isDefault = true
        )
    )
) : MediaCaptureProvider {

    override val backendId: String = "fake-test-capture"
    private val changeListeners = ArrayList<() -> Unit>()
    val stoppedTrackIds = ArrayList<String>()
    private var seq = 1

    override fun enumerateDevices(): List<MediaDeviceDescriptor> = devices.toList()

    override fun checkAudioPermission(): PermissionStatus = audioPermission

    override fun checkVideoPermission(): PermissionStatus = videoPermission

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val out = ArrayList<CapturedMediaTrack>()
        if (constraints.audioEnabled) {
            val mics = devices.filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
            if (mics.isEmpty()) {
                throw MediaCaptureException.notFound("No audio input devices available.")
            }
            val selected = constraints.audioDeviceId?.let { req ->
                val match = mics.firstOrNull { it.deviceId == req }
                if (match == null && constraints.audioDeviceIdExact) {
                    throw MediaCaptureException.overconstrained("deviceId", "Audio device '$req' not found.")
                }
                match
            } ?: mics.first()

            val tid = "test-audio-${seq++}"
            val sr = constraints.sampleRate ?: 44100
            val ch = constraints.channelCount ?: 1
            out.add(
                CapturedMediaTrack(
                    id = tid,
                    kind = CapturedTrackKind.AUDIO,
                    label = selected.label,
                    deviceId = selected.deviceId,
                    sampleRate = sr,
                    channelCount = ch,
                    echoCancellation = constraints.echoCancellation ?: true,
                    noiseSuppression = constraints.noiseSuppression ?: true,
                    autoGainControl = constraints.autoGainControl ?: false,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.AUDIO,
                            timestampUs = 20_000L,
                            pcm16Samples = ShortArray(320) { idx -> ((idx * 17) % 1000).toShort() },
                            sampleRate = sr,
                            channelCount = ch
                        )
                    },
                    onStopAction = { stoppedTrackIds.add(tid) }
                )
            )
        }
        if (constraints.videoEnabled) {
            val cams = devices.filter { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (cams.isEmpty()) {
                for (t in out) t.stop()
                throw MediaCaptureException.notFound("No video input devices available.")
            }
            val selected = constraints.videoDeviceId?.let { req ->
                val match = cams.firstOrNull { it.deviceId == req }
                if (match == null && constraints.videoDeviceIdExact) {
                    throw MediaCaptureException.overconstrained("deviceId", "Video device '$req' not found.")
                }
                match
            } ?: cams.first()

            val tid = "test-video-${seq++}"
            val w = constraints.width ?: 1280
            val h = constraints.height ?: 720
            out.add(
                CapturedMediaTrack(
                    id = tid,
                    kind = CapturedTrackKind.VIDEO,
                    label = selected.label,
                    deviceId = selected.deviceId,
                    width = w,
                    height = h,
                    frameRate = constraints.frameRate ?: 30.0,
                    facingMode = selected.facingMode ?: constraints.facingMode,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.VIDEO,
                            timestampUs = 33_000L,
                            width = w,
                            height = h,
                            rgbaBytes = ByteArray(64) { 0x7F.toByte() }
                        )
                    },
                    onStopAction = { stoppedTrackIds.add(tid) }
                )
            )
        }
        return out
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val tid = "test-display-${seq++}"
        val w = constraints.width ?: 1920
        val h = constraints.height ?: 1080
        return listOf(
            CapturedMediaTrack(
                id = tid,
                kind = CapturedTrackKind.VIDEO,
                label = "Primary Display",
                deviceId = "display-0",
                width = w,
                height = h,
                frameRate = constraints.frameRate ?: 60.0,
                displaySurface = constraints.displaySurface ?: "monitor",
                frameReader = {
                    CapturedMediaFrame(
                        trackId = tid,
                        kind = CapturedTrackKind.VIDEO,
                        timestampUs = 16_000L,
                        width = w,
                        height = h,
                        rgbaBytes = ByteArray(64) { 0x42.toByte() }
                    )
                },
                onStopAction = { stoppedTrackIds.add(tid) }
            )
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        changeListeners.add(listener)
        return TestDisposable { changeListeners.remove(listener) }
    }

    fun emitDeviceChange() {
        for (l in changeListeners.toList()) l()
    }

    override fun dispose() {
        changeListeners.clear()
    }
}

@JestSuite
val mediaCaptureExtensionSuite: JestSuiteNode = jestSuite("MediaCaptureExtensionTest") {

    beforeEach {
        MediaCaptureExtension.resetForTesting()
    }

    afterEach {
        MediaCaptureExtension.resetForTesting()
    }

    it("enumerates devices, supports provider injection, and forwards devicechange events", timeoutMs = 15_000L) {
        val fake = FakeMediaCaptureProvider()
        MediaCaptureExtension.install(fake)

        val devices = MediaCaptureExtension.enumerateDevices()
        expect(devices.size).toEqual(3)
        expect(devices[0].kind).toEqual(MediaDeviceKind.AUDIO_INPUT)
        expect(devices[1].kind).toEqual(MediaDeviceKind.VIDEO_INPUT)
        expect(devices[2].kind).toEqual(MediaDeviceKind.AUDIO_OUTPUT)

        var changes = 0
        val disp = MediaCaptureExtension.addDeviceChangeListener { changes++ }
        fake.emitDeviceChange()
        expect(changes).toEqual(1)
        disp.dispose()
        fake.emitDeviceChange()
        expect(changes).toEqual(1)
    }

    it("captures audio/video user media and display media tracks with clone, mute, and stop controls", timeoutMs = 15_000L) {
        val fake = FakeMediaCaptureProvider()
        MediaCaptureExtension.install(fake)

        val tracks = MediaCaptureExtension.getUserMedia(
            MediaCaptureConstraints(
                audioEnabled = true,
                videoEnabled = true,
                sampleRate = 48000,
                channelCount = 2,
                width = 1280,
                height = 720,
                frameRate = 30.0
            )
        )
        expect(tracks.size).toEqual(2)
        val audioTrack = tracks.first { it.kind == CapturedTrackKind.AUDIO }
        val videoTrack = tracks.first { it.kind == CapturedTrackKind.VIDEO }
        expect(audioTrack.state).toEqual(CapturedTrackState.LIVE)
        expect(audioTrack.getSettingsMap()["sampleRate"]).toEqual(48000)
        expect(videoTrack.getSettingsMap()["width"]).toEqual(1280)
        expect(videoTrack.getCapabilitiesMap()["deviceId"]).toEqual("cam-1")

        val frame = audioTrack.readFrame()
        expect(frame).toBeNotNull()
        expect(frame!!.pcm16Samples!!.any { it.toInt() != 0 }).toEqual(true)

        audioTrack.muted = true
        val mutedFrame = audioTrack.readFrame()
        expect(mutedFrame).toBeNotNull()
        expect(mutedFrame!!.pcm16Samples!!.all { it.toInt() == 0 }).toEqual(true)

        val cloned = audioTrack.clone()
        expect(cloned.id == audioTrack.id).toEqual(false)
        expect(cloned.state).toEqual(CapturedTrackState.LIVE)

        var endedCalls = 0
        audioTrack.addEndedListener { endedCalls++ }
        audioTrack.stop()
        expect(audioTrack.state).toEqual(CapturedTrackState.ENDED)
        expect(endedCalls).toEqual(1)
        expect(cloned.state).toEqual(CapturedTrackState.LIVE)
        cloned.stop()
        videoTrack.stop()

        val displayTracks = MediaCaptureExtension.getDisplayMedia(
            MediaCaptureConstraints(videoEnabled = true, width = 1920, height = 1080)
        )
        expect(displayTracks.size).toEqual(1)
        expect(displayTracks[0].displaySurface).toEqual("monitor")
        displayTracks[0].stop()
    }

    it("fails honestly with typed NotAllowedError, NotFoundError, OverconstrainedError, and NotSupportedError", timeoutMs = 15_000L) {
        val fake = FakeMediaCaptureProvider()
        MediaCaptureExtension.install(fake)

        fake.audioPermission = PermissionStatus.DENIED
        var caught: MediaCaptureException? = null
        try {
            MediaCaptureExtension.getUserMedia(MediaCaptureConstraints(audioEnabled = true))
        } catch (e: MediaCaptureException) {
            caught = e
        }
        expect(caught?.errorName).toEqual(MediaCaptureException.NOT_ALLOWED_ERROR)

        fake.audioPermission = PermissionStatus.GRANTED
        var overErr: MediaCaptureException? = null
        try {
            MediaCaptureExtension.getUserMedia(
                MediaCaptureConstraints(
                    audioEnabled = true,
                    audioDeviceId = "missing-mic",
                    audioDeviceIdExact = true
                )
            )
        } catch (e: MediaCaptureException) {
            overErr = e
        }
        expect(overErr?.errorName).toEqual(MediaCaptureException.OVERCONSTRAINED_ERROR)

        fake.devices.clear()
        var notFoundErr: MediaCaptureException? = null
        try {
            MediaCaptureExtension.getUserMedia(MediaCaptureConstraints(audioEnabled = true))
        } catch (e: MediaCaptureException) {
            notFoundErr = e
        }
        expect(notFoundErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

        val noDisplay = FakeMediaCaptureProvider(supportsDisplayCapture = false)
        MediaCaptureExtension.install(noDisplay)
        var notSuppErr: MediaCaptureException? = null
        try {
            MediaCaptureExtension.getDisplayMedia()
        } catch (e: MediaCaptureException) {
            notSuppErr = e
        }
        expect(notSuppErr?.errorName).toEqual(MediaCaptureException.NOT_SUPPORTED_ERROR)
    }

    it("encodes valid RIFF WAV PCM and EBML WebM Segment/Cluster containers and records chunks", timeoutMs = 15_000L) {
        val samples = ShortArray(160) { i -> (i * 100 - 8000).toShort() }
        val wav = MediaStreamRecorderEncoder.encodeWav(samples, sampleRate = 44100, channels = 1)
        expect(wav.size).toEqual(44 + samples.size * 2)
        expect(wav.decodeToString(0, 4)).toEqual("RIFF")
        expect(wav.decodeToString(8, 12)).toEqual("WAVE")
        expect(wav.decodeToString(12, 16)).toEqual("fmt ")
        expect(wav.decodeToString(36, 40)).toEqual("data")
        // AudioFormat = 1 (PCM) at offset 20..21
        expect(wav[20].toInt() and 0xFF).toEqual(1)
        expect(wav[21].toInt() and 0xFF).toEqual(0)

        val audioFrame = CapturedMediaFrame(
            trackId = "t-a1",
            kind = CapturedTrackKind.AUDIO,
            timestampUs = 0L,
            pcm16Samples = samples,
            sampleRate = 48000,
            channelCount = 1
        )
        val webm = MediaStreamRecorderEncoder.encodeWebm(
            frames = listOf(audioFrame),
            mimeType = "audio/webm;codecs=opus"
        )
        // EBML header ID: 0x1A 0x45 0xDF 0xA3
        expect(webm[0].toInt() and 0xFF).toEqual(0x1A)
        expect(webm[1].toInt() and 0xFF).toEqual(0x45)
        expect(webm[2].toInt() and 0xFF).toEqual(0xDF)
        expect(webm[3].toInt() and 0xFF).toEqual(0xA3)
        // Contains "webm" DocType, Segment ID (0x18538067), Cluster ID (0x1F43B675)
        val containsWebm = webm.indices.any { i ->
            i + 3 < webm.size &&
                webm[i] == 'w'.code.toByte() &&
                webm[i + 1] == 'e'.code.toByte() &&
                webm[i + 2] == 'b'.code.toByte() &&
                webm[i + 3] == 'm'.code.toByte()
        }
        val containsClusterId = webm.indices.any { i ->
            i + 3 < webm.size &&
                (webm[i].toInt() and 0xFF) == 0x1F &&
                (webm[i + 1].toInt() and 0xFF) == 0x43 &&
                (webm[i + 2].toInt() and 0xFF) == 0xB6 &&
                (webm[i + 3].toInt() and 0xFF) == 0x75
        }
        expect(containsWebm).toEqual(true)
        expect(containsClusterId).toEqual(true)

        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/webm;codecs=opus")).toEqual(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("video/webm;codecs=vp8,opus")).toEqual(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("audio/wav")).toEqual(true)
        expect(MediaStreamRecorderEncoder.isMimeTypeSupported("application/x-unknown")).toEqual(false)

        val fake = FakeMediaCaptureProvider()
        MediaCaptureExtension.install(fake)
        val tracks = MediaCaptureExtension.getUserMedia(MediaCaptureConstraints(audioEnabled = true))
        val session = MediaCaptureExtension.createRecorder(
            tracks = tracks,
            options = MediaRecordingOptions(mimeType = "audio/webm;codecs=opus")
        )
        val chunks = ArrayList<MediaRecordingChunk>()
        val events = ArrayList<String>()
        session.onStart = { events.add("start") }
        session.onPause = { events.add("pause") }
        session.onResume = { events.add("resume") }
        session.onStop = { events.add("stop") }
        session.onDataAvailable = { c -> chunks.add(c) }

        session.start()
        expect(session.state).toEqual(MediaRecordingSession.State.RECORDING)
        session.pause()
        expect(session.state).toEqual(MediaRecordingSession.State.PAUSED)
        session.resume()
        expect(session.state).toEqual(MediaRecordingSession.State.RECORDING)
        val firstChunk = session.requestData()
        expect(firstChunk).toBeNotNull()
        expect(firstChunk!!.data.isNotEmpty()).toEqual(true)
        expect(firstChunk.data[0].toInt() and 0xFF).toEqual(0x1A)
        session.stop()
        expect(session.state).toEqual(MediaRecordingSession.State.INACTIVE)
        expect(chunks.size).toEqual(2)
        expect(events).toEqual(listOf("start", "pause", "resume", "stop"))
        tracks.forEach { it.stop() }
    }

    it("constructs default platform provider cleanly and exposes supported constraints", timeoutMs = 15_000L) {
        val provider = MediaCaptureProviderFactory.createProvider()
        expect(provider.backendId.isNotBlank()).toEqual(true)
        // Enumerate devices must not throw on any target even if headless/no hardware
        val enumerated = provider.enumerateDevices()
        expect(enumerated.size >= 0).toEqual(true)
        expect("deviceId" in MediaCaptureManager.shared.getSupportedConstraints()).toEqual(true)
        expect("sampleRate" in MediaCaptureManager.shared.getSupportedConstraints()).toEqual(true)
        provider.dispose()
    }
}
