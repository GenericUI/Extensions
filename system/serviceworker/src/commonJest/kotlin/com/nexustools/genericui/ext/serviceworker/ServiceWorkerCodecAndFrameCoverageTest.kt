package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.reflect.KClass

private data class SampleSwPayload(val name: String, val score: Int)

private object SampleSwPayloadCodec : ServiceWorkerMessageCodec<SampleSwPayload> {
    override val typeId: String = "test.SampleSwPayload"
    override val messageClass: KClass<SampleSwPayload> = SampleSwPayload::class

    override fun encode(value: SampleSwPayload): BinaryValue = BinaryValue.ofObject(
        mapOf(
            "name" to BinaryValue.ofString(value.name),
            "score" to BinaryValue.ofInt(value.score)
        )
    )

    override fun decode(value: BinaryValue): SampleSwPayload = SampleSwPayload(
        name = value["name"]?.asString("") ?: "",
        score = value["score"]?.asInt(0) ?: 0
    )
}

@JestSuite
val serviceWorkerCodecAndFrameCoverageSuite: JestSuiteNode = jestSuite("ServiceWorkerCodecAndFrameCoverageTest") {

    it("ServiceWorkerCodecRegistry encodes, decodes, resolves, and rejects unregistered or mismatched payloads") {
        ServiceWorkerCodecRegistry.clearCustomCodecs()
        try {
            expect(ServiceWorkerCodecRegistry.isTypeRegistered(String::class)).toBe(true)
            expect(ServiceWorkerCodecRegistry.isTypeRegistered(SampleSwPayload::class)).toBe(false)
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Unit::class)).toBe("kotlin.Unit")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Int::class)).toBe("kotlin.Int")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Long::class)).toBe("kotlin.Long")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Float::class)).toBe("kotlin.Float")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Double::class)).toBe("kotlin.Double")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Boolean::class)).toBe("kotlin.Boolean")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(BinaryValue::class)).toBe("com.nexustools.knode.codecs.BinaryValue")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(ByteArray::class)).toBe("kotlin.ByteArray")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(List::class)).toBe("kotlin.collections.List")
            expect(ServiceWorkerCodecRegistry.resolveTypeId(Map::class)).toBe("kotlin.collections.Map")

            val samples = listOf<Any?>(
                null,
                Unit,
                "hello",
                42,
                99L,
                1.5f,
                2.75,
                true,
                BinaryValue.ofString("bv"),
                byteArrayOf(1, 2, 3),
                listOf("a", "b"),
                mapOf("k" to "v")
            )
            for (v in samples) {
                val (typeId, payload) = ServiceWorkerCodecRegistry.encodePayload(v)
                val decoded = ServiceWorkerCodecRegistry.decodePayload(typeId, payload)
                if (v is ByteArray) {
                    expect((decoded as ByteArray).toList()).toEqual(listOf(1.toByte(), 2.toByte(), 3.toByte()))
                } else {
                    expect(decoded).toEqual(v)
                }
            }

            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.Unit", BinaryValue.Null, Unit::class)).toBe(Unit)
            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.Int", BinaryValue.ofInt(7), Int::class)).toBe(7)
            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.Long", BinaryValue.ofLong(8L), Long::class)).toBe(8L)
            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.Float", BinaryValue.ofFloat(1.25f), Float::class)).toBe(1.25f)
            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.Double", BinaryValue.ofDouble(3.5), Double::class)).toBe(3.5)
            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.Boolean", BinaryValue.ofBoolean(true), Boolean::class)).toBe(true)
            expect(ServiceWorkerCodecRegistry.decodeAs("kotlin.String", BinaryValue.ofString("ok"), String::class)).toBe("ok")

            var unregisteredThrew = false
            try {
                ServiceWorkerCodecRegistry.encodePayload(SampleSwPayload("bad", 1))
            } catch (_: IllegalArgumentException) {
                unregisteredThrew = true
            }
            expect(unregisteredThrew).toBe(true)

            ServiceWorkerCodecRegistry.register(SampleSwPayloadCodec)
            expect(ServiceWorkerCodecRegistry.isTypeRegistered(SampleSwPayload::class)).toBe(true)
            expect(ServiceWorkerCodecRegistry.resolveTypeId(SampleSwPayload::class)).toBe("test.SampleSwPayload")
            val (cType, cBin) = ServiceWorkerCodecRegistry.encodePayload(SampleSwPayload("hero", 99))
            expect(cType).toBe("test.SampleSwPayload")
            val cOut = ServiceWorkerCodecRegistry.decodeAs(cType, cBin, SampleSwPayload::class)
            expect(cOut).toEqual(SampleSwPayload("hero", 99))

            ServiceWorkerCodecRegistry.unregister("test.SampleSwPayload")
            expect(ServiceWorkerCodecRegistry.isTypeRegistered(SampleSwPayload::class)).toBe(false)

            var mismatchThrew = false
            try {
                ServiceWorkerCodecRegistry.decodeAs("kotlin.String", BinaryValue.ofString("not-a-payload"), SampleSwPayload::class)
            } catch (_: Throwable) {
                mismatchThrew = true
            }
            expect(mismatchThrew).toBe(true)
        } finally {
            ServiceWorkerCodecRegistry.clearCustomCodecs()
        }
    }

    it("ServiceWorkerFrameCodec and ServiceWorkerEnvelope round-trip binary, length-prefixed, and web frames") {
        val env = ServiceWorkerEnvelope(
            kind = ServiceWorkerEnvelope.KIND_REQUEST,
            correlationId = 12345L,
            clientId = "cli-1",
            typeId = "test.Echo",
            payload = BinaryValue.ofString("ping"),
            error = "",
            targetFragmentId = "frag-main",
            sourceFragmentId = "frag-bg"
        )

        val bin = ServiceWorkerFrameCodec.encodeBinaryBody(env)
        expect(ServiceWorkerFrameCodec.decodeBinaryBody(bin)).toEqual(env)
        expect(ServiceWorkerFrameCodec.decodeBinaryBody(ByteArray(0))).toBeNull()

        val framed = ServiceWorkerFrameCodec.encodeLengthPrefixedFrame(env)
        val len = ServiceWorkerFrameCodec.readIntBE(framed, 0)
        expect(len).toBe(bin.size)
        expect(ServiceWorkerFrameCodec.decodeBinaryBody(framed.copyOfRange(4, framed.size))).toEqual(env)

        val webText = ServiceWorkerFrameCodec.encodeWebText(env)
        expect(ServiceWorkerFrameCodec.decodeWebText(webText)).toEqual(env)
        expect(ServiceWorkerFrameCodec.decodeWebText("plain-unrelated-text")).toBeNull()

        for (badWeb in listOf("__gsw_frame__:", "__gsw_frame__:!!!invalid!!!", "__gsw_frame__:e30")) {
            var threw = false
            try {
                ServiceWorkerFrameCodec.decodeWebText(badWeb)
            } catch (_: ServiceWorkerIpcException) {
                threw = true
            }
            expect(threw).toBe(true)
        }

        expect(ServiceWorkerEnvelope.fromBinaryValue(BinaryValue.ofString("not-obj"))).toBeNull()
        expect(ServiceWorkerEnvelope.fromBinaryValue(BinaryValue.ofObject(emptyMap()))).toBeNull()
    }
}
