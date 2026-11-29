package com.nexustools.genericui.ext.serviceworker

import com.nexustools.knode.codecs.BinaryValue

/**
 * Internal BinaryJson-backed IPC message envelope transported across desktop IPC (`IpcPacket`),
 * Android Service Binder, Web Worker `postMessage`, and test harnesses.
 */
internal data class ServiceWorkerEnvelope(
    val kind: Byte,
    val correlationId: Long = 0L,
    val clientId: String = "",
    val typeId: String = "",
    val payload: BinaryValue = BinaryValue.Null,
    val error: String = "",
    val targetFragmentId: String? = null,
    val sourceFragmentId: String? = null
) {
    fun toBinaryValue(): BinaryValue {
        val fields = linkedMapOf<String, BinaryValue>(
            FIELD_KIND to BinaryValue.ofByte(kind),
            FIELD_CORRELATION_ID to BinaryValue.ofLong(correlationId),
            FIELD_CLIENT_ID to BinaryValue.ofString(clientId),
            FIELD_TYPE_ID to BinaryValue.ofString(typeId),
            FIELD_PAYLOAD to payload,
            FIELD_ERROR to BinaryValue.ofString(error)
        )
        if (targetFragmentId != null) {
            fields[FIELD_TARGET_FRAGMENT_ID] = BinaryValue.ofString(targetFragmentId)
        }
        if (sourceFragmentId != null) {
            fields[FIELD_SOURCE_FRAGMENT_ID] = BinaryValue.ofString(sourceFragmentId)
        }
        return BinaryValue.ofObject(fields)
    }

    companion object {
        const val KIND_AUTH: Byte = 1
        const val KIND_AUTH_OK: Byte = 2
        const val KIND_AUTH_ERR: Byte = 3
        const val KIND_MESSAGE: Byte = 4
        const val KIND_REQUEST: Byte = 5
        const val KIND_RESPONSE: Byte = 6
        const val KIND_RESPONSE_ERR: Byte = 7
        const val KIND_PING: Byte = 8
        const val KIND_BYE: Byte = 9

        const val CONTROL_OPEN_MAIN_WINDOW: String = "__genericui.sw.control.openMainWindow"
        const val CONTROL_CLOSE_MAIN_WINDOW: String = "__genericui.sw.control.closeMainWindow"
        const val CONTROL_EXIT_APP: String = "__genericui.sw.control.exitApp"
        const val CONTROL_REQUEST_ACTIVATE_MAIN_WINDOW: String = "__genericui.sw.control.requestActivateMainWindow"
        const val CONTROL_REQUEST_LAUNCH_FRAGMENT: String = "__genericui.sw.control.requestLaunchFragment"
        const val CONTROL_LAUNCH_FRAGMENT: String = "__genericui.sw.control.launchFragment"
        const val CONTROL_CLOSE_FRAGMENT: String = "__genericui.sw.control.closeFragment"
        const val CONTROL_FRAGMENT_MOUNTED: String = "__genericui.sw.control.fragmentMounted"
        const val CONTROL_FRAGMENT_UNMOUNTED: String = "__genericui.sw.control.fragmentUnmounted"
        const val CONTROL_QUERY_SHOULD_OPEN_MAIN_WINDOW: String = "__genericui.sw.control.queryShouldOpenMainWindow"

        private const val FIELD_KIND: String = "kind"
        private const val FIELD_CORRELATION_ID: String = "correlationId"
        private const val FIELD_CLIENT_ID: String = "clientId"
        private const val FIELD_TYPE_ID: String = "typeId"
        private const val FIELD_PAYLOAD: String = "payload"
        private const val FIELD_ERROR: String = "error"
        private const val FIELD_TARGET_FRAGMENT_ID: String = "targetFragmentId"
        private const val FIELD_SOURCE_FRAGMENT_ID: String = "sourceFragmentId"

        fun fromBinaryValue(value: BinaryValue): ServiceWorkerEnvelope? {
            if (!value.isObject && !value.isMap) return null
            val kindElem = value[FIELD_KIND] ?: return null
            if (!kindElem.isNumber) return null
            val kind = kindElem.asByte()
            val corrId = value[FIELD_CORRELATION_ID]?.asLong(0L) ?: 0L
            val clientId = value[FIELD_CLIENT_ID]?.asString("") ?: ""
            val typeId = value[FIELD_TYPE_ID]?.asString("") ?: ""
            val payload = value[FIELD_PAYLOAD] ?: BinaryValue.Null
            val error = value[FIELD_ERROR]?.asString("") ?: ""
            val targetFragmentId = value[FIELD_TARGET_FRAGMENT_ID]?.let { if (it.isNull) null else it.asString() }
            val sourceFragmentId = value[FIELD_SOURCE_FRAGMENT_ID]?.let { if (it.isNull) null else it.asString() }
            return ServiceWorkerEnvelope(
                kind = kind,
                correlationId = corrId,
                clientId = clientId,
                typeId = typeId,
                payload = payload,
                error = error,
                targetFragmentId = targetFragmentId,
                sourceFragmentId = sourceFragmentId
            )
        }
    }
}
