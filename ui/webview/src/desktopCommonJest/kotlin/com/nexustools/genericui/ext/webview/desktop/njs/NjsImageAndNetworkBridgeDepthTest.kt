package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createImageNetTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList(),
    webMessagesToHost: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { msg -> webMessagesToHost.add(msg) },
        onHostBridgeCall = { name, payload -> "host:$name:$payload" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsImageAndNetworkBridgeDepthSuite: JestSuiteNode = jestSuite("NjsImageAndNetworkBridgeDepthTest") {

    it("imageBridgeCoversConstructorNaturalDimensionsAndDecode", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createImageNetTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="png-gen" width="16" height="16"></canvas>
                  <script>
                    const gen = document.getElementById('png-gen');
                    const gctx = gen.getContext('2d');
                    gctx.fillStyle = '#38bdf8';
                    gctx.fillRect(0, 0, 16, 16);
                    const pngDataUrl = gen.toDataURL('image/png');

                    const img = new Image(24, 24);
                    img.alt = 'avatar';
                    img.src = pngDataUrl;
                    window.__imgDecoded = false;
                    img.decode().then(() => { window.__imgDecoded = true; });
                    const badImg = new Image();
                    window.__badImgRejected = false;
                    badImg.decode().catch(() => { window.__badImgRejected = true; });

                    const opt = new Option('Label', 'val', true, true);
                    window.__imgRes = {
                      imgOk: img.complete && img.naturalWidth === 16 && img.naturalHeight === 16 && img.alt === 'avatar',
                      optOk: (opt instanceof HTMLOptionElement) && opt.text === 'Label' && opt.value === 'val' && opt.selected === true
                    };
                  </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://image.local/index.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__imgDecoded").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__badImgRejected").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__imgRes.imgOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__imgRes.optOk").second).toEqual("true")
        } finally {
            runtime.dispose()
        }
    }

    it("networkAndHostBridgeCoversHeadersBlobFileFormDataFetchXhrGenericUiAndIframes", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val consoleLogs = ArrayList<String>()
        val webMessages = ArrayList<String>()
        val runtime = createImageNetTestRuntime(
            jsErrors = jsErrors,
            consoleLogs = consoleLogs,
            webMessagesToHost = webMessages
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <form id="net-form">
                    <input name="user" value="alice" />
                    <input name="agree" type="checkbox" value="yes" checked />
                    <input name="off" value="ignored" disabled />
                    <textarea name="note">memo</textarea>
                    <select name="tags" multiple>
                      <option value="t1" selected>T1</option>
                      <option value="t2" selected>T2</option>
                    </select>
                  </form>
                  <iframe id="fr" srcdoc="<html><body><p id='fmsg'>inside</p><script>window.parent.__iframeLoaded = document.getElementById('fmsg').textContent;</script></body></html>"></iframe>
                  <script>
                    // 1. Console
                    console.debug('dbg');
                    console.info('inf');
                    console.log('lg', { a: 1 }, undefined, null);
                    console.warn('wrn');
                    console.assert(true, 'shouldNotLog');
                    console.assert(false, 'assertFailMsg');

                    // 2. Headers, Blob, File, FormData
                    const h = new Headers({ 'X-One': '1' });
                    h.append('X-One', '2');
                    h.set('X-Two', 'two');
                    const hClone = new Headers(h);
                    h.delete('X-Two');
                    let hIter = 0;
                    hClone.forEach(() => { hIter++; });

                    const blob = new Blob(['hello ', new Uint8Array([119, 111, 114, 108, 100])], { type: 'text/plain' });
                    const subBlob = blob.slice(6, 11, 'text/slice');
                    const file = new File(['abc'], 'note.txt', { type: 'text/plain', lastModified: 12345 });
                    window.__blobText = '';
                    subBlob.text().then(t => { window.__blobText = t + ':' + subBlob.type + ':' + file.name + ':' + file.lastModified; });
                    subBlob.arrayBuffer().then(ab => { window.__blobAbLen = ab.byteLength; });

                    const fd = new FormData(document.getElementById('net-form'));
                    fd.append('extra', 'e1');
                    fd.set('user', 'bob');
                    const fdOk = fd.get('user') === 'bob' &&
                      fd.get('agree') === 'yes' &&
                      !fd.has('off') &&
                      fd.getAll('tags').join(',') === 't1,t2' &&
                      fd.get('note') === 'memo';

                    // 3. Request, Response, fetch (data:, blob:, aborted)
                    const directResp = Response.json({ ok: true, n: 7 });
                    window.__directJson = '';
                    directResp.clone().json().then(d => { window.__directJson = d.ok + ':' + d.n; });

                    const fetchUrl = URL.createObjectURL(new Blob(['{"msg":"fetched"}'], { type: 'application/json' }));
                    window.__fetchRes = '';
                    fetch(new Request(fetchUrl, { method: 'GET', headers: { 'Accept': 'application/json' } }))
                      .then(r => r.json())
                      .then(d => { window.__fetchRes = d.msg; URL.revokeObjectURL(fetchUrl); });

                    window.__fetchAborted = false;
                    fetch('data:text/plain,ok', { signal: AbortSignal.abort('cancelled') }).catch(err => {
                      window.__fetchAborted = (err.name === 'AbortError');
                    });

                    // 4. XMLHttpRequest (sync, async json, abort)
                    const xhrSync = new XMLHttpRequest();
                    xhrSync.open('GET', 'data:text/plain,syncPayload', false);
                    xhrSync.setRequestHeader('X-Test', 'yes');
                    xhrSync.send();

                    const xhrAsync = new XMLHttpRequest();
                    xhrAsync.responseType = 'json';
                    window.__xhrAsyncVal = '';
                    xhrAsync.onload = () => { window.__xhrAsyncVal = xhrAsync.response.k + '|' + xhrAsync.getResponseHeader('content-type'); };
                    xhrAsync.open('GET', 'data:application/json,{"k":"v"}', true);
                    xhrAsync.send();

                    const xhrAbort = new XMLHttpRequest();
                    let xhrAborted = false;
                    xhrAbort.onabort = () => { xhrAborted = true; };
                    xhrAbort.open('GET', 'data:text/plain,x', true);
                    xhrAbort.abort();

                    // 5. genericUi host <-> guest bridge & window.postMessage
                    genericUi.registerCommunicationFunction('guestEcho', payload => 'guest:' + payload);
                    const hostReply = genericUi.callCommunicationFunction('ping', '123', res => { window.__cbHostReply = res; });
                    genericUi.postMessage('helloHost');
                    genericUi.onMessage = msg => { window.__fromHostCb = msg; };
                    window.__winMessages = [];
                    window.addEventListener('message', ev => { window.__winMessages.push(ev.data + '@' + ev.origin); });
                    window.postMessage('selfMsg', '*');

                    window.__netSummary = [
                      h.get('x-one') === '1, 2' && hIter === 2,
                      fdOk,
                      xhrSync.readyState === 4 && xhrSync.status === 200 && xhrSync.responseText === 'syncPayload',
                      xhrAborted,
                      typeof WebSocket === 'undefined',
                      genericUi.capabilities.engineName === 'Alien+NJS' && genericUi.capabilities.notifications === false,
                      hostReply
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://net.local/index.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__netSummary").second).toEqual(
                "true|true|true|true|true|true|host:ping:123"
            )
            expect(runtime.evaluateJavaScript("window.__cbHostReply").second).toEqual("host:ping:123")
            expect(runtime.evaluateJavaScript("window.__blobText").second).toEqual("world:text/slice:note.txt:12345")
            expect(runtime.evaluateJavaScript("window.__blobAbLen").second).toEqual("5")
            expect(runtime.evaluateJavaScript("window.__directJson").second).toEqual("true:7")
            expect(runtime.evaluateJavaScript("window.__fetchRes").second).toEqual("fetched")
            expect(runtime.evaluateJavaScript("window.__fetchAborted").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__xhrAsyncVal").second).toEqual("v|application/json")
            expect(runtime.evaluateJavaScript("window.__iframeLoaded").second).toEqual("inside")
            expect(runtime.evaluateJavaScript("document.getElementById('fr').contentDocument.getElementById('fmsg').textContent").second).toEqual("inside")
            expect(webMessages).toEqual(listOf("helloHost"))
            expect(consoleLogs.any { it.contains("assertFailMsg") }).toBe(true)
            expect(consoleLogs.none { it.contains("shouldNotLog") }).toBe(true)

            // Host -> Guest communication function + host message delivery
            val guestCall = runtime.callGuestCommunicationFunction("guestEcho", "abc")
            expect(guestCall).toEqual(true to "guest:abc")
            runtime.evaluateJavaScript("genericUi.unregisterCommunicationFunction('guestEcho');")
            expect(runtime.callGuestCommunicationFunction("guestEcho", "abc")).toEqual(false to null)

            runtime.deliverHostMessage("fromHostPayload")
            expect(runtime.evaluateJavaScript("window.__fromHostCb").second).toEqual("fromHostPayload")
            val winMsgs = runtime.evaluateJavaScript("window.__winMessages.join('|')").second.orEmpty()
            expect(winMsgs.contains("selfMsg@https://net.local")).toBe(true)
            expect(winMsgs.contains("fromHostPayload@genericui://host")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("coreCapabilityFlagsEnforced", timeoutMs = 20_000L) {
        val runtime = createImageNetTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_CANVAS2D to false,
                WebViewCapabilities.FEATURE_STORAGE to false,
                WebViewCapabilities.FEATURE_SHADOW_DOM to false,
                WebViewCapabilities.FEATURE_IFRAMES to false
            )
        )
        try {
            runtime.loadHtml(
                "<html><body><canvas id='c'></canvas><div id='sh'></div><iframe id='f' srcdoc='<p>hi</p>'></iframe></body></html>",
                "https://cap.local/"
            )
            val res = runtime.evaluateJavaScript(
                """
                (function () {
                  var c = document.getElementById('c');
                  var storageErr = false;
                  try { localStorage.setItem('k', 'v'); } catch (e) { storageErr = true; }
                  var shadowErr = false;
                  try { document.getElementById('sh').attachShadow({ mode: 'open' }); } catch (e) { shadowErr = true; }
                  var fr = document.getElementById('f');
                  return [
                    c.getContext('2d') === null,
                    storageErr,
                    shadowErr,
                    fr.contentDocument === null && fr.contentWindow === null
                  ].join('|');
                })();
                """.trimIndent()
            )
            expect(res.second).toEqual("true|true|true|true")
        } finally {
            runtime.dispose()
        }
    }
}
