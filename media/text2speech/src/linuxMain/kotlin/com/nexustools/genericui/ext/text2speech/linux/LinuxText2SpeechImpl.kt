@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.linux

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import platform.posix.pthread_create
import platform.posix.pthread_detach
import platform.posix.pthread_tVar
import kotlin.math.roundToInt

/**
 * Linux implementation of [Text2SpeechNativeImpl] backed directly by `dlopen`/`dlsym`
 * native `libespeak-ng` / `libespeak` shared library bindings on a background worker thread.
 */
internal class LinuxText2SpeechImpl : Text2SpeechNativeImpl {

    private data class QueuedSpeech(
        val utteranceId: String,
        val text: String,
        val options: SpeechOptions
    )

    private val state = Text2SpeechStateSupport()
    private val queueLock = KNodePlatformLock()
    private val queue = ArrayDeque<QueuedSpeech>()
    private var workerRunning: Boolean = false
    private var activeUtteranceId: String? = null
    private var activeUtteranceText: String? = null
    private var activeCancelled: Boolean = false

    private val hasNativeLib: Boolean = LinuxEspeakNativeBindings.ensureInitialized()

    private val initialNativeRate: Int? = if (hasNativeLib) {
        LinuxEspeakNativeBindings.getDefaultParameter(LinuxEspeakNativeBindings.ESPEAK_RATE)
    } else {
        null
    }
    private val initialNativePitch: Int? = if (hasNativeLib) {
        LinuxEspeakNativeBindings.getDefaultParameter(LinuxEspeakNativeBindings.ESPEAK_PITCH)
    } else {
        null
    }
    private val initialNativeVolume: Int? = if (hasNativeLib) {
        LinuxEspeakNativeBindings.getDefaultParameter(LinuxEspeakNativeBindings.ESPEAK_VOLUME)
    } else {
        null
    }

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = hasNativeLib,
            backendId = "linux-espeak",
            supportsVoiceSelection = hasNativeLib,
            supportsLanguageSelection = hasNativeLib,
            supportsRate = hasNativeLib,
            supportsPitch = hasNativeLib,
            supportsVolume = hasNativeLib,
            supportsPauseResume = false,
            supportsQueueFlush = hasNativeLib,
            obeysSystemDefaults = true,
            unavailableReason = if (hasNativeLib) {
                null
            } else {
                "libespeak-ng / libespeak shared library is not installed."
            }
        )

    override val status: SpeechStatus
        get() = if (!hasNativeLib) SpeechStatus.UNSUPPORTED else state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    init {
        if (!hasNativeLib) {
            state.setStatus(SpeechStatus.UNSUPPORTED)
        }
    }

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureOperational()
        var cancelledItems: List<QueuedSpeech> = emptyList()
        var cancelActive = false
        var activeIdToCancel: String? = null
        var activeTextToCancel: String? = null
        var shouldSpawnWorker = false

        queueLock.withLock {
            if (state.isDisposed) return@withLock
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                if (queue.isNotEmpty()) {
                    cancelledItems = queue.toList()
                    queue.clear()
                }
                if (activeUtteranceId != null && !activeCancelled) {
                    activeCancelled = true
                    cancelActive = true
                    activeIdToCancel = activeUtteranceId
                    activeTextToCancel = activeUtteranceText
                }
            }
            queue.addLast(QueuedSpeech(utteranceId, text, options))
            if (!workerRunning) {
                workerRunning = true
                shouldSpawnWorker = true
            }
        }

        if (cancelActive) {
            LinuxEspeakNativeBindings.cancel()
            activeIdToCancel?.let { cid ->
                dispatchEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = cid,
                        text = activeTextToCancel,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
        for (item in cancelledItems) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
        if (shouldSpawnWorker) {
            spawnWorkerThread()
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureOperational()
        var removedPending: QueuedSpeech? = null
        var cancelActive = false
        var activeText: String? = null

        queueLock.withLock {
            val idx = queue.indexOfFirst { it.utteranceId == utteranceId }
            if (idx >= 0) {
                removedPending = queue.removeAt(idx)
            } else if (activeUtteranceId == utteranceId && !activeCancelled) {
                activeCancelled = true
                cancelActive = true
                activeText = activeUtteranceText
            }
        }

        removedPending?.let { removed ->
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = removed.utteranceId,
                    text = removed.text,
                    status = SpeechStatus.IDLE
                )
            )
            return
        }
        if (cancelActive) {
            LinuxEspeakNativeBindings.cancel()
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    text = activeText,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun pause() {
        ensureOperational()
        throw Text2SpeechUnsupportedException(
            capability = "text2speech.pause",
            backendName = "linux-espeak",
            message = "Pause/resume is not supported by libespeak native shared library."
        )
    }

    override fun resume() {
        ensureOperational()
        throw Text2SpeechUnsupportedException(
            capability = "text2speech.resume",
            backendName = "linux-espeak",
            message = "Pause/resume is not supported by libespeak native shared library."
        )
    }

    override fun stop() {
        ensureOperational()
        stopInternal()
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureOperational()
        return LinuxEspeakNativeBindings.listVoices()
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureOperational()
        val voices = listVoices()
        return voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureOperational()
        val defVoice = defaultVoice()
        return SpeechDefaultSettings(
            defaultVoiceId = defVoice?.id,
            defaultLanguageTag = defVoice?.languageTag,
            rate = 1.0f,
            pitch = 1.0f,
            volume = 1.0f
        )
    }

    override fun dispose() {
        if (state.isDisposed) return
        stopInternal()
        state.markDisposed()
    }

    private fun stopInternal() {
        var cleared: List<QueuedSpeech> = emptyList()
        var cancelActive = false
        var activeId: String? = null
        var activeText: String? = null

        queueLock.withLock {
            if (queue.isNotEmpty()) {
                cleared = queue.toList()
                queue.clear()
            }
            if (activeUtteranceId != null && !activeCancelled) {
                activeCancelled = true
                cancelActive = true
                activeId = activeUtteranceId
                activeText = activeUtteranceText
            }
        }

        if (cancelActive || hasNativeLib) {
            LinuxEspeakNativeBindings.cancel()
        }
        if (cancelActive) {
            activeId?.let { cid ->
                dispatchEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = cid,
                        text = activeText,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
        for (item in cleared) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    private fun spawnWorkerThread() {
        val ref = StableRef.create(this)
        val ok = memScoped {
            val tid = alloc<pthread_tVar>()
            val proc = staticCFunction<COpaquePointer?, COpaquePointer?> { arg ->
                val sRef = arg?.asStableRef<LinuxText2SpeechImpl>()
                val impl = sRef?.get()
                try {
                    impl?.runWorkerLoop()
                } finally {
                    sRef?.dispose()
                }
                null
            }
            val rc = pthread_create(tid.ptr, null, proc, ref.asCPointer())
            if (rc == 0) {
                pthread_detach(tid.value)
                true
            } else {
                false
            }
        }
        if (!ok) {
            ref.dispose()
            var failedItem: QueuedSpeech? = null
            queueLock.withLock {
                workerRunning = false
                failedItem = if (queue.isNotEmpty()) queue.removeFirst() else null
            }
            failedItem?.let { item ->
                dispatchEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = item.utteranceId,
                        text = item.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "pthread_create failed starting libespeak worker."
                    )
                )
            }
        }
    }

    private fun runWorkerLoop() {
        while (true) {
            val next = queueLock.withLock {
                if (state.isDisposed || queue.isEmpty()) {
                    workerRunning = false
                    null
                } else {
                    val item = queue.removeFirst()
                    activeUtteranceId = item.utteranceId
                    activeUtteranceText = item.text
                    activeCancelled = false
                    item
                }
            } ?: break

            speakWithNativeLibrary(next.utteranceId, next.text, next.options)

            queueLock.withLock {
                activeUtteranceId = null
                activeUtteranceText = null
                activeCancelled = false
            }
        }
    }

    private fun speakWithNativeLibrary(utteranceId: String, text: String, options: SpeechOptions) {
        val wasCancelledBeforeStart = queueLock.withLock { activeCancelled || state.isDisposed }
        if (wasCancelledBeforeStart) return

        val voiceTarget = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
            ?: options.languageTag?.trim()?.takeIf { it.isNotEmpty() }
            ?: LinuxEspeakNativeBindings.listVoices().let { voices ->
                (voices.firstOrNull { it.isDefault } ?: voices.firstOrNull())?.id
            }
        if (voiceTarget != null) {
            LinuxEspeakNativeBindings.setVoiceByName(voiceTarget)
        }
        val targetRate = options.rate?.let { (175f * it).roundToInt().coerceIn(80, 450) } ?: (initialNativeRate ?: 175)
        val targetPitch = options.pitch?.let { (50f * it).roundToInt().coerceIn(0, 99) } ?: (initialNativePitch ?: 50)
        val targetVolume = options.volume?.let { (100f * it).roundToInt().coerceIn(0, 200) } ?: (initialNativeVolume ?: 100)
        LinuxEspeakNativeBindings.setParameter(LinuxEspeakNativeBindings.ESPEAK_RATE, targetRate)
        LinuxEspeakNativeBindings.setParameter(LinuxEspeakNativeBindings.ESPEAK_PITCH, targetPitch)
        LinuxEspeakNativeBindings.setParameter(LinuxEspeakNativeBindings.ESPEAK_VOLUME, targetVolume)

        dispatchEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.STARTED,
                utteranceId = utteranceId,
                text = text,
                status = SpeechStatus.SPEAKING
            )
        )
        val ok = LinuxEspeakNativeBindings.synthUtf8(text) && LinuxEspeakNativeBindings.synchronize()
        val wasCancelled = queueLock.withLock { activeCancelled }
        if (wasCancelled) {
            return
        }
        if (ok) {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.COMPLETED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.IDLE
                )
            )
        } else {
            dispatchEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "libespeak synth failed."
                )
            )
        }
    }

    private fun dispatchEvent(event: Text2SpeechEvent) {
        GenericUiThreading.runOnLogic {
            state.emitNativeEvent(event)
        }
    }

    private fun ensureOperational() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException(
                message = "LinuxText2SpeechImpl has been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }
}
