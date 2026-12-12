package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.runtime.KNodePlatformLock
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.awt.image.BufferedImage
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Line
import javax.sound.sampled.Mixer
import javax.sound.sampled.Port
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.time.TimeSource

/**
 * JVM desktop [MediaCaptureProvider] backed by `javax.sound.sampled.AudioSystem` for real
 * microphone/mixer enumeration & PCM capture and `java.awt.Robot` for non-headless screen capture.
 */
internal class JvmMediaCaptureProvider : MediaCaptureProvider {

    private class NoOpDisposable(private val action: () -> Unit) : Disposable {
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

    internal var headlessOverrideForTests: Boolean? = null
    internal var screenCaptureForTests: ((Rectangle) -> BufferedImage?)? = null
    internal var screenBoundsProviderForTests: (() -> Rectangle)? = null
    internal var mixerInfosProviderForTests: (() -> Array<Mixer.Info>)? = null
    internal var mixerLookupForTests: ((Mixer.Info) -> Mixer)? = null
    internal var defaultSystemLineLookupForTests: ((DataLine.Info) -> TargetDataLine?)? = null

    private fun isHeadlessEnv(): Boolean =
        headlessOverrideForTests ?: GraphicsEnvironment.isHeadless()

    private fun getMixerInfosSafely(): Array<Mixer.Info> =
        mixerInfosProviderForTests?.invoke() ?: AudioSystem.getMixerInfo()

    private fun getMixerSafely(info: Mixer.Info): Mixer =
        mixerLookupForTests?.invoke(info) ?: AudioSystem.getMixer(info)

    override val backendId: String = "jvm-sampled-audio-awt"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean
        get() = !isHeadlessEnv()

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        val out = ArrayList<MediaDeviceDescriptor>()
        val mixerInfos = try {
            getMixerInfosSafely()
        } catch (_: Throwable) {
            emptyArray()
        }
        var inputIdx = 0
        var outputIdx = 0
        for (info in mixerInfos) {
            val mixer = try {
                getMixerSafely(info)
            } catch (_: Throwable) {
                continue
            }
            val hasInput = try {
                mixer.targetLineInfo.any { line ->
                    line is DataLine.Info && TargetDataLine::class.java.isAssignableFrom(line.lineClass) ||
                        line == Port.Info.MICROPHONE ||
                        line == Port.Info.LINE_IN
                }
            } catch (_: Throwable) {
                false
            }
            if (hasInput) {
                val maxCh = resolveMaxChannels(mixer.targetLineInfo)
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = "jvm-audio-in-$inputIdx:${info.name}",
                        kind = MediaDeviceKind.AUDIO_INPUT,
                        label = info.name.ifBlank { "JVM Audio Input #$inputIdx" },
                        groupId = "jvm-mixer-${info.vendor.ifBlank { "default" }}",
                        isDefault = inputIdx == 0,
                        supportedSampleRates = listOf(16000, 22050, 44100, 48000),
                        maxChannelCount = maxCh
                    )
                )
                inputIdx++
            }
            val hasOutput = try {
                mixer.sourceLineInfo.any { line ->
                    line is DataLine.Info && SourceDataLine::class.java.isAssignableFrom(line.lineClass) ||
                        line == Port.Info.SPEAKER ||
                        line == Port.Info.HEADPHONE
                }
            } catch (_: Throwable) {
                false
            }
            if (hasOutput) {
                val maxCh = resolveMaxChannels(mixer.sourceLineInfo)
                out.add(
                    MediaDeviceDescriptor(
                        deviceId = "jvm-audio-out-$outputIdx:${info.name}",
                        kind = MediaDeviceKind.AUDIO_OUTPUT,
                        label = info.name.ifBlank { "JVM Audio Output #$outputIdx" },
                        groupId = "jvm-mixer-${info.vendor.ifBlank { "default" }}",
                        isDefault = outputIdx == 0,
                        supportedSampleRates = listOf(16000, 22050, 44100, 48000),
                        maxChannelCount = maxCh
                    )
                )
                outputIdx++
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
        if (constraints.videoEnabled) {
            for (t in tracks) t.stop()
            throw MediaCaptureException.notFound(
                "No video camera capture device is available on JVM without a native camera bridge."
            )
        }
        if (constraints.audioEnabled) {
            tracks.add(openAudioInputTrack(constraints))
        }
        return tracks
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        if (isHeadlessEnv()) {
            throw MediaCaptureException.notSupported(
                "Display capture is unavailable in a headless JVM environment."
            )
        }
        val customCapture = screenCaptureForTests
        val robot = if (customCapture == null) {
            try {
                Robot()
            } catch (t: Throwable) {
                throw MediaCaptureException.notAllowed(
                    "Display capture via java.awt.Robot was denied or unsupported: ${t.message}",
                    cause = t
                )
            }
        } else {
            null
        }
        val screenBounds = try {
            screenBoundsProviderForTests?.invoke()
                ?: GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .defaultScreenDevice
                    .defaultConfiguration
                    .bounds
        } catch (_: Throwable) {
            val dim = Toolkit.getDefaultToolkit().screenSize
            Rectangle(0, 0, dim.width.coerceAtLeast(1), dim.height.coerceAtLeast(1))
        }
        val targetWidth = (constraints.width ?: screenBounds.width).coerceAtLeast(1)
        val targetHeight = (constraints.height ?: screenBounds.height).coerceAtLeast(1)
        val fps = (constraints.frameRate ?: 30.0).coerceIn(1.0, 120.0)
        val trackId = nextTrackId("jvm-display")

        val videoTrack = CapturedMediaTrack(
            id = trackId,
            kind = CapturedTrackKind.VIDEO,
            label = "JVM Screen (${screenBounds.width}x${screenBounds.height})",
            deviceId = "jvm-screen-0",
            width = targetWidth,
            height = targetHeight,
            frameRate = fps,
            displaySurface = constraints.displaySurface ?: "monitor",
            frameReader = {
                captureRobotScreenFrame(
                    trackId = trackId,
                    robot = robot,
                    bounds = screenBounds,
                    targetWidth = targetWidth,
                    targetHeight = targetHeight
                )
            }
        )
        return listOf(videoTrack)
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        lock.withLock {
            if (listener !in listeners) listeners.add(listener)
        }
        return NoOpDisposable {
            lock.withLock { listeners.remove(listener) }
        }
    }

