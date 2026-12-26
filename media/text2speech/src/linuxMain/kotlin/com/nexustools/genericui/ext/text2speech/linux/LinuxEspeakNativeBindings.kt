@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.linux

import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.RTLD_LAZY
import platform.posix.dlopen
import platform.posix.dlsym

/**
 * Dynamic `dlopen`/`dlsym` bindings for `libespeak-ng` / `libespeak` on Linux (`linuxX64` & `linuxArm64`).
 */
internal object LinuxEspeakNativeBindings {
    const val AUDIO_OUTPUT_PLAYBACK: Int = 0
    const val ESPEAK_CHARS_UTF8: UInt = 1u
    const val ESPEAK_ENDPAUSE: UInt = 0x1000u

    const val ESPEAK_RATE: Int = 1
    const val ESPEAK_VOLUME: Int = 2
    const val ESPEAK_PITCH: Int = 3

    private val lock = KNodePlatformLock()

    private var probed: Boolean = false
    private var loaded: Boolean = false
    private var initializedSampleRate: Int = -1

    private var fnInitialize: CPointer<CFunction<(Int, Int, CPointer<ByteVar>?, Int) -> Int>>? = null
    private var fnSynth: CPointer<
        CFunction<(COpaquePointer?, ULong, UInt, Int, UInt, UInt, CPointer<UIntVar>?, COpaquePointer?) -> Int>
        >? = null
    private var fnCancel: CPointer<CFunction<() -> Int>>? = null
    private var fnSynchronize: CPointer<CFunction<() -> Int>>? = null
    private var fnIsPlaying: CPointer<CFunction<() -> Int>>? = null
    private var fnSetParameter: CPointer<CFunction<(Int, Int, Int) -> Int>>? = null
    private var fnGetParameter: CPointer<CFunction<(Int, Int) -> Int>>? = null
    private var fnSetVoiceByName: CPointer<CFunction<(CPointer<ByteVar>?) -> Int>>? = null
    private var fnListVoices: CPointer<CFunction<(COpaquePointer?) -> CPointer<COpaquePointerVar>?>>? = null
    private var fnTerminate: CPointer<CFunction<() -> Int>>? = null

    fun isAvailable(): Boolean = lock.withLock {
        isAvailableLocked()
    }

    private fun isAvailableLocked(): Boolean {
        if (probed) return loaded
        probed = true
        val candidates = arrayOf(
            "libespeak-ng.so.1",
            "libespeak-ng.so",
            "libespeak.so.1",
            "libespeak.so"
        )
        var handle: COpaquePointer? = null
        for (name in candidates) {
            handle = dlopen(name, RTLD_LAZY)
            if (handle != null) break
        }
        if (handle == null) return false

        fnInitialize = dlsym(handle, "espeak_Initialize")?.reinterpret()
        fnSynth = dlsym(handle, "espeak_Synth")?.reinterpret()
        fnCancel = dlsym(handle, "espeak_Cancel")?.reinterpret()
        fnSynchronize = dlsym(handle, "espeak_Synchronize")?.reinterpret()
        fnIsPlaying = dlsym(handle, "espeak_IsPlaying")?.reinterpret()
        fnSetParameter = dlsym(handle, "espeak_SetParameter")?.reinterpret()
        fnGetParameter = dlsym(handle, "espeak_GetParameter")?.reinterpret()
        fnSetVoiceByName = dlsym(handle, "espeak_SetVoiceByName")?.reinterpret()
        fnListVoices = dlsym(handle, "espeak_ListVoices")?.reinterpret()
        fnTerminate = dlsym(handle, "espeak_Terminate")?.reinterpret()

        loaded = fnInitialize != null && fnSynth != null && fnCancel != null && fnSynchronize != null
        return loaded
    }

    fun ensureInitialized(): Boolean = lock.withLock {
        ensureInitializedLocked()
    }

    private fun ensureInitializedLocked(): Boolean {
        if (!isAvailableLocked()) return false
        if (initializedSampleRate > 0) return true
        val sr = fnInitialize?.invoke(AUDIO_OUTPUT_PLAYBACK, 0, null, 0) ?: -1
        if (sr > 0) {
            initializedSampleRate = sr
            return true
        }
        return false
    }

    fun getDefaultParameter(parameter: Int): Int? = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock null
        fnGetParameter?.invoke(parameter, 0)
    }

    fun setParameter(parameter: Int, value: Int): Boolean = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock false
        (fnSetParameter?.invoke(parameter, value, 0) ?: -1) == 0
    }

    fun setVoiceByName(name: String): Boolean = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock false
        memScoped {
            (fnSetVoiceByName?.invoke(name.cstr.ptr) ?: -1) == 0
        }
    }

    fun synthUtf8(text: String): Boolean = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock false
        memScoped {
            val bytes = text.encodeToByteArray()
            val buf = text.cstr.ptr
            val flags = ESPEAK_CHARS_UTF8 or ESPEAK_ENDPAUSE
            val uid = alloc<UIntVar>()
            uid.value = 0u
            val rc = fnSynth?.invoke(buf, (bytes.size + 1).toULong(), 0u, 1, 0u, flags, uid.ptr, null) ?: -1
            rc == 0
        }
    }

    fun synchronize(): Boolean {
        // Snapshot function pointer under lock, then invoke outside lock so cancel() never blocks on playback.
        val syncFn = lock.withLock {
            if (!ensureInitializedLocked()) null else fnSynchronize
        } ?: return false
        return syncFn.invoke() == 0
    }

    fun cancel(): Boolean = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock false
        (fnCancel?.invoke() ?: -1) == 0
    }

    fun isPlaying(): Boolean = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock false
        (fnIsPlaying?.invoke() ?: 0) != 0
    }

    fun listVoices(): List<SpeechVoice> = lock.withLock {
        if (!ensureInitializedLocked()) return@withLock emptyList()
        val listPtr = fnListVoices?.invoke(null) ?: return@withLock emptyList()
        val result = mutableListOf<SpeechVoice>()
        var idx = 0
        while (true) {
            val voicePtr = listPtr[idx] ?: break
            idx++
            val voiceBytes = voicePtr.reinterpret<ByteVar>()
            val namePtr = voiceBytes.reinterpret<CPointerVar<ByteVar>>().pointed.value
            val langPtr = (voiceBytes + 8)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value
            val idPtr = (voiceBytes + 16)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value
            val genderByte = (voiceBytes + 24)!!.reinterpret<UByteVar>().pointed.value.toInt()

            val name = namePtr?.toKString()?.trim().orEmpty()
            val id = idPtr?.toKString()?.trim().orEmpty().ifEmpty { name }
            if (id.isEmpty()) continue
            // eSpeak encodes a 1-byte priority prefix before the language tag string.
            val rawLang = langPtr?.let { lp ->
                if (lp[0].toInt() != 0) (lp + 1)?.toKString()?.trim() else null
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

    fun terminate(): Unit = lock.withLock {
        if (initializedSampleRate > 0) {
            initializedSampleRate = -1
            fnTerminate?.invoke()
        }
    }
}
