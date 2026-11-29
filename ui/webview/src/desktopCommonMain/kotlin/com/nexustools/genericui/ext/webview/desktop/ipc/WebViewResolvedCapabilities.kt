package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.knode.codecs.BinaryValue

/**
 * Resolved feature capability flags transmitted to a worker OS process during `webview.init`
 * and exposed to guest content via feature inspection APIs.
 */
data class WebViewResolvedCapabilities(
    val canvas2d: Boolean = true,
    val webgl: Boolean = true,
    val media: Boolean = true,
    val svg: Boolean = true,
    val webAudio: Boolean = true,
    val webSockets: Boolean = true,
    val storage: Boolean = true,
    val shadowDom: Boolean = true,
    val iframes: Boolean = true,
    val workers: Boolean = true
) {
    fun toBinaryValue(): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "canvas2d" to BinaryValue.ofBoolean(canvas2d),
            "webgl" to BinaryValue.ofBoolean(webgl),
            "media" to BinaryValue.ofBoolean(media),
            "svg" to BinaryValue.ofBoolean(svg),
            "webAudio" to BinaryValue.ofBoolean(webAudio),
            "webSockets" to BinaryValue.ofBoolean(webSockets),
            "storage" to BinaryValue.ofBoolean(storage),
            "shadowDom" to BinaryValue.ofBoolean(shadowDom),
            "iframes" to BinaryValue.ofBoolean(iframes),
            "workers" to BinaryValue.ofBoolean(workers)
        )
    )

    companion object {
        fun fromBinaryValue(element: BinaryValue?): WebViewResolvedCapabilities {
            if (element == null || element.isNull) return WebViewResolvedCapabilities()
            return WebViewResolvedCapabilities(
                canvas2d = element["canvas2d"]?.asBoolean(true) ?: true,
                webgl = element["webgl"]?.asBoolean(true) ?: true,
                media = element["media"]?.asBoolean(true) ?: true,
                svg = element["svg"]?.asBoolean(true) ?: true,
                webAudio = element["webAudio"]?.asBoolean(true) ?: true,
                webSockets = element["webSockets"]?.asBoolean(true) ?: true,
                storage = element["storage"]?.asBoolean(true) ?: true,
                shadowDom = element["shadowDom"]?.asBoolean(true) ?: true,
                iframes = element["iframes"]?.asBoolean(true) ?: true,
                workers = element["workers"]?.asBoolean(true) ?: true
            )
        }
    }
}
