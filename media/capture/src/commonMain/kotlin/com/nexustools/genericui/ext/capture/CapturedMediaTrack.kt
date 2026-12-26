package com.nexustools.genericui.ext.capture

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.knode.runtime.KNodePlatformLock

private val catchLogger = NullLogger("genericui:capture")

/**
 * Represents an active or ended captured audio or video media track (analogous to W3C
 * `MediaStreamTrack`), supporting mute/enable toggling, frame reading, cloning, and lifecycle stop.
 */
open class CapturedMediaTrack(
    val id: String,
    val kind: CapturedTrackKind,
    val label: String,
    val deviceId: String,
    val sampleRate: Int = 44100,
    val channelCount: Int = 1,
    val echoCancellation: Boolean = false,
    val noiseSuppression: Boolean = false,
    val autoGainControl: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Double = if (kind == CapturedTrackKind.VIDEO) 30.0 else 0.0,
    val facingMode: String? = null,
    val displaySurface: String? = null,
    initialState: CapturedTrackState = CapturedTrackState.LIVE,
    private val frameReader: (() -> CapturedMediaFrame?)? = null,
    private val onStopAction: (() -> Unit)? = null,
    private val cloneFactory: ((newTrackId: String) -> CapturedMediaTrack)? = null
) {
    private class CallbackDisposable(
        private val action: () -> Unit
    ) : Disposable {
        override var isDisposed: Boolean = false
            private set

        override fun dispose() {
            if (isDisposed) return
            isDisposed = true
            action()
        }
    }

    private val lock = KNodePlatformLock()
    private val frameListeners = ArrayList<(CapturedMediaFrame) -> Unit>()
    private val endedListeners = ArrayList<() -> Unit>()
    private val bufferedFrames = ArrayDeque<CapturedMediaFrame>()
    private var trackState: CapturedTrackState = initialState
    private var trackEnabled: Boolean = true
    private var trackMuted: Boolean = false
    private var cloneOrdinal: Int = 1

    val state: CapturedTrackState
        get() = lock.withLock { trackState }

    var enabled: Boolean
        get() = lock.withLock { trackEnabled }
        set(value) {
            lock.withLock { trackEnabled = value }
        }

    var muted: Boolean
        get() = lock.withLock { trackMuted }
        set(value) {
            lock.withLock { trackMuted = value }
        }

    /**
     * Pushes a captured [frame] into this track's queue and notifies registered frame listeners.
     */
    fun pushFrame(frame: CapturedMediaFrame) {
        val listenersSnapshot = lock.withLock {
            if (trackState != CapturedTrackState.LIVE) {
                return@withLock emptyList()
            }
            if (bufferedFrames.size >= MAX_BUFFERED_FRAMES) {
                bufferedFrames.removeFirst()
            }
            bufferedFrames.addLast(frame)
            frameListeners.toList()
        }
        for (listener in listenersSnapshot) {
            listener(frame)
        }
    }

    /**
     * Reads the next queued frame, or pulls a live frame from the backing source if the queue is
     * empty. Returns `null` when the track is ended or disabled.
     */
    fun readFrame(): CapturedMediaFrame? {
        val (isLive, isEnabled, isMuted, queued) = lock.withLock {
            val next = if (bufferedFrames.isNotEmpty()) bufferedFrames.removeFirst() else null
            ReadSnapshot(trackState == CapturedTrackState.LIVE, trackEnabled, trackMuted, next)
        }
        if (!isLive || !isEnabled) return null
        if (queued != null) {
            return if (isMuted) silenceOrBlankCopy(queued) else queued
        }
        return invokeFrameReader(isMuted)
    }

    /**
     * Pulls the next live frame directly from [frameReader] without draining [bufferedFrames]
     * populated by [pushFrame], preventing duplicate delivery when listeners are also attached.
     */
    internal fun pullLiveFrame(): CapturedMediaFrame? {
        val (isLive, isEnabled, isMuted) = lock.withLock {
            Triple(trackState == CapturedTrackState.LIVE, trackEnabled, trackMuted)
        }
        if (!isLive || !isEnabled) return null
        return invokeFrameReader(isMuted)
    }

    private fun invokeFrameReader(isMuted: Boolean): CapturedMediaFrame? {
        val pulled = try {
            frameReader?.invoke()
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            null
        } ?: return null
        return if (isMuted) silenceOrBlankCopy(pulled) else pulled
    }

    private data class ReadSnapshot(
        val live: Boolean,
        val enabled: Boolean,
        val muted: Boolean,
        val queued: CapturedMediaFrame?
    )

    private fun silenceOrBlankCopy(frame: CapturedMediaFrame): CapturedMediaFrame =
        when (frame.kind) {
            CapturedTrackKind.AUDIO -> frame.copy(
                pcm16Samples = ShortArray(frame.pcm16Samples?.size ?: 0)
            )
            CapturedTrackKind.VIDEO -> frame.copy(
                rgbaBytes = ByteArray(frame.rgbaBytes?.size ?: 0)
            )
        }

    fun addFrameListener(listener: (CapturedMediaFrame) -> Unit): Disposable {
        lock.withLock {
            if (listener !in frameListeners) {
                frameListeners.add(listener)
            }
        }
        return CallbackDisposable {
            lock.withLock { frameListeners.remove(listener) }
        }
    }

    fun addEndedListener(listener: () -> Unit): Disposable {
        val alreadyEnded = lock.withLock {
            if (trackState == CapturedTrackState.ENDED) {
                true
            } else {
                if (listener !in endedListeners) {
                    endedListeners.add(listener)
                }
                false
            }
        }
        if (alreadyEnded) {
            listener()
        }
        return CallbackDisposable {
            lock.withLock { endedListeners.remove(listener) }
        }
    }

    /**
     * Stops this track, transitions [state] to [CapturedTrackState.ENDED], invokes native cleanup,
     * and notifies ended listeners once.
     */
    open fun stop() {
        val listenersSnapshot = lock.withLock {
            if (trackState == CapturedTrackState.ENDED) {
                return@withLock null
            }
            trackState = CapturedTrackState.ENDED
            bufferedFrames.clear()
            endedListeners.toList().also { endedListeners.clear() }
        } ?: return
        try {
            onStopAction?.invoke()
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
        for (listener in listenersSnapshot) {
            listener()
        }
    }

    /**
     * Creates an independent clone of this track retaining its settings and capture source.
     */
    open fun clone(): CapturedMediaTrack {
        val newId = lock.withLock { "$id-clone-${cloneOrdinal++}" }
        val currentState = state
        val customClone = cloneFactory?.invoke(newId)
        if (customClone != null) {
            customClone.enabled = enabled
            customClone.muted = muted
            if (currentState == CapturedTrackState.ENDED && customClone.state != CapturedTrackState.ENDED) {
                customClone.stop()
            }
            return customClone
        }
        return CapturedMediaTrack(
            id = newId,
            kind = kind,
            label = label,
            deviceId = deviceId,
            sampleRate = sampleRate,
            channelCount = channelCount,
            echoCancellation = echoCancellation,
            noiseSuppression = noiseSuppression,
            autoGainControl = autoGainControl,
            width = width,
            height = height,
            frameRate = frameRate,
            facingMode = facingMode,
            displaySurface = displaySurface,
            initialState = currentState,
            frameReader = if (currentState == CapturedTrackState.LIVE) frameReader else null
        ).also {
            it.enabled = enabled
            it.muted = muted
        }
    }

    /**
     * Returns W3C `MediaTrackSettings` fields for this track.
     */
    fun getSettingsMap(): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        put("deviceId", deviceId)
        if (kind == CapturedTrackKind.AUDIO) {
            put("sampleRate", sampleRate)
            put("channelCount", channelCount)
            put("echoCancellation", echoCancellation)
            put("noiseSuppression", noiseSuppression)
            put("autoGainControl", autoGainControl)
        } else {
            if (width > 0) put("width", width)
            if (height > 0) put("height", height)
            if (frameRate > 0.0) put("frameRate", frameRate)
            if (facingMode != null) put("facingMode", facingMode)
            if (displaySurface != null) put("displaySurface", displaySurface)
        }
    }

    /**
     * Returns W3C `MediaTrackCapabilities` fields for this track.
     */
    fun getCapabilitiesMap(): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        put("deviceId", deviceId)
        if (kind == CapturedTrackKind.AUDIO) {
            put("sampleRate", mapOf("min" to 8000, "max" to maxOf(48000, sampleRate)))
            put("channelCount", mapOf("min" to 1, "max" to maxOf(2, channelCount)))
            put("echoCancellation", listOf(true, false))
            put("noiseSuppression", listOf(true, false))
            put("autoGainControl", listOf(true, false))
        } else {
            put("width", mapOf("min" to 1, "max" to maxOf(1920, width)))
            put("height", mapOf("min" to 1, "max" to maxOf(1080, height)))
            put("frameRate", mapOf("min" to 1.0, "max" to maxOf(60.0, frameRate)))
            if (facingMode != null) put("facingMode", listOf(facingMode))
        }
    }

    private companion object {
        const val MAX_BUFFERED_FRAMES: Int = 64
    }
}
