@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.text2speech.windows

import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.SpeechVoiceGender
import com.nexustools.genericui.ext.text2speech.SpeechVoiceQuality
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HRESULT
import platform.windows.LoadLibraryW
import platform.windows.ULONG

internal data class SapiVoiceStatusSnapshot(
    val currentStream: UInt,
    val lastStreamQueued: UInt,
    val hrLastResult: Int,
    val runningState: UInt,
    val inputWordPos: UInt,
    val inputWordLen: UInt
)

internal data class SapiVoiceRecord(
    val voice: SpeechVoice,
    val tokenPtr: COpaquePointer
)

/**
 * Dynamic Win32 COM bindings for Windows SAPI 5 (`ISpVoice`, `ISpObjectTokenCategory`,
 * `IEnumSpObjectTokens`, `ISpObjectToken`, `ISpDataKey`) loaded from `ole32.dll`.
 *
 * VTable slot indices match Microsoft `sapi.h`:
 * - `IUnknown`: 0=`QueryInterface`, 1=`AddRef`, 2=`Release`
 * - `ISpDataKey`: 3..14 (slot 6=`GetStringValue`, slot 9=`OpenKey`)
 * - `ISpObjectToken`: 15=`SetId`, 16=`GetId`
 * - `ISpObjectTokenCategory`: 15=`SetId`, 18=`EnumTokens`, 20=`GetDefaultTokenId`
 * - `IEnumSpObjectTokens`: 3=`Next`, 7=`Item`, 8=`GetCount`
 * - `ISpVoice`: 16=`Pause`, 17=`Resume`, 18=`SetVoice`, 19=`GetVoice`, 20=`Speak`,
 *   22=`GetStatus`, 28=`SetRate`, 29=`GetRate`, 30=`SetVolume`, 31=`GetVolume`, 32=`WaitUntilDone`
 */
internal object WindowsSapiComBindings {
    const val COINIT_APARTMENTTHREADED: UInt = 0x2u
    const val CLSCTX_INPROC_SERVER: UInt = 0x1u
    const val CLSCTX_LOCAL_SERVER: UInt = 0x4u
    const val CLSCTX_ALL: UInt = 0x5u

    const val SPF_DEFAULT: UInt = 0u
    const val SPF_ASYNC: UInt = 1u
    const val SPF_PURGEBEFORESPEAK: UInt = 2u
    const val SPF_IS_FILENAME: UInt = 4u
    const val SPF_IS_XML: UInt = 8u
    const val SPF_IS_NOT_XML: UInt = 16u

    const val SPRS_DONE: UInt = 1u
    const val SPRS_IS_SPEAKING: UInt = 2u

    private const val SPCAT_VOICES = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\Voices"
    private const val SPVOICESTATUS_SIZE_BYTES = 64

    private val lock = KNodePlatformLock()
    private var ole32Loaded = false
    private var fnCoInitializeEx: CPointer<CFunction<(COpaquePointer?, UInt) -> HRESULT>>? = null
    private var fnCoCreateInstance: CPointer<
        CFunction<(COpaquePointer?, COpaquePointer?, UInt, COpaquePointer?, CPointer<COpaquePointerVar>?) -> HRESULT>
        >? = null
    private var fnCoTaskMemFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>? = null
    private var fnCoUninitialize: CPointer<CFunction<() -> Unit>>? = null
    private var fnLcidToLocaleName: CPointer<CFunction<(UInt, CPointer<UShortVar>?, Int, UInt) -> Int>>? = null

    fun ensureOle32Loaded(): Boolean = lock.withLock {
        if (ole32Loaded) {
            return@withLock fnCoInitializeEx != null && fnCoCreateInstance != null && fnCoTaskMemFree != null
        }
        ole32Loaded = true
        val ole32 = LoadLibraryW("ole32.dll") ?: return@withLock false
        fnCoInitializeEx = GetProcAddress(ole32, "CoInitializeEx")?.reinterpret()
        fnCoCreateInstance = GetProcAddress(ole32, "CoCreateInstance")?.reinterpret()
        fnCoTaskMemFree = GetProcAddress(ole32, "CoTaskMemFree")?.reinterpret()
        fnCoUninitialize = GetProcAddress(ole32, "CoUninitialize")?.reinterpret()
        val kernel32 = GetModuleHandleW("kernel32.dll") ?: LoadLibraryW("kernel32.dll")
        if (kernel32 != null) {
            fnLcidToLocaleName = GetProcAddress(kernel32, "LCIDToLocaleName")?.reinterpret()
        }
        fnCoInitializeEx != null && fnCoCreateInstance != null && fnCoTaskMemFree != null
    }