    override fun dispose() {
        lock.withLock { listeners.clear() }
    }

    private fun openAudioInputTrack(constraints: MediaCaptureConstraints): CapturedMediaTrack {
        val sampleRate = (constraints.sampleRate ?: 44100).coerceIn(8000, 96000)
        val channels = (constraints.channelCount ?: 1).coerceIn(1, 2)
        val format = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
        val lineInfo = DataLine.Info(TargetDataLine::class.java, format)

        val audioInputs = enumerateDevices().filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
        val requestedId = constraints.audioDeviceId?.takeIf { it.isNotBlank() }
        val matchedDescriptor = if (requestedId != null) {
            val found = audioInputs.firstOrNull { it.deviceId == requestedId }
            if (found == null && constraints.audioDeviceIdExact) {
                throw MediaCaptureException.overconstrained(
                    "deviceId",
                    "Requested audio deviceId '$requestedId' was not found."
                )
            }
            found ?: audioInputs.firstOrNull()
        } else {
            audioInputs.firstOrNull()
        }

        val (line, resolvedDescriptor) = openTargetDataLine(lineInfo, matchedDescriptor, audioInputs)
            ?: throw MediaCaptureException.notFound(
                "No openable javax.sound.sampled TargetDataLine microphone device was found."
            )

        try {
            line.open(format)
            line.start()
        } catch (t: Throwable) {
            try {
                line.close()
            } catch (_: Throwable) {
            }
            throw MediaCaptureException.notReadable(
                "Failed to open JVM audio capture line '${resolvedDescriptor.label}': ${t.message}",
                cause = t
            )
        }

        val trackId = nextTrackId("jvm-audio")
        val chunkFrames = (sampleRate / 50).coerceIn(160, 2048)
        val buffer = ByteArray(chunkFrames * channels * 2)

        return CapturedMediaTrack(
            id = trackId,
            kind = CapturedTrackKind.AUDIO,
            label = resolvedDescriptor.label,
            deviceId = resolvedDescriptor.deviceId,
            sampleRate = sampleRate,
            channelCount = channels,
            echoCancellation = constraints.echoCancellation ?: false,
            noiseSuppression = constraints.noiseSuppression ?: false,
            autoGainControl = constraints.autoGainControl ?: false,
            frameReader = {
                val available = line.available()
                val toRead = if (available > 0) minOf(buffer.size, available - (available % (channels * 2))) else 0
                val readBytes = if (toRead > 0) line.read(buffer, 0, toRead) else 0
                val sampleCount = (readBytes / 2).coerceAtLeast(chunkFrames * channels)
                val samples = ShortArray(sampleCount)
                val pairs = readBytes / 2
                for (i in 0 until pairs) {
                    val lo = buffer[i * 2].toInt() and 0xFF
                    val hi = buffer[i * 2 + 1].toInt()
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
            },
            onStopAction = {
                try {
                    line.stop()
                } catch (_: Throwable) {
                }
                try {
                    line.close()
                } catch (_: Throwable) {
                }
            }
        )
    }

    private fun openTargetDataLine(
        lineInfo: DataLine.Info,
        preferred: MediaDeviceDescriptor?,
        allInputs: List<MediaDeviceDescriptor>
    ): Pair<TargetDataLine, MediaDeviceDescriptor>? {
        val mixerInfos = try {
            getMixerInfosSafely()
        } catch (_: Throwable) {
            emptyArray()
        }
        val candidates = ArrayList<MediaDeviceDescriptor>()
        if (preferred != null) candidates.add(preferred)
        for (d in allInputs) {
            if (d.deviceId != preferred?.deviceId) candidates.add(d)
        }
        for (desc in candidates) {
            val mixerName = desc.deviceId.substringAfter(':', desc.label)
            val info = mixerInfos.firstOrNull { it.name == mixerName } ?: continue
            val mixer: Mixer = try {
                getMixerSafely(info)
            } catch (_: Throwable) {
                continue
            }
            if (mixer.isLineSupported(lineInfo)) {
                val line = try {
                    mixer.getLine(lineInfo) as? TargetDataLine
                } catch (_: Throwable) {
                    null
                }
                if (line != null) return line to desc
            }
        }
        return try {
            val customDefault = defaultSystemLineLookupForTests
            val line = if (customDefault != null) {
                customDefault(lineInfo)
            } else if (AudioSystem.isLineSupported(lineInfo)) {
                AudioSystem.getLine(lineInfo) as? TargetDataLine
            } else {
                null
            }
            if (line != null) {
                line to (preferred ?: MediaDeviceDescriptor(
                    deviceId = "jvm-audio-in-default",
                    kind = MediaDeviceKind.AUDIO_INPUT,
                    label = "Default Audio Input",
                    isDefault = true
                ))
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun captureRobotScreenFrame(
        trackId: String,
        robot: Robot?,
        bounds: Rectangle,
        targetWidth: Int,
        targetHeight: Int
    ): CapturedMediaFrame? {
        val img: BufferedImage = try {
            screenCaptureForTests?.invoke(bounds) ?: robot?.createScreenCapture(bounds) ?: return null
        } catch (_: Throwable) {
            return null
        }
        val w = minOf(targetWidth, img.width).coerceAtLeast(1)
        val h = minOf(targetHeight, img.height).coerceAtLeast(1)
        val rgba = ByteArray(w * h * 4)
        var outIdx = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val argb = img.getRGB(x, y)
                rgba[outIdx++] = ((argb ushr 16) and 0xFF).toByte()
                rgba[outIdx++] = ((argb ushr 8) and 0xFF).toByte()
                rgba[outIdx++] = (argb and 0xFF).toByte()
                rgba[outIdx++] = ((argb ushr 24) and 0xFF).toByte()
            }
        }
        return CapturedMediaFrame(
            trackId = trackId,
            kind = CapturedTrackKind.VIDEO,
            timestampUs = startMark.elapsedNow().inWholeMicroseconds,
            width = w,
            height = h,
            rgbaBytes = rgba
        )
    }

    private fun resolveMaxChannels(infos: Array<Line.Info>): Int {
        var maxCh = 1
        for (info in infos) {
            if (info is DataLine.Info) {
                for (fmt in info.formats) {
                    if (fmt.channels > maxCh && fmt.channels <= 8) {
                        maxCh = fmt.channels
                    }
                }
            }
        }
        return maxCh
    }

    private fun queryPermissionIfActive(permission: PermissionId): PermissionStatus {
        val mgr = try {
            GenericUI.activeFactory?.createPermissionManager()
        } catch (_: Throwable) {
            null
        } ?: return PermissionStatus.PROMPT_REQUIRED
        return try {
            mgr.checkPermission(permission)
        } catch (_: Throwable) {
            PermissionStatus.PROMPT_REQUIRED
        } finally {
            try {
                mgr.dispose()
            } catch (_: Throwable) {
            }
        }
    }

    private fun nextTrackId(prefix: String): String = lock.withLock {
        "$prefix-${trackOrdinal++}"
    }
}
