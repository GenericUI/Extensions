@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class,
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.coroutines.DelicateCoroutinesApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class
)

package com.nexustools.genericui.ext.media.desktop.libvlc

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import platform.posix.memcpy
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.incrementAndFetch

private val catchLogger = NullLogger("genericui:media")

/**
 * Shared desktop [AudioPlayerNativeImpl] backed directly by native `libvlc` ([LibVlcBindings])
 * using serial off-main command execution and event-driven `libvlc_event_attach` updates,
 * shared by `:extensions:media:desktop:kde`, `:extensions:media:desktop:gtk`,
 * `:extensions:media:desktop:windows`, and `:extensions:media:desktop:macos`.
 */
internal open class DesktopLibVlcAudioPlayerImpl : AudioPlayerNativeImpl {

    private val commandDispatcher = newSingleThreadContext("LibVlcAudioPlayer")
    private val commandScope = CoroutineScope(commandDispatcher + SupervisorJob())
    private val sessionGeneration = AtomicLong(0L)
    @Volatile
    private var workerArmedGeneration: Long = 0L
    private val resourceResolveGeneration = AtomicLong(0L)
    private val disposedFlag = AtomicInt(0)

    internal fun armedGenerationForTest(): Long = workerArmedGeneration
    internal fun sessionGenerationForTest(): Long = sessionGeneration.load()
    internal fun flushCommandQueueForTest() {
        val done = CompletableDeferred<Unit>()
        commandScope.launch { done.complete(Unit) }
        runBlocking { withTimeoutOrNull(3_000L) { done.await() } }
    }
    internal fun blockWorkerForTest(gate: CompletableDeferred<Unit>): CompletableDeferred<Unit> {
        val entered = CompletableDeferred<Unit>()
        commandScope.launch {
            entered.complete(Unit)
            gate.await()
        }
        return entered
    }

    private var initializedVlcInstance: COpaquePointer? = null
    private var initializedVlcMediaPlayer: COpaquePointer? = null
    private var workerEventManager: COpaquePointer? = null
    private var analyzerVlcMediaPlayer: COpaquePointer? = null
    private var currentAnalyzerVlcMedia: COpaquePointer? = null
    private var analyzerLoadedUrl: String = ""
    private var selfStableRef: StableRef<DesktopLibVlcAudioPlayerImpl>? = null
    private var workerActiveReadableBridge: NativeVlcReadableBridge? = null
    @Volatile
    private var pendingReadableBridge: NativeVlcReadableBridge? = null
    @Volatile
    private var callbackStreamActiveFlag: Boolean = false

    protected val vlcInstance: COpaquePointer?
        get() = initializedVlcInstance

    protected val vlcMediaPlayer: COpaquePointer?
        get() = initializedVlcMediaPlayer

    protected var currentVlcMedia: COpaquePointer? = null

    @Volatile
    private var currentSourceUrl: String = ""
    @Volatile
    private var currentSecState: Double = 0.0
    @Volatile
    private var durationSecState: Double = 0.0
    @Volatile
    private var durationSecOverride: Double? = null
    @Volatile
    private var playingIntent: Boolean = false
    @Volatile
    private var stoppedIntent: Boolean = false
    @Volatile
    private var workerHttpMediaSource: VlcHttpMediaSource? = null
    @Volatile
    private var workerResumeOnReconnect: Boolean = false
    @Volatile
    private var workerNeedsReopenOnResume: Boolean = false
    @Volatile
    private var volumeLevel: Float = 1.0f
    @Volatile
    private var keepScreenOnState: Boolean = true
    override val isDisposed: Boolean
        get() = disposedFlag.load() != 0

    private var lastAppliedAudioOutputModule: String = ""
    private var lastAppliedAudioDeviceId: String = ""
    @Volatile
    private var attachedAnalyzer: AudioAnalyzer? = null

