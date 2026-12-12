package com.nexustools.genericui.ext.text2speech.remote

import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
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
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Encodes and decodes binary capabilities, voice lists, default settings, nullable [SpeechOptions],
 * and synthesis lifecycle events for `:extensions:media:text2speech:remote`.
 */
object Text2SpeechRemoteCodec {

    fun encodeSimple(op: Text2SpeechRemoteCommandOp): ByteArray = encode(op) {}

    fun encodeCapabilities(caps: Text2SpeechCapabilities): ByteArray =
        encode(Text2SpeechRemoteCommandOp.CAPABILITIES_SNAPSHOT) { w ->
            w.writeBoolean(caps.isSupported)
            RemoteBinaryCodecHelpers.writeUtf8(w, caps.backendId)
            w.writeBoolean(caps.supportsVoiceSelection)
            w.writeBoolean(caps.supportsLanguageSelection)
            w.writeBoolean(caps.supportsRate)
            w.writeBoolean(caps.supportsPitch)
            w.writeBoolean(caps.supportsVolume)
            w.writeBoolean(caps.supportsPauseResume)
            w.writeBoolean(caps.supportsQueueFlush)
            w.writeBoolean(caps.obeysSystemDefaults)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, caps.unavailableReason)
        }

    fun readCapabilities(reader: ReadableByteBuffer): Text2SpeechCapabilities = Text2SpeechCapabilities(
        isSupported = reader.nextBoolean(),
        backendId = RemoteBinaryCodecHelpers.readUtf8(reader),
        supportsVoiceSelection = reader.nextBoolean(),
        supportsLanguageSelection = reader.nextBoolean(),
        supportsRate = reader.nextBoolean(),
        supportsPitch = reader.nextBoolean(),
        supportsVolume = reader.nextBoolean(),
        supportsPauseResume = reader.nextBoolean(),
        supportsQueueFlush = reader.nextBoolean(),
        obeysSystemDefaults = reader.nextBoolean(),
        unavailableReason = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
    )

    fun encodeVoices(voices: List<SpeechVoice>): ByteArray =
        encode(Text2SpeechRemoteCommandOp.VOICES_SNAPSHOT) { w ->
            w.writeInt(voices.size)
            for (v in voices) {
                RemoteBinaryCodecHelpers.writeUtf8(w, v.id)
                RemoteBinaryCodecHelpers.writeUtf8(w, v.name)
                RemoteBinaryCodecHelpers.writeUtf8(w, v.languageTag)
                RemoteBinaryCodecHelpers.writeUtf8(w, v.gender.name)
                RemoteBinaryCodecHelpers.writeUtf8(w, v.quality.name)
                w.writeBoolean(v.isDefault)
                w.writeBoolean(v.isLocalOnlyCompatibilityFlag())
            }
        }

    private fun SpeechVoice.isLocalOnlyCompatibilityFlag(): Boolean = isNetworkRequired

    fun readVoices(reader: ReadableByteBuffer): List<SpeechVoice> {
        val count = reader.nextInt().coerceAtLeast(0)
        return buildList(count) {
            repeat(count) {
                val id = RemoteBinaryCodecHelpers.readUtf8(reader)
                val name = RemoteBinaryCodecHelpers.readUtf8(reader)
                val languageTag = RemoteBinaryCodecHelpers.readUtf8(reader)
                val genderName = RemoteBinaryCodecHelpers.readUtf8(reader)
                val qualityName = RemoteBinaryCodecHelpers.readUtf8(reader)
                val isDefault = reader.nextBoolean()
                val isNetworkRequired = reader.nextBoolean()
                add(
                    SpeechVoice(
                        id = id,
                        name = name,
                        languageTag = languageTag,
                        gender = SpeechVoiceGender.entries.firstOrNull { it.name == genderName }
                            ?: SpeechVoiceGender.UNSPECIFIED,
                        quality = SpeechVoiceQuality.entries.firstOrNull { it.name == qualityName }
                            ?: SpeechVoiceQuality.DEFAULT,
                        isDefault = isDefault,
                        isNetworkRequired = isNetworkRequired
                    )
                )
            }
        }
    }

    fun encodeDefaults(defaults: SpeechDefaultSettings): ByteArray =
        encode(Text2SpeechRemoteCommandOp.DEFAULTS_SNAPSHOT) { w ->
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, defaults.defaultVoiceId)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, defaults.defaultLanguageTag)
            w.writeFloat(defaults.rate)
            w.writeFloat(defaults.pitch)
            w.writeFloat(defaults.volume)
        }

    fun readDefaults(reader: ReadableByteBuffer): SpeechDefaultSettings = SpeechDefaultSettings(
        defaultVoiceId = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
        defaultLanguageTag = RemoteBinaryCodecHelpers.readNullableUtf8(reader),
        rate = reader.nextFloat(),
        pitch = reader.nextFloat(),
        volume = reader.nextFloat()
    )

    fun encodeSpeak(utteranceId: String, text: String, options: SpeechOptions): ByteArray =
        encode(Text2SpeechRemoteCommandOp.SPEAK) { w ->
            RemoteBinaryCodecHelpers.writeUtf8(w, utteranceId)
            RemoteBinaryCodecHelpers.writeUtf8(w, text)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, options.voiceId)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, options.languageTag)
            writeNullableFloat(w, options.rate)
            writeNullableFloat(w, options.pitch)
            writeNullableFloat(w, options.volume)
            RemoteBinaryCodecHelpers.writeUtf8(w, options.queueMode.name)
        }

    inline fun decodeSpeak(
        reader: ReadableByteBuffer,
        consumer: (utteranceId: String, text: String, options: SpeechOptions) -> Unit
    ) {
        val utteranceId = RemoteBinaryCodecHelpers.readUtf8(reader)
        val text = RemoteBinaryCodecHelpers.readUtf8(reader)
        val voiceId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        val languageTag = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        val rate = readNullableFloat(reader)
        val pitch = readNullableFloat(reader)
        val volume = readNullableFloat(reader)
        val queueName = RemoteBinaryCodecHelpers.readUtf8(reader)
        val queueMode = SpeechQueueMode.entries.firstOrNull { it.name == queueName }
            ?: SpeechQueueMode.QUEUE
        consumer(
            utteranceId,
            text,
            SpeechOptions(
                voiceId = voiceId,
                languageTag = languageTag,
                rate = rate,
                pitch = pitch,
                volume = volume,
                queueMode = queueMode
            )
        )
    }

    fun encodeCancelUtterance(utteranceId: String): ByteArray =
        encode(Text2SpeechRemoteCommandOp.CANCEL_UTTERANCE) { w ->
            RemoteBinaryCodecHelpers.writeUtf8(w, utteranceId)
        }

    fun readCancelUtteranceId(reader: ReadableByteBuffer): String =
        RemoteBinaryCodecHelpers.readUtf8(reader)

    fun encodeEvent(event: Text2SpeechEvent): ByteArray =
        encode(Text2SpeechRemoteCommandOp.EVENT) { w ->
            RemoteBinaryCodecHelpers.writeUtf8(w, event.type.name)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, event.utteranceId)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, event.text)
            writeNullableInt(w, event.charIndex)
            writeNullableInt(w, event.charLength)
            RemoteBinaryCodecHelpers.writeUtf8(w, event.status.name)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, event.errorCode?.name)
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, event.errorMessage)
        }

    fun readEvent(reader: ReadableByteBuffer): Text2SpeechEvent {
        val typeName = RemoteBinaryCodecHelpers.readUtf8(reader)
        val utteranceId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        val text = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        val charIndex = readNullableInt(reader)
        val charLength = readNullableInt(reader)
        val statusName = RemoteBinaryCodecHelpers.readUtf8(reader)
        val errCodeName = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        val errMsg = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        return Text2SpeechEvent(
            type = Text2SpeechEventType.entries.firstOrNull { it.name == typeName }
                ?: Text2SpeechEventType.STATUS_CHANGED,
            utteranceId = utteranceId,
            text = text,
            charIndex = charIndex,
            charLength = charLength,
            status = SpeechStatus.entries.firstOrNull { it.name == statusName }
                ?: SpeechStatus.IDLE,
            errorCode = errCodeName?.let { n -> Text2SpeechErrorCode.entries.firstOrNull { it.name == n } },
            errorMessage = errMsg
        )
    }

    fun encodeError(utteranceId: String?, code: Text2SpeechErrorCode, message: String): ByteArray =
        encode(Text2SpeechRemoteCommandOp.ERROR) { w ->
            RemoteBinaryCodecHelpers.writeNullableUtf8(w, utteranceId)
            RemoteBinaryCodecHelpers.writeUtf8(w, code.name)
            RemoteBinaryCodecHelpers.writeUtf8(w, message)
        }

    inline fun decodeError(
        reader: ReadableByteBuffer,
        consumer: (utteranceId: String?, code: Text2SpeechErrorCode, message: String) -> Unit
    ) {
        val utteranceId = RemoteBinaryCodecHelpers.readNullableUtf8(reader)
        val codeName = RemoteBinaryCodecHelpers.readUtf8(reader)
        val message = RemoteBinaryCodecHelpers.readUtf8(reader)
        val code = Text2SpeechErrorCode.entries.firstOrNull { it.name == codeName }
            ?: Text2SpeechErrorCode.ENGINE_FAILURE
        consumer(utteranceId, code, message)
    }

    inline fun decode(
        payload: ByteArray,
        visitor: (Text2SpeechRemoteCommandOp, ReadableByteBuffer) -> Unit
    ) {
        val reader = ReadableByteBuffer(payload, ByteOrder.BIG_ENDIAN)
        val op = Text2SpeechRemoteCommandOp.fromCode(reader.nextByte())
        visitor(op, reader)
    }

    private fun encode(op: Text2SpeechRemoteCommandOp, body: (WritableByteBuffer) -> Unit): ByteArray {
        val w = WritableByteBuffer(initialCapacity = 96, byteOrder = ByteOrder.BIG_ENDIAN)
        w.writeByte(op.code)
        body(w)
        return w.toByteArray()
    }

    fun writeNullableFloat(writer: WritableByteBuffer, value: Float?) {
        writer.writeBoolean(value != null)
        if (value != null) writer.writeFloat(value)
    }

    fun readNullableFloat(reader: ReadableByteBuffer): Float? =
        if (reader.nextBoolean()) reader.nextFloat() else null

    private fun writeNullableInt(writer: WritableByteBuffer, value: Int?) {
        writer.writeBoolean(value != null)
        if (value != null) writer.writeInt(value)
    }

    private fun readNullableInt(reader: ReadableByteBuffer): Int? =
        if (reader.nextBoolean()) reader.nextInt() else null
}
