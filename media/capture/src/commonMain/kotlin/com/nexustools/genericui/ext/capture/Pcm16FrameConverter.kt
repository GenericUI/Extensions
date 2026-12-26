package com.nexustools.genericui.ext.capture

import kotlin.math.roundToInt

/**
 * Converts float/byte PCM audio buffers into interleaved signed 16-bit PCM ([ShortArray]) frames,
 * supporting channel remixing (mono <-> stereo / multi-channel) and linear sample-rate conversion.
 */
internal object Pcm16FrameConverter {

    fun floatSampleToPcm16(sample: Float): Short {
        if (sample.isNaN()) return 0
        val clamped = sample.coerceIn(-1.0f, 1.0f)
        return (clamped * 32767.0f).roundToInt().coerceIn(-32768, 32767).toShort()
    }

    fun floatPlanarToPcm16(
        channelsData: Array<FloatArray>,
        frameCount: Int,
        dstChannels: Int,
        srcSampleRate: Int = 48_000,
        dstSampleRate: Int = srcSampleRate
    ): ShortArray {
        require(frameCount >= 0) { "frameCount must be non-negative, got $frameCount" }
        require(dstChannels > 0) { "dstChannels must be positive, got $dstChannels" }
        require(srcSampleRate > 0 && dstSampleRate > 0) { "Sample rates must be positive" }
        if (frameCount == 0 || channelsData.isEmpty()) return ShortArray(0)

        val srcChannels = channelsData.size
        val safeFrames = minOf(frameCount, channelsData.minOf { it.size })
        if (safeFrames <= 0) return ShortArray(0)

        if (srcSampleRate == dstSampleRate) {
            val out = ShortArray(safeFrames * dstChannels)
            for (f in 0 until safeFrames) {
                writeRemixedFrame(
                    out = out,
                    outBase = f * dstChannels,
                    dstChannels = dstChannels,
                    srcChannels = srcChannels,
                    sampleAt = { ch -> channelsData[ch][f] }
                )
            }
            return out
        }

        val dstFrames = ((safeFrames.toLong() * dstSampleRate.toLong()) / srcSampleRate.toLong())
            .toInt()
            .coerceAtLeast(1)
        val out = ShortArray(dstFrames * dstChannels)
        val ratio = srcSampleRate.toDouble() / dstSampleRate.toDouble()
        for (df in 0 until dstFrames) {
            val srcPos = df * ratio
            val idx0 = srcPos.toInt().coerceIn(0, safeFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, safeFrames - 1)
            val frac = (srcPos - idx0).toFloat()
            writeRemixedFrame(
                out = out,
                outBase = df * dstChannels,
                dstChannels = dstChannels,
                srcChannels = srcChannels,
                sampleAt = { ch ->
                    val s0 = channelsData[ch][idx0]
                    val s1 = channelsData[ch][idx1]
                    s0 + (s1 - s0) * frac
                }
            )
        }
        return out
    }

    fun floatInterleavedToPcm16(
        samples: FloatArray,
        frameCount: Int,
        srcChannels: Int,
        dstChannels: Int,
        srcSampleRate: Int = 48_000,
        dstSampleRate: Int = srcSampleRate
    ): ShortArray {
        require(frameCount >= 0) { "frameCount must be non-negative, got $frameCount" }
        require(srcChannels > 0 && dstChannels > 0) { "Channel counts must be positive" }
        require(srcSampleRate > 0 && dstSampleRate > 0) { "Sample rates must be positive" }
        if (frameCount == 0 || samples.isEmpty()) return ShortArray(0)

        val safeFrames = minOf(frameCount, samples.size / srcChannels)
        if (safeFrames <= 0) return ShortArray(0)

        if (srcSampleRate == dstSampleRate) {
            val out = ShortArray(safeFrames * dstChannels)
            for (f in 0 until safeFrames) {
                val srcBase = f * srcChannels
                writeRemixedFrame(
                    out = out,
                    outBase = f * dstChannels,
                    dstChannels = dstChannels,
                    srcChannels = srcChannels,
                    sampleAt = { ch -> samples[srcBase + ch] }
                )
            }
            return out
        }

        val dstFrames = ((safeFrames.toLong() * dstSampleRate.toLong()) / srcSampleRate.toLong())
            .toInt()
            .coerceAtLeast(1)
        val out = ShortArray(dstFrames * dstChannels)
        val ratio = srcSampleRate.toDouble() / dstSampleRate.toDouble()
        for (df in 0 until dstFrames) {
            val srcPos = df * ratio
            val idx0 = srcPos.toInt().coerceIn(0, safeFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, safeFrames - 1)
            val frac = (srcPos - idx0).toFloat()
            val base0 = idx0 * srcChannels
            val base1 = idx1 * srcChannels
            writeRemixedFrame(
                out = out,
                outBase = df * dstChannels,
                dstChannels = dstChannels,
                srcChannels = srcChannels,
                sampleAt = { ch ->
                    val s0 = samples[base0 + ch]
                    val s1 = samples[base1 + ch]
                    s0 + (s1 - s0) * frac
                }
            )
        }
        return out
    }

    fun pcm16LeBytesToShorts(bytes: ByteArray, byteCount: Int = bytes.size): ShortArray {
        val clampedBytes = byteCount.coerceIn(0, bytes.size)
        val sampleCount = clampedBytes / 2
        if (sampleCount == 0) return ShortArray(0)
        val out = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    private inline fun writeRemixedFrame(
        out: ShortArray,
        outBase: Int,
        dstChannels: Int,
        srcChannels: Int,
        sampleAt: (Int) -> Float
    ) {
        if (dstChannels == 1) {
            var sum = 0.0f
            for (ch in 0 until srcChannels) {
                val s = sampleAt(ch)
                if (!s.isNaN()) sum += s
            }
            out[outBase] = floatSampleToPcm16(sum / srcChannels.toFloat())
        } else {
            for (ch in 0 until dstChannels) {
                val srcCh = if (ch < srcChannels) ch else 0
                out[outBase + ch] = floatSampleToPcm16(sampleAt(srcCh))
            }
        }
    }
}
