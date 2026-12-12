package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.time.TimeSource

/**
 * Coordinates recording across one or more [CapturedMediaTrack]s and encodes collected audio PCM
 * and video RGBA frames into [MediaRecordingChunk] payloads via [MediaStreamRecorderEncoder].
 */
class MediaRecordingSession(
    val tracks: List<CapturedMediaTrack>,
    val options: MediaRecordingOptions = MediaRecordingOptions()
) {
    enum class State(val w3cName: String) {
        INACTIVE("inactive"),
        RECORDING("recording"),
        PAUSED("paused")
    }

    private val lock = KNodePlatformLock()
    private val clockStart = TimeSource.Monotonic.markNow()
    private val pendingFrames = ArrayList<CapturedMediaFrame>()
    private val frameDisposables = ArrayList<Disposable>()
    private var currentState: State = State.INACTIVE
    private var chunkSequence: Int = 0
    private var headerEmitted: Boolean = false

    val mimeType: String = MediaStreamRecorderEncoder.resolveMimeType(
        hasAudio = tracks.any { it.kind == CapturedTrackKind.AUDIO },
        hasVideo = tracks.any { it.kind == CapturedTrackKind.VIDEO },
        requestedMimeType = options.mimeType
    )

    val audioBitsPerSecond: Int = options.bitsPerSecond ?: options.audioBitsPerSecond
    val videoBitsPerSecond: Int = options.bitsPerSecond ?: options.videoBitsPerSecond

    val state: State
        get() = lock.withLock { currentState }

    var onStart: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onPause: (() -> Unit)? = null
    var onResume: (() -> Unit)? = null
    var onDataAvailable: ((MediaRecordingChunk) -> Unit)? = null
    var onError: ((MediaCaptureException) -> Unit)? = null

    fun start(timesliceMs: Long? = options.timesliceMs) {
        @Suppress("UNUSED_VARIABLE")
        val unusedTimeslice = timesliceMs
        val startCallback: (() -> Unit)? = lock.withLock {
            if (currentState != State.INACTIVE) {
                throw MediaCaptureException.invalidState(
                    "Cannot call start() while MediaRecordingSession is ${currentState.w3cName}."
                )
            }
            if (tracks.isEmpty() || tracks.none { it.state == CapturedTrackState.LIVE }) {
                throw MediaCaptureException.invalidState(
                    "Cannot start MediaRecordingSession without at least one live track."
                )
            }
            pendingFrames.clear()
            chunkSequence = 0
            headerEmitted = false
            currentState = State.RECORDING
            for (track in tracks) {
                if (track.state == CapturedTrackState.LIVE) {
                    frameDisposables.add(
                        track.addFrameListener { frame ->
                            recordFrame(frame)
                        }
                    )
                }
            }
            onStart
        }
        startCallback?.invoke()
    }

    fun pause() {
        val pauseCallback: (() -> Unit)? = lock.withLock {
            if (currentState == State.INACTIVE) {
                throw MediaCaptureException.invalidState("Cannot call pause() on an inactive MediaRecordingSession.")
            }
            if (currentState == State.PAUSED) return@withLock null
            currentState = State.PAUSED
            onPause
        }
        pauseCallback?.invoke()
    }

    fun resume() {
        val resumeCallback: (() -> Unit)? = lock.withLock {
            if (currentState == State.INACTIVE) {
                throw MediaCaptureException.invalidState("Cannot call resume() on an inactive MediaRecordingSession.")
            }
            if (currentState == State.RECORDING) return@withLock null
            currentState = State.RECORDING
            onResume
        }
        resumeCallback?.invoke()
    }

    fun recordFrame(frame: CapturedMediaFrame) {
        lock.withLock {
            if (currentState == State.RECORDING) {
                pendingFrames.add(frame)
            }
        }
    }

    /**
     * Pulls available frames from live tracks, encodes a [MediaRecordingChunk], emits [onDataAvailable],
     * and returns the chunk (or `null` if inactive).
     */
    fun requestData(): MediaRecordingChunk? {
        val isRecordingOrPaused = lock.withLock { currentState != State.INACTIVE }
        if (!isRecordingOrPaused) {
            throw MediaCaptureException.invalidState("Cannot call requestData() on an inactive MediaRecordingSession.")
        }
        return flushChunk(isFinal = false, includeFallbackFrame = true)
    }

    /**
     * Stops recording, flushes any remaining buffered/live frames as a final [MediaRecordingChunk],
     * notifies [onDataAvailable] and [onStop], and returns the final chunk (if any).
     */
    fun stop(): MediaRecordingChunk? {
        val wasInactive = lock.withLock { currentState == State.INACTIVE }
        if (wasInactive) return null

        val finalChunk = flushChunk(isFinal = true, includeFallbackFrame = true)
        val stopCallback = lock.withLock {
            currentState = State.INACTIVE
            for (d in frameDisposables) {
                d.dispose()
            }
            frameDisposables.clear()
            pendingFrames.clear()
            onStop
        }
        stopCallback?.invoke()
        return finalChunk
    }

    private fun flushChunk(isFinal: Boolean, includeFallbackFrame: Boolean): MediaRecordingChunk? {
        val liveTracks = tracks.filter { it.state == CapturedTrackState.LIVE && it.enabled }
        for (track in liveTracks) {
            track.readFrame()?.let { pulled ->
                lock.withLock {
                    if (currentState != State.INACTIVE) {
                        pendingFrames.add(pulled)
                    }
                }
            }
        }

        val (framesSnapshot, seq, emitHeader) = lock.withLock {
            val copy = pendingFrames.toMutableList()
            pendingFrames.clear()
            if (copy.isEmpty() && includeFallbackFrame) {
                val primaryTrack = tracks.firstOrNull { it.state == CapturedTrackState.LIVE } ?: tracks.firstOrNull()
                if (primaryTrack != null) {
                    val nowUs = clockStart.elapsedNow().inWholeMicroseconds
                    copy.add(createFallbackFrameForTrack(primaryTrack, nowUs))
                }
            }
            if (copy.isEmpty()) return@withLock null
            val currentSeq = chunkSequence++
            val needsHeader = !headerEmitted
            headerEmitted = true
            Triple(copy, currentSeq, needsHeader)
        } ?: return null

        val encodedBytes = encodeFrames(framesSnapshot, includeContainerHeader = emitHeader)
        val chunk = MediaRecordingChunk(
            data = encodedBytes,
            mimeType = mimeType,
            timestampMs = clockStart.elapsedNow().inWholeMilliseconds,
            sequenceIndex = seq,
            isFinal = isFinal
        )
        val dataCb = lock.withLock { onDataAvailable }
        dataCb?.invoke(chunk)
        return chunk
    }

    private fun createFallbackFrameForTrack(
        track: CapturedMediaTrack,
        timestampUs: Long
    ): CapturedMediaFrame = when (track.kind) {
        CapturedTrackKind.AUDIO -> {
            val frameCount = (track.sampleRate / 50).coerceIn(160, 1024)
            CapturedMediaFrame(
                trackId = track.id,
                kind = CapturedTrackKind.AUDIO,
                timestampUs = timestampUs,
                pcm16Samples = ShortArray(frameCount * track.channelCount),
                sampleRate = track.sampleRate,
                channelCount = track.channelCount
            )
        }
        CapturedTrackKind.VIDEO -> {
            val w = track.width.takeIf { it > 0 } ?: 16
            val h = track.height.takeIf { it > 0 } ?: 16
            CapturedMediaFrame(
                trackId = track.id,
                kind = CapturedTrackKind.VIDEO,
                timestampUs = timestampUs,
                width = w,
                height = h,
                rgbaBytes = ByteArray(minOf(w * h * 4, 1024))
            )
        }
    }

    private fun encodeFrames(
        frames: List<CapturedMediaFrame>,
        includeContainerHeader: Boolean
    ): ByteArray {
        val audioTrack = tracks.firstOrNull { it.kind == CapturedTrackKind.AUDIO }
        val videoTrack = tracks.firstOrNull { it.kind == CapturedTrackKind.VIDEO }
        if (MediaStreamRecorderEncoder.isWavMimeType(mimeType)) {
            val pcmChunks = frames.mapNotNull { f ->
                if (f.kind == CapturedTrackKind.AUDIO) f.pcmLittleEndianBytes() else null
            }
            val totalSize = pcmChunks.sumOf { it.size }
            val merged = ByteArray(totalSize)
            var pos = 0
            for (c in pcmChunks) {
                c.copyInto(merged, pos)
                pos += c.size
            }
            val sr = frames.firstOrNull { it.kind == CapturedTrackKind.AUDIO }?.sampleRate
                ?: audioTrack?.sampleRate
                ?: 44100
            val ch = frames.firstOrNull { it.kind == CapturedTrackKind.AUDIO }?.channelCount
                ?: audioTrack?.channelCount
                ?: 1
            return if (includeContainerHeader) {
                MediaStreamRecorderEncoder.encodeWavFromPcmBytes(merged, sr, ch)
            } else {
                merged
            }
        }

        if (includeContainerHeader) {
            return MediaStreamRecorderEncoder.encodeWebm(
                frames = frames,
                mimeType = mimeType,
                hasAudioTrack = audioTrack != null,
                hasVideoTrack = videoTrack != null,
                fallbackSampleRate = audioTrack?.sampleRate ?: 48000,
                fallbackChannels = audioTrack?.channelCount ?: 1,
                fallbackWidth = videoTrack?.width?.takeIf { it > 0 } ?: 640,
                fallbackHeight = videoTrack?.height?.takeIf { it > 0 } ?: 480
            )
        }

        val baseTs = frames.minOfOrNull { it.timestampUs / 1000L } ?: 0L
        val blocks = frames.map { f ->
            val trackNum = when {
                f.kind == CapturedTrackKind.VIDEO -> 1
                videoTrack != null -> 2
                else -> 1
            }
            val payload = when (f.kind) {
                CapturedTrackKind.AUDIO -> f.pcmLittleEndianBytes().takeIf { it.isNotEmpty() } ?: ByteArray(4)
                CapturedTrackKind.VIDEO -> f.rgbaBytes?.takeIf { it.isNotEmpty() } ?: ByteArray(4)
            }
            MediaStreamRecorderEncoder.WebmBlock(
                trackNumber = trackNum,
                relativeTimestampMs = ((f.timestampUs / 1000L) - baseTs).toInt().coerceIn(0, 32767),
                payload = payload,
                keyframe = true
            )
        }
        return MediaStreamRecorderEncoder.encodeWebmCluster(
            clusterTimestampMs = baseTs,
            blocks = blocks
        )
    }
}
