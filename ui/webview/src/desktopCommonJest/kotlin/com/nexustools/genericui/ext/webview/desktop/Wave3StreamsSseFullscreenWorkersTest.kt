package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventSourceAndBeaconBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsFullscreenAndPointerLockBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsNetworkAndHostBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsWebWorkersBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsWritableStreamBridge
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.time.TimeSource

private class Wave3TestRig(
    workersEnabled: Boolean = true
) {
    val jsErrors = ArrayList<String>()
    val consoleLogs = ArrayList<String>()
    val global: Global
    val scheduler = NjsEventScheduler()
    val events: NjsDomEventSystem
    val engine = WebAlienDocumentEngine(
        800,
        600,
        WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WORKERS to workersEnabled)
    )
    val registry: NjsDomNodeRegistry
    val bom: NjsBomApisBridge
    val network: NjsNetworkAndHostBridge
    val writableStreams: NjsWritableStreamBridge
    val sseAndBeacon: NjsEventSourceAndBeaconBridge
    val fullscreenAndPointerLock: NjsFullscreenAndPointerLockBridge
    val webWorkers: NjsWebWorkersBridge
    private var scope: Scope

    init {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        NjsPlatformCompilerBootstrap.ensureInitialized(cache)
        global = Global(RuntimeCompiler(cache)).apply { initStandards() }
        scope = Scope(global)
        val windowObj: GenericObject = global
        for (alias in listOf("window", "self", "globalThis", "top", "parent")) {
            windowObj.setHidden(alias, windowObj)
        }

        scheduler.onError = { t -> jsErrors.add(t.message ?: t::class.simpleName ?: "SchedulerError") }
        NjsEs6Polyfills.install(global, scheduler)
        events = NjsDomEventSystem(global, scheduler).apply {
            windowObject = windowObj
            attachEventTargetMethods(windowObj, windowObj)
            installConstructors()
        }
        registry = NjsDomNodeRegistry(global, engine, events).apply {
            windowObject = windowObj
            installConstructors()
        }
        bom = NjsBomApisBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            windowObj = windowObj,
            userAgentOverride = null,
            onNavigateRequest = {},
            onReloadRequest = {},
            onConsoleLog = { lvl, msg -> consoleLogs.add("$lvl:$msg") }
        ).apply { install() }
        network = NjsNetworkAndHostBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            bomBridge = bom,
            windowObj = windowObj,
            onConsoleLog = { lvl, msg -> consoleLogs.add("$lvl:$msg") },
            onPostMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" }
        ).apply { install() }

        writableStreams = NjsWritableStreamBridge(global, windowObj).apply { install() }
        sseAndBeacon = NjsEventSourceAndBeaconBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            bomBridge = bom,
            windowObj = windowObj
        ).apply { install() }
        fullscreenAndPointerLock = NjsFullscreenAndPointerLockBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            windowObj = windowObj
        ).apply { install() }
        webWorkers = NjsWebWorkersBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            windowObj = windowObj,
            onConsoleLog = { lvl, msg -> consoleLogs.add("$lvl:$msg") },
            njsCompilationCache = cache
        ).apply { install() }
    }

    fun loadHtml(html: String, url: String = "https://wave3.test/index.html") {
        scheduler.clearAll()
        events.clearAll()
        registry.clearCache()
        sseAndBeacon.clearTransientState()
        fullscreenAndPointerLock.clearTransientState()
        webWorkers.clearTransientState()

        val doc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
            url = url,
            allowStorage = true
        )
        doc.readyState = "complete"
        engine.replaceDocument(doc)
        scope = Scope(global)
        bom.syncForNewDocument(doc.url, resetHistory = true)
        global.setHidden("document", registry.wrapNode(doc))
        engine.ensureLayoutSynced()
    }

    fun eval(js: String): BaseObject {
        val code = NjsEs6Preprocessor.preprocess(js)
        scope.enter()
        return try {
            val res = global.compiler?.compile(code, engine.document.url, false)?.exec(global, scope) ?: Undefined
            pump()
            res
        } finally {
            scope.exit()
        }
    }

    fun pump() {
        scope.enter()
        try {
            for (i in 0 until 8) {
                scheduler.drainMicrotasks()
                val sseCount = sseAndBeacon.pump()
                val workerCount = webWorkers.pump()
                val ran = scheduler.flushReadyTimersAndPump(maxTimers = 64)
                scheduler.drainMicrotasks()
                if (sseCount == 0 && workerCount == 0 && ran == 0) break
            }
        } finally {
            scope.exit()
        }
    }

    fun waitUntil(timeoutMs: Long = 8_000L, condition: () -> Boolean): Boolean {
        val mark = TimeSource.Monotonic.markNow()
        while (mark.elapsedNow().inWholeMilliseconds < timeoutMs) {
            pump()
            if (condition()) return true
            runBlocking { delay(15L) }
        }
        pump()
        return condition()
    }

    fun dispose() {
        webWorkers.dispose()
        sseAndBeacon.dispose()
        fullscreenAndPointerLock.dispose()
        writableStreams.dispose()
        scheduler.clearAll()
        events.clearAll()
        engine.dispose()
    }
}

