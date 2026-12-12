package com.nexustools.genericui.ext.text2speech

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Shared thread-safe state, listener dispatch, utterance tracking, and voice-matching helper
 * used by [Text2SpeechEngine] and platform [Text2SpeechNativeImpl] backends.
 */
internal class Text2SpeechStateSupport {
    private val lock = KNodePlatformLock()
    private val listeners = mutableListOf<Text2SpeechListener>()
    private val handles = linkedMapOf<String, SpeechUtteranceHandle>()
    private var nextUtteranceSeq: Long = 1L
    private var listenerCallback: Text2SpeechListener? = null
    private var currentStatus: SpeechStatus = SpeechStatus.IDLE
    private var disposed: Boolean = false

    val isDisposed: Boolean
        get() = lock.withLock { disposed }

    val status: SpeechStatus
        get() = lock.withLock { currentStatus }

    fun setStatus(newStatus: SpeechStatus) {
        lock.withLock {
            if (!disposed) {
                currentStatus = newStatus
            }
        }
    }

    fun setListener(listener: Text2SpeechListener?) {
        lock.withLock {
            listenerCallback = listener
        }
    }

    fun emitNativeEvent(event: Text2SpeechEvent) {
        val target = lock.withLock {
            if (disposed) return@withLock null
            when (event.type) {
                Text2SpeechEventType.STARTED,
                Text2SpeechEventType.RESUMED -> currentStatus = SpeechStatus.SPEAKING
                Text2SpeechEventType.PAUSED -> currentStatus = SpeechStatus.PAUSED
                Text2SpeechEventType.COMPLETED,
                Text2SpeechEventType.CANCELLED -> currentStatus = SpeechStatus.IDLE
                Text2SpeechEventType.ERROR -> currentStatus = SpeechStatus.ERROR
                Text2SpeechEventType.STATUS_CHANGED -> currentStatus = event.status
                Text2SpeechEventType.BOUNDARY -> Unit
            }
            listenerCallback
        }
        target?.onText2SpeechEvent(event)
    }

    fun nextUtteranceId(): String = lock.withLock {
        "utt-${nextUtteranceSeq++}"
    }

    fun registerHandle(handle: SpeechUtteranceHandle) {
        lock.withLock {
            if (!disposed) {
                handles[handle.id] = handle
            }
        }
    }

    fun addEngineListener(listener: Text2SpeechListener) {
        lock.withLock {
            if (!disposed && listener !in listeners) {
                listeners.add(listener)
            }
        }
    }

    fun removeEngineListener(listener: Text2SpeechListener) {
        lock.withLock {
            listeners.remove(listener)
        }
    }

    fun handleEngineEvent(event: Text2SpeechEvent) {
        val snapshot: List<Text2SpeechListener>? = lock.withLock {
            if (disposed) return@withLock null
            val id = event.utteranceId
            val handle = if (id != null) handles[id] else null
            var shouldForward = true
            when (event.type) {
                Text2SpeechEventType.STARTED -> handle?.markSpeaking()
                Text2SpeechEventType.PAUSED -> {
                    if (handle != null) {
                        handle.markPaused()
                    } else {
                        for (h in handles.values) {
                            if (h.status == SpeechUtteranceStatus.SPEAKING) {
                                h.markPaused()
                            }
                        }
                    }
                }
                Text2SpeechEventType.RESUMED -> {
                    if (handle != null) {
                        handle.markResumed()
                    } else {
                        for (h in handles.values) {
                            if (h.status == SpeechUtteranceStatus.PAUSED) {
                                h.markResumed()
                            }
                        }
                    }
                }
                Text2SpeechEventType.COMPLETED -> {
                    if (id != null) {
                        val removed = handles.remove(id)
                        shouldForward = removed != null && removed.markCompleted()
                    }
                }
                Text2SpeechEventType.CANCELLED -> {
                    if (id != null) {
                        val removed = handles.remove(id)
                        shouldForward = removed != null && removed.markCancelled()
                    }
                }
                Text2SpeechEventType.ERROR -> {
                    if (id != null) {
                        val removed = handles.remove(id)
                        shouldForward = removed != null && removed.markError(event.errorCode, event.errorMessage)
                    }
                }
                Text2SpeechEventType.BOUNDARY,
                Text2SpeechEventType.STATUS_CHANGED -> Unit
            }
            if (shouldForward) listeners.toList() else null
        }
        if (snapshot != null) {
            for (l in snapshot) {
                l.onText2SpeechEvent(event)
            }
        }
    }

    fun cancelPendingHandles(excludeId: String? = null) {
        val cancelled = mutableListOf<SpeechUtteranceHandle>()
        val snapshot = lock.withLock {
            val iter = handles.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.key != excludeId) {
                    cancelled.add(entry.value)
                    iter.remove()
                }
            }
            listeners.toList()
        }
        for (h in cancelled) {
            if (h.markCancelled()) {
                val event = Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = h.id,
                    text = h.text,
                    status = SpeechStatus.IDLE
                )
                for (l in snapshot) {
                    l.onText2SpeechEvent(event)
                }
            }
        }
    }

    fun cancelSingleHandle(utteranceId: String) {
        val target = lock.withLock { handles.remove(utteranceId) } ?: return
        if (target.markCancelled()) {
            val snapshot = lock.withLock { listeners.toList() }
            val event = Text2SpeechEvent(
                type = Text2SpeechEventType.CANCELLED,
                utteranceId = target.id,
                text = target.text,
                status = SpeechStatus.IDLE
            )
            for (l in snapshot) {
                l.onText2SpeechEvent(event)
            }
        }
    }

    fun markDisposed() {
        val pending = mutableListOf<SpeechUtteranceHandle>()
        lock.withLock {
            if (disposed) return@withLock
            disposed = true
            currentStatus = SpeechStatus.IDLE
            listenerCallback = null
            listeners.clear()
            pending.addAll(handles.values)
            handles.clear()
        }
        for (h in pending) {
            h.markCancelled()
        }
    }

    companion object {
        fun ensureSupported(capabilities: Text2SpeechCapabilities) {
            if (!capabilities.isSupported) {
                throw Text2SpeechUnsupportedException(
                    capability = "text2speech",
                    backendName = capabilities.backendId,
                    message = capabilities.unavailableReason
                        ?: "Text-to-speech is not supported on backend '${capabilities.backendId}'."
                )
            }
        }

        fun matchVoice(
            voices: List<SpeechVoice>,
            voiceId: String?,
            languageTag: String?
        ): SpeechVoice? {
            if (!voiceId.isNullOrBlank()) {
                val needle = voiceId.trim()
                voices.firstOrNull { it.id.equals(needle, ignoreCase = true) }?.let { return it }
                voices.firstOrNull { it.name.equals(needle, ignoreCase = true) }?.let { return it }
                return null
            }
            if (!languageTag.isNullOrBlank()) {
                val normTarget = normalizeLanguageTag(languageTag)
                voices.firstOrNull { normalizeLanguageTag(it.languageTag) == normTarget }?.let { return it }
                val primary = normTarget.substringBefore('-')
                voices.firstOrNull {
                    val vNorm = normalizeLanguageTag(it.languageTag)
                    vNorm == primary || vNorm.substringBefore('-') == primary
                }?.let { return it }
            }
            return null
        }

        fun normalizeLanguageTag(raw: String): String =
            raw.trim().replace('_', '-').lowercase()
    }
}
