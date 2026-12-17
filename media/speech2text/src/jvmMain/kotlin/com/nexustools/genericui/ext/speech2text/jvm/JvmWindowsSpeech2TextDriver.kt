package com.nexustools.genericui.ext.speech2text.jvm

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import java.lang.invoke.MethodHandle
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * JVM Windows driver binding directly to Win32 SAPI 5 COM (`ole32.dll`,
 * `SPCAT_RECOGNIZERS`, `SpSharedRecognizer`, `ISpRecognizer`, `ISpRecoContext`,
 * `ISpRecoGrammar`) via JDK 22+ FFM (`java.lang.foreign`), with zero `powershell.exe`
 * CLI shell-outs.
 */
internal class JvmWindowsSpeech2TextDriver : JvmHostSpeech2TextDriver {

    private class ActiveSession(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        @Volatile var stoppedByCaller: Boolean = false,
        @Volatile var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "jvm-windows-sapi5"

    private val lock = KNodePlatformLock()
    private val com: Win32Sapi5RecoCom? = loadWin32Com(JvmS2tFfmHelper.getOrNull())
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
                disposed -> false to "Windows Speech2Text driver has been disposed."
                !supportedCached -> false to (unavailableReasonCached ?: "Windows SAPI 5 recognition is unavailable.")
                else -> true to null
            }
        }
        val activeCom = com
        if (!canRun || activeCom == null) {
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
            sessionId = sessionId,
            config = config,
            listener = listener
        )
        lock.withLock {
            activeSessions[sessionId] = session
        }

        val worker = Thread({
            runRecognitionThread(activeCom, session)
        }, "GenericUI-JvmWindowsS2T-$sessionId").apply { isDaemon = true }
        worker.start()
    }

    override fun stop(sessionId: String) {
        lock.withLock {
            activeSessions[sessionId]?.stoppedByCaller = true
        }
    }

    override fun abort(sessionId: String) {
        val session = lock.withLock {
            activeSessions[sessionId]?.also { it.abortedByCaller = true }
        } ?: return
        finishSession(
            session = session,
            emitEnd = true,
            errorCode = SpeechRecognitionErrorCode.ABORTED,
            errorMessage = "Speech recognition aborted."
        )
    }

    override fun dispose() {
        val sessions = lock.withLock {
            if (disposed) return
            disposed = true
            val list = activeSessions.values.toList()
            activeSessions.clear()
            list
        }
        for (session in sessions) {
            session.abortedByCaller = true
        }
    }

    private fun ensureProbed() {
        lock.withLock {
            if (probed) return
        }
        val probeExec = Executors.newSingleThreadExecutor { r ->
            Thread(r, "GenericUI-JvmWindowsS2T-Probe").apply { isDaemon = true }
        }
        val result = try {
            probeExec.submit(Callable { probeSapi5Support() }).get(5, TimeUnit.SECONDS)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Win32 SAPI 5 speech recognition probe failed: ${e.message}")
            ProbeResult(false, emptyList(), e.message ?: "Win32 SAPI 5 COM probe failed.")
        } finally {
            probeExec.shutdownNow()
        }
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
        val activeCom = com ?: return ProbeResult(
            supported = false,
            languages = emptyList(),
            reason = "Win32 ole32.dll COM or JDK 22+ FFM native access is unavailable."
        )
        if (!activeCom.coInitializeSta()) {
            return ProbeResult(false, emptyList(), "CoInitializeEx(COINIT_APARTMENTTHREADED) failed.")
        }
        return try {
            val langs = activeCom.enumerateRecognizerLanguages()
            val reco = activeCom.createSharedRecognizer()
            if (reco == null) {
                ProbeResult(
                    supported = false,
                    languages = langs,
                    reason = "Windows SAPI 5 SharedRecognizer COM service is unavailable on this host."
                )
            } else {
                activeCom.release(reco)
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
            activeCom.coUninitialize()
        }
    }

    private fun runRecognitionThread(activeCom: Win32Sapi5RecoCom, session: ActiveSession) {
        if (!activeCom.coInitializeSta()) {
            finishSession(
                session = session,
                emitEnd = true,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = "CoInitializeEx failed on Windows recognition thread."
            )
            return
        }

        var reco: Any? = null
        var ctx: Any? = null
        var grammar: Any? = null

        try {
            reco = activeCom.createSharedRecognizer()
            if (reco == null) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "Failed to create SAPI 5 SpSharedRecognizer."
                )
                return
            }

            ctx = activeCom.recognizerCreateContext(reco)
            if (ctx == null) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "ISpRecognizer::CreateRecoContext failed."
                )
                return
            }

            if (!activeCom.contextSetInterest(ctx) || !activeCom.contextSetNotifyWin32Event(ctx)) {
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "Failed configuring SAPI 5 recognition notifications."
                )
                return
            }

            activeCom.contextSetMaxAlternates(ctx, session.config.maxAlternatives.coerceIn(1, 10))
            grammar = activeCom.contextCreateGrammar(ctx, 1L)
            if (grammar == null || !activeCom.grammarLoadDictation(grammar) || !activeCom.grammarSetDictationState(grammar, true)) {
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
                val (isEnded, isDisposed) = lock.withLock { session.ended to disposed }
                if (session.abortedByCaller || isEnded || isDisposed) break
                if (session.stoppedByCaller) {
                    activeCom.grammarSetDictationState(grammar, false)
                    break
                }

                activeCom.contextWaitForNotifyEvent(ctx, 100)
                val events = activeCom.contextGetEvents(ctx)
                var gotFinalAndStop = false
                for (evt in events) {
                    when (evt.eventId) {
                        Win32Sapi5RecoCom.SPEI_SOUND_START -> {
                            if (!audioStarted) {
                                audioStarted = true
                                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.AUDIO_START))
                            }
                            if (!soundStarted) {
                                soundStarted = true
                                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_START))
                            }
                        }
                        Win32Sapi5RecoCom.SPEI_SOUND_END -> {
                            if (soundStarted) {
                                soundStarted = false
                                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_END))
                            }
                        }
                        Win32Sapi5RecoCom.SPEI_HYPOTHESIS -> {
                            if (session.config.interimResults && !evt.transcript.isNullOrBlank()) {
                                val item = SpeechRecognitionResultItem(
                                    alternatives = listOf(SpeechRecognitionAlternative(evt.transcript, 0f)),
                                    isFinal = false
                                )
                                val (resList, resIdx) = lock.withLock {
                                    (session.accumulatedResults + item) to session.accumulatedResults.size
                                }
                                emitEvent(
                                    session,
                                    SpeechRecognitionEvent(
                                        kind = SpeechRecognitionEventKind.RESULT,
                                        results = resList,
                                        resultIndex = resIdx
                                    )
                                )
                            }
                        }
                        Win32Sapi5RecoCom.SPEI_RECOGNITION -> {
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
                                val (resList, resIdx) = lock.withLock {
                                    val idx = session.accumulatedResults.size
                                    session.accumulatedResults.add(item)
                                    session.accumulatedResults.toList() to idx
                                }
                                emitEvent(
                                    session,
                                    SpeechRecognitionEvent(
                                        kind = SpeechRecognitionEventKind.RESULT,
                                        results = resList,
                                        resultIndex = resIdx
                                    )
                                )
                            }
                            if (!session.config.continuous) {
                                gotFinalAndStop = true
                            }
                        }
                    }
                }
                if (gotFinalAndStop) {
                    activeCom.grammarSetDictationState(grammar, false)
                    break
                }
            }

            if (soundStarted) {
                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_END))
            }
            if (audioStarted) {
                emitEvent(session, SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.AUDIO_END))
            }
            if (!lock.withLock { session.ended } && !session.abortedByCaller) {
                finishSession(session, emitEnd = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Win32 SAPI 5 recognition thread error: ${e.message}", e)
            finishSession(
                session = session,
                emitEnd = true,
                errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                errorMessage = e.message ?: "Win32 SAPI 5 recognition failure."
            )
        } finally {
            grammar?.let { g ->
                activeCom.grammarSetDictationState(g, false)
                activeCom.release(g)
            }
            ctx?.let { activeCom.release(it) }
            reco?.let { activeCom.release(it) }
            lock.withLock { activeSessions.remove(session.sessionId) }
            activeCom.coUninitialize()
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

    private data class ParsedSapiEvent(
        val eventId: Int,
        val transcript: String?,
        val alternatives: List<String>
    )

    private class Win32Sapi5RecoCom(
        private val ffm: JvmS2tFfmHelper,
        private val fnCoInit: MethodHandle,
        private val fnCoCreate: MethodHandle,
        private val fnCoFree: MethodHandle,
        private val fnCoUninit: MethodHandle?,
        private val fnLcid: MethodHandle?,
        private val fnCallIUnknown: MethodHandle,
        private val fnCallNoArgs: MethodHandle,
        private val fnCallOnePtr: MethodHandle,
        private val fnCallOneInt: MethodHandle,
        private val fnCallLongOnePtr: MethodHandle,
        private val fnCallTwoLongs: MethodHandle,
        private val fnCallGetEvents: MethodHandle,
        private val fnCallGetText: MethodHandle,
        private val fnCallGetAlternates: MethodHandle,
        private val fnCallSetCatId: MethodHandle,
        private val fnCallEnumTokens: MethodHandle,
        private val fnCallEnumItem: MethodHandle,
        private val fnCallGetStringValue: MethodHandle,
        private val fnCallOpenKey: MethodHandle
    ) {
        fun coInitializeSta(): Boolean {
            val hr = fnCoInit.invoke(ffm.nullSegment, COINIT_APARTMENTTHREADED) as Int
            return hr >= 0 || hr == RPC_E_CHANGED_MODE
        }

        fun coUninitialize() {
            fnCoUninit?.invoke()
        }

        fun release(comPtr: Any?) {
            if (comPtr == null || ffm.isNull(comPtr)) return
            val fn = vtableSlot(comPtr, 2) ?: return
            fnCallIUnknown.invoke(fn, comPtr)
        }

        fun createSharedRecognizer(): Any? {
            val arena = ffm.newSharedArena()
            try {
                val clsid = allocGuid(arena, 0x3BEE4890, 0x4FE9, 0x4A37, 0x8C, 0x1E, 0x5E, 0x7E, 0x12, 0x79, 0x1C, 0x1F)
                val iid = allocGuid(arena, 0xC2B5F241.toInt(), 0xDAA0, 0x4507, 0x9E, 0x16, 0x5A, 0x1E, 0xAA, 0x2B, 0x7A, 0x5C)
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCoCreate.invoke(clsid, ffm.nullSegment, CLSCTX_ALL, iid, outPtr) as Int
                if (hr < 0) return null
                val raw = ffm.getAddress(outPtr, 0L)
                return if (ffm.isNull(raw)) null else raw
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun recognizerCreateContext(reco: Any): Any? {
            val arena = ffm.newSharedArena()
            try {
                val fn = vtableSlot(reco, 12) ?: return null
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCallOnePtr.invoke(fn, reco, outPtr) as Int
                if (hr < 0) return null
                val raw = ffm.getAddress(outPtr, 0L)
                return if (ffm.isNull(raw)) null else raw
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun contextSetInterest(ctx: Any): Boolean {
            val fn = vtableSlot(ctx, 10) ?: return false
            return (fnCallTwoLongs.invoke(fn, ctx, SPFEI_SR_INTEREST, SPFEI_SR_INTEREST) as Int) >= 0
        }

        fun contextSetNotifyWin32Event(ctx: Any): Boolean {
            val fn = vtableSlot(ctx, 7) ?: return false
            return (fnCallNoArgs.invoke(fn, ctx) as Int) >= 0
        }

        fun contextWaitForNotifyEvent(ctx: Any, timeoutMs: Int) {
            val fn = vtableSlot(ctx, 8) ?: return
            fnCallOneInt.invoke(fn, ctx, timeoutMs)
        }

        fun contextSetMaxAlternates(ctx: Any, maxAlt: Int) {
            val fn = vtableSlot(ctx, 17) ?: return
            fnCallOneInt.invoke(fn, ctx, maxAlt)
        }

        fun contextCreateGrammar(ctx: Any, grammarId: Long): Any? {
            val arena = ffm.newSharedArena()
            try {
                val fn = vtableSlot(ctx, 14) ?: return null
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCallLongOnePtr.invoke(fn, ctx, grammarId, outPtr) as Int
                if (hr < 0) return null
                val raw = ffm.getAddress(outPtr, 0L)
                return if (ffm.isNull(raw)) null else raw
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun grammarLoadDictation(grammar: Any): Boolean {
            val fn = vtableSlot(grammar, 20) ?: return false
            val fnLoad = ffm.downcallUnbound(
                ffm.layoutInt,
                ffm.layoutAddress,
                ffm.layoutAddress,
                ffm.layoutAddress,
                ffm.layoutInt
            )
            return (fnLoad.invoke(fn, grammar, ffm.nullSegment, 1) as Int) >= 0
        }

        fun grammarSetDictationState(grammar: Any, active: Boolean): Boolean {
            val fn = vtableSlot(grammar, 22) ?: return false
            return (fnCallOneInt.invoke(fn, grammar, if (active) 1 else 0) as Int) >= 0
        }

        fun contextGetEvents(ctx: Any): List<ParsedSapiEvent> {
            val fn = vtableSlot(ctx, 11) ?: return emptyList()
            val arena = ffm.newSharedArena()
            try {
                val count = 16
                val buf = ffm.allocate(arena, (SPEVENT_SIZE_BYTES * count).toLong(), 8L)
                ffm.fillZero(buf)
                val fetchedCell = ffm.allocateIntCell(arena, 0)
                val hr = fnCallGetEvents.invoke(fn, ctx, count, buf, fetchedCell) as Int
                val fetched = ffm.getInt(fetchedCell, 0L)
                if (hr < 0 || fetched <= 0) return emptyList()

                val parsed = ArrayList<ParsedSapiEvent>(fetched)
                for (i in 0 until fetched.coerceAtMost(count)) {
                    val base = (i * SPEVENT_SIZE_BYTES).toLong()
                    val eventId = ffm.getShort(buf, base).toInt() and 0xFFFF
                    val lParamType = ffm.getShort(buf, base + 2L).toInt() and 0xFFFF
                    val lParamAddr = ffm.getAddress(buf, base + 24L)
                    var transcript: String? = null
                    val alts = mutableListOf<String>()
                    if (lParamType == SPET_LPARAM_IS_OBJECT && !ffm.isNull(lParamAddr)) {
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
                return parsed
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun phraseGetText(phrasePtr: Any): String? {
            val fn = vtableSlot(phrasePtr, 5) ?: return null
            val arena = ffm.newSharedArena()
            try {
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCallGetText.invoke(fn, phrasePtr, 0, -1, 1, outPtr, ffm.nullSegment) as Int
                val raw = ffm.getAddress(outPtr, 0L)
                try {
                    return if (hr >= 0 && !ffm.isNull(raw)) ffm.readUtf16(raw) else null
                } finally {
                    if (!ffm.isNull(raw)) fnCoFree.invoke(raw)
                }
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun recoResultGetAlternates(resultPtr: Any): List<String> {
            val fn = vtableSlot(resultPtr, 8) ?: return emptyList()
            val arena = ffm.newSharedArena()
            try {
                val maxAlt = 5
                val altsBuf = ffm.allocate(arena, maxAlt.toLong() * ffm.addressByteSize, ffm.addressByteSize)
                ffm.fillZero(altsBuf)
                val returnedCell = ffm.allocateIntCell(arena, 0)
                val hr = fnCallGetAlternates.invoke(fn, resultPtr, 0, -1, maxAlt, altsBuf, returnedCell) as Int
                if (hr < 0) return emptyList()
                val returned = ffm.getInt(returnedCell, 0L).coerceIn(0, maxAlt)
                val list = ArrayList<String>(returned)
                for (i in 0 until returned) {
                    val alt = ffm.getAddress(altsBuf, i.toLong() * ffm.addressByteSize)
                    if (ffm.isNull(alt)) continue
                    try {
                        phraseGetText(alt)?.takeIf { it.isNotBlank() }?.let { list.add(it) }
                    } finally {
                        release(alt)
                    }
                }
                return list
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun enumerateRecognizerLanguages(): List<String> {
            val category = coCreateCategory() ?: return emptyList()
            try {
                val arena = ffm.newSharedArena()
                val enumTokens: Any? = try {
                    val setCatFn = vtableSlot(category, 15) ?: return emptyList()
                    val catSeg = ffm.allocateUtf16(arena, SPCAT_RECOGNIZERS)
                    if ((fnCallSetCatId.invoke(setCatFn, category, catSeg, 0) as Int) < 0) return emptyList()

                    val enumFn = vtableSlot(category, 18) ?: return emptyList()
                    val enumCell = ffm.allocatePointerCell(arena)
                    val hr = fnCallEnumTokens.invoke(enumFn, category, ffm.nullSegment, ffm.nullSegment, enumCell) as Int
                    val raw = ffm.getAddress(enumCell, 0L)
                    if (hr >= 0 && !ffm.isNull(raw)) raw else null
                } finally {
                    ffm.closeArena(arena)
                }
                if (enumTokens == null) return emptyList()

                try {
                    val countArena = ffm.newSharedArena()
                    val count = try {
                        val fnCount = vtableSlot(enumTokens, 8) ?: return emptyList()
                        val countCell = ffm.allocateIntCell(countArena, 0)
                        if ((fnCallOnePtr.invoke(fnCount, enumTokens, countCell) as Int) >= 0) {
                            ffm.getInt(countCell, 0L).coerceAtLeast(0)
                        } else {
                            0
                        }
                    } finally {
                        ffm.closeArena(countArena)
                    }

                    val langs = LinkedHashSet<String>()
                    for (i in 0 until count) {
                        val tokArena = ffm.newSharedArena()
                        val tokenPtr = try {
                            val fnItem = vtableSlot(enumTokens, 7) ?: continue
                            val tokCell = ffm.allocatePointerCell(tokArena)
                            val hr = fnCallEnumItem.invoke(fnItem, enumTokens, i, tokCell) as Int
                            val raw = ffm.getAddress(tokCell, 0L)
                            if (hr >= 0 && !ffm.isNull(raw)) raw else null
                        } finally {
                            ffm.closeArena(tokArena)
                        } ?: continue

                        try {
                            val attrKey = openDataKey(tokenPtr, "Attributes")
                            if (attrKey != null) {
                                try {
                                    val rawLang = readDataKeyString(attrKey, "Language")
                                    rawLang?.split(';')?.forEach { part ->
                                        resolveLanguageTag(part.trim())?.let { langs.add(it) }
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

        private fun coCreateCategory(): Any? {
            val arena = ffm.newSharedArena()
            try {
                val clsid = allocGuid(arena, 0xA910187F.toInt(), 0x0C7A, 0x45AC, 0x92, 0xCC, 0x59, 0xED, 0xAF, 0xB7, 0x7B, 0x53)
                val iid = allocGuid(arena, 0x2D3D3845, 0x39AF, 0x4850, 0xBB, 0xF9, 0x40, 0xB4, 0x97, 0x80, 0x01, 0x1D)
                val outPtr = ffm.allocatePointerCell(arena)
                val hr = fnCoCreate.invoke(clsid, ffm.nullSegment, CLSCTX_ALL, iid, outPtr) as Int
                val raw = ffm.getAddress(outPtr, 0L)
                return if (hr >= 0 && !ffm.isNull(raw)) raw else null
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun openDataKey(keyPtr: Any, subKeyName: String): Any? {
            val fn = vtableSlot(keyPtr, 9) ?: return null
            val arena = ffm.newSharedArena()
            try {
                val outCell = ffm.allocatePointerCell(arena)
                val hr = fnCallOpenKey.invoke(fn, keyPtr, ffm.allocateUtf16(arena, subKeyName), outCell) as Int
                val raw = ffm.getAddress(outCell, 0L)
                return if (hr >= 0 && !ffm.isNull(raw)) raw else null
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun readDataKeyString(keyPtr: Any, valueName: String): String? {
            val fn = vtableSlot(keyPtr, 6) ?: return null
            val arena = ffm.newSharedArena()
            try {
                val outCell = ffm.allocatePointerCell(arena)
                val hr = fnCallGetStringValue.invoke(fn, keyPtr, ffm.allocateUtf16(arena, valueName), outCell) as Int
                val raw = ffm.getAddress(outCell, 0L)
                try {
                    return if (hr >= 0 && !ffm.isNull(raw)) ffm.readUtf16(raw) else null
                } finally {
                    if (!ffm.isNull(raw)) fnCoFree.invoke(raw)
                }
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun resolveLanguageTag(token: String): String? {
            if (token.isEmpty()) return null
            if ('-' in token || '_' in token) return token.replace('_', '-')
            val lcid = token.toIntOrNull(16) ?: return null
            val fn = fnLcid ?: return null
            val arena = ffm.newSharedArena()
            try {
                val buf = ffm.allocate(arena, 86L * 2L, 2L)
                ffm.fillZero(buf)
                val len = fn.invoke(lcid, buf, 85, 0) as Int
                if (len > 1) {
                    return ffm.readUtf16(buf, 86L * 2L)?.trim()?.takeIf { it.isNotEmpty() }
                }
            } finally {
                ffm.closeArena(arena)
            }
            return null
        }

        private fun vtableSlot(comPtr: Any, index: Int): Any? {
            if (ffm.isNull(comPtr)) return null
            val header = ffm.reinterpret(comPtr, ffm.addressByteSize)
            val vtbl = ffm.getAddress(header, 0L)
            if (ffm.isNull(vtbl)) return null
            val bounded = ffm.reinterpret(vtbl, (index + 1).toLong() * ffm.addressByteSize)
            val fn = ffm.getAddress(bounded, index.toLong() * ffm.addressByteSize)
            return if (ffm.isNull(fn)) null else fn
        }

        private fun allocGuid(arena: Any, d1: Int, d2: Int, d3: Int, vararg b: Int): Any {
            val seg = ffm.allocate(arena, 16L, 4L)
            ffm.setInt(seg, 0L, d1)
            ffm.setShort(seg, 4L, d2.toShort())
            ffm.setShort(seg, 6L, d3.toShort())
            for (i in 0 until 8) {
                ffm.setByte(seg, 8L + i, b[i].toByte())
            }
            return seg
        }

        companion object {
            const val COINIT_APARTMENTTHREADED: Int = 0x2
            const val RPC_E_CHANGED_MODE: Int = 0x80010106.toInt()
            const val CLSCTX_ALL: Int = 0x5
            const val SPEI_SOUND_START: Int = 35
            const val SPEI_SOUND_END: Int = 36
            const val SPEI_RECOGNITION: Int = 38
            const val SPEI_HYPOTHESIS: Int = 39
            const val SPET_LPARAM_IS_OBJECT: Int = 2
            const val SPFEI_FLAGCHECK: Long = (1L shl 30) or (1L shl 33)
            const val SPFEI_SR_INTEREST: Long =
                (1L shl 34) or (1L shl 35) or (1L shl 36) or (1L shl 38) or (1L shl 39) or SPFEI_FLAGCHECK
            const val SPEVENT_SIZE_BYTES: Int = 32
            const val SPCAT_RECOGNIZERS: String = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\Recognizers"
        }
    }

    private fun loadWin32Com(helper: JvmS2tFfmHelper?): Win32Sapi5RecoCom? {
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
        return Win32Sapi5RecoCom(
            ffm = helper,
            fnCoInit = fnCoInit,
            fnCoCreate = fnCoCreate,
            fnCoFree = fnCoFree,
            fnCoUninit = fnCoUninit,
            fnLcid = fnLcid,
            fnCallIUnknown = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress),
            fnCallNoArgs = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress),
            fnCallOnePtr = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress, helper.layoutAddress),
            fnCallOneInt = helper.downcallUnbound(helper.layoutInt, helper.layoutAddress, helper.layoutAddress, helper.layoutInt),
            fnCallLongOnePtr = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutLong,
                helper.layoutAddress
            ),
            fnCallTwoLongs = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutLong,
                helper.layoutLong
            ),
            fnCallGetEvents = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallGetText = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutInt,
                helper.layoutInt,
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallGetAlternates = helper.downcallUnbound(
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress,
                helper.layoutInt,
                helper.layoutInt,
                helper.layoutInt,
                helper.layoutAddress,
                helper.layoutAddress
            ),
            fnCallSetCatId = helper.downcallUnbound(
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
            )
        )
    }

    companion object {
        private val logger = NullLogger("genericui:speech2text:jvm-sapi5")
    }
}
