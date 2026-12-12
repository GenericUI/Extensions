@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.windows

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
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import platform.windows.CloseHandle
import platform.windows.CreateEventW
import platform.windows.CreateThread
import platform.windows.DispatchMessageW
import platform.windows.HANDLE
import platform.windows.INFINITE
import platform.windows.MSG
import platform.windows.PM_REMOVE
import platform.windows.PeekMessageW
import platform.windows.SetEvent
import platform.windows.TranslateMessage
import platform.windows.WaitForSingleObject
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Windows native [Text2SpeechNativeImpl] backed by Win32 COM SAPI 5 (`ISpVoice`) running all COM
 * object creation, voice enumeration, synthesis, and polling on a dedicated STA COM worker thread.
 */
internal class WindowsText2SpeechImpl : Text2SpeechNativeImpl {

    private sealed interface StaCommand {
        data class Speak(val utteranceId: String, val text: String, val options: SpeechOptions) : StaCommand
        data class Cancel(val utteranceId: String) : StaCommand
        data object Pause : StaCommand
        data object Resume : StaCommand
        data class Stop(val doneEvent: HANDLE? = null) : StaCommand
        data object Shutdown : StaCommand
    }

    private data class ActiveStreamEntry(
        val streamNumber: UInt,
        val utteranceId: String,
        val text: String,
        var startedEmitted: Boolean = false
    )

    private val queueLock = KNodePlatformLock()
    private val state = Text2SpeechStateSupport()
    private val commandQueue = ArrayDeque<StaCommand>()

    private var wakeEventHandle: HANDLE? = null
    private var initDoneEventHandle: HANDLE? = null
    private var workerThreadHandle: HANDLE? = null
    private var workerSelfRef: StableRef<WindowsText2SpeechImpl>? = null
    private var workerStarted: Boolean = false
    private var shutdownRequested: Boolean = false

    private var sapiAvailable: Boolean = false
    private var unavailableReason: String? = null
    private var cachedVoices: List<SpeechVoice> = emptyList()
    private var cachedDefaultVoice: SpeechVoice? = null
    private var cachedDefaultSettings: SpeechDefaultSettings = SpeechDefaultSettings()

    // STA-thread-only COM state
    private var staVoicePtr: COpaquePointer? = null
    private var staDefaultVoiceTokenPtr: COpaquePointer? = null
    private var staDefaultVoiceId: String? = null
    private var staInitialRate: Int = 0
    private var staInitialVolume: Int = 100
    private var staVoiceRecords: List<SapiVoiceRecord> = emptyList()
    private var staPaused: Boolean = false
    private val staActiveStreams = ArrayList<ActiveStreamEntry>()

    // Last applied SAPI values for verification/diagnostics
    private var lastAppliedVoiceIdSnapshot: String? = null
    private var lastAppliedRateAdjustSnapshot: Int = 0
    private var lastAppliedVolumeSnapshot: Int = 100

    override val capabilities: Text2SpeechCapabilities
        get() = Text2SpeechCapabilities(
            isSupported = sapiAvailable,
            backendId = "windows-sapi",
            supportsVoiceSelection = sapiAvailable,
            supportsLanguageSelection = sapiAvailable,
            supportsRate = sapiAvailable,
            supportsPitch = sapiAvailable,
            supportsVolume = sapiAvailable,
            supportsPauseResume = sapiAvailable,
            supportsQueueFlush = sapiAvailable,
            obeysSystemDefaults = true,
            unavailableReason = unavailableReason
        )

    override val status: SpeechStatus
        get() = if (!sapiAvailable) SpeechStatus.UNSUPPORTED else state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    init {
        startStaWorkerAndWaitInit()
        if (!sapiAvailable) {
            state.setStatus(SpeechStatus.UNSUPPORTED)
        }
    }

