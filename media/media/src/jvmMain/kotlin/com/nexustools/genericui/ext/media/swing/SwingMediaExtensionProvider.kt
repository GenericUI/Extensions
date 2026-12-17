package com.nexustools.genericui.ext.media.swing

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.media.LibVlcCodecSupportProvider
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcDesktopOsKind
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcMediaPlayerSettingsProvider
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.swing.SwingAudioAnalyzerImpl
import com.nexustools.genericui.swing.SwingAudioPlayerImpl
import com.nexustools.genericui.swing.SwingMediaSessionManagerImpl
import com.nexustools.genericui.swing.SwingVideoPlayerImpl
import com.nexustools.genericui.util.WeakReference
import com.sun.jna.Platform
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.AudioDevice
import uk.co.caprica.vlcj.player.base.MediaPlayer

private val catchLogger = NullLogger("genericui:media")

/**
 * Wires JVM/Swing `libvlcj` (`uk.co.caprica.vlcj`) media playback into [MediaExtension].
 */
object SwingMediaExtensionProvider {
    private val registryLock = Any()
    private val videoPlayers = mutableListOf<WeakReference<SwingVideoPlayerImpl>>()
    private val audioPlayers = mutableListOf<WeakReference<SwingAudioPlayerImpl>>()

    private val queryFactoryLock = Any()
    private var queryFactory: MediaPlayerFactory? = null
    private var queryRuntimeProbedAvailability: Boolean? = null

    internal val vlcConfigHandler: VlcBackendConfigHandler = object : VlcBackendConfigHandler {
        override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {
            for (player in snapshotActiveVideoPlayers()) {
                player.applyVlcConfiguration(configuration)
            }
            for (player in snapshotActiveAudioPlayers()) {
                player.applyVlcConfiguration(configuration)
            }
        }

        override fun listAudioOutputModules(): List<VlcAudioOutputModule> {
            val factory = obtainQueryFactory() ?: return emptyList()
            return try {
                factory.audio().audioOutputs().mapNotNull { out ->
                    val name = out.name?.trim().orEmpty()
                    if (name.isEmpty()) {
                        null
                    } else {
                        VlcAudioOutputModule(
                            name = name,
                            description = out.description?.trim()?.takeIf { it.isNotEmpty() } ?: name
                        )
                    }
                }
            } catch (caughtEx1: Throwable) {
                if (caughtEx1 is CancellationException) throw caughtEx1
                if (caughtEx1 is Error) throw caughtEx1
                catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
                emptyList()
            }
        }

        override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> {
            val requested = audioOutputModule.trim()
            val factory = obtainQueryFactory() ?: return emptyList()
            return try {
                val outputs = factory.audio().audioOutputs()
                if (requested.isNotEmpty()) {
                    val matched = outputs.firstOrNull { it.name.equals(requested, ignoreCase = true) }
                        ?: return emptyList()
                    return mapVlcjDevices(matched.devices)
                }
                VlcPlatformCapabilities.resolveDefaultAudioOutputDevices(
                    os = currentDesktopOs(),
                    moduleNames = outputs.mapNotNull { it.name?.trim()?.takeIf { n -> n.isNotEmpty() } },
                    fetchDevices = { moduleName ->
                        val matched = outputs.firstOrNull { it.name.equals(moduleName, ignoreCase = true) }
                        mapVlcjDevices(matched?.devices)
                    }
                )
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
                emptyList()
            }
        }

        override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> =
            VlcPlatformCapabilities.supportedHardwareDecodeModes(currentDesktopOs())

        override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> =
            VlcPlatformCapabilities.supportedVideoRenderers(currentDesktopOs())

        override fun onDetached() {
            releaseQueryFactory()
        }
    }

    private fun currentDesktopOs(): VlcDesktopOsKind = when {
        Platform.isWindows() -> VlcDesktopOsKind.WINDOWS
        Platform.isMac() -> VlcDesktopOsKind.MACOS
        Platform.isLinux() -> VlcDesktopOsKind.LINUX
        else -> VlcDesktopOsKind.OTHER
    }

    private fun mapVlcjDevices(devices: List<AudioDevice>?): List<VlcAudioOutputDevice> {
        if (devices.isNullOrEmpty()) return emptyList()
        return devices.mapNotNull { dev ->
            val id = dev.deviceId?.trim().orEmpty()
            if (id.isEmpty()) {
                null
            } else {
                VlcAudioOutputDevice(
                    deviceId = id,
                    description = dev.longName?.trim()?.takeIf { it.isNotEmpty() } ?: id
                )
            }
        }
    }

    private fun obtainQueryFactory(): MediaPlayerFactory? = synchronized(queryFactoryLock) {
        queryFactory ?: createMediaPlayerFactorySafely(
            listOf("--no-video", "--quiet", "--intf=dummy")
        )?.also { queryFactory = it }
    }

