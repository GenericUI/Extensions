package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.http.KNodeHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.Volatile

private class NjsNetLoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    @Volatile var lastBody: String = ""
}

private inline fun withNjsNetLoopbackServer(
    block: (port: Int, state: NjsNetLoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = NjsNetLoopbackState()
    val loop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf -> for (b in buf.toByteArray()) chunks.add(b) }
        req.onEnd {
            state.lastBody = chunks.toByteArray().decodeToString()
            res.statusCode = 200
            res.setHeader("content-type", "application/json")
            res.setHeader("x-custom", "val-1")
            res.end(KNodeBuffer.from("""{"echo":${state.lastBody.length},"ok":true}"""))
        }
    }
    val job = CoroutineScope(Dispatchers.Default).launch {
        try {
            loop.withCurrent {
                server.listen(0, "127.0.0.1") { state.listenPort = server.address()?.port ?: 0 }
                loop.run()
            }
        } catch (t: Throwable) {
            state.serverError = t
        }
    }
    try {
        runBlocking {
            var waited = 0L
            while (state.listenPort == 0 && state.serverError == null && waited < 5_000L) {
                delay(10L)
                waited += 10L
            }
        }
        expect(state.serverError).toBeNull()
        expect(state.listenPort > 0).toBe(true)
        block(state.listenPort, state)
    } finally {
        try { server.close() } catch (_: Throwable) {}
        try { loop.stop(0) } catch (_: Throwable) {}
        job.cancel()
    }
}

