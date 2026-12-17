@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.apple

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioEngine
import platform.Foundation.NSBundle
import platform.Foundation.NSError
import platform.Foundation.NSLocale
import platform.Foundation.NSThread
import platform.Foundation.localeIdentifier
import platform.Foundation.localeWithLocaleIdentifier
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognitionTask
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.Speech.SFTranscription
import platform.Speech.SFTranscriptionSegment
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * Shared Apple (`macosMain` & `iosMain`) bridge wrapping `SFSpeechRecognizer`,
 * `SFSpeechAudioBufferRecognitionRequest`, and `AVAudioEngine`.
 */
internal class AppleSpeechRecognitionBridge(
    private val backendId: String,
    private val onBeforeStartAudio: () -> Unit = {},
    private val onAfterEndAudio: () -> Unit = {}
) {
    private class ActiveSession(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val recognizer: SFSpeechRecognizer,
        val audioEngine: AVAudioEngine,
        val request: SFSpeechAudioBufferRecognitionRequest,
        var task: SFSpeechRecognitionTask? = null,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var abortedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    private val lock = KNodePlatformLock()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private var disposed: Boolean = false

    private val probedLocales: List<String> = try {
        SFSpeechRecognizer.supportedLocales()
            .filterIsInstance<NSLocale>()
            .map { it.localeIdentifier.replace('_', '-') }
            .distinct()
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        emptyList()
    }

    val isSupported: Boolean
        get() = !disposed && probedLocales.isNotEmpty()

    val unavailableReason: String?
        get() = if (isSupported) {
            null
        } else {
            "No SFSpeechRecognizer supported locales are available on this Apple host."
        }

    fun supportedLanguages(): List<String> = probedLocales

    fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        if (disposed || !isSupported) {
            emitOnLogic(listener) {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                    errorMessage = unavailableReason ?: "Apple Speech recognition is unavailable."
                )
            }
            return
        }

        if (!hasRequiredPrivacyDescriptions()) {
            emitOnLogic(listener) {
                Speech2TextEventSupport.emitErrorAndEnd(
                    listener = listener,
                    errorCode = SpeechRecognitionErrorCode.NOT_ALLOWED,
                    errorMessage = "Apple Speech recognition requires NSSpeechRecognitionUsageDescription and NSMicrophoneUsageDescription in Info.plist."
                )
            }
            return
        }

        val currentAuth = SFSpeechRecognizer.authorizationStatus()
        when (currentAuth) {
            SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusDenied,
            SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusRestricted -> {
                emitOnLogic(listener) {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.NOT_ALLOWED,
                        errorMessage = "Apple Speech recognition permission is denied or restricted."
                    )
                }
                return
            }
            SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusNotDetermined -> {
                SFSpeechRecognizer.requestAuthorization { status ->
                    if (status == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized) {
                        beginRecognitionSession(sessionId, config, listener)
                    } else {
                        emitOnLogic(listener) {
                            Speech2TextEventSupport.emitErrorAndEnd(
                                listener = listener,
                                errorCode = SpeechRecognitionErrorCode.NOT_ALLOWED,
                                errorMessage = "Apple Speech recognition permission was not granted."
                            )
                        }
                    }
                }
            }
            SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized -> {
                beginRecognitionSession(sessionId, config, listener)
            }
            else -> {
                beginRecognitionSession(sessionId, config, listener)
            }
        }
    }

    fun stop(sessionId: String) {
        val session = lock.withLock { activeSessions[sessionId] } ?: return
        runOnAppleMain {
            try {
                session.audioEngine.stop()
                session.audioEngine.inputNode.removeTapOnBus(0u)
                session.request.endAudio()
                session.task?.finish()
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            }
        }
    }

    fun abort(sessionId: String) {
        val session = lock.withLock {
            activeSessions[sessionId]?.also { it.abortedByCaller = true }
        } ?: return
        runOnAppleMain {
            try {
                session.audioEngine.stop()
                session.audioEngine.inputNode.removeTapOnBus(0u)
                session.request.endAudio()
                session.task?.cancel()
            } catch (caughtEx3: Throwable) {
                if (caughtEx3 is CancellationException) throw caughtEx3
                if (caughtEx3 is Error) throw caughtEx3
                catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            }
            finishSession(session, emitAbortedError = true)
        }
    }

    fun dispose() {
        val sessions = lock.withLock {
            if (disposed) return@withLock emptyList()
            disposed = true
            activeSessions.values.toList()
        }
        for (s in sessions) {
            abort(s.sessionId)
        }
    }

    private fun beginRecognitionSession(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        runOnAppleMain {
            if (disposed) return@runOnAppleMain
            val recognizer = resolveRecognizer(config.lang)
            if (recognizer == null) {
                emitOnLogic(listener) {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.LANGUAGE_NOT_SUPPORTED,
                        errorMessage = "Speech recognition language '${config.lang}' is not supported on Apple Speech."
                    )
                }
                return@runOnAppleMain
            }
            if (!recognizer.available) {
                emitOnLogic(listener) {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                        errorMessage = "Apple SFSpeechRecognizer is currently unavailable on '$backendId'."
                    )
                }
                return@runOnAppleMain
            }

            onBeforeStartAudio()
            val audioEngine = AVAudioEngine()
            val request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = config.interimResults
            if (config.grammars.isNotEmpty()) {
                request.contextualStrings = config.grammars.map { it.src }
            }

            val inputNode = audioEngine.inputNode
            val format = inputNode.outputFormatForBus(0u)
            if (format.channelCount == 0u) {
                onAfterEndAudio()
                emitOnLogic(listener) {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                        errorMessage = "Apple AVAudioEngine input node reported 0 channels."
                    )
                }
                return@runOnAppleMain
            }

            inputNode.installTapOnBus(0u, 1024u, format) { buffer, _ ->
                if (buffer != null) {
                    request.appendAudioPCMBuffer(buffer)
                }
            }
            audioEngine.prepare()
            val startError = memScoped {
                val errVar = alloc<ObjCObjectVar<NSError?>>()
                errVar.value = null
                val ok = audioEngine.startAndReturnError(errVar.ptr)
                if (ok) null else (errVar.value?.localizedDescription ?: "AVAudioEngine failed to start.")
            }
            if (startError != null) {
                try {
                    inputNode.removeTapOnBus(0u)
                } catch (caughtEx4: Throwable) {
                    if (caughtEx4 is CancellationException) throw caughtEx4
                    if (caughtEx4 is Error) throw caughtEx4
                    catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
                }
                onAfterEndAudio()
                emitOnLogic(listener) {
                    Speech2TextEventSupport.emitErrorAndEnd(
                        listener = listener,
                        errorCode = SpeechRecognitionErrorCode.AUDIO_CAPTURE,
                        errorMessage = startError
                    )
                }
                return@runOnAppleMain
            }

            val session = ActiveSession(
                sessionId = sessionId,
                config = config,
                listener = listener,
                recognizer = recognizer,
                audioEngine = audioEngine,
                request = request
            )
            lock.withLock {
                activeSessions[sessionId] = session
            }

            emitOnLogic(listener) {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
            }

            session.task = recognizer.recognitionTaskWithRequest(request) { result, error ->
                if (result != null) {
                    val isFinal = result.isFinal()
                    if (isFinal || config.interimResults) {
                        val alternatives = result.transcriptions
                            .filterIsInstance<SFTranscription>()
                            .take(config.maxAlternatives)
                            .map { tr ->
                                val segs = tr.segments.filterIsInstance<SFTranscriptionSegment>()
                                val avgConf = if (segs.isEmpty()) {
                                    1.0f
                                } else {
                                    (segs.sumOf { it.confidence.toDouble() } / segs.size.toDouble())
                                        .toFloat()
                                        .coerceIn(0f, 1f)
                                }
                                SpeechRecognitionAlternative(tr.formattedString, avgConf)
                            }
                            .ifEmpty {
                                listOf(SpeechRecognitionAlternative(result.bestTranscription.formattedString, 1.0f))
                            }
                        val item = SpeechRecognitionResultItem(isFinal = isFinal, alternatives = alternatives)
                        val (idx, snapshot) = lock.withLock {
                            if (isFinal) {
                                val rIdx = session.accumulatedResults.size
                                session.accumulatedResults.add(item)
                                rIdx to session.accumulatedResults.toList()
                            } else {
                                val combined = session.accumulatedResults + item
                                (combined.size - 1).coerceAtLeast(0) to combined
                            }
                        }
                        emitOnLogic(listener) {
                            listener.onSpeechRecognitionEvent(
                                SpeechRecognitionEvent(
                                    kind = SpeechRecognitionEventKind.RESULT,
                                    resultIndex = idx,
                                    results = snapshot
                                )
                            )
                        }
                    }
                    if (isFinal && !config.continuous) {
                        finishSession(session, emitAbortedError = false)
                    }
                }
                if (error != null) {
                    val aborted = lock.withLock { session.abortedByCaller }
                    if (!aborted) {
                        emitOnLogic(listener) {
                            listener.onSpeechRecognitionEvent(
                                SpeechRecognitionEvent(
                                    kind = SpeechRecognitionEventKind.ERROR,
                                    errorCode = SpeechRecognitionErrorCode.NO_SPEECH,
                                    errorMessage = error.localizedDescription
                                )
                            )
                        }
                    }
                    finishSession(session, emitAbortedError = false)
                }
            }
        }
    }

    private fun finishSession(session: ActiveSession, emitAbortedError: Boolean) {
        val shouldFinish = lock.withLock {
            activeSessions.remove(session.sessionId)
            if (session.ended) false else {
                session.ended = true
                true
            }
        }
        if (!shouldFinish) return

        try {
            session.audioEngine.stop()
            session.audioEngine.inputNode.removeTapOnBus(0u)
            session.request.endAudio()
        } catch (caughtEx5: Throwable) {
            if (caughtEx5 is CancellationException) throw caughtEx5
            if (caughtEx5 is Error) throw caughtEx5
            catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
        }
        onAfterEndAudio()

        emitOnLogic(session.listener) {
            if (emitAbortedError) {
                session.listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = SpeechRecognitionErrorCode.ABORTED,
                        errorMessage = "Speech recognition aborted."
                    )
                )
            }
            session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
            session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    private fun resolveRecognizer(rawLang: String): SFSpeechRecognizer? {
        val trimmed = rawLang.trim()
        if (trimmed.isEmpty()) {
            return SFSpeechRecognizer()
        }
        val locale = NSLocale.localeWithLocaleIdentifier(trimmed.replace('-', '_'))
        return SFSpeechRecognizer(locale = locale)
    }

    private fun hasRequiredPrivacyDescriptions(): Boolean {
        val info = NSBundle.mainBundle
        val hasSpeechDesc = info.objectForInfoDictionaryKey("NSSpeechRecognitionUsageDescription") != null
        val hasMicDesc = info.objectForInfoDictionaryKey("NSMicrophoneUsageDescription") != null
        return hasSpeechDesc && hasMicDesc
    }

    private fun runOnAppleMain(block: () -> Unit) {
        if (NSThread.isMainThread) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue(), block)
        }
    }

    private fun emitOnLogic(listener: Speech2TextListener, block: () -> Unit) {
        @Suppress("UNUSED_VARIABLE")
        val unused = listener
        GenericUiThreading.runOnLogic(block)
    }
}
