package com.nexustools.genericui.ext.media

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.component.media.MediaVolumeIcons
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.res.R
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcConfigurationSchemaDescriptor
import com.nexustools.genericui.ext.media.vlc.VlcDeinterlaceMode
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.ext.schema.SchemaForm
import com.nexustools.genericui.ext.schema.SelectSchemaFieldController
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.knode.KNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.modules.fs.KNodeFsModuleProvider
import com.nexustools.knode.runtime.KNodeModuleRegistry
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.SchemaRegistry
import com.nexustools.knode.schema.SelectFieldSpec
import com.nexustools.knode.schema.StringFieldSpec

private fun loadDrawableSvgSource(resId: ResourceID): String? {
    ResourceResolver.getBytes(resId)?.takeIf { it.isNotEmpty() }?.decodeToString()?.takeIf { it.isNotBlank() }?.let { return it }
    try {
        if (!KNodeModuleRegistry.isRegistered(KNodeFsModuleProvider.moduleId)) {
            KNodeModuleRegistry.registerProvider(KNodeFsModuleProvider)
        }
        val candidates = listOf(
            "src/commonMain/resources/drawable/${resId.name}.svg",
            "build/processedResources/jvm/main/drawable/${resId.name}.svg",
            "extensions/media/media/src/commonMain/resources/drawable/${resId.name}.svg",
            "extensions/media/media/build/processedResources/jvm/main/drawable/${resId.name}.svg"
        )
        for (candidate in candidates) {
            if (KNode.fs.existsSync(candidate)) {
                val text = KNode.fs.readFileSync(candidate).toByteArray().decodeToString()
                if (text.isNotBlank()) return text
            }
        }
    } catch (_: Throwable) {
    }
    return null
}

private class CountingCachingCodecSupportProvider : CachingMediaCodecSupportProvider() {
    var capabilitiesProbeCount: Int = 0
    val videoProbeCounts: MutableMap<VideoCodec, Int> = linkedMapOf()
    val audioProbeCounts: MutableMap<AudioCodec, Int> = linkedMapOf()

    override fun probeVideoCodecSupported(codec: VideoCodec): Boolean {
        videoProbeCounts[codec] = (videoProbeCounts[codec] ?: 0) + 1
        return codec == VideoCodec.H264 || codec == VideoCodec.VP9
    }

    override fun probeAudioCodecSupported(codec: AudioCodec): Boolean {
        audioProbeCounts[codec] = (audioProbeCounts[codec] ?: 0) + 1
        return codec == AudioCodec.AAC || codec == AudioCodec.OPUS
    }

    override fun probeMediaCapabilities(): MediaCapabilitiesReport {
        capabilitiesProbeCount++
        return MediaCapabilitiesReport(
            videoCodecs = mapOf(
                VideoCodec.H264 to CodecSupportLevel.HARDWARE_ACCELERATED,
                VideoCodec.VP9 to CodecSupportLevel.SOFTWARE_ONLY
            ),
            audioCodecs = mapOf(
                AudioCodec.AAC to CodecSupportLevel.HARDWARE_ACCELERATED,
                AudioCodec.OPUS to CodecSupportLevel.SUPPORTED
            ),
            containers = setOf(MediaContainer.MP4, MediaContainer.WEBM),
            supportsAudioTrackSelection = false,
            supportsSubtitleTrackSelection = true,
            hardwareAccelerationBackend = "TestCachingBackend"
        )
    }
}
private fun resetSchedulers() {
    Animator.cancelAllAnimations()
    UiTimerScheduler.clearAllTimers()
}

