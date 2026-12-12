package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private enum class TestMode {
    FAST,
    ACCURATE
}
private data class NestedInfo(val code: Int, val note: String?)
private data class SampleMessage(
    val id: Long,
    val text: String,
    val ratio: Double,
    val mode: TestMode,
    val tags: List<String>,
    val attributes: Map<String, Int>,
    val nested: NestedInfo?
)

@JestSuite
val serviceWorkerCrossPlatformSuite: JestSuiteNode = jestSuite("ServiceWorkerCrossPlatformTest") {

    it("codecRegistryAndEnvelopeFramingRoundTripAcrossAllTargets") {

        val nestedCodec = object : ServiceWorkerMessageCodec<NestedInfo> {
            override val typeId: String = "test.NestedInfo"
            override val messageClass = NestedInfo::class
            override fun encode(value: NestedInfo): BinaryValue = BinaryValue.ofObject(
                mapOf(
                    "code" to BinaryValue.ofInt(value.code),
                    "note" to (value.note?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)
                )
            )

            override fun decode(element: BinaryValue): NestedInfo {
                val noteEl = element.mapEntries["note"]
                val note = if (noteEl == null || noteEl.isNull) null else noteEl.asString()
                return NestedInfo(
                    code = element.mapEntries["code"]?.asInt() ?: 0,
                    note = note
                )
            }
        }
        val sampleCodec = object : ServiceWorkerMessageCodec<SampleMessage> {
            override val typeId: String = "test.SampleMessage"
            override val messageClass = SampleMessage::class
            override fun encode(value: SampleMessage): BinaryValue = BinaryValue.ofObject(
                mapOf(
                    "id" to BinaryValue.ofLong(value.id),
                    "text" to BinaryValue.ofString(value.text),
                    "ratio" to BinaryValue.ofDouble(value.ratio),
                    "mode" to BinaryValue.ofString(value.mode.name),
                    "tags" to BinaryValue.ofArray(value.tags.map { BinaryValue.ofString(it) }),
                    "attributes" to BinaryValue.ofMap(
                        value.attributes.mapValues { (_, v) -> BinaryValue.ofInt(v) }
                    ),
                    "nested" to (value.nested?.let { nestedCodec.encode(it) } ?: BinaryValue.Null)
                )
            )

            override fun decode(element: BinaryValue): SampleMessage {
                val entries = element.mapEntries
                val tags = entries["tags"]?.arrayElements.orEmpty().map { it.asString().orEmpty() }
                val attrs = entries["attributes"]?.mapEntries.orEmpty().mapValues { (_, v) -> v.asInt() }
                val nestedEl = entries["nested"]
                val nested = if (nestedEl != null && !nestedEl.isNull) nestedCodec.decode(nestedEl) else null
                return SampleMessage(
                    id = entries["id"]?.asLong() ?: 0L,
                    text = entries["text"]?.asString().orEmpty(),
                    ratio = entries["ratio"]?.asDouble() ?: 0.0,
                    mode = TestMode.valueOf(entries["mode"]?.asString() ?: TestMode.FAST.name),
                    tags = tags,
                    attributes = attrs,
                    nested = nested
                )
            }
        }

        ServiceWorkerCodecRegistry.register(nestedCodec)
        ServiceWorkerCodecRegistry.register(sampleCodec)
        try {
            val original = SampleMessage(
                id = 9876543210L,
                text = "hello\nworker|frame",
                ratio = 0.75,
                mode = TestMode.ACCURATE,
                tags = listOf("alpha", "beta"),
                attributes = mapOf("k1" to 42, "k2" to 99),
                nested = NestedInfo(code = 7, note = null)
            )
            val (typeId, payload) = ServiceWorkerCodecRegistry.encodePayload(original)
            expect(typeId).toEqual("test.SampleMessage")
            val decoded = ServiceWorkerCodecRegistry.decodePayload(typeId, payload)
            expect(decoded).toEqual(original)

            val envelope = ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 17L,
                clientId = "c-1",
                typeId = typeId,
                payload = payload,
                error = ""
            )
            val wireBytes = ServiceWorkerFrameCodec.encodeLengthPrefixedFrame(envelope)
            expect(wireBytes.size > 4).toBe(true)
            expect(wireBytes[4]).toEqual(BinaryJson.TYPE_OBJECT)
            val bodyBytes = wireBytes.copyOfRange(4, wireBytes.size)
            val roundTripped = ServiceWorkerFrameCodec.decodeBinaryBody(bodyBytes)
            expect(roundTripped).toBeNotNull(); if (roundTripped == null) throw AssertionError("Expected roundTripped to be non-null")
            expect(roundTripped).toEqual(envelope)

            val webText = ServiceWorkerFrameCodec.encodeWebText(envelope)
            expect(ServiceWorkerFrameCodec.decodeWebText(webText)).toEqual(envelope)
            expect(ServiceWorkerFrameCodec.decodeWebText("not-a-valid-frame")).toBeNull()
        } finally {
            ServiceWorkerCodecRegistry.unregister("test.SampleMessage")
            ServiceWorkerCodecRegistry.unregister("test.NestedInfo")
        }

    }


    it("primitiveRoundTripsWorkWithoutCustomCodecs") {

        val inputs: List<Any?> = listOf(Unit, null, "text", 123, 4567890123L, 1.5f, 2.25, true, byteArrayOf(1, 2, 3))
        for (input in inputs) {
            val (typeId, payload) = ServiceWorkerCodecRegistry.encodePayload(input)
            val decoded = ServiceWorkerCodecRegistry.decodePayload(typeId, payload)
            if (input is ByteArray && decoded is ByteArray) {
                expect(decoded).toEqual(input)
            } else {
                expect(decoded).toEqual(input)
            }
        }

    }
}