@JestSuite
val wave3StreamsSseFullscreenWorkersSuite: JestSuiteNode = jestSuite("Wave3StreamsSseFullscreenWorkersTest") {

    it("supports WritableStream writer write/close/abort, queuing strategies, and backpressure", timeoutMs = 15_000L) {
        val rig = Wave3TestRig()
        try {
            rig.loadHtml("<!DOCTYPE html><html><body></body></html>")
            rig.eval(
                """
                window.__wsOut = [];
                window.__wsEvents = [];
                const strategy = new CountQueuingStrategy({ highWaterMark: 2 });
                const ws = new WritableStream({
                  start() { window.__wsEvents.push('start'); },
                  write(chunk) { window.__wsOut.push(chunk); },
                  close() { window.__wsEvents.push('close'); },
                  abort(reason) { window.__wsEvents.push('abort:' + reason); }
                }, strategy);

                const writer = ws.getWriter();
                window.__lockedBeforeRelease = ws.locked;
                window.__initialDesired = writer.desiredSize;
                writer.write('one');
                writer.write('two');
                writer.write('three');
                window.__queuedDesired = writer.desiredSize;
                writer.ready.then(() => { window.__readyResolved = true; });
                writer.close().then(() => { window.__closeResolved = true; });
                writer.closed.then(() => { window.__closedPropResolved = true; });

                // Second stream testing abort + releaseLock + ByteLengthQueuingStrategy
                const bls = new ByteLengthQueuingStrategy({ highWaterMark: 16 });
                window.__blsSize = bls.size(new Uint8Array([1, 2, 3, 4]));

                const ws2 = new WritableStream({
                  abort(reason) { window.__ws2Abort = reason; }
                });
                const w2 = ws2.getWriter();
                w2.releaseLock();
                window.__unlockedAfterRelease = ws2.locked === false;
                ws2.abort('stop-now').then(() => { window.__ws2AbortDone = true; });
                """.trimIndent()
            )
            rig.waitUntil {
                rig.eval("window.__closeResolved === true && window.__ws2AbortDone === true").toBool()
            }

            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(rig.eval("window.__lockedBeforeRelease").toBool()).toBe(true)
            expect(rig.eval("window.__initialDesired").toDouble()).toBe(2.0)
            expect(rig.eval("window.__queuedDesired <= 0").toBool()).toBe(true)
            expect(rig.eval("window.__wsOut.join(',')").toString()).toEqual("one,two,three")
            expect(rig.eval("window.__wsEvents.join(',')").toString()).toEqual("start,close")
            expect(rig.eval("window.__readyResolved").toBool()).toBe(true)
            expect(rig.eval("window.__closedPropResolved").toBool()).toBe(true)
            expect(rig.eval("window.__blsSize").toDouble()).toBe(4.0)
            expect(rig.eval("window.__unlockedAfterRelease").toBool()).toBe(true)
            expect(rig.eval("window.__ws2Abort").toString()).toEqual("stop-now")
        } finally {
            rig.dispose()
        }
    }

    it("supports TransformStream custom transform/flush, identity passthrough, and ReadableStream pipeThrough/pipeTo", timeoutMs = 15_000L) {
        val rig = Wave3TestRig()
        try {
            rig.loadHtml("<!DOCTYPE html><html><body></body></html>")
            rig.eval(
                """
                // 1. Custom transform + flush
                const upperTs = new TransformStream({
                  transform(chunk, controller) {
                    controller.enqueue(String(chunk).toUpperCase());
                  },
                  flush(controller) {
                    controller.enqueue('END');
                  }
                });
                const w = upperTs.writable.getWriter();
                const r = upperTs.readable.getReader();
                w.write('alpha');
                w.write('beta');
                w.close();
                window.__tsChunks = [];
                (function readLoop() {
                  r.read().then((res) => {
                    if (res.done) {
                      window.__tsDone = true;
                    } else {
                      window.__tsChunks.push(res.value);
                      readLoop();
                    }
                  });
                })();

                // 2. Identity passthrough via ReadableStream.pipeThrough().pipeTo()
                const rs = new ReadableStream({
                  start(ctrl) {
                    ctrl.enqueue('x');
                    ctrl.enqueue('y');
                    ctrl.close();
                  }
                });
                const idTs = new TransformStream();
                window.__pipedOut = [];
                const sinkWs = new WritableStream({
                  write(chunk) { window.__pipedOut.push(chunk); },
                  close() { window.__pipeSinkClosed = true; }
                });
                rs.pipeThrough(idTs).pipeTo(sinkWs).then(() => { window.__pipeDone = true; });
                """.trimIndent()
            )
            rig.waitUntil {
                rig.eval("window.__tsDone === true && window.__pipeDone === true && window.__pipeSinkClosed === true").toBool()
            }

            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(rig.eval("window.__tsChunks.join(',')").toString()).toEqual("ALPHA,BETA,END")
            expect(rig.eval("window.__pipedOut.join(',')").toString()).toEqual("x,y")
        } finally {
            rig.dispose()
        }
    }

    it("supports EventSource SSE multi-line data, custom event types, lastEventId, retry reconnect, and navigator.sendBeacon", timeoutMs = 15_000L) {
        val rig = Wave3TestRig()
        try {
            val sseRequests = ArrayList<Map<String, String>>()
            var activeEmitChunk: ((String) -> Unit)? = null
            var activeEmitEnd: ((Boolean, String?) -> Unit)? = null
            rig.sseAndBeacon.sseConnector = { _, headers, _, onOpen, onChunk, onEnd ->
                sseRequests.add(headers)
                activeEmitChunk = onChunk
                activeEmitEnd = onEnd
                onOpen()
                ({})
            }

            val beacons = ArrayList<Triple<String, String?, ByteArray>>()
            rig.sseAndBeacon.beaconTransport = { url, ctype, bytes ->
                beacons.add(Triple(url, ctype, bytes))
                true
            }

            rig.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://sse.test/app")
            rig.eval(
                """
                window.__sseOpened = 0;
                window.__sseMessages = [];
                window.__sseCustom = [];
                window.__sseErrors = 0;
                const es = new EventSource('/events');
                window.__esRef = es;
                window.__esConstants = EventSource.CONNECTING === 0 && EventSource.OPEN === 1 && EventSource.CLOSED === 2;
                es.onopen = function() { window.__sseOpened++; };
                es.onmessage = function(e) { window.__sseMessages.push(e.lastEventId + ':' + e.data); };
                es.addEventListener('ping', function(e) { window.__sseCustom.push(e.type + ':' + e.data + ':' + e.lastEventId); });
                es.onerror = function() { window.__sseErrors++; };
                """.trimIndent()
            )
            rig.pump()
            expect(rig.eval("window.__sseOpened").toInt()).toBe(1)
            expect(rig.eval("window.__esRef.readyState").toInt()).toBe(1)

            // Deliver multi-line data, id, retry, and custom event type
            activeEmitChunk?.invoke(
                ": comment ignored\n" +
                    "id: 42\n" +
                    "retry: 30\n" +
                    "data: hello\n" +
                    "data: world\n\n" +
                    "event: ping\n" +
                    "data: pong\n\n"
            )
            rig.pump()
            expect(rig.eval("window.__sseMessages[0]").toString()).toEqual("42:hello\nworld")
            expect(rig.eval("window.__sseCustom[0]").toString()).toEqual("ping:pong:42")

            // Trigger recoverable end and verify retry reconnect sends Last-Event-ID header
            activeEmitEnd?.invoke(false, null)
            rig.pump()
            expect(rig.eval("window.__sseErrors").toInt()).toBe(1)
            expect(rig.waitUntil { sseRequests.size >= 2 }).toBe(true)
            expect(sseRequests[1]["Last-Event-ID"]).toEqual("42")

            rig.eval("window.__esRef.close();")
            expect(rig.eval("window.__esRef.readyState").toInt()).toBe(2)

            // Verify navigator.sendBeacon across payload types and 64KB quota enforcement
            rig.eval(
                """
                const usp = new URLSearchParams('a=1&b=2');
                const fd = new FormData();
                fd.append('field', 'val');
                const blob = new Blob(['blob-data'], { type: 'text/plain' });
                const u8 = new Uint8Array([10, 20, 30]);
                const bigStr = 'x'.repeat(65537);

                window.__beaconResults = {
                  strOk: navigator.sendBeacon('/beacon/str', 'hello-beacon'),
                  uspOk: navigator.sendBeacon('/beacon/usp', usp),
                  fdOk: navigator.sendBeacon('/beacon/fd', fd),
                  blobOk: navigator.sendBeacon('/beacon/blob', blob),
                  u8Ok: navigator.sendBeacon('/beacon/u8', u8),
                  tooBig: navigator.sendBeacon('/beacon/big', bigStr),
                  badScheme: navigator.sendBeacon('ftp://other.test/b', 'nope')
                };
                """.trimIndent()
            )

            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(rig.eval("window.__esConstants").toBool()).toBe(true)
            expect(rig.eval("window.__beaconResults.strOk").toBool()).toBe(true)
            expect(rig.eval("window.__beaconResults.uspOk").toBool()).toBe(true)
            expect(rig.eval("window.__beaconResults.fdOk").toBool()).toBe(true)
            expect(rig.eval("window.__beaconResults.blobOk").toBool()).toBe(true)
            expect(rig.eval("window.__beaconResults.u8Ok").toBool()).toBe(true)
            expect(rig.eval("window.__beaconResults.tooBig").toBool()).toBe(false)
            expect(rig.eval("window.__beaconResults.badScheme").toBool()).toBe(false)
            expect(beacons.size).toBe(5)
            expect(beacons[0].first).toEqual("https://sse.test/beacon/str")
            expect(beacons[0].third.decodeToString()).toEqual("hello-beacon")
            expect(beacons[1].second).toEqual("application/x-www-form-urlencoded;charset=UTF-8")
            expect(beacons[2].second?.startsWith("multipart/form-data; boundary=")).toBe(true)
            expect(beacons[3].third.decodeToString()).toEqual("blob-data")
            expect(beacons[4].third.size).toBe(3)
        } finally {
            rig.dispose()
        }
    }

    it("supports Fullscreen API, Pointer Lock API, and Navigator.registerProtocolHandler validation", timeoutMs = 15_000L) {
        val rig = Wave3TestRig()
        try {
            val fsChanges = ArrayList<Boolean>()
            val plChanges = ArrayList<Boolean>()
            rig.fullscreenAndPointerLock.onFullscreenChange = { fsChanges.add(it) }
            rig.fullscreenAndPointerLock.onPointerLockChange = { plChanges.add(it) }

            rig.loadHtml(
                "<!DOCTYPE html><html><body><div id='stage'>Stage</div></body></html>",
                "https://app.test/page"
            )
            rig.eval(
                """
                window.__fsEvents = 0;
                window.__plEvents = 0;
                document.addEventListener('fullscreenchange', () => { window.__fsEvents++; });
                document.addEventListener('pointerlockchange', () => { window.__plEvents++; });
                const stage = document.getElementById('stage');
                window.__fsEnabled = document.fullscreenEnabled;
                stage.requestFullscreen().then(() => {
                  window.__inFs = (document.fullscreenElement === stage) && document.fullscreen;
                });
                stage.requestPointerLock().then(() => {
                  window.__inPl = (document.pointerLockElement === stage);
                });
                """.trimIndent()
            )
            rig.pump()

            expect(rig.eval("window.__fsEnabled").toBool()).toBe(true)
            expect(rig.eval("window.__inFs").toBool()).toBe(true)
            expect(rig.eval("window.__inPl").toBool()).toBe(true)
            expect(rig.fullscreenAndPointerLock.isElementFullscreen("stage")).toBe(true)
            expect(fsChanges).toEqual(listOf(true))
            expect(plChanges).toEqual(listOf(true))

            rig.eval(
                """
                document.exitFullscreen().then(() => {
                  window.__afterExitFs = (document.fullscreenElement === null) && !document.fullscreen;
                });
                document.exitPointerLock();
                window.__afterExitPl = (document.pointerLockElement === null);
                """.trimIndent()
            )
            rig.pump()

            expect(rig.eval("window.__afterExitFs").toBool()).toBe(true)
            expect(rig.eval("window.__afterExitPl").toBool()).toBe(true)
            expect(rig.fullscreenAndPointerLock.isElementFullscreen("stage")).toBe(false)
            expect(fsChanges).toEqual(listOf(true, false))
            expect(plChanges).toEqual(listOf(true, false))
            expect(rig.eval("window.__fsEvents").toInt()).toBe(2)
            expect(rig.eval("window.__plEvents").toInt()).toBe(2)

            // Protocol handler safelist, %s placeholder, and same-origin checks
            rig.eval(
                """
                navigator.registerProtocolHandler('mailto', 'https://app.test/compose?to=%s', 'Mail');
                navigator.registerProtocolHandler('web+notes', '/open?uri=%s', 'Notes');

                function captureErr(fn) {
                  try { fn(); return 'ok'; } catch (e) { return e.name || 'Error'; }
                }
                window.__protoChecks = {
                  badScheme: captureErr(() => navigator.registerProtocolHandler('http', 'https://app.test/?u=%s')),
                  badWebPlus: captureErr(() => navigator.registerProtocolHandler('web+123', 'https://app.test/?u=%s')),
                  missingPlaceholder: captureErr(() => navigator.registerProtocolHandler('mailto', 'https://app.test/compose')),
                  crossOrigin: captureErr(() => navigator.registerProtocolHandler('mailto', 'https://evil.test/?to=%s'))
                };
                """.trimIndent()
            )
            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(rig.fullscreenAndPointerLock.getRegisteredProtocolHandlers()).toEqual(
                mapOf(
                    "mailto" to "https://app.test/compose?to=%s",
                    "web+notes" to "https://app.test/open?uri=%s"
                )
            )
            expect(rig.eval("window.__protoChecks.badScheme").toString()).toEqual("SecurityError")
            expect(rig.eval("window.__protoChecks.badWebPlus").toString()).toEqual("SecurityError")
            expect(rig.eval("window.__protoChecks.missingPlaceholder").toString()).toEqual("SyntaxError")
            expect(rig.eval("window.__protoChecks.crossOrigin").toString()).toEqual("SecurityError")

            rig.eval("navigator.unregisterProtocolHandler('mailto', 'https://app.test/compose?to=%s');")
            expect(rig.fullscreenAndPointerLock.getRegisteredProtocolHandlers().containsKey("mailto")).toBe(false)
        } finally {
            rig.dispose()
        }
    }

    it("executes multi-threaded Worker computation, SharedWorker shared state across two ports, capability gating, and clean dispose", timeoutMs = 15_000L) {
        val rig = Wave3TestRig(workersEnabled = true)
        try {
            val scripts = mapOf(
                "https://workers.test/helper.js" to "function doubleVal(n) { return n * 2; }",
                "https://workers.test/compute.js" to """
                    importScripts('/helper.js');
                    self.onmessage = function(e) {
                      let sum = 0;
                      for (let i = 1; i <= e.data.n; i++) sum += i;
                      const encoded = new TextEncoder().encode('ok');
                      const decoded = new TextDecoder().decode(encoded);
                      self.postMessage({
                        sum: doubleVal(sum),
                        decoded: decoded,
                        b64: btoa('hi'),
                        uuidLen: crypto.randomUUID().length
                      });
                    };
                """.trimIndent(),
                "https://workers.test/shared.js" to """
                    let counter = 0;
                    self.onconnect = function(e) {
                      const port = e.ports[0];
                      port.onmessage = function(msg) {
                        counter += (msg.data || 1);
                        port.postMessage({ counter: counter, tag: self.name });
                      };
                      port.start();
                    };
                """.trimIndent()
            )
            rig.webWorkers.scriptLoader = { resolved, _ ->
                val text = scripts[resolved]
                if (text != null) true to text else false to "404 Not Found"
            }

            rig.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://workers.test/index.html")
            rig.eval(
                """
                const w = new Worker('/compute.js', { name: 'calc' });
                window.__workerRef = w;
                w.onmessage = function(e) {
                  window.__workerResult = e.data;
                };
                w.postMessage({ n: 10 });

                const sw1 = new SharedWorker('/shared.js', 'shared-counter');
                const sw2 = new SharedWorker('/shared.js', { name: 'shared-counter' });
                window.__swReplies = [];
                sw1.port.onmessage = function(e) {
                  window.__swReplies.push('p1:' + e.data.counter + ':' + e.data.tag);
                  sw2.port.postMessage(5);
                };
                sw2.port.onmessage = function(e) {
                  window.__swReplies.push('p2:' + e.data.counter + ':' + e.data.tag);
                };
                sw1.port.start();
                sw2.port.start();
                sw1.port.postMessage(2);
                """.trimIndent()
            )

            val done = rig.waitUntil(timeoutMs = 10_000L) {
                rig.eval("window.__workerResult != null && window.__swReplies.length === 2").toBool()
            }
            expect(done).toBe(true)
            expect(rig.jsErrors).toEqual(emptyList<String>())
            expect(rig.webWorkers.hasActiveWorkers()).toBe(true)

            expect(rig.eval("window.__workerResult.sum").toInt()).toBe(110)
            expect(rig.eval("window.__workerResult.decoded").toString()).toEqual("ok")
            expect(rig.eval("window.__workerResult.b64").toString()).toEqual("aGk=")
            expect(rig.eval("window.__workerResult.uuidLen").toInt()).toBe(36)
            expect(rig.eval("window.__swReplies.join('|')").toString()).toEqual("p1:2:shared-counter|p2:7:shared-counter")

            rig.eval("window.__workerRef.terminate();")
            rig.dispose()
            expect(rig.webWorkers.hasActiveWorkers()).toBe(false)
        } finally {
            rig.dispose()
        }

        // Verify capabilities.workers = false gating
        val disabledRig = Wave3TestRig(workersEnabled = false)
        try {
            disabledRig.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://workers.test/index.html")
            val gated = disabledRig.eval(
                """
                (function() {
                  let wErr = '', swErr = '';
                  try { new Worker('/a.js'); } catch (e) { wErr = e.name || 'Err'; }
                  try { new SharedWorker('/b.js'); } catch (e) { swErr = e.name || 'Err'; }
                  return wErr + ':' + swErr;
                })();
                """.trimIndent()
            ).toString()
            expect(gated).toEqual("SecurityError:SecurityError")
        } finally {
            disabledRig.dispose()
        }
    }
}
