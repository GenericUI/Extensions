package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave41TestRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleWarnings: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { level, message, _, _ ->
            if (level.equals("warn", ignoreCase = true)) {
                consoleWarnings.add(message)
            }
        },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave41Runtime(runtime: WebViewWorkerRuntime, steps: Int = 10) {
    for (step in 0 until steps) {
        runBlocking { delay(10L) }
        runtime.stepPeriodicTick(16f)
    }
}

@JestSuite
val webViewWave41AsyncPreprocessSuite: JestSuiteNode = jestSuite("WebViewWave41AsyncPreprocessTest") {
    describe("Wave 41 ES6+ async/await preprocessor correctness") {
        test("desugarsAsyncArrowClassFunctionAndDestructuringAfterTernaryAndNullish", timeoutMs = 30_000L) {
            expect(NjsEs6Preprocessor.PREPROCESSOR_VERSION >= 34).toBe(true)

            val snippet = """
                class SchedulerHarness {
                    constructor() {
                        this.transitions = [];
                        this.flag = true;
                        this.fallback = null;
                    }
                    getPending() {
                        return Promise.resolve("ok-val");
                    }
                    wrap(v) {
                        this.wrapped = v;
                    }
                    transition(name) {
                        this.transitions.push(name);
                    }
                    async init(cb) {
                        var id = function(x) { return x; };
                        var wrap = this.wrap.bind(this);
                        var self = this;
                        var job = this.flag ?
                        async () => {
                            let c = self.getPending();
                            c && wrap(await id(c));
                            self.transition("rendering");
                        } : () => { self.transition("fallback"); };
                        var pluginRunner = cb ? async (...args) => {
                            await id(Promise.resolve(args.join("|")));
                            return cb.apply(null, args);
                        } : null;
                        var Box = true ? class { value() { return 7; } } : null;
                        var MakeFn = false ? null : function(a, b = 3) { return a + b; };
                        var extra = this.fallback ?? await id(Promise.resolve("def"));
                        const { k } = null ?? { k: 5 };
                        var res = await job();
                        var pRes = await pluginRunner("p1", "p2");
                        this.summary = [
                            this.wrapped,
                            this.transitions.join(","),
                            pRes,
                            new Box().value(),
                            MakeFn(4),
                            extra,
                            k,
                            String(res)
                        ].join(":");
                        return this.summary;
                    }
                }
            """.trimIndent()

            val preprocessed = NjsEs6Preprocessor.preprocess(snippet)
            expect(Regex("\\basync\\s*(?:function|\\(|[A-Za-z_\$][\\w\$]*\\s*(?:=>|\\())").containsMatchIn(preprocessed)).toBe(false)
            expect(Regex("\\bawait\\s+").containsMatchIn(preprocessed)).toBe(false)

            val jsErrors = ArrayList<String>()
            val consoleWarnings = ArrayList<String>()
            val runtime = createWave41TestRuntime(jsErrors = jsErrors, consoleWarnings = consoleWarnings)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      window.__w41Result = "";
                      $snippet
                      var inst = new SchedulerHarness();
                      inst.init(function(a, b) { return a + "+" + b; }).then(function(out) {
                        window.__w41Result = out;
                      });
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave41-ternary.local/index.html")
                pumpWave41Runtime(runtime)
                expect(jsErrors).toEqual(emptyList<String>())
                expect(consoleWarnings).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w41Result").second)
                    .toEqual("ok-val:rendering:p1+p2:7:7:def:5:undefined")
            } finally {
                runtime.dispose()
            }
        }

        test("preservesRestParametersAndArgumentsObjectInAllAsyncForms", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave41TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      window.__w41ArgsResult = "";
                      const arrowRest = async (first, ...rest) => {
                        const tail = await Promise.resolve(rest.join(","));
                        return first + "|" + tail + "|" + (rest.length + 1);
                      };
                      async function declRest(a, ...rest) {
                        const awaited = await Promise.resolve(a + ":" + rest.join("/"));
                        return awaited + ":" + arguments.length;
                      }
                      class ClassRest {
                        async method(head, ...tail) {
                          const v = await Promise.resolve(tail.length);
                          return head + "#" + v + "#" + tail.join("-") + "#" + arguments.length;
                        }
                      }
                      var objRest = {
                        async run(k, ...vals) {
                          const x = await Promise.resolve(vals.join("+"));
                          return k + "=" + x + "=" + arguments.length;
                        }
                      };
                      Promise.all([
                        arrowRest("x", "y", "z"),
                        declRest("a", "b", "c", "d"),
                        new ClassRest().method("h", 1, 2),
                        objRest.run("m", 7, 8, 9)
                      ]).then(function(vals) {
                        window.__w41ArgsResult = vals.join(";");
                      });
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave41-rest.local/index.html")
                pumpWave41Runtime(runtime)
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w41ArgsResult").second)
                    .toEqual("x|y,z|3;a:b/c/d:4;h#2#1-2#3;m=7+8+9=4")
            } finally {
                runtime.dispose()
            }
        }

        test("desugarsObjectLiteralShorthandAndComputedAsyncMethods", timeoutMs = 30_000L) {
            val snippet = """
                var dynKey = "asyncDyn";
                var obj = {
                    base: 10,
                    async add(x) {
                        var v = await Promise.resolve(x);
                        return this.base + v;
                    },
                    async [dynKey](y, ...more) {
                        var sum = await Promise.resolve(y + more.length);
                        return this.base * sum;
                    }
                };
            """.trimIndent()

            val preprocessed = NjsEs6Preprocessor.preprocess(snippet)
            expect(Regex("\\basync\\s+(?:add|\\[dynKey\\])").containsMatchIn(preprocessed)).toBe(false)
            expect(Regex("\\bawait\\s+").containsMatchIn(preprocessed)).toBe(false)

            val jsErrors = ArrayList<String>()
            val runtime = createWave41TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      window.__w41ObjMethod = "";
                      $snippet
                      Promise.all([obj.add(5), obj.asyncDyn(2, 9, 8)]).then(function(vals) {
                        window.__w41ObjMethod = vals.join(",");
                      });
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave41-objmethod.local/index.html")
                pumpWave41Runtime(runtime)
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w41ObjMethod").second).toEqual("15,40")
            } finally {
                runtime.dispose()
            }
        }

        test("desugarsNestedAwaitInsideAwaitInStrictInnerFirstOrder", timeoutMs = 30_000L) {
            val snippet = """
                async function runNested(order) {
                    function inner(x) {
                        order.push("inner:" + x);
                        return Promise.resolve(x * 10);
                    }
                    function outer(a, b) {
                        order.push("outer:" + a + "," + b);
                        return Promise.resolve(a + b);
                    }
                    var r1 = await outer(1, await inner(2));
                    var r2 = await await Promise.resolve(Promise.resolve(42));
                    return r1 + ":" + r2 + ":" + order.join("|");
                }
            """.trimIndent()

            val preprocessed = NjsEs6Preprocessor.preprocess(snippet)
            expect(Regex("\\bawait\\s+").containsMatchIn(preprocessed)).toBe(false)

            val jsErrors = ArrayList<String>()
            val runtime = createWave41TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      window.__w41NestedAwait = "";
                      $snippet
                      runNested([]).then(function(res) {
                        window.__w41NestedAwait = res;
                      });
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave41-nestedawait.local/index.html")
                pumpWave41Runtime(runtime)
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w41NestedAwait").second)
                    .toEqual("21:42:inner:2|outer:1,20")
            } finally {
                runtime.dispose()
            }
        }

        test("isolatesInnerFunctionAndArrowScopesFromOuterAsyncAwaitHoisting", timeoutMs = 30_000L) {
            val snippet = """
                async function outerAsync() {
                    function syncHelper(await) {
                        return await + 1;
                    }
                    const arrowHelper = () => {
                        var await = 7;
                        return await * 2;
                    };
                    class InnerClass {
                        compute(await) {
                            return await + 3;
                        }
                    }
                    var a = syncHelper(10);
                    var b = arrowHelper();
                    var c = new InnerClass().compute(5);
                    var d = await Promise.resolve(a + b + c);
                    return a + ":" + b + ":" + c + ":" + d;
                }
            """.trimIndent()

            val preprocessed = NjsEs6Preprocessor.preprocess(snippet)
            expect(preprocessed.contains("await Promise")).toBe(false)
            expect(preprocessed.contains("return await + 1;")).toBe(true)
            expect(preprocessed.contains("var await = 7;")).toBe(true)

            val runtimeSnippet = """
                async function outerWithNested() {
                    var makeArrow = () => async () => {
                        let localF = x => Promise.resolve(x + 1);
                        return await localF(10);
                    };
                    async function innerFn() {
                        let localG = x => Promise.resolve(x * 2);
                        return await localG(5);
                    }
                    var holder = {
                        async innerObj() {
                            let localH = x => Promise.resolve(x + 3);
                            return await localH(4);
                        }
                    };
                    var head = await Promise.resolve("ok");
                    var a = await makeArrow()();
                    var b = await innerFn();
                    var c = await holder.innerObj();
                    return head + ":" + a + ":" + b + ":" + c;
                }
            """.trimIndent()

            val jsErrors = ArrayList<String>()
            val runtime = createWave41TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      window.__w41ScopeIso = "";
                      $runtimeSnippet
                      outerWithNested().then(function(res) {
                        window.__w41ScopeIso = res;
                      });
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave41-scopeiso.local/index.html")
                pumpWave41Runtime(runtime)
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w41ScopeIso").second)
                    .toEqual("ok:11:10:7")
            } finally {
                runtime.dispose()
            }
        }
    }
}
