package com.nexustools.genericui.ext.speech2text.android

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
    } catch (_: Throwable) {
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
            } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
            } catch (_: Throwable) {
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
            } catch (_: Throwable) {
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
                    } catch (_: Throwable) {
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
                } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
    } catch (_: Throwable) {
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
