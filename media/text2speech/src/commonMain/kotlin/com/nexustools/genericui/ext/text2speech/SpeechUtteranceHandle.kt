package com.nexustools.genericui.ext.text2speech

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CompletableDeferred

/**
 * Handle tracking an individual utterance submitted to [Text2SpeechEngine.speak].
 */
class SpeechUtteranceHandle internal constructor(
    val id: String,
    val text: String,
    val options: SpeechOptions,
    private val onCancel: (String) -> Unit
) {
    private val lock = KNodePlatformLock()
    private val completionDeferred = CompletableDeferred<SpeechUtteranceStatus>()
    private var currentStatus: SpeechUtteranceStatus = SpeechUtteranceStatus.QUEUED
    private var currentErrorCode: Text2SpeechErrorCode? = null
    private var currentErrorMessage: String? = null

    val status: SpeechUtteranceStatus
        get() = lock.withLock { currentStatus }

    val errorCode: Text2SpeechErrorCode?
        get() = lock.withLock { currentErrorCode }

    val errorMessage: String?
        get() = lock.withLock { currentErrorMessage }

    val isDone: Boolean
        get() = lock.withLock { currentStatus.isTerminal }

    /**
     * Cancels this utterance if it is still queued, speaking, or paused.
     */
    fun cancel() {
        val shouldCancel = lock.withLock { !currentStatus.isTerminal }
        if (shouldCancel) {
            onCancel(id)
        }
    }

    /**
     * Suspends until this utterance reaches a terminal state ([SpeechUtteranceStatus.COMPLETED],
     * [SpeechUtteranceStatus.CANCELLED], or [SpeechUtteranceStatus.ERROR]).
     */
    suspend fun awaitCompletion(): SpeechUtteranceStatus = completionDeferred.await()

    internal fun markSpeaking() {
        lock.withLock {
            if (!currentStatus.isTerminal) {
                currentStatus = SpeechUtteranceStatus.SPEAKING
            }
        }
    }

    internal fun markPaused() {
        lock.withLock {
            if (!currentStatus.isTerminal) {
                currentStatus = SpeechUtteranceStatus.PAUSED
            }
        }
    }

    internal fun markResumed() {
        lock.withLock {
            if (!currentStatus.isTerminal) {
                currentStatus = SpeechUtteranceStatus.SPEAKING
            }
        }
    }

    internal fun markCompleted(): Boolean = finish(SpeechUtteranceStatus.COMPLETED, null, null)

    internal fun markCancelled(): Boolean = finish(SpeechUtteranceStatus.CANCELLED, null, null)

    internal fun markError(code: Text2SpeechErrorCode?, message: String?): Boolean =
        finish(SpeechUtteranceStatus.ERROR, code ?: Text2SpeechErrorCode.ENGINE_FAILURE, message)

    private fun finish(
        terminalStatus: SpeechUtteranceStatus,
        code: Text2SpeechErrorCode?,
        message: String?
    ): Boolean {
        val transitioned = lock.withLock {
            if (currentStatus.isTerminal) {
                false
            } else {
                currentStatus = terminalStatus
                currentErrorCode = code
                currentErrorMessage = message
                true
            }
        }
        if (transitioned && !completionDeferred.isCompleted) {
            completionDeferred.complete(terminalStatus)
        }
        return transitioned
    }
}
