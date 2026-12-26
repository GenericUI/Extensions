@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.audio

import kotlin.concurrent.atomics.AtomicLong

/**
 * Lock-free single-producer / single-consumer interleaved float PCM ring buffer tracking exact
 * frame occupancy and playback underruns.
 */
internal class SpscAudioRingBuffer(
    val capacityFrames: Int,
    val channels: Int
) {
    private val sampleBuffer: FloatArray
    private val writeFrameIndex = AtomicLong(0L)
    private val readFrameIndex = AtomicLong(0L)
    private val underrunCounter = AtomicLong(0L)

    init {
        require(capacityFrames > 0) { "capacityFrames must be positive, got $capacityFrames" }
        require(channels > 0) { "channels must be positive, got $channels" }
        val totalSamples = capacityFrames.toLong() * channels.toLong()
        require(totalSamples <= Int.MAX_VALUE.toLong()) {
            "Ring buffer sample count exceeds Int.MAX_VALUE: $totalSamples"
        }
        sampleBuffer = FloatArray(totalSamples.toInt())
    }

    val underrunCount: Long
        get() = underrunCounter.load()

    fun bufferedFrames(): Int {
        val w = writeFrameIndex.load()
        val r = readFrameIndex.load()
        return (w - r).coerceIn(0L, capacityFrames.toLong()).toInt()
    }

    fun availableWriteFrames(): Int {
        val w = writeFrameIndex.load()
        val r = readFrameIndex.load()
        val used = (w - r).coerceIn(0L, capacityFrames.toLong())
        return (capacityFrames.toLong() - used).toInt()
    }

    fun writeFrames(
        samples: FloatArray,
        offset: Int = 0,
        frameCount: Int = (samples.size - offset) / channels
    ): Int {
        require(offset >= 0 && offset <= samples.size) {
            "offset ($offset) out of bounds for samples.size (${samples.size})"
        }
        require(frameCount >= 0) { "frameCount must be non-negative, got $frameCount" }
        val neededSamples = frameCount.toLong() * channels.toLong()
        require(offset.toLong() + neededSamples <= samples.size.toLong()) {
            "offset ($offset) + frameCount ($frameCount) * channels ($channels) exceeds samples.size (${samples.size})"
        }
        if (frameCount == 0) return 0

        val r = readFrameIndex.load()
        val w = writeFrameIndex.load()
        val used = (w - r).coerceIn(0L, capacityFrames.toLong())
        val free = (capacityFrames.toLong() - used).toInt()
        val toWrite = minOf(frameCount, free)
        if (toWrite <= 0) return 0

        val startFrame = (w % capacityFrames).toInt()
        val firstFrames = minOf(toWrite, capacityFrames - startFrame)
        val firstSamples = firstFrames * channels
        samples.copyInto(
            destination = sampleBuffer,
            destinationOffset = startFrame * channels,
            startIndex = offset,
            endIndex = offset + firstSamples
        )
        val remainingFrames = toWrite - firstFrames
        if (remainingFrames > 0) {
            samples.copyInto(
                destination = sampleBuffer,
                destinationOffset = 0,
                startIndex = offset + firstSamples,
                endIndex = offset + toWrite * channels
            )
        }
        writeFrameIndex.store(w + toWrite.toLong())
        return toWrite
    }

    fun readFrames(
        destination: FloatArray,
        offset: Int = 0,
        frameCount: Int = (destination.size - offset) / channels,
        zeroFillOnUnderrun: Boolean = true
    ): Int {
        require(offset >= 0 && offset <= destination.size) {
            "offset ($offset) out of bounds for destination.size (${destination.size})"
        }
        require(frameCount >= 0) { "frameCount must be non-negative, got $frameCount" }
        val neededSamples = frameCount.toLong() * channels.toLong()
        require(offset.toLong() + neededSamples <= destination.size.toLong()) {
            "offset ($offset) + frameCount ($frameCount) * channels ($channels) exceeds destination.size (${destination.size})"
        }
        if (frameCount == 0) return 0

        val w = writeFrameIndex.load()
        val r = readFrameIndex.load()
        val avail = (w - r).coerceIn(0L, capacityFrames.toLong()).toInt()
        val toRead = minOf(frameCount, avail)

        if (toRead > 0) {
            val startFrame = (r % capacityFrames).toInt()
            val firstFrames = minOf(toRead, capacityFrames - startFrame)
            val firstSamples = firstFrames * channels
            sampleBuffer.copyInto(
                destination = destination,
                destinationOffset = offset,
                startIndex = startFrame * channels,
                endIndex = startFrame * channels + firstSamples
            )
            val remainingFrames = toRead - firstFrames
            if (remainingFrames > 0) {
                sampleBuffer.copyInto(
                    destination = destination,
                    destinationOffset = offset + firstSamples,
                    startIndex = 0,
                    endIndex = remainingFrames * channels
                )
            }
            readFrameIndex.store(r + toRead.toLong())
        }

        if (toRead < frameCount) {
            underrunCounter.addAndFetch(1L)
            if (zeroFillOnUnderrun) {
                destination.fill(0.0f, offset + toRead * channels, offset + frameCount * channels)
            }
        }
        return toRead
    }

    fun readS16LeFrames(
        floatScratch: FloatArray,
        s16Bytes: ByteArray,
        frameCount: Int
    ): Int {
        val sampleCount = frameCount * channels
        require(floatScratch.size >= sampleCount) { "floatScratch too small: ${floatScratch.size} < $sampleCount" }
        require(s16Bytes.size >= sampleCount * 2) { "s16Bytes too small: ${s16Bytes.size} < ${sampleCount * 2}" }
        val read = readFrames(floatScratch, 0, frameCount, zeroFillOnUnderrun = true)
        for (i in 0 until sampleCount) {
            val f = floatScratch[i]
            val clamped = if (f.isNaN()) 0.0f else f.coerceIn(-1.0f, 1.0f)
            val s16 = (clamped * 32767.0f).toInt().coerceIn(-32768, 32767)
            s16Bytes[i * 2] = (s16 and 0xFF).toByte()
            s16Bytes[i * 2 + 1] = ((s16 ushr 8) and 0xFF).toByte()
        }
        return read
    }

    fun recordUnderrun() {
        underrunCounter.addAndFetch(1L)
    }

    fun reset(resetUnderruns: Boolean = false) {
        writeFrameIndex.store(0L)
        readFrameIndex.store(0L)
        if (resetUnderruns) {
            underrunCounter.store(0L)
        }
    }
}
