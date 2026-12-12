package com.nexustools.genericui.ext.capture

internal actual object WebMediaCaptureInterop {

    actual fun isMediaDevicesSupported(): Boolean = js(
        "typeof navigator !== 'undefined' && navigator !== null && typeof navigator.mediaDevices !== 'undefined' && navigator.mediaDevices !== null && typeof navigator.mediaDevices.getUserMedia === 'function'"
    ) as Boolean

    actual fun isDisplayMediaSupported(): Boolean = js(
        "typeof navigator !== 'undefined' && navigator !== null && typeof navigator.mediaDevices !== 'undefined' && navigator.mediaDevices !== null && typeof navigator.mediaDevices.getDisplayMedia === 'function'"
    ) as Boolean

    actual fun enumerateCachedDevicesEncoded(): String {
        val raw = js("typeof window !== 'undefined' && window.__genericUiCaptureDevices ? window.__genericUiCaptureDevices : ''")
        return (raw as? String).orEmpty()
    }

    actual fun refreshDevices(onComplete: (encoded: String) -> Unit) {
        if (!isMediaDevicesSupported()) {
            onComplete("")
            return
        }
        val promise: dynamic = js("navigator.mediaDevices.enumerateDevices()")
        if (promise != null && jsTypeOf(promise.then) == "function") {
            promise.then(
                { devs: dynamic ->
                    val len = (devs?.length as? Number)?.toInt() ?: 0
                    val rows = ArrayList<String>(len)
                    for (i in 0 until len) {
                        val d: dynamic = devs[i] ?: continue
                        val id = (d.deviceId as? String).orEmpty()
                        val kind = (d.kind as? String).orEmpty()
                        val label = (d.label as? String).orEmpty()
                        val group = (d.groupId as? String).orEmpty()
                        rows.add("$id\u001F$kind\u001F$label\u001F$group")
                    }
                    val encoded = rows.joinToString("\u001E")
                    js("if (typeof window !== 'undefined') { window.__genericUiCaptureDevices = encoded; }")
                    onComplete(encoded)
                    null
                },
                { _: dynamic ->
                    onComplete("")
                    null
                }
            )
        } else {
            onComplete("")
        }
    }

    actual fun requestUserMedia(
        audio: Boolean,
        video: Boolean,
        audioDeviceId: String,
        videoDeviceId: String,
        width: Int,
        height: Int,
        frameRate: Double,
        facingMode: String,
        sampleRate: Int,
        channelCount: Int,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) {
        if (!isMediaDevicesSupported()) {
            onError(MediaCaptureException.NOT_SUPPORTED_ERROR, "navigator.mediaDevices.getUserMedia is unavailable.")
            return
        }
        val constraints: dynamic = js("({})")
        if (audio) {
            val a: dynamic = js("({})")
            if (audioDeviceId.isNotEmpty()) a.deviceId = audioDeviceId
            if (sampleRate > 0) a.sampleRate = sampleRate
            if (channelCount > 0) a.channelCount = channelCount
            constraints.audio = a
        } else {
            constraints.audio = false
        }
        if (video) {
            val v: dynamic = js("({})")
            if (videoDeviceId.isNotEmpty()) v.deviceId = videoDeviceId
            if (width > 0) v.width = width
            if (height > 0) v.height = height
            if (frameRate > 0.0) v.frameRate = frameRate
            if (facingMode.isNotEmpty()) v.facingMode = facingMode
            constraints.video = v
        } else {
            constraints.video = false
        }
        val promise: dynamic = js("navigator.mediaDevices.getUserMedia(constraints)")
        handleStreamPromise(promise, onSuccess, onError)
    }

    actual fun requestDisplayMedia(
        video: Boolean,
        audio: Boolean,
        width: Int,
        height: Int,
        frameRate: Double,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) {
        if (!isDisplayMediaSupported()) {
            onError(MediaCaptureException.NOT_SUPPORTED_ERROR, "navigator.mediaDevices.getDisplayMedia is unavailable.")
            return
        }
        val constraints: dynamic = js("({})")
        constraints.audio = audio
        if (video) {
            val v: dynamic = js("({})")
            if (width > 0) v.width = width
            if (height > 0) v.height = height
            if (frameRate > 0.0) v.frameRate = frameRate
            constraints.video = v
        } else {
            constraints.video = true
        }
        val promise: dynamic = js("navigator.mediaDevices.getDisplayMedia(constraints)")
        handleStreamPromise(promise, onSuccess, onError)
    }

    private fun handleStreamPromise(
        promise: dynamic,
        onSuccess: (String) -> Unit,
        onError: (String, String) -> Unit
    ) {
        promise.then(
            { stream: dynamic ->
                val tracks: dynamic = stream.getTracks()
                val len = (tracks?.length as? Number)?.toInt() ?: 0
                val map: dynamic = js("((typeof window !== 'undefined' && (window.__genericUiCaptureTracks = window.__genericUiCaptureTracks || {})) || {})")
                val rows = ArrayList<String>(len)
                for (i in 0 until len) {
                    val t: dynamic = tracks[i] ?: continue
                    val id = (t.id as? String).orEmpty()
                    map[id] = t
                    val settings: dynamic = if (jsTypeOf(t.getSettings) == "function") t.getSettings() else null
                    val kind = (t.kind as? String) ?: "audio"
                    val label = (t.label as? String).orEmpty()
                    val deviceId = (settings?.deviceId as? String).orEmpty()
                    val sr = (settings?.sampleRate as? Number)?.toInt() ?: 48000
                    val ch = (settings?.channelCount as? Number)?.toInt() ?: 1
                    val w = (settings?.width as? Number)?.toInt() ?: 0
                    val h = (settings?.height as? Number)?.toInt() ?: 0
                    val fps = (settings?.frameRate as? Number)?.toDouble() ?: 30.0
                    rows.add("$id\u001F$kind\u001F$label\u001F$deviceId\u001F$sr\u001F$ch\u001F$w\u001F$h\u001F$fps")
                }
                onSuccess(rows.joinToString("\u001E"))
                null
            },
            { err: dynamic ->
                val errName = (err?.name as? String) ?: MediaCaptureException.NOT_ALLOWED_ERROR
                val msg = (err?.message as? String) ?: "Media capture request failed."
                onError(errName, msg)
                null
            }
        )
    }

    actual fun stopTrack(trackId: String) {
        js(
            "if (typeof window !== 'undefined' && window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { " +
                "window.__genericUiCaptureTracks[trackId].stop(); delete window.__genericUiCaptureTracks[trackId]; }"
        )
    }

    actual fun setTrackEnabled(trackId: String, enabled: Boolean) {
        js(
            "if (typeof window !== 'undefined' && window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { " +
                "window.__genericUiCaptureTracks[trackId].enabled = enabled; }"
        )
    }

    actual fun installDeviceChangeListener(onChanged: () -> Unit) {
        if (!isMediaDevicesSupported()) return
        js("navigator.mediaDevices.addEventListener('devicechange', function() { onChanged(); })")
    }
}
