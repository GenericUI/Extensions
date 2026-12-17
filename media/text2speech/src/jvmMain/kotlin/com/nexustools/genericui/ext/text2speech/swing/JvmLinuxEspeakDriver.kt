package com.nexustools.genericui.ext.text2speech.swing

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
import com.nexustools.genericui.ext.text2speech.Text2SpeechStateSupport
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import java.lang.invoke.MethodHandle
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/**
 * JVM Linux host driver binding directly to `libespeak-ng` / `libespeak` via JDK 22+ FFM
 * (`java.lang.foreign`), with zero CLI subprocess shell-outs.
 *
 * When FFM or `libespeak-ng` / `libespeak` is unavailable on the host, [probeSupport] returns
 * `false` and operational calls throw [Text2SpeechUnsupportedException].
 */
internal class JvmLinuxEspeakDriver(
    libraryCandidates: List<String> = DEFAULT_LIBRARY_CANDIDATES
) : SwingHostTtsDriver {

    override val backendId: String = "swing-linux-espeak"

    private val lock = KNodePlatformLock()
    private val queueLock = KNodePlatformLock()
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GenericUI-JvmLinuxEspeak").apply { isDaemon = true }
    }
    private val queuedFutures = linkedMapOf<String, Future<*>>()
    private val cancelledIds = hashSetOf<String>()
    private var activeUtteranceId: String? = null
    private var activeCancelled: Boolean = false
    private var disposed: Boolean = false

    private val binding: NativeBinding? = loadNativeBinding(libraryCandidates)

    override val capabilities: Text2SpeechCapabilities
        get() {
            val supported = probeSupport()
            return Text2SpeechCapabilities(
                isSupported = supported,
                backendId = backendId,
                supportsVoiceSelection = supported,
                supportsLanguageSelection = supported,
                supportsRate = supported,
                supportsPitch = supported,
                supportsVolume = supported,
                supportsPauseResume = false,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = if (supported) {
                    null
                } else {
                    "libespeak-ng / libespeak shared library or JDK 22+ FFM native access is unavailable."
                }
            )
        }

    override fun probeSupport(): Boolean = lock.withLock {
        !disposed && binding != null
    }

    override fun listVoices(): List<SpeechVoice> {
        val native = ensureAvailable()
        return try {
            native.listVoices()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("espeak_ListVoices failed: ${e.message}")
            throw Text2SpeechException(
                message = "Failed to enumerate Linux eSpeak voices: ${e.message ?: "unknown error"}",
                errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                cause = e
            )
        }
    }

    override fun defaultVoice(): SpeechVoice? {
        val voices = listVoices()
        return voices.firstOrNull { it.isDefault } ?: voices.firstOrNull()
    }

    override fun defaultSettings(): SpeechDefaultSettings {
        val def = defaultVoice()
        return SpeechDefaultSettings(
            defaultVoiceId = def?.id,
            defaultLanguageTag = def?.languageTag,
            rate = 1.0f,
            pitch = 1.0f,
            volume = 1.0f
        )
    }

    override fun speak(
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        val native = ensureAvailable()
        var flushedQueued: List<String> = emptyList()
        var cancelActiveId: String? = null

        queueLock.withLock {
            if (disposed) {
                throw Text2SpeechException("JvmLinuxEspeakDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
            }
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                flushedQueued = queuedFutures.keys.toList()
                queuedFutures.values.forEach { it.cancel(false) }
                queuedFutures.clear()
                cancelledIds.addAll(flushedQueued)
                if (activeUtteranceId != null && !activeCancelled) {
                    activeCancelled = true
                    cancelActiveId = activeUtteranceId
                }
            }
            cancelledIds.remove(utteranceId)
            val future = executor.submit {
                runUtterance(native, utteranceId, text, options, onEvent)
            }
            queuedFutures[utteranceId] = future
        }

        if (cancelActiveId != null) {
            native.cancel()
        }
        for (id in flushedQueued) {
            onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = id,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        val native = ensureAvailable()
        var futureToCancel: Future<*>? = null
        var isActive = false
        queueLock.withLock {
            futureToCancel = queuedFutures.remove(utteranceId)
            if (futureToCancel != null) {
                cancelledIds.add(utteranceId)
            }
            if (activeUtteranceId == utteranceId && !activeCancelled) {
                activeCancelled = true
                isActive = true
            }
        }
        futureToCancel?.cancel(false)
        if (isActive) {
            native.cancel()
        }
    }

    override fun pause() {
        ensureAvailable()
        throw Text2SpeechUnsupportedException(
            capability = "text2speech.pause",
            backendName = backendId,
            message = "Pause/resume is not supported on '$backendId'."
        )
    }

    override fun resume() {
        ensureAvailable()
        throw Text2SpeechUnsupportedException(
            capability = "text2speech.resume",
            backendName = backendId,
            message = "Pause/resume is not supported on '$backendId'."
        )
    }

    override fun stop() {
        val native = ensureAvailable()
        stopInternal(native)
    }

    override fun dispose() {
        val native = lock.withLock {
            if (disposed) return
            disposed = true
            binding
        }
        if (native != null) {
            stopInternal(native)
        }
        executor.shutdownNow()
    }

    private fun stopInternal(native: NativeBinding) {
        var cancelActive = false
        queueLock.withLock {
            cancelledIds.addAll(queuedFutures.keys)
            queuedFutures.values.forEach { it.cancel(false) }
            queuedFutures.clear()
            if (activeUtteranceId != null && !activeCancelled) {
                activeCancelled = true
                cancelActive = true
            }
        }
        if (cancelActive) {
            native.cancel()
        }
    }

    private fun runUtterance(
        native: NativeBinding,
        utteranceId: String,
        text: String,
        options: SpeechOptions,
        onEvent: (Text2SpeechEvent) -> Unit
    ) {
        val skippedBeforeStart = queueLock.withLock {
            queuedFutures.remove(utteranceId)
            if (disposed || cancelledIds.remove(utteranceId)) {
                true
            } else {
                activeUtteranceId = utteranceId
                activeCancelled = false
                false
            }
        }
        if (skippedBeforeStart) {
            onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.IDLE
                )
            )
            return
        }

        try {
            val targetVoice = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
                ?: options.languageTag?.trim()?.takeIf { it.isNotEmpty() }
                ?: native.listVoices().let { voices ->
                    (voices.firstOrNull { it.isDefault } ?: voices.firstOrNull())?.id
                }
            if (targetVoice != null) {
                native.setVoiceByName(targetVoice)
            }
            val rateWpm = options.rate?.let { (175f * it).roundToInt().coerceIn(80, 450) } ?: (native.defaultRate ?: 175)
            val pitch = options.pitch?.let { (50f * it).roundToInt().coerceIn(0, 99) } ?: (native.defaultPitch ?: 50)
            val volume = options.volume?.let { (100f * it).roundToInt().coerceIn(0, 200) } ?: (native.defaultVolume ?: 100)
            native.setParameter(ESPEAK_RATE, rateWpm)
            native.setParameter(ESPEAK_PITCH, pitch)
            native.setParameter(ESPEAK_VOLUME, volume)

            onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.SPEAKING
                )
            )

            val ok = native.synthUtf8(text) && native.synchronize()
            val cancelled = queueLock.withLock { activeCancelled }
            if (cancelled) {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.IDLE
                    )
                )
            } else if (ok) {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.COMPLETED,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.IDLE
                    )
                )
            } else {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "libespeak synthesis failed."
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("JvmLinuxEspeakDriver synthesis error: ${e.message}", e)
            onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.ERROR,
                    utteranceId = utteranceId,
                    text = text,
                    status = SpeechStatus.ERROR,
                    errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                    errorMessage = e.message ?: "libespeak invocation failed."
                )
            )
        } finally {
            queueLock.withLock {
                if (activeUtteranceId == utteranceId) {
                    activeUtteranceId = null
                    activeCancelled = false
                }
            }
        }
    }

    private fun ensureAvailable(): NativeBinding {
        val isDisposed = lock.withLock { disposed }
        if (isDisposed) {
            throw Text2SpeechException("JvmLinuxEspeakDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
        }
        Text2SpeechStateSupport.ensureSupported(capabilities)
        return binding ?: throw Text2SpeechUnsupportedException(
            capability = "text2speech",
            backendName = backendId,
            message = capabilities.unavailableReason ?: "libespeak-ng unavailable."
        )
    }

    private class NativeBinding(
        private val ffm: JvmTtsFfmHelper,
        private val fnInitialize: MethodHandle,
        private val fnSynth: MethodHandle,
        private val fnCancel: MethodHandle,
        private val fnSynchronize: MethodHandle,
        private val fnSetParameter: MethodHandle?,
        private val fnGetParameter: MethodHandle?,
        private val fnSetVoiceByName: MethodHandle?,
        private val fnListVoices: MethodHandle?
    ) {
        private val nativeLock = KNodePlatformLock()
        private var initialized = false
        var defaultRate: Int? = null
            private set
        var defaultPitch: Int? = null
            private set
        var defaultVolume: Int? = null
            private set

        fun ensureInitialized(): Boolean = nativeLock.withLock {
            if (initialized) return@withLock true
            val sampleRate = fnInitialize.invoke(0, 0, ffm.nullSegment, 0) as Int
            if (sampleRate > 0) {
                initialized = true
                defaultRate = fnGetParameter?.invoke(ESPEAK_RATE, 0) as? Int
                defaultPitch = fnGetParameter?.invoke(ESPEAK_PITCH, 0) as? Int
                defaultVolume = fnGetParameter?.invoke(ESPEAK_VOLUME, 0) as? Int
                true
            } else {
                false
            }
        }

        fun listVoices(): List<SpeechVoice> = nativeLock.withLock {
            if (!initialized || fnListVoices == null) return@withLock emptyList()
            val listPtr = fnListVoices.invoke(ffm.nullSegment)
            if (ffm.isNull(listPtr)) return@withLock emptyList()
            val maxEntries = 1024
            val boundedList = ffm.reinterpret(listPtr, maxEntries.toLong() * ffm.addressByteSize)
            val result = mutableListOf<SpeechVoice>()
            var idx = 0
            while (idx < maxEntries) {
                val voicePtr = ffm.getAddress(boundedList, idx.toLong() * ffm.addressByteSize)
                if (ffm.isNull(voicePtr)) break
                idx++
                val voice = ffm.reinterpret(voicePtr, 32L)
                val namePtr = ffm.getAddress(voice, 0L)
                val langPtr = ffm.getAddress(voice, ffm.addressByteSize)
                val idPtr = ffm.getAddress(voice, ffm.addressByteSize * 2L)
                val genderByte = ffm.getByte(voice, ffm.addressByteSize * 3L).toInt() and 0xFF

                val name = ffm.readUtf8(namePtr)?.trim().orEmpty()
                val id = ffm.readUtf8(idPtr)?.trim().orEmpty().ifEmpty { name }
                if (id.isEmpty()) continue
                val rawLang = if (!ffm.isNull(langPtr)) {
                    val boundedLang = ffm.reinterpret(langPtr, 64L)
                    if (ffm.getByte(boundedLang, 0L).toInt() != 0) {
                        val addr = ffm.addressOf(langPtr) + 1L
                        ffm.readUtf8(ffm.segmentOfAddress(addr, 63L), 63L)?.trim()
                    } else {
                        null
                    }
                } else {
                    null
                }.orEmpty().ifEmpty { "und" }
                val gender = when (genderByte) {
                    1 -> SpeechVoiceGender.MALE
                    2 -> SpeechVoiceGender.FEMALE
                    else -> SpeechVoiceGender.UNSPECIFIED
                }
                result.add(
                    SpeechVoice(
                        id = id,
                        name = name.ifEmpty { id },
                        languageTag = rawLang,
                        gender = gender,
                        quality = SpeechVoiceQuality.DEFAULT,
                        isDefault = rawLang.equals("en", ignoreCase = true) || rawLang.equals("en-us", ignoreCase = true),
                        isNetworkRequired = false
                    )
                )
            }
            result
        }

        fun setVoiceByName(name: String): Boolean = nativeLock.withLock {
            if (!initialized || fnSetVoiceByName == null) return@withLock false
            val arena = ffm.newSharedArena()
            try {
                val cName = ffm.allocateUtf8(arena, name)
                (fnSetVoiceByName.invoke(cName) as Int) == 0
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun setParameter(parameter: Int, value: Int): Boolean = nativeLock.withLock {
            if (!initialized || fnSetParameter == null) return@withLock false
            (fnSetParameter.invoke(parameter, value, 0) as Int) == 0
        }

        fun synthUtf8(text: String): Boolean = nativeLock.withLock {
            if (!initialized) return@withLock false
            val arena = ffm.newSharedArena()
            try {
                val byteLen = (text.toByteArray(StandardCharsets.UTF_8).size + 1).toLong()
                val buf = ffm.allocateUtf8(arena, text)
                val uid = ffm.allocateIntCell(arena, 0)
                val flags = ESPEAK_CHARS_UTF8 or ESPEAK_ENDPAUSE
                val rc = fnSynth.invoke(buf, byteLen, 0, 1, 0, flags, uid, ffm.nullSegment) as Int
                rc == 0
            } finally {
                ffm.closeArena(arena)
            }
        }

        fun synchronize(): Boolean = (fnSynchronize.invoke() as Int) == 0

        fun cancel(): Boolean = nativeLock.withLock {
            if (!initialized) return@withLock false
            (fnCancel.invoke() as Int) == 0
        }
    }

    private fun loadNativeBinding(candidates: List<String>): NativeBinding? {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        if ("nux" !in osName && "nix" !in osName && "aix" !in osName) return null
        val ffm = JvmTtsFfmHelper.getOrNull() ?: return null
        for (candidate in candidates) {
            val lookup = ffm.loadLibraryOrNull(candidate) ?: continue
            val fnInitialize = ffm.downcall(
                lookup,
                "espeak_Initialize",
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutAddress,
                ffm.layoutInt
            ) ?: continue
            val fnSynth = ffm.downcall(
                lookup,
                "espeak_Synth",
                ffm.layoutInt,
                ffm.layoutAddress,
                ffm.layoutLong,
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutAddress,
                ffm.layoutAddress
            ) ?: continue
            val fnCancel = ffm.downcall(lookup, "espeak_Cancel", ffm.layoutInt) ?: continue
            val fnSynchronize = ffm.downcall(lookup, "espeak_Synchronize", ffm.layoutInt) ?: continue
            val fnSetParameter = ffm.downcall(
                lookup,
                "espeak_SetParameter",
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutInt
            )
            val fnGetParameter = ffm.downcall(
                lookup,
                "espeak_GetParameter",
                ffm.layoutInt,
                ffm.layoutInt,
                ffm.layoutInt
            )
            val fnSetVoiceByName = ffm.downcall(
                lookup,
                "espeak_SetVoiceByName",
                ffm.layoutInt,
                ffm.layoutAddress
            )
            val fnListVoices = ffm.downcall(
                lookup,
                "espeak_ListVoices",
                ffm.layoutAddress,
                ffm.layoutAddress
            )
            val binding = NativeBinding(
                ffm = ffm,
                fnInitialize = fnInitialize,
                fnSynth = fnSynth,
                fnCancel = fnCancel,
                fnSynchronize = fnSynchronize,
                fnSetParameter = fnSetParameter,
                fnGetParameter = fnGetParameter,
                fnSetVoiceByName = fnSetVoiceByName,
                fnListVoices = fnListVoices
            )
            if (binding.ensureInitialized()) {
                return binding
            }
        }
        return null
    }

    companion object {
        private val logger = NullLogger("genericui:text2speech:jvm-espeak")

        val DEFAULT_LIBRARY_CANDIDATES: List<String> = listOf(
            "libespeak-ng.so.1",
            "libespeak-ng.so",
            "libespeak.so.1",
            "libespeak.so"
        )

        private const val ESPEAK_CHARS_UTF8: Int = 1
        private const val ESPEAK_ENDPAUSE: Int = 0x1000
        private const val ESPEAK_RATE: Int = 1
        private const val ESPEAK_VOLUME: Int = 2
        private const val ESPEAK_PITCH: Int = 3
    }
}
