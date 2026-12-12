package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.NjsPlatformCompilerBootstrap
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope

private fun createWave1TestRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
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
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsWave1Html5ParitySuite: JestSuiteNode = jestSuite("NjsWave1Html5ParityTest") {

    it("canvas2dPrototypeDrawFocusIfNeededAndHitRegionsWorkEndToEnd", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave1TestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="c" width="120" height="80">
                    <button id="btnA" type="button">A</button>
                    <button id="btnB" type="button">B</button>
                  </canvas>
                  <script>
                    const c = document.getElementById('c');
                    const ctx = c.getContext('2d');
                    const btnA = document.getElementById('btnA');
                    const btnB = document.getElementById('btnB');

                    const protoOk = (ctx instanceof CanvasRenderingContext2D) &&
                      ('drawFocusIfNeeded' in CanvasRenderingContext2D.prototype) &&
                      ('addHitRegion' in CanvasRenderingContext2D.prototype) &&
                      ('removeHitRegion' in CanvasRenderingContext2D.prototype) &&
                      ('clearHitRegions' in CanvasRenderingContext2D.prototype);

                    // Unfocused element must NOT draw focus ring
                    ctx.clearRect(0, 0, 120, 80);
                    ctx.beginPath();
                    ctx.rect(10, 10, 30, 20);
                    ctx.drawFocusIfNeeded(btnB);
                    const pxBeforeFocus = ctx.getImageData(10, 10, 1, 1).data[3];

                    // Focused element MUST stroke focus ring around current subpath
                    btnA.focus();
                    ctx.beginPath();
                    ctx.rect(10, 10, 30, 20);
                    ctx.drawFocusIfNeeded(btnA);
                    const pxAfterFocus = ctx.getImageData(10, 10, 1, 1).data[3];

                    // Path2D overload of drawFocusIfNeeded
                    const p2 = new Path2D();
                    p2.rect(50, 10, 30, 20);
                    ctx.drawFocusIfNeeded(p2, btnA);
                    const pxPath2dFocus = ctx.getImageData(50, 10, 1, 1).data[3];

                    // Hit regions API
                    ctx.beginPath();
                    ctx.rect(0, 0, 40, 40);
                    ctx.addHitRegion({ id: 'reg-a', control: btnA });
                    ctx.addHitRegion({ id: 'reg-b', path: p2, control: btnB });
                    ctx.removeHitRegion('reg-a');
                    ctx.clearHitRegions();

                    window.__c2dWave1 = [
                      protoOk,
                      pxBeforeFocus === 0,
                      pxAfterFocus > 0,
                      pxPath2dFocus > 0
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://wave1.local/canvas.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__c2dWave1").second).toEqual("true|true|true|true")
        } finally {
            runtime.dispose()
        }

        // Direct hitTestRegion verification on NjsCanvas2DBridge
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        NjsPlatformCompilerBootstrap.ensureInitialized(cache)
        val global = Global(RuntimeCompiler(cache)).apply {
            initStandards()
        }
        val scheduler = NjsEventScheduler()
        val events = NjsDomEventSystem(global, scheduler).apply { installConstructors() }
        val engine = WebAlienDocumentEngine(200, 150)
        val registry = NjsDomNodeRegistry(global, engine, events).apply { installConstructors() }
        val bridge = NjsCanvas2DBridge(global, engine, registry).apply { installConstructors() }
        try {
            val canvasEl = engine.document.createElement("canvas")
            canvasEl.setAttribute("width", "120")
            canvasEl.setAttribute("height", "80")
            engine.document.body?.appendChild(canvasEl)
            val ctxJs = bridge.getOrCreateContext2D(canvasEl)
            global.setHidden("testCtx", ctxJs)
            val code = """
                testCtx.beginPath();
                testCtx.rect(10, 10, 40, 40);
                testCtx.addHitRegion({ id: 'first' });
                var p = new Path2D();
                p.rect(25, 25, 40, 40);
                testCtx.addHitRegion({ id: 'second', path: p });
            """.trimIndent()
            global.compiler?.compile(code, "test://hit", false)?.exec(global, Scope(global))

            expect(bridge.hitTestRegion(canvasEl, 15f, 15f)).toEqual("first")
            expect(bridge.hitTestRegion(canvasEl, 30f, 30f)).toEqual("second")
            expect(bridge.hitTestRegion(90f, 90f)).toEqual(null)

            global.compiler?.compile("testCtx.removeHitRegion('second');", "test://hit2", false)?.exec(global, Scope(global))
            expect(bridge.hitTestRegion(canvasEl, 30f, 30f)).toEqual("first")

            global.compiler?.compile("testCtx.clearHitRegions();", "test://hit3", false)?.exec(global, Scope(global))
            expect(bridge.hitTestRegion(canvasEl, 15f, 15f)).toEqual(null)
        } finally {
            engine.dispose()
        }
    }

    it("responsiveImagesSrcsetSizesCurrentSrcAndAsyncOnloadWork", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave1TestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="gen" width="4" height="4"></canvas>
                  <picture id="pic">
                    <source id="srcEl" srcset="https://img.local/small.png 320w, https://img.local/large.png 1280w" sizes="100vw" />
                    <img id="picImg" src="https://img.local/fallback.png" />
                  </picture>
                  <script>
                    const c = document.getElementById('gen');
                    const ctx = c.getContext('2d');
                    ctx.fillStyle = '#ff0044';
                    ctx.fillRect(0, 0, 4, 4);
                    const pngDataUrl = c.toDataURL('image/png');

                    // 1. Async onload when onload is assigned AFTER src
                    const img = new Image();
                    let loadedCount = 0;
                    img.src = pngDataUrl;
                    const firedSync = (loadedCount > 0);
                    img.onload = function() {
                      loadedCount++;
                    };
                    window.__syncFlag = firedSync;

                    // 2. srcset, sizes, currentSrc on HTMLImageElement & HTMLSourceElement
                    const picImg = document.getElementById('picImg');
                    const srcEl = document.getElementById('srcEl');
                    const initialCurrent = picImg.currentSrc;
                    srcEl.srcset = 'https://img.local/updated.png 1x';
                    srcEl.sizes = '50vw';
                    const afterSourceMutation = picImg.currentSrc;

                    const standalone = new Image();
                    standalone.sizes = '(max-width: 800px) 100vw, 50vw';
                    standalone.srcset = pngDataUrl + ' 1x';

                    window.__imgRef = img;
                    window.__imgProps = [
                      'srcset' in HTMLImageElement.prototype,
                      'sizes' in HTMLImageElement.prototype,
                      'srcset' in HTMLSourceElement.prototype,
                      'sizes' in HTMLSourceElement.prototype,
                      initialCurrent === 'https://img.local/large.png' || initialCurrent === 'https://img.local/small.png',
                      srcEl.srcset === 'https://img.local/updated.png 1x',
                      srcEl.sizes === '50vw',
                      afterSourceMutation === 'https://img.local/updated.png',
                      standalone.currentSrc === pngDataUrl
                    ].join('|');
                    window.__loadedCount = () => loadedCount;
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://wave1.local/images.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__syncFlag").second).toEqual("false")
            expect(runtime.evaluateJavaScript("window.__loadedCount()").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__imgRef.naturalWidth").second).toEqual("4")
            expect(runtime.evaluateJavaScript("window.__imgProps").second).toEqual(
                "true|true|true|true|true|true|true|true|true"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("fetchPromiseXhr2UploadResponseXmlBlobAndIdbBlobCloneWork", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave1TestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <script>
                    // 1. fetch('') instanceof Promise and resolves asynchronously relative to document.URL
                    const reqEmpty = new Request('');
                    const fetchProm = window.fetch('');
                    window.__fetchIsPromise = (fetchProm instanceof Promise);
                    window.__fetchResolvedOk = false;
                    fetchProm.then(resp => {
                      window.__fetchResolvedOk = (resp instanceof Response) && (resp.url === 'about:blank');
                    });

                    // 2. XMLHttpRequest upload events
                    const xhrUp = new XMLHttpRequest();
                    const upEvents = [];
                    xhrUp.upload.addEventListener('loadstart', () => upEvents.push('loadstart'));
                    xhrUp.upload.addEventListener('progress', e => {
                      if (e.lengthComputable && e.loaded === e.total && e.total === 11) upEvents.push('progress');
                    });
                    xhrUp.upload.addEventListener('load', () => upEvents.push('load'));
                    xhrUp.upload.addEventListener('loadend', () => upEvents.push('loadend'));
                    xhrUp.open('POST', 'data:text/plain,ack', true);
                    xhrUp.send('hello world');

                    // 3. XMLHttpRequest responseType = 'document' and responseXML.title
                    const xhrDoc = new XMLHttpRequest();
                    xhrDoc.responseType = 'document';
                    window.__xhrDocTitle = '';
                    window.__xhrDocIsDoc = false;
                    xhrDoc.onload = function() {
                      window.__xhrDocTitle = this.responseXML ? this.responseXML.title : 'missing';
                      window.__xhrDocIsDoc = (this.response instanceof Document) && (this.response === this.responseXML);
                    };
                    xhrDoc.open('GET', 'data:text/html,' + encodeURIComponent('<!DOCTYPE html><html><head><title>XHR Doc Title</title></head><body><p>Body</p></body></html>'), true);
                    xhrDoc.send();

                    // 4. XMLHttpRequest responseType = 'blob'
                    const xhrBlob = new XMLHttpRequest();
                    xhrBlob.responseType = 'blob';
                    window.__xhrBlobRes = '';
                    xhrBlob.onload = function() {
                      const b = this.response;
                      if (b instanceof Blob) {
                        b.text().then(t => {
                          window.__xhrBlobRes = (b instanceof Blob) + '|' + b.type + '|' + b.size + '|' + t;
                        });
                      } else {
                        window.__xhrBlobRes = 'not-blob';
                      }
                    };
                    xhrBlob.open('GET', 'data:text/plain,blobPayload', true);
                    xhrBlob.send();

                    // 5. IndexedDB Blob & File roundtrip preserving Blob prototype and type
                    window.__idbBlobRes = '';
                    const openReq = indexedDB.open('blob-parity-db', 1);
                    openReq.onupgradeneeded = function(ev) {
                      const db = ev.target.result;
                      db.createObjectStore('files');
                    };
                    openReq.onsuccess = function(ev) {
                      const db = ev.target.result;
                      const tx = db.transaction(['files'], 'readwrite');
                      const store = tx.objectStore('files');
                      const inputBlob = new Blob(['idb-blob-data'], { type: 'text/plain' });
                      const inputFile = new File(['idb-file'], 'demo.txt', { type: 'text/csv', lastModified: 999 });
                      store.put(inputBlob, 'b1');
                      store.put(inputFile, 'f1');
                      const g1 = store.get('b1');
                      const g2 = store.get('f1');
                      g1.onsuccess = function() {
                        const gotBlob = g1.result;
                        const isBlob = gotBlob instanceof Blob;
                        const isNotAb = !(gotBlob instanceof ArrayBuffer);
                        if (isBlob) {
                          gotBlob.text().then(txt => {
                            window.__idbBlobRes = isBlob + '|' + isNotAb + '|' + gotBlob.type + '|' + gotBlob.size + '|' + txt;
                          });
                        } else {
                          window.__idbBlobRes = 'failed:' + typeof gotBlob;
                        }
                      };
                      g2.onsuccess = function() {
                        const gotFile = g2.result;
                        window.__idbFileOk = (gotFile instanceof File) && (gotFile instanceof Blob) &&
                          (gotFile.name === 'demo.txt') && (gotFile.type === 'text/csv');
                      };
                    };

                    window.__wave1NetSync = [
                      reqEmpty.url === 'about:blank',
                      xhrUp.upload instanceof XMLHttpRequestUpload,
                      xhrUp.upload instanceof EventTarget
                    ].join('|');
                    window.__upEvents = () => upEvents.join(',');
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "about:blank")
            repeat(6) { runtime.stepPeriodicTick(16f) }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__wave1NetSync").second).toEqual("true|true|true")
            expect(runtime.evaluateJavaScript("window.__fetchIsPromise").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__fetchResolvedOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__upEvents()").second).toEqual("loadstart,progress,load,loadend")
            expect(runtime.evaluateJavaScript("window.__xhrDocTitle").second).toEqual("XHR Doc Title")
            expect(runtime.evaluateJavaScript("window.__xhrDocIsDoc").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__xhrBlobRes").second).toEqual("true|text/plain|11|blobPayload")
            expect(runtime.evaluateJavaScript("window.__idbBlobRes").second).toEqual("true|true|text/plain|13|idb-blob-data")
            expect(runtime.evaluateJavaScript("window.__idbFileOk").second).toEqual("true")
        } finally {
            runtime.dispose()
        }
    }
}
