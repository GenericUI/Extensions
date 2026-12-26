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
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.value
import platform.windows.BITMAPINFO
import platform.windows.BITMAPINFOHEADER
import platform.windows.BI_RGB
import platform.windows.BitBlt
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.DIB_RGB_COLORS
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.GetDC
import platform.windows.GetProcAddress
import platform.windows.GetSystemMetrics
import platform.windows.HINSTANCE__
import platform.windows.LoadLibraryA
import platform.windows.ReleaseDC
import platform.windows.SM_CXSCREEN
import platform.windows.SM_CYSCREEN
import platform.windows.SRCCOPY
import platform.windows.SelectObject
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:capture")

/**
 * Windows (`mingwMain`) [MediaCaptureProvider] using WinMM (`winmm.dll`) for audio device
 * enumeration & capture, `avicap32.dll` for video capture driver probing, and Win32 GDI (`BitBlt` /
 * `GetDIBits`) for live desktop screen capture.
 */
internal class MingwMediaCaptureProvider : MediaCaptureProvider {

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

    private var winmmLoaded = false
    private var winmmModule: CPointer<HINSTANCE__>? = null
    private var fnWaveInGetNumDevs: CPointer<CFunction<() -> UInt>>? = null
    private var fnWaveInGetDevCapsW: CPointer<CFunction<(ULong, CPointer<ByteVar>, UInt) -> UInt>>? = null
    private var fnWaveOutGetNumDevs: CPointer<CFunction<() -> UInt>>? = null
    private var fnWaveOutGetDevCapsW: CPointer<CFunction<(ULong, CPointer<ByteVar>, UInt) -> UInt>>? = null
    private var fnWaveInOpen: CPointer<CFunction<(CPointer<COpaquePointerVar>?, UInt, CPointer<ByteVar>, ULong, ULong, UInt) -> UInt>>? = null
    private var fnWaveInPrepareHeader: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, UInt) -> UInt>>? = null
    private var fnWaveInUnprepareHeader: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, UInt) -> UInt>>? = null
    private var fnWaveInAddBuffer: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>, UInt) -> UInt>>? = null
    private var fnWaveInStart: CPointer<CFunction<(COpaquePointer?) -> UInt>>? = null
    private var fnWaveInStop: CPointer<CFunction<(COpaquePointer?) -> UInt>>? = null
    private var fnWaveInReset: CPointer<CFunction<(COpaquePointer?) -> UInt>>? = null
    private var fnWaveInClose: CPointer<CFunction<(COpaquePointer?) -> UInt>>? = null

    private var avicapLoaded = false
    private var fnCapGetDriverDescriptionW: CPointer<CFunction<(UInt, CPointer<UShortVar>, Int, CPointer<UShortVar>, Int) -> Int>>? = null

    override val backendId: String = "windows-winmm-gdi"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean
        get() = GetSystemMetrics(SM_CXSCREEN) > 0 && GetSystemMetrics(SM_CYSCREEN) > 0

    private fun ensureWinmmLoaded() {
        if (winmmLoaded) return
        winmmLoaded = true
        val mod = LoadLibraryA("winmm.dll") ?: return
        winmmModule = mod
        fnWaveInGetNumDevs = GetProcAddress(mod, "waveInGetNumDevs")?.reinterpret()
        fnWaveInGetDevCapsW = GetProcAddress(mod, "waveInGetDevCapsW")?.reinterpret()
        fnWaveOutGetNumDevs = GetProcAddress(mod, "waveOutGetNumDevs")?.reinterpret()
        fnWaveOutGetDevCapsW = GetProcAddress(mod, "waveOutGetDevCapsW")?.reinterpret()
        fnWaveInOpen = GetProcAddress(mod, "waveInOpen")?.reinterpret()
        fnWaveInPrepareHeader = GetProcAddress(mod, "waveInPrepareHeader")?.reinterpret()
        fnWaveInUnprepareHeader = GetProcAddress(mod, "waveInUnprepareHeader")?.reinterpret()
        fnWaveInAddBuffer = GetProcAddress(mod, "waveInAddBuffer")?.reinterpret()
        fnWaveInStart = GetProcAddress(mod, "waveInStart")?.reinterpret()
        fnWaveInStop = GetProcAddress(mod, "waveInStop")?.reinterpret()
        fnWaveInReset = GetProcAddress(mod, "waveInReset")?.reinterpret()
        fnWaveInClose = GetProcAddress(mod, "waveInClose")?.reinterpret()
    }

    private fun ensureAvicapLoaded() {
        if (avicapLoaded) return
        avicapLoaded = true
        val mod = LoadLibraryA("avicap32.dll") ?: return
        fnCapGetDriverDescriptionW = GetProcAddress(mod, "capGetDriverDescriptionW")?.reinterpret()
    }

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        ensureWinmmLoaded()
        ensureAvicapLoaded()
        val out = ArrayList<MediaDeviceDescriptor>()

        val numIn = fnWaveInGetNumDevs?.invoke()?.toInt() ?: 0
        val getInCaps = fnWaveInGetDevCapsW
        if (numIn > 0 && getInCaps != null) {
            memScoped {
                val capsBuf = allocArray<ByteVar>(84)
                for (i in 0 until numIn) {
                    if (getInCaps(i.toULong(), capsBuf, 80u) == 0u) {
                        val namePtr = (capsBuf.reinterpret<UShortVar>()).let { base ->
                            allocArray<UShortVar>(32).also { dst ->
                                for (c in 0 until 32) dst[c] = base[4 + c]
                            }
                        }
                        val label = namePtr.toKStringFromUtf16().ifBlank { "Windows Microphone #$i" }
                        val channels = ((capsBuf[73].toInt() and 0xFF) shl 8) or (capsBuf[72].toInt() and 0xFF)
                        out.add(
                            MediaDeviceDescriptor(
                                deviceId = "winmm-in-$i",
                                kind = MediaDeviceKind.AUDIO_INPUT,
                                label = label,
                                groupId = "winmm-audio",
                                isDefault = i == 0,
                                supportedSampleRates = listOf(16000, 22050, 44100, 48000),
                                maxChannelCount = channels.coerceIn(1, 2)
                            )
                        )
                    }
                }
            }
        }

        val numOut = fnWaveOutGetNumDevs?.invoke()?.toInt() ?: 0
        val getOutCaps = fnWaveOutGetDevCapsW
        if (numOut > 0 && getOutCaps != null) {
            memScoped {
                val capsBuf = allocArray<ByteVar>(88)
                for (i in 0 until numOut) {
                    if (getOutCaps(i.toULong(), capsBuf, 84u) == 0u) {
                        val namePtr = (capsBuf.reinterpret<UShortVar>()).let { base ->
                            allocArray<UShortVar>(32).also { dst ->
                                for (c in 0 until 32) dst[c] = base[4 + c]
                            }
                        }
                        val label = namePtr.toKStringFromUtf16().ifBlank { "Windows Speaker #$i" }
                        out.add(
                            MediaDeviceDescriptor(
                                deviceId = "winmm-out-$i",
                                kind = MediaDeviceKind.AUDIO_OUTPUT,
                                label = label,
                                groupId = "winmm-audio",
                                isDefault = i == 0,
                                supportedSampleRates = listOf(16000, 22050, 44100, 48000),
                                maxChannelCount = 2
                            )
                        )
                    }
                }
            }
        }

        val capDesc = fnCapGetDriverDescriptionW
        if (capDesc != null) {
            memScoped {
                val nameBuf = allocArray<UShortVar>(128)
                val verBuf = allocArray<UShortVar>(128)
                for (idx in 0u until 10u) {
                    if (capDesc(idx, nameBuf, 128, verBuf, 128) != 0) {
                        val label = nameBuf.toKStringFromUtf16().ifBlank { "Windows Camera #$idx" }
                        out.add(
                            MediaDeviceDescriptor(
                                deviceId = "vfw-cam-$idx",
                                kind = MediaDeviceKind.VIDEO_INPUT,
                                label = label,
                                groupId = "windows-video",
                                isDefault = out.none { it.kind == MediaDeviceKind.VIDEO_INPUT }
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    override fun checkAudioPermission(): PermissionStatus =
        queryPermissionIfActive(PermissionId("microphone"))

    override fun checkVideoPermission(): PermissionStatus =
        queryPermissionIfActive(PermissionId("camera"))

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val tracks = ArrayList<CapturedMediaTrack>(2)
        if (constraints.audioEnabled) {
            tracks.add(openWinmmAudioInputTrack(constraints))
        }
        if (constraints.videoEnabled) {
            val videoDevices = enumerateDevices().filter { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (videoDevices.isEmpty()) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notFound(
                    "No Windows video capture camera device was found."
                )
            }
            val selected = resolveVideoDevice(constraints, videoDevices)
            val width = (constraints.width ?: 640).coerceAtLeast(1)
            val height = (constraints.height ?: 480).coerceAtLeast(1)
            val trackId = nextTrackId("win-video")
            tracks.add(
                CapturedMediaTrack(
                    id = trackId,
                    kind = CapturedTrackKind.VIDEO,
                    label = selected.label,
                    deviceId = selected.deviceId,
                    width = width,
                    height = height,
                    frameRate = constraints.frameRate ?: 30.0,
                    facingMode = constraints.facingMode
                )
            )
        }
        return tracks
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val screenW = GetSystemMetrics(SM_CXSCREEN)
        val screenH = GetSystemMetrics(SM_CYSCREEN)
        if (screenW <= 0 || screenH <= 0) {
            throw MediaCaptureException.notSupported(
                "Windows display capture is unavailable (screen dimensions ${screenW}x${screenH})."
            )
        }
        val targetW = (constraints.width ?: screenW).coerceIn(1, screenW)
        val targetH = (constraints.height ?: screenH).coerceIn(1, screenH)
        val trackId = nextTrackId("win-display")
        val videoTrack = CapturedMediaTrack(
            id = trackId,
            kind = CapturedTrackKind.VIDEO,
            label = "Windows Primary Display (${screenW}x${screenH})",
            deviceId = "win-screen-0",
            width = targetW,
            height = targetH,
            frameRate = (constraints.frameRate ?: 30.0).coerceIn(1.0, 120.0),
            displaySurface = constraints.displaySurface ?: "monitor",
            frameReader = {
                captureGdiScreenFrame(trackId, targetW, targetH)
            }
        )
        return listOf(videoTrack)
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

    private fun openWinmmAudioInputTrack(constraints: MediaCaptureConstraints): CapturedMediaTrack {
        ensureWinmmLoaded()
        val inputs = enumerateDevices().filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
        if (inputs.isEmpty()) {
            throw MediaCaptureException.notFound("No Windows audio input microphone device was found.")
        }
        val requestedId = constraints.audioDeviceId?.takeIf { it.isNotBlank() }
        val selected = if (requestedId != null) {
            val match = inputs.firstOrNull { it.deviceId == requestedId }
            if (match == null && constraints.audioDeviceIdExact) {
                throw MediaCaptureException.overconstrained(
                    "deviceId",
                    "Requested audio deviceId '$requestedId' was not found."
                )
            }
            match ?: inputs.first()
        } else {
            inputs.first()
        }

        val devIndex = selected.deviceId.removePrefix("winmm-in-").toUIntOrNull() ?: 0u
        val sampleRate = (constraints.sampleRate ?: 44100).coerceIn(8000, 96000)
        val channels = (constraints.channelCount ?: 1).coerceIn(1, 2)
        val openFn = fnWaveInOpen
            ?: throw MediaCaptureException.notSupported("winmm.dll waveInOpen is unavailable.")

        var waveHandle: COpaquePointer? = null
        memScoped {
            val handleVar = alloc<COpaquePointerVar>()
            val wfx = allocArray<ByteVar>(18)
            val blockAlign = channels * 2
            val avgBytesPerSec = sampleRate * blockAlign
            writeLe16(wfx, 0, 1) // WAVE_FORMAT_PCM
            writeLe16(wfx, 2, channels)
            writeLe32(wfx, 4, sampleRate)
            writeLe32(wfx, 8, avgBytesPerSec)
            writeLe16(wfx, 12, blockAlign)
            writeLe16(wfx, 14, 16)
            writeLe16(wfx, 16, 0)
            val rc = openFn(handleVar.ptr, devIndex, wfx, 0uL, 0uL, 0u)
            if (rc != 0u) {
                throw MediaCaptureException.notReadable(
                    "winmm waveInOpen failed for '${selected.label}' (error=$rc)."
                )
            }
            waveHandle = handleVar.value
        }
        val activeHandle = waveHandle
            ?: throw MediaCaptureException.notReadable("winmm waveInOpen returned a null handle.")

        val trackId = nextTrackId("win-audio")
        val chunkFrames = (sampleRate / 50).coerceIn(160, 1024)
        val bufferBytes = chunkFrames * channels * 2
        val headerSizeBytes = 48
        val bufferCount = 2
        val waveHdrs = Array(bufferCount) { nativeHeap.allocArray<ByteVar>(headerSizeBytes) }
        val pcmBufs = Array(bufferCount) { nativeHeap.allocArray<ByteVar>(bufferBytes) }
        for (slot in 0 until bufferCount) {
            val hdr = waveHdrs[slot]
            for (i in 0 until headerSizeBytes) hdr[i] = 0
            hdr.reinterpret<COpaquePointerVar>().pointed.value = pcmBufs[slot]
            writeLe32(hdr, 8, bufferBytes)
        }

        var preparedCount = 0
        var setupError: UInt = 0u
        for (slot in 0 until bufferCount) {
            val prepRc = fnWaveInPrepareHeader?.invoke(activeHandle, waveHdrs[slot], headerSizeBytes.toUInt()) ?: 1u
            if (prepRc != 0u) {
                setupError = prepRc
                break
            }
            preparedCount++
            val addRc = fnWaveInAddBuffer?.invoke(activeHandle, waveHdrs[slot], headerSizeBytes.toUInt()) ?: 1u
            if (addRc != 0u) {
                setupError = addRc
                break
            }
        }
        if (setupError != 0u) {
            fnWaveInReset?.invoke(activeHandle)
            for (slot in 0 until preparedCount) {
                fnWaveInUnprepareHeader?.invoke(activeHandle, waveHdrs[slot], headerSizeBytes.toUInt())
            }
            fnWaveInClose?.invoke(activeHandle)
            for (slot in 0 until bufferCount) {
                nativeHeap.free(pcmBufs[slot].rawValue)
                nativeHeap.free(waveHdrs[slot].rawValue)
            }
            throw MediaCaptureException.notReadable(
                "winmm failed preparing/adding double-buffered WAVEHDR ring (error=$setupError)."
            )
        }
        fnWaveInStart?.invoke(activeHandle)

        val audioTrackLock = KNodePlatformLock()
        var nextReadSlot = 0
        var stopped = false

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
                audioTrackLock.withLock {
                    if (stopped) return@withLock null
                    val slot = nextReadSlot
                    val hdr = waveHdrs[slot]
                    val pcmBuf = pcmBufs[slot]
                    val flags = readLe32(hdr, 24)
                    if ((flags and 0x1) == 0) {
                        return@withLock null
                    }
                    val recordedBytes = readLe32(hdr, 12).coerceIn(0, bufferBytes)
                    val sampleCount = recordedBytes / 2
                    val frame = if (sampleCount > 0) {
                        val samples = ShortArray(sampleCount)
                        for (i in 0 until sampleCount) {
                            val lo = pcmBuf[i * 2].toInt() and 0xFF
                            val hi = pcmBuf[i * 2 + 1].toInt()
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
                    } else {
                        null
                    }
                    // Clear dwBytesRecorded & WHDR_DONE bit, re-enqueue buffer, and advance double-buffer ring index.
                    writeLe32(hdr, 12, 0)
                    writeLe32(hdr, 24, flags and 0x1.inv())
                    fnWaveInAddBuffer?.invoke(activeHandle, hdr, headerSizeBytes.toUInt())
                    nextReadSlot = (slot + 1) % bufferCount
                    frame
                }
            },
            onStopAction = {
                audioTrackLock.withLock {
                    if (stopped) return@withLock
                    stopped = true
                }
                fnWaveInStop?.invoke(activeHandle)
                fnWaveInReset?.invoke(activeHandle)
                for (slot in 0 until bufferCount) {
                    fnWaveInUnprepareHeader?.invoke(activeHandle, waveHdrs[slot], headerSizeBytes.toUInt())
                }
                fnWaveInClose?.invoke(activeHandle)
                for (slot in 0 until bufferCount) {
                    nativeHeap.free(pcmBufs[slot].rawValue)
                    nativeHeap.free(waveHdrs[slot].rawValue)
                }
            }
        )
    }

    private fun resolveVideoDevice(
        constraints: MediaCaptureConstraints,
        devices: List<MediaDeviceDescriptor>
    ): MediaDeviceDescriptor {
        val reqId = constraints.videoDeviceId?.takeIf { it.isNotBlank() } ?: return devices.first()
        val match = devices.firstOrNull { it.deviceId == reqId }
        if (match == null && constraints.videoDeviceIdExact) {
            throw MediaCaptureException.overconstrained(
                "deviceId",
                "Requested video deviceId '$reqId' was not found."
            )
        }
        return match ?: devices.first()
    }

    private fun captureGdiScreenFrame(
        trackId: String,
        width: Int,
        height: Int
    ): CapturedMediaFrame? = memScoped {
        val screenDc = GetDC(null) ?: return@memScoped null
        val memDc = CreateCompatibleDC(screenDc)
        if (memDc == null) {
            ReleaseDC(null, screenDc)
            return@memScoped null
        }
        val bmi = alloc<BITMAPINFO>()
        bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
        bmi.bmiHeader.biWidth = width
        bmi.bmiHeader.biHeight = -height
        bmi.bmiHeader.biPlanes = 1u
        bmi.bmiHeader.biBitCount = 32u
        bmi.bmiHeader.biCompression = BI_RGB.toUInt()

        val bitsPtrVar = alloc<CPointerVar<ByteVar>>()
        val hBitmap = CreateDIBSection(
            screenDc,
            bmi.ptr,
            DIB_RGB_COLORS.toUInt(),
            bitsPtrVar.ptr.reinterpret(),
            null,
            0u
        )
        if (hBitmap == null) {
            DeleteDC(memDc)
            ReleaseDC(null, screenDc)
            return@memScoped null
        }
        val oldObj = SelectObject(memDc, hBitmap)
        try {
            val bltOk = BitBlt(memDc, 0, 0, width, height, screenDc, 0, 0, SRCCOPY)
            if (bltOk == 0) return@memScoped null
            val bgraBuf = bitsPtrVar.value ?: return@memScoped null
            val rgba = ByteArray(width * height * 4)
            val pixelCount = width * height
            for (i in 0 until pixelCount) {
                val off = i * 4
                rgba[off] = bgraBuf[off + 2]
                rgba[off + 1] = bgraBuf[off + 1]
                rgba[off + 2] = bgraBuf[off]
                rgba[off + 3] = 0xFF.toByte()
            }
            CapturedMediaFrame(
                trackId = trackId,
                kind = CapturedTrackKind.VIDEO,
                timestampUs = startMark.elapsedNow().inWholeMicroseconds,
                width = width,
                height = height,
                rgbaBytes = rgba
            )
        } finally {
            if (oldObj != null) SelectObject(memDc, oldObj)
            DeleteObject(hBitmap)
            DeleteDC(memDc)
            ReleaseDC(null, screenDc)
        }
    }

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

    private fun writeLe16(buf: CPointer<ByteVar>, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeLe32(buf: CPointer<ByteVar>, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun readLe32(buf: CPointer<ByteVar>, offset: Int): Int {
        val b0 = buf[offset].toInt() and 0xFF
        val b1 = buf[offset + 1].toInt() and 0xFF
        val b2 = buf[offset + 2].toInt() and 0xFF
        val b3 = buf[offset + 3].toInt() and 0xFF
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private fun nextTrackId(prefix: String): String = lock.withLock {
        "$prefix-${trackOrdinal++}"
    }
}
