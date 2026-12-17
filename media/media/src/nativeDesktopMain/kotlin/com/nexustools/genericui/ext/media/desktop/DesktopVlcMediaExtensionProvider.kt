@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.experimental.ExperimentalNativeApi::class
)

package com.nexustools.genericui.ext.media.desktop

import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.system.DesktopMediaSessionManagerNativeImpl
import com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
import com.nexustools.genericui.ext.media.LibVlcCodecSupportProvider
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.libvlc.DesktopLibVlcAudioAnalyzerImpl
import com.nexustools.genericui.ext.media.desktop.libvlc.DesktopLibVlcAudioPlayerImpl
import com.nexustools.genericui.ext.media.desktop.libvlc.DesktopLibVlcVideoPlayerImpl
import com.nexustools.genericui.ext.media.desktop.libvlc.LibVlcBindings
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcDesktopOsKind
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcMediaPlayerSettingsProvider
import com.nexustools.genericui.ext.media.vlc.VlcPlatformCapabilities
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.util.WeakReference
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.COpaquePointer
import kotlin.native.OsFamily
import kotlin.native.Platform

/**
 * Shared desktop media extension provider that wires native `libvlc` ([DesktopLibVlcVideoPlayerImpl],
 * [DesktopLibVlcAudioPlayerImpl], [DesktopLibVlcAudioAnalyzerImpl]) into [MediaExtension] for
 * `:kde`, `:gtk`, `:windows`, and `:macos`.
 */
object DesktopVlcMediaExtensionProvider {
    private val registryLock = KNodePlatformLock()
    private val videoPlayers = mutableListOf<WeakReference<DesktopLibVlcVideoPlayerImpl<*>>>()
    private val audioPlayers = mutableListOf<WeakReference<DesktopLibVlcAudioPlayerImpl>>()

    private val queryInstanceLock = KNodePlatformLock()
    private var queryVlcInstance: COpaquePointer? = null
    private var queryVlcRefCount: Int = 0
    private var queryInstanceReleasePending: Boolean = false
    private var queryInitGeneration: Long = 0L

    private val vlcConfigHandler = object : VlcBackendConfigHandler {
        override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {
            for (player in snapshotActiveVideoPlayers()) {
                player.applyVlcConfiguration(configuration)
            }
            for (player in snapshotActiveAudioPlayers()) {
                player.applyVlcConfiguration(configuration)
            }
        }

        override fun listAudioOutputModules(): List<VlcAudioOutputModule> =
            withQueryVlcInstance { inst ->
                LibVlcBindings.readAudioOutputModules(inst)
            }

        override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> {
            val requested = audioOutputModule.trim()
            return withQueryVlcInstance { inst ->
                if (inst == null) return@withQueryVlcInstance emptyList()
                if (requested.isNotEmpty()) {
                    return@withQueryVlcInstance LibVlcBindings.readAudioOutputDevices(inst, requested)
                }
                val modules = LibVlcBindings.readAudioOutputModules(inst)
                VlcPlatformCapabilities.resolveDefaultAudioOutputDevices(
                    os = currentDesktopOs(),
                    moduleNames = modules.map { it.name },
                    fetchDevices = { moduleName -> LibVlcBindings.readAudioOutputDevices(inst, moduleName) }
                )
            }
        }

        override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> =
            VlcPlatformCapabilities.supportedHardwareDecodeModes(currentDesktopOs())

        override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> =
            VlcPlatformCapabilities.supportedVideoRenderers(currentDesktopOs())

        override fun onDetached() {
            releaseQueryVlcInstance()
        }
    }

    private fun currentDesktopOs(): VlcDesktopOsKind = when (Platform.osFamily) {
        OsFamily.WINDOWS -> VlcDesktopOsKind.WINDOWS
        OsFamily.MACOSX -> VlcDesktopOsKind.MACOS
        OsFamily.LINUX -> VlcDesktopOsKind.LINUX
        else -> VlcDesktopOsKind.OTHER
    }

    private inline fun <T> withRegistryLock(block: () -> T): T =
        registryLock.withLock(block)