    fun coInitializeSta(): Boolean {
        if (!ensureOle32Loaded()) return false
        val hr = fnCoInitializeEx?.invoke(null, COINIT_APARTMENTTHREADED) ?: -1
        // S_OK (0), S_FALSE (1), or RPC_E_CHANGED_MODE (0x80010106) mean COM is initialized on this thread.
        return hr >= 0 || hr == 0x80010106.toInt()
    }

    fun coUninitialize() {
        fnCoUninitialize?.invoke()
    }

    fun createSpVoice(): COpaquePointer? = memScoped {
        val coCreate = fnCoCreateInstance ?: return@memScoped null
        val clsid = allocGuid(0x96749377u, 0x3391u, 0x11D2u, 0x9E, 0xE3, 0x00, 0xC0, 0x4F, 0x79, 0x73, 0x96)
        val iid = allocGuid(0x6C44DF74u, 0x72B9u, 0x4992u, 0xA1, 0xEC, 0xEF, 0x99, 0x6E, 0x04, 0x22, 0xD4)
        val outPtr = alloc<COpaquePointerVar>()
        outPtr.value = null
        val hr = coCreate(clsid, null, CLSCTX_ALL, iid, outPtr.ptr)
        if (hr >= 0) outPtr.value else null
    }

    fun createSpObjectTokenCategory(): COpaquePointer? = memScoped {
        val coCreate = fnCoCreateInstance ?: return@memScoped null
        val clsid = allocGuid(0xA910187Fu, 0x0C7Au, 0x45ACu, 0x92, 0xCC, 0x59, 0xED, 0xAF, 0xB7, 0x7B, 0x53)
        val iid = allocGuid(0x2D3D3845u, 0x39AFu, 0x4850u, 0xBB, 0xF9, 0x40, 0xB4, 0x97, 0x80, 0x01, 0x1D)
        val outPtr = alloc<COpaquePointerVar>()
        outPtr.value = null
        val hr = coCreate(clsid, null, CLSCTX_ALL, iid, outPtr.ptr)
        if (hr >= 0) outPtr.value else null
    }

    fun addRef(comPtr: COpaquePointer?) {
        if (comPtr == null) return
        val fn = vtableSlot(comPtr, 1)?.reinterpret<CFunction<(COpaquePointer?) -> ULONG>>() ?: return
        fn.invoke(comPtr)
    }

    fun release(comPtr: COpaquePointer?) {
        if (comPtr == null) return
        val fn = vtableSlot(comPtr, 2)?.reinterpret<CFunction<(COpaquePointer?) -> ULONG>>() ?: return
        fn.invoke(comPtr)
    }

