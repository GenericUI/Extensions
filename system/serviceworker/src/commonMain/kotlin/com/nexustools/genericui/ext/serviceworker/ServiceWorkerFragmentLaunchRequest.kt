package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.knode.codecs.BinaryValue

/**
 * Cross-platform descriptor used by a [ServiceWorker] and platform hosts to start or focus
 * a UI fragment window with optional arguments and launch semantics.
 */
data class ServiceWorkerFragmentLaunchRequest(
    val fragmentId: String,
    val route: String? = null,
    val arguments: FragmentBundle? = null,
    val openAdditionalWindow: Boolean = false,
    val clearTask: Boolean = false,
    val bringToFront: Boolean = true,
    val headless: Boolean = false
) {
    internal fun toControlPayloadElement(): BinaryValue {
        val map = linkedMapOf<String, BinaryValue>(
            "fragmentId" to BinaryValue.ofString(fragmentId),
            "openAdditionalWindow" to BinaryValue.ofBoolean(openAdditionalWindow),
            "clearTask" to BinaryValue.ofBoolean(clearTask),
            "bringToFront" to BinaryValue.ofBoolean(bringToFront),
            "headless" to BinaryValue.ofBoolean(headless)
        )
        if (!route.isNullOrBlank()) {
            map["route"] = BinaryValue.ofString(route)
        }
        if (arguments != null && arguments.keys().isNotEmpty()) {
            map["argumentsB64"] = BinaryValue.ofString(arguments.toBase64Url())
        }
        return BinaryValue.ofObject(map)
    }

    internal companion object {
        fun fromControlPayloadElement(elem: BinaryValue): ServiceWorkerFragmentLaunchRequest? {
            if (elem.isNull || (!elem.isObject && !elem.isMap)) return null
            val fragmentId = elem["fragmentId"]?.asString()?.trim().orEmpty()
            val route = elem["route"]?.asString()?.trim()?.takeIf { it.isNotEmpty() }
            if (fragmentId.isEmpty() && route == null) return null
            val openAdditionalWindow = elem["openAdditionalWindow"]?.asBoolean(false) ?: false
            val clearTask = elem["clearTask"]?.asBoolean(false) ?: false
            val bringToFront = elem["bringToFront"]?.asBoolean(true) ?: true
            val headless = elem["headless"]?.asBoolean(false) ?: false
            val argumentsB64 = elem["argumentsB64"]?.asString()?.trim()?.takeIf { it.isNotEmpty() }
            val arguments = argumentsB64?.let { encoded ->
                try {
                    FragmentBundle.fromBase64Url(encoded)
                } catch (e: IllegalArgumentException) {
                    throw ServiceWorkerIpcException("Malformed fragment launch arguments: ${e.message}", e)
                }
            }
            return ServiceWorkerFragmentLaunchRequest(
                fragmentId = fragmentId.ifEmpty { route.orEmpty() },
                route = route,
                arguments = arguments,
                openAdditionalWindow = openAdditionalWindow,
                clearTask = clearTask,
                bringToFront = bringToFront,
                headless = headless
            )
        }

        fun encodeCloseControlPayload(fragmentId: String, instanceId: String? = null): BinaryValue {
            val map = linkedMapOf<String, BinaryValue>(
                "fragmentId" to BinaryValue.ofString(fragmentId)
            )
            if (!instanceId.isNullOrBlank()) {
                map["instanceId"] = BinaryValue.ofString(instanceId)
            }
            return BinaryValue.ofObject(map)
        }

        fun decodeCloseControlPayload(elem: BinaryValue): Pair<String, String?>? {
            if (elem.isNull) return null
            if (elem.isString) {
                val fid = elem.asString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                return fid to null
            }
            if (!elem.isObject && !elem.isMap) return null
            val fragmentId = elem["fragmentId"]?.asString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val instanceId = elem["instanceId"]?.asString()?.trim()?.takeIf { it.isNotEmpty() }
            return fragmentId to instanceId
        }

        fun encodeMountControlPayload(
            fragmentId: String,
            instanceId: String,
            route: String? = null
        ): BinaryValue {
            val map = linkedMapOf<String, BinaryValue>(
                "fragmentId" to BinaryValue.ofString(fragmentId),
                "instanceId" to BinaryValue.ofString(instanceId)
            )
            if (!route.isNullOrBlank()) {
                map["route"] = BinaryValue.ofString(route)
            }
            return BinaryValue.ofObject(map)
        }

        fun decodeMountControlPayload(elem: BinaryValue): Triple<String, String, String?>? {
            if (elem.isNull || (!elem.isObject && !elem.isMap)) return null
            val fragmentId = elem["fragmentId"]?.asString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val instanceId = elem["instanceId"]?.asString()?.trim().orEmpty()
            val route = elem["route"]?.asString()?.trim()?.takeIf { it.isNotEmpty() }
            return Triple(fragmentId, instanceId, route)
        }
    }
}
