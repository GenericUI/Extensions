@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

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
import kotlin.concurrent.atomics.AtomicInt
import kotlin.time.TimeSource

private class Wave40ConcurrencyServerState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    val currentInFlight = AtomicInt(0)
    val maxObservedInFlight = AtomicInt(0)
}

private inline fun withWave40ConcurrencyServer(
    delayMs: Long,
    block: (port: Int, state: Wave40ConcurrencyServerState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave40ConcurrencyServerState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val inFlightNow = state.currentInFlight.addAndFetch(1)
        while (true) {
            val prevMax = state.maxObservedInFlight.load()
            if (inFlightNow <= prevMax || state.maxObservedInFlight.compareAndSet(prevMax, inFlightNow)) {
                break
            }
        }
        val reqUrl = req.url.orEmpty()
        serverLoop.setTimeout(delayMs) {
            state.currentInFlight.addAndFetch(-1)
            res.statusCode = 200
            res.setHeader("content-type", "text/plain")
            res.end(KNodeBuffer.from("ok:$reqUrl"))
        }
    }
    val serverJob = CoroutineScope(Dispatchers.Default).launch {
        try {
            serverLoop.withCurrent {
                server.listen(0, "127.0.0.1") {
                    state.listenPort = server.address()?.port ?: 0
                }
                serverLoop.run()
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
        try { serverLoop.stop(0) } catch (_: Throwable) {}
        serverJob.cancel()
    }
}

private fun createWave40TestRuntime(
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
val webViewWave40CollectionsAndAsyncLifecycleSuite: JestSuiteNode =
    jestSuite("WebViewWave40CollectionsAndAsyncLifecycleTest") {

        it("es6MapSetWeakMapWeakSetO1AndSameValueZeroSemantics", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave40TestRuntime(jsErrors = jsErrors)
            try {
                val start = TimeSource.Monotonic.markNow()
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__w40Result = (function () {
                          var m = new Map();
                          m.set(null, 'N');
                          m.set(undefined, 'U');
                          m.set(-0, 'NEG0');
                          m.set(+0, 'POS0');
                          m.set(NaN, 'NAN');
                          m.set('a', 1);
                          m.set('b', 2);
                          m.set('a', 10);
                          m.delete('b');
                          m.set('b', 20);
                          var mapKeys = [];
                          m.forEach(function (v, k) {
                            mapKeys.push((k === null ? 'null' : (k === undefined ? 'undef' : String(k))) + '=' + v);
                          });
                          var zeroCheck = (1 / Array.from(m.keys())[2]) === Infinity;

                          var objKeys = [];
                          for (var i = 0; i < 3000; i++) {
                            var ko = { idx: i };
                            objKeys.push(ko);
                            m.set(ko, i * 2);
                          }
                          var mapLookupOk = (m.get(objKeys[0]) === 0 && m.get(objKeys[2999]) === 5998 && m.has(objKeys[1500]));

                          var s = new Set();
                          s.add(-0);
                          s.add(+0);
                          s.add(NaN);
                          s.add(null);
                          s.add(undefined);
                          var setZeroPos = (1 / Array.from(s.values())[0]) === Infinity;
                          var setHeadSize = s.size;
                          for (var j = 0; j < 3000; j++) {
                            s.add({ sIdx: j });
                          }
                          var setLookupOk = (s.size === 3004 && s.has(NaN) && s.has(null) && s.has(undefined));

                          var wm = new WeakMap();
                          var ws = new WeakSet();
                          var wmPrimThrows = false;
                          var wsPrimThrows = false;
                          try { wm.set(42, 'bad'); } catch (e) { wmPrimThrows = true; }
                          try { ws.add('bad'); } catch (e) { wsPrimThrows = true; }

                          var wObjs = [];
                          for (var k = 0; k < 3000; k++) {
                            var wo = { w: k };
                            wObjs.push(wo);
                            wm.set(wo, k + 1);
                            ws.add(wo);
                          }
                          var weakOk = (wm.get(wObjs[2999]) === 3000 && wm.has(wObjs[1234]) &&
                            ws.has(wObjs[1234]) && !wm.has(null) && !wm.has(123) && !ws.has(undefined) &&
                            wm.delete(wObjs[0]) === true && !wm.has(wObjs[0]) &&
                            ws.delete(wObjs[0]) === true && !ws.has(wObjs[0]));

                          return [
                            mapKeys.join(','),
                            zeroCheck,
                            mapLookupOk,
                            setZeroPos,
                            setHeadSize,
                            setLookupOk,
                            wmPrimThrows,
                            wsPrimThrows,
                            weakOk
                          ].join('|');
                        })();
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://collections-wave40.test/index.html"
                )
                val elapsedMs = start.elapsedNow().inWholeMilliseconds

                expect(jsErrors).toEqual(emptyList<String>())
                expect(elapsedMs < 2_000L).toBe(true)
                expect(runtime.evaluateJavaScript("window.__w40Result").second)
                    .toEqual("null=N,undef=U,0=POS0,NaN=NAN,a=10,b=20|true|true|true|4|true|true|true|true")
            } finally {
                runtime.dispose()
            }
        }

        it("asyncFetchLimitsConcurrentConnectionsPerHostAndCompletesAllRequests", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave40TestRuntime(jsErrors = jsErrors)
            withWave40ConcurrencyServer(delayMs = 25L) { port, state ->
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html><body>
                          <script>
                            window.__w40FetchDone = false;
                            window.__w40FetchOkCount = 0;
                            window.__w40FetchTotal = 0;
                            (function () {
                              var urls = [];
                              for (var i = 0; i < 12; i++) {
                                urls.push('/item-' + i);
                              }
                              Promise.all(urls.map(function (u) {
                                return fetch(u).then(function (r) {
                                  return r.status;
                                });
                              })).then(function (statuses) {
                                window.__w40FetchTotal = statuses.length;
                                window.__w40FetchOkCount = statuses.filter(function (st) { return st === 200; }).length;
                                window.__w40FetchDone = true;
                              });
                            })();
                          </script>
                        </body></html>
                        """.trimIndent(),
                        "http://127.0.0.1:$port/index.html"
                    )
                    runBlocking {
                        for (i in 0 until 200) {
                            runtime.stepPeriodicTick(16f)
                            if (runtime.evaluateJavaScript("window.__w40FetchDone").second == "true") break
                            delay(15L)
                        }
                    }

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__w40FetchDone").second).toEqual("true")
                    expect(runtime.evaluateJavaScript("window.__w40FetchTotal").second).toEqual("12")
                    expect(runtime.evaluateJavaScript("window.__w40FetchOkCount").second).toEqual("12")
                    expect(state.maxObservedInFlight.load() <= 6).toBe(true)
                    expect(state.maxObservedInFlight.load() >= 2).toBe(true)
                } finally {
                    runtime.dispose()
                }
            }
        }

        it("asyncSubclassLifecycleWithJobSetAndTryFinallyTransitionsToRendering", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave40TestRuntime(jsErrors = jsErrors)
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.getInitialData = function () {
                          return { page: 'watch', items: [1, 2, 3] };
                        };
                        window.__w40Transitions = [];
                        window.__w40Consumed = null;
                        window.__w40FinalState = '';

                        var __idFn = function (x) { return x; };
                        var __deferredResolver = function () {
                          var p = {};
                          p.promise = new Promise(function (resolve, reject) {
                            p.resolve = resolve;
                            p.reject = reject;
                          });
                          return p;
                        };
                        var __sched = {
                          jobs: [],
                          addJob: function (fn, prio) {
                            var id = this.jobs.length + 1;
                            this.jobs.push({ id: id, fn: fn, prio: prio || 0 });
                            var self = this;
                            setTimeout(function () {
                              if (fn) fn();
                            }, 0);
                            return id;
                          },
                          cancelJob: function () {}
                        };

                        class JobSet {
                          constructor(f) {
                            this.scheduler = __sched;
                            this.completedResolver = __deferredResolver();
                            this.scheduledPayloads = f;
                            for (let X = 0; X < this.scheduledPayloads.length; X++) {
                              let b = this.scheduledPayloads[X];
                              var fCb = () => {
                                b.job();
                                this.scheduledPayloads[X].processed = true;
                                this.scheduledPayloads.every(F => F.processed === true) && this.completedResolver.resolve();
                              };
                              let q = this.scheduler.addJob(fCb, b.priority ?? 0);
                              this.scheduledPayloads[X] = { ...b, job: fCb, jobId: q };
                            }
                          }
                        }

                        var invokeImmediate = function (f, ...X) {
                          for (let b of f) {
                            var job = () => b.callback(...X);
                            job();
                          }
                        };
                        var scheduleLate = function (inst, plugins, ...X) {
                          var mapped = plugins.map(q => ({
                            job: () => q.callback(...X),
                            priority: q.priority ?? 0
                          }));
                          if (mapped.length) {
                            inst.jobSet = new JobSet(mapped);
                          }
                        };
                        var makeRunner = function (f, X) {
                          var b = X.filter(F => (F.priority ?? 0) === 10);
                          var q = X.filter(F => (F.priority ?? 0) !== 10);
                          return (...F) => {
                            invokeImmediate(b, ...F);
                            scheduleLate(f, q, ...F);
                          };
                        };

                        class BaseMachine {
                          constructor(initialState) {
                            this.state = initialState;
                            this.plugins = [];
                            this.lateJobSets = [];
                            this.processPluginOptions = {};
                          }
                          install(plugin) {
                            this.plugins.push(plugin);
                            return this;
                          }
                          transition(nextState, msg) {
                            var t = this.transitions.find(q => q.from === this.state && q.to === nextState);
                            if (!t) throw new Error('Invalid transition ' + this.state + ' -> ' + nextState);
                            this.jobSet = void 0;
                            window.__w40Transitions.push(this.state + '->' + nextState);
                            this.state = nextState;
                            var cbs = this.plugins.filter(F => F[nextState]).map(F => F[nextState]);
                            t.action.bind(this)(makeRunner(this, cbs), msg);
                          }
                        }

                        class ChildMachine extends BaseMachine {
                          constructor(env) {
                            super('uninitialized');
                            this.env = env;
                            this.transitions = [
                              { from: 'uninitialized', to: 'initialized', action: this.init },
                              { from: 'initialized', to: 'rendering', action: this.initialRender },
                              { from: 'rendering', to: 'rendered', action: this.afterRenderImmediate }
                            ];
                          }
                          async init(f) {
                            var X = __idFn, b = __idFn;
                            try {
                              this.processPluginOptions.shouldWaitOnAsyncImmediate ? b(await X(f(this.env))) : f(this.env);
                              this.jobSet && b(await X(this.jobSet.completedResolver.promise));
                              let q = null;
                              q && b(await X(q));
                              setTimeout(() => {
                                this.transition('rendering');
                              }, 0);
                            } finally {
                              X();
                            }
                          }
                          async initialRender(f) {
                            var X = __idFn, b = __idFn;
                            try {
                              this.processPluginOptions.shouldWaitOnAsyncImmediate ? b(await X(f(this.env))) : f(this.env);
                              this.jobSet && b(await X(this.jobSet.completedResolver.promise));
                              let q = null;
                              q && b(await X(q));
                              setTimeout(() => {
                                this.transition('rendered');
                              }, 0);
                            } finally {
                              X();
                            }
                          }
                          async afterRenderImmediate(f) {
                            f(this.env);
                            window.__w40FinalState = this.state;
                          }
                        }

                        var m = new ChildMachine({ root: {} });
                        m.install({
                          initialized: { priority: 10, callback: function () {} }
                        });
                        m.install({
                          initialized: { priority: 0, callback: function () {} }
                        });
                        m.install({
                          rendering: {
                            callback: async function (env) {
                              var fnId = __idFn;
                              try {
                                let d = await fnId(Promise.resolve().then(function () {
                                  if (window.getInitialData) {
                                    let out = window.getInitialData();
                                    window.getInitialData = void 0;
                                    return out;
                                  }
                                  return null;
                                }));
                                window.__w40Consumed = d;
                              } finally {
                                fnId();
                              }
                            }
                          }
                        });
                        m.transition('initialized');
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://lifecycle-wave40.test/index.html"
                )
                for (i in 0 until 20) {
                    runtime.stepPeriodicTick(16f)
                    if (runtime.evaluateJavaScript("window.__w40FinalState").second == "rendered") break
                }

                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w40Transitions.join(',')").second)
                    .toEqual("uninitialized->initialized,initialized->rendering,rendering->rendered")
                expect(runtime.evaluateJavaScript("typeof window.getInitialData").second).toEqual("undefined")
                expect(runtime.evaluateJavaScript("window.__w40Consumed && window.__w40Consumed.page").second)
                    .toEqual("watch")
                expect(runtime.evaluateJavaScript("window.__w40FinalState").second).toEqual("rendered")
            } finally {
                runtime.dispose()
            }
        }
    }
