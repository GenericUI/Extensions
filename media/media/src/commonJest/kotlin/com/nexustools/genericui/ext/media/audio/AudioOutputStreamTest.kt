package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val audioOutputStreamSuite: JestSuiteNode = jestSuite("AudioOutputStreamTest") {

    it("validates AudioOutputConfig positive parameters and overflow limits") {
        val defaults = AudioOutputConfig()
        expect(defaults.sampleRate).toEqual(48_000)
        expect(defaults.channels).toEqual(1)
        expect(defaults.bufferFrames).toEqual(512)

        val invalidConfigs = listOf(
            { AudioOutputConfig(sampleRate = 0) },
            { AudioOutputConfig(sampleRate = -48_000) },
            { AudioOutputConfig(channels = 0) },
            { AudioOutputConfig(channels = -2) },
            { AudioOutputConfig(bufferFrames = 0) },
            { AudioOutputConfig(bufferFrames = -512) },
            { AudioOutputConfig(channels = 2, bufferFrames = Int.MAX_VALUE / 4) }
        )
        for (factory in invalidConfigs) {
            var threw = false
            try {
                factory()
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            expect(threw).toEqual(true)
        }
    }

    it("enforces SpscAudioRingBuffer capacity, wrap-around, underruns, and S16LE conversion") {
        val ring = SpscAudioRingBuffer(capacityFrames = 8, channels = 2)
        expect(ring.bufferedFrames()).toEqual(0)
        expect(ring.availableWriteFrames()).toEqual(8)
        expect(ring.underrunCount).toEqual(0L)

        // Write 6 stereo frames (12 floats)
        val batch1 = FloatArray(12) { idx -> (idx + 1) * 0.05f }
        val w1 = ring.writeFrames(batch1)
        expect(w1).toEqual(6)
        expect(ring.bufferedFrames()).toEqual(6)
        expect(ring.availableWriteFrames()).toEqual(2)

        // Attempt to write 5 frames when only 2 fit -> writes exactly 2
        val batch2 = FloatArray(10) { idx -> 0.7f + idx * 0.01f }
        val w2 = ring.writeFrames(batch2, offset = 0, frameCount = 5)
        expect(w2).toEqual(2)
        expect(ring.bufferedFrames()).toEqual(8)
        expect(ring.availableWriteFrames()).toEqual(0)

        // Buffer full -> writes 0
        val wFull = ring.writeFrames(FloatArray(4) { 0.5f })
        expect(wFull).toEqual(0)

        // Read 5 stereo frames -> leaves 3 frames (starting at write index 5..7)
        val out5 = FloatArray(10)
        val r1 = ring.readFrames(out5, offset = 0, frameCount = 5)
        expect(r1).toEqual(5)
        expect(ring.bufferedFrames()).toEqual(3)
        expect(ring.availableWriteFrames()).toEqual(5)
        expect(ring.underrunCount).toEqual(0L)
        for (i in 0 until 10) {
            expect(abs(out5[i] - batch1[i]) < 1e-6f).toEqual(true)
        }

        // Write 4 frames -> wraps around tail of 8-frame ring (indices 0..3)
        val batch3 = FloatArray(8) { idx -> -0.1f * (idx + 1) }
        val w3 = ring.writeFrames(batch3, offset = 0, frameCount = 4)
        expect(w3).toEqual(4)
        expect(ring.bufferedFrames()).toEqual(7)

        // Read 7 frames across wrap boundary
        val out7 = FloatArray(14)
        val r2 = ring.readFrames(out7, offset = 0, frameCount = 7)
        expect(r2).toEqual(7)
        expect(ring.bufferedFrames()).toEqual(0)
        expect(ring.underrunCount).toEqual(0L)
        // Frame 5 of batch1 -> samples 10, 11
        expect(abs(out7[0] - batch1[10]) < 1e-6f).toEqual(true)
        expect(abs(out7[1] - batch1[11]) < 1e-6f).toEqual(true)
        // Frames 0..1 of batch2 -> samples 0..3
        for (i in 0 until 4) {
            expect(abs(out7[2 + i] - batch2[i]) < 1e-6f).toEqual(true)
        }
        // Frames 0..3 of batch3 -> samples 0..7
        for (i in 0 until 8) {
            expect(abs(out7[6 + i] - batch3[i]) < 1e-6f).toEqual(true)
        }

        // Partial underrun: write 1 frame, request 4 -> reads 1, zero-fills 3, underrunCount = 1
        ring.writeFrames(floatArrayOf(0.25f, -0.25f), offset = 0, frameCount = 1)
        val underrunOut = FloatArray(8) { 99.0f }
        val r3 = ring.readFrames(underrunOut, offset = 0, frameCount = 4, zeroFillOnUnderrun = true)
        expect(r3).toEqual(1)
        expect(ring.underrunCount).toEqual(1L)
        expect(abs(underrunOut[0] - 0.25f) < 1e-6f).toEqual(true)
        expect(abs(underrunOut[1] + 0.25f) < 1e-6f).toEqual(true)
        for (i in 2 until 8) {
            expect(underrunOut[i]).toEqual(0.0f)
        }

        // Empty read -> underrunCount increments to 2
        val rEmpty = ring.readFrames(underrunOut, offset = 0, frameCount = 2)
        expect(rEmpty).toEqual(0)
        expect(ring.underrunCount).toEqual(2L)

        // S16LE conversion clamps out-of-range and NaN cleanly
        ring.writeFrames(floatArrayOf(1.5f, -1.5f, Float.NaN, 0.5f), offset = 0, frameCount = 2)
        val floatScratch = FloatArray(4)
        val s16Bytes = ByteArray(8)
        val rS16 = ring.readS16LeFrames(floatScratch, s16Bytes, frameCount = 2)
        expect(rS16).toEqual(2)
        fun readShortAt(idx: Int): Short {
            val lo = s16Bytes[idx * 2].toInt() and 0xFF
            val hi = s16Bytes[idx * 2 + 1].toInt()
            return ((hi shl 8) or lo).toShort()
        }
        expect(readShortAt(0)).toEqual(32767.toShort())
        expect(readShortAt(1)).toEqual((-32767).toShort())
        expect(readShortAt(2)).toEqual(0.toShort())
        expect(abs(readShortAt(3).toInt() - 16383) <= 1).toEqual(true)

        ring.reset(resetUnderruns = true)
        expect(ring.bufferedFrames()).toEqual(0)
        expect(ring.underrunCount).toEqual(0L)
    }

    it("enforces AudioOutputStreams lifecycle contracts and fail-fast unsupported behavior") {
        val supported = AudioOutputStreams.isSupported()
        AudioOutputStreams.resumeFromUserGesture(null)

        if (!supported) {
            var threwUnsupported = false
            try {
                AudioOutputStreams.create(AudioOutputConfig())
            } catch (_: UnsupportedBackendCapabilityException) {
                threwUnsupported = true
            }
            expect(threwUnsupported).toEqual(true)
            return@it
        }

        val stream = AudioOutputStreams.create(
            AudioOutputConfig(sampleRate = 48_000, channels = 1, bufferFrames = 256)
        )
        expect(stream.isRunning).toEqual(false)
        expect(stream.config.sampleRate).toEqual(48_000)

        val pcm = FloatArray(128) { idx -> (idx - 64) / 128.0f }
        val preWritten = stream.writeFloatPcm(pcm)
        expect(preWritten).toEqual(128)
        expect(stream.bufferedFrames()).toEqual(128)

        AudioOutputStreams.resumeFromUserGesture(stream)

        var startedHardware = false
        try {
            stream.start()
            startedHardware = true
        } catch (_: UnsupportedBackendCapabilityException) {
            // Headless CI host without active audio device/daemon must fail fast here rather than no-op.
            expect(stream.isRunning).toEqual(false)
        }

        if (startedHardware) {
            expect(stream.isRunning).toEqual(true)
            // Idempotent start
            stream.start()
            expect(stream.isRunning).toEqual(true)
            val extra = stream.writeFloatPcm(FloatArray(64) { 0.1f })
            expect(extra >= 0).toEqual(true)
            stream.stop()
            expect(stream.isRunning).toEqual(false)
            expect(stream.bufferedFrames()).toEqual(0)
        }

        stream.close()
        // Idempotent close
        stream.close()
        expect(stream.isRunning).toEqual(false)

        var writeAfterCloseFailed = false
        try {
            stream.writeFloatPcm(FloatArray(16))
        } catch (_: IllegalStateException) {
            writeAfterCloseFailed = true
        }
        expect(writeAfterCloseFailed).toEqual(true)

        var startAfterCloseFailed = false
        try {
            stream.start()
        } catch (_: IllegalStateException) {
            startAfterCloseFailed = true
        }
        expect(startAfterCloseFailed).toEqual(true)
    }
}
