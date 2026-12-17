package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave6MediaRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_MEDIA to true
    ),
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    MediaWebViewExtension.register()
    MediaWebViewFeaturePlugin.registerAlienExtensions()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun buildWave6Mp4Box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    val len = out.size
    out[0] = ((len ushr 24) and 0xFF).toByte()
    out[1] = ((len ushr 16) and 0xFF).toByte()
    out[2] = ((len ushr 8) and 0xFF).toByte()
    out[3] = (len and 0xFF).toByte()
    for (i in 0 until 4) out[4 + i] = type[i].code.toByte()
    payload.copyInto(out, 8)
    return out
}

private fun buildWave6PsshV1Box(): ByteArray {
    val payload = ByteArray(4 + 16 + 4 + 16 + 4)
    // version=1, flags=0
    payload[0] = 1
    // systemId (Common SystemID)
    for (i in 0 until 16) payload[4 + i] = (i + 1).toByte()
    // kidCount = 1
    payload[23] = 1
    // 16-byte KID
    for (i in 0 until 16) payload[24 + i] = (0xA0 + i).toByte()
    // dataSize = 0
    return buildWave6Mp4Box("pssh", payload)
}

@JestSuite
val wave6MediaEmeAndErrorsSuite: JestSuiteNode = jestSuite("Wave6MediaEmeAndErrorsTest") {

    it("covers EME ClearKey error branches, keyStatuses iteration, setMediaKeys, MediaEncryptedEvent/MediaKeyMessageEvent, and pssh encrypted event", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6MediaRuntime(jsErrors = jsErrors)
        try {
            val psshBytes = buildWave6PsshV1Box()
            val psshJsArray = psshBytes.joinToString(",") { (it.toInt() and 0xFF).toString() }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="v" width="320" height="180"></video>
                  <script>
                    window.__eme = {};
                    function syncErr(fn) {
                      try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                    }

                    var ee1 = new MediaEncryptedEvent('encrypted', { initDataType: 'cenc', initData: new Uint8Array([1, 2]).buffer });
                    var ee2 = MediaEncryptedEvent();
                    var kme1 = new MediaKeyMessageEvent('message', { messageType: 'license-request', message: new Uint8Array([3, 4]).buffer });
                    var kme2 = MediaKeyMessageEvent();
                    window.__eme.evtsOk = (ee1.initDataType === 'cenc') && (ee2.type === 'encrypted') &&
                      (kme1.messageType === 'license-request') && (kme2.message instanceof ArrayBuffer);

                    var v = document.getElementById('v');
                    Promise.all([
                      v.setMediaKeys({ fake: true }).catch(function(e) { return e.name; }),
                      navigator.requestMediaKeySystemAccess('', []).catch(function(e) { return e.name; }),
                      navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{}]).catch(function(e) { return e.name; }),
                      navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{ initDataTypes: ['unknown'] }]).catch(function(e) { return e.name; }),
                      navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{ sessionTypes: ['unknown'] }]).catch(function(e) { return e.name; }),
                      navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{ audioCapabilities: [{ contentType: 'audio/unknown' }] }]).catch(function(e) { return e.name; })
                    ]).then(function(errs) {
                      window.__eme.accessErrs = errs.join('|');
                      return navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{
                        label: 'ck-w6',
                        initDataTypes: ['cenc', 'keyids'],
                        sessionTypes: ['temporary', 'persistent-license'],
                        audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
                      }]);
                    }).then(function(access) {
                      window.__eme.cfgLabel = access.getConfiguration().label;
                      return access.createMediaKeys();
                    }).then(function(mk) {
                      window.__eme.badSessType = syncErr(function() { mk.createSession('invalid-type'); });
                      return Promise.all([
                        mk.setServerCertificate('bad').catch(function(e) { return e.name; }),
                        mk.setServerCertificate(new Uint8Array([1, 2, 3]))
                      ]).then(function(certRes) {
                        window.__eme.certRes = certRes.join('|');
                        return v.setMediaKeys(mk).then(function() { return mk; });
                      });
                    }).then(function(mk) {
                      var sess = mk.createSession('persistent-license');
                      window.__eme.sess = sess;
                      window.__eme.msgs = [];
                      sess.onmessage = function(ev) { window.__eme.msgs.push(ev.messageType); };
                      return Promise.all([
                        sess.generateRequest('bogus', new Uint8Array([1])).catch(function(e) { return e.name; }),
                        sess.generateRequest('cenc', new Uint8Array([])).catch(function(e) { return e.name; }),
                        sess.load('missing-id'),
                        sess.update('bad').catch(function(e) { return e.name; }),
                        sess.update(new Uint8Array([123, 125])).catch(function(e) { return e.name; }), // "{}" -> missing keys
                        sess.update(new TextEncoder().encode('{"keys":"bad"}')).catch(function(e) { return e.name; }),
                        sess.update(new TextEncoder().encode('{"keys":[]}')).catch(function(e) { return e.name; }),
                        sess.update(new TextEncoder().encode('{"keys":[{"kty":"RSA","k":"AQID","kid":"BAUG"}]}')).catch(function(e) { return e.name; }),
                        sess.update(new TextEncoder().encode('{"keys":[{"kty":"oct","k":"!!!","kid":"BAUG"}]}')).catch(function(e) { return e.name; }),
                        sess.update(new TextEncoder().encode('{"keys":[{"kty":"oct","k":"AQID","kid":"@@@"}]}')).catch(function(e) { return e.name; })
                      ]);
                    }).then(function(sessErrs) {
                      window.__eme.sessErrs = sessErrs.join('|');
                      var sess = window.__eme.sess;
                      var pssh = new Uint8Array([$psshJsArray]);
                      return sess.generateRequest('cenc', pssh).then(function() {
                        return sess.generateRequest('keyids', new Uint8Array([99, 100]));
                      }).then(function() {
                        var jwk = '{"keys":[{"kty":"oct","k":"AQIDBAUGBwgJCgsMDQ4PEA","kid":"oKGio6SlpqeorK2ur7CxsQ"}]}';
                        return sess.update(new TextEncoder().encode(jwk));
                      });
                    }).then(function() {
                      var ks = window.__eme.sess.keyStatuses;
                      var kCount = 0;
                      var vCount = 0;
                      var eCount = 0;
                      var kIt = ks.keys(); while (!kIt.next().done) kCount++;
                      var vIt = ks.values(); while (!vIt.next().done) vCount++;
                      var eIt = ks.entries(); while (!eIt.next().done) eCount++;
                      window.__eme.ksCounts = ks.size + '|' + kCount + '|' + vCount + '|' + eCount;
                      return window.__eme.sess.remove();
                    }).then(function() {
                      var firstVal = window.__eme.sess.keyStatuses.values().next().value;
                      window.__eme.releasedStatus = firstVal;
                      return window.__eme.sess.close();
                    }).then(function() {
                      return v.setMediaKeys(null);
                    }).then(function() {
                      window.__eme.done = true;
                    }).catch(function(e) {
                      window.__eme.unexpected = e.name + ':' + e.message;
                    });

                    // Also test pssh box inside MSE appendBuffer dispatching 'encrypted' on <video>
                    window.__eme.encryptedEvents = [];
                    v.addEventListener('encrypted', function(e) {
                      window.__eme.encryptedEvents.push(e.initDataType + ':' + new Uint8Array(e.initData).length);
                    });
                    var ms = new MediaSource();
                    v.src = URL.createObjectURL(ms);
                    ms.addEventListener('sourceopen', function() {
                      var sb = ms.addSourceBuffer('video/mp4; codecs="avc1.42E01E"');
                      sb.appendBuffer(new Uint8Array([$psshJsArray]));
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://eme-wave6.test/"
            )
            repeat(12) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__eme.unexpected || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__eme.evtsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__eme.accessErrs").second).toEqual(
                "TypeError|TypeError|NotSupportedError|NotSupportedError|NotSupportedError|NotSupportedError"
            )
            expect(runtime.evaluateJavaScript("window.__eme.cfgLabel").second).toEqual("ck-w6")
            expect(runtime.evaluateJavaScript("window.__eme.badSessType").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__eme.certRes").second).toEqual("TypeError|true")
            expect(runtime.evaluateJavaScript("window.__eme.sessErrs").second).toEqual(
                "NotSupportedError|TypeError|false|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError"
            )
            expect(runtime.evaluateJavaScript("window.__eme.ksCounts").second).toEqual("1|1|1|1")
            expect(runtime.evaluateJavaScript("window.__eme.releasedStatus").second).toEqual("released")
            expect(runtime.evaluateJavaScript("String(window.__eme.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__eme.msgs.length >= 2").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__eme.encryptedEvents.join(',')").second).toEqual("cenc:${psshBytes.size}")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers MSE MediaSource, SourceBuffer, and TimeRanges validation, errors, abort-while-updating, remove, and reopen", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave6MediaRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <video id="v1" width="320" height="180"></video>
                  <script>
                    window.__mse = {};
                    function syncErr(fn) {
                      try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                    }

                    var v1 = document.getElementById('v1');
                    var msClosed = MediaSource();
                    window.__mse.closedErrs = [
                      syncErr(function() { msClosed.duration = 5; }),
                      syncErr(function() { msClosed.addSourceBuffer('video/mp4; codecs="avc1.42E01E"'); }),
                      syncErr(function() { msClosed.endOfStream(); }),
                      syncErr(function() { msClosed.setLiveSeekableRange(0, 10); }),
                      syncErr(function() { msClosed.clearLiveSeekableRange(); }),
                      syncErr(function() { v1.buffered.start(0); }),
                      syncErr(function() { v1.buffered.end(0); })
                    ].join('|');

                    var ms1 = new MediaSource();
                    var ms2 = new MediaSource();
                    var url1 = URL.createObjectURL(ms1);
                    var url2 = URL.createObjectURL(ms2);
                    v1.src = url1;
                    // Attaching a second MediaSource detaches the first
                    v1.src = url2;
                    URL.revokeObjectURL(url1);

                    window.__mse.events = [];
                    ms2.addEventListener('sourceopen', function() {
                      window.__mse.openErrs = [
                        syncErr(function() { ms2.duration = -1; }),
                        syncErr(function() { ms2.addSourceBuffer(''); }),
                        syncErr(function() { ms2.addSourceBuffer('video/unknown-codec'); }),
                        syncErr(function() { ms2.endOfStream('bogus'); }),
                        syncErr(function() { ms2.setLiveSeekableRange(10, 5); }),
                        syncErr(function() { ms2.removeSourceBuffer({}); })
                      ].join('|');

                      ms2.setLiveSeekableRange(0, 20);
                      ms2.clearLiveSeekableRange();

                      var sb = ms2.addSourceBuffer('video/webm; codecs="vp8"');
                      var sbByStr = ms2.sourceBuffers['0'];
                      window.__mse.sbIndexOk = (sbByStr === sb);

                      sb.onabort = function() { window.__mse.events.push('abort'); };
                      sb.onupdateend = function() { window.__mse.events.push('updateend'); };
                      ms2.onsourceended = function() { window.__mse.events.push('sourceended'); };
                      v1.onerror = function() { window.__mse.events.push('el-error'); };

                      window.__mse.sbParamErrs = [
                        syncErr(function() { sb.mode = 'invalid'; }),
                        syncErr(function() { sb.timestampOffset = NaN; }),
                        syncErr(function() { sb.appendWindowStart = -1; }),
                        syncErr(function() { sb.appendWindowEnd = -1; }),
                        syncErr(function() { sb.appendBuffer('bad'); }),
                        syncErr(function() { sb.remove(-1, 2); }),
                        syncErr(function() { sb.remove(5, 2); })
                      ].join('|');

                      sb.mode = 'sequence';
                      sb.timestampOffset = 1.5;
                      sb.appendWindowStart = 0.5;
                      sb.appendWindowEnd = 10.0;

                      // Start updating and test updating guards + abort() while updating
                      sb.appendBuffer(new Uint8Array([1, 2, 3]));
                      window.__mse.updatingErrs = [
                        syncErr(function() { ms2.duration = 4; }),
                        syncErr(function() { ms2.endOfStream(); }),
                        syncErr(function() { sb.mode = 'segments'; }),
                        syncErr(function() { sb.timestampOffset = 0; }),
                        syncErr(function() { sb.appendWindowStart = 0; }),
                        syncErr(function() { sb.appendWindowEnd = 20; }),
                        syncErr(function() { sb.appendBuffer(new Uint8Array([4])); }),
                        syncErr(function() { sb.remove(0, 1); })
                      ].join('|');

                      sb.abort();
                      window.__mse.updatingAfterAbort = sb.updating;

                      // endOfStream('network') fires error on element & sourceended on MediaSource
                      ms2.endOfStream('network');
                      window.__mse.endedState = ms2.readyState;

                      // appendBuffer / remove while readyState === 'ended' reopens to 'open'
                      sb.remove(0, 1);
                      window.__mse.reopenedOnRemove = ms2.readyState;

                      // removeSourceBuffer + closed/removed errors
                      ms2.removeSourceBuffer(sb);
                      window.__mse.removedErrs = [
                        syncErr(function() { sb.appendBuffer(new Uint8Array([1])); }),
                        syncErr(function() { sb.remove(0, 1); }),
                        syncErr(function() { sb.abort(); })
                      ].join('|');
                    }, { once: true });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://mse-wave6.test/"
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__mse.closedErrs").second).toEqual(
                "InvalidStateError|InvalidStateError|InvalidStateError|InvalidStateError|InvalidStateError|IndexSizeError|IndexSizeError"
            )
            expect(runtime.evaluateJavaScript("window.__mse.openErrs").second).toEqual(
                "TypeError|TypeError|NotSupportedError|TypeError|TypeError|NotFoundError"
            )
            expect(runtime.evaluateJavaScript("String(window.__mse.sbIndexOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mse.sbParamErrs").second).toEqual(
                List(7) { "TypeError" }.joinToString("|")
            )
            expect(runtime.evaluateJavaScript("window.__mse.updatingErrs").second).toEqual(
                List(8) { "InvalidStateError" }.joinToString("|")
            )
            expect(runtime.evaluateJavaScript("String(window.__mse.updatingAfterAbort)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("window.__mse.endedState").second).toEqual("ended")
            expect(runtime.evaluateJavaScript("window.__mse.reopenedOnRemove").second).toEqual("open")
            expect(runtime.evaluateJavaScript("window.__mse.removedErrs").second).toEqual(
                "InvalidStateError|InvalidStateError|InvalidStateError"
            )
            expect(runtime.evaluateJavaScript("window.__mse.events.includes('abort')").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mse.events.includes('el-error')").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__mse.events.includes('sourceended')").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("throws NotSupportedError when constructing MediaSource or requesting EME with FEATURE_MEDIA disabled", timeoutMs = 15_000L) {
        val runtime = createWave6MediaRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to false)
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__mDisabled = {};
                  window.__mDisabled.supported = MediaSource.isTypeSupported('video/mp4; codecs="avc1.42E01E"');
                  try {
                    new MediaSource();
                    window.__mDisabled.msErr = '';
                  } catch (e) {
                    window.__mDisabled.msErr = e.name;
                  }
                  navigator.requestMediaKeySystemAccess('org.w3.clearkey', [{}]).catch(function(e) {
                    window.__mDisabled.emeErr = e.name;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://media-disabled.test/"
            )
            repeat(2) { runtime.stepPeriodicTick(5f) }
            val res = runtime.evaluateJavaScript(
                "window.__mDisabled.supported + '|' + window.__mDisabled.msErr + '|' + window.__mDisabled.emeErr"
            ).second
            expect(res).toEqual("false|NotSupportedError|NotSupportedError")
        } finally {
            runtime.dispose()
        }
    }
}
