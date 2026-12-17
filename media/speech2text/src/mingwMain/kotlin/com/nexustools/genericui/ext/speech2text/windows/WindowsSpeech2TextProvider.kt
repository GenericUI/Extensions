@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.windows

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.windows.CloseHandle
import platform.windows.CreateThread
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HANDLE
import platform.windows.HRESULT
import platform.windows.LoadLibraryW
import platform.windows.ULONG
import platform.windows.WaitForSingleObject

/**
 * Windows native (`mingwMain`) [Speech2TextProvider] binding directly to Win32 SAPI 5 COM
 * (`ole32.dll`, `SpObjectTokenCategory` `SPCAT_RECOGNIZERS`, `SpSharedRecognizer`,
 * `ISpRecognizer`, `ISpRecoContext`, `ISpRecoGrammar`) with zero `powershell.exe` shell-outs.
 */
internal class WindowsSpeech2TextProvider : Speech2TextProvider {

    private class ActiveSession(
        val owner: WindowsSpeech2TextProvider,
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        var threadHandle: HANDLE? = null,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var stoppedByCaller: Boolean = false,
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "windows-sapi5"

    private val lock = KNodePlatformLock()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var probed: Boolean = false
    private var supportedCached: Boolean = false
    private var unavailableReasonCached: String? = null
    private var languagesCached: List<String> = emptyList()
    private var disposed: Boolean = false

    override val isSupported: Boolean
        get() {
            ensureProbed()
            return lock.withLock { !disposed && supportedCached }
        }

    override val unavailableReason: String?
        get() {
            ensureProbed()
            return lock.withLock { unavailableReasonCached }
        }

    override fun supportedLanguages(): List<String> {
        ensureProbed()
        return lock.withLock { languagesCached }
    }

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        ensureProbed()
        val (canRun, reason) = lock.withLock {
            when {
                disposed -> false to "Windows Speech2TextProvider has been disposed."
                !supportedCached -> false to (unavailableReasonCached ?: "Windows SAPI 5 recognition is unavailable.")
                else -> true to null
            }
        }
        if (!canRun) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = reason ?: "Windows speech recognition service unavailable."
                )
            }
            return
        }

        val session = ActiveSession(
            owner = this,
            sessionId = sessionId,
            config = config,
            listener = listener
        )
        lock.withLock {
            activeSessions[sessionId] = session
        }

        val ref = StableRef.create(session)
        val threadProc = staticCFunction { arg: COpaquePointer? ->
            val sRef = arg?.asStableRef<ActiveSession>()
            val sess = sRef?.get()
            try {
                sess?.owner?.runSessionThread(sess)
            } finally {
                sRef?.dispose()
            }
            0u
        }
        val handle = memScoped {
            val tid = alloc<UIntVar>()
            CreateThread(null, 0u, threadProc, ref.asCPointer(), 0u, tid.ptr)
        }
        if (handle == null) {
            ref.dispose()
            lock.withLock { activeSessions.remove(sessionId) }
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "CreateThread failed starting Windows SAPI 5 recognition thread."
                )
            }
            return
        }
        lock.withLock {
            session.threadHandle = handle
        }
    }

    override fun stop(sessionId: String) {
        lock.withLock {
            activeSessions[sessionId]?.stoppedByCaller = true
        }
    }

    override fun abort(sessionId: String) {
        val session = lock.withLock {
            activeSessions[sessionId]?.also {
                it.abortedByCaller = true
            }
        } ?: return
        finishSession(
            session = session,
            emitEnd = true,
            errorCode = SpeechRecognitionErrorCode.ABORTED,
            errorMessage = "Speech recognition aborted."
        )
    }

    override fun dispose() {
        val toClose = lock.withLock {
            if (disposed) return
            disposed = true
            val list = activeSessions.values.toList()
            activeSessions.clear()
            list
        }
        for (sess in toClose) {
            sess.abortedByCaller = true
            sess.threadHandle?.let { h ->
                WaitForSingleObject(h, 500u)
                CloseHandle(h)
                sess.threadHandle = null
            }
        }
    }

    private fun ensureProbed() {
        lock.withLock {
            if (probed) return
        }
        val result = probeSapi5Support()
        lock.withLock {
            if (!probed) {
                probed = true
                supportedCached = result.supported
                languagesCached = result.languages
                unavailableReasonCached = result.reason
            }
        }
    }

    private data class ProbeResult(
        val supported: Boolean,
        val languages: List<String>,
        val reason: String?
    )

    private fun probeSapi5Support(): ProbeResult {
        if (!Sapi5Com.ensureLoaded()) {
            return ProbeResult(false, emptyList(), "Win32 ole32.dll COM runtime unavailable.")
        }
        if (!Sapi5Com.coInitializeSta()) {
            return ProbeResult(false, emptyList(), "CoInitializeEx(COINIT_APARTMENTTHREADED) failed.")
        }
        return try {
            val langs = Sapi5Com.enumerateRecognizerLanguages()
            val reco = Sapi5Com.createSharedRecognizer()
            if (reco == null) {
                ProbeResult(
                    supported = false,
                    languages = langs,
                    reason = "Windows SAPI 5 SharedRecognizer COM service is unavailable on this host."
                )
            } else {
                Sapi5Com.release(reco)
                if (langs.isEmpty()) {
                    ProbeResult(
                        supported = false,
                        languages = emptyList(),
                        reason = "No Windows SAPI 5 speech recognition profiles are installed."
                    )
                } else {
                    ProbeResult(true, langs, null)
                }
            }
        } finally {
            Sapi5Com.coUninitialize()
        }
    }

    private fun runSessionThread(session: ActiveSession) {
        if (!Sapi5Com.coInitializeSta()) {
            finishSession(
                session = session,
                emitEnd = true,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = "CoInitializeEx failed on Windows recognition thread."
            )
            return
        }

        var reco: COpaquePointer? = null
        var ctx: COpaquePointer? = null
        var grammar: COpaquePointer? = null

        try {
            reco = Sapi5Com.createSharedRecognizer()
            if (reco == null) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "Failed to create SAPI 5 SpSharedRecognizer."
                )
                return
            }

            ctx = Sapi5Com.recognizerCreateContext(reco)
            if (ctx == null) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "ISpRecognizer::CreateRecoContext failed."
                )
                return
            }

            if (!Sapi5Com.contextSetInterest(ctx) || !Sapi5Com.contextSetNotifyWin32Event(ctx)) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "Failed configuring SAPI 5 recognition notifications."
                )
                return
            }

            Sapi5Com.contextSetMaxAlternates(ctx, session.config.maxAlternatives.coerceIn(1, 10).toUInt())

            grammar = Sapi5Com.contextCreateGrammar(ctx, 1UL)
            if (grammar == null || !Sapi5Com.grammarLoadDictation(grammar) || !Sapi5Com.grammarSetDictationState(grammar, true)) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.NO_SPEECH,
                    errorMessage = "Failed loading SAPI 5 dictation grammar."
                )
                return
            }

            emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.START))

            var audioStarted = false
            var soundStarted = false

            while (true) {
                val (isAborted, isStopped, isEnded, isDisposed) = lock.withLock {
                    Quad(session.abortedByCaller, session.stoppedByCaller, session.ended, disposed)
                }
                if (isAborted || isEnded || isDisposed) break
                if (isStopped) {
                    Sapi5Com.grammarSetDictationState(grammar, false)
                    break
                }

                Sapi5Com.contextWaitForNotifyEvent(ctx, 100u)
                val events = Sapi5Com.contextGetEvents(ctx)
                var gotFinalAndShouldStop = false
                for (evt in events) {
                    when (evt.eventId) {
                        Sapi5Com.SPEI_SOUND_START -> {
                            if (!audioStarted) {
                                audioStarted = true
                                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.AUDIO_START))
                            }
                            if (!soundStarted) {
                                soundStarted = true
                                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_START))
                            }
                        }
                        Sapi5Com.SPEI_SOUND_END -> {
                            if (soundStarted) {
                                soundStarted = false
                                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_END))
                            }
                        }
                        Sapi5Com.SPEI_HYPOTHESIS -> {
                            if (session.config.interimResults && !evt.transcript.isNullOrBlank()) {
                                val item = SpeechRecognitionResultItem(
                                    alternatives = listOf(SpeechRecognitionAlternative(evt.transcript, 0f)),
                                    isFinal = false
                                )
                                emitEvent(
                                    session,
                                    SpeechRecognitionEvent(
                                        kind = SpeechRecognitionEventKind.RESULT,
                                        results = lock.withLock { session.accumulatedResults + item },
                                        resultIndex = lock.withLock { session.accumulatedResults.size }
                                    )
                                )
                            }
                        }
                        Sapi5Com.SPEI_RECOGNITION -> {
                            val text = evt.transcript.orEmpty()
                            if (text.isNotEmpty()) {
                                val alts = if (evt.alternatives.isNotEmpty()) {
                                    evt.alternatives.map { SpeechRecognitionAlternative(it, 0f) }
                                } else {
                                    listOf(SpeechRecognitionAlternative(text, 0f))
                                }
                                val item = SpeechRecognitionResultItem(
                                    alternatives = alts.take(session.config.maxAlternatives.coerceAtLeast(1)),
                                    isFinal = true
                                )
                                val (snapshot, idx) = lock.withLock {
                                    val insertIdx = session.accumulatedResults.size
                                    session.accumulatedResults.add(item)
                                    session.accumulatedResults.toList() to insertIdx
                                }
                                emitEvent(
                                    session,
                                    SpeechRecognitionEvent(
                                        kind = SpeechRecognitionEventKind.RESULT,
                                        results = snapshot,
                                        resultIndex = idx
                                    )
                                )
                            }
                            if (!session.config.continuous) {
                                gotFinalAndShouldStop = true
                            }
                        }
                    }
                }
                if (gotFinalAndShouldStop) {
                    Sapi5Com.grammarSetDictationState(grammar, false)
                    break
                }
            }

            if (soundStarted) {
                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_END))
            }
            if (audioStarted) {
                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.AUDIO_END))
            }

            val alreadyEnded = lock.withLock { session.ended || session.abortedByCaller }
            if (!alreadyEnded) {
                finishSession(session, emitEnd = true)
            }
        } finally {
            grammar?.let { g ->
                Sapi5Com.grammarSetDictationState(g, false)
                Sapi5Com.release(g)
            }
            ctx?.let { Sapi5Com.release(it) }
            reco?.let { Sapi5Com.release(it) }
            lock.withLock {
                session.threadHandle?.let { h ->
                    CloseHandle(h)
                    session.threadHandle = null
                }
                activeSessions.remove(session.sessionId)
            }
            Sapi5Com.coUninitialize()
        }
    }

    private fun emitEvent(session: ActiveSession, event: SpeechRecognitionEvent) {
        GenericUiThreading.runOnLogic {
            session.listener.onSpeechRecognitionEvent(event)
        }
    }

    private fun finishSession(
        session: ActiveSession,
        emitEnd: Boolean,
        errorCode: SpeechRecognitionErrorCode? = null,
        errorMessage: String? = null
    ) {
        val shouldEmit = lock.withLock {
            if (session.ended) return@withLock false
            session.ended = true
            activeSessions.remove(session.sessionId)
            true
        }
        if (!shouldEmit) return

        GenericUiThreading.runOnLogic {
            if (errorCode != null) {
                session.listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = errorCode,
                        errorMessage = errorMessage
                    )
                )
            }
            if (emitEnd) {
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.END))
            }
        }
    }

    private data class Quad(val a: Boolean, val b: Boolean, val c: Boolean, val d: Boolean)

    private data class ParsedSapiEvent(
        val eventId: Int,
        val transcript: String?,
        val alternatives: List<String>
    )

    private object Sapi5Com {
        const val COINIT_APARTMENTTHREADED: UInt = 0x2u
        const val CLSCTX_ALL: UInt = 0x5u
        const val SPEI_END_SR_STREAM: Int = 34
        const val SPEI_SOUND_START: Int = 35
        const val SPEI_SOUND_END: Int = 36
        const val SPEI_RECOGNITION: Int = 38
        const val SPEI_HYPOTHESIS: Int = 39
        private const val SPET_LPARAM_IS_OBJECT: Int = 2
        private const val SPFEI_FLAGCHECK: ULong = (1uL shl 30) or (1uL shl 33)
        private const val SPFEI_SR_INTEREST: ULong = (1uL shl 34) or (1uL shl 35) or (1uL shl 36) or (1uL shl 38) or (1uL shl 39) or SPFEI_FLAGCHECK
        private const val SPCAT_RECOGNIZERS = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\Recognizers"
        private const val SPEVENT_SIZE_BYTES = 32

        private val comLock = KNodePlatformLock()
        private var loaded = false
        private var fnCoInitializeEx: CPointer<CFunction<(COpaquePointer?, UInt) -> HRESULT>>? = null
        private var fnCoCreateInstance: CPointer<
            CFunction<(COpaquePointer?, COpaquePointer?, UInt, COpaquePointer?, CPointer<COpaquePointerVar>?) -> HRESULT>
            >? = null
        private var fnCoTaskMemFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
        private var fnCoUninitialize: CPointer<CFunction<() -> Unit>>? = null
        private var fnLcidToLocaleName: CPointer<CFunction<(UInt, CPointer<UShortVar>?, Int, UInt) -> Int>>? = null

        fun ensureLoaded(): Boolean = comLock.withLock {
            if (loaded) {
                return@withLock fnCoInitializeEx != null && fnCoCreateInstance != null && fnCoTaskMemFree != null
            }
            loaded = true
            val ole32 = LoadLibraryW("ole32.dll") ?: return@withLock false
            fnCoInitializeEx = GetProcAddress(ole32, "CoInitializeEx")?.reinterpret()
            fnCoCreateInstance = GetProcAddress(ole32, "CoCreateInstance")?.reinterpret()
            fnCoTaskMemFree = GetProcAddress(ole32, "CoTaskMemFree")?.reinterpret()
            fnCoUninitialize = GetProcAddress(ole32, "CoUninitialize")?.reinterpret()
            val kernel32 = GetModuleHandleW("kernel32.dll") ?: LoadLibraryW("kernel32.dll")
            if (kernel32 != null) {
                fnLcidToLocaleName = GetProcAddress(kernel32, "LCIDToLocaleName")?.reinterpret()
            }
            fnCoInitializeEx != null && fnCoCreateInstance != null && fnCoTaskMemFree != null
        }

        fun coInitializeSta(): Boolean {
            if (!ensureLoaded()) return false
            val hr = fnCoInitializeEx?.invoke(null, COINIT_APARTMENTTHREADED) ?: -1
            return hr >= 0 || hr == 0x80010106.toInt()
        }

        fun coUninitialize() {
            fnCoUninitialize?.invoke()
        }

        fun release(comPtr: COpaquePointer?) {
            if (comPtr == null) return
            val fn = vtableSlot(comPtr, 2)?.reinterpret<CFunction<(COpaquePointer?) -> ULONG>>() ?: return
            fn.invoke(comPtr)
        }

        fun createSharedRecognizer(): COpaquePointer? = memScoped {
            val coCreate = fnCoCreateInstance ?: return@memScoped null
            val clsid = allocGuid(0x3BEE4890u, 0x4FE9u, 0x4A37u, 0x8C, 0x1E, 0x5E, 0x7E, 0x12, 0x79, 0x1C, 0x1F)
            val iid = allocGuid(0xC2B5F241u, 0xDAA0u, 0x4507u, 0x9E, 0x16, 0x5A, 0x1E, 0xAA, 0x2B, 0x7A, 0x5C)
            val outPtr = alloc<COpaquePointerVar>()
            outPtr.value = null
            val hr = coCreate(clsid, null, CLSCTX_ALL, iid, outPtr.ptr)
            if (hr >= 0) outPtr.value else null
        }

        fun recognizerCreateContext(reco: COpaquePointer): COpaquePointer? = memScoped {
            val fn = vtableSlot(reco, 12)
                ?.reinterpret<CFunction<(COpaquePointer?, CPointer<COpaquePointerVar>?) -> HRESULT>>()
                ?: return@memScoped null
            val outCtx = alloc<COpaquePointerVar>()
            outCtx.value = null
            val hr = fn.invoke(reco, outCtx.ptr)
            if (hr >= 0) outCtx.value else null
        }

        fun contextSetInterest(ctx: COpaquePointer): Boolean {
            val fn = vtableSlot(ctx, 10)
                ?.reinterpret<CFunction<(COpaquePointer?, ULong, ULong) -> HRESULT>>()
                ?: return false
            return fn.invoke(ctx, SPFEI_SR_INTEREST, SPFEI_SR_INTEREST) >= 0
        }

        fun contextSetNotifyWin32Event(ctx: COpaquePointer): Boolean {
            val fn = vtableSlot(ctx, 7)
                ?.reinterpret<CFunction<(COpaquePointer?) -> HRESULT>>()
                ?: return false
            return fn.invoke(ctx) >= 0
        }

        fun contextWaitForNotifyEvent(ctx: COpaquePointer, timeoutMs: UInt) {
            val fn = vtableSlot(ctx, 8)
                ?.reinterpret<CFunction<(COpaquePointer?, UInt) -> HRESULT>>()
                ?: return
            fn.invoke(ctx, timeoutMs)
        }

        fun contextSetMaxAlternates(ctx: COpaquePointer, maxAlt: UInt) {
            val fn = vtableSlot(ctx, 17)
                ?.reinterpret<CFunction<(COpaquePointer?, UInt) -> HRESULT>>()
                ?: return
            fn.invoke(ctx, maxAlt)
        }

        fun contextCreateGrammar(ctx: COpaquePointer, grammarId: ULong): COpaquePointer? = memScoped {
            val fn = vtableSlot(ctx, 14)
                ?.reinterpret<CFunction<(COpaquePointer?, ULong, CPointer<COpaquePointerVar>?) -> HRESULT>>()
                ?: return@memScoped null
            val outGrammar = alloc<COpaquePointerVar>()
            outGrammar.value = null
            val hr = fn.invoke(ctx, grammarId, outGrammar.ptr)
            if (hr >= 0) outGrammar.value else null
        }

        fun grammarLoadDictation(grammar: COpaquePointer): Boolean {
            val fn = vtableSlot(grammar, 20)
                ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, Int) -> HRESULT>>()
                ?: return false
            return fn.invoke(grammar, null, 1 /* SPLO_DYNAMIC */) >= 0
        }

        fun grammarSetDictationState(grammar: COpaquePointer, active: Boolean): Boolean {
            val fn = vtableSlot(grammar, 22)
                ?.reinterpret<CFunction<(COpaquePointer?, Int) -> HRESULT>>()
                ?: return false
            return fn.invoke(grammar, if (active) 1 else 0) >= 0
        }

        fun contextGetEvents(ctx: COpaquePointer): List<ParsedSapiEvent> = memScoped {
            val fn = vtableSlot(ctx, 11)
                ?.reinterpret<CFunction<(COpaquePointer?, UInt, COpaquePointer?, CPointer<UIntVar>?) -> HRESULT>>()
                ?: return@memScoped emptyList()
            val count = 16
            val buf = allocArray<ByteVar>(SPEVENT_SIZE_BYTES * count)
            for (i in 0 until SPEVENT_SIZE_BYTES * count) buf[i] = 0
            val fetched = alloc<UIntVar>()
            fetched.value = 0u
            val hr = fn.invoke(ctx, count.toUInt(), buf, fetched.ptr)
            if (hr < 0 || fetched.value == 0u) return@memScoped emptyList()

            val parsed = ArrayList<ParsedSapiEvent>(fetched.value.toInt())
            for (i in 0 until fetched.value.toInt()) {
                val base = (buf + i * SPEVENT_SIZE_BYTES)!!
                val eventId = base.reinterpret<UShortVar>().pointed.value.toInt()
                val lParamType = (base + 2)!!.reinterpret<UShortVar>().pointed.value.toInt()
                val lParamAddr = (base + 24)!!.reinterpret<COpaquePointerVar>().pointed.value
                var transcript: String? = null
                val alts = mutableListOf<String>()
                if (lParamType == SPET_LPARAM_IS_OBJECT && lParamAddr != null) {
                    try {
                        if (eventId == SPEI_RECOGNITION || eventId == SPEI_HYPOTHESIS) {
                            transcript = phraseGetText(lParamAddr)
                            if (eventId == SPEI_RECOGNITION) {
                                alts.addAll(recoResultGetAlternates(lParamAddr))
                            }
                        }
                    } finally {
                        release(lParamAddr)
                    }
                }
                parsed.add(ParsedSapiEvent(eventId, transcript, alts))
            }
            parsed
        }

        private fun phraseGetText(phrasePtr: COpaquePointer): String? = memScoped {
            val fn = vtableSlot(phrasePtr, 5)
                ?.reinterpret<CFunction<(COpaquePointer?, UInt, UInt, Int, CPointer<CPointerVar<UShortVar>>?, COpaquePointer?) -> HRESULT>>()
                ?: return@memScoped null
            val outText = alloc<CPointerVar<UShortVar>>()
            outText.value = null
            val hr = fn.invoke(phrasePtr, 0u, 0xFFFFFFFFu, 1, outText.ptr, null)
            val raw = outText.value
            if (hr < 0 || raw == null) {
                raw?.let { fnCoTaskMemFree?.invoke(it) }
                return@memScoped null
            }
            readWideStringAndFree(raw)
        }

        private fun recoResultGetAlternates(resultPtr: COpaquePointer): List<String> = memScoped {
            val fn = vtableSlot(resultPtr, 8)
                ?.reinterpret<CFunction<(COpaquePointer?, UInt, UInt, UInt, CPointer<COpaquePointerVar>?, CPointer<UIntVar>?) -> HRESULT>>()
                ?: return@memScoped emptyList()
            val maxAlt = 5
            val altPtrs = allocArray<COpaquePointerVar>(maxAlt)
            for (i in 0 until maxAlt) altPtrs[i] = null
            val returned = alloc<UIntVar>()
            returned.value = 0u
            val hr = fn.invoke(resultPtr, 0u, 0xFFFFFFFFu, maxAlt.toUInt(), altPtrs, returned.ptr)
            if (hr < 0) return@memScoped emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until returned.value.toInt().coerceAtMost(maxAlt)) {
                val alt = altPtrs[i] ?: continue
                try {
                    phraseGetText(alt)?.takeIf { it.isNotBlank() }?.let { list.add(it) }
                } finally {
                    release(alt)
                }
            }
            list
        }

        fun enumerateRecognizerLanguages(): List<String> {
            val category = createSpObjectTokenCategory() ?: return emptyList()
            try {
                val setOk = memScoped {
                    val fn = vtableSlot(category, 15)
                        ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, Int) -> HRESULT>>()
                        ?: return@memScoped false
                    fn.invoke(category, allocWideString(SPCAT_RECOGNIZERS), 0) >= 0
                }
                if (!setOk) return emptyList()
                val enumTokens = memScoped {
                    val fn = vtableSlot(category, 18)
                        ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, CPointer<UShortVar>?, CPointer<COpaquePointerVar>?) -> HRESULT>>()
                        ?: return@memScoped null
                    val outEnum = alloc<COpaquePointerVar>()
                    outEnum.value = null
                    val hr = fn.invoke(category, null, null, outEnum.ptr)
                    if (hr >= 0) outEnum.value else null
                } ?: return emptyList()

                try {
                    val count = enumGetCount(enumTokens)
                    val langs = LinkedHashSet<String>()
                    for (i in 0 until count) {
                        val tokenPtr = enumGetItem(enumTokens, i.toUInt()) ?: continue
                        try {
                            val attrKey = dataKeyOpenKey(tokenPtr, "Attributes")
                            if (attrKey != null) {
                                try {
                                    val rawLang = dataKeyGetStringValue(attrKey, "Language")
                                    rawLang?.split(';')?.forEach { part ->
                                        val tag = resolveLanguageTag(part.trim())
                                        if (tag != null) langs.add(tag)
                                    }
                                } finally {
                                    release(attrKey)
                                }
                            }
                        } finally {
                            release(tokenPtr)
                        }
                    }
                    return langs.toList()
                } finally {
                    release(enumTokens)
                }
            } finally {
                release(category)
            }
        }

        private fun createSpObjectTokenCategory(): COpaquePointer? = memScoped {
            val coCreate = fnCoCreateInstance ?: return@memScoped null
            val clsid = allocGuid(0xA910187Fu, 0x0C7Au, 0x45ACu, 0x92, 0xCC, 0x59, 0xED, 0xAF, 0xB7, 0x7B, 0x53)
            val iid = allocGuid(0x2D3D3845u, 0x39AFu, 0x4850u, 0xBB, 0xF9, 0x40, 0xB4, 0x97, 0x80, 0x01, 0x1D)
            val outPtr = alloc<COpaquePointerVar>()
            outPtr.value = null
            val hr = coCreate(clsid, null, CLSCTX_ALL, iid, outPtr.ptr)
            if (hr >= 0) outPtr.value else null
        }

        private fun enumGetCount(enumPtr: COpaquePointer): Int = memScoped {
            val fn = vtableSlot(enumPtr, 8)
                ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UIntVar>?) -> HRESULT>>()
                ?: return@memScoped 0
            val outCount = alloc<UIntVar>()
            outCount.value = 0u
            val hr = fn.invoke(enumPtr, outCount.ptr)
            if (hr >= 0) outCount.value.toInt().coerceAtLeast(0) else 0
        }

        private fun enumGetItem(enumPtr: COpaquePointer, index: UInt): COpaquePointer? = memScoped {
            val fn = vtableSlot(enumPtr, 7)
                ?.reinterpret<CFunction<(COpaquePointer?, UInt, CPointer<COpaquePointerVar>?) -> HRESULT>>()
                ?: return@memScoped null
            val outTok = alloc<COpaquePointerVar>()
            outTok.value = null
            val hr = fn.invoke(enumPtr, index, outTok.ptr)
            if (hr >= 0) outTok.value else null
        }

        private fun dataKeyOpenKey(keyPtr: COpaquePointer, subKeyName: String): COpaquePointer? = memScoped {
            val fn = vtableSlot(keyPtr, 9)
                ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, CPointer<COpaquePointerVar>?) -> HRESULT>>()
                ?: return@memScoped null
            val outKey = alloc<COpaquePointerVar>()
            outKey.value = null
            val hr = fn.invoke(keyPtr, allocWideString(subKeyName), outKey.ptr)
            if (hr >= 0) outKey.value else null
        }

        private fun dataKeyGetStringValue(keyPtr: COpaquePointer, valueName: String?): String? = memScoped {
            val fn = vtableSlot(keyPtr, 6)
                ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, CPointer<CPointerVar<UShortVar>>?) -> HRESULT>>()
                ?: return@memScoped null
            val namePtr = valueName?.let { allocWideString(it) }
            val outStr = alloc<CPointerVar<UShortVar>>()
            outStr.value = null
            val hr = fn.invoke(keyPtr, namePtr, outStr.ptr)
            val raw = outStr.value
            if (hr < 0 || raw == null) {
                raw?.let { fnCoTaskMemFree?.invoke(it) }
                return@memScoped null
            }
            readWideStringAndFree(raw)
        }

        private fun resolveLanguageTag(token: String): String? {
            if (token.isEmpty()) return null
            if ('-' in token || '_' in token) return token.replace('_', '-')
            val lcid = token.toUIntOrNull(16) ?: return null
            val converter = fnLcidToLocaleName ?: return null
            memScoped {
                val buf = allocArray<UShortVar>(86)
                val len = converter.invoke(lcid, buf, 85, 0u)
                if (len > 1) {
                    val sb = StringBuilder()
                    var idx = 0
                    while (true) {
                        val code = buf[idx++].toInt()
                        if (code == 0) break
                        sb.append(code.toChar())
                    }
                    if (sb.isNotEmpty()) return sb.toString()
                }
            }
            return null
        }

        private fun vtableSlot(comPtr: COpaquePointer, index: Int): COpaquePointer? {
            val vtablePtr = comPtr.reinterpret<CPointerVar<COpaquePointerVar>>().pointed.value ?: return null
            return vtablePtr[index]
        }

        private fun MemScope.allocGuid(
            d1: UInt,
            d2: UShort,
            d3: UShort,
            vararg bytes: Int
        ): COpaquePointer {
            val buf = allocArray<ByteVar>(16)
            (buf + 0)!!.reinterpret<UIntVar>().pointed.value = d1
            (buf + 4)!!.reinterpret<UShortVar>().pointed.value = d2
            (buf + 6)!!.reinterpret<UShortVar>().pointed.value = d3
            for (i in 0 until 8) {
                buf[8 + i] = bytes[i].toByte()
            }
            return buf
        }

        private fun MemScope.allocWideString(value: String): CPointer<UShortVar> {
            val arr = allocArray<UShortVar>(value.length + 1)
            for (i in value.indices) {
                arr[i] = value[i].code.toUShort()
            }
            arr[value.length] = 0u
            return arr
        }

        private fun readWideStringAndFree(ptr: CPointer<UShortVar>): String {
            return try {
                val sb = StringBuilder()
                var idx = 0
                while (true) {
                    val code = ptr[idx++].toInt()
                    if (code == 0) break
                    sb.append(code.toChar())
                }
                sb.toString()
            } finally {
                fnCoTaskMemFree?.invoke(ptr)
            }
        }
    }
}