    fun voiceGetVoice(voicePtr: COpaquePointer): COpaquePointer? = memScoped {
        val fn = vtableSlot(voicePtr, 19)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<COpaquePointerVar>?) -> HRESULT>>()
            ?: return@memScoped null
        val outToken = alloc<COpaquePointerVar>()
        outToken.value = null
        val hr = fn.invoke(voicePtr, outToken.ptr)
        if (hr >= 0) outToken.value else null
    }

    fun voiceSetVoice(voicePtr: COpaquePointer, tokenPtr: COpaquePointer?): Boolean {
        val fn = vtableSlot(voicePtr, 18)
            ?.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?) -> HRESULT>>()
            ?: return false
        return fn.invoke(voicePtr, tokenPtr) >= 0
    }

    fun voiceGetRate(voicePtr: COpaquePointer): Int? = memScoped {
        val fn = vtableSlot(voicePtr, 29)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<IntVar>?) -> HRESULT>>()
            ?: return@memScoped null
        val outRate = alloc<IntVar>()
        val hr = fn.invoke(voicePtr, outRate.ptr)
        if (hr >= 0) outRate.value else null
    }

    fun voiceSetRate(voicePtr: COpaquePointer, rateAdjust: Int): Boolean {
        val fn = vtableSlot(voicePtr, 28)
            ?.reinterpret<CFunction<(COpaquePointer?, Int) -> HRESULT>>()
            ?: return false
        return fn.invoke(voicePtr, rateAdjust.coerceIn(-10, 10)) >= 0
    }

    fun voiceGetVolume(voicePtr: COpaquePointer): Int? = memScoped {
        val fn = vtableSlot(voicePtr, 31)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?) -> HRESULT>>()
            ?: return@memScoped null
        val outVol = alloc<UShortVar>()
        val hr = fn.invoke(voicePtr, outVol.ptr)
        if (hr >= 0) outVol.value.toInt() else null
    }

    fun voiceSetVolume(voicePtr: COpaquePointer, volume: Int): Boolean {
        val fn = vtableSlot(voicePtr, 30)
            ?.reinterpret<CFunction<(COpaquePointer?, UShort) -> HRESULT>>()
            ?: return false
        return fn.invoke(voicePtr, volume.coerceIn(0, 100).toUShort()) >= 0
    }

    fun voicePause(voicePtr: COpaquePointer): Boolean {
        val fn = vtableSlot(voicePtr, 16)
            ?.reinterpret<CFunction<(COpaquePointer?) -> HRESULT>>()
            ?: return false
        return fn.invoke(voicePtr) >= 0
    }

    fun voiceResume(voicePtr: COpaquePointer): Boolean {
        val fn = vtableSlot(voicePtr, 17)
            ?.reinterpret<CFunction<(COpaquePointer?) -> HRESULT>>()
            ?: return false
        return fn.invoke(voicePtr) >= 0
    }

    fun voiceSpeak(voicePtr: COpaquePointer, text: String?, flags: UInt): Pair<Boolean, UInt> = memScoped {
        val fn = vtableSlot(voicePtr, 20)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, UInt, CPointer<UIntVar>?) -> HRESULT>>()
            ?: return@memScoped false to 0u
        val wideText = text?.let { allocWideString(it) }
        val streamNum = alloc<UIntVar>()
        streamNum.value = 0u
        val hr = fn.invoke(voicePtr, wideText, flags, streamNum.ptr)
        (hr >= 0) to streamNum.value
    }

    fun voiceGetStatus(voicePtr: COpaquePointer): SapiVoiceStatusSnapshot? = memScoped {
        val fn = vtableSlot(voicePtr, 22)
            ?.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<CPointerVar<UShortVar>>?) -> HRESULT>>()
            ?: return@memScoped null
        val statusBuf = allocArray<ByteVar>(SPVOICESTATUS_SIZE_BYTES)
        for (i in 0 until SPVOICESTATUS_SIZE_BYTES) {
            statusBuf[i] = 0
        }
        val bookmarkPtr = alloc<CPointerVar<UShortVar>>()
        bookmarkPtr.value = null
        val hr = fn.invoke(voicePtr, statusBuf, bookmarkPtr.ptr)
        bookmarkPtr.value?.let { fnCoTaskMemFree?.invoke(it) }
        if (hr < 0) return@memScoped null
        SapiVoiceStatusSnapshot(
            currentStream = (statusBuf + 0)!!.reinterpret<UIntVar>().pointed.value,
            lastStreamQueued = (statusBuf + 4)!!.reinterpret<UIntVar>().pointed.value,
            hrLastResult = (statusBuf + 8)!!.reinterpret<IntVar>().pointed.value,
            runningState = (statusBuf + 12)!!.reinterpret<UIntVar>().pointed.value,
            inputWordPos = (statusBuf + 16)!!.reinterpret<UIntVar>().pointed.value,
            inputWordLen = (statusBuf + 20)!!.reinterpret<UIntVar>().pointed.value
        )
    }

    fun tokenGetId(tokenPtr: COpaquePointer): String? = memScoped {
        val fn = vtableSlot(tokenPtr, 16)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<CPointerVar<UShortVar>>?) -> HRESULT>>()
            ?: return@memScoped null
        val outStr = alloc<CPointerVar<UShortVar>>()
        outStr.value = null
        val hr = fn.invoke(tokenPtr, outStr.ptr)
        val raw = outStr.value
        if (hr < 0 || raw == null) {
            raw?.let { fnCoTaskMemFree?.invoke(it) }
            return@memScoped null
        }
        readWideStringAndFree(raw)
    }

    fun dataKeyGetStringValue(keyPtr: COpaquePointer, valueName: String?): String? = memScoped {
        val fn = vtableSlot(keyPtr, 6)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, CPointer<CPointerVar<UShortVar>>?) -> HRESULT>>()
            ?: return@memScoped null
        val namePtr = valueName?.let { allocWideString(it) }
        val outStr = alloc<CPointerVar<UShortVar>>()
        outStr.value = null
        val hr = fn.invoke(keyPtr, namePtr, outStr.ptr)
        val raw = outStr.value
        if (hr < 0 || raw == null) {
            raw?.let { fnCoTaskMemFree?.invoke(it) }
            return@memScoped null
        }
        readWideStringAndFree(raw)
    }

    fun dataKeyOpenKey(keyPtr: COpaquePointer, subKeyName: String): COpaquePointer? = memScoped {
        val fn = vtableSlot(keyPtr, 9)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, CPointer<COpaquePointerVar>?) -> HRESULT>>()
            ?: return@memScoped null
        val subPtr = allocWideString(subKeyName)
        val outKey = alloc<COpaquePointerVar>()
        outKey.value = null
        val hr = fn.invoke(keyPtr, subPtr, outKey.ptr)
        if (hr >= 0) outKey.value else null
    }

    fun enumerateVoices(defaultVoiceId: String?): List<SapiVoiceRecord> {
        val category = createSpObjectTokenCategory() ?: return emptyList()
        try {
            val setOk = memScoped {
                val fn = vtableSlot(category, 15)
                    ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UShortVar>?, Int) -> HRESULT>>()
                    ?: return@memScoped false
                fn.invoke(category, allocWideString(SPCAT_VOICES), 0) >= 0
            }
            if (!setOk) return emptyList()

            val resolvedDefaultId = defaultVoiceId ?: categoryGetDefaultTokenId(category)
            val enumTokens = memScoped {
                val fn = vtableSlot(category, 18)
                    ?.reinterpret<
                        CFunction<(COpaquePointer?, CPointer<UShortVar>?, CPointer<UShortVar>?, CPointer<COpaquePointerVar>?) -> HRESULT>
                        >() ?: return@memScoped null
                val outEnum = alloc<COpaquePointerVar>()
                outEnum.value = null
                val hr = fn.invoke(category, null, null, outEnum.ptr)
                if (hr >= 0) outEnum.value else null
            } ?: return emptyList()

            try {
                val count = enumGetCount(enumTokens)
                val records = ArrayList<SapiVoiceRecord>(count)
                for (i in 0 until count) {
                    val tokenPtr = enumGetItem(enumTokens, i.toUInt()) ?: continue
                    val id = tokenGetId(tokenPtr)
                    if (id == null) {
                        release(tokenPtr)
                        continue
                    }
                    val displayName = dataKeyGetStringValue(tokenPtr, null)
                    var attrName: String? = null
                    var rawLang: String? = null
                    var rawGender: String? = null
                    val attrKey = dataKeyOpenKey(tokenPtr, "Attributes")
                    if (attrKey != null) {
                        try {
                            attrName = dataKeyGetStringValue(attrKey, "Name")
                            rawLang = dataKeyGetStringValue(attrKey, "Language")
                            rawGender = dataKeyGetStringValue(attrKey, "Gender")
                        } finally {
                            release(attrKey)
                        }
                    }
                    val name = (attrName?.takeIf { it.isNotBlank() } ?: displayName?.takeIf { it.isNotBlank() } ?: id)
                    val languageTag = resolveLanguageTag(rawLang)
                    val gender = when (rawGender?.trim()?.lowercase()) {
                        "male" -> SpeechVoiceGender.MALE
                        "female" -> SpeechVoiceGender.FEMALE
                        "neutral" -> SpeechVoiceGender.NEUTRAL
                        else -> SpeechVoiceGender.UNSPECIFIED
                    }
                    val isDefault = resolvedDefaultId != null && id.equals(resolvedDefaultId, ignoreCase = true)
                    records.add(
                        SapiVoiceRecord(
                            voice = SpeechVoice(
                                id = id,
                                name = name,
                                languageTag = languageTag,
                                gender = gender,
                                quality = SpeechVoiceQuality.DEFAULT,
                                isDefault = isDefault,
                                isNetworkRequired = false
                            ),
                            tokenPtr = tokenPtr
                        )
                    )
                }
                return records
            } finally {
                release(enumTokens)
            }
        } finally {
            release(category)
        }
    }

    private fun categoryGetDefaultTokenId(category: COpaquePointer): String? = memScoped {
        val fn = vtableSlot(category, 20)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<CPointerVar<UShortVar>>?) -> HRESULT>>()
            ?: return@memScoped null
        val outStr = alloc<CPointerVar<UShortVar>>()
        outStr.value = null
        val hr = fn.invoke(category, outStr.ptr)
        val raw = outStr.value
        if (hr < 0 || raw == null) {
            raw?.let { fnCoTaskMemFree?.invoke(it) }
            return@memScoped null
        }
        readWideStringAndFree(raw)
    }

    private fun enumGetCount(enumPtr: COpaquePointer): Int = memScoped {
        val fn = vtableSlot(enumPtr, 8)
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<UIntVar>?) -> HRESULT>>()
            ?: return@memScoped 0
        val outCount = alloc<UIntVar>()
        outCount.value = 0u
        val hr = fn.invoke(enumPtr, outCount.ptr)
        if (hr >= 0) outCount.value.toInt().coerceAtLeast(0) else 0
    }

    private fun enumGetItem(enumPtr: COpaquePointer, index: UInt): COpaquePointer? = memScoped {
        val fn = vtableSlot(enumPtr, 7)
            ?.reinterpret<CFunction<(COpaquePointer?, UInt, CPointer<COpaquePointerVar>?) -> HRESULT>>()
            ?: return@memScoped null
        val outToken = alloc<COpaquePointerVar>()
        outToken.value = null
        val hr = fn.invoke(enumPtr, index, outToken.ptr)
        if (hr >= 0) outToken.value else null
    }

    private fun resolveLanguageTag(rawLang: String?): String {
        val first = rawLang?.split(';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return "und"
        if ('-' in first || '_' in first) {
            return first.replace('_', '-')
        }
        val lcid = first.toUIntOrNull(16) ?: return "und"
        val converter = fnLcidToLocaleName
        if (converter != null) {
            memScoped {
                val buf = allocArray<UShortVar>(86)
                val len = converter.invoke(lcid, buf, 85, 0u)
                if (len > 1) {
                    return readWideString(buf)
                }
            }
        }
        return when (lcid.toInt() and 0xFFFF) {
            0x0409 -> "en-US"
            0x0809 -> "en-GB"
            0x0C09 -> "en-AU"
            0x1009 -> "en-CA"
            0x040C -> "fr-FR"
            0x0407 -> "de-DE"
            0x0410 -> "it-IT"
            0x0C0A, 0x040A -> "es-ES"
            0x0411 -> "ja-JP"
            0x0412 -> "ko-KR"
            0x0804 -> "zh-CN"
            0x0404 -> "zh-TW"
            else -> "und"
        }
    }

    private fun vtableSlot(comPtr: COpaquePointer, slotIndex: Int): COpaquePointer? {
        val vtable = comPtr.reinterpret<CPointerVar<CPointerVar<COpaque>>>().pointed.value ?: return null
        return (vtable + slotIndex)?.pointed?.value
    }

    private fun MemScope.allocWideString(value: String): CPointer<UShortVar> {
        val buf = allocArray<UShortVar>(value.length + 1)
        for (i in value.indices) {
            buf[i] = value[i].code.toUShort()
        }
        buf[value.length] = 0u
        return buf
    }

    private fun readWideStringAndFree(ptr: CPointer<UShortVar>): String {
        return try {
            readWideString(ptr)
        } finally {
            fnCoTaskMemFree?.invoke(ptr)
        }
    }

    private fun readWideString(ptr: CPointer<UShortVar>): String {
        val sb = StringBuilder()
        var idx = 0
        while (true) {
            val ch = ptr[idx].toInt()
            if (ch == 0) break
            sb.append(Char(ch))
            idx++
        }
        return sb.toString()
    }

    private fun MemScope.allocGuid(
        data1: UInt,
        data2: UShort,
        data3: UShort,
        b0: Int,
        b1: Int,
        b2: Int,
        b3: Int,
        b4: Int,
        b5: Int,
        b6: Int,
        b7: Int
    ): CPointer<ByteVar> {
        val dst = allocArray<ByteVar>(16)
        dst.reinterpret<UIntVar>().pointed.value = data1
        (dst + 4)!!.reinterpret<UShortVar>().pointed.value = data2
        (dst + 6)!!.reinterpret<UShortVar>().pointed.value = data3
        dst[8] = b0.toByte()
        dst[9] = b1.toByte()
        dst[10] = b2.toByte()
        dst[11] = b3.toByte()
        dst[12] = b4.toByte()
        dst[13] = b5.toByte()
        dst[14] = b6.toByte()
        dst[15] = b7.toByte()
        return dst
    }
}
