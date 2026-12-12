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
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createWave5DomRuntime(jsErrors: MutableList<String> = ArrayList()): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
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
val wave5DomEditingAndBomSuite: JestSuiteNode = jestSuite("Wave5DomEditingAndBomTest") {

    it("covers NjsDomNodeRegistry select, selectionStart/End, iframe sandbox, label.control, table rows/cells, and element.animate", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                    <label id="lblWrap"><span><select id="sel" multiple><option id="o1">One</option><option id="o2" selected>Two</option></select></span></label>
                    <textarea id="ta">abcdef</textarea>
                    <iframe id="ifr" sandbox="allow-scripts" allow="fullscreen" referrerpolicy="no-referrer" loading="lazy"></iframe>
                    <table id="tbl">
                        <thead id="th"></thead>
                        <tbody id="tb"><tr><td>A</td></tr></tbody>
                        <tfoot id="tf"></tfoot>
                    </table>
                    <div id="animBox">box</div>
                </body></html>
                """.trimIndent(),
                "https://wave5-dom.test/"
            )
            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    var sel = document.getElementById('sel');
                    var o1 = document.getElementById('o1');
                    var o2 = document.getElementById('o2');
                    var selBefore = sel.multiple + ':' + sel.options.length + ':' + sel.selectedOptions.length + ':' + sel.selectedIndex;
                    sel.selectedIndex = 0;
                    o2.selected = true;
                    o1.text = 'Uno';
                    sel.multiple = false;

                    var ta = document.getElementById('ta');
                    ta.selectionStart = 2;
                    ta.selectionEnd = 5;
                    var selRange1 = ta.selectionStart + '-' + ta.selectionEnd;
                    ta.setSelectionRange(1, 4);
                    var selRange2 = ta.selectionStart + '-' + ta.selectionEnd;

                    var ifr = document.getElementById('ifr');
                    ifr.sandbox = 'allow-same-origin';
                    var sbVal = ifr.sandbox.toString();
                    ifr.sandbox = null;

                    var lbl = document.getElementById('lblWrap');
                    var ctrlTag = lbl.control ? lbl.control.tagName : 'NONE';

                    var tbl = document.getElementById('tbl');
                    var tb = document.getElementById('tb');
                    var r0 = tbl.insertRow(0);
                    var rEnd = tb.insertRow(-1);
                    var c0 = rEnd.insertCell(0);
                    c0.textContent = 'Z';

                    var anim = document.getElementById('animBox').animate([{ opacity: 0 }, { opacity: 1 }], 50);
                    var animCount = document.getElementById('animBox').getAnimations().length;

                    return JSON.stringify({
                        selBefore: selBefore,
                        o1Text: o1.text,
                        selRange1: selRange1,
                        selRange2: selRange2,
                        sbVal: sbVal,
                        ctrlTag: ctrlTag,
                        tblRows: tbl.rows.length,
                        tBodies: tbl.tBodies.length,
                        hasHeadFoot: !!(tbl.tHead && tbl.tFoot),
                        rEndCells: rEnd.cells.length,
                        animCount: animCount,
                        hasAnim: !!anim
                    });
                })()
                """.trimIndent()
            )
            expect(res).toEqual(
                """{"selBefore":"true:2:1:1","o1Text":"Uno","selRange1":"2-5","selRange2":"1-4","sbVal":"allow-same-origin","ctrlTag":"SELECT","tblRows":3,"tBodies":1,"hasHeadFoot":true,"rEndCells":1,"animCount":1,"hasAnim":true}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge forwardDelete, backwardDelete across nodes, insertHTML, formatBlock, insertOrderedList/UnorderedList, and justify", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                    <div id="ed" contenteditable="true"><span id="s1">AB</span><span id="s2">CD</span></div>
                </body></html>
                """.trimIndent(),
                "https://wave5-edit.test/"
            )
            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    var ed = document.getElementById('ed');
                    var s1 = document.getElementById('s1');
                    var s2 = document.getElementById('s2');
                    ed.focus();

                    // Place collapsed caret at start of s2 text -> delete backward across boundary into s1
                    var sel = window.getSelection();
                    var r = document.createRange();
                    r.setStart(s2.firstChild, 0);
                    r.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(r);
                    document.execCommand('delete');

                    // Forward delete at end of s1 text -> crosses into s2
                    r.setStart(s1.firstChild, s1.firstChild.nodeValue.length);
                    r.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(r);
                    document.execCommand('forwardDelete');

                    // insertHTML + insertLineBreak + justifyCenter + formatBlock + lists
                    document.execCommand('insertHTML', false, '<b>X</b>');
                    document.execCommand('insertLineBreak');
                    document.execCommand('justifyCenter');
                    document.execCommand('formatBlock', false, 'h2');
                    document.execCommand('insertUnorderedList');
                    document.execCommand('insertOrderedList');
                    document.execCommand('insertOrderedList'); // toggle off

                    return JSON.stringify({
                        text: ed.textContent,
                        hasB: !!ed.querySelector('b'),
                        hasBr: !!ed.querySelector('br')
                    });
                })()
                """.trimIndent()
            )
            expect(res).toEqual("""{"text":"AXD","hasB":true,"hasBr":true}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers standalone NjsBomApisBridge Worker/MessageChannel fallback and localStorage persistence lifecycle", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val engine = WebAlienDocumentEngine(
            initialWidth = 640,
            initialHeight = 480,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_STORAGE to true,
                WebViewCapabilities.FEATURE_WORKERS to true
            )
        )
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        val scope = Scope(global)
        val scheduler = NjsEventScheduler()
        val logs = ArrayList<String>()
        scope.enter()
        try {
            NjsEs6Polyfills.install(global, scheduler)
            for (alias in listOf("window", "self", "globalThis")) {
                global.setHidden(alias, global)
            }
            val events = NjsDomEventSystem(global, scheduler).apply {
                windowObject = global
                attachEventTargetMethods(global, global)
                installConstructors()
            }
            val registry = NjsDomNodeRegistry(global, engine, events).apply {
                windowObject = global
                installConstructors()
            }
            val bom = NjsBomApisBridge(
                jsGlobal = global,
                engine = engine,
                scheduler = scheduler,
                events = events,
                registry = registry,
                windowObj = global,
                userAgentOverride = null,
                onNavigateRequest = {},
                onReloadRequest = {},
                onConsoleLog = { lvl, msg -> logs.add("$lvl:$msg") }
            ).also { it.install() }

            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument("<!DOCTYPE html><html><body></body></html>", WebDomHtmlParser.HTML_OPTIONS),
                url = "https://bom5.test/app",
                allowStorage = true
            )
            doc.readyState = "complete"
            engine.replaceDocument(doc)
            global.setHidden("document", registry.wrapNode(doc))

            engine.resourceLoader.customFetcher = { url, _ ->
                if (url == "https://bom5.test/w.js") {
                    val body = """
                        self.onmessage = function(e) {
                            postMessage({ got: e.data.msg, arrLen: e.data.bytes.length, flag: e.data.flag });
                        };
                    """.trimIndent()
                    com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult(
                        url, 200, "OK", "application/javascript", bytes = body.encodeToByteArray()
                    )
                } else {
                    com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult(url, 404, "Not Found", "text/plain")
                }
            }

            global.compiler?.compile(
                """
                window.__bomStandalone = { workerMsg: '', mcMsg: '', errCount: 0, storVal: '' };
                localStorage.setItem('k1', 'v1');
                localStorage.setItem('k2', 'v2');
                localStorage.removeItem('k1');
                window.__bomStandalone.storVal = localStorage.key(0) + '=' + localStorage.getItem('k2') + '/' + localStorage.length;
                localStorage.clear();

                var mc = new MessageChannel();
                mc.port1.onmessage = function(e) { window.__bomStandalone.mcMsg = e.data; };
                mc.port2.postMessage('mc-standalone');

                var badW = new Worker('/missing.js');
                badW.onerror = function() { window.__bomStandalone.errCount++; };

                var w = new Worker('/w.js');
                w.onmessage = function(e) {
                    window.__bomStandalone.workerMsg = e.data.got + ':' + e.data.arrLen + ':' + e.data.flag;
                    w.terminate();
                };
                w.postMessage({ msg: 'hi', bytes: new Uint8Array([1, 2, 3]), flag: true });
                """.trimIndent(),
                "https://bom5.test/app",
                false
            )?.exec(global, scope)

            for (i in 0 until 8) {
                runBlocking { delay(5L) }
                scheduler.drainMicrotasks()
                scheduler.flushReadyTimersAndPump(maxTimers = 32)
            }
            val out = global.compiler?.compile("JSON.stringify(window.__bomStandalone)", "https://bom5.test/", false)
                ?.exec(global, scope)?.toString()
            expect(out).toEqual("""{"workerMsg":"hi:3:true","mcMsg":"mc-standalone","errCount":1,"storVal":"k2=v2/1"}""")
            expect(bom.canGoBack()).toBe(false)
            expect(bom.canGoForward()).toBe(false)
        } finally {
            scope.exit()
            scheduler.clearAll()
            engine.dispose()
        }
    }
}
