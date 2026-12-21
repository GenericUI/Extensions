package com.nexustools.genericui.ext.media.vlc

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class RecordingVlcBackendConfigHandler : VlcBackendConfigHandler {
    val observedConfigs = mutableListOf<VlcConfiguration>()
    val requestedDeviceModules = mutableListOf<String>()
    var detachedCount: Int = 0

    var modulesToReturn: List<VlcAudioOutputModule> = listOf(
        VlcAudioOutputModule("wasapi", "Windows Audio Session API"),
        VlcAudioOutputModule("directsound", "DirectX Audio")
    )
    var devicesByModule: Map<String, List<VlcAudioOutputDevice>> = mapOf(
        "wasapi" to listOf(VlcAudioOutputDevice("dev-1", "Speakers")),
        "directsound" to listOf(VlcAudioOutputDevice("dev-2", "Headphones"))
    )
    var hwModesToReturn: List<VlcHardwareDecodeMode> = listOf(
        VlcHardwareDecodeMode.ANY,
        VlcHardwareDecodeMode.D3D11VA,
        VlcHardwareDecodeMode.NONE
    )
    var renderersToReturn: List<VlcVideoRendererMode> = listOf(
        VlcVideoRendererMode.AUTO,
        VlcVideoRendererMode.DIRECT3D11,
        VlcVideoRendererMode.RV32
    )

    override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {
        observedConfigs.add(configuration)
    }

    override fun listAudioOutputModules(): List<VlcAudioOutputModule> = modulesToReturn

    override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> {
        requestedDeviceModules.add(audioOutputModule)
        return devicesByModule[audioOutputModule] ?: emptyList()
    }

    override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> = hwModesToReturn

    override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> = renderersToReturn

    override fun onDetached() {
        detachedCount++
    }
}

