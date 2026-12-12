package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val serviceWorkerCodecBackcompatAndControlPayloadSuite: JestSuiteNode = jestSuite("ServiceWorkerCodecBackcompatAndControlPayloadTest") {

    it("encodesBinaryJsonTypeObjectRejectsRawTextJsonAndDecodesOmittedRoutingFields") {

        val minimalObject = BinaryValue.ofObject(
            mapOf(
                "kind" to BinaryValue.ofByte(ServiceWorkerEnvelope.KIND_REQUEST),
                "correlationId" to BinaryValue.ofLong(42L),
                "clientId" to BinaryValue.ofString("client-1"),
                "typeId" to BinaryValue.ofString("test.Minimal"),
                "payload" to BinaryValue.ofObject(
                    mapOf("hello" to BinaryValue.ofString("world"))
                ),
                "error" to BinaryValue.ofString("")
            )
        )
        val minimalBytes = BinaryJson.encodeValue(minimalObject)
        expect(minimalBytes[0]).toEqual(BinaryJson.TYPE_OBJECT)

        val decodedMinimal = ServiceWorkerFrameCodec.decodeBinaryBody(minimalBytes)
        expect(decodedMinimal).toBeNotNull(); if (decodedMinimal == null) throw AssertionError("Expected decodedMinimal to be non-null")
        if (decodedMinimal == null) throw AssertionError("Expected decodedMinimal to be non-null")
        expect(decodedMinimal.kind).toEqual(ServiceWorkerEnvelope.KIND_REQUEST)
        expect(decodedMinimal.correlationId).toEqual(42L)
        expect(decodedMinimal.clientId).toEqual("client-1")
        expect(decodedMinimal.typeId).toEqual("test.Minimal")
        expect(decodedMinimal.payload["hello"]?.asString()).toEqual("world")
        expect(decodedMinimal.error).toEqual("")
        expect(decodedMinimal.targetFragmentId).toBeNull()
        expect(decodedMinimal.sourceFragmentId).toBeNull()

        // Raw UTF-8 JSON text must never be accepted by BinaryJson binary frame decoding.
        expect(ServiceWorkerFrameCodec.decodeBinaryBody("""{"kind":5,"clientId":"c"}""".encodeToByteArray())).toBeNull()
        var caughtFailure1: Throwable? = null
        try {
            ServiceWorkerFrameCodec.decodeWebText("""__gsw_frame__:{"k":1,"c":7}""")
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is ServiceWorkerIpcException).toBe(true)

    }


    it("roundTripsTargetAndSourceFragmentRoutingAcrossBinaryAndWebCodecs") {

        val cases = listOf(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                correlationId = 101L,
                clientId = "c-a",
                typeId = "t.A",
                payload = BinaryValue.ofObject(emptyMap()),
                error = "",
                targetFragmentId = "com.example.SettingsFragment",
                sourceFragmentId = null
            ),
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 202L,
                clientId = "c-b",
                typeId = "t.B",
                payload = BinaryValue.ofObject(mapOf("v" to BinaryValue.ofInt(1))),
                error = "",
                targetFragmentId = null,
                sourceFragmentId = "com.example.MainFragment"
            ),
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_RESPONSE,
                correlationId = 303L,
                clientId = "c-c",
                typeId = "t.C",
                payload = BinaryValue.ofBoolean(true),
                error = "",
                targetFragmentId = "com.example.MainFragment",
                sourceFragmentId = "com.example.SettingsFragment"
            )
        )

        for (env in cases) {
            val binaryBytes = ServiceWorkerFrameCodec.encodeBinaryBody(env)
            expect(binaryBytes[0]).toEqual(BinaryJson.TYPE_OBJECT)
            val binDecoded = ServiceWorkerFrameCodec.decodeBinaryBody(binaryBytes)
            expect(binDecoded).toEqual(env)

            val webDecoded = ServiceWorkerFrameCodec.decodeWebText(
                ServiceWorkerFrameCodec.encodeWebText(env)
            )
            expect(webDecoded).toEqual(env)
        }

    }


    it("roundTripsFragmentControlPayloadsIncludingArgumentsBundle") {

        val args = FragmentBundle.of(
            "section" to "audio",
            "volume" to 85,
            "muted" to false
        )
        val launchReq = ServiceWorkerFragmentLaunchRequest(
            fragmentId = "com.example.SettingsFragment",
            route = "/settings",
            arguments = args,
            openAdditionalWindow = true,
            clearTask = false,
            bringToFront = true
        )
        val decodedLaunch = ServiceWorkerFragmentLaunchRequest.fromControlPayloadElement(
            launchReq.toControlPayloadElement()
        )
        expect(decodedLaunch).toBeNotNull(); if (decodedLaunch == null) throw AssertionError("Expected decodedLaunch to be non-null")
        expect(decodedLaunch.fragmentId).toEqual("com.example.SettingsFragment")
        expect(decodedLaunch.route).toEqual("/settings")
        expect(decodedLaunch.openAdditionalWindow).toEqual(true)
        expect(decodedLaunch.clearTask).toEqual(false)
        expect(decodedLaunch.bringToFront).toEqual(true)
        expect(decodedLaunch.arguments?.getString("section")).toEqual("audio")
        expect(decodedLaunch.arguments?.getInt("volume")).toEqual(85)
        expect(decodedLaunch.arguments?.getBoolean("muted", true)).toEqual(false)

        val closePayload = ServiceWorkerFragmentLaunchRequest.encodeCloseControlPayload(
            fragmentId = "com.example.SettingsFragment",
            instanceId = "inst-9"
        )
        val decodedClose = ServiceWorkerFragmentLaunchRequest.decodeCloseControlPayload(closePayload)
        expect(decodedClose).toEqual("com.example.SettingsFragment" to "inst-9")

        val mountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
            fragmentId = "com.example.SettingsFragment",
            instanceId = "inst-9",
            route = "/settings"
        )
        val decodedMount = ServiceWorkerFragmentLaunchRequest.decodeMountControlPayload(mountPayload)
        expect(decodedMount).toBeNotNull(); if (decodedMount == null) throw AssertionError("Expected decodedMount to be non-null")
        expect(decodedMount.first == "com.example.SettingsFragment").toBe(true)
        expect(decodedMount.second).toEqual("inst-9")
        expect(decodedMount.third).toEqual("/settings")

    }
}
