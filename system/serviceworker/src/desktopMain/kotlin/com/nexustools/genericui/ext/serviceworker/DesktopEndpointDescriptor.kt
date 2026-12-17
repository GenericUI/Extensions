package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcChannelAddress

/**
 * Authenticated native IPC discovery payload serialized atomically into
 * `<runtimeDir>/serviceworker-endpoint.json`.
 */
internal data class DesktopEndpointDescriptor(
    val transport: String,
    val address: String,
    val token: String,
    val pid: Long,
    val appId: String
) {
    fun toChannelAddress(): IpcChannelAddress = IpcChannelAddress(
        transportKind = transport,
        endpointAddress = address
    )

    fun toJson(): String {
        val obj = linkedMapOf(
            "transport" to BinaryValue.ofString(transport),
            "address" to BinaryValue.ofString(address),
            "token" to BinaryValue.ofString(token),
            "pid" to BinaryValue.ofLong(pid),
            "appId" to BinaryValue.ofString(appId)
        )
        return BinaryObjectCodec.valueToJson(BinaryValue.ofObject(obj))
    }

    companion object {
        fun parse(jsonText: String?): DesktopEndpointDescriptor? {
            if (jsonText.isNullOrBlank()) return null
            val elem = try {
                BinaryObjectCodec.jsonToValue(jsonText)
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (!elem.isObject && !elem.isMap) return null
            val transport = elem["transport"]?.asString("") ?: ""
            val address = elem["address"]?.asString("") ?: ""
            val token = elem["token"]?.asString("") ?: ""
            val pid = elem["pid"]?.asLong(0L) ?: 0L
            val appId = elem["appId"]?.asString("") ?: ""
            if (transport.isBlank() || address.isBlank() || token.isBlank()) return null
            return DesktopEndpointDescriptor(
                transport = transport,
                address = address,
                token = token,
                pid = pid,
                appId = appId
            )
        }
    }
}
