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

private class Wave10FakeCaptureProvider : MediaCaptureProvider {
    override val backendId: String = "w10-fake-capture"
    override val isSupported: Boolean = true
    override val supportsDisplayCapture: Boolean = true

    var throwRuntimeOnUserMedia: Boolean = false
    var throwOnStop: Boolean = false
    var listener: (() -> Unit)? = null
    private var seq = 1

    private val cam = MediaDeviceDescriptor(
        deviceId = "cam-w10",
        kind = MediaDeviceKind.VIDEO_INPUT,
        label = "W10 Cam",
        groupId = "g1",
        isDefault = true,
        supportedWidths = listOf(640),
        supportedHeights = listOf(480),
        maxFrameRate = 30.0
    )

    private val mic = MediaDeviceDescriptor(
        deviceId = "mic-w10",
        kind = MediaDeviceKind.AUDIO_INPUT,
        label = "W10 Mic",
        groupId = "g1",
        isDefault = true,
        supportedSampleRates = listOf(48000),
        maxChannelCount = 2
    )

    override fun enumerateDevices(): List<MediaDeviceDescriptor> = listOf(mic, cam)
    override fun checkAudioPermission(): PermissionStatus = PermissionStatus.GRANTED
    override fun checkVideoPermission(): PermissionStatus = PermissionStatus.GRANTED

    override suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        if (throwRuntimeOnUserMedia) error("Simulated native user media failure")
        val out = ArrayList<CapturedMediaTrack>()
        if (constraints.audioEnabled) {
            val tid = "w10-a-${seq++}"
            out.add(
                CapturedMediaTrack(
                    id = tid,
                    kind = CapturedTrackKind.AUDIO,
                    label = mic.label,
                    deviceId = mic.deviceId,
                    sampleRate = 48000,
                    channelCount = 1,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.AUDIO,
                            timestampUs = 1000L,
                            pcm16Samples = ShortArray(120) { 10 },
                            sampleRate = 48000,
                            channelCount = 1
                        )
                    },
                    onStopAction = { if (throwOnStop) error("Simulated track stop failure") }
                )
            )
        }
        if (constraints.videoEnabled) {
            val tid = "w10-v-${seq++}"
            out.add(
                CapturedMediaTrack(
                    id = tid,
                    kind = CapturedTrackKind.VIDEO,
                    label = cam.label,
                    deviceId = cam.deviceId,
                    width = 640,
                    height = 480,
                    frameRate = 30.0,
                    frameReader = {
                        CapturedMediaFrame(
                            trackId = tid,
                            kind = CapturedTrackKind.VIDEO,
                            timestampUs = 2000L,
                            width = 640,
                            height = 480,
                            rgbaBytes = ByteArray(64) { 1 }
                        )
                    },
                    onStopAction = { if (throwOnStop) error("Simulated track stop failure") }
                )
            )
        }
        return out
    }

    override suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack> {
        val tid = "w10-d-${seq++}"
        return listOf(
            CapturedMediaTrack(
                id = tid,
                kind = CapturedTrackKind.VIDEO,
                label = "W10 Display",
                deviceId = "disp-w10",
                width = 640,
                height = 480,
                frameRate = 30.0,
                frameReader = { null },
                onStopAction = { if (throwOnStop) error("Simulated display stop failure") }
            )
        )
    }

    override fun addDeviceChangeListener(listener: () -> Unit): Disposable {
        this.listener = listener
        return object : Disposable {
            override var isDisposed: Boolean = false
            override fun dispose() {
                isDisposed = true
            }
        }
    }

    override fun dispose() {}
}

