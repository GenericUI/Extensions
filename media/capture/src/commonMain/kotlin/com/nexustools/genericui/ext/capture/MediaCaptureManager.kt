package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Coordinates media device enumeration, user-media and display-media track capture, device-change
 * notifications, and [MediaRecordingSession] creation.
 *
 * Defaults to the active platform's [MediaCaptureProviderFactory] and supports deterministic
 * provider injection via [setProviderOverride] or constructor [defaultProviderFactory] for KJest
 * test suites.
 */
class MediaCaptureManager(
    private val defaultProviderFactory: () -> MediaCaptureProvider = {
        MediaCaptureProviderFactory.createProvider()
    }
) {
    private class ListenerDisposable(
        private val onDisposeAction: () -> Unit
    ) : Disposable {
        override var isDisposed: Boolean = false
            private set

        override fun dispose() {
            if (isDisposed) return
            isDisposed = true
            onDisposeAction()
        }
    }

    private val lock = KNodePlatformLock()
    private val deviceChangeListeners = ArrayList<() -> Unit>()
    private var providerOverride: MediaCaptureProvider? = null
    private var defaultProvider: MediaCaptureProvider? = null
    private var providerChangeDisposable: Disposable? = null

    val isSupported: Boolean
        get() = try {
            currentProvider().isSupported
        } catch (_: Throwable) {
            false
        }

    val supportsDisplayCapture: Boolean
        get() = try {
            currentProvider().supportsDisplayCapture
        } catch (_: Throwable) {
            false
        }

    fun currentProvider(): MediaCaptureProvider {
        val (resolved, needsHook) = lock.withLock {
            val active = providerOverride ?: defaultProvider
            if (active != null) {
                active to false
            } else {
                val created = defaultProviderFactory()
                defaultProvider = created
                created to true
            }
        }
        if (needsHook) {
            attachProviderDeviceChangeHook(resolved)
        }
        return resolved
    }

    /**
     * Injects a custom [MediaCaptureProvider] (e.g. for deterministic testing), replacing any active
     * provider hook until [resetProviderOverride] or [reset] is called.
     */
    fun setProviderOverride(provider: MediaCaptureProvider?) {
        val oldDisp: Disposable? = lock.withLock {
            val prev = providerChangeDisposable
            providerChangeDisposable = null
            providerOverride = provider
            prev
        }
        try {
            oldDisp?.dispose()
        } catch (_: Throwable) {
        }
        if (provider != null) {
            attachProviderDeviceChangeHook(provider)
        }
    }

    fun resetProviderOverride() {
        setProviderOverride(null)
    }

    fun reset() {
        val (oldDisp, oldDefault) = lock.withLock {
            val d = providerChangeDisposable
            val p = defaultProvider
            providerChangeDisposable = null
            providerOverride = null
            defaultProvider = null
            deviceChangeListeners.clear()
            d to p
        }
        try {
            oldDisp?.dispose()
        } catch (_: Throwable) {
        }
        try {
            oldDefault?.dispose()
        } catch (_: Throwable) {
        }
    }

    private fun attachProviderDeviceChangeHook(provider: MediaCaptureProvider) {
        val hook = provider.addDeviceChangeListener {
            notifyDeviceChange()
        }
        val stale = lock.withLock {
            if (currentProviderUnsafe() === provider) {
                val prev = providerChangeDisposable
                providerChangeDisposable = hook
                prev
            } else {
                hook
            }
        }
        if (stale !== null) {
            try {
                stale.dispose()
            } catch (_: Throwable) {
            }
        }
    }

    private fun currentProviderUnsafe(): MediaCaptureProvider? = providerOverride ?: defaultProvider

    fun enumerateDevices(): List<MediaDeviceDescriptor> =
        currentProvider().enumerateDevices()

    fun checkAudioPermission(): PermissionStatus =
        currentProvider().checkAudioPermission()

    fun checkVideoPermission(): PermissionStatus =
        currentProvider().checkVideoPermission()

    fun getSupportedConstraints(): Set<String> = SUPPORTED_CONSTRAINTS

    suspend fun getUserMedia(
        constraints: MediaCaptureConstraints = MediaCaptureConstraints(audioEnabled = true)
    ): List<CapturedMediaTrack> {
        if (!constraints.audioEnabled && !constraints.videoEnabled) {
            throw MediaCaptureException.notFound(
                "At least one of audio or video constraints must be enabled for getUserMedia."
            )
        }
        val provider = currentProvider()
        if (!provider.isSupported) {
            throw MediaCaptureException.notSupported(
                "Media capture is not supported on backend '${provider.backendId}'."
            )
        }
        if (constraints.audioEnabled) {
            val audioPerm = provider.checkAudioPermission()
            if (audioPerm == PermissionStatus.DENIED || audioPerm == PermissionStatus.PERMANENTLY_DENIED) {
                throw MediaCaptureException.notAllowed(
                    "Microphone capture permission was denied on backend '${provider.backendId}'."
                )
            }
        }
        if (constraints.videoEnabled) {
            val videoPerm = provider.checkVideoPermission()
            if (videoPerm == PermissionStatus.DENIED || videoPerm == PermissionStatus.PERMANENTLY_DENIED) {
                throw MediaCaptureException.notAllowed(
                    "Camera capture permission was denied on backend '${provider.backendId}'."
                )
            }
        }
        return provider.requestUserMedia(constraints.copy(displayMedia = false))
    }

    suspend fun getDisplayMedia(
        constraints: MediaCaptureConstraints = MediaCaptureConstraints(videoEnabled = true, displayMedia = true)
    ): List<CapturedMediaTrack> {
        val provider = currentProvider()
        if (!provider.isSupported || !provider.supportsDisplayCapture) {
            throw MediaCaptureException.notSupported(
                "Display capture is not supported on backend '${provider.backendId}'."
            )
        }
        val effective = if (!constraints.videoEnabled && !constraints.audioEnabled) {
            constraints.copy(videoEnabled = true, displayMedia = true)
        } else {
            constraints.copy(displayMedia = true)
        }
        return provider.requestDisplayMedia(effective)
    }

    fun createRecorder(
        tracks: List<CapturedMediaTrack>,
        options: MediaRecordingOptions = MediaRecordingOptions()
    ): MediaRecordingSession = MediaRecordingSession(tracks = tracks, options = options)

    fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        lock.withLock {
            if (listener !in deviceChangeListeners) {
                deviceChangeListeners.add(listener)
            }
        }
        return ListenerDisposable {
            lock.withLock { deviceChangeListeners.remove(listener) }
        }
    }

    fun notifyDeviceChange() {
        val snapshot = lock.withLock { deviceChangeListeners.toList() }
        for (listener in snapshot) {
            listener()
        }
    }

    fun dispose() {
        reset()
    }

    companion object {
        val shared: MediaCaptureManager = MediaCaptureManager()

        val SUPPORTED_CONSTRAINTS: Set<String> = linkedSetOf(
            "width",
            "height",
            "aspectRatio",
            "frameRate",
            "facingMode",
            "deviceId",
            "groupId",
            "sampleRate",
            "sampleSize",
            "channelCount",
            "echoCancellation",
            "noiseSuppression",
            "autoGainControl",
            "displaySurface"
        )
    }
}