private fun createNjsNetBomRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsNetworkBomAndCssomDepthSuite: JestSuiteNode = jestSuite("NjsNetworkBomAndCssomDepthTest") {

    it("coversFormDataFileReaderBlobFileHeadersReadableStreamFetchAndXhr", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createNjsNetBomRuntime(jsErrors)
        try {
            withNjsNetLoopbackServer { port, state ->
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <form id="f1">
                        <input type="text" name="user" value="alice"/>
                        <input type="checkbox" name="cb" value="yes" checked/>
                        <input type="radio" name="rad" value="r1" checked/>
                        <textarea name="bio">hello</textarea>
                        <select name="sel"><option value="s1" selected>S1</option></select>
                        <select name="msel" multiple>
                          <option value="m1" selected>M1</option>
                          <option value="m2" selected>M2</option>
                        </select>
                      </form>
                    </body></html>
                    """.trimIndent(),
                    "http://127.0.0.1:$port/"
                )
                runtime.evaluateJavaScript(
                    """
                    (function() {
                      var f1 = document.getElementById('f1');
                      var fd = new FormData(f1);
                      fd.append('extra', '1');
                      fd.append('extra', '2');
                      fd.set('user', 'bob');
                      var fdPairs = [];
                      for (var pair of fd) fdPairs.push(pair[0] + '=' + pair[1]);
                      var fdKeys = Array.from(fd.keys());
                      var fdVals = Array.from(fd.values());
                      var fdEntries = Array.from(fd.entries());
                      var fdForEach = 0;
                      fd.forEach(function() { fdForEach++; });
                      var extraAll = fd.getAll('extra');
                      var hasExtra = fd.has('extra');
                      fd.delete('extra');

                      var h1 = new Headers([['X-One', '1'], ['X-One', '2']]);
                      var h2 = new Headers(new Map([['X-Map', 'm']]));
                      h2.append('X-One', 'a');
                      h2.set('X-Map', 'm2');
                      var hKeys = Array.from(h1.keys());
                      var hVals = Array.from(h1.values());
                      var hEnt = Array.from(h1.entries());
                      var hCnt = 0;
                      h1.forEach(function() { hCnt++; });
                      h1.delete('x-one');

                      var file = new File(['hello-file'], 'note.txt', { type: 'text/plain' });
                      var sliced = file.slice(0, 5, 'text/plain');

                      var frText = new FileReader();
                      var frUrl = new FileReader();
                      var frBuf = new FileReader();
                      var frAbort = new FileReader();
                      var r = {
                        fdOk: (fd.get('user') === 'bob' && fd.get('cb') === 'yes' && fd.get('rad') === 'r1' &&
                          fd.get('bio') === 'hello' && fd.get('sel') === 's1' && fd.getAll('msel').length === 2 &&
                          extraAll.length === 2 && hasExtra && !fd.has('extra') &&
                          fdKeys.length === fdVals.length && fdEntries.length === fdForEach && fdPairs.length >= 6),
                        hdrOk: (h2.get('x-map') === 'm2' && hKeys.length === 1 && hVals.length === 1 && hEnt.length === 1 && hCnt === 1 && !h1.has('x-one')),
                        fileOk: (file.name === 'note.txt' && file.size === 10 && sliced.size === 5),
                        frText: '',
                        frUrl: '',
                        frBufLen: 0,
                        frAborted: false,
                        streamFetchDone: false,
                        xhrDone: false
                      };

                      frText.onload = function() { r.frText = frText.result; };
                      frUrl.onload = function() { r.frUrl = frUrl.result; };
                      frBuf.onload = function() { r.frBufLen = frBuf.result ? frBuf.result.byteLength : 0; };
                      frAbort.onabort = function() { r.frAborted = true; };
                      frText.readAsText(file);
                      frUrl.readAsDataURL(sliced);
                      frBuf.readAsArrayBuffer(file);
                      frAbort.readAsText(file);
                      frAbort.abort();

                      var stream = new ReadableStream({
                        start: function(ctrl) {
                          ctrl.enqueue(new TextEncoder().encode('stream-'));
                          ctrl.enqueue(new TextEncoder().encode('payload'));
                          ctrl.close();
                        }
                      });
                      fetch('http://127.0.0.1:$port/stream', { method: 'POST', body: stream })
                        .then(function(resp) { return resp.json(); })
                        .then(function(json) {
                          r.streamEcho = json.echo;
                          r.streamFetchDone = true;
                        });

                      var xhr = new XMLHttpRequest();
                      xhr.open('POST', 'http://127.0.0.1:$port/xhr', true);
                      xhr.responseType = 'json';
                      xhr.setRequestHeader('X-Test', '1');
                      xhr.onload = function() {
                        r.xhrEcho = xhr.response ? xhr.response.echo : -1;
                        r.xhrHdr = xhr.getResponseHeader('x-custom') || '';
                        r.xhrAllHdrs = xhr.getAllResponseHeaders() || '';
                        r.xhrDone = true;
                      };
                      xhr.send('xhr-body');
                      window.__nb = r;
                    })();
                    """.trimIndent()
                )
                runBlocking {
                    for (i in 0 until 150) {
                        runtime.stepPeriodicTick(16f)
                        val done = runtime.evaluateJavaScript(
                            "Boolean(window.__nb.frText && window.__nb.frUrl && window.__nb.frBufLen > 0 && window.__nb.streamFetchDone && window.__nb.xhrDone)"
                        ).second
                        if (done == "true") break
                        delay(15L)
                    }
                }
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__nb.fdOk").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__nb.hdrOk").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__nb.fileOk").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__nb.frText").second).toBe("hello-file")
                expect(runtime.evaluateJavaScript("window.__nb.frUrl").second.orEmpty().startsWith("data:text/plain;base64,")).toBe(true)
                expect(runtime.evaluateJavaScript("window.__nb.frBufLen").second).toBe("10")
                expect(runtime.evaluateJavaScript("window.__nb.frAborted").second).toBe("true")
                expect(runtime.evaluateJavaScript("window.__nb.streamEcho").second).toBe("14")
                expect(runtime.evaluateJavaScript("window.__nb.xhrEcho").second).toBe("8")
                expect(runtime.evaluateJavaScript("window.__nb.xhrHdr").second).toBe("val-1")
                expect(state.lastBody.isNotEmpty()).toBe(true)
            }
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversBomTimersEncodingUrlsStorageObserversAndCssomAnimationsMatchMedia", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createNjsNetBomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style id="s0">
                    @keyframes fadeMove {
                      0% { opacity: 0; left: 0px; color: rgb(0, 0, 0); }
                      100% { opacity: 1; left: 40px; color: rgb(255, 0, 0); }
                    }
                    #animBox {
                      position: relative;
                      width: 120px;
                      height: 40px;
                      animation: fadeMove 100ms linear 0ms 1 forwards;
                    }
                    #animBox::before {
                      content: "pre";
                      color: #112233;
                    }
                  </style>
                </head>
                <body>
                  <div id="animBox">box</div>
                  <div id="obsTarget" style="width:80px;height:30px;">init</div>
                </body>
                </html>
                """.trimIndent(),
                "https://bom-cssom.test/app?k=1"
            )
            runtime.evaluateJavaScript(
                """
                (function() {
                  var r = {
                    timeoutArg: '',
                    intervalCount: 0,
                    idleCalled: false,
                    rafCalled: false,
                    moCount: 0,
                    roCount: 0,
                    ioCount: 0,
                    mqlEvents: 0,
                    animEnded: false
                  };

                  // Timers + extra args + cancel
                  var cTid = setTimeout(function() { r.cancelledTimeout = true; }, 1);
                  clearTimeout(cTid);
                  setTimeout(function(a, b) { r.timeoutArg = a + ':' + b; }, 0, 'x', 2);

                  var ivId = setInterval(function(tag) {
                    r.intervalCount++;
                    if (r.intervalCount >= 2) clearInterval(ivId);
                  }, 1, 'tick');

                  var cancelRafId = requestAnimationFrame(function() { r.cancelledRaf = true; });
                  cancelAnimationFrame(cancelRafId);
                  requestAnimationFrame(function(ts) { r.rafCalled = (ts >= 0); });

                  var cancelIdleId = requestIdleCallback(function() { r.cancelledIdle = true; });
                  cancelIdleCallback(cancelIdleId);
                  requestIdleCallback(function(deadline) {
                    r.idleCalled = (deadline.didTimeout === true && deadline.timeRemaining() >= 0);
                  }, { timeout: 0 });

                  // Base64 + TextEncoder/TextDecoder + Errors
                  var enc = new TextEncoder();
                  var dst = new Uint8Array(4);
                  var ei = enc.encodeInto('abcdef', dst);
                  var decLatin = new TextDecoder('latin1');
                  var decUtf8Bom = new TextDecoder('utf-8', { ignoreBOM: true, fatal: false });
                  var bomBytes = new Uint8Array([0xEF, 0xBB, 0xBF, 0x41]);
                  var b64Err = 0;
                  try { atob('!!!'); } catch (e) { b64Err++; }
                  try { btoa('\u0100'); } catch (e) { b64Err++; }
                  r.encOk = (atob(btoa('hi!')) === 'hi!' && ei.written === 4 &&
                    decLatin.decode(new Uint8Array([65, 66])) === 'AB' &&
                    decUtf8Bom.decode(bomBytes).length === 2 && b64Err === 2);

                  // URL & URLSearchParams + Blob objectURL
                  var u = new URL('/path?x=9&x=8&a=1#top', 'https://example.test');
                  u.pathname = 'next';
                  u.searchParams.append('z', '0');
                  u.searchParams.set('z', '1');
                  u.searchParams.delete('a');
                  var spKeys = Array.from(u.searchParams.keys());
                  var spVals = Array.from(u.searchParams.values());
                  var spEntries = Array.from(u.searchParams.entries());
                  var spCount = 0;
                  u.searchParams.forEach(function() { spCount++; });
                  var uHash = new URL('/path?p=1', 'https://example.test');
                  uHash.hash = 'sec';
                  var u2 = new URL('/other?p=1', 'https://example.test');
                  u2.search = 'k=v';
                  var badUrlErr = false;
                  try { new URL('not a valid url'); } catch (e) { badUrlErr = true; }
                  var blobUrl = URL.createObjectURL(new Blob(['obj'], { type: 'text/plain' }));
                  URL.revokeObjectURL(blobUrl);
                  r.urlOk = (u.pathname === '/next' && uHash.hash === '#sec' && u.searchParams.get('z') === '1' &&
                    u.searchParams.getAll('x').length === 2 && spKeys.length === 3 && spVals.length === 3 &&
                    spEntries.length === 3 && spCount === 3 && u.search.indexOf('z=1') >= 0 &&
                    u2.search === '?k=v' && badUrlErr && blobUrl.indexOf('blob:') === 0);

                  // Scroll, performance, trustedTypes, storage
                  window.scrollTo({ left: 15, top: 25 });
                  var sx1 = window.scrollX, sy1 = window.scrollY;
                  window.scrollTo(3, 4);
                  performance.mark('m1');
                  performance.mark('m2');
                  var meas = performance.measure('d', 'm1', 'm2');
                  var pol = trustedTypes.createPolicy('p1', {
                    createHTML: function(s) { return 'safe:' + s; },
                    createScript: function(s) { return s; },
                    createScriptURL: function(s) { return s; }
                  });
                  localStorage.setItem('lk', 'lv');
                  sessionStorage.setItem('sk', 'sv');
                  var lkVal = localStorage.getItem('lk');
                  var lkKey = localStorage.key(0);
                  localStorage.removeItem('lk');
                  sessionStorage.clear();
                  r.bomOk = (sx1 === 15 && sy1 === 25 && window.scrollX === 3 && window.scrollY === 4 &&
                    meas.name === 'd' && pol.createHTML('x').toString() === 'safe:x' &&
                    lkVal === 'lv' && lkKey === 'lk' && localStorage.length === 0 && sessionStorage.length === 0);

                  // Observers: MutationObserver, ResizeObserver, IntersectionObserver
                  var obsTarget = document.getElementById('obsTarget');
                  var mo = new MutationObserver(function(recs) { r.moCount += recs.length; });
                  mo.observe(obsTarget, { childList: true, attributes: true, attributeOldValue: true, characterData: true, characterDataOldValue: true, subtree: true });
                  obsTarget.setAttribute('data-m', '1');
                  obsTarget.firstChild.data = 'changed';
                  var sp = document.createElement('span');
                  obsTarget.appendChild(sp);

                  var ro = new ResizeObserver(function(entries) { r.roCount += entries.length; });
                  ro.observe(obsTarget);

                  var io = new IntersectionObserver(function(entries) { r.ioCount += entries.length; }, {
                    rootMargin: '10px 5%',
                    threshold: [0, 0.5, 1]
                  });
                  io.observe(obsTarget);

                  // CSSOM: matchMedia + MediaQueryListEvent + styleSheets + getComputedStyle(::before) + animationend
                  var mql = window.matchMedia('(min-width: 500px)');
                  var legacyCb = function() { r.mqlEvents++; };
                  mql.addListener(legacyCb);
                  mql.onchange = function() { r.mqlEvents++; };
                  var mqlEvt = new MediaQueryListEvent('change', { media: mql.media, matches: false });

                  var animBox = document.getElementById('animBox');
                  animBox.addEventListener('animationend', function(e) { r.animEnded = (e.animationName === 'fadeMove'); });
                  var beforeStyle = getComputedStyle(animBox, '::before');
                  var sheet0 = document.styleSheets[0];
                  sheet0.insertRule('.added { color: green; }', 0);
                  var ruleCountAfterInsert = sheet0.cssRules.length;
                  sheet0.deleteRule(0);
                  r.cssomOk = (mql.matches === true && mqlEvt.media === '(min-width: 500px)' &&
                    beforeStyle.getPropertyValue('content').indexOf('pre') >= 0 &&
                    ruleCountAfterInsert >= 2);
                  window.__bc = r;
                })();
                """.trimIndent()
            )
            // Resize viewport to trigger matchMedia change event, and step animations/timers
            runtime.resizeViewport(360, 360)
            runBlocking {
                for (i in 0 until 40) {
                    runtime.stepPeriodicTick(50f)
                    val done = runtime.evaluateJavaScript(
                        "Boolean(window.__bc.timeoutArg && window.__bc.intervalCount >= 2 && window.__bc.rafCalled && window.__bc.idleCalled && window.__bc.moCount > 0 && window.__bc.roCount > 0 && window.__bc.ioCount > 0 && window.__bc.animEnded)"
                    ).second
                    if (done == "true") break
                    delay(5L)
                }
            }
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__bc.encOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.urlOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.bomOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.cssomOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.timeoutArg").second).toBe("x:2")
            expect(runtime.evaluateJavaScript("window.__bc.intervalCount >= 2").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.rafCalled").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.idleCalled").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.moCount > 0").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.roCount > 0").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.ioCount > 0").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.mqlEvents >= 2").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__bc.animEnded").second).toBe("true")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}
