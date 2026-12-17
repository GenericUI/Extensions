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
import kotlinx.coroutines.delay

private class DeepFakeCaptureProvider : MediaCaptureProvider {
    override val backendId: String = "deep-fake-webview-capture"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = true

    var throwOnEnumerate: Boolean = false
    var devices: MutableList<MediaDeviceDescriptor> = mutableListOf(
        MediaDeviceDescriptor(
            deviceId = "mic-1",
            kind = MediaDeviceKind.AUDIO_INPUT,
            label = "Deep Mic",
            groupId = "g1",
            isDefault = true,
            supportedSampleRates = listOf(16000, 48000),
            maxChannelCount = 2
        ),
        MediaDeviceDescriptor(
            deviceId = "cam-1",
            kind = MediaDeviceKind.VIDEO_INPUT,
            label = "Deep Cam",
            groupId = "g2",
            isDefault = true,
            supportedWidths = listOf(640, 1280),
            supportedHeights = listOf(480, 720),
            maxFrameRate = 60.0,
            facingMode = "environment"
        ),
        MediaDeviceDescriptor(
            deviceId = "spk-1",
            kind = MediaDeviceKind.AUDIO_OUTPUT,
            label = "Deep Speaker",
            groupId = "g1",
            isDefault = true
        )
    )

    val stoppedIds = ArrayList<String>()
    private var seq = 1

    override fun enumerateDevices(): List<MediaDeviceDescriptor> {
        if (throwOnEnumerate) error("Simulated enumerate failure")
        return devices.toList()
    }

    override fun checkAudioPermission(): PermissionStatus = PermissionStatus.GRANTED
    override fun checkVideoPermission(): PermissionStatus = PermissionStatus.GRANTED

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val out = ArrayList<CapturedMediaTrack>()
        if (constraints.audioEnabled) {
            val mic = devices.first { it.kind == MediaDeviceKind.AUDIO_INPUT }
            if (constraints.audioDeviceId != null && constraints.audioDeviceId != mic.deviceId && constraints.audioDeviceIdExact) {
                throw MediaCaptureException.overconstrained("deviceId", "Missing audio device ${constraints.audioDeviceId}")
            }
            val tid = "deep-a-${seq++}"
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
                    noiseSuppression = constraints.noiseSuppression ?: false,
                    autoGainControl = constraints.autoGainControl ?: true,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.AUDIO,
                            timestampUs = 10_000L,
                            pcm16Samples = ShortArray(240) { i -> ((i * 17) % 900).toShort() },
                            sampleRate = sr,
                            channelCount = ch
                        )
                    },
                    onStopAction = { stoppedIds.add(tid) }
                )
            )
        }
        if (constraints.videoEnabled) {
            val cam = devices.first { it.kind == MediaDeviceKind.VIDEO_INPUT }
            if (constraints.facingMode != null && constraints.facingMode != cam.facingMode && constraints.facingModeExact) {
                for (t in out) t.stop()
                throw MediaCaptureException.overconstrained("facingMode", "Unsupported facingMode ${constraints.facingMode}")
            }
            val tid = "deep-v-${seq++}"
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
                    facingMode = cam.facingMode,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.VIDEO,
                            timestampUs = 33_000L,
                            width = w,
                            height = h,
                            rgbaBytes = ByteArray(64) { 0x42.toByte() }
                        )
                    },
                    onStopAction = { stoppedIds.add(tid) }
                )
            )
        }
        return out
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val tid = "deep-d-${seq++}"
        return listOf(
            CapturedMediaTrack(
                id = tid,
                kind = CapturedTrackKind.VIDEO,
                label = "Display",
                deviceId = "disp-0",
                width = constraints.width ?: 1280,
                height = constraints.height ?: 720,
                frameRate = constraints.frameRate ?: 30.0,
                displaySurface = constraints.displaySurface ?: "window",
                frameReader = {
                    CapturedMediaFrame(
                        trackId = tid,
                        kind = CapturedTrackKind.VIDEO,
                        timestampUs = 16_000L,
                        width = 1280,
                        height = 720,
                        rgbaBytes = ByteArray(64) { 0x11.toByte() }
                    )
                },
                onStopAction = { stoppedIds.add(tid) }
            )
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable = object : Disposable {
        override var isDisposed: Boolean = false
        override fun dispose() {
            isDisposed = true
        }
    }

    override fun dispose() {}
}

