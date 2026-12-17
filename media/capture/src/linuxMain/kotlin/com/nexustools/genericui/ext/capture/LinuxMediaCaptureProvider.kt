@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.capture

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.F_OK
import platform.posix.O_NONBLOCK
import platform.posix.O_RDONLY
import platform.posix.RTLD_LAZY
import platform.posix.access
import platform.posix.close
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.getenv
import platform.posix.ioctl
import platform.posix.open
import platform.posix.read
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:capture")

/**
 * Linux (`linuxMain`) [MediaCaptureProvider] probing `/dev/video*` via V4L2 `VIDIOC_QUERYCAP`
 * and `/sys/class/video4linux/`, parsing `/proc/asound/pcm` + `/proc/asound/cards` for ALSA
 * capture/playback devices, capturing PCM via `libasound.so.2`, and checking X11/Wayland
 * availability (`DISPLAY` / `libX11.so.6`) for display capture.
 */
internal class LinuxMediaCaptureProvider : MediaCaptureProvider {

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

    private var alsaLoaded = false
    private var fnSndPcmOpen: CPointer<CFunction<(CPointer<COpaquePointerVar>?, CPointer<ByteVar>, Int, Int) -> Int>>? = null
    private var fnSndPcmSetParams: CPointer<CFunction<(COpaquePointer?, Int, Int, UInt, UInt, Int, UInt) -> Int>>? = null
    private var fnSndPcmReadi: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, ULong) -> Long>>? = null
    private var fnSndPcmClose: CPointer<CFunction<(COpaquePointer?) -> Int>>? = null

    private var x11Loaded = false
    private var fnXOpenDisplay: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>? = null
    private var fnXCloseDisplay: CPointer<CFunction<(COpaquePointer?) -> Int>>? = null
    private var fnXDefaultScreen: CPointer<CFunction<(COpaquePointer?) -> Int>>? = null
    private var fnXRootWindow: CPointer<CFunction<(COpaquePointer?, Int) -> ULong>>? = null
    private var fnXDisplayWidth: CPointer<CFunction<(COpaquePointer?, Int) -> Int>>? = null
    private var fnXDisplayHeight: CPointer<CFunction<(COpaquePointer?, Int) -> Int>>? = null

    override val backendId: String = "linux-v4l2-alsa-x11"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean
        get() = !envVar("DISPLAY").isNullOrBlank() || !envVar("WAYLAND_DISPLAY").isNullOrBlank()

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        val devices = ArrayList<MediaDeviceDescriptor>()
        probeV4l2Devices(devices)
        probeProcAsoundDevices(devices)
        return devices
    }

    override fun checkAudioPermission(): PermissionStatus =
        queryPermissionIfActive(PermissionId("microphone"))

    override fun checkVideoPermission(): PermissionStatus =
        queryPermissionIfActive(PermissionId("camera"))

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val tracks = ArrayList<CapturedMediaTrack>(2)
        if (constraints.audioEnabled) {
            tracks.add(openAlsaCaptureTrack(constraints))
        }
        if (constraints.videoEnabled) {
            val videoDevices = enumerateDevices().filter { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (videoDevices.isEmpty()) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notFound(
                    "No V4L2 video capture device found under /dev/video*."
                )
            }
            val selected = resolveMatchingDevice(
                requestedId = constraints.videoDeviceId,
                exact = constraints.videoDeviceIdExact,
                candidates = videoDevices,
                constraintName = "deviceId"
            )
            val devPath = selected.deviceId
            val fd = open(devPath, O_RDONLY or O_NONBLOCK)
            if (fd < 0) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notReadable(
                    "Failed to open V4L2 device '$devPath' (${selected.label})."
                )
            }
            val width = (constraints.width ?: 640).coerceAtLeast(1)
            val height = (constraints.height ?: 480).coerceAtLeast(1)
            val fps = (constraints.frameRate ?: 30.0).coerceIn(1.0, 120.0)
            val trackId = nextTrackId("linux-video")
            tracks.add(
                CapturedMediaTrack(
                    id = trackId,
                    kind = CapturedTrackKind.VIDEO,
                    label = selected.label,
                    deviceId = devPath,
                    width = width,
                    height = height,
                    frameRate = fps,
                    onStopAction = { close(fd) }
                )
            )
        }
        return tracks
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val displayEnv = envVar("DISPLAY")
        val waylandEnv = envVar("WAYLAND_DISPLAY")
        if (displayEnv.isNullOrBlank() && waylandEnv.isNullOrBlank()) {
            throw MediaCaptureException.notSupported(
                "Linux display capture is unavailable without DISPLAY or WAYLAND_DISPLAY."
            )
        }
        ensureX11Loaded()
        val xOpen = fnXOpenDisplay
        if (displayEnv.isNullOrBlank() || xOpen == null) {
            throw MediaCaptureException.notSupported(
                "X11 display capture (libX11.so.6) is unavailable in this environment."
            )
        }
        val dpy = memScoped { xOpen(displayEnv.cstr.ptr) }
            ?: throw MediaCaptureException.notReadable(
                "XOpenDisplay('$displayEnv') failed to connect to X11 server."
            )
        val scr = fnXDefaultScreen?.invoke(dpy) ?: 0
        val screenW = (fnXDisplayWidth?.invoke(dpy, scr) ?: 1920).coerceAtLeast(1)
        val screenH = (fnXDisplayHeight?.invoke(dpy, scr) ?: 1080).coerceAtLeast(1)
        val targetW = (constraints.width ?: screenW).coerceAtLeast(1)
        val targetH = (constraints.height ?: screenH).coerceAtLeast(1)
        val trackId = nextTrackId("linux-display")

        val track = CapturedMediaTrack(
            id = trackId,
            kind = CapturedTrackKind.VIDEO,
            label = "Linux Display ($displayEnv ${screenW}x${screenH})",
            deviceId = "x11-display-$scr",
            width = targetW,
            height = targetH,
            frameRate = (constraints.frameRate ?: 30.0).coerceIn(1.0, 120.0),
            displaySurface = constraints.displaySurface ?: "monitor",
            onStopAction = { fnXCloseDisplay?.invoke(dpy) }
        )
        return listOf(track)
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

    private fun probeV4l2Devices(out: MutableList<MediaDeviceDescriptor>) {
        // VIDIOC_QUERYCAP = _IOR('V', 0, struct v4l2_capability[104])
        val vidiocQueryCap = ((2uL shl 30) or (104uL shl 16) or ('V'.code.toULong() shl 8) or 0uL)
        val v4l2CapVideoCapture = 0x00000001u
        val v4l2CapVideoCaptureMplane = 0x00001000u
        val v4l2CapDeviceCaps = 0x80000000u

        for (index in 0 until 16) {
            val devPath = "/dev/video$index"
            if (access(devPath, F_OK) != 0) continue

            val sysfsName = readSmallTextFile("/sys/class/video4linux/video$index/name")?.trim()
            val fd = open(devPath, O_RDONLY or O_NONBLOCK)
            var label = sysfsName?.takeIf { it.isNotBlank() } ?: "V4L2 Video Device #$index"
            var isCaptureCapable = true

            if (fd >= 0) {
                memScoped {
                    val capBuf = allocArray<ByteVar>(104)
                    for (k in 0 until 104) capBuf[k] = 0
                    if (ioctl(fd, vidiocQueryCap, capBuf) == 0) {
                        val card = readNullTerminatedAscii(capBuf, offset = 16, maxLen = 32)
                        if (card.isNotBlank()) label = card
                        val caps = readLeUInt32(capBuf, 84)
                        val devCaps = readLeUInt32(capBuf, 88)
                        val effectiveCaps = if ((caps and v4l2CapDeviceCaps) != 0u) devCaps else caps
                        isCaptureCapable = ((effectiveCaps and v4l2CapVideoCapture) != 0u) ||
                            ((effectiveCaps and v4l2CapVideoCaptureMplane) != 0u)
                    }
                }
                close(fd)
            }

            if (isCaptureCapable) {
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = devPath,
                        kind = MediaDeviceKind.VIDEO_INPUT,
                        label = label,
                        groupId = "v4l2-video",
                        isDefault = out.none { it.kind == MediaDeviceKind.VIDEO_INPUT }
                    )
                )
            }
        }
    }

    private fun probeProcAsoundDevices(out: MutableList<MediaDeviceDescriptor>) {
        val pcmText = readSmallTextFile("/proc/asound/pcm") ?: return
        val cardNames = parseAlsaCardNames(readSmallTextFile("/proc/asound/cards"))
        for (rawLine in pcmText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val idPart = line.substring(0, colonIdx).trim()
            val dashIdx = idPart.indexOf('-')
            if (dashIdx <= 0) continue
            val card = idPart.substring(0, dashIdx).toIntOrNull() ?: continue
            val dev = idPart.substring(dashIdx + 1).toIntOrNull() ?: continue
            val segments = line.substring(colonIdx + 1).split(':').map { it.trim() }
            val streamName = segments.firstOrNull()?.takeIf { it.isNotBlank() } ?: "ALSA PCM $card:$dev"
            val cardLabel = cardNames[card]
            val fullLabel = if (cardLabel != null) "$cardLabel — $streamName" else streamName
            val flagsSegment = segments.drop(1).joinToString(" ").lowercase()

            if ("capture" in flagsSegment) {
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = "hw:$card,$dev",
                        kind = MediaDeviceKind.AUDIO_INPUT,
                        label = fullLabel,
                        groupId = "alsa-card-$card",
                        isDefault = out.none { it.kind == MediaDeviceKind.AUDIO_INPUT },
                        supportedSampleRates = listOf(16000, 44100, 48000),
                        maxChannelCount = 2
                    )
                )
            }
            if ("playback" in flagsSegment) {
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = "alsa-out:hw:$card,$dev",
                        kind = MediaDeviceKind.AUDIO_OUTPUT,
                        label = fullLabel,
                        groupId = "alsa-card-$card",
                        isDefault = out.none { it.kind == MediaDeviceKind.AUDIO_OUTPUT },
                        supportedSampleRates = listOf(16000, 44100, 48000),
                        maxChannelCount = 2
                    )
                )
            }
        }
    }

    private fun parseAlsaCardNames(cardsText: String?): Map<Int, String> {
        if (cardsText.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<Int, String>()
        for (line in cardsText.lineSequence()) {
            val trimmed = line.trim()
            val bracketIdx = trimmed.indexOf('[')
            if (bracketIdx <= 0) continue
            val cardNum = trimmed.substring(0, bracketIdx).trim().toIntOrNull() ?: continue
            val afterColon = trimmed.substringAfter(" - ", "").trim()
            if (afterColon.isNotEmpty()) {
                result[cardNum] = afterColon
            }
        }
        return result
    }

    private fun openAlsaCaptureTrack(constraints: MediaCaptureConstraints): CapturedMediaTrack {
        val inputs = enumerateDevices().filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
        if (inputs.isEmpty()) {
            throw MediaCaptureException.notFound("No ALSA audio capture devices found in /proc/asound/pcm.")
        }
        val selected = resolveMatchingDevice(
            requestedId = constraints.audioDeviceId,
            exact = constraints.audioDeviceIdExact,
            candidates = inputs,
            constraintName = "deviceId"
        )
        ensureAlsaLoaded()
        val pcmOpen = fnSndPcmOpen
            ?: throw MediaCaptureException.notSupported("ALSA library libasound.so.2 is unavailable.")

        val sampleRate = (constraints.sampleRate ?: 44100).coerceIn(8000, 96000)
        val channels = (constraints.channelCount ?: 1).coerceIn(1, 2)

        val pcmHandle: COpaquePointer? = memScoped {
            val handleVar = alloc<COpaquePointerVar>()
            // SND_PCM_STREAM_CAPTURE = 1, SND_PCM_NONBLOCK = 1
            val rc = pcmOpen(handleVar.ptr, selected.deviceId.cstr.ptr, 1, 1)
            if (rc < 0) {
                throw MediaCaptureException.notReadable(
                    "ALSA snd_pcm_open('${selected.deviceId}') failed (err=$rc)."
                )
            }
            val handle = handleVar.value
            // SND_PCM_FORMAT_S16_LE = 2, SND_PCM_ACCESS_RW_INTERLEAVED = 3
            val setRc = fnSndPcmSetParams?.invoke(
                handle,
                2,
                3,
                channels.toUInt(),
                sampleRate.toUInt(),
                1,
                100_000u
            ) ?: -1
            if (setRc < 0) {
                fnSndPcmClose?.invoke(handle)
                throw MediaCaptureException.notReadable(
                    "ALSA snd_pcm_set_params('${selected.deviceId}') failed (err=$setRc)."
                )
            }
            handle
        }

        val trackId = nextTrackId("linux-audio")
        val frameCount = (sampleRate / 50).coerceIn(160, 1024)
        return CapturedMediaTrack(
            id = trackId,
            kind = CapturedTrackKind.AUDIO,
            label = selected.label,
            deviceId = selected.deviceId,
            sampleRate = sampleRate,
            channelCount = channels,
            echoCancellation = constraints.echoCancellation ?: false,
            noiseSuppression = constraints.noiseSuppression ?: false,
            autoGainControl = constraints.autoGainControl ?: false,
            frameReader = {
                readAlsaPcmFrame(pcmHandle, trackId, frameCount, sampleRate, channels)
            },
            onStopAction = {
                fnSndPcmClose?.invoke(pcmHandle)
            }
        )
    }

    private fun readAlsaPcmFrame(
        pcmHandle: COpaquePointer?,
        trackId: String,
        frameCount: Int,
        sampleRate: Int,
        channels: Int
    ): CapturedMediaFrame? {
        val readFn = fnSndPcmReadi ?: return null
        if (pcmHandle == null) return null
        return memScoped {
            val buf = allocArray<ByteVar>(frameCount * channels * 2)
            val framesRead = readFn(pcmHandle, buf, frameCount.toULong()).toInt()
            if (framesRead <= 0) return@memScoped null
            val sampleCount = framesRead * channels
            val samples = ShortArray(sampleCount)
            for (i in 0 until sampleCount) {
                val lo = buf[i * 2].toInt() and 0xFF
                val hi = buf[i * 2 + 1].toInt()
                samples[i] = ((hi shl 8) or lo).toShort()
            }
            CapturedMediaFrame(
                trackId = trackId,
                kind = CapturedTrackKind.AUDIO,
                timestampUs = startMark.elapsedNow().inWholeMicroseconds,
                pcm16Samples = samples,
                sampleRate = sampleRate,
                channelCount = channels
            )
        }
    }

    private fun ensureAlsaLoaded() {
        if (alsaLoaded) return
        alsaLoaded = true
        val mod = dlopen("libasound.so.2", RTLD_LAZY) ?: dlopen("libasound.so", RTLD_LAZY) ?: return
        fnSndPcmOpen = dlsym(mod, "snd_pcm_open")?.reinterpret()
        fnSndPcmSetParams = dlsym(mod, "snd_pcm_set_params")?.reinterpret()
        fnSndPcmReadi = dlsym(mod, "snd_pcm_readi")?.reinterpret()
        fnSndPcmClose = dlsym(mod, "snd_pcm_close")?.reinterpret()
    }

    private fun ensureX11Loaded() {
        if (x11Loaded) return
        x11Loaded = true
        val mod = dlopen("libX11.so.6", RTLD_LAZY) ?: dlopen("libX11.so", RTLD_LAZY) ?: return
        fnXOpenDisplay = dlsym(mod, "XOpenDisplay")?.reinterpret()
        fnXCloseDisplay = dlsym(mod, "XCloseDisplay")?.reinterpret()
        fnXDefaultScreen = dlsym(mod, "XDefaultScreen")?.reinterpret()
        fnXRootWindow = dlsym(mod, "XRootWindow")?.reinterpret()
        fnXDisplayWidth = dlsym(mod, "XDisplayWidth")?.reinterpret()
        fnXDisplayHeight = dlsym(mod, "XDisplayHeight")?.reinterpret()
    }

    private fun resolveMatchingDevice(
        requestedId: String?,
        exact: Boolean,
        candidates: List<MediaDeviceDescriptor>,
        constraintName: String
    ): MediaDeviceDescriptor {
        val req = requestedId?.takeIf { it.isNotBlank() } ?: return candidates.first()
        val match = candidates.firstOrNull { it.deviceId == req }
        if (match == null && exact) {
            throw MediaCaptureException.overconstrained(
                constraintName,
                "Requested $constraintName '$req' was not found."
            )
        }
        return match ?: candidates.first()
    }

    private fun readSmallTextFile(path: String): String? {
        val fd = open(path, O_RDONLY)
        if (fd < 0) return null
        return try {
            val sb = StringBuilder()
            memScoped {
                val buf = allocArray<ByteVar>(1024)
                while (true) {
                    val n = read(fd, buf, 1023uL).toInt()
                    if (n <= 0) break
                    buf[n] = 0
                    sb.append(buf.toKString())
                    if (sb.length > 65_536) break
                }
            }
            sb.toString()
        } finally {
            close(fd)
        }
    }

    private fun readNullTerminatedAscii(buf: CPointer<ByteVar>, offset: Int, maxLen: Int): String {
        val bytes = ByteArray(maxLen)
        var len = 0
        while (len < maxLen) {
            val b = buf[offset + len]
            if (b.toInt() == 0) break
            bytes[len++] = b
        }
        return bytes.decodeToString(0, len).trim()
    }

    private fun readLeUInt32(buf: CPointer<ByteVar>, offset: Int): UInt =
        ((buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)).toUInt()

    private fun envVar(name: String): String? = getenv(name)?.toKString()

    private fun queryPermissionIfActive(permission: PermissionId): PermissionStatus {
        val mgr = try {
            GenericUI.activeFactory?.createPermissionManager()
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            null
        } ?: return PermissionStatus.PROMPT_REQUIRED
        return try {
            mgr.checkPermission(permission)
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            PermissionStatus.PROMPT_REQUIRED
        } finally {
            try {
                mgr.dispose()
            } catch (caughtEx3: Throwable) {
                if (caughtEx3 is CancellationException) throw caughtEx3
                if (caughtEx3 is Error) throw caughtEx3
                catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            }
        }
    }

    private fun nextTrackId(prefix: String): String = lock.withLock {
        "$prefix-${trackOrdinal++}"
    }
}