    @Volatile private var onTimeUpdateListener: ((Double) -> Unit)? = null
    @Volatile private var onDurationChangedListener: ((Double) -> Unit)? = null
    @Volatile private var onBufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    @Volatile private var onEndedListener: (() -> Unit)? = null
    @Volatile private var onErrorListener: ((String) -> Unit)? = null
    @Volatile private var onPlayingStateChangedListener: ((Boolean) -> Unit)? = null
    private val lastEmittedPlayingState = AtomicInt(0)

    private fun emitPlayingStateIfChanged(playing: Boolean) {
        val next = if (playing) 1 else 0
        if (lastEmittedPlayingState.exchange(next) != next) {
            onPlayingStateChangedListener?.invoke(playing)
        }
    }
    @Volatile private var onMediaReadyListener: (() -> Unit)? = null
    @Volatile private var mediaReady: Boolean = false

    private val attachedEventTypes = intArrayOf(
        LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING,
        LibVlcBindings.EVENT_MEDIA_PLAYER_PLAYING,
        LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_ENCOUNTERED_ERROR,
        LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED,
        LibVlcBindings.EVENT_MEDIA_PLAYER_LENGTH_CHANGED
    )

    init {
        DesktopVlcMediaExtensionProvider.registerAudioPlayer(this)
    }

    private fun enqueueCommand(
        expectedGen: Long = sessionGeneration.load(),
        block: () -> Unit
    ): Job = commandScope.launch {
        if (disposedFlag.load() != 0 || expectedGen != sessionGeneration.load()) return@launch
        block()
    }

    private fun dispatchLogic(
        expectedGen: Long = sessionGeneration.load(),
        block: () -> Unit
    ) {
        if (disposedFlag.load() != 0 || expectedGen != sessionGeneration.load()) return
        GenericUiThreading.runOnLogic {
            if (disposedFlag.load() == 0 && expectedGen == sessionGeneration.load()) {
                block()
            }
        }
    }

    private fun ensureWorkerStableRef(): COpaquePointer {
        val existing = selfStableRef ?: StableRef.create(this).also { selfStableRef = it }
        return existing.asCPointer()
    }

