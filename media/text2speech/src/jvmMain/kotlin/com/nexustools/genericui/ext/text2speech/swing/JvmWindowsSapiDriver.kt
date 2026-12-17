package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechQueueMode
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import java.lang.invoke.MethodHandle
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * JVM Windows host driver binding directly to Win32 SAPI 5 COM (`ole32.dll`, `ISpVoice`,
 * `ISpObjectTokenCategory`) via JDK 22+ FFM (`java.lang.foreign`) on a dedicated STA thread,
 * with zero `powershell.exe` shell-outs.
 */
internal class JvmWindowsSapiDriver : SwingHostTtsDriver {

    override val backendId: String = "swing-windows-sapi"

    private data class QueuedSpeak(
        val utteranceId: String,
        val text: String,
        val options: SpeechOptions,
        val onEvent: (Text2SpeechEvent) -> Unit
    )

    private sealed interface ControlCommand {
        data object Pause : ControlCommand
        data object Resume : ControlCommand
        data object Stop : ControlCommand
        data class CancelUtterance(val utteranceId: String) : ControlCommand
    }

    private val lock = KNodePlatformLock()
    private val ffm: JvmTtsFfmHelper? = JvmTtsFfmHelper.getOrNull()
    private val ole32Binding: Ole32ComBinding? = loadOle32Binding(ffm)
    private val commandQueue = ConcurrentLinkedQueue<ControlCommand>()
    private val speakQueue = ConcurrentLinkedQueue<QueuedSpeak>()

    private var disposed: Boolean = false
    private var paused: Boolean = false
    private var workerRunning: Boolean = false
    private var activeSpeak: QueuedSpeak? = null
    private var activeCancelled: Boolean = false

