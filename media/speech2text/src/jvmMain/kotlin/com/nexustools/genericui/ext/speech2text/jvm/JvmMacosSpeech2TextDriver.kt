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
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

/**
 * JVM macOS host driver binding directly to Apple `Speech.framework` (`SFSpeechRecognizer`,
 * `SFSpeechAudioBufferRecognitionRequest`), `Foundation.framework` (`NSBundle`, `NSLocale`),
 * and `AVFAudio.framework` (`AVAudioEngine`) via `libobjc.A.dylib` and JDK 22+ FFM
 * (`java.lang.foreign`), with zero `/usr/bin/swift` CLI shell-outs.
 *
 * Strictly checks `NSBundle.mainBundle` TCC usage description keys before touching
 * authorization or microphone capture so headless/unbundled JVMs never trigger TCC `SIGABRT`.
 */
internal class JvmMacosSpeech2TextDriver : JvmHostSpeech2TextDriver {

    private class ActiveSession(
        val token: Long,
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val recognizer: Any,
        val audioEngine: Any,
        val request: Any,
        val sessionArena: Any,
        var task: Any? = null,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    override val backendId: String = "jvm-macos-speech"

    private val lock = KNodePlatformLock()
    private val binding: MacosSpeechBinding? = MacosSpeechBinding.getOrNull()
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
                disposed -> false to "macOS Speech2Text driver has been disposed."
                !supportedCached -> false to (unavailableReasonCached ?: "Apple Speech framework is unavailable.")
                else -> true to null
            }
        }
        val activeBinding = binding
        if (!canRun || activeBinding == null) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = reason ?: "macOS Speech.framework unavailable."
                )
            }
            return
        }

        if (!activeBinding.hasRequiredPrivacyDescriptions()) {
            GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "NSSpeechRecognitionUsageDescription and NSMicrophoneUsageDescription Info.plist keys are required on macOS before starting microphone speech recognition."
                )
            }
            return
        }

        val authStatus = activeBinding.authorizationStatus()
        when (authStatus) {
            AUTH_DENIED, AUTH_RESTRICTED -> {
                GenericUiThreading.runOnLogic {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.NOT_ALLOWED,
                        errorMessage = "Speech recognition permission denied or restricted by macOS."
                    )
                }
                return
            }
            AUTH_NOT_DETERMINED -> {
                activeBinding.requestAuthorization { newStatus ->
                    val stillDisposed = lock.withLock { disposed }
                    if (stillDisposed) return@requestAuthorization
                    if (newStatus != AUTH_AUTHORIZED) {
                        GenericUiThreading.runOnLogic {
                            Speech2TextEventSupport.emitErrorAndEnd(
                                listener = listener,
                                errorCode = SpeechRecognitionErrorCode.NOT_ALLOWED,
                                errorMessage = "Speech recognition authorization was not granted."
                            )
                        }
                    } else {
                        beginAuthorizedRecognition(activeBinding, sessionId, config, listener)
                    }
                }
            }
            AUTH_AUTHORIZED -> beginAuthorizedRecognition(activeBinding, sessionId, config, listener)
            else -> GenericUiThreading.runOnLogic {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = "Unknown macOS SFSpeechRecognizer authorization status ($authStatus)."
                )
            }
        }
    }

    override fun stop(sessionId: String) {
        val activeBinding = binding ?: return
        val session = lock.withLock { activeSessions[sessionId] } ?: return
        activeBinding.withAutoreleasePool {
            activeBinding.stopAudioEngine(session.audioEngine)
            activeBinding.endAudioRequest(session.request)
        }
    }

    override fun abort(sessionId: String) {
        val session = lock.withLock { activeSessions[sessionId] } ?: return
        session.abortedByCaller = true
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
        for (sess in sessions) {
            sess.abortedByCaller = true
            cleanupSessionNative(sess)
        }
    }

    private fun ensureProbed() {
        lock.withLock {
            if (probed) return
        }
        val activeBinding = binding
        val (supported, langs, reason) = if (activeBinding == null) {
            Triple(
                false,
                emptyList(),
                "macOS Speech.framework or JDK 22+ FFM native access is unavailable."
            )
        } else {
            val locales = activeBinding.supportedLocales()
            if (locales.isEmpty()) {
                Triple(
                    false,
                    emptyList(),
                    "No SFSpeechRecognizer supported locales are available on this macOS host."
                )
            } else {
                Triple(true, locales, null)
            }
        }
        lock.withLock {
            if (!probed) {
                probed = true
                supportedCached = supported
                languagesCached = langs
                unavailableReasonCached = reason
            }
        }
    }

    private fun beginAuthorizedRecognition(
        activeBinding: MacosSpeechBinding,
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        activeBinding.withAutoreleasePool {
            val recognizer = activeBinding.createRecognizer(config.lang)
            if (recognizer == null || !activeBinding.isRecognizerAvailable(recognizer)) {
                recognizer?.let { activeBinding.release(it) }
                GenericUiThreading.runOnLogic {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.LANGUAGE_NOT_SUPPORTED,
                        errorMessage = "SFSpeechRecognizer is unavailable for locale '${config.lang ?: "system"}'."
                    )
                }
                return@withAutoreleasePool
            }

            val audioEngine = activeBinding.createAudioEngine()
            val request = activeBinding.createRecognitionRequest(config.interimResults)
            if (audioEngine == null || request == null) {
                audioEngine?.let { activeBinding.release(it) }
                request?.let { activeBinding.release(it) }
                activeBinding.release(recognizer)
                GenericUiThreading.runOnLogic {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                        errorMessage = "Failed initializing AVAudioEngine or SFSpeechAudioBufferRecognitionRequest."
                    )
                }
                return@withAutoreleasePool
            }

            val token = nextSessionToken.incrementAndGet()
            val arena = activeBinding.ffm.newSharedArena()
            val session = ActiveSession(
                token = token,
                sessionId = sessionId,
                config = config,
                listener = listener,
                recognizer = recognizer,
                audioEngine = audioEngine,
                request = request,
                sessionArena = arena
            )

            lock.withLock {
                if (disposed) {
                    cleanupSessionNative(session)
                    return@withAutoreleasePool
                }
                activeSessions[sessionId] = session
            }
            sessionsByToken[token] = session to this

            if (!activeBinding.installInputTapAndStartEngine(audioEngine, request, arena)) {
                sessionsByToken.remove(token)
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                    errorMessage = "Failed starting AVAudioEngine microphone capture."
                )
                return@withAutoreleasePool
            }

            val task = activeBinding.startRecognitionTask(recognizer, request, token, arena)
            if (task == null) {
                sessionsByToken.remove(token)
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.NETWORK,
                    errorMessage = "SFSpeechRecognizer failed to start recognition task."
                )
                return@withAutoreleasePool
            }
            activeBinding.retain(task)
            session.task = task

            GenericUiThreading.runOnLogic {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.START))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.AUDIO_START))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_START))
            }
        }
    }

    private fun handleRecognitionCallback(session: ActiveSession, resultPtr: Any?, errorPtr: Any?) {
        val activeBinding = binding ?: return
        val shouldIgnore = lock.withLock { disposed || session.ended || session.abortedByCaller }
        if (shouldIgnore) return

        activeBinding.withAutoreleasePool {
            if (resultPtr != null && !activeBinding.ffm.isNull(resultPtr)) {
                val (transcript, avgConfidence, isFinal) = activeBinding.extractTranscription(resultPtr)
                if (transcript.isNotEmpty() || isFinal) {
                    val item = SpeechRecognitionResultItem(
                        alternatives = listOf(SpeechRecognitionAlternative(transcript, avgConfidence)),
                        isFinal = isFinal
                    )
                    val (resultsSnapshot, idx) = lock.withLock {
                        if (isFinal) {
                            val insertIdx = session.accumulatedResults.size
                            session.accumulatedResults.add(item)
                            session.accumulatedResults.toList() to insertIdx
                        } else {
                            (session.accumulatedResults + item) to session.accumulatedResults.size
                        }
                    }
                    GenericUiThreading.runOnLogic {
                        session.listener.onSpeechRecognitionEvent(
                            SpeechRecognitionEvent(
                                kind = SpeechRecognitionEventKind.RESULT,
                                results = resultsSnapshot,
                                resultIndex = idx
                            )
                        )
                    }
                }
                if (isFinal) {
                    finishSession(session = session, emitEnd = true)
                    return@withAutoreleasePool
                }
            }

            if (errorPtr != null && !activeBinding.ffm.isNull(errorPtr)) {
                val desc = activeBinding.errorDescription(errorPtr)
                finishSession(
                    session = session,
                    emitEnd = true,
                    errorCode = SpeechRecognitionErrorCode.NO_SPEECH,
                    errorMessage = desc ?: "Apple Speech recognition error."
                )
            }
        }
    }

    private fun finishSession(
        session: ActiveSession,
        emitEnd: Boolean,
        errorCode: SpeechRecognitionErrorCode? = null,
        errorMessage: String? = null
    ) {
        val shouldFinish = lock.withLock {
            if (session.ended) return@withLock false
            session.ended = true
            activeSessions.remove(session.sessionId)
            true
        }
        if (!shouldFinish) return

        sessionsByToken.remove(session.token)
        cleanupSessionNative(session)

        GenericUiThreading.runOnLogic {
            session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.SOUND_END))
            session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(kind = SpeechRecognitionEventKind.AUDIO_END))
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

    private fun cleanupSessionNative(session: ActiveSession) {
        val activeBinding = binding ?: return
        activeBinding.withAutoreleasePool {
            session.task?.let { t ->
                if (session.abortedByCaller) activeBinding.cancelTask(t) else activeBinding.finishTask(t)
                activeBinding.release(t)
                session.task = null
            }
            activeBinding.stopAudioEngine(session.audioEngine)
            activeBinding.endAudioRequest(session.request)
            activeBinding.release(session.request)
            activeBinding.release(session.audioEngine)
            activeBinding.release(session.recognizer)
        }
        activeBinding.ffm.closeArena(session.sessionArena)
    }

    private data class TranscriptionData(
        val transcript: String,
        val confidence: Float,
        val isFinal: Boolean
    )

    private class MacosSpeechBinding private constructor(
        val ffm: JvmS2tFfmHelper,
        private val fnGetClass: MethodHandle,
        private val fnSelRegisterName: MethodHandle,
        private val fnRetain: MethodHandle,
        private val fnRelease: MethodHandle,
        private val fnPoolPush: MethodHandle?,
        private val fnPoolPop: MethodHandle?,
        private val concreteGlobalBlockSym: Any,
        private val msgPtr0: MethodHandle,
        private val msgPtr1Ptr: MethodHandle,
        private val msgPtr2Ptr: MethodHandle,
        private val msgPtr1Long: MethodHandle,
        private val msgPtr3PtrError: MethodHandle,
        private val msgLong0: MethodHandle,
        private val msgByte0: MethodHandle,
        private val msgFloat0: MethodHandle,
        private val msgVoid0: MethodHandle,
        private val msgVoid1Ptr: MethodHandle,
        private val msgVoid1Bool: MethodHandle,
        private val msgVoid1Long: MethodHandle,
        private val msgByte2PtrError: MethodHandle,
        private val msgVoidTapBlock: MethodHandle
    ) {
        private val clsNsString = getClass("NSString")
        private val clsNsBundle = getClass("NSBundle")
        private val clsNsLocale = getClass("NSLocale")
        private val clsSfSpeechRecognizer = getClass("SFSpeechRecognizer")
        private val clsSfRequest = getClass("SFSpeechAudioBufferRecognitionRequest")
        private val clsAvAudioEngine = getClass("AVAudioEngine")

        private val selAlloc = sel("alloc")
        private val selInit = sel("init")
        private val selInitWithLocale = sel("initWithLocale:")
        private val selStringWithUtf8 = sel("stringWithUTF8String:")
        private val selUtf8String = sel("UTF8String")
        private val selMainBundle = sel("mainBundle")
        private val selObjectForInfoKey = sel("objectForInfoDictionaryKey:")
        private val selSupportedLocales = sel("supportedLocales")
        private val selAllObjects = sel("allObjects")
        private val selCount = sel("count")
        private val selObjectAtIndex = sel("objectAtIndex:")
        private val selLocaleIdentifier = sel("localeIdentifier")
        private val selLocaleWithId = sel("localeWithLocaleIdentifier:")
        private val selAuthStatus = sel("authorizationStatus")
        private val selRequestAuth = sel("requestAuthorization:")
        private val selIsAvailable = sel("isAvailable")
        private val selSetReportPartial = sel("setShouldReportPartialResults:")
        private val selInputNode = sel("inputNode")
        private val selOutputFormatForBus = sel("outputFormatForBus:")
        private val selInstallTap = sel("installTapOnBus:bufferSize:format:block:")
        private val selRemoveTap = sel("removeTapOnBus:")
        private val selPrepare = sel("prepare")
        private val selStartAndReturnError = sel("startAndReturnError:")
        private val selStop = sel("stop")
        private val selEndAudio = sel("endAudio")
        private val selAppendPcmBuffer = sel("appendAudioPCMBuffer:")
        private val selRecTaskWithReq = sel("recognitionTaskWithRequest:resultHandler:")
        private val selCancel = sel("cancel")
        private val selFinish = sel("finish")
        private val selBestTranscription = sel("bestTranscription")
        private val selFormattedString = sel("formattedString")
        private val selSegments = sel("segments")
        private val selConfidence = sel("confidence")
        private val selIsFinal = sel("isFinal")
        private val selLocalizedDescription = sel("localizedDescription")

        fun <T> withAutoreleasePool(block: () -> T): T {
            val pool = fnPoolPush?.invoke()
            return try {
                block()
            } finally {
                if (pool != null && !ffm.isNull(pool)) {
                    fnPoolPop?.invoke(pool)
                }
            }
        }

        fun retain(obj: Any) {
            if (!ffm.isNull(obj)) fnRetain.invoke(obj)
        }

        fun release(obj: Any) {
            if (!ffm.isNull(obj)) fnRelease.invoke(obj)
        }

        fun hasRequiredPrivacyDescriptions(): Boolean = withAutoreleasePool {
            if (ffm.isNull(clsNsBundle)) return@withAutoreleasePool false
            val bundle = msgPtr0.invoke(clsNsBundle, selMainBundle)
            if (ffm.isNull(bundle)) return@withAutoreleasePool false
            val speechKey = createNsString("NSSpeechRecognitionUsageDescription") ?: return@withAutoreleasePool false
            val micKey = createNsString("NSMicrophoneUsageDescription") ?: return@withAutoreleasePool false
            val speechVal = nsStringToKotlin(msgPtr1Ptr.invoke(bundle, selObjectForInfoKey, speechKey))
            val micVal = nsStringToKotlin(msgPtr1Ptr.invoke(bundle, selObjectForInfoKey, micKey))
            !speechVal.isNullOrBlank() && !micVal.isNullOrBlank()
        }

        fun supportedLocales(): List<String> = withAutoreleasePool {
            if (ffm.isNull(clsSfSpeechRecognizer)) return@withAutoreleasePool emptyList()
            val setObj = msgPtr0.invoke(clsSfSpeechRecognizer, selSupportedLocales)
            if (ffm.isNull(setObj)) return@withAutoreleasePool emptyList()
            val arrObj = msgPtr0.invoke(setObj, selAllObjects)
            if (ffm.isNull(arrObj)) return@withAutoreleasePool emptyList()
            val count = (msgLong0.invoke(arrObj, selCount) as Long).toInt().coerceAtLeast(0)
            val result = LinkedHashSet<String>()
            for (i in 0 until count) {
                val loc = msgPtr1Long.invoke(arrObj, selObjectAtIndex, i.toLong())
                if (ffm.isNull(loc)) continue
                val id = nsStringToKotlin(msgPtr0.invoke(loc, selLocaleIdentifier))
                    ?.trim()
                    ?.replace('_', '-')
                if (!id.isNullOrEmpty()) result.add(id)
            }
            result.toList()
        }

        fun authorizationStatus(): Long = withAutoreleasePool {
            if (ffm.isNull(clsSfSpeechRecognizer)) return@withAutoreleasePool AUTH_DENIED
            msgLong0.invoke(clsSfSpeechRecognizer, selAuthStatus) as Long
        }

        fun requestAuthorization(callback: (Long) -> Unit) {
            val reqId = nextAuthToken.incrementAndGet()
            authCallbacks[reqId] = callback
            val arena = ffm.newSharedArena()
            val invokeType = MethodType.methodType(Void.TYPE, Any::class.java, Long::class.javaPrimitiveType)
            val adapterType = MethodType.methodType(Void.TYPE, ffm.segmentClass, Long::class.javaPrimitiveType)
            val raw = MethodHandles.lookup()
                .findVirtual(BlockDispatchers::class.java, "onAuthResult", invokeType)
                .bindTo(BlockDispatchers)
                .asType(adapterType)
            val stub = ffm.upcallStub(raw, arena, null, ffm.layoutAddress, ffm.layoutLong)
            val block = allocateGlobalBlock(arena, stub, extraPayloadLong = reqId)
            msgVoid1Ptr.invoke(clsSfSpeechRecognizer, selRequestAuth, block)
        }

        fun createRecognizer(langTag: String?): Any? {
            if (ffm.isNull(clsSfSpeechRecognizer)) return null
            val raw = msgPtr0.invoke(clsSfSpeechRecognizer, selAlloc)
            if (ffm.isNull(raw)) return null
            val trimmed = langTag?.trim()?.takeIf { it.isNotEmpty() }
            val reco = if (trimmed != null && !ffm.isNull(clsNsLocale)) {
                val nsId = createNsString(trimmed)
                val locale = if (nsId != null) msgPtr1Ptr.invoke(clsNsLocale, selLocaleWithId, nsId) else ffm.nullSegment
                if (!ffm.isNull(locale)) {
                    msgPtr1Ptr.invoke(raw, selInitWithLocale, locale)
                } else {
                    msgPtr0.invoke(raw, selInit)
                }
            } else {
                msgPtr0.invoke(raw, selInit)
            }
            if (ffm.isNull(reco)) return null
            retain(reco)
            return reco
        }

        fun isRecognizerAvailable(recognizer: Any): Boolean =
            (msgByte0.invoke(recognizer, selIsAvailable) as Byte) != 0.toByte()

        fun createAudioEngine(): Any? {
            if (ffm.isNull(clsAvAudioEngine)) return null
            val raw = msgPtr0.invoke(clsAvAudioEngine, selAlloc)
            if (ffm.isNull(raw)) return null
            val eng = msgPtr0.invoke(raw, selInit)
            if (ffm.isNull(eng)) return null
            retain(eng)
            return eng
        }

        fun createRecognitionRequest(interimResults: Boolean): Any? {
            if (ffm.isNull(clsSfRequest)) return null
            val raw = msgPtr0.invoke(clsSfRequest, selAlloc)
            if (ffm.isNull(raw)) return null
            val req = msgPtr0.invoke(raw, selInit)
            if (ffm.isNull(req)) return null
            msgVoid1Bool.invoke(req, selSetReportPartial, if (interimResults) 1.toByte() else 0.toByte())
            retain(req)
            return req
        }

        fun installInputTapAndStartEngine(audioEngine: Any, request: Any, arena: Any): Boolean {
            val inputNode = msgPtr0.invoke(audioEngine, selInputNode)
            if (ffm.isNull(inputNode)) return false
            val format = msgPtr1Long.invoke(inputNode, selOutputFormatForBus, 0L)
            if (ffm.isNull(format)) return false

            val invokeType = MethodType.methodType(Void.TYPE, Any::class.java, Any::class.java, Any::class.java)
            val adapterType = MethodType.methodType(Void.TYPE, ffm.segmentClass, ffm.segmentClass, ffm.segmentClass)
            val raw = MethodHandles.lookup()
                .findVirtual(BlockDispatchers::class.java, "onAudioTap", invokeType)
                .bindTo(BlockDispatchers)
                .asType(adapterType)
            val stub = ffm.upcallStub(raw, arena, null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress)
            val block = allocateGlobalBlock(arena, stub, extraPayloadPtr = request)

            msgVoidTapBlock.invoke(inputNode, selInstallTap, 0L, 1024, format, block)
            msgVoid0.invoke(audioEngine, selPrepare)
            val errCell = ffm.allocatePointerCell(arena)
            return (msgByte2PtrError.invoke(audioEngine, selStartAndReturnError, errCell) as Byte) != 0.toByte()
        }

        fun stopAudioEngine(audioEngine: Any) {
            msgVoid0.invoke(audioEngine, selStop)
            val inputNode = msgPtr0.invoke(audioEngine, selInputNode)
            if (!ffm.isNull(inputNode)) {
                msgVoid1Long.invoke(inputNode, selRemoveTap, 0L)
            }
        }

        fun endAudioRequest(request: Any) {
            msgVoid0.invoke(request, selEndAudio)
        }

        fun startRecognitionTask(recognizer: Any, request: Any, sessionToken: Long, arena: Any): Any? {
            val invokeType = MethodType.methodType(Void.TYPE, Any::class.java, Any::class.java, Any::class.java)
            val adapterType = MethodType.methodType(Void.TYPE, ffm.segmentClass, ffm.segmentClass, ffm.segmentClass)
            val raw = MethodHandles.lookup()
                .findVirtual(BlockDispatchers::class.java, "onRecognitionResult", invokeType)
                .bindTo(BlockDispatchers)
                .asType(adapterType)
            val stub = ffm.upcallStub(raw, arena, null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress)
            val block = allocateGlobalBlock(arena, stub, extraPayloadLong = sessionToken)
            val task = msgPtr2Ptr.invoke(recognizer, selRecTaskWithReq, request, block)
            return if (ffm.isNull(task)) null else task
        }

        fun cancelTask(task: Any) {
            msgVoid0.invoke(task, selCancel)
        }

        fun finishTask(task: Any) {
            msgVoid0.invoke(task, selFinish)
        }

        fun extractTranscription(resultPtr: Any): TranscriptionData {
            val best = msgPtr0.invoke(resultPtr, selBestTranscription)
            val transcript = if (!ffm.isNull(best)) {
                nsStringToKotlin(msgPtr0.invoke(best, selFormattedString)).orEmpty()
            } else {
                ""
            }
            var avgConf = 0f
            if (!ffm.isNull(best)) {
                val segs = msgPtr0.invoke(best, selSegments)
                if (!ffm.isNull(segs)) {
                    val count = (msgLong0.invoke(segs, selCount) as Long).toInt().coerceAtLeast(0)
                    if (count > 0) {
                        var sum = 0f
                        for (i in 0 until count) {
                            val seg = msgPtr1Long.invoke(segs, selObjectAtIndex, i.toLong())
                            if (!ffm.isNull(seg)) {
                                sum += msgFloat0.invoke(seg, selConfidence) as Float
                            }
                        }
                        avgConf = (sum / count).coerceIn(0f, 1f)
                    }
                }
            }
            val isFinal = (msgByte0.invoke(resultPtr, selIsFinal) as Byte) != 0.toByte()
            return TranscriptionData(transcript, avgConf, isFinal)
        }

        fun errorDescription(errorPtr: Any): String? =
            nsStringToKotlin(msgPtr0.invoke(errorPtr, selLocalizedDescription))

        private fun allocateGlobalBlock(
            arena: Any,
            invokeStub: Any,
            extraPayloadLong: Long = 0L,
            extraPayloadPtr: Any? = null
        ): Any {
            val descriptor = ffm.allocate(arena, 16L, 8L)
            ffm.setLong(descriptor, 0L, 0L)
            ffm.setLong(descriptor, 8L, 48L)

            val block = ffm.allocate(arena, 48L, 8L)
            ffm.setAddress(block, 0L, concreteGlobalBlockSym)
            ffm.setInt(block, 8L, 1 shl 28) // BLOCK_IS_GLOBAL
            ffm.setInt(block, 12L, 0)
            ffm.setAddress(block, 16L, invokeStub)
            ffm.setAddress(block, 24L, descriptor)
            if (extraPayloadPtr != null) {
                ffm.setAddress(block, 32L, extraPayloadPtr)
            } else {
                ffm.setLong(block, 32L, extraPayloadLong)
            }
            return block
        }

        private fun getClass(name: String): Any {
            val arena = ffm.newSharedArena()
            try {
                return fnGetClass.invoke(ffm.allocateUtf8(arena, name))
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun sel(name: String): Any {
            val arena = ffm.newSharedArena()
            try {
                return fnSelRegisterName.invoke(ffm.allocateUtf8(arena, name))
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun createNsString(value: String): Any? {
            if (ffm.isNull(clsNsString)) return null
            val arena = ffm.newSharedArena()
            try {
                val ns = msgPtr1Ptr.invoke(clsNsString, selStringWithUtf8, ffm.allocateUtf8(arena, value))
                return if (ffm.isNull(ns)) null else ns
            } finally {
                ffm.closeArena(arena)
            }
        }

        private fun nsStringToKotlin(nsStr: Any?): String? {
            if (ffm.isNull(nsStr)) return null
            val cPtr = msgPtr0.invoke(nsStr, selUtf8String)
            return ffm.readUtf8(cPtr)
        }

        private object BlockDispatchers {
            fun onAuthResult(block: Any, status: Long) {
                val b = getOrNull() ?: return
                val bounded = b.ffm.reinterpret(block, 48L)
                val reqId = readLongAt(b.ffm, bounded, 32L)
                val cb = authCallbacks.remove(reqId) ?: return
                cb(status)
            }

            @Suppress("UNUSED_PARAMETER")
            fun onAudioTap(block: Any, buffer: Any, whenTime: Any) {
                val b = getOrNull() ?: return
                val bounded = b.ffm.reinterpret(block, 48L)
                val requestPtr = b.ffm.getAddress(bounded, 32L)
                if (!b.ffm.isNull(requestPtr) && !b.ffm.isNull(buffer)) {
                    b.msgVoid1Ptr.invoke(requestPtr, b.selAppendPcmBuffer, buffer)
                }
            }

            fun onRecognitionResult(block: Any, result: Any, error: Any) {
                val b = getOrNull() ?: return
                val bounded = b.ffm.reinterpret(block, 48L)
                val token = readLongAt(b.ffm, bounded, 32L)
                val pair = sessionsByToken[token] ?: return
                pair.second.handleRecognitionCallback(pair.first, result, error)
            }

            private fun readLongAt(ffm: JvmS2tFfmHelper, seg: Any, offset: Long): Long {
                val method = ffm.segmentClass.getMethod(
                    "get",
                    Class.forName("java.lang.foreign.ValueLayout\$OfLong"),
                    Long::class.javaPrimitiveType
                )
                return method.invoke(seg, ffm.layoutLong, offset) as Long
            }
        }

        companion object {
            @Volatile
            private var checked = false

            @Volatile
            private var instance: MacosSpeechBinding? = null

            fun getOrNull(): MacosSpeechBinding? {
                if (checked) return instance
                synchronized(this) {
                    if (checked) return instance
                    val created = createOrNull()
                    instance = created
                    checked = true
                    return created
                }
            }

            private fun createOrNull(): MacosSpeechBinding? {
                val osName = System.getProperty("os.name").orEmpty().lowercase()
                if ("mac" !in osName && "darwin" !in osName) return null
                val ffm = JvmS2tFfmHelper.getOrNull() ?: return null
                val objc = ffm.loadLibraryOrNull("/usr/lib/libobjc.A.dylib") ?: return null
                val libSys = ffm.loadLibraryOrNull("/usr/lib/libSystem.B.dylib") ?: return null
                ffm.loadLibraryOrNull("/System/Library/Frameworks/Foundation.framework/Foundation") ?: return null
                ffm.loadLibraryOrNull("/System/Library/Frameworks/AVFAudio.framework/AVFAudio") ?: return null
                ffm.loadLibraryOrNull("/System/Library/Frameworks/Speech.framework/Speech") ?: return null

                val msgSym = ffm.findSymbolOrNull(objc, "objc_msgSend") ?: return null
                val osArch = System.getProperty("os.arch").orEmpty().lowercase()
                val msgFpretSym = if ("64" in osArch && ("x86" in osArch || "amd" in osArch)) {
                    ffm.findSymbolOrNull(objc, "objc_msgSend_fpret") ?: msgSym
                } else {
                    msgSym
                }
                val globalBlockSym = ffm.findSymbolOrNull(libSys, "_NSConcreteGlobalBlock") ?: return null
                val fnGetClass = ffm.downcall(objc, "objc_getClass", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnSel = ffm.downcall(objc, "sel_registerName", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnRetain = ffm.downcall(objc, "objc_retain", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnRelease = ffm.downcall(objc, "objc_release", null, ffm.layoutAddress) ?: return null
                val fnPoolPush = ffm.downcall(objc, "objc_autoreleasePoolPush", ffm.layoutAddress)
                val fnPoolPop = ffm.downcall(objc, "objc_autoreleasePoolPop", null, ffm.layoutAddress)

                val layoutFloat = Class.forName("java.lang.foreign.ValueLayout").getField("JAVA_FLOAT").get(null)

                return MacosSpeechBinding(
                    ffm = ffm,
                    fnGetClass = fnGetClass,
                    fnSelRegisterName = fnSel,
                    fnRetain = fnRetain,
                    fnRelease = fnRelease,
                    fnPoolPush = fnPoolPush,
                    fnPoolPop = fnPoolPop,
                    concreteGlobalBlockSym = globalBlockSym,
                    msgPtr0 = ffm.downcallUnbound(ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress).bindTo(msgSym),
                    msgPtr1Ptr = ffm.downcallUnbound(
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress
                    ).bindTo(msgSym),
                    msgPtr2Ptr = ffm.downcallUnbound(
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress
                    ).bindTo(msgSym),
                    msgPtr1Long = ffm.downcallUnbound(
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutLong
                    ).bindTo(msgSym),
                    msgPtr3PtrError = ffm.downcallUnbound(
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress
                    ).bindTo(msgSym),
                    msgLong0 = ffm.downcallUnbound(ffm.layoutLong, ffm.layoutAddress, ffm.layoutAddress).bindTo(msgSym),
                    msgByte0 = ffm.downcallUnbound(ffm.layoutByte, ffm.layoutAddress, ffm.layoutAddress).bindTo(msgSym),
                    msgFloat0 = ffm.downcallUnbound(layoutFloat, ffm.layoutAddress, ffm.layoutAddress).bindTo(msgFpretSym),
                    msgVoid0 = ffm.downcallUnbound(null, ffm.layoutAddress, ffm.layoutAddress).bindTo(msgSym),
                    msgVoid1Ptr = ffm.downcallUnbound(null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress).bindTo(msgSym),
                    msgVoid1Bool = ffm.downcallUnbound(null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutByte).bindTo(msgSym),
                    msgVoid1Long = ffm.downcallUnbound(null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutLong).bindTo(msgSym),
                    msgByte2PtrError = ffm.downcallUnbound(
                        ffm.layoutByte,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress
                    ).bindTo(msgSym),
                    msgVoidTapBlock = ffm.downcallUnbound(
                        null,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutLong,
                        ffm.layoutInt,
                        ffm.layoutAddress,
                        ffm.layoutAddress
                    ).bindTo(msgSym)
                )
            }
        }
    }

    companion object {
        private val logger = NullLogger("genericui:speech2text:jvm-macos")
        private const val AUTH_NOT_DETERMINED: Long = 0L
        private const val AUTH_DENIED: Long = 1L
        private const val AUTH_RESTRICTED: Long = 2L
        private const val AUTH_AUTHORIZED: Long = 3L

        private val nextSessionToken = AtomicLong(0L)
        private val nextAuthToken = AtomicLong(0L)
        private val sessionsByToken = ConcurrentHashMap<Long, Pair<ActiveSession, JvmMacosSpeech2TextDriver>>()
        private val authCallbacks = ConcurrentHashMap<Long, (Long) -> Unit>()
    }
}