    internal fun lastAppliedVoiceId(): String? = queueLock.withLock { lastAppliedVoiceIdSnapshot }
    internal fun lastAppliedRateAdjust(): Int = queueLock.withLock { lastAppliedRateAdjustSnapshot }
    internal fun lastAppliedVolume(): Int = queueLock.withLock { lastAppliedVolumeSnapshot }

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureAvailable()
        enqueueCommand(StaCommand.Speak(utteranceId, text, options))
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureAvailable()
        enqueueCommand(StaCommand.Cancel(utteranceId))
    }

    override fun pause() {
        ensureAvailable()
        enqueueCommand(StaCommand.Pause)
    }

    override fun resume() {
        ensureAvailable()
        enqueueCommand(StaCommand.Resume)
    }

    override fun stop() {
        ensureAvailable()
        val doneEv = CreateEventW(null, 1, 0, null)
        try {
            val enqueued = enqueueCommand(StaCommand.Stop(doneEv))
            if (enqueued && doneEv != null) {
                WaitForSingleObject(doneEv, 2000u)
            }
            state.setStatus(SpeechStatus.IDLE)
        } finally {
            doneEv?.let { CloseHandle(it) }
        }
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureAvailable()
        return queueLock.withLock { cachedVoices }
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureAvailable()
        return queueLock.withLock { cachedDefaultVoice }
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureAvailable()
        return queueLock.withLock { cachedDefaultSettings }
    }

    override fun dispose() {
        if (state.isDisposed) return
        var hThread: HANDLE? = null
        var hWake: HANDLE? = null
        var hInit: HANDLE? = null
        var ref: StableRef<WindowsText2SpeechImpl>? = null
        queueLock.withLock {
            shutdownRequested = true
            commandQueue.addLast(StaCommand.Shutdown)
            hThread = workerThreadHandle
            hWake = wakeEventHandle
            hInit = initDoneEventHandle
            ref = workerSelfRef
        }
        hWake?.let { SetEvent(it) }
        hThread?.let { thread ->
            WaitForSingleObject(thread, 2500u)
            CloseHandle(thread)
        }
        hWake?.let { CloseHandle(it) }
        hInit?.let { CloseHandle(it) }
        queueLock.withLock {
            workerThreadHandle = null
            wakeEventHandle = null
            initDoneEventHandle = null
            workerSelfRef = null
        }
        ref?.dispose()
        state.markDisposed()
    }

    private fun ensureAvailable() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException(
                message = "WindowsText2SpeechImpl has been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }

    private fun enqueueCommand(command: StaCommand): Boolean {
        val ev = queueLock.withLock {
            if (shutdownRequested || state.isDisposed) return@withLock null
            commandQueue.addLast(command)
            wakeEventHandle
        }
        ev?.let { SetEvent(it) }
        return ev != null
    }

    private fun startStaWorkerAndWaitInit() {
        val wakeEv = CreateEventW(null, 0, 0, null)
        val initEv = CreateEventW(null, 1, 0, null)
        if (wakeEv == null || initEv == null) {
            wakeEv?.let { CloseHandle(it) }
            initEv?.let { CloseHandle(it) }
            sapiAvailable = false
            unavailableReason = "Failed to allocate Win32 synchronization events for SAPI STA worker."
            return
        }
        val ref = StableRef.create(this)
        queueLock.withLock {
            wakeEventHandle = wakeEv
            initDoneEventHandle = initEv
            workerSelfRef = ref
            workerStarted = true
        }
        val proc = staticCFunction { param: kotlinx.cinterop.COpaquePointer? ->
            val inst = param?.asStableRef<WindowsText2SpeechImpl>()?.get()
            inst?.runStaThreadLoop()
            0u
        }
        val hThread = CreateThread(null, 0.convert(), proc, ref.asCPointer(), 0u, null)
        if (hThread == null) {
            queueLock.withLock {
                workerStarted = false
                workerSelfRef = null
                wakeEventHandle = null
                initDoneEventHandle = null
            }
            ref.dispose()
            CloseHandle(wakeEv)
            CloseHandle(initEv)
            sapiAvailable = false
            unavailableReason = "Failed to start Win32 COM STA worker thread for SAPI."
            return
        }
        queueLock.withLock {
            workerThreadHandle = hThread
        }
        WaitForSingleObject(initEv, 5000u)
    }

    private fun runStaThreadLoop() {
        val comOk = WindowsSapiComBindings.coInitializeSta()
        if (!comOk) {
            sapiAvailable = false
            unavailableReason = "CoInitializeEx(COINIT_APARTMENTTHREADED) failed for Windows SAPI."
            initDoneEventHandle?.let { SetEvent(it) }
            return
        }
        try {
            val voicePtr = WindowsSapiComBindings.createSpVoice()
            if (voicePtr == null) {
                sapiAvailable = false
                unavailableReason = "Windows SAPI ISpVoice COM object is unavailable on this host."
                initDoneEventHandle?.let { SetEvent(it) }
                return
            }
            staVoicePtr = voicePtr
            val initialVoiceToken = WindowsSapiComBindings.voiceGetVoice(voicePtr)
            staDefaultVoiceTokenPtr = initialVoiceToken
            val initialVoiceId = initialVoiceToken?.let { WindowsSapiComBindings.tokenGetId(it) }
            staDefaultVoiceId = initialVoiceId
            val initRate = WindowsSapiComBindings.voiceGetRate(voicePtr) ?: 0
            val initVol = WindowsSapiComBindings.voiceGetVolume(voicePtr) ?: 100
            staInitialRate = initRate
            staInitialVolume = initVol

            val records = WindowsSapiComBindings.enumerateVoices(initialVoiceId)
            staVoiceRecords = records
            val voiceList = records.map { it.voice }
            val resolvedDefaultVoice = voiceList.firstOrNull { it.isDefault }
                ?: initialVoiceId?.let { id -> voiceList.firstOrNull { it.id.equals(id, ignoreCase = true) } }
                ?: voiceList.firstOrNull()
            val normalizedDefaultRate = 3.0.pow(initRate / 10.0).toFloat()
            val normalizedDefaultVol = (initVol / 100f).coerceIn(0f, 1f)

            queueLock.withLock {
                cachedVoices = voiceList
                cachedDefaultVoice = resolvedDefaultVoice
                cachedDefaultSettings = SpeechDefaultSettings(
                    defaultVoiceId = resolvedDefaultVoice?.id ?: initialVoiceId,
                    defaultLanguageTag = resolvedDefaultVoice?.languageTag,
                    rate = normalizedDefaultRate,
                    pitch = 1.0f,
                    volume = normalizedDefaultVol
                )
                lastAppliedVoiceIdSnapshot = resolvedDefaultVoice?.id ?: initialVoiceId
                lastAppliedRateAdjustSnapshot = initRate
                lastAppliedVolumeSnapshot = initVol
                sapiAvailable = true
                unavailableReason = null
            }
            initDoneEventHandle?.let { SetEvent(it) }

            while (true) {
                pumpStaMessages()
                val cmd = queueLock.withLock {
                    if (commandQueue.isEmpty()) null else commandQueue.removeFirst()
                }
                if (cmd != null) {
                    if (cmd is StaCommand.Shutdown) break
                    handleStaCommand(voicePtr, cmd)
                    continue
                }
                pollSapiProgress(voicePtr)
                val shouldQuit = queueLock.withLock { shutdownRequested && commandQueue.isEmpty() }
                if (shouldQuit) break
                val waitMs = if (staActiveStreams.isNotEmpty() && !staPaused) 15u else INFINITE
                val ev = wakeEventHandle
                if (ev != null) {
                    WaitForSingleObject(ev, waitMs)
                } else {
                    break
                }
            }
        } finally {
            cleanupStaComObjects()
            WindowsSapiComBindings.coUninitialize()
        }
    }

    private fun handleStaCommand(voicePtr: COpaquePointer, command: StaCommand) {
        when (command) {
            is StaCommand.Speak -> executeSpeakOnSta(voicePtr, command)
            is StaCommand.Cancel -> executeCancelOnSta(voicePtr, command.utteranceId)
            is StaCommand.Pause -> {
                if (staActiveStreams.isNotEmpty() && !staPaused && WindowsSapiComBindings.voicePause(voicePtr)) {
                    staPaused = true
                    val current = staActiveStreams.firstOrNull()
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.PAUSED,
                            utteranceId = current?.utteranceId,
                            text = current?.text,
                            status = SpeechStatus.PAUSED
                        )
                    )
                }
            }
            is StaCommand.Resume -> {
                if (staPaused && WindowsSapiComBindings.voiceResume(voicePtr)) {
                    staPaused = false
                    val current = staActiveStreams.firstOrNull()
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.RESUMED,
                            utteranceId = current?.utteranceId,
                            text = current?.text,
                            status = SpeechStatus.SPEAKING
                        )
                    )
                }
            }
            is StaCommand.Stop -> executeStopOnSta(voicePtr, command.doneEvent)
            is StaCommand.Shutdown -> Unit
        }
    }

    private fun executeSpeakOnSta(voicePtr: COpaquePointer, cmd: StaCommand.Speak) {
        val options = cmd.options
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            if (staPaused) {
                WindowsSapiComBindings.voiceResume(voicePtr)
                staPaused = false
            }
            cancelActiveStreamsOnSta(excludeId = cmd.utteranceId)
        }

        // Resolve and apply voice (or restore default when both voiceId and languageTag are null)
        var targetTokenPtr: COpaquePointer? = staDefaultVoiceTokenPtr
        var targetVoiceId: String? = staDefaultVoiceId
        if (!options.voiceId.isNullOrBlank()) {
            val matched = Text2SpeechStateSupport.matchVoice(
                voices = staVoiceRecords.map { it.voice },
                voiceId = options.voiceId,
                languageTag = null
            )
            if (matched == null) {
                emitLogicEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = cmd.utteranceId,
                        text = cmd.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.VOICE_NOT_FOUND,
                        errorMessage = "Requested SAPI voice '${options.voiceId}' was not found."
                    )
                )
                return
            }
            val record = staVoiceRecords.firstOrNull { it.voice.id == matched.id }
            if (record != null) {
                targetTokenPtr = record.tokenPtr
                targetVoiceId = record.voice.id
            }
        } else if (!options.languageTag.isNullOrBlank()) {
            val matched = Text2SpeechStateSupport.matchVoice(
                voices = staVoiceRecords.map { it.voice },
                voiceId = null,
                languageTag = options.languageTag
            )
            val record = matched?.let { m -> staVoiceRecords.firstOrNull { it.voice.id == m.id } }
            if (record != null) {
                targetTokenPtr = record.tokenPtr
                targetVoiceId = record.voice.id
            }
        }
        if (targetTokenPtr != null) {
            WindowsSapiComBindings.voiceSetVoice(voicePtr, targetTokenPtr)
        }

        // Apply rate or restore initial rate when null
        val targetRate = options.rate?.let { mapRateToSapi(it) } ?: staInitialRate
        WindowsSapiComBindings.voiceSetRate(voicePtr, targetRate)

        // Apply volume or restore initial volume when null
        val targetVolume = options.volume?.let { (it * 100f).roundToInt().coerceIn(0, 100) } ?: staInitialVolume
        WindowsSapiComBindings.voiceSetVolume(voicePtr, targetVolume)

        queueLock.withLock {
            lastAppliedVoiceIdSnapshot = targetVoiceId
            lastAppliedRateAdjustSnapshot = targetRate
            lastAppliedVolumeSnapshot = targetVolume
        }

        var flags = WindowsSapiComBindings.SPF_ASYNC
        if (options.queueMode == SpeechQueueMode.FLUSH) {
            flags = flags or WindowsSapiComBindings.SPF_PURGEBEFORESPEAK
        }
        val payload = if (options.pitch != null) {
            flags = flags or WindowsSapiComBindings.SPF_IS_XML
            val pitchAdj = ((ln(options.pitch.toDouble()) / ln(2.0)) * 10.0).roundToInt().coerceIn(-10, 10)
            "<pitch absmiddle=\"$pitchAdj\">${escapeXml(cmd.text)}</pitch>"
        } else {
            flags = flags or WindowsSapiComBindings.SPF_IS_NOT_XML
            cmd.text
        }

        val (ok, streamNum) = WindowsSapiComBindings.voiceSpeak(voicePtr, payload, flags)
        if (!ok) {
            emitLogicEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = cmd.utteranceId,
                    text = cmd.text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "ISpVoice::Speak failed on Windows SAPI."
                )
            )
            return
        }
        val entry = ActiveStreamEntry(
            streamNumber = streamNum,
            utteranceId = cmd.utteranceId,
            text = cmd.text,
            startedEmitted = false
        )
        staActiveStreams.add(entry)
        pollSapiProgress(voicePtr)
    }

    private fun executeCancelOnSta(voicePtr: COpaquePointer, utteranceId: String) {
        val idx = staActiveStreams.indexOfFirst { it.utteranceId == utteranceId }
        if (idx < 0) return
        if (idx == 0 || staActiveStreams.size == 1) {
            if (staPaused) {
                WindowsSapiComBindings.voiceResume(voicePtr)
                staPaused = false
            }
            WindowsSapiComBindings.voiceSpeak(
                voicePtr,
                null,
                WindowsSapiComBindings.SPF_ASYNC or WindowsSapiComBindings.SPF_PURGEBEFORESPEAK
            )
            cancelActiveStreamsOnSta(excludeId = null)
        } else {
            val removed = staActiveStreams.removeAt(idx)
            emitLogicEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = removed.utteranceId,
                    text = removed.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    private fun executeStopOnSta(voicePtr: COpaquePointer, doneEvent: HANDLE?) {
        if (staPaused) {
            WindowsSapiComBindings.voiceResume(voicePtr)
            staPaused = false
        }
        WindowsSapiComBindings.voiceSpeak(
            voicePtr,
            null,
            WindowsSapiComBindings.SPF_ASYNC or WindowsSapiComBindings.SPF_PURGEBEFORESPEAK
        )
        cancelActiveStreamsOnSta(excludeId = null)
        state.setStatus(SpeechStatus.IDLE)
        doneEvent?.let { SetEvent(it) }
    }

    private fun cancelActiveStreamsOnSta(excludeId: String?) {
        val iter = staActiveStreams.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.utteranceId != excludeId) {
                iter.remove()
                emitLogicEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = entry.utteranceId,
                        text = entry.text,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
    }

    private fun pollSapiProgress(voicePtr: COpaquePointer) {
        if (staActiveStreams.isEmpty()) return
        val statusSnap = WindowsSapiComBindings.voiceGetStatus(voicePtr) ?: return
        val isDone = (statusSnap.runningState and WindowsSapiComBindings.SPRS_DONE) != 0u
        val isSpeaking = (statusSnap.runningState and WindowsSapiComBindings.SPRS_IS_SPEAKING) != 0u
        val currentStream = statusSnap.currentStream

        val iter = staActiveStreams.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val finishedByAdvance = currentStream > 0u && entry.streamNumber < currentStream
            if (finishedByAdvance || (isDone && !staPaused)) {
                if (!entry.startedEmitted) {
                    entry.startedEmitted = true
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.STARTED,
                            utteranceId = entry.utteranceId,
                            text = entry.text,
                            status = SpeechStatus.SPEAKING
                        )
                    )
                }
                iter.remove()
                val nextStatus = if (staActiveStreams.isEmpty()) SpeechStatus.IDLE else SpeechStatus.SPEAKING
                if (statusSnap.hrLastResult < 0) {
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.ERROR,
                            utteranceId = entry.utteranceId,
                            text = entry.text,
                            status = SpeechStatus.ERROR,
                            errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                            errorMessage = "SAPI stream failed with HRESULT=0x${statusSnap.hrLastResult.toUInt().toString(16)}"
                        )
                    )
                } else {
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.COMPLETED,
                            utteranceId = entry.utteranceId,
                            text = entry.text,
                            status = nextStatus
                        )
                    )
                }
            } else if (!entry.startedEmitted && ((currentStream == entry.streamNumber) || isSpeaking)) {
                entry.startedEmitted = true
                emitLogicEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.STARTED,
                        utteranceId = entry.utteranceId,
                        text = entry.text,
                        status = if (staPaused) SpeechStatus.PAUSED else SpeechStatus.SPEAKING
                    )
                )
                break
            }
        }
    }

    private fun emitLogicEvent(event: Text2SpeechEvent) {
        GenericUiThreading.runOnLogic {
            state.emitNativeEvent(event)
        }
    }

    private fun pumpStaMessages() = memScoped {
        val msg = alloc<MSG>()
        while (PeekMessageW(msg.ptr, null, 0u, 0u, PM_REMOVE.toUInt()) != 0) {
            TranslateMessage(msg.ptr)
            DispatchMessageW(msg.ptr)
        }
    }

    private fun cleanupStaComObjects() {
        val voicePtr = staVoicePtr
        if (voicePtr != null && staActiveStreams.isNotEmpty()) {
            WindowsSapiComBindings.voiceSpeak(
                voicePtr,
                null,
                WindowsSapiComBindings.SPF_ASYNC or WindowsSapiComBindings.SPF_PURGEBEFORESPEAK
            )
            cancelActiveStreamsOnSta(excludeId = null)
        }
        for (record in staVoiceRecords) {
            WindowsSapiComBindings.release(record.tokenPtr)
        }
        staVoiceRecords = emptyList()
        WindowsSapiComBindings.release(staDefaultVoiceTokenPtr)
        staDefaultVoiceTokenPtr = null
        WindowsSapiComBindings.release(staVoicePtr)
        staVoicePtr = null
    }

    private fun mapRateToSapi(rate: Float): Int =
        ((ln(rate.toDouble()) / ln(3.0)) * 10.0).roundToInt().coerceIn(-10, 10)

    private fun escapeXml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
