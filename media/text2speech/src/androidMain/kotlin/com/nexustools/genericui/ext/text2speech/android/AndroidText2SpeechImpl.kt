package com.nexustools.genericui.ext.text2speech.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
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
import com.nexustools.genericui.ext.text2speech.Text2SpeechListener
import com.nexustools.genericui.ext.text2speech.Text2SpeechNativeImpl
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.threading.GenericUiThreading
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Android implementation of [Text2SpeechNativeImpl] backed by `android.speech.tts.TextToSpeech`.
 */
internal class AndroidText2SpeechImpl(
    contextProvider: () -> Context? = {
        AndroidViewHandle.activeContext?.applicationContext
            ?: AndroidPreferenceStoreImpl.applicationContext
            ?: AndroidViewHandle.activeContext
    }
) : Text2SpeechNativeImpl {

    private data class QueuedSpeak(
        val utteranceId: String,
        val text: String,
        val options: SpeechOptions
    )

    private val lock = Any()
    private val state = Text2SpeechStateSupport()
    private val activeTexts = linkedMapOf<String, String>()
    private val pendingSpeaks = ArrayDeque<QueuedSpeak>()
    private val initLatch = CountDownLatch(1)

    private var ttsEngine: TextToSpeech? = null
    private var servicePresent: Boolean = false
    private var initialized: Boolean = false
    private var initFailed: Boolean = false
    private var unavailableReason: String? = null
    private var initialDefaultVoice: Voice? = null
    private var systemDefaultRateMultiplier: Float = 1.0f
    private var systemDefaultPitchMultiplier: Float = 1.0f

    init {
        val ctx = try {
            contextProvider()?.let { it.applicationContext ?: it }
        } catch (_: Throwable) {
            null
        }
        if (ctx == null) {
            servicePresent = false
            initFailed = true
            unavailableReason = "Android Context is unavailable."
            state.setStatus(SpeechStatus.UNSUPPORTED)
            initLatch.countDown()
        } else {
            val hasService = hasTtsEngineService(ctx)
            servicePresent = hasService
            if (!hasService) {
                initFailed = true
                unavailableReason = "No Android TTS service ('android.intent.action.TTS_SERVICE') is installed."
                state.setStatus(SpeechStatus.UNSUPPORTED)
                initLatch.countDown()
            } else {
                snapshotSystemSettings(ctx)
                try {
                    lateinit var created: TextToSpeech
                    created = TextToSpeech(ctx) { initStatus ->
                        onEngineInitialized(created, initStatus)
                    }
                    ttsEngine = created
                    if (Looper.myLooper() != Looper.getMainLooper()) {
                        initLatch.await(500L, TimeUnit.MILLISECONDS)
                    }
                } catch (t: Throwable) {
                    servicePresent = false
                    initFailed = true
                    unavailableReason = t.message ?: "Failed to construct Android TextToSpeech."
                    state.setStatus(SpeechStatus.UNSUPPORTED)
                    initLatch.countDown()
                }
            }
        }
    }

    override val capabilities: Text2SpeechCapabilities
        get() {
            val supported = synchronized(lock) { servicePresent && !initFailed }
            return Text2SpeechCapabilities(
                isSupported = supported,
                backendId = "android-tts",
                supportsVoiceSelection = supported,
                supportsLanguageSelection = supported,
                supportsRate = supported,
                supportsPitch = supported,
                supportsVolume = supported,
                supportsPauseResume = false,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = synchronized(lock) { unavailableReason }
            )
        }

    override val status: SpeechStatus
        get() = if (!capabilities.isSupported) SpeechStatus.UNSUPPORTED else state.status

    override val isDisposed: Boolean
        get() = state.isDisposed

    override fun setListener(listener: Text2SpeechListener?) {
        state.setListener(listener)
    }

    override fun speak(utteranceId: String, text: String, options: SpeechOptions) {
        ensureSupportedAndActive()
        val req = QueuedSpeak(utteranceId, text, options)
        val readyTts: TextToSpeech? = synchronized(lock) {
            if (!initialized) {
                if (options.queueMode == SpeechQueueMode.FLUSH) {
                    pendingSpeaks.clear()
                }
                pendingSpeaks.addLast(req)
                null
            } else {
                ttsEngine
            }
        }
        if (readyTts != null) {
            dispatchSpeakToAndroidTts(readyTts, req)
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        ensureSupportedAndActive()
        val hadPending = synchronized(lock) {
            val removedPending = pendingSpeaks.removeAll { it.utteranceId == utteranceId }
            val isActive = activeTexts.containsKey(utteranceId)
            removedPending || isActive
        }
        if (hadPending) {
            val text = synchronized(lock) { activeTexts.remove(utteranceId) }
            try {
                ttsEngine?.stop()
            } catch (_: Throwable) {
            }
            emitLogicEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun pause(): Unit = throw Text2SpeechUnsupportedException(
        capability = "text2speech.pause",
        backendName = "android-tts",
        message = "Android TextToSpeech does not support pause/resume."
    )

    override fun resume(): Unit = throw Text2SpeechUnsupportedException(
        capability = "text2speech.resume",
        backendName = "android-tts",
        message = "Android TextToSpeech does not support pause/resume."
    )

    override fun stop() {
        ensureSupportedAndActive()
        val cleared = synchronized(lock) {
            val ids = mutableListOf<Pair<String, String>>()
            while (pendingSpeaks.isNotEmpty()) {
                val p = pendingSpeaks.removeFirst()
                ids.add(p.utteranceId to p.text)
            }
            for ((id, txt) in activeTexts) {
                ids.add(id to txt)
            }
            activeTexts.clear()
            ids
        }
        try {
            ttsEngine?.stop()
        } catch (_: Throwable) {
        }
        for ((id, txt) in cleared) {
            emitLogicEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = id,
                    text = txt,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun listVoices(): List<SpeechVoice> {
        ensureSupportedAndActive()
        val tts = synchronized(lock) { ttsEngine } ?: return emptyList()
        val defId = synchronized(lock) { initialDefaultVoice?.name } ?: try {
            tts.defaultVoice?.name
        } catch (_: Throwable) {
            null
        }
        val rawVoices = try {
            tts.voices
        } catch (_: Throwable) {
            null
        } ?: return emptyList()
        return rawVoices.map { v -> toSpeechVoice(v, isDefault = (defId != null && v.name == defId)) }
    }

    override fun defaultVoice(): SpeechVoice? {
        ensureSupportedAndActive()
        val tts = synchronized(lock) { ttsEngine } ?: return null
        val def = synchronized(lock) { initialDefaultVoice } ?: try {
            tts.defaultVoice
        } catch (_: Throwable) {
            null
        } ?: return null
        return toSpeechVoice(def, isDefault = true)
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        ensureSupportedAndActive()
        val defVoice = defaultVoice()
        return SpeechDefaultSettings(
            defaultVoiceId = defVoice?.id,
            defaultLanguageTag = defVoice?.languageTag,
            rate = systemDefaultRateMultiplier,
            pitch = systemDefaultPitchMultiplier,
            volume = 1.0f
        )
    }

    override fun dispose() {
        if (state.isDisposed) return
        val engine = synchronized(lock) {
            pendingSpeaks.clear()
            activeTexts.clear()
            val e = ttsEngine
            ttsEngine = null
            e
        }
        state.markDisposed()
        if (engine != null) {
            try {
                engine.stop()
            } catch (_: Throwable) {
            }
            try {
                engine.shutdown()
            } catch (_: Throwable) {
            }
        }
    }

    private fun onEngineInitialized(engine: TextToSpeech, status: Int) {
        val pendingCopy: List<QueuedSpeak>
        if (status != TextToSpeech.SUCCESS) {
            synchronized(lock) {
                initFailed = true
                unavailableReason = "Android TextToSpeech initialization failed (status=$status)."
                pendingCopy = pendingSpeaks.toList()
                pendingSpeaks.clear()
            }
            state.setStatus(SpeechStatus.UNSUPPORTED)
            initLatch.countDown()
            for (req in pendingCopy) {
                emitLogicEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = req.utteranceId,
                        text = req.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.NOT_INITIALIZED,
                        errorMessage = "Android TextToSpeech initialization failed (status=$status)."
                    )
                )
            }
            return
        }

        try {
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    val id = utteranceId ?: return
                    val txt = synchronized(lock) { activeTexts[id] }
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.STARTED,
                            utteranceId = id,
                            text = txt,
                            status = SpeechStatus.SPEAKING
                        )
                    )
                }

                override fun onDone(utteranceId: String?) {
                    val id = utteranceId ?: return
                    val (txt, emptyAfter) = synchronized(lock) {
                        val t = activeTexts.remove(id)
                        t to activeTexts.isEmpty()
                    }
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.COMPLETED,
                            utteranceId = id,
                            text = txt,
                            status = if (emptyAfter) SpeechStatus.IDLE else SpeechStatus.SPEAKING
                        )
                    )
                }

                @Deprecated("Deprecated in Android API 21")
                override fun onError(utteranceId: String?) {
                    handleAndroidError(utteranceId, -1)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    handleAndroidError(utteranceId, errorCode)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    val id = utteranceId ?: return
                    val (txt, emptyAfter) = synchronized(lock) {
                        val t = activeTexts.remove(id)
                        t to activeTexts.isEmpty()
                    }
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.CANCELLED,
                            utteranceId = id,
                            text = txt,
                            status = if (emptyAfter) SpeechStatus.IDLE else SpeechStatus.SPEAKING
                        )
                    )
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    val id = utteranceId ?: return
                    val txt = synchronized(lock) { activeTexts[id] }
                    emitLogicEvent(
                        Text2SpeechEvent(
                            type = Text2SpeechEventType.BOUNDARY,
                            utteranceId = id,
                            text = txt,
                            charIndex = start,
                            charLength = (end - start).coerceAtLeast(0),
                            status = SpeechStatus.SPEAKING
                        )
                    )
                }
            })
        } catch (_: Throwable) {
        }

        val defVoice = try {
            engine.defaultVoice
        } catch (_: Throwable) {
            null
        }
        synchronized(lock) {
            initialDefaultVoice = defVoice
            initialized = true
            pendingCopy = pendingSpeaks.toList()
            pendingSpeaks.clear()
        }
        initLatch.countDown()

        for (req in pendingCopy) {
            if (!state.isDisposed) {
                dispatchSpeakToAndroidTts(engine, req)
            }
        }
    }

    private fun handleAndroidError(utteranceId: String?, androidErrorCode: Int) {
        val id = utteranceId ?: return
        val txt = synchronized(lock) { activeTexts.remove(id) }
        emitLogicEvent(
            Text2SpeechEvent(
                type = Text2SpeechEventType.ERROR,
                utteranceId = id,
                text = txt,
                status = SpeechStatus.ERROR,
                errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                errorMessage = "Android TTS synthesis error (code=$androidErrorCode)."
            )
        )
    }

    private fun dispatchSpeakToAndroidTts(engine: TextToSpeech, req: QueuedSpeak) {
        val options = req.options
        // Restore default voice when both voiceId and languageTag are null.
        if (!options.voiceId.isNullOrBlank()) {
            val allVoices = try {
                engine.voices?.toList().orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
            val matched = allVoices.firstOrNull { it.name.equals(options.voiceId.trim(), ignoreCase = true) }
            if (matched == null) {
                emitLogicEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = req.utteranceId,
                        text = req.text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.VOICE_NOT_FOUND,
                        errorMessage = "Android TTS voice '${options.voiceId}' was not found."
                    )
                )
                return
            }
            try {
                engine.voice = matched
            } catch (_: Throwable) {
            }
        } else if (!options.languageTag.isNullOrBlank()) {
            try {
                val locale = Locale.forLanguageTag(options.languageTag)
                engine.setLanguage(locale)
            } catch (_: Throwable) {
            }
        } else {
            val defVoice = synchronized(lock) { initialDefaultVoice }
            if (defVoice != null) {
                try {
                    engine.voice = defVoice
                } catch (_: Throwable) {
                }
            }
        }

        // Apply rate/pitch or restore 1.0f system multipliers when null.
        try {
            engine.setSpeechRate(options.rate ?: 1.0f)
        } catch (_: Throwable) {
        }
        try {
            engine.setPitch(options.pitch ?: 1.0f)
        } catch (_: Throwable) {
        }

        val bundle = options.volume?.let { vol ->
            Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol.coerceIn(0f, 1f))
            }
        }
        val queueFlag = if (options.queueMode == SpeechQueueMode.FLUSH) {
            TextToSpeech.QUEUE_FLUSH
        } else {
            TextToSpeech.QUEUE_ADD
        }

        synchronized(lock) {
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                activeTexts.clear()
            }
            activeTexts[req.utteranceId] = req.text
        }

        val res = try {
            engine.speak(req.text, queueFlag, bundle, req.utteranceId)
        } catch (_: Throwable) {
            TextToSpeech.ERROR
        }
        if (res != TextToSpeech.SUCCESS) {
            synchronized(lock) {
                activeTexts.remove(req.utteranceId)
            }
            emitLogicEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = req.utteranceId,
                    text = req.text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = "TextToSpeech.speak returned error status $res."
                )
            )
        }
    }

    private fun hasTtsEngineService(ctx: Context): Boolean = try {
        val pm = ctx.packageManager
        val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val services = pm.queryIntentServices(intent, 0)
        services.isNotEmpty()
    } catch (_: Throwable) {
        false
    }

    private fun snapshotSystemSettings(ctx: Context) {
        try {
            val cr = ctx.contentResolver
            val rawRate = Settings.Secure.getInt(cr, Settings.Secure.TTS_DEFAULT_RATE, 100)
            val rawPitch = Settings.Secure.getInt(cr, Settings.Secure.TTS_DEFAULT_PITCH, 100)
            systemDefaultRateMultiplier = (rawRate / 100f).takeIf { it > 0f } ?: 1.0f
            systemDefaultPitchMultiplier = (rawPitch / 100f).takeIf { it > 0f } ?: 1.0f
        } catch (_: Throwable) {
            systemDefaultRateMultiplier = 1.0f
            systemDefaultPitchMultiplier = 1.0f
        }
    }

    private fun toSpeechVoice(voice: Voice, isDefault: Boolean): SpeechVoice {
        val quality = when {
            voice.quality >= Voice.QUALITY_VERY_HIGH -> SpeechVoiceQuality.PREMIUM
            voice.quality >= Voice.QUALITY_HIGH -> SpeechVoiceQuality.ENHANCED
            voice.quality >= Voice.QUALITY_NORMAL -> SpeechVoiceQuality.NORMAL
            else -> SpeechVoiceQuality.DEFAULT
        }
        return SpeechVoice(
            id = voice.name,
            name = voice.name,
            languageTag = voice.locale?.toLanguageTag().orEmpty().ifBlank { "und" },
            gender = SpeechVoiceGender.UNSPECIFIED,
            quality = quality,
            isDefault = isDefault,
            isNetworkRequired = voice.isNetworkConnectionRequired
        )
    }

    private fun ensureSupportedAndActive() {
        Text2SpeechStateSupport.ensureSupported(capabilities)
        if (state.isDisposed) {
            throw Text2SpeechException(
                message = "AndroidText2SpeechImpl has been disposed.",
                errorCode = Text2SpeechErrorCode.DISPOSED
            )
        }
    }

    private fun emitLogicEvent(event: Text2SpeechEvent) {
        GenericUiThreading.runOnLogic {
            state.emitNativeEvent(event)
        }
    }
}
