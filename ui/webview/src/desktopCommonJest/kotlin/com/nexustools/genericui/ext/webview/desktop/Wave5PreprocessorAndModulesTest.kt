package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEsModuleLoader
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave5PreprocRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave5PreprocessorAndModulesSuite: JestSuiteNode = jestSuite("Wave5PreprocessorAndModulesTest") {

    it("covers derived class constructors with comments, templates, regex, nested classes, and bare returns", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5PreprocRuntime(jsErrors)
        try {
            val code = """
                class BaseItem {
                    constructor(n) {
                        this.baseVal = n;
                    }
                }
                class ChildItem extends BaseItem {
                    constructor(n, skipEarly) {
                        // line comment inside derived constructor
                        /* block comment inside derived constructor */
                        var tpl = `prefix-${'$'}{n}`;
                        var rx = /item-[0-9]+/i;
                        class InnerHelper extends BaseItem {
                            constructor(k) {
                                super(k + 1);
                                this.helperVal = k;
                            }
                        }
                        super(n * 2);
                        this.tpl = tpl;
                        this.matched = rx.test('item-42');
                        this.inner = new InnerHelper(3).baseVal;
                        if (skipEarly) {
                            return;
                        }
                        this.full = true;
                    }
                    #secret = 9;
                    #compute(x) { return this.#secret + x; }
                    readSecret(x) { return this.#compute(x); }
                }
                var c1 = new ChildItem(5, true);
                var c2 = new ChildItem(4, false);
                window.__clsOut = [
                    c1.baseVal, c1.tpl, c1.matched, c1.inner, Boolean(c1.full),
                    c2.baseVal, Boolean(c2.full), c2.readSecret(6)
                ].join('|');
            """.trimIndent()
            val pre = NjsEs6Preprocessor.preprocess(code)
            expect(pre.contains("class ChildItem")).toBe(false)

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$code</script></body></html>", "https://wave5-cls.test/")
            expect(runtime.evaluateJavaScript("window.__clsOut").second)
                .toEqual("10|prefix-5|true|4|false|8|true|15")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers async nested scope skipping, free arguments in nested classes, block close braces, and optional call splits", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5PreprocRuntime(jsErrors)
        try {
            val code = """
                function Maker(v) { this.v = v; }
                Maker.prototype.getV = function() { return this.v; };

                async function outerAsync(a, b) {
                    var argCount = arguments.length;
                    class LocalBox {
                        constructor(x) { this.x = arguments.length + x; }
                    }
                    function syncInner(p) { return p + 1; }
                    async function innerAsyncFn(p) {
                        var w = await Promise.resolve(p);
                        return w * 2;
                    }
                    var innerArrow1 = async (z) => { return await Promise.resolve(z + 10); };
                    var innerArrow2 = async z => await Promise.resolve(z + 20);
                    var dynName = 'dynM';
                    var holder = {
                        async m(v) { return await Promise.resolve(v + 1); },
                        async [dynName](v) { return await Promise.resolve(v + 2); }
                    };

                    var v1 = await innerAsyncFn(a);
                    var v2 = await innerArrow1(b);
                    var v3 = await innerArrow2(1);
                    var v4 = await holder.m(3);
                    var v5 = await holder.dynM(4);
                    var box = new LocalBox(5);
                    return argCount + ':' + syncInner(0) + ':' + v1 + ':' + v2 + ':' + v3 + ':' + v4 + ':' + v5 + ':' + box.x;
                }

                // Block close braces + optional chaining + splitTrailingMemberAccess + nullish
                function blkFn() { return 1; }
                var strProtoCheck = 'abc'?.toUpperCase();
                var rxCheck = /xyz/i?.source;
                var newCheck = new Maker(77)?.getV();
                var holder2 = {
                    sub: { fn: function(x) { return x + 5; } },
                    'k': function(x) { return x * 3; }
                };
                if (true) { var tmpBlk = 'a}'; /b}/.test('b}'); }
                var optBracketCall = holder2['k']?.(4);
                var optCommentMember = holder2 /* mid */ .sub?.fn?.(6);
                var nullishVal = (null /* c */ ?? ('hi' ?? 'x'));

                window.__asyncScopeOut = '';
                outerAsync(3, 4).then(function(r) {
                    window.__asyncScopeOut = r + '|' + strProtoCheck + '|' + rxCheck + '|' + newCheck + '|' + optBracketCall + '|' + optCommentMember + '|' + nullishVal;
                });
            """.trimIndent()

            runtime.loadHtml("<!DOCTYPE html><html><body><script>$code</script></body></html>", "https://wave5-async-scope.test/")
            for (i in 0 until 10) {
                runBlocking { delay(10L) }
                runtime.stepPeriodicTick(16f)
            }
            expect(runtime.evaluateJavaScript("window.__asyncScopeOut").second)
                .toEqual("2:1:6:14:21:4:6:6|ABC|xyz|77|12|11|hi")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEsModuleLoader multiline imports, export class/const destructuring, importmap JSON escapes, and onerror fallback", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5PreprocRuntime(jsErrors)
        try {
            val files = mapOf(
                "https://mod5.test/lib/exports.js" to """
                    export class Widget {
                        constructor(v) { this.v = v; }
                    }
                    export const {
                        alpha,
                        nested: { beta = 20 },
                        ...restObj
                    } = { alpha: 10, nested: {}, gamma: 30 };
                    export var [first, , third = 99] = [1, 2];
                """.trimIndent(),
                "https://mod5.test/app/main.js" to """
                    import {
                        Widget,
                        alpha,
                        beta,
                        restObj,
                        first,
                        third
                    }
                    from "@lib/exports.js";
                    window.__mod5Out = new Widget(alpha + beta + restObj.gamma + first + third).v;
                """.trimIndent()
            )
            val ctx = runtime.pluginContext
            val loader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    val body = files[url]
                    if (body != null) WebResourceResult(url, 200, "OK", "application/javascript", bytes = body.encodeToByteArray())
                    else WebResourceResult(url, 404, "Not Found", "text/plain")
                },
                preprocessScript = { NjsEs6Preprocessor.preprocess(it) }
            ).also { it.install() }

            runtime.loadHtml("<!DOCTYPE html><html><head></head><body></body></html>", "https://mod5.test/")
            val doc = ctx.engine.document
            doc.onDynamicScriptInserted = null
            val head = doc.head!!

            // Import map exercising JSON string escapes, arrays, booleans, null, numbers
            val mapEl = doc.createElement("script")
            mapEl.setAttribute("type", "importmap")
            mapEl.appendChild(
                doc.createTextNode(
                    """
                    {
                        "imports": {
                            "@lib/\u0065xports.js": "/lib/exports.js",
                            "@lib/": "/lib/"
                        },
                        "meta": {
                            "arr": [1, true, false, null, "line\n\r\t\"\\"],
                            "ver": 2
                        }
                    }
                    """.trimIndent()
                )
            )
            head.appendChild(mapEl)

            val mainMod = doc.createElement("script")
            mainMod.setAttribute("type", "module")
            mainMod.setAttribute("src", "app/main.js")
            head.appendChild(mainMod)

            // Failing inline module script (throws at eval -> exercises inline module error path)
            val badInline = doc.createElement("script")
            badInline.setAttribute("type", "module")
            badInline.appendChild(doc.createTextNode("throw new Error('inline-mod-boom');"))
            head.appendChild(badInline)

            val count = loader.processDocumentModuleScripts(doc)
            expect(count).toEqual(2)
            expect(runtime.evaluateJavaScript("window.__mod5Out").second).toEqual("160")

            // Direct minimal NjsEsModuleLoader exercising ErrorEvent fallback & window.onerror fallback
            val bareGlobal = Global(RuntimeCompiler()).apply { initStandards() }
            val bareScope = Scope(bareGlobal)
            bareScope.enter()
            try {
                val bareWin = GenericObject(bareGlobal)
                var onerrorSeen = ""
                bareWin.set("onerror", object : AbstractFunction(bareGlobal) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        onerrorSeen = "${params.getOrNull(0)}@${params.getOrNull(2)}"
                        return bareGlobal.wrap(true)
                    }
                    override fun name(): String = "onerror"
                })
                val bareLoader = NjsEsModuleLoader(
                    jsGlobal = bareGlobal,
                    engine = null,
                    scheduler = null,
                    events = null,
                    windowObj = bareWin
                )
                val handled = bareLoader.dispatchWindowError("bare-err", "https://bare.test/m.js", 7, 3, Undefined)
                expect(handled).toBe(true)
                expect(onerrorSeen).toEqual("bare-err@7")
            } finally {
                bareScope.exit()
            }
        } finally {
            runtime.dispose()
        }
    }
}