    private val staExecutor = if (ole32Binding != null) {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "GenericUI-JvmWindowsSapi-STA").apply { isDaemon = true }
        }
    } else {
        null
    }

    @Volatile
    private var sapiProbeChecked: Boolean = false

    @Volatile
    private var sapiProbeSucceeded: Boolean = false

    @Volatile
    private var probeFailureReason: String? = null

    override val capabilities: Text2SpeechCapabilities
        get() {
            val supported = probeSupport()
            return Text2SpeechCapabilities(
                isSupported = supported,
                backendId = backendId,
                supportsVoiceSelection = supported,
                supportsLanguageSelection = supported,
                supportsRate = supported,
                supportsPitch = false,
                supportsVolume = supported,
                supportsPauseResume = supported,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = if (supported) {
                    null
                } else {
                    probeFailureReason ?: "Win32 SAPI 5 COM or JDK 22+ FFM native access is unavailable."
                }
            )
        }

    override fun probeSupport(): Boolean {
        val isDisposed = lock.withLock { disposed }
        if (isDisposed) return false
        val binding = ole32Binding ?: return false
        if (sapiProbeChecked) return sapiProbeSucceeded
        val exec = staExecutor ?: return false
        return try {
            val ok = exec.submit(Callable {
                withStaCom(binding) { session ->
                    session != null
                }
            }).get(5, TimeUnit.SECONDS)
            sapiProbeSucceeded = ok
            sapiProbeChecked = true
            if (!ok) {
                probeFailureReason = "Failed to instantiate SAPI 5 ISpVoice COM object."
            }
            ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Win32 SAPI 5 probe failed: ${e.message}")
            probeFailureReason = e.message ?: "Win32 SAPI 5 COM probe failed."
            sapiProbeSucceeded = false
            sapiProbeChecked = true
            false
        }
    }

    override fun listVoices(): List<SpeechVoice> {
        val (binding, exec) = ensureOperational()
        return runOnSta(exec) {
            withStaCom(binding) { session ->
                if (session == null) emptyList() else session.enumerateVoices().map { it.first }
            }
        }
    }

    override fun defaultVoice(): SpeechVoice? {
        val voices = listVoices()
        return voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        val (binding, exec) = ensureOperational()
        return runOnSta(exec) {
            withStaCom(binding) { session ->
                if (session == null) {
                    SpeechDefaultSettings()
                } else {
                    val voices = session.enumerateVoices().map { it.first }
                    val defVoice = voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
                    val rateAdj = session.getRate() ?: 0
                    val vol = session.getVolume() ?: 100
                    SpeechDefaultSettings(
                        defaultVoiceId = defVoice?.id,
                        defaultLanguageTag = defVoice?.languageTag,
                        rate = sapiRateToNormalized(rateAdj),
                        pitch = 1.0f,
                        volume = (vol.toFloat() / 100f).coerceIn(0f, 1f)
                    )
                }
            }
        }
    }

    override fun speak(
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        val (binding, exec) = ensureOperational()
        var flushed: List<QueuedSpeak> = emptyList()
        var shouldStartPump = false

        lock.withLock {
            if (disposed) {
                throw Text2SpeechException("JvmWindowsSapiDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
            }
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                flushed = drainSpeakQueue()
                commandQueue.add(ControlCommand.Stop)
                paused = false
            }
            speakQueue.add(QueuedSpeak(utteranceId, text, options, onEvent))
            if (!workerRunning) {
                workerRunning = true
                shouldStartPump = true
            }
        }

        for (item in flushed) {
            item.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.IDLE
                )
            )
        }

        if (shouldStartPump) {
            exec.submit {
                runStaSpeakLoop(binding)
            }
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureOperational()
        val iterator = speakQueue.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.utteranceId == utteranceId) {
                iterator.remove()
                item.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = item.utteranceId,
                        text = item.text,
                        status = SpeechStatus.IDLE
                    )
                )
                return
            }
        }
        commandQueue.add(ControlCommand.CancelUtterance(utteranceId))
    }

    override fun pause() {
        ensureOperational()
        commandQueue.add(ControlCommand.Pause)
    }

    override fun resume() {
        ensureOperational()
        commandQueue.add(ControlCommand.Resume)
    }

    override fun stop() {
        ensureOperational()
        val flushed = drainSpeakQueue()
        commandQueue.add(ControlCommand.Stop)
        for (item in flushed) {
            item.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun dispose() {
        val wasDisposed = lock.withLock {
            val prev = disposed
            disposed = true
            prev
        }
        if (wasDisposed) return
        drainSpeakQueue()
        commandQueue.add(ControlCommand.Stop)
        staExecutor?.shutdownNow()
    }

    private fun drainSpeakQueue(): List<QueuedSpeak> {
        val drained = mutableListOf<QueuedSpeak>()
        while (true) {
            val item = speakQueue.poll() ?: break
            drained.add(item)
        }
        return drained
    }

    private fun runStaSpeakLoop(binding: Ole32ComBinding) {
        val comOk = binding.coInitializeSta()
        if (!comOk) {
            lock.withLock { workerRunning = false }
            drainSpeakQueue().forEach { item ->
                item.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = item.utteranceId,
                        text = item.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "CoInitializeEx(COINIT_APARTMENTTHREADED) failed."
                    )
                )
            }
            return
        }

        val session = binding.createVoiceSession()
        if (session == null) {
            binding.coUninitialize()
            lock.withLock { workerRunning = false }
            drainSpeakQueue().forEach { item ->
                item.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = item.utteranceId,
                        text = item.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "Failed to instantiate SAPI ISpVoice."
                    )
                )
            }
            return
        }

        try {
            val defaultRate = session.getRate() ?: 0
            val defaultVol = session.getVolume() ?: 100
            val defaultTokenPtr = session.getVoice()

            while (true) {
                val next = lock.withLock {
                    if (disposed) {
                        workerRunning = false
                        null
                    } else {
                        val item = speakQueue.poll()
                        if (item == null) {
                            workerRunning = false
                        } else {
                            activeSpeak = item
                            activeCancelled = false
                            paused = false
                        }
                        item
                    }
                } ?: break

                executeSingleUtterance(session, next, defaultRate, defaultVol, defaultTokenPtr)

                lock.withLock {
                    activeSpeak = null
                    activeCancelled = false
                    paused = false
                }
            }

            if (defaultTokenPtr != null && !binding.ffm.isNull(defaultTokenPtr)) {
                session.releaseCom(defaultTokenPtr)
            }
        } finally {
            session.dispose()
            binding.coUninitialize()
        }
    }

    private fun executeSingleUtterance(
        session: SapiVoiceSession,
        speak: QueuedSpeak,
        defaultRate: Int,
        defaultVolume: Int,
        defaultTokenPtr: Any?
    ) {
        val voiceRecords = session.enumerateVoices()
        try {
            val selectedToken = resolveTargetToken(speak.options, voiceRecords) ?: defaultTokenPtr
            session.setVoice(selectedToken)

            val targetRate = speak.options.rate?.let { normalizedToSapiRate(it) } ?: defaultRate
            val targetVol = speak.options.volume?.let { (it * 100f).roundToInt().coerceIn(0, 100) } ?: defaultVolume
            session.setRate(targetRate)
            session.setVolume(targetVol)

            val (startedOk, _) = session.speak(
                speak.text,
                SPF_ASYNC or SPF_PURGEBEFORESPEAK or SPF_IS_NOT_XML
            )
            if (!startedOk) {
                speak.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = speak.utteranceId,
                        text = speak.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "ISpVoice::Speak failed."
                    )
                )
                return
            }

            speak.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = speak.utteranceId,
                    text = speak.text,
                    status = SpeechStatus.SPEAKING
                )
            )

            while (true) {
                if (lock.withLock { disposed }) {
                    session.speak(null, SPF_PURGEBEFORESPEAK)
                    return
                }
                while (true) {
                    val cmd = commandQueue.poll() ?: break
                    when (cmd) {
                        ControlCommand.Pause -> {
                            if (!paused && session.pause()) {
                                paused = true
                                speak.onEvent(
                                    Text2SpeechEvent(
                                        type = Text2SpeechEventType.PAUSED,
                                        utteranceId = speak.utteranceId,
                                        text = speak.text,
                                        status = SpeechStatus.PAUSED
                                    )
                                )
                            }
                        }
                        ControlCommand.Resume -> {
                            if (paused && session.resume()) {
                                paused = false
                                speak.onEvent(
                                    Text2SpeechEvent(
                                        type = Text2SpeechEventType.RESUMED,
                                        utteranceId = speak.utteranceId,
                                        text = speak.text,
                                        status = SpeechStatus.SPEAKING
                                    )
                                )
                            }
                        }
                        ControlCommand.Stop -> {
                            activeCancelled = true
                            session.speak(null, SPF_PURGEBEFORESPEAK)
                        }
                        is ControlCommand.CancelUtterance -> {
                            if (cmd.utteranceId == speak.utteranceId) {
                                activeCancelled = true
                                session.speak(null, SPF_PURGEBEFORESPEAK)
                            }
                        }
                    }
                }

                if (activeCancelled) {
                    speak.onEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.CANCELLED,
                            utteranceId = speak.utteranceId,
                            text = speak.text,
                            status = SpeechStatus.IDLE
                        )
                    )
                    return
                }

                val status = session.getStatus()
                if (status != null && (status.runningState and SPRS_DONE) != 0) {
                    if (status.hrLastResult < 0) {
                        speak.onEvent(
                            Text2SpeechEvent(
                                type = Text2SpeechEventType.ERROR,
                                utteranceId = speak.utteranceId,
                                text = speak.text,
                                status = SpeechStatus.ERROR,
                                errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                                errorMessage = "ISpVoice synthesis HRESULT 0x${status.hrLastResult.toUInt().toString(16)}"
                            )
                        )
                    } else {
                        speak.onEvent(
                            Text2SpeechEvent(
                                type = Text2SpeechEventType.COMPLETED,
                                utteranceId = speak.utteranceId,
                                text = speak.text,
                                status = SpeechStatus.IDLE
                            )
                        )
                    }
                    return
                }

                Thread.sleep(20L)
            }
        } finally {
            for ((_, tok) in voiceRecords) {
                session.releaseCom(tok)
            }
        }
    }

    private fun resolveTargetToken(
        options: SpeechOptions,
        records: List<Pair<SpeechVoice, Any>>
    ): Any? {
        val voiceId = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
        if (voiceId != null) {
            records.firstOrNull {
                it.first.id.equals(voiceId, ignoreCase = true) || it.first.name.equals(voiceId, ignoreCase = true)
            }?.let { return it.second }
        }
        val langTag = options.languageTag?.trim()?.takeIf { it.isNotEmpty() }
        if (langTag != null) {
            records.firstOrNull { it.first.languageTag.equals(langTag, ignoreCase = true) }?.let { return it.second }
            val primary = langTag.substringBefore('-')
            records.firstOrNull { it.first.languageTag.substringBefore('-').equals(primary, ignoreCase = true) }
                ?.let { return it.second }
        }
        return null
    }

    private fun ensureOperational(): Pair<Ole32ComBinding, java.util.concurrent.ExecutorService> {
        if (lock.withLock { disposed }) {
            throw Text2SpeechException("JvmWindowsSapiDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
        }
        Text2SpeechStateSupport.ensureSupported(capabilities)
        return ole32Binding!! to staExecutor!!
    }

    private fun <T> runOnSta(exec: java.util.concurrent.ExecutorService, block: () -> T): T {
        return try {
            exec.submit(Callable { block() }).get(10, TimeUnit.SECONDS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw Text2SpeechException(
                message = "Win32 SAPI STA call failed: ${e.message ?: "unknown"}",
                errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                cause = e
            )
        }
    }

    private inline fun <T> withStaCom(binding: Ole32ComBinding, block: (SapiVoiceSession?) -> T): T {
        val initOk = binding.coInitializeSta()
        if (!initOk) return block(null)
        val session = binding.createVoiceSession()
        return try {
            block(session)
        } finally {
            session?.dispose()
            binding.coUninitialize()
        }
    }

    private data class VoiceStatus(val hrLastResult: Int, val runningState: Int)

    private class Ole32ComBinding(
        val ffm: JvmTtsFfmHelper,
        private val fnCoInitializeEx: MethodHandle,
        private val fnCoCreateInstance: MethodHandle,
        private val fnCoTaskMemFree: MethodHandle,
        private val fnCoUninitialize: MethodHandle?,
        private val fnLcidToLocaleName: MethodHandle?,
        private val fnCallIUnknownPtr: MethodHandle,
        private val fnCallNoArgs: MethodHandle,
        private val fnCallOnePtr: MethodHandle,
        private val fnCallOneInt: MethodHandle,
        private val fnCallOneShort: MethodHandle,
        private val fnCallSpeak: MethodHandle,
        private val fnCallGetStatus: MethodHandle,
        private val fnCallGetStringValue: MethodHandle,
        private val fnCallOpenKey: MethodHandle,
        private val fnCallSetCategoryId: MethodHandle,
        private val fnCallEnumTokens: MethodHandle,
        private val fnCallEnumItem: MethodHandle
    ) {
        fun coInitializeSta(): Boolean {
            val hr = fnCoInitializeEx.invoke(ffm.nullSegment, COINIT_APARTMENTTHREADED) as Int
            return hr >= 0 || hr == RPC_E_CHANGED_MODE
        }

        fun coUninitialize() {
            fnCoUninitialize?.invoke()
        }

        fun createVoiceSession(): SapiVoiceSession? {
            val spVoice = coCreateSpVoice() ?: return null
            return SapiVoiceSession(this, spVoice)
        }

        private fun coCreateSpVoice(): Any? {
            val arena = ffm.newSharedArena()
            try {
                val clsid = allocGuid(arena, 0x96749377.toInt(), 0x3391, 0x11D2, 0x9E, 0xE3, 0x00, 0xC0, 0x4F, 0x79, 0x73, 0x96)
                val iid = allocGuid(arena, 0x6C44DF74, 0x72B9, 0x4992, 0xA1, 0xEC, 0xEF, 0x99, 0x6E, 0x04, 0x22, 0xD4)
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCoCreateInstance.invoke(clsid, ffm.nullSegment, CLSCTX_ALL, iid, outPtr) as Int
                if (hr < 0) return null
                val raw = ffm.getAddress(outPtr, 0L)
                return if (ffm.isNull(raw)) null else raw
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun coCreateCategory(): Any? {
            val arena = ffm.newSharedArena()
            try {
                val clsid = allocGuid(arena, 0xA910187F.toInt(), 0x0C7A, 0x45AC, 0x92, 0xCC, 0x59, 0xED, 0xAF, 0xB7, 0x7B, 0x53)
                val iid = allocGuid(arena, 0x2D3D3845, 0x39AF, 0x4850, 0xBB, 0xF9, 0x40, 0xB4, 0x97, 0x80, 0x01, 0x1D)
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCoCreateInstance.invoke(clsid, ffm.nullSegment, CLSCTX_ALL, iid, outPtr) as Int
                if (hr < 0) return null
                val raw = ffm.getAddress(outPtr, 0L)
                return if (ffm.isNull(raw)) null else raw
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun vtableSlot(comPtr: Any, index: Int): Any? {
            if (ffm.isNull(comPtr)) return null
            val objHeader = ffm.reinterpret(comPtr, ffm.addressByteSize)
            val vtbl = ffm.getAddress(objHeader, 0L)
            if (ffm.isNull(vtbl)) return null
            val boundedVtbl = ffm.reinterpret(vtbl, (index + 1).toLong() * ffm.addressByteSize)
            val fn = ffm.getAddress(boundedVtbl, index.toLong() * ffm.addressByteSize)
            return if (ffm.isNull(fn)) null else fn
        }

        fun release(comPtr: Any?) {
            if (comPtr == null || ffm.isNull(comPtr)) return
            val fn = vtableSlot(comPtr, 2) ?: return
            fnCallIUnknownPtr.invoke(fn, comPtr)
        }

        fun coTaskMemFree(ptr: Any?) {
            if (ptr != null && !ffm.isNull(ptr)) {
                fnCoTaskMemFree.invoke(ptr)
            }
        }

        fun callNoArgs(comPtr: Any, slot: Int): Int {
            val fn = vtableSlot(comPtr, slot) ?: return -1
            return fnCallNoArgs.invoke(fn, comPtr) as Int
        }

        fun callOnePtr(comPtr: Any, slot: Int, ptr: Any): Int {
            val fn = vtableSlot(comPtr, slot) ?: return -1
            return fnCallOnePtr.invoke(fn, comPtr, ptr) as Int
        }

        fun callOneInt(comPtr: Any, slot: Int, value: Int): Int {
            val fn = vtableSlot(comPtr, slot) ?: return -1
            return fnCallOneInt.invoke(fn, comPtr, value) as Int
        }

        fun callOneShort(comPtr: Any, slot: Int, value: Short): Int {
            val fn = vtableSlot(comPtr, slot) ?: return -1
            return fnCallOneShort.invoke(fn, comPtr, value) as Int
        }

        fun callSpeak(comPtr: Any, textPtr: Any, flags: Int, outStreamPtr: Any): Int {
            val fn = vtableSlot(comPtr, 20) ?: return -1
            return fnCallSpeak.invoke(fn, comPtr, textPtr, flags, outStreamPtr) as Int
        }

        fun callGetStatus(comPtr: Any, statusBuf: Any, outBookmarkPtr: Any): Int {
            val fn = vtableSlot(comPtr, 22) ?: return -1
            return fnCallGetStatus.invoke(fn, comPtr, statusBuf, outBookmarkPtr) as Int
        }

        fun callGetStringValue(keyPtr: Any, namePtr: Any, outStrPtr: Any): Int {
            val fn = vtableSlot(keyPtr, 6) ?: return -1
            return fnCallGetStringValue.invoke(fn, keyPtr, namePtr, outStrPtr) as Int
        }

        fun callOpenKey(keyPtr: Any, subKeyPtr: Any, outKeyPtr: Any): Int {
            val fn = vtableSlot(keyPtr, 9) ?: return -1
            return fnCallOpenKey.invoke(fn, keyPtr, subKeyPtr, outKeyPtr) as Int
        }

        fun callSetCategoryId(catPtr: Any, idPtr: Any): Int {
            val fn = vtableSlot(catPtr, 15) ?: return -1
            return fnCallSetCategoryId.invoke(fn, catPtr, idPtr, 0) as Int
        }

        fun callEnumTokens(catPtr: Any, outEnumPtr: Any): Int {
            val fn = vtableSlot(catPtr, 18) ?: return -1
            return fnCallEnumTokens.invoke(fn, catPtr, ffm.nullSegment, ffm.nullSegment, outEnumPtr) as Int
        }

        fun callEnumItem(enumPtr: Any, index: Int, outTokenPtr: Any): Int {
            val fn = vtableSlot(enumPtr, 7) ?: return -1
            return fnCallEnumItem.invoke(fn, enumPtr, index, outTokenPtr) as Int
        }

        fun resolveLanguageTag(rawLang: String?): String {
            val first = rawLang?.split(';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return "und"
            if ('-' in first || '_' in first) return first.replace('_', '-')
            val lcid = first.toIntOrNull(16) ?: return "und"
            val fn = fnLcidToLocaleName ?: return "und"
            val arena = ffm.newSharedArena()
            try {
                val buf = ffm.allocate(arena, 86L * 2L, 2L)
                ffm.fillZero(buf)
                val len = fn.invoke(lcid, buf, 85, 0) as Int
                if (len > 1) {
                    val str = ffm.readUtf16(buf, 86L * 2L)?.trim()
                    if (!str.isNullOrEmpty()) return str
                }
            } finally {
                ffm.closeArena(arena)
            }
            return "und"
        }

        private fun allocGuid(
            arena: Any,
            d1: Int,
            d2: Int,
            d3: Int,
            vararg b: Int
        ): Any {
            val seg = ffm.allocate(arena, 16L, 4L)
            ffm.setInt(seg, 0L, d1)
            ffm.setShort(seg, 4L, d2.toShort())
            ffm.setShort(seg, 6L, d3.toShort())
            for (i in 0 until 8) {
                ffm.setByte(seg, 8L + i, b[i].toByte())
            }
            return seg
        }
    }

    private class SapiVoiceSession(
        private val com: Ole32ComBinding,
        private val spVoice: Any
    ) {
        private val ffm = com.ffm

        fun getVoice(): Any? {
            val arena = ffm.newSharedArena()
            try {
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = com.callOnePtr(spVoice, 19, outPtr)
                if (hr < 0) return null
                val tok = ffm.getAddress(outPtr, 0L)
                return if (ffm.isNull(tok)) null else tok
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun setVoice(tokenPtr: Any?): Boolean {
            return com.callOnePtr(spVoice, 18, tokenPtr ?: ffm.nullSegment) >= 0
        }

        fun getRate(): Int? {
            val arena = ffm.newSharedArena()
            try {
                val outInt = ffm.allocateIntCell(arena, 0)
                val hr = com.callOnePtr(spVoice, 29, outInt)
                return if (hr >= 0) ffm.getInt(outInt, 0L) else null
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun setRate(rateAdjust: Int): Boolean = com.callOneInt(spVoice, 28, rateAdjust.coerceIn(-10, 10)) >= 0

        fun getVolume(): Int? {
            val arena = ffm.newSharedArena()
            try {
                val outShort = ffm.allocate(arena, 2L, 2L)
                ffm.setShort(outShort, 0L, 0)
                val hr = com.callOnePtr(spVoice, 31, outShort)
                return if (hr >= 0) (ffm.getShort(outShort, 0L).toInt() and 0xFFFF) else null
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun setVolume(volume: Int): Boolean = com.callOneShort(spVoice, 30, volume.coerceIn(0, 100).toShort()) >= 0

        fun pause(): Boolean = com.callNoArgs(spVoice, 16) >= 0

        fun resume(): Boolean = com.callNoArgs(spVoice, 17) >= 0

        fun speak(text: String?, flags: Int): Pair<Boolean, Int> {
            val arena = ffm.newSharedArena()
            try {
                val textSeg = if (text != null) ffm.allocateUtf16(arena, text) else ffm.nullSegment
                val streamCell = ffm.allocateIntCell(arena, 0)
                val hr = com.callSpeak(spVoice, textSeg, flags, streamCell)
                return (hr >= 0) to ffm.getInt(streamCell, 0L)
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun getStatus(): VoiceStatus? {
            val arena = ffm.newSharedArena()
            try {
                val statusBuf = ffm.allocate(arena, 64L, 8L)
                ffm.fillZero(statusBuf)
                val bookmarkCell = ffm.allocatePointerCell(arena)
                val hr = com.callGetStatus(spVoice, statusBuf, bookmarkCell)
                val bookmark = ffm.getAddress(bookmarkCell, 0L)
                com.coTaskMemFree(bookmark)
                if (hr < 0) return null
                return VoiceStatus(
                    hrLastResult = ffm.getInt(statusBuf, 8L),
                    runningState = ffm.getInt(statusBuf, 12L)
                )
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun enumerateVoices(): List<Pair<SpeechVoice, Any>> {
            val category = com.coCreateCategory() ?: return emptyList()
            try {
                val arena = ffm.newSharedArena()
                val defaultId: String?
                val enumTokens: Any?
                try {
                    val catIdSeg = ffm.allocateUtf16(arena, SPCAT_VOICES)
                    if (com.callSetCategoryId(category, catIdSeg) < 0) return emptyList()

                    val defCell = ffm.allocatePointerCell(arena)
                    defaultId = if (com.callOnePtr(category, 20, defCell) >= 0) {
                        val rawDef = ffm.getAddress(defCell, 0L)
                        try {
                            ffm.readUtf16(rawDef)
                        } finally {
                            com.coTaskMemFree(rawDef)
                        }
                    } else {
                        null
                    }

                    val enumCell = ffm.allocatePointerCell(arena)
                    enumTokens = if (com.callEnumTokens(category, enumCell) >= 0) {
                        val rawEnum = ffm.getAddress(enumCell, 0L)
                        if (ffm.isNull(rawEnum)) null else rawEnum
                    } else {
                        null
                    }
                } finally {
                    ffm.closeArena(arena)
                }

                if (enumTokens == null) return emptyList()
                try {
                    val countArena = ffm.newSharedArena()
                    val count: Int = try {
                        val countCell = ffm.allocateIntCell(countArena, 0)
                        if (com.callOnePtr(enumTokens, 8, countCell) >= 0) {
                            ffm.getInt(countCell, 0L).coerceAtLeast(0)
                        } else {
                            0
                        }
                    } finally {
                        ffm.closeArena(countArena)
                    }

                    val results = ArrayList<Pair<SpeechVoice, Any>>(count)
                    for (i in 0 until count) {
                        val itemArena = ffm.newSharedArena()
                        val tokenPtr: Any? = try {
                            val tokCell = ffm.allocatePointerCell(itemArena)
                            if (com.callEnumItem(enumTokens, i, tokCell) >= 0) {
                                val tok = ffm.getAddress(tokCell, 0L)
                                if (ffm.isNull(tok)) null else tok
                            } else {
                                null
                            }
                        } finally {
                            ffm.closeArena(itemArena)
                        }
                        if (tokenPtr == null) continue

                        val id = readTokenId(tokenPtr)
                        if (id == null) {
                            com.release(tokenPtr)
                            continue
                        }
                        val displayName = readDataKeyString(tokenPtr, null)
                        var attrName: String? = null
                        var rawLang: String? = null
                        var rawGender: String? = null
                        val attrKey = openDataKey(tokenPtr, "Attributes")
                        if (attrKey != null) {
                            try {
                                attrName = readDataKeyString(attrKey, "Name")
                                rawLang = readDataKeyString(attrKey, "Language")
                                rawGender = readDataKeyString(attrKey, "Gender")
                            } finally {
                                com.release(attrKey)
                            }
                        }
                        val voice = SpeechVoice(
                            id = id,
                            name = attrName?.takeIf { it.isNotBlank() }
                                ?: displayName?.takeIf { it.isNotBlank() }
                                ?: id,
                            languageTag = com.resolveLanguageTag(rawLang),
                            gender = when (rawGender?.trim()?.lowercase()) {
                                "male" -> SpeechVoiceGender.MALE
                                "female" -> SpeechVoiceGender.FEMALE
                                "neutral" -> SpeechVoiceGender.NEUTRAL
                                else -> SpeechVoiceGender.UNSPECIFIED
                            },
                            quality = SpeechVoiceQuality.DEFAULT,
                            isDefault = defaultId != null && id.equals(defaultId, ignoreCase = true),
                            isNetworkRequired = false
                        )
                        results.add(voice to tokenPtr)
                    }
                    return results
                } finally {
                    com.release(enumTokens)
                }
            } finally {
                com.release(category)
            }
        }

        fun releaseCom(ptr: Any?) {
            com.release(ptr)
        }

        private fun readTokenId(tokenPtr: Any): String? {
            val arena = ffm.newSharedArena()
            try {
                val outCell = ffm.allocatePointerCell(arena)
                val hr = com.callOnePtr(tokenPtr, 16, outCell)
                val raw = ffm.getAddress(outCell, 0L)
                try {
                    return if (hr >= 0 && !ffm.isNull(raw)) ffm.readUtf16(raw) else null
                } finally {
                    com.coTaskMemFree(raw)
                }
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun readDataKeyString(keyPtr: Any, valueName: String?): String? {
            val arena = ffm.newSharedArena()
            try {
                val nameSeg = if (valueName != null) ffm.allocateUtf16(arena, valueName) else ffm.nullSegment
                val outCell = ffm.allocatePointerCell(arena)
                val hr = com.callGetStringValue(keyPtr, nameSeg, outCell)
                val raw = ffm.getAddress(outCell, 0L)
                try {
                    return if (hr >= 0 && !ffm.isNull(raw)) ffm.readUtf16(raw) else null
                } finally {
                    com.coTaskMemFree(raw)
                }
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun openDataKey(keyPtr: Any, subKeyName: String): Any? {
            val arena = ffm.newSharedArena()
            try {
                val subSeg = ffm.allocateUtf16(arena, subKeyName)
                val outCell = ffm.allocatePointerCell(arena)
                val hr = com.callOpenKey(keyPtr, subSeg, outCell)
                if (hr < 0) return null
                val raw = ffm.getAddress(outCell, 0L)
                return if (ffm.isNull(raw)) null else raw
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun dispose() {
            com.release(spVoice)
        }
    }

    private fun loadOle32Binding(helper: JvmTtsFfmHelper?): Ole32ComBinding? {
        if (helper == null) return null
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        if ("win" !in osName) return null
        val ole32 = helper.loadLibraryOrNull("ole32.dll") ?: helper.loadLibraryOrNull("ole32") ?: return null
        val fnCoInit = helper.downcall(ole32, "CoInitializeEx", helper.layoutInt, helper.layoutAddress, helper.layoutInt)
            ?: return null
        val fnCoCreate = helper.downcall(
            ole32,
            "CoCreateInstance",
            helper.layoutInt,
            helper.layoutAddress,
            helper.layoutAddress,
            helper.layoutInt,
            helper.layoutAddress,
            helper.layoutAddress
        ) ?: return null
        val fnCoFree = helper.downcall(ole32, "CoTaskMemFree", null, helper.layoutAddress) ?: return null
        val fnCoUninit = helper.downcall(ole32, "CoUninitialize", null)
        val kernel32 = helper.loadLibraryOrNull("kernel32.dll") ?: helper.loadLibraryOrNull("kernel32")
        val fnLcid = kernel32?.let {
            helper.downcall(it, "LCIDToLocaleName", helper.layoutInt, helper.layoutInt, helper.layoutAddress, helper.layoutInt, helper.layoutInt)
        }
        return Ole32ComBinding(
            ffm = helper,
            fnCoInitializeEx = fnCoInit,
            fnCoCreateInstance = fnCoCreate,
            fnCoTaskMemFree = fnCoFree,
            fnCoUninitialize = fnCoUninit,
            fnLcidToLocaleName = fnLcid,
            fnCallIUnknownPtr = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress),
            fnCallNoArgs = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress),
            fnCallOnePtr = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress, helper.layoutAddress),
            fnCallOneInt = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress, helper.layoutInt),
            fnCallOneShort = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress, helper.layoutShort),
            fnCallSpeak = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutInt,
                helper.layoutAddress
            ),
            fnCallGetStatus = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallGetStringValue = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallOpenKey = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallSetCategoryId = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutInt
            ),
            fnCallEnumTokens = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallEnumItem = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutInt,
                helper.layoutAddress
            )
        )
    }

    companion object {
        private val logger = NullLogger("genericui:text2speech:jvm-sapi")

        private const val COINIT_APARTMENTTHREADED: Int = 0x2
        private const val RPC_E_CHANGED_MODE: Int = 0x80010106.toInt()
        private const val CLSCTX_ALL: Int = 0x5
        private const val SPF_ASYNC: Int = 1
        private const val SPF_PURGEBEFORESPEAK: Int = 2
        private const val SPF_IS_NOT_XML: Int = 16
        private const val SPRS_DONE: Int = 1
        private const val SPCAT_VOICES: String = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\Voices"

        internal fun normalizedToSapiRate(rate: Float): Int {
            val clamped = rate.coerceIn(0.25f, 4.0f).toDouble()
            return ((ln(clamped) / ln(2.0)) * 5.0).roundToInt().coerceIn(-10, 10)
        }

        internal fun sapiRateToNormalized(sapiRate: Int): Float =
            2.0.pow(sapiRate.coerceIn(-10, 10) / 5.0).toFloat()
    }
}