@JestSuite
val vlcConfigurationSuite: JestSuiteNode = jestSuite("VlcConfigurationTest") {
    beforeEach {

        MediaExtension.resetProvidersForTest()

    }

    afterEach {

        MediaExtension.resetProvidersForTest()

    }


    it("testDefaultConfigurationValues", timeoutMs = 10_000L) {

        val defaults = VlcConfiguration()
        expect(defaults.audioOutputModule).toEqual("")
        expect(defaults.audioOutputDeviceId).toEqual("")
        expect(defaults.videoRenderer).toEqual(VlcVideoRendererMode.AUTO)
        expect(defaults.hardwareDecode).toEqual(VlcHardwareDecodeMode.ANY)
        expect(defaults.deinterlaceMode).toEqual(VlcDeinterlaceMode.AUTO)
        expect(defaults.spdifPassthrough).toBe(false)
        expect(defaults.networkCachingMs).toEqual(1000)
        expect(defaults.fileCachingMs).toEqual(300)

    }


    it("testEnumParsingHelpers", timeoutMs = 10_000L) {

        for (mode in VlcHardwareDecodeMode.entries) {
            expect(VlcHardwareDecodeMode.fromCliValue(mode.cliValue)).toEqual(mode)
            expect(VlcHardwareDecodeMode.fromCliValue("  ${mode.cliValue.uppercase()}  ")).toEqual(mode)
        }
        expect(VlcHardwareDecodeMode.fromCliValue("unknown-hw")).toEqual(VlcHardwareDecodeMode.ANY)

        for (renderer in VlcVideoRendererMode.entries) {
            expect(VlcVideoRendererMode.fromId(renderer.id)).toEqual(renderer)
            expect(VlcVideoRendererMode.fromId("  ${renderer.id.lowercase()}  ")).toEqual(renderer)
        }
        expect(VlcVideoRendererMode.fromId("unknown-vout")).toEqual(VlcVideoRendererMode.AUTO)

        for (deinterlace in VlcDeinterlaceMode.entries) {
            expect(VlcDeinterlaceMode.fromId(deinterlace.id)).toEqual(deinterlace)
            expect(VlcDeinterlaceMode.fromId("  ${deinterlace.id.uppercase()}  ")).toEqual(deinterlace)
        }
        expect(VlcDeinterlaceMode.OFF.vlcMode).toBeNull()
        expect(VlcDeinterlaceMode.OFF.vlcState).toEqual(0)
        expect(VlcDeinterlaceMode.AUTO.vlcState).toEqual(-1)
        expect(VlcDeinterlaceMode.YADIF2X.vlcMode).toEqual("yadif2x")
        expect(VlcDeinterlaceMode.YADIF2X.vlcState).toEqual(-1)
        expect(VlcDeinterlaceMode.fromId("unknown-deinterlace")).toEqual(VlcDeinterlaceMode.AUTO)

    }


    it("testMediaExtensionDelegationCoercionAndReset", timeoutMs = 10_000L) {

        expect(MediaExtension.supportsVlcConfiguration).toBe(false)
        expect(MediaExtension.listVlcAudioOutputModules().isEmpty()).toBe(true)
        expect(MediaExtension.listVlcAudioOutputDevices().isEmpty()).toBe(true)
        expect(MediaExtension.listSupportedVlcHardwareDecodeModes().isEmpty()).toBe(true)
        expect(MediaExtension.listSupportedVlcVideoRenderers().isEmpty()).toBe(true)

        MediaExtension.vlcConfiguration = VlcConfiguration(
            audioOutputModule = "wasapi",
            audioOutputDeviceId = "dev-1",
            videoRenderer = VlcVideoRendererMode.DIRECT3D11,
            hardwareDecode = VlcHardwareDecodeMode.D3D11VA,
            deinterlaceMode = VlcDeinterlaceMode.YADIF,
            spdifPassthrough = true,
            networkCachingMs = -250,
            fileCachingMs = -10
        )
        expect(MediaExtension.vlcConfiguration.networkCachingMs).toEqual(0)
        expect(MediaExtension.vlcConfiguration.fileCachingMs).toEqual(0)
        expect(MediaExtension.vlcConfiguration.audioOutputModule).toEqual("wasapi")

        val handler = RecordingVlcBackendConfigHandler()
        MediaExtension.registerProviders(vlcConfigHandler = handler)

        expect(MediaExtension.supportsVlcConfiguration).toBe(true)
        expect(handler.observedConfigs.size).toEqual(1)
        expect(handler.observedConfigs.first().hardwareDecode).toEqual(VlcHardwareDecodeMode.D3D11VA)

        val modules = MediaExtension.listVlcAudioOutputModules()
        expect(modules.size).toEqual(2)
        expect(modules.first().name).toEqual("wasapi")

        val defaultDevices = MediaExtension.listVlcAudioOutputDevices()
        expect(handler.requestedDeviceModules).toEqual(listOf("wasapi"))
        expect(defaultDevices).toEqual(listOf(VlcAudioOutputDevice("dev-1", "Speakers")))

        val directSoundDevices = MediaExtension.listVlcAudioOutputDevices("directsound")
        expect(directSoundDevices).toEqual(listOf(VlcAudioOutputDevice("dev-2", "Headphones")))

        expect(MediaExtension.listSupportedVlcHardwareDecodeModes()).toEqual(handler.hwModesToReturn)
        expect(MediaExtension.listSupportedVlcVideoRenderers()).toEqual(handler.renderersToReturn)

        val updated = VlcConfiguration(
            audioOutputModule = "directsound",
            audioOutputDeviceId = "dev-2",
            videoRenderer = VlcVideoRendererMode.OPENGL,
            hardwareDecode = VlcHardwareDecodeMode.NONE,
            deinterlaceMode = VlcDeinterlaceMode.BLEND,
            spdifPassthrough = false,
            networkCachingMs = 2500,
            fileCachingMs = 450
        )
        MediaExtension.vlcConfiguration = updated
        expect(MediaExtension.vlcConfiguration).toEqual(updated)
        expect(handler.observedConfigs.last()).toEqual(updated)

        MediaExtension.resetProvidersForTest()
        expect(MediaExtension.supportsVlcConfiguration).toBe(false)
        expect(handler.detachedCount).toEqual(1)
        expect(MediaExtension.vlcConfiguration).toEqual(VlcConfiguration())
        expect(MediaExtension.listVlcAudioOutputModules().isEmpty()).toBe(true)

    }


    it("testOptionMergingAndMediaOptions", timeoutMs = 10_000L) {

        val config = VlcConfiguration(
            audioOutputModule = "auhal",
            audioOutputDeviceId = "builtin",
            videoRenderer = VlcVideoRendererMode.OPENGL,
            hardwareDecode = VlcHardwareDecodeMode.VIDEOTOOLBOX,
            deinterlaceMode = VlcDeinterlaceMode.YADIF2X,
            spdifPassthrough = true,
            networkCachingMs = 2200,
            fileCachingMs = 150
        )
        val mergedNonMac = VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf("--no-video-title-show", "--no-spdif", "--avcodec-hw=any", "--network-caching=1500", "--quiet"),
            config = config,
            includeVideoOptions = true,
            allowWindowVoutFlag = true,
            isMacOs = false
        )
        expect("--no-video-title-show" in mergedNonMac).toBe(true)
        expect("--quiet" in mergedNonMac).toBe(true)
        expect("--no-spdif" in mergedNonMac).toBe(false)
        expect("--avcodec-hw=any" in mergedNonMac).toBe(false)
        expect("--network-caching=1500" in mergedNonMac).toBe(false)
        expect("--spdif" in mergedNonMac).toBe(true)
        expect("--avcodec-hw=videotoolbox" in mergedNonMac).toBe(true)
        expect("--network-caching=2200" in mergedNonMac).toBe(true)
        expect("--file-caching=150" in mergedNonMac).toBe(true)
        expect("--aout=auhal" in mergedNonMac).toBe(true)
        expect("--vout=gl" in mergedNonMac).toBe(true)
        expect("--deinterlace=-1" in mergedNonMac).toBe(true)
        expect("--deinterlace=1" in mergedNonMac).toBe(false)
        expect("--deinterlace-mode=yadif2x" in mergedNonMac).toBe(true)

        val macVt = VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf("--no-videotoolbox", "--avcodec-hw=none", "--quiet"),
            config = config,
            includeVideoOptions = true,
            allowWindowVoutFlag = true,
            isMacOs = true
        )
        expect("--avcodec-hw=any" in macVt).toBe(true)
        expect("--videotoolbox" in macVt).toBe(true)
        expect("--no-videotoolbox" in macVt).toBe(false)
        expect("--avcodec-hw=videotoolbox" in macVt).toBe(false)

        val macNone = VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf("--videotoolbox", "--avcodec-hw=any"),
            config = config.copy(hardwareDecode = VlcHardwareDecodeMode.NONE),
            includeVideoOptions = true,
            allowWindowVoutFlag = true,
            isMacOs = true
        )
        expect("--avcodec-hw=none" in macNone).toBe(true)
        expect("--no-videotoolbox" in macNone).toBe(true)
        expect("--videotoolbox" in macNone).toBe(false)
        expect("--avcodec-hw=videotoolbox" in macNone).toBe(false)

        val macAny = VlcPlatformCapabilities.mergeLibVlcArgs(
            baseArgs = listOf("--videotoolbox", "--no-videotoolbox"),
            config = config.copy(hardwareDecode = VlcHardwareDecodeMode.ANY),
            includeVideoOptions = true,
            allowWindowVoutFlag = true,
            isMacOs = true
        )
        expect("--avcodec-hw=any" in macAny).toBe(true)
        expect("--videotoolbox" in macAny).toBe(false)
        expect("--no-videotoolbox" in macAny).toBe(false)
        expect("--avcodec-hw=videotoolbox" in macAny).toBe(false)

        val mediaOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = 12.5,
            includeVideoOptions = true,
            allowWindowVoutOption = true,
            includeHttpReconnect = true,
            isMacOs = true
        )
        expect(mediaOptions).toEqual(listOf(":start-time=12.5"))
        expect(":http-reconnect" in mediaOptions).toBe(false)
        expect(":network-caching=2200" in mediaOptions).toBe(false)
        expect(":file-caching=150" in mediaOptions).toBe(false)
        expect(":spdif" in mediaOptions).toBe(false)
        expect(":aout=auhal" in mediaOptions).toBe(false)
        expect(":avcodec-hw=videotoolbox" in mediaOptions).toBe(false)
        expect(":vout=gl" in mediaOptions).toBe(false)
        expect(":deinterlace=1" in mediaOptions).toBe(false)
        expect(":deinterlace=-1" in mediaOptions).toBe(false)
        expect(":deinterlace-mode=yadif2x" in mediaOptions).toBe(false)

        val zeroSeekOptions = VlcPlatformCapabilities.buildMediaOptions(
            config = config,
            seekOffsetSeconds = 0.0,
            includeVideoOptions = true,
            allowWindowVoutOption = true,
            includeHttpReconnect = true,
            isMacOs = true
        )
        expect(zeroSeekOptions).toEqual(emptyList<String>())
    }

    it("testApplyAudioConfigurationPassesNullModuleToDeviceSet", timeoutMs = 10_000L) {
        val outputCalls = mutableListOf<String>()
        val deviceCalls = mutableListOf<Pair<String?, String>>()

        val firstPair = VlcPlatformCapabilities.applyAudioConfiguration(
            config = VlcConfiguration(audioOutputModule = "auhal", audioOutputDeviceId = "BuiltInSpeakerDevice"),
            previousModule = "",
            previousDeviceId = "",
            setOutput = { outputCalls.add(it) },
            setOutputDevice = { module, deviceId -> deviceCalls.add(module to deviceId) }
        )
        expect(firstPair).toEqual("auhal" to "BuiltInSpeakerDevice")
        expect(outputCalls).toEqual(listOf("auhal"))
        expect(deviceCalls).toEqual(listOf(null to "BuiltInSpeakerDevice"))

        outputCalls.clear()
        deviceCalls.clear()
        val resetPair = VlcPlatformCapabilities.applyAudioConfiguration(
            config = VlcConfiguration(audioOutputModule = "", audioOutputDeviceId = ""),
            previousModule = firstPair.first,
            previousDeviceId = firstPair.second,
            setOutput = { outputCalls.add(it) },
            setOutputDevice = { module, deviceId -> deviceCalls.add(module to deviceId) }
        )
        expect(resetPair).toEqual("" to "")
        expect(outputCalls).toEqual(listOf("any"))
        expect(deviceCalls).toEqual(listOf(null to ""))
    }
}
