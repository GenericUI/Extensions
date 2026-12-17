@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.macos

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.speech2text.Speech2TextEventSupport
import com.nexustools.genericui.ext.speech2text.Speech2TextListener
import com.nexustools.genericui.ext.speech2text.Speech2TextProvider
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionAlternative
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionConfig
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionErrorCode
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEvent
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionEventKind
import com.nexustools.genericui.ext.speech2text.SpeechRecognitionResultItem
import com.nexustools.genericui.ext.speech2text.apple.AppleSpeechRecognitionBridge
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.runtime.KNodePlatformLock
import platform.AppKit.NSSpeechRecognizer
import platform.AppKit.NSSpeechRecognizerDelegateProtocol
import platform.Foundation.NSBundle
import platform.Foundation.NSThread
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * macOS (`macosMain`) [Speech2TextProvider] backed by `SFSpeechRecognizer` via
 * [AppleSpeechRecognitionBridge], with `NSSpeechRecognizer` command-grammar support.
 */
internal class MacosSpeech2TextProvider : Speech2TextProvider {

    private class CommandSession(
        val sessionId: String,
        val config: SpeechRecognitionConfig,
        val listener: Speech2TextListener,
        val recognizer: NSSpeechRecognizer,
        val delegate: NSSpeechRecognizerDelegateProtocol,
        var ended: Boolean = false
    )

    private val lock = KNodePlatformLock()
    private val sfBridge = AppleSpeechRecognitionBridge(backendId = "macos-speech")
    private val commandSessions = LinkedHashMap<String, CommandSession>()

    private val nsSpeechAvailable: Boolean = try {
        !NSBundle.mainBundle.bundleIdentifier.isNullOrBlank()
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        false
    }

    override val backendId: String = "macos-speech"

    override val isSupported: Boolean
        get() = sfBridge.isSupported || nsSpeechAvailable

    override val unavailableReason: String?
        get() = if (isSupported) null else (sfBridge.unavailableReason ?: "macOS speech recognition is unavailable.")

    override fun supportedLanguages(): List<String> = sfBridge.supportedLanguages()

    override fun start(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        if (sfBridge.isSupported) {
            sfBridge.start(sessionId, config, listener)
            return
        }
        if (config.grammars.isNotEmpty() && nsSpeechAvailable) {
            startNsSpeechCommands(sessionId, config, listener)
            return
        }
        GenericUiThreading.runOnLogic {
            Speech2TextEventSupport.emitErrorAndEnd(
                listener = listener,
                errorCode = SpeechRecognitionErrorCode.SERVICE_NOT_ALLOWED,
                errorMessage = unavailableReason ?: "macOS speech recognition service is unavailable."
            )
        }
    }

    override fun stop(sessionId: String) {
        val cmdSession = lock.withLock { commandSessions.remove(sessionId) }
        if (cmdSession != null) {
            runOnMain {
                cmdSession.recognizer.stopListening()
                cmdSession.recognizer.delegate = null
                if (!cmdSession.ended) {
                    cmdSession.ended = true
                    GenericUiThreading.runOnLogic {
                        cmdSession.listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.END))
                    }
                }
            }
            return
        }
        sfBridge.stop(sessionId)
    }

    override fun abort(sessionId: String) {
        val cmdSession = lock.withLock { commandSessions.remove(sessionId) }
        if (cmdSession != null) {
            runOnMain {
                cmdSession.recognizer.stopListening()
                cmdSession.recognizer.delegate = null
                if (!cmdSession.ended) {
                    cmdSession.ended = true
                    GenericUiThreading.runOnLogic {
                        Speech2TextEventSupport.emitErrorAndEnd(
                            listener = cmdSession.listener,
                            errorCode = SpeechRecognitionErrorCode.ABORTED,
                            errorMessage = "Speech recognition aborted."
                        )
                    }
                }
            }
            return
        }
        sfBridge.abort(sessionId)
    }

    override fun dispose() {
        val cmds = lock.withLock { commandSessions.keys.toList() }
        for (id in cmds) {
            abort(id)
        }
        sfBridge.dispose()
    }

    private fun startNsSpeechCommands(
        sessionId: String,
        config: SpeechRecognitionConfig,
        listener: Speech2TextListener
    ) {
        runOnMain {
            val rec = NSSpeechRecognizer()
            rec.commands = config.grammars.map { it.src }
            rec.listensInForegroundOnly = false
            lateinit var session: CommandSession
            val delegate = object : NSObject(), NSSpeechRecognizerDelegateProtocol {
                override fun speechRecognizer(sender: NSSpeechRecognizer, didRecognizeCommand: String) {
                    val item = SpeechRecognitionResultItem(
                        isFinal = true,
                        alternatives = listOf(SpeechRecognitionAlternative(didRecognizeCommand, 1.0f))
                    )
                    GenericUiThreading.runOnLogic {
                        listener.onSpeechRecognitionEvent(
                            SpeechRecognitionEvent(
                                kind = SpeechRecognitionEventKind.RESULT,
                                resultIndex = 0,
                                results = listOf(item)
                            )
                        )
                    }
                    if (!config.continuous) {
                        stop(sessionId)
                    }
                }
            }
            session = CommandSession(sessionId, config, listener, rec, delegate)
            rec.delegate = delegate
            lock.withLock {
                commandSessions[sessionId] = session
            }
            rec.startListening()
            GenericUiThreading.runOnLogic {
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.START))
                listener.onSpeechRecognitionEvent(SpeechRecognitionEvent(SpeechRecognitionEventKind.AUDIO_START))
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (NSThread.isMainThread) block() else dispatch_async(dispatch_get_main_queue(), block)
    }
}
