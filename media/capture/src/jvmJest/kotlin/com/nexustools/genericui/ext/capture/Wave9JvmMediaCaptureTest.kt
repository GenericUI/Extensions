package com.nexustools.genericui.ext.capture

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Rectangle
import java.awt.image.BufferedImage
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.Control
import javax.sound.sampled.DataLine
import javax.sound.sampled.Line
import javax.sound.sampled.LineListener
import javax.sound.sampled.Mixer
import javax.sound.sampled.Port
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

private class W9MixerInfo(
    name: String,
    vendor: String
) : Mixer.Info(name, vendor, "W9 Mixer", "1.0")

private class W9FakeTargetDataLine(
    private val throwOnOpen: Boolean = false,
    private val pcmPayload: ByteArray = byteArrayOf(0x34, 0x12, (-0x10).toByte(), 0x7F)
) : TargetDataLine {
    var openedFlag = false
    var startedFlag = false
    var stoppedFlag = false
    var closedFlag = false
    private var fmt: AudioFormat = AudioFormat(44100f, 16, 1, true, false)

    override fun open(format: AudioFormat, bufferSize: Int) {
        if (throwOnOpen) throw IllegalStateException("open failed")
        fmt = format
        openedFlag = true
    }

    override fun open(format: AudioFormat) = open(format, 4096)
    override fun open() { openedFlag = true }
    override fun close() { closedFlag = true; openedFlag = false }
    override fun isOpen(): Boolean = openedFlag
    override fun start() { startedFlag = true }
    override fun stop() { stoppedFlag = true }
    override fun drain() {}
    override fun flush() {}
    override fun isRunning(): Boolean = startedFlag && !stoppedFlag
    override fun isActive(): Boolean = isRunning()
    override fun getFormat(): AudioFormat = fmt
    override fun getBufferSize(): Int = 4096
    override fun available(): Int = pcmPayload.size
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = minOf(len, pcmPayload.size)
        pcmPayload.copyInto(b, off, 0, count)
        return count
    }
    override fun getFramePosition(): Int = 0
    override fun getLongFramePosition(): Long = 0L
    override fun getMicrosecondPosition(): Long = 0L
    override fun getLevel(): Float = 0.5f
    override fun getLineInfo(): Line.Info = DataLine.Info(TargetDataLine::class.java, fmt)
    override fun getControls(): Array<Control> = emptyArray()
    override fun isControlSupported(control: Control.Type): Boolean = false
    override fun getControl(control: Control.Type): Control = throw IllegalArgumentException()
    override fun addLineListener(listener: LineListener) {}
    override fun removeLineListener(listener: LineListener) {}
}

