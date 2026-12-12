package com.nexustools.genericui.component.media

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.nativeimpl.media.AudioAnalyzerNativeImpl
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val audioPcmFftAnalyzerSuite: JestSuiteNode = jestSuite("AudioPcmFftAnalyzerTest") {

    it("test440HzSineWaveProducesExpectedFftPeakTimeDomainAndEnergyBands", timeoutMs = 10_000L) {

        val fftSize = 2048
        val sampleRate = 44100.0
        val freqHz = 440.0
        val analyzer = AudioPcmFftAnalyzer(
            AudioAnalyzerConfig(
                fftSize = AudioFftSize.FFT_2048,
                smoothingTimeConstant = 0.8f,
                minDecibels = -100f,
                maxDecibels = -30f
            )
        )

        val sineSamples = FloatArray(fftSize) { i ->
            sin(2.0 * PI * freqHz * i.toDouble() / sampleRate).toFloat()
        }
        analyzer.pushPcmFloatMonoOrStereo(sineSamples, channels = 1)

        val byteTime = ByteArray(fftSize)
        analyzer.getByteTimeDomainData(byteTime)
        val minTimeByte = byteTime.minOf { it.toInt() and 0xFF }
        val maxTimeByte = byteTime.maxOf { it.toInt() and 0xFF }
        expect(maxTimeByte - minTimeByte > 200).toBe(true)

        val byteFreq = ByteArray(analyzer.frequencyBinCount)
        val floatFreq = FloatArray(analyzer.frequencyBinCount)
        analyzer.getByteFrequencyData(byteFreq)
        analyzer.getFloatFrequencyData(floatFreq)

        expect(byteFreq.any { (it.toInt() and 0xFF) > 0 }).toBe(true)

        val peakBinFloat = floatFreq.indices.maxByOrNull { floatFreq[it] } ?: -1
        val peakBinByte = byteFreq.indices.maxByOrNull { byteFreq[it].toInt() and 0xFF } ?: -1
        // Expected bin: 440 * 2048 / 44100 = 20.435 -> bin 20
        expect(abs(peakBinFloat - 20) <= 1).toBe(true)
        expect(abs(peakBinByte - 20) <= 1).toBe(true)

        // Push fresh samples immediately before energy band extraction so CI/host scheduling delays cannot trigger idle decay.
        analyzer.pushPcmFloatMonoOrStereo(sineSamples, channels = 1)
        val bands = analyzer.computeEnergyBands()
        expect(bands.overallRms > 0.5f).toBe(true)
        expect(bands.lowMid > 0.2f).toBe(true)

    }


    it("testSilenceProduces128TimeDomainZeroFrequencyAndZeroEnergyBands", timeoutMs = 10_000L) {

        val fftSize = 2048
        val analyzer = AudioPcmFftAnalyzer(
            AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_2048)
        )

        // Push active signal first, then push silence to verify full reset/silence behavior
        val activeSamples = FloatArray(fftSize) { i ->
            sin(2.0 * PI * 440.0 * i.toDouble() / 44100.0).toFloat()
        }
        analyzer.pushPcmFloatMonoOrStereo(activeSamples, channels = 1)

        val silentSamples = FloatArray(fftSize) { 0.0f }
        analyzer.pushPcmFloatMonoOrStereo(silentSamples, channels = 1)

        val byteTime = ByteArray(fftSize)
        analyzer.getByteTimeDomainData(byteTime)
        for (i in byteTime.indices) {
            expect(byteTime[i].toInt() and 0xFF).toEqual(128)
        }

        val byteFreq = ByteArray(analyzer.frequencyBinCount)
        analyzer.getByteFrequencyData(byteFreq)
        for (i in byteFreq.indices) {
            expect(byteFreq[i].toInt() and 0xFF).toEqual(0)
        }

        val bands = analyzer.computeEnergyBands()
        expect(bands.bass).toEqual(0.0f)
        expect(bands.lowMid).toEqual(0.0f)
        expect(bands.mid).toEqual(0.0f)
        expect(bands.highMid).toEqual(0.0f)
        expect(bands.treble).toEqual(0.0f)
        expect(bands.overallRms).toEqual(0.0f)
        expect(bands.peakBeatDetected).toEqual(false)

    }


    it("testS16LeStereoPushAndTypedAudioAnalyzerConfig", timeoutMs = 10_000L) {

        MediaExtension.registerProviders(
            audioAnalyzer = { requestedFftSize ->
                val dsp = AudioPcmFftAnalyzer(
                    AudioAnalyzerConfig(fftSize = AudioFftSize.fromSampleCount(requestedFftSize))
                )
                object : AudioAnalyzerNativeImpl {
                    override var fftSize: Int
                        get() = dsp.fftSize
                        set(value) { dsp.fftSize = value }
                    override val frequencyBinCount: Int
                        get() = dsp.frequencyBinCount
                    override fun getByteTimeDomainData(destination: ByteArray) =
                        dsp.getByteTimeDomainData(destination)
                    override fun getFloatTimeDomainData(destination: FloatArray) =
                        dsp.getFloatTimeDomainData(destination)
                    override fun getByteFrequencyData(destination: ByteArray) =
                        dsp.getByteFrequencyData(destination)
                    override fun getFloatFrequencyData(destination: FloatArray) =
                        dsp.getFloatFrequencyData(destination)
                    override fun computeEnergyBands(): AudioEnergyBands =
                        dsp.computeEnergyBands()
                    override fun pushPcmSamples(samples: FloatArray, channels: Int) =
                        dsp.pushPcmFloatMonoOrStereo(samples, channels)
                    override fun pushPcmS16Le(
                        bytes: ByteArray,
                        byteCount: Int,
                        channels: Int,
                        volumeScale: Float
                    ) = dsp.pushPcmS16Le(bytes, byteCount, channels, volumeScale)
                    override fun dispose() = dsp.reset()
                }
            }
        )

        val analyzer = AudioAnalyzer(
            config = AudioAnalyzerConfig(
                fftSize = AudioFftSize.FFT_2048,
                smoothingTimeConstant = 0.75f
            )
        )
        expect(analyzer.fftSize).toEqual(2048)
        expect(analyzer.frequencyBinCount).toEqual(1024)

        // Generate stereo S16LE with 100 Hz (bass), 1200 Hz (mid), and 6000 Hz (treble)
        val frames = 2048
        val s16Bytes = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val t = i.toDouble() / 44100.0
            val wave = (
                0.45 * sin(2.0 * PI * 100.0 * t) +
                    0.35 * sin(2.0 * PI * 1200.0 * t) +
                    0.20 * sin(2.0 * PI * 6000.0 * t)
                ).coerceIn(-1.0, 1.0)
            val s16 = (wave * 32767.0).toInt().toShort().toInt()
            val base = i * 4
            s16Bytes[base] = (s16 and 0xFF).toByte()
            s16Bytes[base + 1] = ((s16 shr 8) and 0xFF).toByte()
            s16Bytes[base + 2] = (s16 and 0xFF).toByte()
            s16Bytes[base + 3] = ((s16 shr 8) and 0xFF).toByte()
        }

        analyzer.pushPcmS16Le(s16Bytes, s16Bytes.size, channels = 2, volumeScale = 1.0f)
        val bands = analyzer.computeEnergyBands()
        expect(bands.bass > 0.2f).toBe(true)
        expect(bands.mid > 0.2f).toBe(true)
        expect(bands.treble > 0.15f).toBe(true)
        expect(bands.overallRms > 0.2f).toBe(true)
        analyzer.dispose()

    }

    it("testDynamicFftResizeSanitizationWaveformOutputsAndDecibelBounds", timeoutMs = 10_000L) {
        val dsp = AudioPcmFftAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_256))
        expect(dsp.fftSize).toEqual(256)
        expect(dsp.frequencyBinCount).toEqual(128)

        // Sanitizes NaN/Infinity and clamps samples
        dsp.pushPcmFloatMonoOrStereo(floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, 2.5f, -2.5f), channels = 1)
        val floatTime = FloatArray(300)
        dsp.getFloatTimeDomainData(floatTime)
        expect(floatTime[252]).toEqual(0f)
        expect(floatTime[253]).toEqual(0f)
        expect(floatTime[254]).toEqual(1f)
        expect(floatTime[255]).toEqual(-1f)
        expect(floatTime[299]).toEqual(0f)

        // Dynamic resize allocates new buffers and clears prior state
        dsp.fftSize = 500 // resolves via AudioFftSize.fromSampleCount
        expect(dsp.fftSize).toEqual(512)
        expect(dsp.frequencyBinCount).toEqual(256)

        // Downsamples long S16LE buffer (> n * 2 frames) and respects volumeScale
        val longSamples = ByteArray(2000 * 2) // mono 2000 frames
        for (i in 0 until 2000) {
            val v = (sin(2.0 * PI * 1000.0 * i / 44100.0) * 16000.0).toInt().toShort().toInt()
            longSamples[i * 2] = (v and 0xFF).toByte()
            longSamples[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        dsp.pushPcmS16Le(longSamples, longSamples.size, channels = 1, volumeScale = 1.5f)
        val floatFreq = FloatArray(300)
        dsp.getFloatFrequencyData(floatFreq)
        expect(floatFreq[299]).toEqual(dsp.config.minDecibels)
        expect(dsp.computeEnergyBands().overallRms > 0f).toBe(true)

        dsp.reset()
        expect(dsp.computeEnergyBands().overallRms).toEqual(0f)

        // AudioAnalyzer config setters clamp smoothing and sync fftSize
        val wrapper = AudioAnalyzer(300)
        wrapper.smoothingTimeConstant = 2.0f
        expect(wrapper.smoothingTimeConstant).toEqual(0.99f)
        wrapper.minDecibels = -90f
        wrapper.maxDecibels = -10f
        expect(wrapper.minDecibels).toEqual(-90f)
        expect(wrapper.maxDecibels).toEqual(-10f)
        wrapper.config = AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024)
        expect(wrapper.fftSize).toEqual(1024)
        expect(wrapper.frequencyBinCount).toEqual(512)
        wrapper.dispose()
    }
}
