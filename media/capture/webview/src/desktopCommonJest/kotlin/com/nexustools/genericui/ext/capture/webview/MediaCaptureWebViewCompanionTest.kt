package com.nexustools.genericui.ext.capture.webview

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.capture.CapturedMediaFrame
import com.nexustools.genericui.ext.capture.CapturedMediaTrack
import com.nexustools.genericui.ext.capture.CapturedTrackKind
import com.nexustools.genericui.ext.capture.MediaCaptureConstraints
import com.nexustools.genericui.ext.capture.MediaCaptureException
import com.nexustools.genericui.ext.capture.MediaCaptureManager
import com.nexustools.genericui.ext.capture.MediaCaptureProvider
import com.nexustools.genericui.ext.capture.MediaDeviceDescriptor
import com.nexustools.genericui.ext.capture.MediaDeviceKind
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class CompanionTestDisposable(private val onDispose: () -> Unit) : Disposable {
    override var isDisposed: Boolean = false
        private set

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        onDispose()
    }
}

private class CompanionFakeCaptureProvider : MediaCaptureProvider {
    override val backendId: String = "fake-webview-capture"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = true

    var audioPermission: PermissionStatus = PermissionStatus.GRANTED
    var videoPermission: PermissionStatus = PermissionStatus.GRANTED
    var devices: MutableList<MediaDeviceDescriptor> = mutableListOf(
        MediaDeviceDescriptor(
            deviceId = "wv-mic-0",
            kind = MediaDeviceKind.AUDIO_INPUT,
            label = "WebView Test Mic",
            groupId = "grp-0",
            isDefault = true,
            supportedSampleRates = listOf(44100, 48000),
            maxChannelCount = 2
        ),
        MediaDeviceDescriptor(
            deviceId = "wv-cam-0",
            kind = MediaDeviceKind.VIDEO_INPUT,
            label = "WebView Test Cam",
            groupId = "grp-1",
            isDefault = true,
            facingMode = "user"
        ),
        MediaDeviceDescriptor(
            deviceId = "wv-spk-0",
            kind = MediaDeviceKind.AUDIO_OUTPUT,
            label = "WebView Test Speaker",
            groupId = "grp-0",
            isDefault = true
        )
    )

    val stoppedTrackIds = ArrayList<String>()
    private val changeListeners = ArrayList<() -> Unit>()
    private var seq = 1

    override fun enumerateDevices(): List<MediaDeviceDescriptor> = devices.toList()

    override fun checkAudioPermission(): PermissionStatus = audioPermission

    override fun checkVideoPermission(): PermissionStatus = videoPermission

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val out = ArrayList<CapturedMediaTrack>()
        if (constraints.audioEnabled) {
            val mic = devices.firstOrNull { it.kind == MediaDeviceKind.AUDIO_INPUT }
                ?: throw MediaCaptureException.notFound("No microphone available")
            if (constraints.audioDeviceId != null && constraints.audioDeviceId != mic.deviceId && constraints.audioDeviceIdExact) {
                throw MediaCaptureException.overconstrained("deviceId", "Audio device '${constraints.audioDeviceId}' missing")
            }
            val tid = "wv-a-${seq++}"
            val sr = constraints.sampleRate ?: 48000
            val ch = constraints.channelCount ?: 1
            out.add(
                CapturedMediaTrack(
                    id = tid,
                    kind = CapturedTrackKind.AUDIO,
                    label = mic.label,
                    deviceId = mic.deviceId,
                    sampleRate = sr,
                    channelCount = ch,
                    echoCancellation = constraints.echoCancellation ?: true,
                    noiseSuppression = constraints.noiseSuppression ?: true,
                    autoGainControl = constraints.autoGainControl ?: false,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.AUDIO,
                            timestampUs = 20_000L,
                            pcm16Samples = ShortArray(320) { i -> ((i * 23) % 1200).toShort() },
                            sampleRate = sr,
                            channelCount = ch
                        )
                    },
                    onStopAction = { stoppedTrackIds.add(tid) }
                )
            )
        }
        if (constraints.videoEnabled) {
            val cam = devices.firstOrNull { it.kind == MediaDeviceKind.VIDEO_INPUT }
                ?: run {
                    for (t in out) t.stop()
                    throw MediaCaptureException.notFound("No camera available")
                }
            val tid = "wv-v-${seq++}"
            val w = constraints.width ?: 1280
            val h = constraints.height ?: 720
            out.add(
                CapturedMediaTrack(
                    id = tid,
                    kind = CapturedTrackKind.VIDEO,
                    label = cam.label,
                    deviceId = cam.deviceId,
                    width = w,
                    height = h,
                    frameRate = constraints.frameRate ?: 30.0,
                    facingMode = cam.facingMode ?: "user",
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.VIDEO,
                            timestampUs = 33_000L,
                            width = w,
                            height = h,
                            rgbaBytes = ByteArray(64) { 0x5A.toByte() }
                        )
                    },
                    onStopAction = { stoppedTrackIds.add(tid) }
                )
            )
        }
        return out
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val tid = "wv-disp-${seq++}"
        val w = constraints.width ?: 1920
        val h = constraints.height ?: 1080
        return listOf(
            CapturedMediaTrack(
                id = tid,
                kind = CapturedTrackKind.VIDEO,
                label = "Test Display",
                deviceId = "display-0",
                width = w,
                height = h,
                frameRate = constraints.frameRate ?: 60.0,
                displaySurface = constraints.displaySurface ?: "monitor",
                frameReader = {
                    CapturedMediaFrame(
                        trackId = tid,
                        kind = CapturedTrackKind.VIDEO,
                        timestampUs = 16_000L,
                        width = w,
                        height = h,
                        rgbaBytes = ByteArray(64) { 0x33.toByte() }
                    )
                },
                onStopAction = { stoppedTrackIds.add(tid) }
            )
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        changeListeners.add(listener)
        return CompanionTestDisposable { changeListeners.remove(listener) }
    }

    fun emitDeviceChange() {
        for (l in changeListeners.toList()) l()
    }

    override fun dispose() {
        changeListeners.clear()
    }
}