    private fun ensureVlcPlayerOnWorker(config: VlcConfiguration): COpaquePointer? {
        if (!LibVlcBindings.isAvailable) return null
        initializedVlcMediaPlayer?.let { return it }
        val args = VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf("--no-video", "--quiet"),
            config = config,
            includeVideoOptions = false,
            allowWindowVoutFlag = false
        )
        val inst = LibVlcBindings.libvlc_new(args) ?: return null
        val player = LibVlcBindings.libvlc_media_player_new(inst)
        if (player == null) {
            LibVlcBindings.libvlc_release(inst)
            return null
        }
        initializedVlcInstance = inst
        initializedVlcMediaPlayer = player
        attachEventsOnWorker(player)
        LibVlcBindings.libvlc_audio_set_volume(player, (volumeLevel * 100f).toInt())
        applyAudioConfigurationOnWorker(player, config)
        return player
    }

    private fun attachEventsOnWorker(player: COpaquePointer) {
        detachEventsOnWorker()
        val em = LibVlcBindings.libvlc_media_player_event_manager(player) ?: return
        val opaque = ensureWorkerStableRef()
        val cb = vlcAudioPlayerEventCallback.reinterpret<ByteVar>()
        for (eventType in attachedEventTypes) {
            LibVlcBindings.libvlc_event_attach(em, eventType, cb, opaque)
        }
        workerEventManager = em
    }

    private fun detachEventsOnWorker() {
        val em = workerEventManager ?: return
        workerEventManager = null
        val opaque = selfStableRef?.asCPointer() ?: return
        val cb = vlcAudioPlayerEventCallback.reinterpret<ByteVar>()
        for (eventType in attachedEventTypes) {
            LibVlcBindings.libvlc_event_detach(em, eventType, cb, opaque)
        }
    }

    internal fun onRawVlcEvent(eventPtr: COpaquePointer?) {
        if (eventPtr == null || disposedFlag.load() != 0) return
        val armedGen = workerArmedGeneration
        if (armedGen == 0L || armedGen != sessionGeneration.load()) return
        val type = LibVlcBindings.readEventType(eventPtr)
        val cache = if (type == LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING) {
            LibVlcBindings.readEventBufferingCache(eventPtr)
        } else {
            100f
        }
        val longArg = when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED -> LibVlcBindings.readEventTimeChangedMs(eventPtr)
            LibVlcBindings.EVENT_MEDIA_PLAYER_LENGTH_CHANGED -> LibVlcBindings.readEventLengthChangedMs(eventPtr)
            else -> -1L
        }
        commandScope.launch {
            if (disposedFlag.load() != 0 || armedGen != sessionGeneration.load() || armedGen != workerArmedGeneration) return@launch
            handleVlcEventOnWorker(armedGen, type, cache, longArg)
        }
    }

    private fun handleVlcEventOnWorker(gen: Long, type: Int, cachePercent: Float, longArg: Long) {
        when (type) {
            LibVlcBindings.EVENT_MEDIA_PLAYER_BUFFERING -> {
                val dur = durationSecOverride ?: durationSecState
                if (dur > 0.0) {
                    val endSec = dur * (cachePercent.coerceIn(0f, 100f) / 100.0)
                    dispatchLogic(gen) { onBufferedRangesChangedListener?.invoke(listOf(0.0 to endSec)) }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_PLAYING -> {
                val becameReady = !mediaReady
                mediaReady = true
                val emitPlaying = playingIntent
                dispatchLogic(gen) {
                    if (becameReady) {
                        onMediaReadyListener?.invoke()
                    }
                    if (emitPlaying) {
                        emitPlayingStateIfChanged(true)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_PAUSED,
            LibVlcBindings.EVENT_MEDIA_PLAYER_STOPPED -> {
                val emitPaused = !playingIntent
                if (emitPaused) {
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_TIME_CHANGED -> {
                if (longArg >= 0L && !(stoppedIntent && !playingIntent)) {
                    val sec = longArg / 1000.0
                    currentSecState = sec
                    dispatchLogic(gen) { onTimeUpdateListener?.invoke(sec) }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_LENGTH_CHANGED -> {
                if (longArg > 0L) {
                    val durSec = longArg / 1000.0
                    durationSecState = durSec
                    if (durationSecOverride == null) {
                        dispatchLogic(gen) { onDurationChangedListener?.invoke(durSec) }
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_END_REACHED -> {
                val httpFailed = workerHttpMediaSource?.failedWithError == true ||
                    workerHttpMediaSource?.eofTruncated == true
                val isRemote = VlcPlatformCapabilities.isRemoteUrl(currentSourceUrl)
                if (!playingIntent && !stoppedIntent && isRemote) {
                    workerNeedsReopenOnResume = true
                } else if (httpFailed && !stoppedIntent && isRemote) {
                    workerResumeOnReconnect = true
                    playingIntent = false
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                        onErrorListener?.invoke("HTTP audio stream truncated before end of media")
                    }
                } else {
                    workerResumeOnReconnect = false
                    playingIntent = false
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                        onEndedListener?.invoke()
                    }
                }
            }
            LibVlcBindings.EVENT_MEDIA_PLAYER_ENCOUNTERED_ERROR -> {
                val wasPlaying = playingIntent
                val isRemote = VlcPlatformCapabilities.isRemoteUrl(currentSourceUrl)
                if (!wasPlaying && !stoppedIntent && isRemote) {
                    workerNeedsReopenOnResume = true
                } else {
                    workerResumeOnReconnect = wasPlaying && !stoppedIntent && isRemote
                    playingIntent = false
                    val err = LibVlcBindings.libvlc_errmsg() ?: "libvlc audio playback error"
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                        onErrorListener?.invoke(err)
                    }
                }
            }
        }
    }

    private fun applyAudioConfigurationOnWorker(player: COpaquePointer, config: VlcConfiguration) {
        val (nextModule, nextDeviceId) = LibVlcBindings.applyAudioConfiguration(
            player = player,
            config = config,
            previousModule = lastAppliedAudioOutputModule,
            previousDeviceId = lastAppliedAudioDeviceId
        )
        lastAppliedAudioOutputModule = nextModule
        lastAppliedAudioDeviceId = nextDeviceId
    }

    internal fun applyVlcConfiguration(config: VlcConfiguration) {
        if (disposedFlag.load() != 0) return
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            val player = initializedVlcMediaPlayer ?: return@enqueueCommand
            applyAudioConfigurationOnWorker(player, config)
        }
    }

    private fun ensureAnalyzerVlcPlayerOnWorker(): COpaquePointer? {
        val inst = initializedVlcInstance ?: return null
        analyzerVlcMediaPlayer?.let { return it }
        val tapPlayer = LibVlcBindings.libvlc_media_player_new(inst) ?: return null
        val opaque = ensureWorkerStableRef()
        LibVlcBindings.libvlc_audio_set_callbacks(
            player = tapPlayer,
            playCb = vlcAudioPlayCallback.reinterpret(),
            opaque = opaque
        )
        LibVlcBindings.libvlc_audio_set_format(tapPlayer, "S16N", 44100, 2)
        analyzerVlcMediaPlayer = tapPlayer
        return tapPlayer
    }

    private fun syncAnalyzerMediaOnWorker(url: String, seekOffsetSeconds: Double) {
        if (attachedAnalyzer == null || callbackStreamActiveFlag || url.isBlank()) return
        val tapPlayer = ensureAnalyzerVlcPlayerOnWorker() ?: return
        val inst = initializedVlcInstance ?: return
        LibVlcBindings.libvlc_media_release(currentAnalyzerVlcMedia)
        val media = if (url.contains("://")) {
            LibVlcBindings.libvlc_media_new_location(inst, url)
        } else {
            LibVlcBindings.libvlc_media_new_path(inst, url)
        }
        LibVlcBindings.libvlc_media_add_option(media, ":no-video")
        if (seekOffsetSeconds > 0.0) {
            LibVlcBindings.libvlc_media_add_option(media, ":start-time=$seekOffsetSeconds")
        }
        currentAnalyzerVlcMedia = media
        analyzerLoadedUrl = url
        LibVlcBindings.libvlc_media_player_set_media(tapPlayer, media)
    }

    internal fun onVlcAudioSamples(samples: COpaquePointer, frameCount: Int) {
        if (disposedFlag.load() != 0) return
        val analyzer = attachedAnalyzer ?: return
        val byteCount = (frameCount * 4).coerceIn(0, 65536)
        if (byteCount <= 0) return
        val pcmBytes = ByteArray(byteCount)
        pcmBytes.usePinned { pinned ->
            memcpy(pinned.addressOf(0), samples, byteCount.toULong())
        }
        analyzer.pushPcmS16Le(
            bytes = pcmBytes,
            byteCount = byteCount,
            channels = 2,
            volumeScale = volumeLevel.coerceIn(0f, 2f)
        )
    }

    private fun discardPendingBridge() {
        val stale = pendingReadableBridge ?: return
        pendingReadableBridge = null
        stale.markClosing()
        stale.dispose()
    }

    private fun releaseActiveReadableBridgeOnWorker(player: COpaquePointer? = initializedVlcMediaPlayer) {
        val bridge = workerActiveReadableBridge
        if (bridge != null) {
            bridge.markClosing()
            if (player != null && LibVlcBindings.isAvailable) {
                workerArmedGeneration = 0L
                LibVlcBindings.libvlc_media_player_stop(player)
                LibVlcBindings.libvlc_media_player_set_media(player, null)
            }
            LibVlcBindings.libvlc_media_release(currentVlcMedia)
            currentVlcMedia = null
            workerActiveReadableBridge = null
            bridge.dispose()
        }
    }

    private fun isDirectFileUrlOrPath(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("file://", ignoreCase = true)) return true
        if (trimmed.startsWith("/") && !trimmed.startsWith("//")) return true
        if (trimmed.length >= 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) return true
        return false
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        if (disposedFlag.load() != 0) return
        resourceResolveGeneration.incrementAndFetch()
        val gen = sessionGeneration.incrementAndFetch()
        discardPendingBridge()
        callbackStreamActiveFlag = false

        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        val initialSeek = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        currentSourceUrl = effectiveUrl
        currentSecState = initialSeek
        durationSecOverride = effectiveOptions.durationOverrideSeconds
        durationSecState = effectiveOptions.durationOverrideSeconds ?: 0.0
        playingIntent = false
        stoppedIntent = false
        mediaReady = effectiveUrl.isNotBlank() || (url.isNotBlank() && resolved.resolvedUrl == null)

        effectiveOptions.durationOverrideSeconds?.let { dur ->
            onDurationChangedListener?.invoke(dur)
        }

        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (effectiveOptions.timelineOriginIsSeekOffset) 0.0 else initialSeek
        val hasAnalyzer = attachedAnalyzer != null
        enqueueCommand(gen) {
            releaseActiveReadableBridgeOnWorker(initializedVlcMediaPlayer)
            if (effectiveUrl.isBlank()) {
                workerArmedGeneration = 0L
                initializedVlcMediaPlayer?.let {
                    LibVlcBindings.libvlc_media_player_stop(it)
                    LibVlcBindings.libvlc_media_player_set_media(it, null)
                }
                LibVlcBindings.libvlc_media_release(currentVlcMedia)
                currentVlcMedia = null
                analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
                return@enqueueCommand
            }
            val player = ensureVlcPlayerOnWorker(config) ?: return@enqueueCommand
            LibVlcBindings.libvlc_media_release(currentVlcMedia)
            currentVlcMedia = null
            val inst = initializedVlcInstance ?: return@enqueueCommand
            val prevHttp = workerHttpMediaSource
            if (prevHttp != null) {
                prevHttp.markClosing()
                initializedVlcMediaPlayer?.let {
                    LibVlcBindings.libvlc_media_player_stop(it)
                    LibVlcBindings.libvlc_media_player_set_media(it, null)
                }
                LibVlcBindings.libvlc_media_release(currentVlcMedia)
                currentVlcMedia = null
                workerHttpMediaSource = null
                prevHttp.dispose()
            }
            val httpSource = if (VlcHttpMediaSource.shouldUseCallbackMedia(effectiveUrl)) {
                VlcHttpMediaSource.create(effectiveUrl)
            } else {
                null
            }
            val httpMedia = httpSource?.createVlcMedia(inst)
            val media = if (httpMedia != null) {
                workerHttpMediaSource = httpSource
                httpMedia
            } else {
                httpSource?.dispose()
                if (effectiveUrl.contains("://")) {
                    LibVlcBindings.libvlc_media_new_location(inst, effectiveUrl)
                } else {
                    LibVlcBindings.libvlc_media_new_path(inst, effectiveUrl)
                }
            }
            for (option in VlcPlatformCapabilities.buildMediaOptions(
                config = config,
                seekOffsetSeconds = vlcSeek,
                includeVideoOptions = false,
                allowWindowVoutOption = false,
                includeHttpReconnect = VlcPlatformCapabilities.isRemoteUrl(effectiveUrl)
            )) {
                LibVlcBindings.libvlc_media_add_option(media, option)
            }
            currentVlcMedia = media
            applyAudioConfigurationOnWorker(player, config)
            LibVlcBindings.libvlc_media_player_set_media(player, media)
            if (media != null) {
                workerArmedGeneration = gen
            }
            if (hasAnalyzer) {
                syncAnalyzerMediaOnWorker(effectiveUrl, vlcSeek)
            }
        }
        if (mediaReady) {
            onMediaReadyListener?.invoke()
        }
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        if (disposedFlag.load() != 0) return
        val resolvedUrl = ResourceResolver.getUrl(resId)
        if (isDirectFileUrlOrPath(resolvedUrl)) {
            setSource(resolvedUrl, options)
            return
        }
        val sourceLabel = resolvedUrl.ifBlank { "genericui-res://${resId.canonicalRelativePath}" }
        val embeddedBytes = if (resId.type.isReadable) ResourceResolver.getBytes(resId) else null
        if (embeddedBytes != null) {
            if (!LibVlcBindings.isAvailable) {
                resourceResolveGeneration.incrementAndFetch()
                val gen = sessionGeneration.incrementAndFetch()
                discardPendingBridge()
                callbackStreamActiveFlag = false
                currentSourceUrl = sourceLabel
                currentSecState = options.seekOffsetSeconds.coerceAtLeast(0.0)
                durationSecOverride = options.durationOverrideSeconds
                durationSecState = options.durationOverrideSeconds ?: 0.0
                playingIntent = false
                stoppedIntent = false
                mediaReady = true
                enqueueCommand(gen) {
                    releaseActiveReadableBridgeOnWorker(initializedVlcMediaPlayer)
                }
                options.durationOverrideSeconds?.let { onDurationChangedListener?.invoke(it) }
                onMediaReadyListener?.invoke()
                return
            }
            openBridgeMedia(NativeVlcReadableBridge.fromBytes(embeddedBytes), options)
            return
        }
        val resolveGen = resourceResolveGeneration.incrementAndFetch()
        GenericUiThreading.runOnLogicAsync {
            if (disposedFlag.load() != 0 || resolveGen != resourceResolveGeneration.load()) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (disposedFlag.load() != 0 || resolveGen != resourceResolveGeneration.load()) {
                    try { readable.close() } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else if (resolvedUrl.isNotBlank()) {
                setSource(resolvedUrl, options)
            } else {
                onErrorListener?.invoke("Resource audio unavailable: ${resId.canonicalRelativePath}")
            }
        }
    }

    override fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        if (disposedFlag.load() != 0) {
            try { readable.close() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
            return
        }
        if (!LibVlcBindings.isAvailable) {
            resourceResolveGeneration.incrementAndFetch()
            val gen = sessionGeneration.incrementAndFetch()
            discardPendingBridge()
            callbackStreamActiveFlag = false
            currentSourceUrl = "genericui-stream://knode/$gen"
            currentSecState = options.seekOffsetSeconds.coerceAtLeast(0.0)
            durationSecOverride = options.durationOverrideSeconds
            durationSecState = options.durationOverrideSeconds ?: 0.0
            playingIntent = false
            stoppedIntent = false
            try { readable.close() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
            enqueueCommand(gen) {
                releaseActiveReadableBridgeOnWorker(initializedVlcMediaPlayer)
            }
            options.durationOverrideSeconds?.let { onDurationChangedListener?.invoke(it) }
            mediaReady = true
            onMediaReadyListener?.invoke()
            return
        }
        val bridge = NativeVlcReadableBridge.fromReadable(readable, contentLength)
        openBridgeMedia(bridge, options)
    }

    private fun openBridgeMedia(bridge: NativeVlcReadableBridge, options: MediaSourceOptions) {
        resourceResolveGeneration.incrementAndFetch()
        val gen = sessionGeneration.incrementAndFetch()
        discardPendingBridge()
        pendingReadableBridge = bridge
        callbackStreamActiveFlag = true

        val effectiveSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        currentSourceUrl = bridge.syntheticUrl
        currentSecState = effectiveSeek
        durationSecOverride = options.durationOverrideSeconds
        durationSecState = options.durationOverrideSeconds ?: 0.0
        playingIntent = false
        stoppedIntent = false
        mediaReady = true
        options.durationOverrideSeconds?.let { dur ->
            onDurationChangedListener?.invoke(dur)
        }

        val config = MediaExtension.vlcConfiguration
        val vlcSeek = if (options.timelineOriginIsSeekOffset || !bridge.isSeekable) 0.0 else effectiveSeek
        enqueueCommand(gen) {
            releaseActiveReadableBridgeOnWorker(initializedVlcMediaPlayer)
            analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            if (pendingReadableBridge !== bridge) {
                bridge.markClosing()
                bridge.dispose()
                return@enqueueCommand
            }
            pendingReadableBridge = null
            val player = ensureVlcPlayerOnWorker(config)
            val inst = initializedVlcInstance
            if (player == null || inst == null) {
                bridge.markClosing()
                bridge.dispose()
                return@enqueueCommand
            }
            workerActiveReadableBridge = bridge
            val media = bridge.createVlcMedia(inst)
            for (option in VlcPlatformCapabilities.buildMediaOptions(
                config = config,
                seekOffsetSeconds = vlcSeek,
                includeVideoOptions = false,
                allowWindowVoutOption = false,
                includeHttpReconnect = false
            )) {
                LibVlcBindings.libvlc_media_add_option(media, option)
            }
            currentVlcMedia = media
            applyAudioConfigurationOnWorker(player, config)
            LibVlcBindings.libvlc_media_player_set_media(player, media)
            if (media != null) {
                workerArmedGeneration = gen
            }
        }
        onMediaReadyListener?.invoke()
    }

    override fun play() {
        if (disposedFlag.load() != 0) return
        val wasPlaying = playingIntent
        stoppedIntent = false
        playingIntent = true
        if (!wasPlaying) {
            emitPlayingStateIfChanged(true)
        }

        val url = currentSourceUrl
        if (url.isBlank()) return
        val gen = sessionGeneration.load()
        val config = MediaExtension.vlcConfiguration
        val hasAnalyzer = attachedAnalyzer != null
        val isCallback = callbackStreamActiveFlag
        val resumeOffset = currentSecState.coerceAtLeast(0.0)

        enqueueCommand(gen) {
            val player = initializedVlcMediaPlayer ?: ensureVlcPlayerOnWorker(config)
            if (player != null) {
                if (currentVlcMedia != null) {
                    workerArmedGeneration = gen
                }
                val res = LibVlcBindings.libvlc_media_player_play(player)
                if (res < 0 && LibVlcBindings.isAvailable) {
                    playingIntent = false
                    val err = LibVlcBindings.libvlc_errmsg() ?: "libvlc_media_player_play failed"
                    dispatchLogic(gen) {
                        emitPlayingStateIfChanged(false)
                        onErrorListener?.invoke(err)
                    }
                    return@enqueueCommand
                }
            }
            if (hasAnalyzer && !isCallback) {
                if (analyzerLoadedUrl != url || analyzerVlcMediaPlayer == null) {
                    syncAnalyzerMediaOnWorker(url, resumeOffset)
                }
                analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_play(it) }
            }
        }
    }

    override fun pause() {
        if (disposedFlag.load() != 0) return
        val wasPlaying = playingIntent
        playingIntent = false
        if (wasPlaying) {
            emitPlayingStateIfChanged(false)
        }
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            initializedVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_set_pause(it, 1) }
            analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_set_pause(it, 1) }
        }
    }

    override fun stop() {
        if (disposedFlag.load() != 0) return
        val wasPlaying = playingIntent
        playingIntent = false
        stoppedIntent = true
        currentSecState = 0.0
        if (wasPlaying) {
            emitPlayingStateIfChanged(false)
        }
        val gen = sessionGeneration.load()
        enqueueCommand(gen) {
            workerArmedGeneration = 0L
            initializedVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            if (stoppedIntent && !playingIntent) {
                currentSecState = 0.0
            }
        }
    }

    override fun seekTo(seconds: Double) {
        if (disposedFlag.load() != 0) return
        val clamped = seconds.coerceAtLeast(0.0)
        stoppedIntent = false
        currentSecState = clamped
        onTimeUpdateListener?.invoke(clamped)
        val gen = sessionGeneration.load()
        val targetMs = (clamped * 1000.0).toLong()
        enqueueCommand(gen) {
            initializedVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_set_time(it, targetMs) }
            analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_set_time(it, targetMs) }
        }
    }

    override fun getCurrentTimeSeconds(): Double = currentSecState

    override fun getDurationSeconds(): Double = durationSecOverride ?: durationSecState

    override fun isPlaying(): Boolean = disposedFlag.load() == 0 && playingIntent

    override fun setVolume(volume: Float) {
        volumeLevel = volume.coerceIn(0f, 2f)
        val gen = sessionGeneration.load()
        val pct = (volumeLevel * 100f).toInt()
        enqueueCommand(gen) {
            initializedVlcMediaPlayer?.let { LibVlcBindings.libvlc_audio_set_volume(it, pct) }
        }
    }

    override fun getVolume(): Float = volumeLevel

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        val gen = sessionGeneration.load()
        val url = currentSourceUrl
        val offset = currentSecState.coerceAtLeast(0.0)
        val shouldPlay = isPlaying()
        val isCallback = callbackStreamActiveFlag
        enqueueCommand(gen) {
            if (analyzer != null) {
                if (!isCallback && url.isNotBlank()) {
                    syncAnalyzerMediaOnWorker(url, offset)
                    if (shouldPlay) {
                        analyzerVlcMediaPlayer?.let { tapPlayer ->
                            LibVlcBindings.libvlc_media_player_play(tapPlayer)
                            if (offset > 0.0) {
                                LibVlcBindings.libvlc_media_player_set_time(tapPlayer, (offset * 1000.0).toLong())
                            }
                        }
                    }
                }
            } else {
                analyzerVlcMediaPlayer?.let { LibVlcBindings.libvlc_media_player_stop(it) }
            }
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChangedListener = listener
    }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedListener = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorListener = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedListener = listener }
    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
    }
    override fun isKeepScreenOn(): Boolean = keepScreenOnState
    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReadyListener = listener
        if (mediaReady) listener?.invoke()
    }
    override fun isMediaReady(): Boolean = mediaReady

    override fun dispose() {
        if (!disposedFlag.compareAndSet(0, 1)) return
        resourceResolveGeneration.incrementAndFetch()
        sessionGeneration.incrementAndFetch()
        DesktopVlcMediaExtensionProvider.unregisterAudioPlayer(this)
        playingIntent = false
        discardPendingBridge()

        onTimeUpdateListener = null
        onDurationChangedListener = null
        onBufferedRangesChangedListener = null
        onEndedListener = null
        onErrorListener = null
        onPlayingStateChangedListener = null
        lastEmittedPlayingState.store(0)
        onMediaReadyListener = null
        attachedAnalyzer = null

        val cleanupJob = commandScope.launch {
            workerArmedGeneration = 0L
            detachEventsOnWorker()
            analyzerVlcMediaPlayer?.let { tapPlayer ->
                LibVlcBindings.libvlc_media_player_stop(tapPlayer)
                LibVlcBindings.libvlc_audio_set_callbacks(tapPlayer, null)
                LibVlcBindings.libvlc_media_player_release(tapPlayer)
            }
            analyzerVlcMediaPlayer = null
            LibVlcBindings.libvlc_media_release(currentAnalyzerVlcMedia)
            currentAnalyzerVlcMedia = null

            releaseActiveReadableBridgeOnWorker(initializedVlcMediaPlayer)
            LibVlcBindings.libvlc_media_player_release(initializedVlcMediaPlayer)
            initializedVlcMediaPlayer = null
            LibVlcBindings.libvlc_release(initializedVlcInstance)
            initializedVlcInstance = null

            selfStableRef?.dispose()
            selfStableRef = null
        }

        if (isAppleMainThread()) {
            cleanupJob.invokeOnCompletion {
                commandScope.cancel()
                commandDispatcher.close()
            }
        } else {
            runBlocking {
                withTimeoutOrNull(3_000L) {
                    cleanupJob.join()
                }
            }
            commandScope.cancel()
            commandDispatcher.close()
        }
    }
}

private val vlcAudioPlayerEventCallback = staticCFunction { event: COpaquePointer?, opaque: COpaquePointer? ->
    opaque?.asStableRef<DesktopLibVlcAudioPlayerImpl>()?.get()?.onRawVlcEvent(event)
    Unit
}

private val vlcAudioPlayCallback = staticCFunction { opaque: COpaquePointer?, samples: COpaquePointer?, count: UInt, _: Long ->
    val impl = opaque?.asStableRef<DesktopLibVlcAudioPlayerImpl>()?.get()
    if (impl != null && samples != null && count > 0u) {
        impl.onVlcAudioSamples(samples, count.toInt())
    }
    Unit
}
