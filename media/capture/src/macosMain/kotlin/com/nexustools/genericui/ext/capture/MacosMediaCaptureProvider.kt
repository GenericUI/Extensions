@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.capture

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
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
import platform.AppKit.NSScreen
import platform.CoreGraphics.CGDisplayPixelsHigh
import platform.CoreGraphics.CGDisplayPixelsWide
import platform.CoreGraphics.CGMainDisplayID
import platform.posix.RTLD_LAZY
import platform.posix.dlopen
import platform.posix.dlsym
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:capture")

/**
 * macOS (`macosMain`) [MediaCaptureProvider] querying `AVCaptureDevice` for microphone/camera
 * hardware & TCC authorization status, and `NSScreen` / CoreGraphics for display capture metadata.
 */
internal class MacosMediaCaptureProvider : MediaCaptureProvider {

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

    override val backendId: String = "macos-avfoundation-cg"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean
        get() = NSScreen.mainScreen != null || NSScreen.screens.isNotEmpty()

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
                        groupId = "avfoundation-audio",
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
                        groupId = "avfoundation-video",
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
                throw MediaCaptureException.notAllowed("macOS microphone permission is denied or restricted.")
            }
            val audioInputs = devices.filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
            if (audioInputs.isEmpty()) {
                throw MediaCaptureException.notFound("No macOS AVCaptureDevice audio input found.")
            }
            val selected = selectDevice(audioInputs, constraints.audioDeviceId, constraints.audioDeviceIdExact)
            val sr = (constraints.sampleRate ?: 48000).coerceIn(8000, 96000)
            val ch = (constraints.channelCount ?: 1).coerceIn(1, 2)
            val trackId = nextTrackId("macos-audio")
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
                echoCancellation = constraints.echoCancellation ?: false,
                noiseSuppression = constraints.noiseSuppression ?: false,
                autoGainControl = constraints.autoGainControl ?: false,
                onStopAction = { tap.stop() }
            )
            trackRef = audioTrack
            tracks.add(audioTrack)
        }
        if (constraints.videoEnabled) {
            val videoInputs = devices.filter { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (videoInputs.isEmpty()) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notFound("No macOS AVCaptureDevice video camera found.")
            }
            val selected = selectDevice(videoInputs, constraints.videoDeviceId, constraints.videoDeviceIdExact)
            val trackId = nextTrackId("macos-video")
            tracks.add(
                CapturedMediaTrack(
                    id = trackId,
                    kind = CapturedTrackKind.VIDEO,
                    label = selected.label,
                    deviceId = selected.deviceId,
                    width = (constraints.width ?: 1280).coerceAtLeast(1),
                    height = (constraints.height ?: 720).coerceAtLeast(1),
                    frameRate = (constraints.frameRate ?: 30.0).coerceIn(1.0, 120.0),
                    facingMode = selected.facingMode ?: constraints.facingMode
                )
            )
        }
        return tracks
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val mainScreen = NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
        if (mainScreen == null) {
            throw MediaCaptureException.notSupported("No macOS NSScreen display is available.")
        }
        val cgMod = dlopen("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", RTLD_LAZY)
        val preflightSym = if (cgMod != null) dlsym(cgMod, "CGPreflightScreenCaptureAccess") else null
        if (preflightSym != null) {
            val preflightFn: CPointer<CFunction<() -> Boolean>> = preflightSym.reinterpret()
            if (!preflightFn.invoke()) {
                throw MediaCaptureException.notAllowed(
                    "macOS Screen Recording permission has not been granted (CGPreflightScreenCaptureAccess=false)."
                )
            }
        }
        val mainId = CGMainDisplayID()
        val displayW = CGDisplayPixelsWide(mainId).toInt().takeIf { it > 0 }
            ?: mainScreen.frame.useContents { size.width.toInt() }.coerceAtLeast(1)
        val displayH = CGDisplayPixelsHigh(mainId).toInt().takeIf { it > 0 }
            ?: mainScreen.frame.useContents { size.height.toInt() }.coerceAtLeast(1)
        val trackId = nextTrackId("macos-display")
        return listOf(
            CapturedMediaTrack(
                id = trackId,
                kind = CapturedTrackKind.VIDEO,
                label = "macOS Main Display (${displayW}x${displayH})",
                deviceId = "cg-display-${mainId}",
                width = (constraints.width ?: displayW).coerceAtLeast(1),
                height = (constraints.height ?: displayH).coerceAtLeast(1),
                frameRate = (constraints.frameRate ?: 30.0).coerceIn(1.0, 120.0),
                displaySurface = constraints.displaySurface ?: "monitor"
            )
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