    internal fun isLibVlcRuntimeAvailable(): Boolean = synchronized(queryFactoryLock) {
        if (queryFactory != null) return true
        queryRuntimeProbedAvailability?.let { return it }
        val available = obtainQueryFactory() != null
        queryRuntimeProbedAvailability = available
        available
    }

    private fun releaseQueryFactory() {
        synchronized(queryFactoryLock) {
            val factory = queryFactory
            queryFactory = null
            try { factory?.release() } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
        }
    }

    internal fun createMediaPlayerFactorySafely(args: List<String>): MediaPlayerFactory? {
        return try {
            MediaPlayerFactory(*args.toTypedArray())
        } catch (_: LinkageError) {
            null
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            if (args.isNotEmpty() && t.message == "Failed to get a new native library instance") {
                try { MediaPlayerFactory() } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}"); null }
            } else {
                null
            }
        }
    }

    internal fun applyAudioConfiguration(
        mediaPlayer: MediaPlayer?,
        config: VlcConfiguration,
        previousModule: String,
        previousDeviceId: String,
        forceReapply: Boolean = false
    ): Pair<String, String> {
        val player = mediaPlayer ?: return previousModule to previousDeviceId
        val nextModule = config.audioOutputModule
        val moduleChanged = forceReapply || nextModule != previousModule
        if (moduleChanged) {
            if (nextModule.isNotBlank()) {
                try { player.audio().setOutput(nextModule) } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
            } else if (previousModule.isNotBlank()) {
                try { player.audio().setOutput("any") } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
            }
        }
        val nextDeviceId = config.audioOutputDeviceId
        val deviceChanged = forceReapply || nextDeviceId != previousDeviceId || moduleChanged
        if (deviceChanged) {
            if (nextDeviceId.isNotBlank()) {
                try {
                    player.audio().setOutputDevice(
                        nextModule.ifBlank { null },
                        nextDeviceId
                    )
                } catch (caughtEx7: Throwable) {
                    if (caughtEx7 is CancellationException) throw caughtEx7
                    if (caughtEx7 is Error) throw caughtEx7
                    catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}")
                }
            } else if (previousDeviceId.isNotBlank()) {
                try {
                    player.audio().setOutputDevice(
                        nextModule.ifBlank { null },
                        ""
                    )
                } catch (caughtEx8: Throwable) {
                    if (caughtEx8 is CancellationException) throw caughtEx8
                    if (caughtEx8 is Error) throw caughtEx8
                    catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
                }
            }
        }
        return nextModule to nextDeviceId
    }

    internal fun registerVideoPlayer(player: SwingVideoPlayerImpl) {
        synchronized(registryLock) {
            videoPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
            videoPlayers.add(WeakReference(player))
        }
    }

    internal fun unregisterVideoPlayer(player: SwingVideoPlayerImpl) {
        synchronized(registryLock) {
            videoPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
        }
    }

    internal fun registerAudioPlayer(player: SwingAudioPlayerImpl) {
        synchronized(registryLock) {
            audioPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
            audioPlayers.add(WeakReference(player))
        }
    }

    internal fun unregisterAudioPlayer(player: SwingAudioPlayerImpl) {
        synchronized(registryLock) {
            audioPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
        }
    }

    private fun snapshotActiveVideoPlayers(): List<SwingVideoPlayerImpl> =
        synchronized(registryLock) {
            val active = mutableListOf<SwingVideoPlayerImpl>()
            val iterator = videoPlayers.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next().get()
                if (item == null || item.isDisposed) {
                    iterator.remove()
                } else {
                    active.add(item)
                }
            }
            active
        }

    private fun snapshotActiveAudioPlayers(): List<SwingAudioPlayerImpl> =
        synchronized(registryLock) {
            val active = mutableListOf<SwingAudioPlayerImpl>()
            val iterator = audioPlayers.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next().get()
                if (item == null || item.isDisposed) {
                    iterator.remove()
                } else {
                    active.add(item)
                }
            }
            active
        }

    fun install() {
        MediaExtension.registerProviders(
            videoPlayer = { SwingVideoPlayerImpl() },
            audioPlayer = { SwingAudioPlayerImpl() },
            audioAnalyzer = { fftSize ->
                SwingAudioAnalyzerImpl().also { it.fftSize = fftSize }
            },
            mediaSessionManager = { SwingMediaSessionManagerImpl() },
            vlcConfigHandler = vlcConfigHandler,
            playerSettingsProvider = VlcMediaPlayerSettingsProvider(),
            codecSupportProvider = LibVlcCodecSupportProvider(
                hardwareAccelerationBackend = "libvlcj (${MediaPlayerFactory::class.java.packageName})",
                runtimeAvailabilityProbe = { isLibVlcRuntimeAvailable() }
            )
        )
    }
}