    private inline fun <T> withQueryVlcInstance(block: (COpaquePointer?) -> T): T {
        val (existing, initGen) = queryInstanceLock.withLock {
            val current = queryVlcInstance
            if (current != null && !queryInstanceReleasePending) {
                queryVlcRefCount++
                current to queryInitGeneration
            } else {
                null to queryInitGeneration
            }
        }
        var acquired = existing
        if (acquired == null && LibVlcBindings.isAvailable) {
            val created = LibVlcBindings.libvlc_new(listOf("--no-video", "--quiet"))
            var redundantToRelease: COpaquePointer? = null
            if (created != null) {
                acquired = queryInstanceLock.withLock {
                    val current = queryVlcInstance
                    if (current != null && !queryInstanceReleasePending) {
                        redundantToRelease = created
                        queryVlcRefCount++
                        current
                    } else if (queryInitGeneration != initGen) {
                        redundantToRelease = created
                        null
                    } else {
                        queryInstanceReleasePending = false
                        queryVlcInstance = created
                        queryVlcRefCount++
                        created
                    }
                }
                if (redundantToRelease != null) {
                    LibVlcBindings.libvlc_release(redundantToRelease)
                }
            }
        }
        if (acquired == null) {
            return block(null)
        }
        return try {
            block(acquired)
        } finally {
            val toRelease = queryInstanceLock.withLock {
                queryVlcRefCount--
                if (queryVlcRefCount == 0 && queryInstanceReleasePending) {
                    val inst = queryVlcInstance
                    queryVlcInstance = null
                    queryInstanceReleasePending = false
                    inst
                } else {
                    null
                }
            }
            if (toRelease != null) {
                LibVlcBindings.libvlc_release(toRelease)
            }
        }
    }

    private fun releaseQueryVlcInstance() {
        val toRelease = queryInstanceLock.withLock {
            queryInitGeneration++
            val inst = queryVlcInstance
            if (inst == null) {
                null
            } else if (queryVlcRefCount > 0) {
                queryInstanceReleasePending = true
                null
            } else {
                queryVlcInstance = null
                queryInstanceReleasePending = false
                inst
            }
        }
        if (toRelease != null) {
            LibVlcBindings.libvlc_release(toRelease)
        }
    }

    internal fun registerVideoPlayer(player: DesktopLibVlcVideoPlayerImpl<*>) {
        withRegistryLock {
            videoPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
            videoPlayers.add(WeakReference(player))
        }
    }

    internal fun unregisterVideoPlayer(player: DesktopLibVlcVideoPlayerImpl<*>) {
        withRegistryLock {
            videoPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
        }
    }

    internal fun registerAudioPlayer(player: DesktopLibVlcAudioPlayerImpl) {
        withRegistryLock {
            audioPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
            audioPlayers.add(WeakReference(player))
        }
    }

    internal fun unregisterAudioPlayer(player: DesktopLibVlcAudioPlayerImpl) {
        withRegistryLock {
            audioPlayers.removeAll { ref ->
                val item = ref.get()
                item == null || item === player || item.isDisposed
            }
        }
    }

    private fun snapshotActiveVideoPlayers(): List<DesktopLibVlcVideoPlayerImpl<*>> =
        withRegistryLock {
            val active = mutableListOf<DesktopLibVlcVideoPlayerImpl<*>>()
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

    private fun snapshotActiveAudioPlayers(): List<DesktopLibVlcAudioPlayerImpl> =
        withRegistryLock {
            val active = mutableListOf<DesktopLibVlcAudioPlayerImpl>()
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

    fun install(
        platformName: String = "Desktop"
    ) {
        MediaExtension.registerProviders(
            videoPlayer = {
                val widget = SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle?.invoke("libvlc-video")?.handle as? DesktopNativeWidget
                    ?: DesktopNativeWidget(platformName, "libvlc-video")
                DesktopLibVlcVideoPlayerImpl(
                    nativeWidget = widget,
                    platformName = platformName
                )
            },
            audioPlayer = {
                DesktopLibVlcAudioPlayerImpl()
            },
            audioAnalyzer = { fftSize ->
                val widget = SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle?.invoke("libvlc-audio-analyzer")?.handle as? DesktopNativeWidget
                    ?: DesktopNativeWidget(platformName, "libvlc-audio-analyzer")
                DesktopLibVlcAudioAnalyzerImpl(
                    initialFftSize = fftSize,
                    nativeWidget = widget
                )
            },
            mediaSessionManager = {
                DesktopMediaSessionManagerNativeImpl(backendToolkit = platformName)
            },
            vlcConfigHandler = vlcConfigHandler,
            playerSettingsProvider = VlcMediaPlayerSettingsProvider(),
            codecSupportProvider = LibVlcCodecSupportProvider(
                hardwareAccelerationBackend = "libvlc [$platformName]",
                runtimeAvailabilityProbe = { LibVlcBindings.isAvailable }
            )
        )
    }
}
