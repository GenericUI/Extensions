package com.nexustools.genericui.ext.capture

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val pcm16CaptureFrameSuite: JestSuiteNode = jestSuite("Pcm16CaptureFrameTest") {

    it("converts float samples and planar/interleaved buffers to PCM16 with remixing and resampling") {
        expect(Pcm16FrameConverter.floatSampleToPcm16(0.0f)).toEqual(0.toShort())
        expect(Pcm16FrameConverter.floatSampleToPcm16(1.0f)).toEqual(32767.toShort())
        expect(Pcm16FrameConverter.floatSampleToPcm16(-1.0f)).toEqual((-32767).toShort())
        expect(Pcm16FrameConverter.floatSampleToPcm16(3.5f)).toEqual(32767.toShort())
        expect(Pcm16FrameConverter.floatSampleToPcm16(-3.5f)).toEqual((-32767).toShort())
        expect(Pcm16FrameConverter.floatSampleToPcm16(Float.NaN)).toEqual(0.toShort())

        // Planar stereo (L=0.5, R=-0.1) -> downmix to mono (avg = 0.2 -> ~6553)
        val left = FloatArray(4) { 0.5f }
        val right = FloatArray(4) { -0.1f }
        val downmixed = Pcm16FrameConverter.floatPlanarToPcm16(
            channelsData = arrayOf(left, right),
            frameCount = 4,
            dstChannels = 1,
            srcSampleRate = 48_000,
            dstSampleRate = 48_000
        )
        expect(downmixed.size).toEqual(4)
        for (sample in downmixed) {
            expect(abs(sample.toInt() - 6553) <= 2).toEqual(true)
        }

        // Interleaved mono -> upmix to stereo and 3:1 downsample (48000 -> 16000)
        val monoIn = FloatArray(12) { 0.25f }
        val stereoResampled = Pcm16FrameConverter.floatInterleavedToPcm16(
            samples = monoIn,
            frameCount = 12,
            srcChannels = 1,
            dstChannels = 2,
            srcSampleRate = 48_000,
            dstSampleRate = 16_000
        )
        expect(stereoResampled.size).toEqual(4 * 2)
        for (sample in stereoResampled) {
            expect(abs(sample.toInt() - 8192) <= 2).toEqual(true)
        }
    }

    it("round-trips PCM16 little-endian bytes and pushes PCM16 frames into CapturedMediaTrack and WAV recorder") {
        val original = shortArrayOf(0, 1234, -5678, Short.MAX_VALUE, Short.MIN_VALUE)
        val frame = CapturedMediaFrame(
            trackId = "mic-test-1",
            kind = CapturedTrackKind.AUDIO,
            timestampUs = 10_000L,
            pcm16Samples = original,
            sampleRate = 48_000,
            channelCount = 1
        )
        val leBytes = frame.pcmLittleEndianBytes()
        expect(leBytes.size).toEqual(original.size * 2)
        val decoded = Pcm16FrameConverter.pcm16LeBytesToShorts(leBytes)
        expect(decoded.toList()).toEqual(original.toList())

        val track = CapturedMediaTrack(
            id = "mic-test-1",
            kind = CapturedTrackKind.AUDIO,
            label = "Test Mic",
            deviceId = "mic-0",
            sampleRate = 48_000,
            channelCount = 1
        )
        val session = MediaRecordingSession(
            tracks = listOf(track),
            options = MediaRecordingOptions(mimeType = "audio/wav")
        )
        session.start()
        track.pushFrame(frame)
        val chunk = session.stop()
        expect(chunk).toBeNotNull()
        expect(chunk!!.data.decodeToString(0, 4)).toEqual("RIFF")
        expect(chunk.data.size).toEqual(44 + leBytes.size)
        track.stop()
    }
}