private class W9FakeMixer(
    private val info: Mixer.Info,
    private val targetInfos: Array<Line.Info>,
    private val sourceInfos: Array<Line.Info>,
    private val lineProvider: ((Line.Info) -> Line?)? = null
) : Mixer {
    override fun getMixerInfo(): Mixer.Info = info
    override fun getSourceLineInfo(): Array<Line.Info> = sourceInfos
    override fun getSourceLineInfo(info: Line.Info): Array<Line.Info> = sourceInfos
    override fun getTargetLineInfo(): Array<Line.Info> = targetInfos
    override fun getTargetLineInfo(info: Line.Info): Array<Line.Info> = targetInfos
    override fun isLineSupported(info: Line.Info): Boolean = lineProvider != null
    override fun getLine(info: Line.Info): Line = lineProvider?.invoke(info) ?: throw IllegalArgumentException()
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

@JestSuite
val wave9JvmMediaCaptureSuite: JestSuiteNode = jestSuite("Wave9JvmMediaCaptureTest") {

    it("covers JvmMediaCaptureProvider enumerateDevices, requestUserMedia audio capture, and error branches", timeoutMs = 10_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            val micInfo = W9MixerInfo("FakeMic", "FakeVendor")
            val spkInfo = W9MixerInfo("", "")
            val badInfo = W9MixerInfo("BadMixer", "V")
            val multiChFmt = AudioFormat(48000f, 16, 4, true, false)
            val fakeLine = W9FakeTargetDataLine()

            val micMixer = W9FakeMixer(
                info = micInfo,
                targetInfos = arrayOf(DataLine.Info(TargetDataLine::class.java, multiChFmt)),
                sourceInfos = emptyArray(),
                lineProvider = { fakeLine }
            )
            val spkMixer = W9FakeMixer(
                info = spkInfo,
                targetInfos = arrayOf(Port.Info.MICROPHONE),
                sourceInfos = arrayOf(DataLine.Info(SourceDataLine::class.java, multiChFmt), Port.Info.SPEAKER),
                lineProvider = null
            )

            provider.mixerInfosProviderForTests = { arrayOf(micInfo, spkInfo, badInfo) }
            provider.mixerLookupForTests = { info ->
                when (info) {
                    micInfo -> micMixer
                    spkInfo -> spkMixer
                    else -> throw IllegalStateException("broken mixer")
                }
            }

            val devices = provider.enumerateDevices()
            expect(devices.any { it.kind == MediaDeviceKind.AUDIO_INPUT && it.maxChannelCount == 4 }).toBe(true)
            expect(devices.any { it.kind == MediaDeviceKind.AUDIO_OUTPUT && it.label.startsWith("JVM Audio Output") }).toBe(true)

            // Video capture throws notFound on JVM
            var vidErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(videoEnabled = true, audioEnabled = false))
            } catch (e: MediaCaptureException) {
                vidErr = e
            }
            expect(vidErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)

            // Exact missing audioDeviceId throws overconstrained
            var overErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(
                    MediaCaptureConstraints(audioEnabled = true, audioDeviceId = "missing-dev", audioDeviceIdExact = true)
                )
            } catch (e: MediaCaptureException) {
                overErr = e
            }
            expect(overErr?.errorName).toEqual(MediaCaptureException.OVERCONSTRAINED_ERROR)

            // Open matching audio track, read PCM16 frame, and stop line
            val tracks = provider.requestUserMedia(
                MediaCaptureConstraints(
                    audioEnabled = true,
                    audioDeviceId = "jvm-audio-in-0:FakeMic",
                    sampleRate = 16000,
                    channelCount = 1
                )
            )
            expect(tracks.size).toEqual(1)
            val track = tracks.single()
            expect(fakeLine.openedFlag).toBe(true)
            expect(fakeLine.startedFlag).toBe(true)
            val frame = track.readFrame()
            expect(frame).toBeNotNull()
            expect(frame!!.pcm16Samples!![0]).toEqual(0x1234.toShort())
            track.stop()
            expect(fakeLine.stoppedFlag).toBe(true)
            expect(fakeLine.closedFlag).toBe(true)

            // Failing line.open throws notReadable
            val failingLine = W9FakeTargetDataLine(throwOnOpen = true)
            provider.mixerInfosProviderForTests = { emptyArray() }
            provider.defaultSystemLineLookupForTests = { failingLine }
            var readErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(audioEnabled = true))
            } catch (e: MediaCaptureException) {
                readErr = e
            }
            expect(readErr?.errorName).toEqual(MediaCaptureException.NOT_READABLE_ERROR)

            // No system line throws notFound
            provider.defaultSystemLineLookupForTests = { null }
            var notFoundErr: MediaCaptureException? = null
            try {
                provider.requestUserMedia(MediaCaptureConstraints(audioEnabled = true))
            } catch (e: MediaCaptureException) {
                notFoundErr = e
            }
            expect(notFoundErr?.errorName).toEqual(MediaCaptureException.NOT_FOUND_ERROR)
        } finally {
            provider.dispose()
        }
    }

    it("covers JvmMediaCaptureProvider requestDisplayMedia, captureRobotScreenFrame, and headless error path", timeoutMs = 10_000L) {
        val provider = JvmMediaCaptureProvider()
        try {
            // Headless = true -> supportsDisplayCapture false & throws notSupported
            provider.headlessOverrideForTests = true
            expect(provider.supportsDisplayCapture).toBe(false)
            var headlessErr: MediaCaptureException? = null
            try {
                provider.requestDisplayMedia(MediaCaptureConstraints(videoEnabled = true, displayMedia = true))
            } catch (e: MediaCaptureException) {
                headlessErr = e
            }
            expect(headlessErr?.errorName).toEqual(MediaCaptureException.NOT_SUPPORTED_ERROR)

            // Headless = false -> capture screen frame RGBA conversion & null frame error handling
            provider.headlessOverrideForTests = false
            expect(provider.supportsDisplayCapture).toBe(true)
            provider.screenBoundsProviderForTests = { Rectangle(0, 0, 8, 6) }
            var returnImage = true
            provider.screenCaptureForTests = {
                if (!returnImage) {
                    throw IllegalStateException("capture failed")
                }
                BufferedImage(8, 6, BufferedImage.TYPE_INT_ARGB).apply {
                    setRGB(0, 0, 0xFF112233.toInt())
                }
            }
            val dispTracks = provider.requestDisplayMedia(
                MediaCaptureConstraints(videoEnabled = true, width = 4, height = 3, frameRate = 60.0, displaySurface = "window")
            )
            expect(dispTracks.size).toEqual(1)
            val vTrack = dispTracks.single()
            expect(vTrack.width).toEqual(4)
            expect(vTrack.height).toEqual(3)
            val vFrame = vTrack.readFrame()
            expect(vFrame).toBeNotNull()
            expect(vFrame!!.rgbaBytes!![0]).toEqual(0x11.toByte())
            expect(vFrame.rgbaBytes!![1]).toEqual(0x22.toByte())
            expect(vFrame.rgbaBytes!![2]).toEqual(0x33.toByte())
            expect(vFrame.rgbaBytes!![3]).toEqual(0xFF.toByte())

            returnImage = false
            expect(vTrack.readFrame()).toBeNull()
            vTrack.stop()
        } finally {
            provider.dispose()
        }
    }
}
