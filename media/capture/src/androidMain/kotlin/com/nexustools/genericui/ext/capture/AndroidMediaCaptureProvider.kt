package com.nexustools.genericui.ext.capture

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.nexustools.genericui.android.AndroidActivityRegistry
import com.nexustools.genericui.android.AndroidPreferenceStoreImpl
import com.nexustools.genericui.android.AndroidViewHandle
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:capture")

/**
 * Android [MediaCaptureProvider] backed by `android.media.AudioManager`, `android.media.AudioRecord`,
 * `android.hardware.camera2.CameraManager`, and `ContextCompat.checkSelfPermission`.
 */
internal class AndroidMediaCaptureProvider(
    private val contextProvider: () -> Context? = {
        AndroidActivityRegistry.resolveActiveActivity()
            ?: AndroidViewHandle.activeContext?.applicationContext
            ?: AndroidPreferenceStoreImpl.applicationContext
            ?: AndroidViewHandle.activeContext
    }
) : MediaCaptureProvider {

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

    override val backendId: String = "android-audio-camera2"
    override val isSupported: Boolean
        get() = resolveContext() != null
    override val supportsDisplayCapture: Boolean = false

    private fun resolveContext(): Context? = try {
        contextProvider()?.let { it.applicationContext ?: it }
    } catch (caughtEx1: Throwable) {
        if (caughtEx1 is CancellationException) throw caughtEx1
        if (caughtEx1 is Error) throw caughtEx1
        catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        null
    }

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        val ctx = resolveContext() ?: return emptyList()
        val out = ArrayList<MediaDeviceDescriptor>()

        try {
            val audioMgr = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioMgr != null) {
                val inputs = audioMgr.getDevices(AudioManager.GET_DEVICES_INPUTS)
                for ((idx, dev) in inputs.withIndex()) {
                    out.add(
                        MediaDeviceDescriptor(
                            deviceId = "android-audio-in-${dev.id}",
                            kind = MediaDeviceKind.AUDIO_INPUT,
                            label = dev.productName?.toString()?.takeIf { it.isNotBlank() }
                                ?: describeAudioType(dev.type, input = true),
                            groupId = "android-audio",
                            isDefault = idx == 0,
                            supportedSampleRates = dev.sampleRates.toList().ifEmpty { listOf(16000, 44100, 48000) },
                            maxChannelCount = dev.channelCounts.maxOrNull()?.coerceIn(1, 2) ?: 1
                        )
                    )
                }
                val outputs = audioMgr.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                for ((idx, dev) in outputs.withIndex()) {
                    out.add(
                        MediaDeviceDescriptor(
                            deviceId = "android-audio-out-${dev.id}",
                            kind = MediaDeviceKind.AUDIO_OUTPUT,
                            label = dev.productName?.toString()?.takeIf { it.isNotBlank() }
                                ?: describeAudioType(dev.type, input = false),
                            groupId = "android-audio",
                            isDefault = idx == 0,
                            supportedSampleRates = dev.sampleRates.toList().ifEmpty { listOf(44100, 48000) },
                            maxChannelCount = dev.channelCounts.maxOrNull()?.coerceIn(1, 2) ?: 2
                        )
                    )
                }
            }
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }

        try {
            val camMgr = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (camMgr != null) {
                val camIds = camMgr.cameraIdList
                for ((idx, camId) in camIds.withIndex()) {
                    val chars = camMgr.getCameraCharacteristics(camId)
                    val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_FRONT -> "user"
                        CameraCharacteristics.LENS_FACING_BACK -> "environment"
                        else -> null
                    }
                    val label = when (facing) {
                        "user" -> "Front Camera ($camId)"
                        "environment" -> "Back Camera ($camId)"
                        else -> "Android Camera ($camId)"
                    }
                    out.add(
                        MediaDeviceDescriptor(
                            deviceId = "android-cam-$camId",
                            kind = MediaDeviceKind.VIDEO_INPUT,
                            label = label,
                            groupId = "android-camera2",
                            isDefault = idx == 0,
                            facingMode = facing
                        )
                    )
                }
            }
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
        }

        return out
    }

    override fun checkAudioPermission(): PermissionStatus {
        val ctx = resolveContext() ?: return PermissionStatus.PROMPT_REQUIRED
        return checkManifestPermission(ctx, Manifest.permission.RECORD_AUDIO)
    }

    override fun checkVideoPermission(): PermissionStatus {
        val ctx = resolveContext() ?: return PermissionStatus.PROMPT_REQUIRED
        return checkManifestPermission(ctx, Manifest.permission.CAMERA)
    }

    @SuppressLint("MissingPermission")
    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val ctx = resolveContext()
            ?: throw MediaCaptureException.notSupported("Android Context is unavailable for media capture.")

        val devices = enumerateDevices()
        val tracks = ArrayList<CapturedMediaTrack>(2)

        if (constraints.audioEnabled) {
            if (checkAudioPermission() != PermissionStatus.GRANTED) {
                throw MediaCaptureException.notAllowed("Android RECORD_AUDIO permission is not granted.")
            }
            val inputs = devices.filter { it.kind == MediaDeviceKind.AUDIO_INPUT }
            val selected = selectDevice(inputs, constraints.audioDeviceId, constraints.audioDeviceIdExact)
                ?: MediaDeviceDescriptor(
                    deviceId = "android-audio-in-default",
                    kind = MediaDeviceKind.AUDIO_INPUT,
                    label = "Android Microphone",
                    isDefault = true
                )
            val sampleRate = (constraints.sampleRate ?: 44100).coerceIn(8000, 48000)
            val channels = (constraints.channelCount ?: 1).coerceIn(1, 2)
            val channelConfig = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) {
                throw MediaCaptureException.notReadable("Android AudioRecord buffer size query failed ($minBuf).")
            }
            val source = if (constraints.echoCancellation == true) {
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            } else {
                MediaRecorder.AudioSource.MIC
            }
            val recorder = AudioRecord(
                source,
                sampleRate,
                channelConfig,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, sampleRate / 10 * channels * 2)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                throw MediaCaptureException.notReadable("Failed to initialize Android AudioRecord.")
            }
            recorder.startRecording()

            val trackId = nextTrackId("android-audio")
            val frameSamples = (sampleRate / 50).coerceIn(160, 1024) * channels
            tracks.add(
                CapturedMediaTrack(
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
                        val buf = ShortArray(frameSamples)
                        val read = recorder.read(buf, 0, buf.size, AudioRecord.READ_NON_BLOCKING)
                        if (read <= 0) {
                            null
                        } else {
                            val samples = if (read < buf.size) buf.copyOf(read) else buf
                            CapturedMediaFrame(
                                trackId = trackId,
                                kind = CapturedTrackKind.AUDIO,
                                timestampUs = startMark.elapsedNow().inWholeMicroseconds,
                                pcm16Samples = samples,
                                sampleRate = sampleRate,
                                channelCount = channels
                            )
                        }
                    },
                    onStopAction = {
                        try {
                            recorder.stop()
                        } catch (caughtEx4: Throwable) {
                            if (caughtEx4 is CancellationException) throw caughtEx4
                            if (caughtEx4 is Error) throw caughtEx4
                            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
                        }
                        try {
                            recorder.release()
                        } catch (caughtEx5: Throwable) {
                            if (caughtEx5 is CancellationException) throw caughtEx5
                            if (caughtEx5 is Error) throw caughtEx5
                            catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
                        }
                    }
                )
            )
        }

        if (constraints.videoEnabled) {
            if (checkVideoPermission() != PermissionStatus.GRANTED) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notAllowed("Android CAMERA permission is not granted.")
            }
            val cameras = devices.filter { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (cameras.isEmpty()) {
                for (t in tracks) t.stop()
                throw MediaCaptureException.notFound("No Android Camera2 video devices found.")
            }
            val selected = selectCamera(cameras, constraints)
            val trackId = nextTrackId("android-video")
            tracks.add(
                CapturedMediaTrack(
                    id = trackId,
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
            "Android display capture requires an interactive MediaProjection activity consent result."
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

    private fun checkManifestPermission(ctx: Context, perm: String): PermissionStatus = try {
        if (ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.DENIED
        }
    } catch (caughtEx6: Throwable) {
        if (caughtEx6 is CancellationException) throw caughtEx6
        if (caughtEx6 is Error) throw caughtEx6
        catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}")
        PermissionStatus.PROMPT_REQUIRED
    }

    private fun selectDevice(
        candidates: List<MediaDeviceDescriptor>,
        requestedId: String?,
        exact: Boolean
    ): MediaDeviceDescriptor? {
        val req = requestedId?.takeIf { it.isNotBlank() } ?: return candidates.firstOrNull()
        val found = candidates.firstOrNull { it.deviceId == req }
        if (found == null && exact) {
            throw MediaCaptureException.overconstrained("deviceId", "Requested deviceId '$req' was not found.")
        }
        return found ?: candidates.firstOrNull()
    }

    private fun selectCamera(
        cameras: List<MediaDeviceDescriptor>,
        constraints: MediaCaptureConstraints
    ): MediaDeviceDescriptor {
        constraints.videoDeviceId?.takeIf { it.isNotBlank() }?.let { reqId ->
            val found = cameras.firstOrNull { it.deviceId == reqId }
            if (found != null) return found
            if (constraints.videoDeviceIdExact) {
                throw MediaCaptureException.overconstrained("deviceId", "Requested camera '$reqId' was not found.")
            }
        }
        constraints.facingMode?.takeIf { it.isNotBlank() }?.let { facing ->
            val found = cameras.firstOrNull { it.facingMode.equals(facing, ignoreCase = true) }
            if (found != null) return found
            if (constraints.facingModeExact) {
                throw MediaCaptureException.overconstrained("facingMode", "Requested facingMode '$facing' was not found.")
            }
        }
        return cameras.first()
    }

    private fun describeAudioType(type: Int, input: Boolean): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Microphone"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in Speaker"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> if (input) "Wired Headset Mic" else "Wired Headset"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio"
        else -> if (input) "Android Audio Input ($type)" else "Android Audio Output ($type)"
    }

    private fun nextTrackId(prefix: String): String = lock.withLock {
        "$prefix-${trackOrdinal++}"
    }
}