@JestSuite
val mediaExtensionCodecAndSettingsSchemaSuite: JestSuiteNode = jestSuite("MediaExtensionCodecAndSettingsSchemaTest") {
    beforeEach {
        resetSchedulers()
    }

    afterEach {
        resetSchedulers()
    }

    beforeEach {

        Animator.cancelAllAnimations()
        MediaExtension.resetProvidersForTest()

    }

    afterEach {

        Animator.cancelAllAnimations()
        MediaExtension.resetProvidersForTest()

    }


    it("testLibVlcCodecSupportProviderReportsUnavailableAndProbesHardwareVsSoftware", timeoutMs = 10_000L) {

        // 1. Default / unavailable runtime probe must fail closed with UNSUPPORTED (never unconditional HARDWARE_ACCELERATED)
        MediaExtension.registerCodecSupportProvider(LibVlcCodecSupportProvider("libvlc [unavailable-test]"))
        for (codec in VideoCodec.entries) {
            expect(MediaExtension.isVideoCodecSupported(codec)).toBe(false)
        }
        for (codec in AudioCodec.entries) {
            expect(MediaExtension.isAudioCodecSupported(codec)).toBe(false)
        }
        expect(MediaExtension.getSupportedVideoCodecs().isEmpty()).toBe(true)
        expect(MediaExtension.getSupportedAudioCodecs().isEmpty()).toBe(true)
        expect(MediaExtension.supportsAudioTrackSelection()).toBe(false)
        expect(MediaExtension.supportsSubtitleTrackSelection()).toBe(false)

        val unavailableReport = MediaExtension.getMediaCapabilities()
        expect(unavailableReport.hardwareAccelerationBackend).toEqual("Unavailable (libvlc [unavailable-test])")
        expect(unavailableReport.containers.isEmpty()).toBe(true)
        expect(unavailableReport.supportsVideo(VideoCodec.H264)).toBe(false)
        expect(unavailableReport.supportsAudio(AudioCodec.AAC)).toBe(false)
        expect(unavailableReport.isHardwareAccelerated(VideoCodec.H264)).toBe(false)
        expect(unavailableReport.supportsHdr10).toBe(false)
        expect(unavailableReport.supportsHlg).toBe(false)
        expect(unavailableReport.supportsDolbyVision).toBe(false)
        expect(unavailableReport.supportsSurround51).toBe(false)
        expect(unavailableReport.supportsSurround71).toBe(false)

        // 2. Runtime available with hardware decode enabled: HW-decodable codecs report HARDWARE_ACCELERATED,
        //    while software-only video codecs and audio codecs report SOFTWARE_ONLY.
        var runtimeAvailable = true
        var hwMode = VlcHardwareDecodeMode.D3D11VA
        var rendererMode = VlcVideoRendererMode.DIRECT3D11
        val dynamicProvider = LibVlcCodecSupportProvider(
            hardwareAccelerationBackend = "libvlc [test]",
            runtimeAvailabilityProbe = { runtimeAvailable },
            hardwareDecodeModeProbe = { hwMode },
            supportedHardwareModesProbe = {
                listOf(VlcHardwareDecodeMode.ANY, VlcHardwareDecodeMode.D3D11VA, VlcHardwareDecodeMode.NONE)
            },
            videoRendererProbe = { rendererMode }
        )
        MediaExtension.registerCodecSupportProvider(dynamicProvider)

        for (codec in VideoCodec.entries) {
            expect(MediaExtension.isVideoCodecSupported(codec)).toBe(true)
        }
        for (codec in AudioCodec.entries) {
            expect(MediaExtension.isAudioCodecSupported(codec)).toBe(true)
        }
        expect(MediaExtension.getSupportedVideoCodecs()).toEqual(LibVlcCodecSupportProvider.ALL_VIDEO_CODECS)
        expect(MediaExtension.getSupportedAudioCodecs()).toEqual(LibVlcCodecSupportProvider.ALL_AUDIO_CODECS)
        expect(MediaExtension.supportsAudioTrackSelection()).toBe(true)
        expect(MediaExtension.supportsSubtitleTrackSelection()).toBe(true)

        val hwReport = MediaExtension.getMediaCapabilities()
        expect(hwReport.hardwareAccelerationBackend).toEqual("libvlc [test]")
        expect(hwReport.containers).toEqual(LibVlcCodecSupportProvider.ALL_CONTAINERS)
        expect(hwReport.videoCodecs[VideoCodec.H264]).toEqual(CodecSupportLevel.HARDWARE_ACCELERATED)
        expect(hwReport.videoCodecs[VideoCodec.HEVC]).toEqual(CodecSupportLevel.HARDWARE_ACCELERATED)
        expect(hwReport.videoCodecs[VideoCodec.THEORA]).toEqual(CodecSupportLevel.SOFTWARE_ONLY)
        expect(hwReport.audioCodecs[AudioCodec.AAC]).toEqual(CodecSupportLevel.SOFTWARE_ONLY)
        expect(hwReport.supportsHdr10).toBe(true)
        expect(hwReport.supportsHlg).toBe(true)
        expect(hwReport.supportsDolbyVision).toBe(false)
        expect(hwReport.supportsSurround51).toBe(true)
        expect(hwReport.supportsSurround71).toBe(true)
        expect(hwReport.supportsAudioTrackSelection).toBe(true)
        expect(hwReport.supportsSubtitleTrackSelection).toBe(true)

        // 3. Hardware decode disabled & RV32 software renderer -> SOFTWARE_ONLY and no HDR output
        hwMode = VlcHardwareDecodeMode.NONE
        rendererMode = VlcVideoRendererMode.RV32
        val swReport = MediaExtension.getMediaCapabilities()
        expect(swReport.hardwareAccelerationBackend).toEqual("libvlc [test] (Software)")
        expect(swReport.videoCodecs[VideoCodec.H264]).toEqual(CodecSupportLevel.SOFTWARE_ONLY)
        expect(swReport.isHardwareAccelerated(VideoCodec.H264)).toBe(false)
        expect(swReport.supportsHdr10).toBe(false)
        expect(swReport.supportsHlg).toBe(false)

        // 4. Runtime becomes unavailable -> flips cleanly back to UNSUPPORTED
        runtimeAvailable = false
        expect(MediaExtension.isVideoCodecSupported(VideoCodec.H264)).toBe(false)
        expect(MediaExtension.getMediaCapabilities().containers.isEmpty()).toBe(true)

    }


    it("testCachingMediaCodecSupportProviderProbesAtMostOnceWithoutPlayerProviders", timeoutMs = 10_000L) {

        val provider = CountingCachingCodecSupportProvider()
        MediaExtension.registerCodecSupportProvider(provider)

        expect(MediaExtension.isVideoCodecSupported(VideoCodec.H264)).toBe(true)
        expect(MediaExtension.isVideoCodecSupported(VideoCodec.H264)).toBe(true)
        expect(MediaExtension.isVideoCodecSupported(VideoCodec.AV1)).toBe(false)
        expect(MediaExtension.isVideoCodecSupported(VideoCodec.AV1)).toBe(false)
        expect(provider.videoProbeCounts[VideoCodec.H264]).toEqual(1)
        expect(provider.videoProbeCounts[VideoCodec.AV1]).toEqual(1)

        expect(MediaExtension.isAudioCodecSupported(AudioCodec.OPUS)).toBe(true)
        expect(MediaExtension.isAudioCodecSupported(AudioCodec.OPUS)).toBe(true)
        expect(MediaExtension.isAudioCodecSupported(AudioCodec.DTS)).toBe(false)
        expect(MediaExtension.isAudioCodecSupported(AudioCodec.DTS)).toBe(false)
        expect(provider.audioProbeCounts[AudioCodec.OPUS]).toEqual(1)
        expect(provider.audioProbeCounts[AudioCodec.DTS]).toEqual(1)

        val report1 = MediaExtension.getMediaCapabilities()
        val report2 = MediaExtension.getMediaCapabilities()
        expect(report2 === report1).toBe(true)
        expect(provider.capabilitiesProbeCount).toEqual(1)
        expect(report1.hardwareAccelerationBackend).toEqual("TestCachingBackend")
        expect(MediaExtension.supportsAudioTrackSelection()).toBe(false)
        expect(MediaExtension.supportsSubtitleTrackSelection()).toBe(true)

        val videoSet1 = MediaExtension.getSupportedVideoCodecs()
        val videoSet2 = MediaExtension.getSupportedVideoCodecs()
        expect(videoSet1).toEqual(setOf(VideoCodec.H264, VideoCodec.VP9))
        expect(videoSet2).toEqual(videoSet1)
        for (codec in VideoCodec.entries) {
            expect(provider.videoProbeCounts[codec]).toEqual(1)
        }

        val audioSet1 = MediaExtension.getSupportedAudioCodecs()
        val audioSet2 = MediaExtension.getSupportedAudioCodecs()
        expect(audioSet1).toEqual(setOf(AudioCodec.AAC, AudioCodec.OPUS))
        expect(audioSet2).toEqual(audioSet1)
        for (codec in AudioCodec.entries) {
            expect(provider.audioProbeCounts[codec]).toEqual(1)
        }

    }


    it("testPlayerSettingsSchemaReactiveDeviceLookupAndValuesRoundtrip", timeoutMs = 10_000L) {

        expect(MediaExtension.hasConfigurablePlayerSettings()).toBe(false)
        expect(MediaExtension.getPlayerSettingsSchema().nodes.isEmpty()).toBe(true)
        expect(MediaExtension.getPlayerSettingsValues().isEmpty()).toBe(true)

        val recordedConfigs = mutableListOf<VlcConfiguration>()
        val handler = object : VlcBackendConfigHandler {
            override fun onVlcConfigurationChanged(configuration: VlcConfiguration) {
                recordedConfigs.add(configuration)
            }

            override fun listAudioOutputModules(): List<VlcAudioOutputModule> = listOf(
                VlcAudioOutputModule("mmdevice", "Windows Multimedia Device"),
                VlcAudioOutputModule("directsound", "DirectX DirectSound")
            )

            override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> =
                when (audioOutputModule) {
                    "directsound" -> listOf(
                        VlcAudioOutputDevice("ds-primary", "Primary Sound Driver"),
                        VlcAudioOutputDevice("ds-hdmi", "HDMI Output")
                    )
                    else -> listOf(
                        VlcAudioOutputDevice("mm-speakers", "Desktop Speakers")
                    )
                }

            override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> =
                listOf(VlcHardwareDecodeMode.ANY, VlcHardwareDecodeMode.D3D11VA, VlcHardwareDecodeMode.NONE)

            override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> =
                listOf(VlcVideoRendererMode.AUTO, VlcVideoRendererMode.DIRECT3D11, VlcVideoRendererMode.RV32)
        }

        MediaExtension.registerVlcConfigHandler(handler)
        expect(MediaExtension.hasConfigurablePlayerSettings(MediaPlayerSettingsTarget.VIDEO)).toBe(true)
        expect(MediaExtension.hasConfigurablePlayerSettings(MediaPlayerSettingsTarget.AUDIO)).toBe(true)
        expect(MediaExtension.hasConfigurablePlayerSettings(MediaPlayerSettingsTarget.BOTH)).toBe(true)

        val audioSchema = MediaExtension.getPlayerSettingsSchema(MediaPlayerSettingsTarget.AUDIO)
        expect(audioSchema.fieldsByKey.keys).toEqual(setOf("audioOutputModule", "audioOutputDeviceId", "spdifPassthrough", "networkCachingMs", "fileCachingMs"))

        val bothSchema = MediaExtension.getPlayerSettingsSchema(MediaPlayerSettingsTarget.BOTH)
        expect(bothSchema.fieldsByKey.keys).toEqual(setOf(
                "audioOutputModule",
                "audioOutputDeviceId",
                "videoRenderer",
                "hardwareDecode",
                "deinterlaceMode",
                "spdifPassthrough",
                "networkCachingMs",
                "fileCachingMs"
            ))

        val moduleField = bothSchema.fieldsByKey["audioOutputModule"] as SelectFieldSpec
        expect(moduleField.allowUnlistedSavedValue).toBe(true)
        val deviceField = bothSchema.fieldsByKey["audioOutputDeviceId"] as SelectFieldSpec
        expect(deviceField.allowUnlistedSavedValue).toBe(true)
        val deinterlaceField = bothSchema.fieldsByKey["deinterlaceMode"] as SelectFieldSpec
        expect(deinterlaceField.defaultValue).toEqual("auto")

        val form = SchemaForm(
            schema = bothSchema,
            initialData = MediaExtension.getPlayerSettingsValues()
        )
        val moduleCtrl = form.findField("audioOutputModule") as SelectSchemaFieldController
        val deviceCtrl = form.findField("audioOutputDeviceId") as SelectSchemaFieldController
        expect(moduleCtrl.selectWidget.options.map { it.value }).toEqual(listOf("", "mmdevice", "directsound"))
        expect(deviceCtrl.selectWidget.options.map { it.value }).toEqual(listOf("", "mm-speakers"))

        moduleCtrl.value = "directsound"
        expect(deviceCtrl.selectWidget.options.map { it.value }).toEqual(listOf("", "ds-primary", "ds-hdmi"))

        MediaExtension.applyPlayerSettingsValues(
            mapOf(
                "audioOutputModule" to "directsound",
                "audioOutputDeviceId" to "ds-hdmi",
                "videoRenderer" to "direct3d11",
                "hardwareDecode" to "d3d11va",
                "deinterlaceMode" to "yadif",
                "spdifPassthrough" to true,
                "networkCachingMs" to 2500,
                "fileCachingMs" to 600
            )
        )
        val updated = MediaExtension.vlcConfiguration
        expect(updated.audioOutputModule).toEqual("directsound")
        expect(updated.audioOutputDeviceId).toEqual("ds-hdmi")
        expect(updated.videoRenderer).toEqual(VlcVideoRendererMode.DIRECT3D11)
        expect(updated.hardwareDecode).toEqual(VlcHardwareDecodeMode.D3D11VA)
        expect(updated.deinterlaceMode).toEqual(VlcDeinterlaceMode.YADIF)
        expect(updated.spdifPassthrough).toBe(true)
        expect(updated.networkCachingMs).toEqual(2500)
        expect(updated.fileCachingMs).toEqual(600)
        expect(recordedConfigs.last()).toEqual(updated)

        val jsonRoundtrip = VlcConfigurationSchemaDescriptor.fromJson(VlcConfigurationSchemaDescriptor.toJson(updated))
        expect(jsonRoundtrip).toEqual(updated)
        expect(SchemaRegistry.getById("vlc_configuration")).toBeNotNull()
        expect(SchemaRegistry.getForClass<VlcConfiguration>()).toBeNotNull()

        MediaExtension.resetProvidersForTest()
        val customValues = linkedMapOf<String, Any?>("decoderMode" to "low-latency")
        MediaExtension.registerPlayerSettingsProvider(object : MediaPlayerSettingsProvider {
            override fun buildSettingsSchema(target: MediaPlayerSettingsTarget): ObjectSchema = ObjectSchema(
                id = "custom_settings",
                nodes = listOf(StringFieldSpec(key = "decoderMode", label = "Decoder Mode", defaultValue = "auto"))
            )

            override fun getSettingsValues(): Map<String, Any?> = customValues
            override fun applySettingsValues(values: Map<String, Any?>) {
                customValues.putAll(values)
            }
        })
        expect(MediaExtension.hasConfigurablePlayerSettings()).toBe(true)
        expect(MediaExtension.getPlayerSettingsSchema().fieldsByKey.keys).toEqual(setOf("decoderMode"))
        MediaExtension.applyPlayerSettingsValues(mapOf("decoderMode" to "hardware"))
        expect(MediaExtension.getPlayerSettingsValues()["decoderMode"]).toEqual("hardware")

    }


    it("testVolumeSvgResourcesArePureBezierInComponentMediaRClass", timeoutMs = 10_000L) {

        com.nexustools.genericui.component.media.res.GeneratedResourceRegistry.ensureInitialized(Resources.activeTable)
        val resources = listOf(
            R.drawable.ic_volume_speaker to MediaVolumeIcons.speaker,
            R.drawable.ic_volume_mute_cross to MediaVolumeIcons.muteCross,
            R.drawable.ic_volume_wave_1 to MediaVolumeIcons.wave1,
            R.drawable.ic_volume_wave_2 to MediaVolumeIcons.wave2,
            R.drawable.ic_volume_wave_3 to MediaVolumeIcons.wave3
        )
        val allowedCommands = setOf('M', 'L', 'H', 'V', 'C', 'Q', 'Z')
        val pathAttrRegex = Regex("""d\s*=\s*"([^"]+)"""")

        for ((generatedRes, exposedRes) in resources) {
            expect(exposedRes).toEqual(generatedRes)
            expect(generatedRes.canonicalRelativePath).toEqual("gui/ext/media/media/drawable/${generatedRes.name}.svg")
            expect(generatedRes.flatName).toEqual("gui_ext_media_media_drawable_${generatedRes.name}")
            expect(generatedRes.nativeLibraryGroupId).toEqual("genericui-ext-media")

            val drawable = Resources.getDrawable(generatedRes)
            expect(drawable).toBeNotNull(); if (drawable == null) throw AssertionError("Expected drawable to be non-null")
            expect(drawable.format).toEqual("svg")
            expect(drawable.viewBoxWidth).toEqual(24f)
            expect(drawable.viewBoxHeight).toEqual(24f)

            val svg = loadDrawableSvgSource(generatedRes)
            expect(svg).toBeNotNull(); if (svg == null) throw AssertionError("Expected svg to be non-null")
            expect(svg.contains("<circle", ignoreCase = true)).toBe(false)
            expect(svg.contains("<rect", ignoreCase = true)).toBe(false)
            expect(svg.contains("<ellipse", ignoreCase = true)).toBe(false)
            expect(svg.contains("<polygon", ignoreCase = true)).toBe(false)
            expect(svg.contains("<polyline", ignoreCase = true)).toBe(false)
            expect(svg.contains("<line", ignoreCase = true)).toBe(false)

            val paths = pathAttrRegex.findAll(svg).toList()
            expect(paths.isNotEmpty()).toBe(true)
            for (match in paths) {
                for (ch in match.groupValues[1]) {
                    if (ch.isLetter()) {
                        expect(ch in allowedCommands).toBe(true)
                    }
                }
            }
        }

    }


    it("testExpandingVolumeSliderThreeWaveAndMuteCrossTransitionsAndNoDefaultTooltip", timeoutMs = 10_000L) {

        val slider = ExpandingVolumeSlider(value = 100.0, muted = false)
        expect(slider is Composite).toBe(true)
        expect((slider as Any) is AbstractContainer).toBe(false)
        val internalChildren = slider.mediaCompositeChildren()
        expect(internalChildren.size).toEqual(3)
        val muteButton = slider.internalMuteButton()
        val innerSlider = slider.internalVolumeSlider()
        val iconStack = slider.internalIconStack()
        val layers = slider.internalIconLayers()
        expect(internalChildren[0] === muteButton).toBe(true)
        expect(internalChildren[1] === innerSlider).toBe(true)
        expect(internalChildren[2] === iconStack).toBe(true)
        expect(innerSlider is StyledSlider).toBe(true)
        expect((innerSlider as Any) is SeekBar).toBe(false)
        expect(slider.tooltipText).toBeNull()
        expect(muteButton.tooltipText).toBeNull()
        expect(innerSlider.tooltipText).toBeNull()

        val mediaCss = MediaExtension.defaultStyleSheet()
        expect(mediaCss.rules.isNotEmpty()).toBe(true)
        slider.applyStyleSheet(mediaCss)

        val speaker = layers[0]
        val wave1 = layers[1]
        val wave2 = layers[2]
        val wave3 = layers[3]
        val muteCross = layers[4]

        fun assertLayerTargetsAndFlushOpacity(
            speakerExpected: Float,
            wave1Expected: Float,
            wave2Expected: Float,
            wave3Expected: Float,
            muteExpected: Float
        ) {
            expect(kotlin.math.abs((speaker.computedStyle?.opacity ?: -1f) - (speakerExpected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((wave1.computedStyle?.opacity ?: -1f) - (wave1Expected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((wave2.computedStyle?.opacity ?: -1f) - (wave2Expected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((wave3.computedStyle?.opacity ?: -1f) - (wave3Expected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((muteCross.computedStyle?.opacity ?: -1f) - (muteExpected)) <= (0.001f)).toBe(true)
            Animator.flushAll()
            expect(kotlin.math.abs((speaker.animatedOpacity) - (speakerExpected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((wave1.animatedOpacity) - (wave1Expected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((wave2.animatedOpacity) - (wave2Expected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((wave3.animatedOpacity) - (wave3Expected)) <= (0.001f)).toBe(true)
            expect(kotlin.math.abs((muteCross.animatedOpacity) - (muteExpected)) <= (0.001f)).toBe(true)
        }

        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_HIGH)).toBe(true)
        assertLayerTargetsAndFlushOpacity(1f, 1f, 1f, 1f, 0f)

        slider.updateVolumeState(0.0, muted = false)
        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_ZERO)).toBe(true)
        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_MUTED)).toBe(false)
        assertLayerTargetsAndFlushOpacity(1f, 0f, 0f, 0f, 0f)

        slider.updateVolumeState(20.0, muted = false)
        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_LOW)).toBe(true)
        assertLayerTargetsAndFlushOpacity(1f, 1f, 0f, 0f, 0f)

        slider.updateVolumeState(50.0, muted = false)
        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_MEDIUM)).toBe(true)
        assertLayerTargetsAndFlushOpacity(1f, 1f, 1f, 0f, 0f)

        slider.updateVolumeState(85.0, muted = false)
        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_VOLUME_HIGH)).toBe(true)
        assertLayerTargetsAndFlushOpacity(1f, 1f, 1f, 1f, 0f)

        slider.isMuted = true
        expect(slider.hasClass(ExpandingVolumeSlider.CLASS_MUTED)).toBe(true)
        assertLayerTargetsAndFlushOpacity(1f, 0f, 0f, 0f, 1f)

        slider.setVolumeIcons(MediaVolumeIcons.wave3, MediaVolumeIcons.muteCross)
        expect(iconStack.isVisible).toBe(false)
        expect(muteButton.iconRes).toEqual(MediaVolumeIcons.muteCross)
        slider.dispose()

    }
}
