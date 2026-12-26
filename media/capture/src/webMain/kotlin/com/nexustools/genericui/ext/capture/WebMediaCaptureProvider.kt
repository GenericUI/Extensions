package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.TimeSource

/**
 * Web (`jsMain` & `wasmJsMain`) [MediaCaptureProvider] delegating directly to the browser's
 * `navigator.mediaDevices` (`enumerateDevices`, `getUserMedia`, `getDisplayMedia`).
 */
internal class WebMediaCaptureProvider : MediaCaptureProvider {

    private class CallbackDisposable(private val action: () -> Unit) : Disposable {
        override var isDisposed: Boolean = false
            private set

        override fun dispose() {
            if (isDisposed) return
            isDisposed = true
            action()
        }
    }

    private val listeners = ArrayList<() -> Unit>()
    private val startMark = TimeSource.Monotonic.markNow()
    private var deviceChangeHookInstalled = false

    override val backendId: String = "web-navigator-mediadevices"
    override val isSupported: Boolean
        get() = WebMediaCaptureInterop.isMediaDevicesSupported()
    override val supportsDisplayCapture: Boolean
        get() = WebMediaCaptureInterop.isDisplayMediaSupported()

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        if (!isSupported) return emptyList()
        WebMediaCaptureInterop.refreshDevices { }
        return parseEncodedDevices(WebMediaCaptureInterop.enumerateCachedDevicesEncoded())
    }

    override fun checkAudioPermission(): PermissionStatus =
        if (isSupported) PermissionStatus.PROMPT_REQUIRED else PermissionStatus.NOT_APPLICABLE

    override fun checkVideoPermission(): PermissionStatus =
        if (isSupported) PermissionStatus.PROMPT_REQUIRED else PermissionStatus.NOT_APPLICABLE

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        if (!isSupported) {
            throw MediaCaptureException.notSupported("navigator.mediaDevices.getUserMedia is unavailable.")
        }
        return suspendCancellableCoroutine { cont ->
            WebMediaCaptureInterop.requestUserMedia(
                audio = constraints.audioEnabled,
                video = constraints.videoEnabled,
                audioDeviceId = constraints.audioDeviceId.orEmpty(),
                videoDeviceId = constraints.videoDeviceId.orEmpty(),
                width = constraints.width ?: 0,
                height = constraints.height ?: 0,
                frameRate = constraints.frameRate ?: 0.0,
                facingMode = constraints.facingMode.orEmpty(),
                sampleRate = constraints.sampleRate ?: 0,
                channelCount = constraints.channelCount ?: 0,
                onSuccess = { encoded ->
                    if (cont.isActive) {
                        cont.resume(parseEncodedTracks(encoded))
                    }
                },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(MediaCaptureException(errName, msg))
                    }
                }
            )
        }
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        if (!supportsDisplayCapture) {
            throw MediaCaptureException.notSupported("navigator.mediaDevices.getDisplayMedia is unavailable.")
        }
        return suspendCancellableCoroutine { cont ->
            WebMediaCaptureInterop.requestDisplayMedia(
                video = constraints.videoEnabled,
                audio = constraints.audioEnabled,
                width = constraints.width ?: 0,
                height = constraints.height ?: 0,
                frameRate = constraints.frameRate ?: 0.0,
                onSuccess = { encoded ->
                    if (cont.isActive) {
                        cont.resume(parseEncodedTracks(encoded))
                    }
                },
                onError = { errName, msg ->
                    if (cont.isActive) {
                        cont.resumeWithException(MediaCaptureException(errName, msg))
                    }
                }
            )
        }
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        if (listener !in listeners) {
            listeners.add(listener)
        }
        if (!deviceChangeHookInstalled && isSupported) {
            deviceChangeHookInstalled = true
            WebMediaCaptureInterop.installDeviceChangeListener {
                for (cb in listeners.toList()) cb()
            }
        }
        return CallbackDisposable { listeners.remove(listener) }
    }

    override fun dispose() {
        listeners.clear()
    }

    private fun parseEncodedDevices(raw: String): List<MediaDeviceDescriptor> {
        if (raw.isEmpty()) return emptyList()
        return raw.split('\u001E').mapNotNull { row ->
            val parts = row.split('\u001F')
            if (parts.size < 4) return@mapNotNull null
            val kind = MediaDeviceKind.fromW3cName(parts[1]) ?: return@mapNotNull null
            MediaDeviceDescriptor(
                deviceId = parts[0],
                kind = kind,
                label = parts[2].ifBlank { kind.w3cName },
                groupId = parts[3],
                isDefault = parts[0] == "default"
            )
        }
    }

    private fun parseEncodedTracks(raw: String): List<CapturedMediaTrack> {
        if (raw.isEmpty()) return emptyList()
        return raw.split('\u001E').mapNotNull { row ->
            val parts = row.split('\u001F')
            if (parts.size < 9) return@mapNotNull null
            val id = parts[0]
            val kind = CapturedTrackKind.fromW3cName(parts[1]) ?: return@mapNotNull null
            val label = parts[2]
            val deviceId = parts[3]
            val sampleRate = parts[4].toIntOrNull() ?: 48000
            val channelCount = parts[5].toIntOrNull() ?: 1
            val width = parts[6].toIntOrNull() ?: 0
            val height = parts[7].toIntOrNull() ?: 0
            val frameRate = parts[8].toDoubleOrNull() ?: 30.0
            val track = object : CapturedMediaTrack(
                id = id,
                kind = kind,
                label = label,
                deviceId = deviceId,
                sampleRate = sampleRate,
                channelCount = channelCount,
                width = width,
                height = height,
                frameRate = frameRate
            ) {
                override fun stop() {
                    WebMediaCaptureInterop.stopTrack(id)
                    super.stop()
                }
            }
            if (kind == CapturedTrackKind.AUDIO) {
                WebMediaCaptureInterop.startAudioCapturePipeline(
                    trackId = id,
                    sampleRate = sampleRate,
                    channelCount = channelCount
                ) { actualSampleRate, actualChannels, pcm16Samples ->
                    if (track.state == CapturedTrackState.LIVE && pcm16Samples.isNotEmpty()) {
                        track.pushFrame(
                            CapturedMediaFrame(
                                trackId = id,
                                kind = CapturedTrackKind.AUDIO,
                                timestampUs = startMark.elapsedNow().inWholeMicroseconds,
                                pcm16Samples = pcm16Samples,
                                sampleRate = actualSampleRate,
                                channelCount = actualChannels
                            )
                        )
                    }
                }
            }
            track
        }
    }
}
