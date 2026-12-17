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
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * JVM macOS host driver binding directly to `AVFAudio.framework` (`AVSpeechSynthesizer`,
 * `AVSpeechSynthesisVoice`, `AVSpeechUtterance`) via `libobjc.A.dylib` and JDK 22+ FFM
 * (`java.lang.foreign`), with zero `/usr/bin/say` CLI shell-outs.
 */
internal class JvmMacosSayDriver : SwingHostTtsDriver {

    override val backendId: String = "swing-macos-say"

    private data class TrackedUtterance(
        val utteranceId: String,
        val text: String,
        val onEvent: (Text2SpeechEvent) -> Unit,
        var startedEmitted: Boolean = false,
        var finished: Boolean = false
    )

    private val lock = KNodePlatformLock()
    private val objc: MacosAvSpeechBinding? = MacosAvSpeechBinding.getOrNull()
    private val activeUtterances = linkedMapOf<Long, TrackedUtterance>()

    private var synthesizer: Any? = null
    private var synthesizerAddress: Long = 0L
    private var delegateInstance: Any? = null
    private var disposed: Boolean = false
    private var monitorFuture: ScheduledFuture<*>? = null

    private val monitorExecutor = if (objc != null) {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "GenericUI-JvmMacosAvSpeech").apply { isDaemon = true }
        }
    } else {
        null
    }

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
                supportsPauseResume = supported,
                supportsQueueFlush = supported,
                obeysSystemDefaults = true,
                unavailableReason = if (supported) {
                    null
                } else {
                    "AVFAudio AVSpeechSynthesizer or JDK 22+ FFM native access is unavailable."
                }
            )
        }

    override fun probeSupport(): Boolean {
        val isDisposed = lock.withLock { disposed }
        if (isDisposed) return false
        return objc?.hasAnyVoices == true
    }

    override fun listVoices(): List<SpeechVoice> {
        val binding = ensureOperational()
        return binding.listVoices()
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
        val binding = ensureOperational()
        val synth = ensureSynthesizer(binding)
        var cancelledItems: List<TrackedUtterance> = emptyList()

        binding.withAutoreleasePool {
            if (options.queueMode == SpeechQueueMode.FLUSH) {
                cancelledItems = lock.withLock {
                    activeUtterances.values.filter { !it.finished }.also { list ->
                        list.forEach { it.finished = true }
                        activeUtterances.clear()
                    }
                }
                binding.stopImmediate(synth)
            }

            val utterance = binding.createUtterance(text, options)
            if (utterance == null) {
                onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.ERROR,
                        utteranceId = utteranceId,
                        text = text,
                        status = SpeechStatus.ERROR,
                        errorCode = Text2SpeechErrorCode.ENGINE_FAILURE,
                        errorMessage = "Failed to allocate AVSpeechUtterance."
                    )
                )
                return@withAutoreleasePool
            }

            val uttAddr = binding.ffm.addressOf(utterance)
            binding.retain(utterance)
            lock.withLock {
                if (disposed) {
                    binding.release(utterance)
                    throw Text2SpeechException("JvmMacosSayDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
                }
                activeUtterances[uttAddr] = TrackedUtterance(utteranceId, text, onEvent)
            }

            binding.speakUtterance(synth, utterance)
            ensureCompletionMonitor(binding)
        }

        for (item in cancelledItems) {
            item.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = item.utteranceId,
                    text = item.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun cancelUtterance(utteranceId: String) {
        val binding = ensureOperational()
        val cancelled = lock.withLock {
            val entry = activeUtterances.entries.firstOrNull { it.value.utteranceId == utteranceId }
            if (entry != null && !entry.value.finished) {
                entry.value.finished = true
                activeUtterances.remove(entry.key)
                entry.value to entry.key
            } else {
                null
            }
        }
        val synth = lock.withLock { synthesizer }
        if (cancelled != null) {
            binding.ffm.segmentOfAddress(cancelled.second, 0L).let { seg ->
                binding.withAutoreleasePool {
                    binding.release(seg)
                }
            }
            if (synth != null) {
                val hasRemaining = lock.withLock { activeUtterances.isNotEmpty() }
                if (!hasRemaining) {
                    binding.withAutoreleasePool {
                        binding.stopImmediate(synth)
                    }
                }
            }
            cancelled.first.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = cancelled.first.utteranceId,
                    text = cancelled.first.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun pause() {
        val binding = ensureOperational()
        val synth = lock.withLock { synthesizer } ?: return
        binding.withAutoreleasePool {
            binding.pauseImmediate(synth)
        }
    }

    override fun resume() {
        val binding = ensureOperational()
        val synth = lock.withLock { synthesizer } ?: return
        binding.withAutoreleasePool {
            binding.continueSpeaking(synth)
        }
    }

    override fun stop() {
        val binding = ensureOperational()
        val synth = lock.withLock { synthesizer }
        val toCancel = lock.withLock {
            activeUtterances.entries.map { it.key to it.value }.also {
                it.forEach { (_, tracked) -> tracked.finished = true }
                activeUtterances.clear()
            }
        }
        if (synth != null) {
            binding.withAutoreleasePool {
                binding.stopImmediate(synth)
            }
        }
        for ((addr, tracked) in toCancel) {
            binding.withAutoreleasePool {
                binding.release(binding.ffm.segmentOfAddress(addr, 0L))
            }
            tracked.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.CANCELLED,
                    utteranceId = tracked.utteranceId,
                    text = tracked.text,
                    status = SpeechStatus.IDLE
                )
            )
        }
    }

    override fun dispose() {
        val binding = objc
        var synthAddrToUnregister = 0L
        var synthObj: Any? = null
        var delegateObj: Any? = null
        var leftoverAddrs: List<Long> = emptyList()

        lock.withLock {
            if (disposed) return
            disposed = true
            monitorFuture?.cancel(false)
            monitorFuture = null
            synthAddrToUnregister = synthesizerAddress
            synthesizerAddress = 0L
            synthObj = synthesizer
            synthesizer = null
            delegateObj = delegateInstance
            delegateInstance = null
            leftoverAddrs = activeUtterances.keys.toList()
            activeUtterances.clear()
        }

        if (synthAddrToUnregister != 0L) {
            driversBySynthesizer.remove(synthAddrToUnregister)
        }
        if (binding != null) {
            binding.withAutoreleasePool {
                if (synthObj != null) {
                    binding.stopImmediate(synthObj!!)
                    binding.setDelegate(synthObj!!, binding.ffm.nullSegment)
                    binding.release(synthObj!!)
                }
                if (delegateObj != null) {
                    binding.release(delegateObj!!)
                }
                for (addr in leftoverAddrs) {
                    binding.release(binding.ffm.segmentOfAddress(addr, 0L))
                }
            }
        }
        monitorExecutor?.shutdownNow()
    }

    private fun ensureOperational(): MacosAvSpeechBinding {
        if (lock.withLock { disposed }) {
            throw Text2SpeechException("JvmMacosSayDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
        }
        Text2SpeechStateSupport.ensureSupported(capabilities)
        return objc!!
    }

    private fun ensureSynthesizer(binding: MacosAvSpeechBinding): Any {
        lock.withLock {
            synthesizer?.let { return it }
        }
        val (synth, delegate, addr) = binding.withAutoreleasePool {
            val s = binding.allocInitSynthesizer()
            val d = binding.allocInitDelegate()
            if (s != null && d != null) {
                binding.setDelegate(s, d)
            }
            Triple(s, d, if (s != null) binding.ffm.addressOf(s) else 0L)
        }
        if (synth == null) {
            throw Text2SpeechException(
                message = "Failed to instantiate AVSpeechSynthesizer.",
                errorCode = Text2SpeechErrorCode.ENGINE_FAILURE
            )
        }
        lock.withLock {
            if (disposed) {
                binding.withAutoreleasePool {
                    binding.setDelegate(synth, binding.ffm.nullSegment)
                    binding.release(synth)
                    delegate?.let { binding.release(it) }
                }
                throw Text2SpeechException("JvmMacosSayDriver has been disposed.", Text2SpeechErrorCode.DISPOSED)
            }
            synthesizer = synth
            synthesizerAddress = addr
            delegateInstance = delegate
            driversBySynthesizer[addr] = this
        }
        return synth
    }

    private fun ensureCompletionMonitor(binding: MacosAvSpeechBinding) {
        val exec = monitorExecutor ?: return
        lock.withLock {
            if (monitorFuture != null || disposed) return
            monitorFuture = exec.scheduleAtFixedRate({
                pollIdleCompletion(binding)
            }, 40L, 40L, TimeUnit.MILLISECONDS)
        }
    }

    private fun pollIdleCompletion(binding: MacosAvSpeechBinding) {
        val (isDisposed, synth, hasActive) = lock.withLock {
            Triple(disposed, synthesizer, activeUtterances.isNotEmpty())
        }
        if (isDisposed || !hasActive || synth == null) {
            lock.withLock {
                if (disposed || activeUtterances.isEmpty()) {
                    monitorFuture?.cancel(false)
                    monitorFuture = null
                }
            }
            return
        }
        val stillSpeaking = binding.withAutoreleasePool {
            binding.isSpeaking(synth) || binding.isPaused(synth)
        }
        if (!stillSpeaking) {
            // Fallback completion reconciliation if JVM headless process does not pump NSRunLoop.
            val completed = lock.withLock {
                activeUtterances.entries
                    .filter { it.value.startedEmitted && !it.value.finished }
                    .map { it.key to it.value }
                    .also { entries ->
                        for ((addr, tracked) in entries) {
                            tracked.finished = true
                            activeUtterances.remove(addr)
                        }
                    }
            }
            for ((addr, tracked) in completed) {
                binding.withAutoreleasePool {
                    binding.release(binding.ffm.segmentOfAddress(addr, 0L))
                }
                tracked.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.COMPLETED,
                        utteranceId = tracked.utteranceId,
                        text = tracked.text,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
    }

    private fun handleDelegateCallback(kind: DelegateCallbackKind, uttAddr: Long) {
        val binding = objc ?: return
        val tracked = lock.withLock<TrackedUtterance?> {
            val item = activeUtterances[uttAddr] ?: return@withLock null
            when (kind) {
                DelegateCallbackKind.START -> {
                    item.startedEmitted = true
                    item
                }
                DelegateCallbackKind.PAUSE, DelegateCallbackKind.RESUME -> item
                DelegateCallbackKind.FINISH, DelegateCallbackKind.CANCEL -> {
                    if (item.finished) {
                        null
                    } else {
                        item.finished = true
                        activeUtterances.remove(uttAddr)
                        item
                    }
                }
            }
        } ?: return

        when (kind) {
            DelegateCallbackKind.START -> tracked.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.STARTED,
                    utteranceId = tracked.utteranceId,
                    text = tracked.text,
                    status = SpeechStatus.SPEAKING
                )
            )
            DelegateCallbackKind.PAUSE -> tracked.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.PAUSED,
                    utteranceId = tracked.utteranceId,
                    text = tracked.text,
                    status = SpeechStatus.PAUSED
                )
            )
            DelegateCallbackKind.RESUME -> tracked.onEvent(
                Text2SpeechEvent(
                    type = Text2SpeechEventType.RESUMED,
                    utteranceId = tracked.utteranceId,
                    text = tracked.text,
                    status = SpeechStatus.SPEAKING
                )
            )
            DelegateCallbackKind.FINISH -> {
                binding.withAutoreleasePool {
                    binding.release(binding.ffm.segmentOfAddress(uttAddr, 0L))
                }
                tracked.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.COMPLETED,
                        utteranceId = tracked.utteranceId,
                        text = tracked.text,
                        status = SpeechStatus.IDLE
                    )
                )
            }
            DelegateCallbackKind.CANCEL -> {
                binding.withAutoreleasePool {
                    binding.release(binding.ffm.segmentOfAddress(uttAddr, 0L))
                }
                tracked.onEvent(
                    Text2SpeechEvent(
                        type = Text2SpeechEventType.CANCELLED,
                        utteranceId = tracked.utteranceId,
                        text = tracked.text,
                        status = SpeechStatus.IDLE
                    )
                )
            }
        }
    }

    private enum class DelegateCallbackKind {
        START, FINISH, CANCEL, PAUSE, RESUME
    }

    private class MacosAvSpeechBinding private constructor(
        val ffm: JvmTtsFfmHelper,
        private val fnGetClass: MethodHandle,
        private val fnLookUpClass: MethodHandle,
        private val fnSelRegisterName: MethodHandle,
        private val fnAllocateClassPair: MethodHandle,
        private val fnAddMethod: MethodHandle,
        private val fnRegisterClassPair: MethodHandle,
        private val fnRetain: MethodHandle,
        private val fnRelease: MethodHandle,
        private val fnAutoreleasePush: MethodHandle?,
        private val fnAutoreleasePop: MethodHandle?,
        private val msgPtr0: MethodHandle,
        private val msgPtr1Ptr: MethodHandle,
        private val msgPtr1Long: MethodHandle,
        private val msgLong0: MethodHandle,
        private val msgVoid1Ptr: MethodHandle,
        private val msgVoid1Float: MethodHandle,
        private val msgByte0: MethodHandle,
        private val msgByte1Long: MethodHandle
    ) {
        private val clsNsString = getClass("NSString")
        private val clsNsObject = getClass("NSObject")
        private val clsSynthesizer = getClass("AVSpeechSynthesizer")
        private val clsVoice = getClass("AVSpeechSynthesisVoice")
        private val clsUtterance = getClass("AVSpeechUtterance")

        private val selAlloc = sel("alloc")
        private val selInit = sel("init")
        private val selStringWithUtf8 = sel("stringWithUTF8String:")
        private val selUtf8String = sel("UTF8String")
        private val selSpeechVoices = sel("speechVoices")
        private val selVoiceWithId = sel("voiceWithIdentifier:")
        private val selVoiceWithLang = sel("voiceWithLanguage:")
        private val selCount = sel("count")
        private val selObjectAtIndex = sel("objectAtIndex:")
        private val selIdentifier = sel("identifier")
        private val selName = sel("name")
        private val selLanguage = sel("language")
        private val selGender = sel("gender")
        private val selQuality = sel("quality")
        private val selInitWithString = sel("initWithString:")
        private val selSetVoice = sel("setVoice:")
        private val selSetRate = sel("setRate:")
        private val selSetPitch = sel("setPitchMultiplier:")
        private val selSetVolume = sel("setVolume:")
        private val selSetDelegate = sel("setDelegate:")
        private val selSpeakUtterance = sel("speakUtterance:")
        private val selPause = sel("pauseSpeakingAtBoundary:")
        private val selContinue = sel("continueSpeaking")
        private val selStop = sel("stopSpeakingAtBoundary:")
        private val selIsSpeaking = sel("isSpeaking")
        private val selIsPaused = sel("isPaused")

        private val clsDelegate = ensureDelegateClassRegistered()

        val hasAnyVoices: Boolean by lazy {
            try {
                withAutoreleasePool {
                    listVoices().isNotEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("AVSpeechSynthesisVoice probe failed: ${e.message}")
                false
            }
        }

        fun <T> withAutoreleasePool(block: () -> T): T {
            val pool = fnAutoreleasePush?.invoke()
            return try {
                block()
            } finally {
                if (pool != null && !ffm.isNull(pool)) {
                    fnAutoreleasePop?.invoke(pool)
                }
            }
        }

        fun retain(obj: Any) {
            if (!ffm.isNull(obj)) {
                fnRetain.invoke(obj)
            }
        }

        fun release(obj: Any) {
            if (!ffm.isNull(obj)) {
                fnRelease.invoke(obj)
            }
        }

        fun allocInitSynthesizer(): Any? {
            if (ffm.isNull(clsSynthesizer)) return null
            val raw = msgPtr0.invoke(clsSynthesizer, selAlloc)
            if (ffm.isNull(raw)) return null
            val obj = msgPtr0.invoke(raw, selInit)
            return if (ffm.isNull(obj)) null else obj
        }

        fun allocInitDelegate(): Any? {
            if (ffm.isNull(clsDelegate)) return null
            val raw = msgPtr0.invoke(clsDelegate, selAlloc)
            if (ffm.isNull(raw)) return null
            val obj = msgPtr0.invoke(raw, selInit)
            return if (ffm.isNull(obj)) null else obj
        }

        fun setDelegate(synth: Any, delegate: Any) {
            msgVoid1Ptr.invoke(synth, selSetDelegate, delegate)
        }

        fun speakUtterance(synth: Any, utterance: Any) {
            msgVoid1Ptr.invoke(synth, selSpeakUtterance, utterance)
        }

        fun pauseImmediate(synth: Any): Boolean =
            (msgByte1Long.invoke(synth, selPause, 0L) as Byte) != 0.toByte()

        fun continueSpeaking(synth: Any): Boolean =
            (msgByte0.invoke(synth, selContinue) as Byte) != 0.toByte()

        fun stopImmediate(synth: Any): Boolean =
            (msgByte1Long.invoke(synth, selStop, 0L) as Byte) != 0.toByte()

        fun isSpeaking(synth: Any): Boolean =
            (msgByte0.invoke(synth, selIsSpeaking) as Byte) != 0.toByte()

        fun isPaused(synth: Any): Boolean =
            (msgByte0.invoke(synth, selIsPaused) as Byte) != 0.toByte()

        fun createUtterance(text: String, options: SpeechOptions): Any? {
            if (ffm.isNull(clsUtterance)) return null
            val nsText = createNsString(text) ?: return null
            val raw = msgPtr0.invoke(clsUtterance, selAlloc)
            if (ffm.isNull(raw)) return null
            val utt = msgPtr1Ptr.invoke(raw, selInitWithString, nsText)
            if (ffm.isNull(utt)) return null

            val voiceId = options.voiceId?.trim()?.takeIf { it.isNotEmpty() }
            val lang = options.languageTag?.trim()?.takeIf { it.isNotEmpty() }
            val resolvedVoice = when {
                voiceId != null -> findVoiceById(voiceId) ?: lang?.let { findVoiceByLang(it) }
                lang != null -> findVoiceByLang(lang)
                else -> null
            }
            if (resolvedVoice != null) {
                msgVoid1Ptr.invoke(utt, selSetVoice, resolvedVoice)
            }
            options.rate?.let { r ->
                val avRate = (r * 0.5f).coerceIn(0.0f, 1.0f)
                msgVoid1Float.invoke(utt, selSetRate, avRate)
            }
            options.pitch?.let { p ->
                msgVoid1Float.invoke(utt, selSetPitch, p.coerceIn(0.5f, 2.0f))
            }
            options.volume?.let { v ->
                msgVoid1Float.invoke(utt, selSetVolume, v.coerceIn(0.0f, 1.0f))
            }
            return utt
        }

        fun listVoices(): List<SpeechVoice> = withAutoreleasePool {
            if (ffm.isNull(clsVoice)) return@withAutoreleasePool emptyList()
            val arr = msgPtr0.invoke(clsVoice, selSpeechVoices)
            if (ffm.isNull(arr)) return@withAutoreleasePool emptyList()
            val count = (msgLong0.invoke(arr, selCount) as Long).toInt().coerceAtLeast(0)
            val defaultLang = currentPreferredLanguageTag()
            val result = ArrayList<SpeechVoice>(count)
            for (i in 0 until count) {
                val voice = msgPtr1Long.invoke(arr, selObjectAtIndex, i.toLong())
                if (ffm.isNull(voice)) continue
                val id = nsStringToKotlin(msgPtr0.invoke(voice, selIdentifier)).orEmpty()
                val name = nsStringToKotlin(msgPtr0.invoke(voice, selName)).orEmpty().ifEmpty { id }
                val lang = nsStringToKotlin(msgPtr0.invoke(voice, selLanguage)).orEmpty().ifEmpty { "und" }
                if (id.isEmpty()) continue
                val genderVal = (msgLong0.invoke(voice, selGender) as Long).toInt()
                val qualityVal = (msgLong0.invoke(voice, selQuality) as Long).toInt()
                result.add(
                    SpeechVoice(
                        id = id,
                        name = name,
                        languageTag = lang,
                        gender = when (genderVal) {
                            1 -> SpeechVoiceGender.MALE
                            2 -> SpeechVoiceGender.FEMALE
                            else -> SpeechVoiceGender.UNSPECIFIED
                        },
                        quality = when (qualityVal) {
                            2 -> SpeechVoiceQuality.ENHANCED
                            3 -> SpeechVoiceQuality.PREMIUM
                            else -> SpeechVoiceQuality.DEFAULT
                        },
                        isDefault = defaultLang != null && lang.equals(defaultLang, ignoreCase = true) && i == 0 ||
                            result.none { it.isDefault } && (
                                (defaultLang != null && lang.equals(defaultLang, ignoreCase = true)) ||
                                    (defaultLang != null && lang.substringBefore('-').equals(defaultLang.substringBefore('-'), ignoreCase = true))
                                ),
                        isNetworkRequired = false
                    )
                )
            }
            if (result.isNotEmpty() && result.none { it.isDefault }) {
                result[0] = result[0].copy(isDefault = true)
            }
            result
        }

        private fun findVoiceById(id: String): Any? {
            val nsId = createNsString(id) ?: return null
            val v = msgPtr1Ptr.invoke(clsVoice, selVoiceWithId, nsId)
            return if (ffm.isNull(v)) null else v
        }

        private fun findVoiceByLang(lang: String): Any? {
            val nsLang = createNsString(lang) ?: return null
            val v = msgPtr1Ptr.invoke(clsVoice, selVoiceWithLang, nsLang)
            return if (ffm.isNull(v)) null else v
        }

        private fun currentPreferredLanguageTag(): String? {
            val loc = java.util.Locale.getDefault().toLanguageTag()
            return loc?.takeIf { it.isNotBlank() && it != "und" }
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
                val cStr = ffm.allocateUtf8(arena, value)
                val ns = msgPtr1Ptr.invoke(clsNsString, selStringWithUtf8, cStr)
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

        private fun ensureDelegateClassRegistered(): Any {
            val className = "GenericUIJvmAvSpeechDelegate"
            val arena = ffm.newSharedArena()
            try {
                val nameSeg = ffm.allocateUtf8(arena, className)
                val existing = fnLookUpClass.invoke(nameSeg)
                if (!ffm.isNull(existing)) return existing

                val cls = fnAllocateClassPair.invoke(clsNsObject, nameSeg, 0L)
                if (ffm.isNull(cls)) return ffm.nullSegment

                val encodingSeg = ffm.allocateUtf8(arena, "v@:@@")
                val lookup = MethodHandles.lookup()
                val cbType = MethodType.methodType(
                    Void.TYPE,
                    Any::class.java,
                    Any::class.java,
                    Any::class.java,
                    Any::class.java
                )
                val adapterType = MethodType.methodType(
                    Void.TYPE,
                    ffm.segmentClass,
                    ffm.segmentClass,
                    ffm.segmentClass,
                    ffm.segmentClass
                )

                fun registerSelector(selName: String, methodName: String) {
                    val rawHandle = lookup.findVirtual(DelegateDispatcher::class.java, methodName, cbType)
                        .bindTo(DelegateDispatcher)
                    val adapted = rawHandle.asType(adapterType)
                    val stub = ffm.upcallStub(
                        adapted,
                        ffm.autoArena,
                        null,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress,
                        ffm.layoutAddress
                    )
                    fnAddMethod.invoke(cls, sel(selName), stub, encodingSeg)
                }

                registerSelector("speechSynthesizer:didStartSpeechUtterance:", "onStart")
                registerSelector("speechSynthesizer:didFinishSpeechUtterance:", "onFinish")
                registerSelector("speechSynthesizer:didCancelSpeechUtterance:", "onCancel")
                registerSelector("speechSynthesizer:didPauseSpeechUtterance:", "onPause")
                registerSelector("speechSynthesizer:didContinueSpeechUtterance:", "onContinue")

                fnRegisterClassPair.invoke(cls)
                return cls
            } finally {
                ffm.closeArena(arena)
            }
        }

        private object DelegateDispatcher {
            @Suppress("UNUSED_PARAMETER")
            fun onStart(self: Any, cmd: Any, synth: Any, utt: Any) =
                dispatchDelegate(DelegateCallbackKind.START, synth, utt)

            @Suppress("UNUSED_PARAMETER")
            fun onFinish(self: Any, cmd: Any, synth: Any, utt: Any) =
                dispatchDelegate(DelegateCallbackKind.FINISH, synth, utt)

            @Suppress("UNUSED_PARAMETER")
            fun onCancel(self: Any, cmd: Any, synth: Any, utt: Any) =
                dispatchDelegate(DelegateCallbackKind.CANCEL, synth, utt)

            @Suppress("UNUSED_PARAMETER")
            fun onPause(self: Any, cmd: Any, synth: Any, utt: Any) =
                dispatchDelegate(DelegateCallbackKind.PAUSE, synth, utt)

            @Suppress("UNUSED_PARAMETER")
            fun onContinue(self: Any, cmd: Any, synth: Any, utt: Any) =
                dispatchDelegate(DelegateCallbackKind.RESUME, synth, utt)

            private fun dispatchDelegate(kind: DelegateCallbackKind, synth: Any, utt: Any) {
                val ffm = JvmTtsFfmHelper.getOrNull() ?: return
                val synthAddr = ffm.addressOf(synth)
                val uttAddr = ffm.addressOf(utt)
                driversBySynthesizer[synthAddr]?.handleDelegateCallback(kind, uttAddr)
            }
        }

        companion object {
            @Volatile
            private var checked = false

            @Volatile
            private var instance: MacosAvSpeechBinding? = null

            fun getOrNull(): MacosAvSpeechBinding? {
                if (checked) return instance
                synchronized(this) {
                    if (checked) return instance
                    val created = createOrNull()
                    instance = created
                    checked = true
                    return created
                }
            }

            private fun createOrNull(): MacosAvSpeechBinding? {
                val osName = System.getProperty("os.name").orEmpty().lowercase()
                if ("mac" !in osName && "darwin" !in osName) return null
                val ffm = JvmTtsFfmHelper.getOrNull() ?: return null
                val objc = ffm.loadLibraryOrNull("/usr/lib/libobjc.A.dylib") ?: return null
                ffm.loadLibraryOrNull("/System/Library/Frameworks/AVFAudio.framework/AVFAudio") ?: return null

                val msgSym = ffm.findSymbolOrNull(objc, "objc_msgSend") ?: return null
                val fnGetClass = ffm.downcall(objc, "objc_getClass", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnLookUpClass = ffm.downcall(objc, "objc_lookUpClass", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnSel = ffm.downcall(objc, "sel_registerName", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnAllocPair = ffm.downcall(
                    objc,
                    "objc_allocateClassPair",
                    ffm.layoutAddress,
                    ffm.layoutAddress,
                    ffm.layoutAddress,
                    ffm.layoutLong
                ) ?: return null
                val fnAddMethod = ffm.downcall(
                    objc,
                    "class_addMethod",
                    ffm.layoutByte,
                    ffm.layoutAddress,
                    ffm.layoutAddress,
                    ffm.layoutAddress,
                    ffm.layoutAddress
                ) ?: return null
                val fnRegPair = ffm.downcall(objc, "objc_registerClassPair", null, ffm.layoutAddress) ?: return null
                val fnRetain = ffm.downcall(objc, "objc_retain", ffm.layoutAddress, ffm.layoutAddress) ?: return null
                val fnRelease = ffm.downcall(objc, "objc_release", null, ffm.layoutAddress) ?: return null
                val fnPoolPush = ffm.downcall(objc, "objc_autoreleasePoolPush", ffm.layoutAddress)
                val fnPoolPop = ffm.downcall(objc, "objc_autoreleasePoolPop", null, ffm.layoutAddress)

                val unboundPtr0 = ffm.downcallUnbound(ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress)
                val unboundPtr1Ptr = ffm.downcallUnbound(ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress)
                val unboundPtr1Long = ffm.downcallUnbound(ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutLong)
                val unboundLong0 = ffm.downcallUnbound(ffm.layoutLong, ffm.layoutAddress, ffm.layoutAddress)
                val unboundVoid1Ptr = ffm.downcallUnbound(null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutAddress)
                val unboundVoid1Float = ffm.downcallUnbound(null, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutFloat)
                val unboundByte0 = ffm.downcallUnbound(ffm.layoutByte, ffm.layoutAddress, ffm.layoutAddress)
                val unboundByte1Long = ffm.downcallUnbound(ffm.layoutByte, ffm.layoutAddress, ffm.layoutAddress, ffm.layoutLong)

                return MacosAvSpeechBinding(
                    ffm = ffm,
                    fnGetClass = fnGetClass,
                    fnLookUpClass = fnLookUpClass,
                    fnSelRegisterName = fnSel,
                    fnAllocateClassPair = fnAllocPair,
                    fnAddMethod = fnAddMethod,
                    fnRegisterClassPair = fnRegPair,
                    fnRetain = fnRetain,
                    fnRelease = fnRelease,
                    fnAutoreleasePush = fnPoolPush,
                    fnAutoreleasePop = fnPoolPop,
                    msgPtr0 = unboundPtr0.bindTo(msgSym),
                    msgPtr1Ptr = unboundPtr1Ptr.bindTo(msgSym),
                    msgPtr1Long = unboundPtr1Long.bindTo(msgSym),
                    msgLong0 = unboundLong0.bindTo(msgSym),
                    msgVoid1Ptr = unboundVoid1Ptr.bindTo(msgSym),
                    msgVoid1Float = unboundVoid1Float.bindTo(msgSym),
                    msgByte0 = unboundByte0.bindTo(msgSym),
                    msgByte1Long = unboundByte1Long.bindTo(msgSym)
                )
            }
        }
    }

    companion object {
        private val logger = NullLogger("genericui:text2speech:jvm-avspeech")
        private val driversBySynthesizer = ConcurrentHashMap<Long, JvmMacosSayDriver>()
    }
}