private fun createCaptureTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val mediaCaptureWebViewCompanionSuite: JestSuiteNode = jestSuite("MediaCaptureWebViewCompanionTest") {

    beforeEach {
        MediaCaptureManager.shared.reset()
        WebViewFeaturePluginRegistry.unregister(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)
        MediaCaptureManager.shared.reset()
    }

    it("gates navigator.mediaDevices, MediaStream, and MediaRecorder when capabilities.mediaCapture is false", timeoutMs = 15_000L) {
        MediaCaptureWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createCaptureTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA_CAPTURE to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                listOf(
                    "typeof navigator.mediaDevices",
                    "typeof MediaDevices",
                    "typeof MediaDeviceInfo",
                    "typeof InputDeviceInfo",
                    "typeof MediaStream",
                    "typeof MediaStreamTrack",
                    "typeof MediaStreamTrackEvent",
                    "typeof MediaRecorder",
                    "typeof BlobEvent"
                ).joinToString(" + '|' + ")
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined|undefined|undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges enumerateDevices, getUserMedia, getDisplayMedia, track/stream controls, devicechange, and MediaRecorder Blob output", timeoutMs = 15_000L) {
        val fakeProvider = CompanionFakeCaptureProvider()
        val manager = MediaCaptureManager { fakeProvider }
        val plugin = MediaCaptureWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-capture-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createCaptureTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA_CAPTURE to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            // Multiple loadHtml navigations must keep plugin functional (onDocumentDisposed rule)
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://capture.test/first")
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__captureLog = [];
                  navigator.mediaDevices.ondevicechange = function() {
                    window.__captureLog.push('devicechange');
                  };
                  navigator.mediaDevices.enumerateDevices().then(function(devs) {
                    window.__enumRes = [
                      devs.length,
                      devs[0] instanceof MediaDeviceInfo,
                      devs[0] instanceof InputDeviceInfo,
                      devs[0].kind,
                      devs[0].label,
                      typeof devs[0].getCapabilities,
                      devs[2] instanceof InputDeviceInfo,
                      devs[2].kind
                    ].join('|');
                  });
                </script></body></html>
                """.trimIndent(),
                "https://capture.test/second"
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__enumRes").second)
                .toEqual("3|true|true|audioinput|WebView Test Mic|function|false|audiooutput")
            expect(runtime.evaluateJavaScript("navigator.mediaDevices.getSupportedConstraints().sampleRate + '|' + navigator.mediaDevices.getSupportedConstraints().width").second)
                .toEqual("true|true")

            fakeProvider.emitDeviceChange()
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__captureLog.join(',')").second).toEqual("devicechange")

            // getUserMedia + track/stream controls + clone + stop
            runtime.evaluateJavaScript(
                """
                window.__gumRes = '';
                navigator.mediaDevices.getUserMedia({
                  audio: { sampleRate: 48000, channelCount: 2, echoCancellation: true },
                  video: { width: 1280, height: 720, frameRate: 30 }
                }).then(function(stream) {
                  window.__stream = stream;
                  var aTracks = stream.getAudioTracks();
                  var vTracks = stream.getVideoTracks();
                  var clonedStream = stream.clone();
                  var clonedTrack = aTracks[0].clone();
                  var settings = aTracks[0].getSettings();
                  var caps = vTracks[0].getCapabilities();
                  var extraStream = new MediaStream();
                  extraStream.addTrack(clonedTrack);
                  extraStream.removeTrack(clonedTrack);
                  window.__gumRes = [
                    stream instanceof MediaStream,
                    stream.active,
                    stream.getTracks().length,
                    aTracks.length,
                    vTracks.length,
                    aTracks[0] instanceof MediaStreamTrack,
                    aTracks[0].readyState,
                    settings.sampleRate,
                    settings.channelCount,
                    caps.width.max >= 1920,
                    clonedStream.getTracks().length,
                    clonedTrack.id !== aTracks[0].id
                  ].join('|');
                  clonedStream.getTracks().forEach(function(t) { t.stop(); });
                  clonedTrack.stop();
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__gumRes").second)
                .toEqual("true|true|2|1|1|true|live|48000|2|true|2|true")

            // getDisplayMedia
            runtime.evaluateJavaScript(
                """
                window.__displayRes = '';
                navigator.mediaDevices.getDisplayMedia({ video: { width: 1920, height: 1080 } }).then(function(ds) {
                  var vt = ds.getVideoTracks()[0];
                  window.__displayRes = [
                    ds instanceof MediaStream,
                    vt.kind,
                    vt.getSettings().displaySurface,
                    vt.getSettings().width
                  ].join('|');
                  vt.stop();
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__displayRes").second)
                .toEqual("true|video|monitor|1920")

            // MediaRecorder producing real non-empty WAV Blob (and rejecting unbacked WebM codecs)
            runtime.evaluateJavaScript(
                """
                window.__recEvents = [];
                window.__blobInfo = '';
                window.__blobMagic = '';
                window.__videoWavRejected = '';
                try {
                  new MediaRecorder(window.__stream, { mimeType: 'audio/wav;codecs=pcm' });
                } catch (e) {
                  window.__videoWavRejected = e.name || 'err';
                }
                var audioOnlyStream = new MediaStream(window.__stream.getAudioTracks());
                var rec = new MediaRecorder(audioOnlyStream, { mimeType: 'audio/wav;codecs=pcm' });
                rec.onstart = function() { window.__recEvents.push('start:' + rec.state); };
                rec.onpause = function() { window.__recEvents.push('pause:' + rec.state); };
                rec.onresume = function() { window.__recEvents.push('resume:' + rec.state); };
                rec.onstop = function() { window.__recEvents.push('stop:' + rec.state); };
                rec.ondataavailable = function(e) {
                  window.__recEvents.push('data:' + (e instanceof BlobEvent) + ':' + (e.data instanceof Blob));
                  window.__blobInfo = e.data.size + '|' + e.data.type;
                  e.data.arrayBuffer().then(function(buf) {
                    var u8 = new Uint8Array(buf);
                    window.__blobMagic = [u8[0], u8[1], u8[2], u8[3]].join(',');
                  });
                };
                window.__rec = rec;
                window.__recSupport = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') + '|' +
                  MediaRecorder.isTypeSupported('video/webm;codecs=vp8') + '|' +
                  MediaRecorder.isTypeSupported('audio/wav') + '|' +
                  MediaRecorder.isTypeSupported('application/invalid');
                rec.start();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            runtime.evaluateJavaScript("window.__rec.pause();")
            runtime.stepPeriodicTick(5f)
            runtime.evaluateJavaScript("window.__rec.resume();")
            runtime.stepPeriodicTick(5f)
            runtime.evaluateJavaScript("window.__rec.stop();")
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__videoWavRejected").second)
                .toEqual("NotSupportedError")
            expect(runtime.evaluateJavaScript("window.__recSupport").second)
                .toEqual("false|false|true|false")
            expect(runtime.evaluateJavaScript("window.__recEvents.join(',')").second)
                .toEqual("start:recording,pause:paused,resume:recording,data:true:true,stop:inactive")
            val blobInfoParts = runtime.evaluateJavaScript("window.__blobInfo").second.orEmpty().split('|')
            expect((blobInfoParts.firstOrNull()?.toIntOrNull() ?: 0) > 20).toEqual(true)
            expect(blobInfoParts.getOrNull(1)).toEqual("audio/wav;codecs=pcm")
            // RIFF WAV magic bytes: 'R','I','F','F' -> 82,73,70,70
            expect(runtime.evaluateJavaScript("window.__blobMagic").second).toEqual("82,73,70,70")

            // Permission denial returns honest NotAllowedError
            fakeProvider.audioPermission = PermissionStatus.DENIED
            runtime.evaluateJavaScript(
                """
                window.__permErr = '';
                navigator.mediaDevices.getUserMedia({ audio: true }).catch(function(err) {
                  window.__permErr = err.name;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__permErr").second).toEqual("NotAllowedError")

            // Stop remaining tracks
            runtime.evaluateJavaScript("window.__stream.getTracks().forEach(function(t) { t.stop(); });")
            expect(runtime.evaluateJavaScript("window.__stream.active").second).toEqual("false")
            expect(fakeProvider.stoppedTrackIds.isNotEmpty()).toEqual(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
