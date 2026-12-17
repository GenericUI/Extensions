package com.nexustools.genericui.ext.speech2text.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer as AndroidOsSpeechRecognizer
import androidx.core.content.ContextCompat
import com.nexustools.genericui.android.AndroidActivityRegistry
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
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
import java.util.Locale

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * Android [Speech2TextProvider] backed by `android.speech.SpeechRecognizer` on the main looper.
 */
internal class AndroidSpeech2TextProvider(
    private val contextProvider: () -> Context? = {
        AndroidActivityRegistry.resolveActiveActivity()
            ?: AndroidViewHandle.activeContext?.applicationContext
            ?: AndroidPreferenceStoreImpl.applicationContext
            ?: AndroidViewHandle.activeContext
    }
) : Speech2TextProvider {

    private class ActiveSession(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        var recognizer: AndroidOsSpeechRecognizer? = null,
        val accumulatedResults: MutableList<SpeechRecognitionResultItem> = ArrayList(),
        var abortedByCaller: Boolean = false,
        var stoppedByCaller: Boolean = false,
        var ended: Boolean = false
    )

    private val lock = Any()
    private val activeSessions = LinkedHashMap<String, ActiveSession>()
    private val mainHandler: Handler? = try {
        Looper.getMainLooper()?.let { Handler(it) }
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        null
    }
    private var disposed: Boolean = false

    override val backendId: String = "android-speech"

    override val isSupported: Boolean
        get() {
            if (disposed) return false
            val ctx = safeContext() ?: return false
            return try {
                AndroidOsSpeechRecognizer.isRecognitionAvailable(ctx)
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
                false
            }
        }

    override val unavailableReason: String?
        get() {
            val ctx = safeContext()
                ?: return "Android Context is unavailable."
            return try {
                if (AndroidOsSpeechRecognizer.isRecognitionAvailable(ctx)) {
                    null
                } else {
                    "Android SpeechRecognizer service is unavailable on this device."
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                t.message ?: "Failed to probe Android SpeechRecognizer availability."
            }
        }

    override fun supportedLanguages(): List<String> =
        if (isSupported) listOf(Locale.getDefault().toLanguageTag().ifBlank { "en-US" }) else emptyList()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        if (disposed) {
            emitErrorAndEnd(listener, SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED, "AndroidSpeech2TextProvider has been disposed.")
            return
        }
        val ctx = safeContext()
        if (ctx == null) {
            emitErrorAndEnd(listener, SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED, "Android Context is unavailable.")
            return
        }
        val available = try {
            AndroidOsSpeechRecognizer.isRecognitionAvailable(ctx)
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            false
        }
        if (!available) {
            emitErrorAndEnd(
                listener,
                SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                "Android SpeechRecognizer service is unavailable on this device."
            )
            return
        }
        val hasMicPerm = try {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (caughtEx4: Throwable) {
            if (caughtEx4 is CancellationException) throw caughtEx4
            if (caughtEx4 is Error) throw caughtEx4
            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
            false
        }
        if (!hasMicPerm) {
            emitErrorAndEnd(
                listener,
                SpeechRecognitionErrorCode.NOT_ALLOWED,
                "Android RECORD_AUDIO permission is not granted."
            )
            return
        }

        val session = ActiveSession(sessionId, config, listener)
        synchronized(lock) {
            activeSessions[sessionId] = session
        }

        runOnMain {
            if (disposed || session.ended || session.abortedByCaller) {
                finishSession(session, emitAbortedError = session.abortedByCaller)
                return@runOnMain
            }
            try {
                val osRecognizer = AndroidOsSpeechRecognizer.createSpeechRecognizer(ctx)
                session.recognizer = osRecognizer
                osRecognizer.setRecognitionListener(createRecognitionListener(ctx, session))
                osRecognizer.startListening(buildRecognizerIntent(config))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                emitOnLogic {
                    listener.onSpeechRecognitionEvent(
                        SpeechRecognitionEvent(
                            kind = SpeechRecognitionEventKind.ERROR,
                            errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                            errorMessage = t.message ?: "Failed to start Android SpeechRecognizer."
                        )
                    )
                }
                finishSession(session, emitAbortedError = false)
            }
        }
    }

    override fun stop(sessionId: String) {
        val session = synchronized(lock) {
            activeSessions[sessionId]?.also { it.stoppedByCaller = true }
        } ?: return
        runOnMain {
            try {
                session.recognizer?.stopListening()
            } catch (caughtEx5: Throwable) {
                if (caughtEx5 is CancellationException) throw caughtEx5
                if (caughtEx5 is Error) throw caughtEx5
                catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
            }
        }
    }

    override fun abort(sessionId: String) {
        val session = synchronized(lock) {
            activeSessions[sessionId]?.also { it.abortedByCaller = true }
        } ?: return
        runOnMain {
            try {
                session.recognizer?.cancel()
            } catch (caughtEx6: Throwable) {
                if (caughtEx6 is CancellationException) throw caughtEx6
                if (caughtEx6 is Error) throw caughtEx6
                catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}")
            }
            finishSession(session, emitAbortedError = true)
        }
    }

    override fun dispose() {
        val sessions = synchronized(lock) {
            if (disposed) return
            disposed = true
            activeSessions.values.toList()
        }
        for (s in sessions) {
            abort(s.sessionId)
        }
    }

    private fun createRecognitionListener(
        ctx: Context,
        session: ActiveSession
    ): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            emitOnLogic {
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
            }
        }

        override fun onBeginningOfSpeech() {
            emitOnLogic {
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_START))
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_START))
            }
        }

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            emitOnLogic {
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SPEECH_END))
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.SOUND_END))
                session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_END))
            }
        }

        override fun onError(error: Int) {
            if (error == AndroidOsSpeechRecognizer.ERROR_NO_MATCH) {
                emitOnLogic {
                    session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.NOMATCH))
                }
                if (session.config.continuous && !session.stoppedByCaller && !session.abortedByCaller && !disposed) {
                    try {
                        session.recognizer?.startListening(buildRecognizerIntent(session.config))
                        return
                    } catch (caughtEx7: Throwable) {
                        if (caughtEx7 is CancellationException) throw caughtEx7
                        if (caughtEx7 is Error) throw caughtEx7
                        catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}")
                    }
                }
                finishSession(session, emitAbortedError = false)
                return
            }

            val code = mapAndroidError(error)
            emitOnLogic {
                session.listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = code,
                        errorMessage = "Android SpeechRecognizer error (code=$error)."
                    )
                )
            }
            finishSession(session, emitAbortedError = false)
        }

        override fun onResults(results: Bundle?) {
            val item = extractResultItem(results, isFinal = true, maxAlternatives = session.config.maxAlternatives)
            if (item != null) {
                val (idx, snapshot) = synchronized(lock) {
                    val rIdx = session.accumulatedResults.size
                    session.accumulatedResults.add(item)
                    rIdx to session.accumulatedResults.toList()
                }
                emitOnLogic {
                    session.listener.onSpeechRecognitionEvent(
                        SpeechRecognitionEvent(
                            kind = SpeechRecognitionEventKind.RESULT,
                            resultIndex = idx,
                            results = snapshot
                        )
                    )
                }
            }
            if (session.config.continuous && !session.stoppedByCaller && !session.abortedByCaller && !disposed) {
                try {
                    session.recognizer?.startListening(buildRecognizerIntent(session.config))
                    return
                } catch (caughtEx8: Throwable) {
                    if (caughtEx8 is CancellationException) throw caughtEx8
                    if (caughtEx8 is Error) throw caughtEx8
                    catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
                }
            }
            finishSession(session, emitAbortedError = false)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!session.config.interimResults) return
            val item = extractResultItem(partialResults, isFinal = false, maxAlternatives = session.config.maxAlternatives)
                ?: return
            val snapshot = synchronized(lock) { session.accumulatedResults + item }
            emitOnLogic {
                session.listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.RESULT,
                        resultIndex = (snapshot.size - 1).coerceAtLeast(0),
                        results = snapshot
                    )
                )
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun extractResultItem(
        bundle: Bundle?,
        isFinal: Boolean,
        maxAlternatives: Int
    ): SpeechRecognitionResultItem? {
        val texts = bundle?.getStringArrayList(AndroidOsSpeechRecognizer.RESULTS_RECOGNITION) ?: return null
        if (texts.isEmpty()) return null
        val scores = bundle.getFloatArray(AndroidOsSpeechRecognizer.CONFIDENCE_SCORES)
        val alts = texts.take(maxAlternatives).mapIndexed { index, text ->
            val conf = if (scores != null && index < scores.size && scores[index] >= 0f) {
                scores[index].coerceIn(0f, 1f)
            } else {
                1.0f
            }
            SpeechRecognitionAlternative(text, conf)
        }
        return SpeechRecognitionResultItem(isFinal = isFinal, alternatives = alts)
    }

    private fun buildRecognizerIntent(config: SpeechRecognitionConfig): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, config.interimResults)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, config.maxAlternatives)
            if (config.lang.isNotBlank()) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, config.lang.trim())
            }
        }

    private fun mapAndroidError(error: Int): SpeechRecognitionErrorCode = when (error) {
        AndroidOsSpeechRecognizer.ERROR_AUDIO -> SpeechRecognitionErrorCode.AUDIO_CAPTURE
        AndroidOsSpeechRecognizer.ERROR_CLIENT -> SpeechRecognitionErrorCode.ABORTED
        AndroidOsSpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechRecognitionErrorCode.NOT_ALLOWED
        AndroidOsSpeechRecognizer.ERROR_NETWORK,
        AndroidOsSpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechRecognitionErrorCode.NETWORK
        AndroidOsSpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechRecognitionErrorCode.NO_SPEECH
        AndroidOsSpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        AndroidOsSpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechRecognitionErrorCode.LANGUAGE_NOT_SUPPORTED
        else -> SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED
    }

    private fun finishSession(session: ActiveSession, emitAbortedError: Boolean) {
        val shouldFinish = synchronized(lock) {
            activeSessions.remove(session.sessionId)
            if (session.ended) false else {
                session.ended = true
                true
            }
        }
        if (!shouldFinish) return
        try {
            session.recognizer?.destroy()
        } catch (caughtEx9: Throwable) {
            if (caughtEx9 is CancellationException) throw caughtEx9
            if (caughtEx9 is Error) throw caughtEx9
            catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}")
        }
        session.recognizer = null
        emitOnLogic {
            if (emitAbortedError) {
                session.listener.onSpeechRecognitionEvent(
                    SpeechRecognitionEvent(
                        kind = SpeechRecognitionEventKind.ERROR,
                        errorCode = SpeechRecognitionErrorCode.ABORTED,
                        errorMessage = "Speech recognition aborted."
                    )
                )
            }
            session.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
        }
    }

    private fun emitErrorAndEnd(
        listener: Speech2TextListener,
        errorCode: SpeechRecognitionErrorCode,
        errorMessage: String
    ) {
        emitOnLogic {
            Speech2TextEventSupport.emitErrorAndEnd(listener, errorCode, errorMessage)
        }
    }

    private fun safeContext(): Context? = try {
        contextProvider()?.let { it.applicationContext ?: it }
    } catch (caughtEx10: Throwable) {
        if (caughtEx10 is CancellationException) throw caughtEx10
        if (caughtEx10 is Error) throw caughtEx10
        catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}")
        null
    }

    private fun runOnMain(block: () -> Unit) {
        val h = mainHandler
        if (h == null || Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            h.post(block)
        }
    }

    private fun emitOnLogic(block: () -> Unit) {
        GenericUiThreading.runOnLogic(block)
    }
}
