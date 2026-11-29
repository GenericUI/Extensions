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
import com.nexustools.genericui.ext.media.overlay.YoutubeMediaOverlayHelper
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcConfigurationSchemaDescriptor
import com.nexustools.genericui.ext.media.vlc.VlcDeinterlaceMode
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.ext.overlay.OverlayActions
import com.nexustools.genericui.ext.overlay.OverlayBufferedRange
import com.nexustools.genericui.ext.overlay.OverlayState
import com.nexustools.genericui.ext.overlay.YoutubeOverlayConfig
import com.nexustools.genericui.ext.overlay.YoutubePlayerOverlay
import com.nexustools.genericui.ext.schema.ObjectSchema
import com.nexustools.genericui.ext.schema.SchemaForm
import com.nexustools.genericui.ext.schema.SchemaRegistry
import com.nexustools.genericui.ext.schema.SelectFieldSpec
import com.nexustools.genericui.ext.schema.SelectSchemaFieldController
import com.nexustools.genericui.ext.schema.StringFieldSpec
import com.nexustools.genericui.res.Resources
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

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


    it("testLibVlcCodecSupportProviderReturnsFlatTrueWithoutPlayerInstantiation") {

        MediaExtension.registerCodecSupportProvider(LibVlcCodecSupportProvider("libvlc [test]"))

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

        val report = MediaExtension.getMediaCapabilities()
        expect(report.hardwareAccelerationBackend).toEqual("libvlc [test]")
        expect(report.containers).toEqual(LibVlcCodecSupportProvider.ALL_CONTAINERS)
        expect(report.supportsHdr10).toBe(true)
        expect(report.supportsHlg).toBe(true)
        expect(report.supportsDolbyVision).toBe(true)
        expect(report.supportsSurround51).toBe(true)
        expect(report.supportsSurround71).toBe(true)
        expect(report.supportsAudioTrackSelection).toBe(true)
        expect(report.supportsSubtitleTrackSelection).toBe(true)

    }


    it("testCachingMediaCodecSupportProviderProbesAtMostOnceWithoutPlayerProviders") {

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


    it("testPlayerSettingsSchemaReactiveDeviceLookupAndValuesRoundtrip") {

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


    it("testVolumeSvgResourcesArePureBezierInComponentMediaRClass") {

        MediaExtension.rawDefaultStyleScss()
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

            val svg = drawable.svgSource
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


    it("testExpandingVolumeSliderThreeWaveAndMuteCrossTransitionsAndNoDefaultTooltip") {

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


    it("testYoutubeMediaOverlayHelperMountsSeekBarHoverPreviewAndVolumeSlider") {

        val overlay = YoutubePlayerOverlay(YoutubeOverlayConfig())
        var lastSeekSec = -1.0
        var lastVolumePct = -1
        var muteToggleCount = 0
        overlay.updateActions(
            OverlayActions(
                onSeekToSec = { lastSeekSec = it },
                onVolumeChange = { lastVolumePct = it },
                onMuteToggle = { muteToggleCount++ }
            )
        )

        val helper = YoutubeMediaOverlayHelper(overlay, includeVolumeSlider = true)
        expect(helper.seekBar in overlay.timelineContainer.children).toBe(true)
        val volumeSlider = helper.volumeSlider
        expect(volumeSlider).toBeNotNull(); if (volumeSlider == null) throw AssertionError("Expected volumeSlider to be non-null")
        expect(volumeSlider in overlay.leftAccessoryContainer.children).toBe(true)
        expect(helper.seekBar.tooltipText).toBeNull()
        expect(volumeSlider.tooltipText).toBeNull()
        expect(volumeSlider.internalMuteButton().tooltipText).toBeNull()

        overlay.updateState(
            OverlayState(
                positionSec = 30.0,
                durationSec = 120.0,
                bufferedRanges = listOf(OverlayBufferedRange(0.0, 60.0)),
                volumePercent = 40,
                isMuted = false
            )
        )
        expect(kotlin.math.abs((helper.seekBar.max) - (120.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((helper.seekBar.value) - (30.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((helper.seekBar.bufferedValue) - (60.0)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((volumeSlider.value) - (40.0)) <= (0.001)).toBe(true)

        helper.seekBar.notifyTrackHover(0.5, isOverKnob = false)
        expect(overlay.seekHoverBubble.isVisible).toBe(true)
        expect(overlay.seekHoverLabel.text).toEqual("1:00")
        expect(kotlin.math.abs((overlay.seekHoverBubble.getAttribute("layerLeftPercent")?.toDoubleOrNull() ?: -1.0) - (50.0)) <= (0.001)).toBe(true)

        helper.seekBar.notifyTrackHover(0.0, isOverKnob = false)
        expect(kotlin.math.abs((overlay.seekHoverBubble.getAttribute("layerLeftPercent")?.toDoubleOrNull() ?: -1.0) - (2.0)) <= (0.001)).toBe(true)
        helper.seekBar.notifyTrackHover(1.0, isOverKnob = false)
        expect(kotlin.math.abs((overlay.seekHoverBubble.getAttribute("layerLeftPercent")?.toDoubleOrNull() ?: -1.0) - (98.0)) <= (0.001)).toBe(true)

        helper.seekBar.notifyTrackHoverExit()
        expect(overlay.seekHoverBubble.isVisible).toBe(false)

        volumeSlider.toggleMute()
        expect(muteToggleCount).toEqual(1)

        helper.seekBar.beginKnobDrag(0.625)
        expect(kotlin.math.abs((lastSeekSec) - (75.0)) <= (0.001)).toBe(true)
        expect(overlay.seekHoverBubble.isVisible).toBe(true)
        expect(overlay.seekHoverLabel.text).toEqual("1:15")
        helper.seekBar.endKnobDrag(commit = true)
        expect(overlay.seekHoverBubble.isVisible).toBe(false)

        helper.dispose()
        expect(helper.seekBar in overlay.timelineContainer.children).toBe(false)
        expect(volumeSlider in overlay.leftAccessoryContainer.children).toBe(false)

        val mobileOverlay = YoutubePlayerOverlay(YoutubeOverlayConfig())
        val mobileHelper = YoutubeMediaOverlayHelper(mobileOverlay, includeVolumeSlider = false)
        expect(mobileHelper.seekBar in mobileOverlay.timelineContainer.children).toBe(true)
        expect(mobileHelper.volumeSlider).toBeNull()
        mobileHelper.dispose()
        mobileOverlay.dispose()
        overlay.dispose()

    }
}
