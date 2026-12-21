package com.nexustools.genericui.ext.media.vlc

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.swing.SwingVideoPlayerImpl
import com.sun.jna.Platform
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingVlcConfigurationSuite: JestSuiteNode = jestSuite("SwingVlcConfigurationTest") {
    beforeEach {

        MediaExtension.resetProvidersForTest()

    }

    afterEach {

        MediaExtension.resetProvidersForTest()

    }


    it("testSwingInstallEnablesVlcConfigurationAndEnumeratesCapabilitiesSafely", timeoutMs = 15_000L) {

        expect(MediaExtension.supportsVlcConfiguration).toBe(false)

        SwingMediaExtensionProvider.install()
        expect(MediaExtension.supportsVlcConfiguration).toBe(true)

        val hwModes = MediaExtension.listSupportedVlcHardwareDecodeModes()
        expect(hwModes.isNotEmpty()).toBe(true)
        expect(VlcHardwareDecodeMode.ANY in hwModes).toBe(true)
        expect(VlcHardwareDecodeMode.NONE in hwModes).toBe(true)
        when {
            Platform.isWindows() -> {
                expect(VlcHardwareDecodeMode.D3D11VA in hwModes).toBe(true)
                expect(VlcHardwareDecodeMode.DXVA2 in hwModes).toBe(true)
            }
            Platform.isMac() -> {
                expect(VlcHardwareDecodeMode.VIDEOTOOLBOX in hwModes).toBe(true)
            }
            Platform.isLinux() -> {
                expect(VlcHardwareDecodeMode.VAAPI in hwModes).toBe(true)
                expect(VlcHardwareDecodeMode.VDPAU in hwModes).toBe(true)
            }
        }

        val renderers = MediaExtension.listSupportedVlcVideoRenderers()
        expect(renderers.isNotEmpty()).toBe(true)
        expect(VlcVideoRendererMode.AUTO in renderers).toBe(true)
        expect(VlcVideoRendererMode.RV32 in renderers).toBe(true)
        expect(VlcVideoRendererMode.RV16 in renderers).toBe(true)
        when {
            Platform.isWindows() -> expect(VlcVideoRendererMode.DIRECT3D11 in renderers).toBe(true)
            Platform.isMac() -> expect(VlcVideoRendererMode.MACOSX in renderers).toBe(true)
            Platform.isLinux() -> {
                expect(VlcVideoRendererMode.XCB_X11 in renderers).toBe(true)
                expect(VlcVideoRendererMode.WL_SHM in renderers).toBe(true)
            }
        }

        // Must never throw even when native LibVLC binaries are absent on a headless runner
        val modules = MediaExtension.listVlcAudioOutputModules()
        val defaultDevices = MediaExtension.listVlcAudioOutputDevices()
        val missingModuleDevices = MediaExtension.listVlcAudioOutputDevices("nonexistent_aout_module")
        expect(modules).toBeNotNull(); if (modules == null) throw AssertionError("Expected modules to be non-null")
        expect(defaultDevices).toBeNotNull(); if (defaultDevices == null) throw AssertionError("Expected defaultDevices to be non-null")
        expect(missingModuleDevices.isEmpty()).toBe(true)

        val runtimeAvailable = SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()
        val report = MediaExtension.getMediaCapabilities()
        expect(MediaExtension.isVideoCodecSupported(VideoCodec.H264)).toBe(runtimeAvailable)
        expect(MediaExtension.isAudioCodecSupported(AudioCodec.AAC)).toBe(runtimeAvailable)
        expect(report.supportsVideo(VideoCodec.H264)).toBe(runtimeAvailable)
        expect(report.supportsAudio(AudioCodec.AAC)).toBe(runtimeAvailable)
        expect(report.containers.isNotEmpty()).toBe(runtimeAvailable)

    }


    it("testSwingPlayersAcceptLiveVlcConfigurationUpdatesWithoutNativeCrash", timeoutMs = 15_000L) {

        SwingMediaExtensionProvider.install()

        MediaExtension.vlcConfiguration = VlcConfiguration(
            audioOutputModule = "wasapi",
            audioOutputDeviceId = "default-device",
            videoRenderer = VlcVideoRendererMode.RV32,
            hardwareDecode = VlcHardwareDecodeMode.NONE,
            deinterlaceMode = VlcDeinterlaceMode.YADIF,
            spdifPassthrough = true,
            networkCachingMs = -50,
            fileCachingMs = 250
        )
        expect(MediaExtension.vlcConfiguration.networkCachingMs).toEqual(0)
        expect(MediaExtension.vlcConfiguration.fileCachingMs).toEqual(250)

        val videoPlayer = MediaExtension.createVideoPlayerNative()
        val audioPlayer = MediaExtension.createAudioPlayerNative()
        expect(videoPlayer).toBeNotNull(); if (videoPlayer == null) throw AssertionError("Expected videoPlayer to be non-null")
        expect(audioPlayer).toBeNotNull(); if (audioPlayer == null) throw AssertionError("Expected audioPlayer to be non-null")

        try {
            videoPlayer.setSource("https://example.com/sample.mp4", MediaSourceOptions(seekOffsetSeconds = 1.0))
            audioPlayer.setSource("https://example.com/sample.mp3", MediaSourceOptions(seekOffsetSeconds = 0.5))

            MediaExtension.vlcConfiguration = VlcConfiguration(
                audioOutputModule = "",
                audioOutputDeviceId = "",
                videoRenderer = VlcVideoRendererMode.AUTO,
                hardwareDecode = VlcHardwareDecodeMode.ANY,
                deinterlaceMode = VlcDeinterlaceMode.OFF,
                spdifPassthrough = false,
                networkCachingMs = 1200,
                fileCachingMs = 400
            )
            expect(MediaExtension.vlcConfiguration.networkCachingMs).toEqual(1200)
            expect(MediaExtension.vlcConfiguration.deinterlaceMode).toEqual(VlcDeinterlaceMode.OFF)
        } finally {
            videoPlayer.dispose()
            audioPlayer.dispose()
        }

        MediaExtension.resetProvidersForTest()
        expect(MediaExtension.supportsVlcConfiguration).toBe(false)
        expect(MediaExtension.vlcConfiguration).toEqual(VlcConfiguration())

        expect(VlcConfiguration().deinterlaceMode).toEqual(VlcDeinterlaceMode.AUTO)
        expect(VlcConfiguration().deinterlaceMode.vlcState).toEqual(-1)

        if (SwingMediaExtensionProvider.isLibVlcRuntimeAvailable()) {
            val probe = SwingVideoPlayerImpl()
            try {
                probe.setSource("", MediaSourceOptions())
                probe.flushCommandQueueForTest()
                val mp = probe.mediaPlayerForTest()
                if (mp != null) {
                    val applied = SwingMediaExtensionProvider.applyAudioConfiguration(
                        mediaPlayer = mp,
                        config = VlcConfiguration(audioOutputModule = "any", audioOutputDeviceId = "default"),
                        previousModule = "",
                        previousDeviceId = ""
                    )
                    expect(applied).toEqual("any" to "default")
                }
            } finally {
                probe.dispose()
            }
        }
    }
}
