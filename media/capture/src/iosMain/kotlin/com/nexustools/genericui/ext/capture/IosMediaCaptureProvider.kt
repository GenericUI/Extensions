package com.nexustools.genericui.ext.capture

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.runtime.KNodePlatformLock
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.position
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:capture")

/**
 * iOS (`iosMain`) [MediaCaptureProvider] backed by `AVCaptureDevice` for microphone/camera
 * enumeration and TCC authorization checks.
 */
internal class IosMediaCaptureProvider : MediaCaptureProvider {

    private class CallbackDisposable(private val action: () -> Unit) : Disposable {
        override var isDisposed: Boolean = false
            private set

        override fun dispose() {
            if (isDisposed) return
            isDisposed = true
            action()
        }
    }

    private val lock = KNodePlatformLock()
    private val listeners = ArrayList<() -> Unit>()
    private val startMark = TimeSource.Monotonic.markNow()
    private var trackOrdinal: Long = 1L

    override val backendId: String = "ios-avfoundation"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = false

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        val out = ArrayList<MediaDeviceDescriptor>()
        try {
            val audioDevices = AVCaptureDevice.devicesWithMediaType(AVMediaTypeAudio)
            for ((idx, item) in audioDevices.withIndex()) {
                val dev = item as? AVCaptureDevice ?: continue
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = dev.uniqueID,
                        kind = MediaDeviceKind.AUDIO_INPUT,
                        label = dev.localizedName,
                        groupId = "ios-audio",
                        isDefault = idx == 0,
                        supportedSampleRates = listOf(44100, 48000),
                        maxChannelCount = 2
                    )
                )
            }
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
        try {
            val videoDevices = AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo)
            for ((idx, item) in videoDevices.withIndex()) {
                val dev = item as? AVCaptureDevice ?: continue
                val facing = when (dev.position()) {
                    AVCaptureDevicePositionFront -> "user"
                    AVCaptureDevicePositionBack -> "environment"
                    else -> null
                }
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = dev.uniqueID,
                        kind = MediaDeviceKind.VIDEO_INPUT,
                        label = dev.localizedName,
                        groupId = "ios-video",
                        isDefault = idx == 0,
                        facingMode = facing
                    )
                )
            }
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
        return out
    }

    override fun checkAudioPermission(): PermissionStatus =
        mapAvStatus(
            try {
                AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeAudio)
            } catch (caughtEx3: Throwable) {
                if (caughtEx3 is CancellationException) throw caughtEx3
                if (caughtEx3 is Error) throw caughtEx3
                catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
                AVAuthorizationStatusNotDetermined
            }
        )

    override fun checkVideoPermission(): PermissionStatus =
        mapAvStatus(
            try {
                AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
            } catch (caughtEx4: Throwable) {
                if (caughtEx4 is CancellationException) throw caughtEx4
                if (caughtEx4 is Error) throw caughtEx4
                catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
                AVAuthorizationStatusNotDetermined
            }
        )

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val devices = enumerateDevices()
        val tracks = ArrayList<CapturedMediaTrack>(2)
        if (constraints.audioEnabled) {
            val audioPerm = checkAudioPermission()
            if (audioPerm == PermissionStatus.DENIED || audioPerm == PermissionStatus.PERMANENTLY_DENIED) {
                throw MediaCaptureException.notAllowed("iOS microphone permission is denied or restricted.")
            }
            val audioInputs = devices.filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
            if (audioInputs.isEmpty()) {
                throw MediaCaptureException.notFound("No iOS AVCaptureDevice audio input found.")
            }
            val selected = selectDevice(audioInputs, constraints.audioDeviceId, constraints.audioDeviceIdExact)
            val sr = (constraints.sampleRate ?: 48000).coerceIn(8000, 96000)
            val ch = (constraints.channelCount ?: 1).coerceIn(1, 2)
            val trackId = nextTrackId("ios-audio")
            var trackRef: CapturedMediaTrack? = null
            val tap = AppleAudioCaptureTap.start(
                trackId = trackId,
                targetSampleRate = sr,
                targetChannels = ch,
                startMark = startMark,
                onFrame = { frame ->
                    trackRef?.pushFrame(frame)
                }
            )
            val audioTrack = CapturedMediaTrack(
                id = trackId,
                kind = CapturedTrackKind.AUDIO,
                label = selected.label,
                deviceId = selected.deviceId,
                sampleRate = sr,
                channelCount = ch,
                echoCancellation = constraints.echoCancellation ?: true,
                noiseSuppression = constraints.noiseSuppression ?: true,
                autoGainControl = constraints.autoGainControl ?: true,
                onStopAction = { tap.stop() }
            )
            trackRef = audioTrack
            tracks.add(audioTrack)
        }
        if (constraints.videoEnabled) {
            val videoInputs = devices.filter { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (videoInputs.isEmpty()) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notFound("No iOS AVCaptureDevice camera found.")
            }
            val selected = selectDevice(videoInputs, constraints.videoDeviceId, constraints.videoDeviceIdExact)
            tracks.add(
                CapturedMediaTrack(
                    id = nextTrackId("ios-video"),
                    kind = CapturedTrackKind.VIDEO,
                    label = selected.label,
                    deviceId = selected.deviceId,
                    width = (constraints.width ?: 1280).coerceAtLeast(1),
                    height = (constraints.height ?: 720).coerceAtLeast(1),
                    frameRate = (constraints.frameRate ?: 30.0).coerceIn(1.0, 60.0),
                    facingMode = selected.facingMode ?: constraints.facingMode
                )
            )
        }
        return tracks
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        throw MediaCaptureException.notSupported(
            "Display capture via getDisplayMedia is not supported on iOS without ReplayKit."
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        lock.withLock {
            if (listener !in listeners) listeners.add(listener)
        }
        return CallbackDisposable {
            lock.withLock { listeners.remove(listener) }
        }
    }

    override fun dispose() {
        lock.withLock { listeners.clear() }
    }

    private fun selectDevice(
        candidates: List<MediaDeviceDescriptor>,
        requestedId: String?,
        exact: Boolean
    ): MediaDeviceDescriptor {
        val req = requestedId?.takeIf { it.isNotBlank() } ?: return candidates.first()
        val found = candidates.firstOrNull { it.deviceId == req }
        if (found == null && exact) {
            throw MediaCaptureException.overconstrained("deviceId", "Requested deviceId '$req' was not found.")
        }
        return found ?: candidates.first()
    }

    private fun mapAvStatus(status: Long): PermissionStatus = when (status) {
        AVAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
        AVAuthorizationStatusDenied -> PermissionStatus.DENIED
        AVAuthorizationStatusRestricted -> PermissionStatus.PERMANENTLY_DENIED
        AVAuthorizationStatusNotDetermined -> PermissionStatus.PROMPT_REQUIRED
        else -> PermissionStatus.PROMPT_REQUIRED
    }

    private fun nextTrackId(prefix: String): String = lock.withLock {
        "$prefix-${trackOrdinal++}"
    }
}