private fun createW10CaptureRuntime(
    jsErrors: MutableList<String>,
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_MEDIA_CAPTURE to true
        ),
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
val wave10MediaCaptureWebViewSuite: JestSuiteNode = jestSuite("Wave10MediaCaptureWebViewTest") {

    beforeEach {
        MediaCaptureManager.shared.reset()
        WebViewFeaturePluginRegistry.unregister(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID)
        MediaCaptureManager.shared.reset()
    }

    it("covers NjsMediaCaptureBridge ctor names, host exceptions, track clone/stop fallbacks, and missing globals", timeoutMs = 20_000L) {
        val provider = Wave10FakeCaptureProvider()
        val manager = MediaCaptureManager { provider }
        val plugin = MediaCaptureWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        var throwEnum = false
        var throwUserMedia = false
        var throwTrackCtrl = false
        var throwClone = false

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-cap-w10-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        // Second attach exercises stale duplicate listener disposal
        val hostCtx2 = WebViewHostPluginContext(
            webViewId = "wv-cap-w10-1b",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        plugin.onHostSessionAttached(hostCtx2)

        val jsErrors = ArrayList<String>()
        runtime = createW10CaptureRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (reqPluginId == MediaCaptureWebViewFeaturePlugin.PLUGIN_ID) {
                when (command) {
                    MediaCaptureWebViewFeaturePlugin.CMD_ENUMERATE_DEVICES -> if (throwEnum) error("enum boom")
                    MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA -> if (throwUserMedia) error("gum boom")
                    MediaCaptureWebViewFeaturePlugin.CMD_SET_TRACK_ENABLED,
                    MediaCaptureWebViewFeaturePlugin.CMD_STOP_TRACK -> if (throwTrackCtrl) error("track boom")
                    MediaCaptureWebViewFeaturePlugin.CMD_CLONE_TRACK -> if (throwClone) error("clone boom")
                }
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://cap-w10.test/1")
            runtime.stepPeriodicTick(5f)

            val namesAndErrors = runtime.evaluateJavaScript(
                """
                (function() {
                  function errName(fn) { try { fn(); return ''; } catch(e) { return e && e.name ? e.name : String(e); } }
                  var namesOk = [
                    InputDeviceInfo.name === 'InputDeviceInfo',
                    MediaDevices.name === 'MediaDevices',
                    MediaStreamTrack.name === 'MediaStreamTrack',
                    MediaStream.name === 'MediaStream',
                    MediaStreamTrackEvent.name === 'MediaStreamTrackEvent',
                    MediaDeviceInfo.name === 'MediaDeviceInfo',
                    navigator.mediaDevices.enumerateDevices.name === 'enumerateDevices'
                  ].every(Boolean);

                  var badStreamErr = errName(function() { new MediaStream(123); });

                  window.__w10cap = { legacyErrName: '', deviceChangedFallback: false };
                  navigator.getUserMedia({}, function(){}, function(err) {
                    window.__w10cap.legacyErrName = err && err.name ? err.name : String(err);
                  });

                  return namesOk + '|' + badStreamErr;
                })()
                """.trimIndent()
            )
            expect(namesAndErrors.second).toEqual("true|TypeError")
            expect(runtime.evaluateJavaScript("window.__w10cap.legacyErrName").second).toEqual("TypeError")

            // Ensure capture provider is initialized so its devicechange listener hook is active
            plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_ENUMERATE_DEVICES,
                null,
                hostCtx
            )

            // Device change event when globalThis.Event is deleted -> fallback object
            runtime.evaluateJavaScript(
                """
                window.__savedEvt = globalThis.Event;
                delete globalThis.Event;
                navigator.mediaDevices.ondevicechange = function(ev) {
                  window.__w10cap.deviceChangedFallback = (ev && ev.type === 'devicechange');
                };
                """.trimIndent()
            )
            try {
                provider.listener?.invoke()
                runtime.stepPeriodicTick(5f)
            } finally {
                runtime.evaluateJavaScript("if (window.__savedEvt) globalThis.Event = window.__savedEvt;")
            }
            expect(runtime.evaluateJavaScript("String(window.__w10cap.deviceChangedFallback)").second).toEqual("true")

            // getDisplayMedia() with null/undefined constraints + getUserMedia({ video: true }) + empty deviceId constraint dict
            runtime.evaluateJavaScript(
                """
                window.__w10streams = { disp: 0, vid: 0, emptyDict: 0 };
                navigator.mediaDevices.getDisplayMedia().then(function(s) {
                  window.__w10streams.disp = s.getTracks().length;
                });
                navigator.mediaDevices.getUserMedia({ video: true }).then(function(s) {
                  window.__w10streams.vid = s.getVideoTracks().length;
                  window.__w10track = s.getVideoTracks()[0];
                });
                navigator.mediaDevices.getUserMedia({ video: { deviceId: {} } }).then(function(s) {
                  window.__w10streams.emptyDict = s.getTracks().length;
                });
                """.trimIndent()
            )
            repeat(5) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__w10streams.disp + '|' + window.__w10streams.vid + '|' + window.__w10streams.emptyDict").second)
                .toEqual("1|1|1")

            // Host throwing exceptions on enumerateDevices, getUserMedia (also with DOMException deleted), track.enabled, track.clone, track.stop
            throwEnum = true
            throwUserMedia = true
            throwTrackCtrl = true
            throwClone = true
            runtime.evaluateJavaScript(
                """
                window.__w10errs = { enumErr: '', gumErr: '', localCloneOk: false };
                var savedDomEx = globalThis.DOMException;
                delete globalThis.DOMException;
                navigator.mediaDevices.enumerateDevices().catch(function(e) {
                  window.__w10errs.enumErr = e && e.name ? e.name : String(e);
                });
                navigator.mediaDevices.getUserMedia({ audio: true }).catch(function(e) {
                  window.__w10errs.gumErr = e && e.name ? e.name : String(e);
                  globalThis.DOMException = savedDomEx;
                });
                window.__w10track.enabled = false;
                var localClone = window.__w10track.clone();
                window.__w10errs.localCloneOk = (localClone.id === window.__w10track.id + '-clone' && localClone.kind === 'video');
                window.__w10track.stop();
                """.trimIndent()
            )
            repeat(5) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__w10errs.enumErr").second).toEqual("NotReadableError")
            expect(runtime.evaluateJavaScript("window.__w10errs.gumErr").second).toEqual("NotReadableError")
            expect(runtime.evaluateJavaScript("String(window.__w10errs.localCloneOk)").second).toEqual("true")

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            plugin.onHostSessionDetached(hostCtx2)
            runtime.dispose()
        }
    }

    it("covers NjsMediaRecorderBridge fallbacks, host errors, and MediaCaptureWebViewFeaturePlugin error/catch branches", timeoutMs = 20_000L) {
        val provider = Wave10FakeCaptureProvider()
        val manager = MediaCaptureManager { provider }
        val plugin = MediaCaptureWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        var forceNullRecorderStart = false
        var throwOnRequestData = false

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-cap-w10-2",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createW10CaptureRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (reqPluginId == MediaCaptureWebViewFeaturePlugin.PLUGIN_ID) {
                if (command == MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_START && forceNullRecorderStart) {
                    return@createW10CaptureRuntime null
                }
                if (command == MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_REQUEST_DATA && throwOnRequestData) {
                    error("simulated requestData failure")
                }
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://cap-w10.test/2")
            runtime.stepPeriodicTick(5f)

            // 1. BlobEvent without timecode, MediaRecorder names & explicit audioBitsPerSecond/videoBitsPerSecond
            runtime.evaluateJavaScript(
                """
                window.__w10rec = { namesOk: false, bpsOk: false, startErr: '', domFallback: '', recErrEvt: false, blobFallbackOk: false };
                navigator.mediaDevices.getUserMedia({ audio: true, video: false }).then(function(stream) {
                  window.__w10recStream = stream;
                  var be = new BlobEvent('dataavailable', { data: new Blob(['abc']) });
                  window.__w10rec.namesOk = (BlobEvent.name === 'BlobEvent' && MediaRecorder.name === 'MediaRecorder' && MediaRecorder.isTypeSupported.name === 'isTypeSupported' && be.timecode >= 0);

                  var rec = new MediaRecorder(stream, { audioBitsPerSecond: 64000, videoBitsPerSecond: 500000 });
                  window.__w10rec.bpsOk = (rec.audioBitsPerSecond === 64000 && rec.videoBitsPerSecond === 500000);
                  window.__w10recorder = rec;
                });
                """.trimIndent()
            )
            repeat(5) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__w10rec.namesOk + '|' + window.__w10rec.bpsOk").second).toEqual("true|true")

            // 2. Host returning null on recorder start -> NotSupportedError; DOMException fallback when deleted
            forceNullRecorderStart = true
            runtime.evaluateJavaScript(
                """
                var savedDomEx2 = globalThis.DOMException;
                delete globalThis.DOMException;
                try {
                  window.__w10recorder.pause();
                } catch (e1) {
                  window.__w10rec.domFallback = e1 && e1.name ? e1.name : String(e1);
                }
                try {
                  window.__w10recorder.start();
                } catch (e2) {
                  window.__w10rec.startErr = e2 && e2.name ? e2.name : String(e2);
                }
                globalThis.DOMException = savedDomEx2;
                """.trimIndent()
            )
            expect(runtime.evaluateJavaScript("window.__w10rec.domFallback").second).toEqual("InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__w10rec.startErr").second).toEqual("NotSupportedError")
            forceNullRecorderStart = false

            // 3. Start recorder, trigger requestData host throw (dispatchRecorderError), then delete Blob during stop() for fallback blob
            runtime.evaluateJavaScript(
                """
                window.__w10recorder.onerror = function(ev) {
                  window.__w10rec.recErrEvt = !!(ev && ev.error);
                };
                window.__w10recorder.ondataavailable = function(ev) {
                  if (ev && ev.data && typeof ev.data.size === 'number') {
                    window.__w10rec.blobFallbackOk = (ev.data.size >= 0 && typeof ev.data.type === 'string');
                  }
                };
                window.__w10recorder.start();
                """.trimIndent()
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }

            throwOnRequestData = true
            runtime.evaluateJavaScript("window.__w10recorder.requestData();")
            repeat(3) { runtime.stepPeriodicTick(5f) }
            throwOnRequestData = false
            expect(runtime.evaluateJavaScript("String(window.__w10rec.recErrEvt)").second).toEqual("true")

            runtime.evaluateJavaScript(
                """
                window.__savedBlobRec = globalThis.Blob;
                delete globalThis.Blob;
                window.__w10recorder.stop();
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            runtime.evaluateJavaScript("if (window.__savedBlobRec) globalThis.Blob = window.__savedBlobRec;")
            expect(runtime.evaluateJavaScript("String(window.__w10rec.blobFallbackOk)").second).toEqual("true")

            // 4. Plugin-level edge cases: hasPendingAsyncWork(unused), parseConstraints(null, true/false),
            //    runtime exception during getUserMedia, recorder pause/resume/requestData/stop errors, throwing track.stop
            val unusedRuntime = createW10CaptureRuntime(jsErrors) { _, _, _ -> null }
            try {
                expect(plugin.hasPendingAsyncWork(unusedRuntime)).toBe(false)
            } finally {
                unusedRuntime.dispose()
            }

            expect(
                plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_GET_DISPLAY_MEDIA, null, hostCtx)
                    ?.get("ok")?.asBoolean(false)
            ).toBe(true)
            expect(
                plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA, null, hostCtx)
                    ?.get("ok")?.asBoolean(true)
            ).toBe(false)

            provider.throwRuntimeOnUserMedia = true
            val gumCrashRes = plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA,
                BinaryValue.ofObject(linkedMapOf("audioEnabled" to BinaryValue.ofBoolean(true))),
                hostCtx
            )
            expect(gumCrashRes?.get("errorName")?.asString()).toEqual(MediaCaptureException.NOT_READABLE_ERROR)
            provider.throwRuntimeOnUserMedia = false

            // Start a host recorder directly, pause it twice (second pause catches MediaCaptureException), stop twice, etc.
            val gumOk = plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA,
                BinaryValue.ofObject(linkedMapOf("audioEnabled" to BinaryValue.ofBoolean(true))),
                hostCtx
            )!!
            val trackId = gumOk["tracks"]!!.arrayElements.first()["id"]!!.asString()!!
            val recStart = plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_START,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "trackIds" to BinaryValue.ofArray(listOf(BinaryValue.ofString(trackId))),
                        "mimeType" to BinaryValue.ofString("audio/wav")
                    )
                ),
                hostCtx
            )!!
            val rid = recStart["recorderId"]!!.asString()!!
            val ridPayload = BinaryValue.ofObject(linkedMapOf("recorderId" to BinaryValue.ofString(rid)))

            // Invalid mimeType in CMD_RECORDER_START hits MediaCaptureException catch
            val badStart = plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_START,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "trackIds" to BinaryValue.ofArray(listOf(BinaryValue.ofString(trackId))),
                        "mimeType" to BinaryValue.ofString("video/invalid-w10")
                    )
                ),
                hostCtx
            )
            expect(badStart?.get("ok")?.asBoolean(true)).toBe(false)

            // Resume while recording and pause while already paused are idempotent on MediaRecordingSession (ok == true)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_RESUME, ridPayload, hostCtx)?.get("ok")?.asBoolean(false)).toBe(true)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_PAUSE, ridPayload, hostCtx)?.get("ok")?.asBoolean(false)).toBe(true)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_PAUSE, ridPayload, hostCtx)?.get("ok")?.asBoolean(false)).toBe(true)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_RESUME, ridPayload, hostCtx)?.get("ok")?.asBoolean(false)).toBe(true)
            plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_REQUEST_DATA, ridPayload, hostCtx)
            plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_REQUEST_DATA, ridPayload, hostCtx)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_STOP, ridPayload, hostCtx)?.get("ok")?.asBoolean(false)).toBe(true)
            // Unknown / already-stopped recorder IDs return ok == false
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_PAUSE, ridPayload, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_RESUME, ridPayload, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_REQUEST_DATA, ridPayload, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)

            // Throwing track.stop during CMD_STOP_TRACK & CMD_STOP_DOCUMENT_RESOURCES & onHostSessionDetached
            provider.throwOnStop = true
            expect(
                plugin.handleHostPluginRequest(
                    MediaCaptureWebViewFeaturePlugin.CMD_STOP_TRACK,
                    BinaryValue.ofObject(linkedMapOf("trackId" to BinaryValue.ofString(trackId))),
                    hostCtx
                )?.asBoolean()
            ).toBe(true)

            // Allocate one more track so CMD_STOP_DOCUMENT_RESOURCES hits throwing track.stop
            plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA,
                BinaryValue.ofObject(linkedMapOf("audioEnabled" to BinaryValue.ofBoolean(true))),
                hostCtx
            )
            expect(
                plugin.handleHostPluginRequest(
                    MediaCaptureWebViewFeaturePlugin.CMD_STOP_DOCUMENT_RESOURCES,
                    null,
                    hostCtx
                )?.asBoolean()
            ).toBe(true)

            // Allocate one more track for onHostSessionDetached throwing track.stop
            plugin.handleHostPluginRequest(
                MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA,
                BinaryValue.ofObject(linkedMapOf("audioEnabled" to BinaryValue.ofBoolean(true))),
                hostCtx
            )
            plugin.onHostSessionDetached(hostCtx)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            provider.throwOnStop = false
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