private fun createDeepCaptureRuntime(
    capabilities: WebViewResolvedCapabilities,
    jsErrors: MutableList<String>,
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue?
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
val mediaCaptureWebViewDeepCoverageSuite: JestSuiteNode = jestSuite("MediaCaptureWebViewDeepCoverageTest") {

    beforeEach {
        MediaCaptureManager.shared.reset()
        WebViewFeaturePluginRegistry.unregister(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)
        MediaCaptureManager.shared.reset()
    }

    it("covers NjsMediaCaptureBridge constructors, constraint dictionaries, track methods, and legacy getUserMedia", timeoutMs = 15_000L) {
        val provider = DeepFakeCaptureProvider()
        val manager = MediaCaptureManager { provider }
        val plugin = MediaCaptureWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-deep-cap-1",
            config = WebViewConfig(),
            workerEventEmitter = { pid, evt, payload ->
                runtime.dispatchWorkerPluginEvent(pid, evt, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createDeepCaptureRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA_CAPTURE to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { pid, cmd, payload ->
                WebViewFeaturePluginRegistry.find(pid)?.handleHostPluginRequest(cmd, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://deep-capture.test/index.html")
            val ctorChecks = runtime.evaluateJavaScript(
                """
                (function() {
                  function fails(fn) { try { fn(); return false; } catch (e) { return e.name || 'err'; } }
                  var res = [];
                  res.push(fails(function() { new MediaDeviceInfo(); }));
                  res.push(fails(function() { MediaDeviceInfo(); }));
                  res.push(fails(function() { new InputDeviceInfo(); }));
                  res.push(fails(function() { InputDeviceInfo(); }));
                  res.push(fails(function() { new MediaDevices(); }));
                  res.push(fails(function() { MediaDevices(); }));
                  res.push(fails(function() { new MediaStreamTrack(); }));
                  res.push(fails(function() { MediaStreamTrack(); }));
                  res.push(fails(function() { MediaStreamTrackEvent('x', {}); }));
                  res.push(fails(function() { new MediaStreamTrackEvent(); }));
                  res.push(fails(function() { new MediaStreamTrackEvent('addtrack', {}); }));
                  res.push(fails(function() { new MediaStream('bad'); }));
                  res.push(fails(function() { new MediaStream([123]); }));
                  res.push(fails(function() { navigator.getUserMedia({}, function(){}); }));
                  return res.join('|');
                })();
                """.trimIndent()
            ).second.orEmpty()
            expect(ctorChecks.split('|').all { it == "TypeError" }).toBe(true)

            // Enumerate + toJSON + getCapabilities (audio + video)
            runtime.evaluateJavaScript(
                """
                window.__devCap = '';
                navigator.mediaDevices.enumerateDevices().then(function(devs) {
                  var a = devs[0].toJSON();
                  var ac = devs[0].getCapabilities();
                  var vc = devs[1].getCapabilities();
                  window.__devCap = a.kind + '|' + ac.sampleRate.max + '|' + vc.width.max + '|' + vc.facingMode[0];
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__devCap").second).toEqual("audioinput|48000|1280|environment")

            // Empty getUserMedia({}) rejects with TypeError; OverconstrainedError carries constraint
            runtime.evaluateJavaScript(
                """
                window.__errs = [];
                navigator.mediaDevices.getUserMedia({}).catch(function(e) { window.__errs.push(e.name); });
                navigator.mediaDevices.getUserMedia({
                  audio: { deviceId: { exact: 'missing-mic' }, sampleRate: { ideal: 48000 }, echoCancellation: { exact: true } }
                }).catch(function(e) { window.__errs.push(e.name + ':' + e.constraint); });
                navigator.mediaDevices.getUserMedia({
                  video: { facingMode: { exact: 'user' }, width: { max: 1280 }, height: { min: 480 }, frameRate: { ideal: 30 } }
                }).catch(function(e) { window.__errs.push(e.name + ':' + e.constraint); });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__errs.join('|')").second)
                .toEqual("TypeError|OverconstrainedError:deviceId|OverconstrainedError:facingMode")

            // Complex constraint dicts + legacy navigator.webkitGetUserMedia + MediaStream/Track methods + TrackEvent
            runtime.evaluateJavaScript(
                """
                window.__deepTrack = '';
                navigator.webkitGetUserMedia(
                  {
                    audio: { deviceId: { ideal: 'mic-1' }, sampleRate: { ideal: 44100 }, channelCount: { ideal: 2 }, noiseSuppression: { ideal: true }, autoGainControl: { exact: false } },
                    video: { width: { ideal: 640 }, height: { ideal: 480 }, frameRate: { ideal: 30 }, facingMode: { ideal: 'environment' } }
                  },
                  function(stream) {
                    var tracks = stream.getTracks();
                    var a = tracks[0];
                    var v = tracks[1];
                    a.enabled = false;
                    var gotById = stream.getTrackById(a.id) === a;
                    var byCtorFromStream = new MediaStream(stream);
                    var byCtorFromArr = MediaStream([a, v]);
                    var ev = new MediaStreamTrackEvent('addtrack', { track: a, bubbles: true, cancelable: true, composed: true });
                    ev.preventDefault();
                    ev.stopPropagation();
                    ev.stopImmediatePropagation();
                    var endedFired = false;
                    a.onended = function() { endedFired = true; };
                    a.applyConstraints({ width: 320, muted: false, label: 'ok' }).then(function() {
                      var c = a.getConstraints();
                      var vs = v.getSettings();
                      var ac = a.getCapabilities();
                      var addFail = false;
                      var remFail = false;
                      try { stream.addTrack({}); } catch (e) { addFail = (e.name === 'TypeError'); }
                      try { stream.removeTrack({}); } catch (e) { remFail = (e.name === 'TypeError'); }
                      a.stop();
                      window.__deepTrack = [
                        gotById,
                        a.enabled,
                        ev.defaultPrevented,
                        c.width,
                        c.label,
                        vs.facingMode,
                        ac.sampleRate.max >= 48000,
                        byCtorFromStream.getTracks().length,
                        byCtorFromArr.getTracks().length,
                        addFail,
                        remFail,
                        endedFired
                      ].join('|');
                    });
                    window.__liveStream = stream;
                  },
                  function(err) { window.__deepTrack = 'ERR:' + err.name; }
                );
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__deepTrack").second)
                .toEqual("true|false|true|320|ok|environment|true|2|2|true|true|true")

            // getDisplayMedia with systemAudio + displaySurface
            runtime.evaluateJavaScript(
                """
                window.__dispOut = '';
                navigator.mediaDevices.getDisplayMedia({ audio: true, video: { displaySurface: 'browser' } }).then(function(ds) {
                  window.__dispOut = ds.getVideoTracks()[0].getSettings().displaySurface;
                  ds.getTracks().forEach(function(t) { t.stop(); });
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__dispOut").second).toEqual("browser")

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers NjsMediaRecorderBridge timeslice, requestData, error states, BlobEvent, and host plugin edge cases", timeoutMs = 15_000L) {
        val provider = DeepFakeCaptureProvider()
        val manager = MediaCaptureManager { provider }
        val plugin = MediaCaptureWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-deep-cap-2",
            config = WebViewConfig(),
            workerEventEmitter = { pid, evt, payload ->
                runtime.dispatchWorkerPluginEvent(pid, evt, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createDeepCaptureRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA_CAPTURE to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { pid, cmd, payload ->
                WebViewFeaturePluginRegistry.find(pid)?.handleHostPluginRequest(cmd, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://deep-recorder.test/index.html")
            // BlobEvent + MediaRecorder error paths
            val recErrs = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) { try { fn(); return 'ok'; } catch (e) { return e.name || 'err'; } }
                  var b = new Blob(['hi'], { type: 'text/plain' });
                  var be = new BlobEvent('dataavailable', { data: b, timecode: 42, bubbles: true, cancelable: true, composed: true });
                  be.preventDefault();
                  be.stopPropagation();
                  be.stopImmediatePropagation();
                  var s0 = new MediaStream();
                  var out = [
                    be.defaultPrevented,
                    be.timecode,
                    errName(function() { BlobEvent('x', { data: b }); }),
                    errName(function() { new BlobEvent(); }),
                    errName(function() { new BlobEvent('x', {}); }),
                    errName(function() { MediaRecorder(s0); }),
                    errName(function() { new MediaRecorder('not-stream'); }),
                    errName(function() { new MediaRecorder(s0, { mimeType: 'application/nope' }); })
                  ];
                  var inactiveRec = new MediaRecorder(s0, { bitsPerSecond: 64000 });
                  out.push(inactiveRec.audioBitsPerSecond);
                  out.push(inactiveRec.videoBitsPerSecond);
                  out.push(errName(function() { inactiveRec.start(); }));
                  out.push(errName(function() { inactiveRec.pause(); }));
                  out.push(errName(function() { inactiveRec.resume(); }));
                  out.push(errName(function() { inactiveRec.requestData(); }));
                  inactiveRec.stop();
                  return out.join('|');
                })();
                """.trimIndent()
            ).second
            expect(recErrs).toEqual("true|42|TypeError|TypeError|TypeError|TypeError|TypeError|NotSupportedError|64000|64000|InvalidStateError|InvalidStateError|InvalidStateError|InvalidStateError")

            // Timeslice recording + hasPendingAsyncWork + requestData + host session detach cleanup
            runtime.evaluateJavaScript(
                """
                window.__tsChunks = 0;
                window.__tsErrors = [];
                navigator.mediaDevices.getUserMedia({ audio: true }).then(function(stream) {
                  var r = new MediaRecorder(stream, { mimeType: 'audio/wav' });
                  r.ondataavailable = function(e) { if (e.data && e.data.size > 0) window.__tsChunks++; };
                  r.onerror = function(e) { window.__tsErrors.push(e.error.name); };
                  window.__tsRec = r;
                  r.start(10);
                  r.requestData();
                  try { r.start(); } catch (e) { window.__tsErrors.push(e.name); }
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(15f)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)
            delay(25L)
            runtime.stepPeriodicTick(15f)
            expect(runtime.evaluateJavaScript("window.__tsChunks >= 2").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__tsErrors.join(',')").second).toEqual("InvalidStateError")

            // Direct plugin edge-case requests
            expect(plugin.handleHostPluginRequest("unknownCmd", null, hostCtx)).toBeNull()
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_STOP_TRACK, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_SET_TRACK_ENABLED, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_CLONE_TRACK, null, hostCtx)?.get("ok")?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_CLONE_TRACK, BinaryValue.ofObject(mapOf("trackId" to BinaryValue.ofString("missing"))), hostCtx)?.get("ok")?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_START, null, hostCtx)?.get("ok")?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_PAUSE, BinaryValue.ofObject(mapOf("recorderId" to BinaryValue.ofString("missing"))), hostCtx)?.get("ok")?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_RESUME, BinaryValue.ofObject(mapOf("recorderId" to BinaryValue.ofString("missing"))), hostCtx)?.get("ok")?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_REQUEST_DATA, BinaryValue.ofObject(mapOf("recorderId" to BinaryValue.ofString("missing"))), hostCtx)?.get("ok")?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_STOP, BinaryValue.ofObject(mapOf("recorderId" to BinaryValue.ofString("missing"))), hostCtx)?.get("hasChunk")?.asBoolean()).toBe(false)

            provider.throwOnEnumerate = true
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_ENUMERATE_DEVICES, null, hostCtx)?.arrayElements).toEqual(emptyList<BinaryValue>())
            provider.throwOnEnumerate = false

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            // Detaching while recorder & track are still active exercises active cleanup in onHostSessionDetached
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
