package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsBomApisBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.NjsOffscreenAndBitmapBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsWebWorkersBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.time.TimeSource

private fun createWave4FormsRuntime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    var headlessClipText: String? = null
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        onHostPluginRequest = { pluginId, command, payload ->
            if (pluginId == WebViewHostClipboard.PLUGIN_ID) {
                try {
                    WebViewHostClipboard.handleHostClipboardRequest(command, payload)
                } catch (_: UnsupportedBackendCapabilityException) {
                    when (command) {
                        WebViewHostClipboard.CMD_WRITE_TEXT -> {
                            headlessClipText = payload?.get("text")?.takeIf { !it.isNull }?.asString() ?: ""
                            BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
                        }
                        WebViewHostClipboard.CMD_READ_TEXT -> {
                            BinaryValue.ofObject(linkedMapOf("text" to (headlessClipText?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)))
                        }
                        else -> null
                    }
                }
            } else {
                null
            }
        },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave4FormsEditingWorkersSuite: JestSuiteNode = jestSuite("Wave4FormsEditingWorkersTest") {

    it("exercises editing commands, range/caret key navigation, DataTransfer/DataTransferItemList, and ClipboardItem promise write/read", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4FormsRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="ed" contenteditable="true">Hello World</div>
                    <div id="dragImg">Drag</div>
                </body>
                </html>
                """.trimIndent(),
                "https://editing.test/"
            )

            val (_, editOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    var ed = document.getElementById("ed");
                    ed.focus();
                    var sel = window.getSelection();
                    var r = document.createRange();
                    var txt = ed.firstChild;
                    r.setStart(txt, 0);
                    r.setEnd(txt, 5);
                    sel.removeAllRanges();
                    sel.addRange(r);

                    // Toggle inline formatting on and off
                    document.execCommand("bold");
                    var afterBold = ed.innerHTML.indexOf("<b>") >= 0;
                    document.execCommand("bold");
                    var afterUnbold = ed.innerHTML.indexOf("<b>") < 0;

                    document.execCommand("italic");
                    document.execCommand("underline");
                    document.execCommand("strikethrough");
                    document.execCommand("foreColor", false, "#ff0000");
                    document.execCommand("backColor", false, "#eeeeee");
                    document.execCommand("fontName", false, "monospace");
                    document.execCommand("fontSize", false, "5");
                    document.execCommand("fontSize", false, "18");
                    document.execCommand("createLink", false, "https://link.test/");
                    document.execCommand("justifyCenter");
                    document.execCommand("formatBlock", false, "h2");
                    document.execCommand("insertUnorderedList");
                    document.execCommand("insertOrderedList");
                    var hasOl = ed.innerHTML.indexOf("<ol>") >= 0;
                    document.execCommand("insertOrderedList");
                    var unwrappedOl = ed.innerHTML.indexOf("<ol>") < 0;
                    document.execCommand("removeFormat");
                    document.execCommand("undo");
                    document.execCommand("redo");

                    // Collapsed createLink
                    var ed2 = document.createElement("div");
                    ed2.contentEditable = "true";
                    ed2.textContent = "abc";
                    document.body.appendChild(ed2);
                    var r2 = document.createRange();
                    r2.setStart(ed2.firstChild, 1);
                    r2.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(r2);
                    document.execCommand("createLink", false, "https://c.test");
                    var collapsedLinkOk = ed2.innerHTML.indexOf("https://c.test") >= 0;

                    // Put caret back in #ed for key events
                    ed.innerHTML = "abcdef";
                    var r3 = document.createRange();
                    r3.setStart(ed.firstChild, 3);
                    r3.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(r3);

                    // DataTransfer + DataTransferItemList
                    var dt = new DataTransfer();
                    dt.setData("text", "hello");
                    dt.setData("url", "https://dt.test/");
                    dt.setDragImage(document.getElementById("dragImg"), 5, 6);
                    var dtGet = dt.getData("text/plain") + "|" + dt.getData("text/uri-list");
                    dt.clearData("text");
                    var dtAfterClear = dt.getData("text/plain");
                    var f = new File(["body"], "note.txt", { type: "text/plain" });
                    dt.items.add("added-str", "text/html");
                    dt.items.add(f);
                    window.__dtItemStr = "";
                    dt.items[1].getAsString(function(s) { window.__dtItemStr = s; });
                    var dtFile = dt.items[2].getAsFile();
                    var dtTypesCount = dt.types.length;
                    var dtFilesItem = dt.files.item(0);
                    var dtIterCount = [...dt.items].length;
                    dt.items.remove(0);
                    var dtAfterRemove = dt.items.length;
                    dt.items.clear();
                    var dtAfterClearAll = dt.items.length;

                    // ClipboardItem with Promise value + navigator.clipboard.write & read
                    window.__clipOut = { done: false };
                    var ci = new ClipboardItem({
                        "text/plain": Promise.resolve("clip-from-promise")
                    });
                    navigator.clipboard.write([ci]).then(function() {
                        return navigator.clipboard.read();
                    }).then(function(items) {
                        window.__clipOut.itemCount = items.length;
                        return navigator.clipboard.readText();
                    }).then(function(txt) {
                        window.__clipOut.readBack = txt;
                        window.__clipOut.done = true;
                    });

                    return JSON.stringify({
                        afterBold: afterBold,
                        afterUnbold: afterUnbold,
                        hasOl: hasOl,
                        unwrappedOl: unwrappedOl,
                        collapsedLinkOk: collapsedLinkOk,
                        dtGet: dtGet,
                        dtAfterClear: dtAfterClear,
                        dtFileOk: !!(dtFile && dtFilesItem && dtFile.name === "note.txt"),
                        dtTypesCount: dtTypesCount,
                        dtIterCount: dtIterCount,
                        dtAfterRemove: dtAfterRemove,
                        dtAfterClearAll: dtAfterClearAll
                    });
                })()
                """.trimIndent()
            )
            expect(editOut).toEqual(
                """{"afterBold":true,"afterUnbold":true,"hasOl":true,"unwrappedOl":true,"collapsedLinkOk":true,"dtGet":"hello|https://dt.test/","dtAfterClear":"","dtFileOk":true,"dtTypesCount":3,"dtIterCount":3,"dtAfterRemove":2,"dtAfterClearAll":0}"""
            )

            // Exercise keyboard editing & caret navigation on #ed
            runtime.handleKeyEvent("keydown", "Backspace", "Backspace", 8, shift = false, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("keydown", "Delete", "Delete", 46, shift = false, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("keydown", "ArrowLeft", "ArrowLeft", 37, shift = true, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("keydown", "ArrowRight", "ArrowRight", 39, shift = false, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("keydown", "Home", "Home", 36, shift = true, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("keydown", "End", "End", 35, shift = false, ctrl = false, alt = false, meta = false, text = "")

            for (i in 0 until 8) {
                runtime.stepPeriodicTick(16f)
            }
            val (_, postOut) = runtime.evaluateJavaScript(
                """JSON.stringify({ edText: document.getElementById("ed").textContent, dtItemStr: window.__dtItemStr, clip: window.__clipOut })"""
            )
            expect(postOut).toEqual(
                """{"edText":"abef","dtItemStr":"added-str","clip":{"done":true,"itemCount":1,"readBack":"clip-from-promise"}}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises NjsFormControlsBridge textarea/select/option/optgroup and WebFormInputValidator validity & range/step matrix", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4FormsRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <form id="frm">
                        <textarea id="ta" rows="4" cols="30" minlength="2" maxlength="20">hello world</textarea>
                        <select id="sel" name="choice">
                            <optgroup label="G1" disabled>
                                <option id="opt1" value="v1">One</option>
                            </optgroup>
                            <option id="opt2" value="v2" selected>Two</option>
                        </select>
                        <input id="inEmail" type="email" value="bad-email">
                        <input id="inUrl" type="url" value="http://">
                        <input id="inPat" type="text" pattern="[A-Z]{3}" value="12">
                        <input id="inShort" type="text" minlength="5" value="ab">
                        <input id="inNum" type="number" min="10" max="20" step="2" value="11">
                        <input id="inRange" type="range" min="0" max="10" step="2" value="99">
                        <input id="inDate" type="date" min="2024-01-01" max="2024-12-31" step="2" value="2024-01-02">
                        <input id="inMonth" type="month" min="2024-01" max="2024-06" value="2024-08">
                        <input id="inWeek" type="week" min="2024-W01" max="2024-W10" value="2024-W20">
                        <input id="inTime" type="time" min="09:00" max="17:00" step="300" value="08:00">
                        <input id="inDt" type="datetime-local" min="2024-01-01T00:00" max="2024-01-31T23:59" value="2024-02-01T00:00">
                        <input id="rad1" type="radio" name="rg" required>
                        <input id="rad2" type="radio" name="rg">
                    </form>
                </body>
                </html>
                """.trimIndent(),
                "https://forms.test/"
            )

            val (_, formRes) = runtime.evaluateJavaScript(
                """
                (function() {
                    var ta = document.getElementById("ta");
                    ta.wrap = "hard";
                    ta.setSelectionRange(0, 5, "forward");
                    ta.setRangeText("hi", 0, 5, "select");
                    var taSel = ta.selectionStart + ":" + ta.selectionEnd + ":" + ta.selectionDirection + ":" + ta.value;
                    ta.setRangeText("!", 2, 2, "start");
                    ta.setRangeText("?", 3, 3, "end");
                    ta.setRangeText("X", 0, 1, "preserve");
                    var badSelMode = false;
                    try { ta.setRangeText("y", 0, 1, "bogus"); } catch (e) { badSelMode = true; }
                    ta.defaultValue = "def";
                    var taMeta = ta.wrap + "|" + ta.rows + "x" + ta.cols + "|" + ta.minLength + "/" + ta.maxLength + "|" + ta.textLength + "|" + ta.defaultValue;

                    var sel = document.getElementById("sel");
                    var opt1 = document.getElementById("opt1");
                    var opt2 = document.getElementById("opt2");
                    var newOpt = document.createElement("option");
                    newOpt.value = "v3";
                    newOpt.textContent = "Three";
                    sel.add(newOpt, opt2);
                    var optListCount = sel.options.length;
                    var spreadOpts = [...sel.options].length;
                    sel.length = 4;
                    var afterGrow = sel.length;
                    sel.length = 3;
                    sel.selectedIndex = 2;
                    var selInfo = [
                        sel.type, sel.size, opt1.disabled, opt2.form === document.getElementById("frm"),
                        opt2.label, opt2.defaultSelected, sel.selectedOptions.length,
                        sel.item(0).value, sel.options.namedItem("opt2") === opt2,
                        optListCount, spreadOpts, afterGrow
                    ].join("|");
                    sel.remove(0);

                    function vState(id) {
                        var el = document.getElementById(id);
                        return [
                            el.validity.valid, el.validity.typeMismatch, el.validity.patternMismatch,
                            el.validity.tooShort, el.validity.rangeUnderflow, el.validity.rangeOverflow,
                            el.validity.stepMismatch, el.validity.valueMissing,
                            el.validationMessage.length > 0
                        ].join(",");
                    }

                    var inNum = document.getElementById("inNum");
                    var underMsg = "";
                    inNum.value = "2";
                    underMsg = inNum.validationMessage;
                    inNum.value = "99";
                    var overMsg = inNum.validationMessage;

                    return JSON.stringify({
                        taSel: taSel,
                        badSelMode: badSelMode,
                        taMeta: taMeta,
                        selInfo: selInfo,
                        emailV: vState("inEmail"),
                        urlV: vState("inUrl"),
                        patV: vState("inPat"),
                        shortV: vState("inShort"),
                        dateV: vState("inDate"),
                        monthV: vState("inMonth"),
                        weekV: vState("inWeek"),
                        timeV: vState("inTime"),
                        dtV: vState("inDt"),
                        radV: vState("rad1"),
                        rangeVal: document.getElementById("inRange").value,
                        underOk: underMsg.indexOf("10") >= 0,
                        overOk: overMsg.indexOf("20") >= 0
                    });
                })()
                """.trimIndent()
            )
            expect(formRes).toEqual(
                """{"taSel":"0:2:forward:hi world","badSelMode":true,"taMeta":"hard|4x30|2/20|10|def","selInfo":"select-one|0|true|true|Two|true|1|v1|true|3|3|4","emailV":"false,true,false,false,false,false,false,false,true","urlV":"false,true,false,false,false,false,false,false,true","patV":"false,false,true,false,false,false,false,false,true","shortV":"false,false,false,true,false,false,false,false,true","dateV":"false,false,false,false,false,false,true,false,true","monthV":"false,false,false,false,false,true,false,false,true","weekV":"false,false,false,false,false,true,false,false,true","timeV":"false,false,false,false,true,false,false,false,true","dtV":"false,false,false,false,false,true,false,false,true","radV":"false,false,false,false,false,false,false,true,true","rangeVal":"10","underOk":true,"overOk":true}"""
            )

            // Direct Kotlin check for WebFormInputValidator.isInRange / isValidControl / isReadOnlyControl / sanitize
            val doc = runtime.engine.document
            val inNumEl = doc.getElementById("inNum")!!
            WebFormInputValidator.setValue(inNumEl, "12")
            expect(WebFormInputValidator.isInRange(inNumEl)).toEqual(true)
            WebFormInputValidator.setValue(inNumEl, "99")
            expect(WebFormInputValidator.isInRange(inNumEl)).toEqual(false)
            expect(WebFormInputValidator.isValidControl(doc.getElementById("frm")!!)).toEqual(false)
            expect(WebFormInputValidator.isReadOnlyControl(inNumEl)).toEqual(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises standalone NjsOffscreenAndBitmapBridge fallback 2D context, ImageBitmap transfer, and convertToBlob encoders", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        NjsPlatformCompilerBootstrap.ensureInitialized(cache)
        val global = Global(RuntimeCompiler(cache)).apply { initStandards() }
        for (alias in listOf("window", "self", "globalThis")) {
            global.setHidden(alias, global)
        }
        val scheduler = NjsEventScheduler()
        NjsEs6Polyfills.install(global, scheduler)
        val engine = WebAlienDocumentEngine(320, 240, WebViewResolvedCapabilities())
        val events = NjsDomEventSystem(global, scheduler).apply {
            windowObject = global
            attachEventTargetMethods(global, global)
            installConstructors()
        }
        val registry = NjsDomNodeRegistry(global, engine, events).apply {
            windowObject = global
            installConstructors()
        }
        NjsOffscreenAndBitmapBridge(global, engine, registry).install()
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(
                    "<!DOCTYPE html><html><body><canvas id='c' width='16' height='16'></canvas></body></html>",
                    WebDomHtmlParser.HTML_OPTIONS
                ),
                url = "https://offscreen.test/",
                allowStorage = true
            )
            doc.readyState = "complete"
            engine.replaceDocument(doc)
            global.setHidden("document", registry.wrapNode(doc))
            val scope = Scope(global)
            val code = """
                (function() {
                    var oc = new OffscreenCanvas(16, 16);
                    oc.width = 20;
                    oc.height = 18;
                    var ctx = oc.getContext("2d");
                    var mismatch = oc.getContext("bitmaprenderer");
                    ctx.fillStyle = "#ff0000";
                    ctx.strokeStyle = "#00ff00";
                    ctx.globalAlpha = 0.8;
                    ctx.lineWidth = 2;
                    ctx.save();
                    ctx.scale(1, 1);
                    ctx.rotate(0);
                    ctx.translate(1, 1);
                    ctx.clearRect(0, 0, 20, 18);
                    ctx.fillRect(1, 1, 6, 6);
                    ctx.strokeRect(2, 2, 4, 4);
                    ctx.beginPath();
                    ctx.moveTo(0, 0);
                    ctx.lineTo(5, 5);
                    ctx.rect(3, 3, 4, 4);
                    ctx.closePath();
                    ctx.fill();
                    ctx.stroke();
                    ctx.fillText("Hi", 2, 10);
                    var id = ctx.getImageData(0, 0, 4, 4);
                    ctx.putImageData(id, 4, 4);
                    ctx.restore();
                    ctx.reset();

                    var oc2 = new OffscreenCanvas(8, 8);
                    var bctx = oc2.getContext("bitmaprenderer");
                    var bmp = oc.transferToImageBitmap();
                    var bmpWBefore = bmp.width;
                    ctx.drawImage(bmp, 0, 0);
                    ctx.drawImage(bmp, 0, 0, 4, 4);
                    ctx.drawImage(bmp, 0, 0, 4, 4, 1, 1, 4, 4);
                    bctx.transferFromImageBitmap(bmp);

                    window.__blobTypes = [];
                    oc.convertToBlob({ type: "image/png" }).then(function(b) { window.__blobTypes.push(b.type); });
                    oc.convertToBlob({ type: "image/jpeg", quality: 0.7 }).then(function(b) { window.__blobTypes.push(b.type); });
                    oc.convertToBlob({ type: "image/webp" }).then(function(b) { window.__blobTypes.push(b.type); });
                    return [oc.width, oc.height, mismatch === null, id.width, id.data.length, bmpWBefore, bmp.width].join("|");
                })()
            """.trimIndent()
            val out = global.compiler?.compile(code, "https://offscreen.test/", false)?.exec(global, scope)?.toString()
            expect(out).toEqual("20|18|true|4|64|20|0")
            scheduler.flushReadyTimersAndPump()
            val blobTypes = global.compiler?.compile("window.__blobTypes.join(',')", "https://offscreen.test/", false)
                ?.exec(global, scope)?.toString()
            expect(blobTypes).toEqual("image/png,image/jpeg,image/webp")
        } finally {
            scheduler.clearAll()
            engine.dispose()
        }
    }

    it("exercises NjsWebWorkersBridge timers, atob/btoa, crypto, fetch, MessagePort transfer, and structured clone in WorkerRuntimeInstance", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        NjsPlatformCompilerBootstrap.ensureInitialized(cache)
        val global = Global(RuntimeCompiler(cache)).apply { initStandards() }
        for (alias in listOf("window", "self", "globalThis")) {
            global.setHidden(alias, global)
        }
        val jsErrors = ArrayList<String>()
        val consoleErrors = ArrayList<String>()
        val scheduler = NjsEventScheduler().apply {
            onError = { err -> jsErrors.add(err.message ?: err::class.simpleName ?: "SchedulerError") }
        }
        NjsEs6Polyfills.install(global, scheduler)
        val engine = WebAlienDocumentEngine(640, 480, WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WORKERS to true))
        val events = NjsDomEventSystem(global, scheduler).apply {
            windowObject = global
            attachEventTargetMethods(global, global)
            installConstructors()
        }
        val registry = NjsDomNodeRegistry(global, engine, events).apply {
            windowObject = global
            installConstructors()
        }
        val workers = NjsWebWorkersBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            windowObj = global,
            onConsoleLog = { lvl, msg -> if (lvl == "error") consoleErrors.add(msg) },
            njsCompilationCache = cache
        ).apply { install() }
        val scope = Scope(global)
        try {
            workers.scriptLoader = { url, _ ->
                if (url.endsWith("/w.js")) {
                    true to """
                        self.onmessage = function(e) {
                            var port = e.data.port;
                            var badB64 = false;
                            try { atob("!!!"); } catch (err) { badB64 = true; }
                            var rnd = crypto.getRandomValues(new Uint8Array(4));
                            var tid = setTimeout("self.__strFired = true;", 0);
                            var iid = setInterval(function() {}, 100);
                            clearInterval(iid);
                            fetch("https://w.test/data.json").then(function(r) {
                                return r.json();
                            }).then(function(j) {
                                port.postMessage({
                                    val: j.x,
                                    badB64: badB64,
                                    rndLen: rnd.length,
                                    dateOk: e.data.dt instanceof Date,
                                    bytesLen: e.data.buf.length
                                });
                            }).catch(function(err) {
                                port.postMessage({ err: String(err) });
                            });
                        };
                    """.trimIndent()
                } else {
                    false to "404"
                }
            }
            workers.fetchHook = { _, _, wGlobal ->
                val p = JSPromise.Instance(wGlobal, wGlobal.Promise)
                val resp = GenericObject(wGlobal).apply {
                    setHidden("json", object : com.nexustools.njs.runtime.AbstractFunction(wGlobal) {
                        override fun call(_this: com.nexustools.njs.runtime.BaseObject, vararg params: com.nexustools.njs.runtime.BaseObject): com.nexustools.njs.runtime.BaseObject {
                            val jp = JSPromise.Instance(wGlobal, wGlobal.Promise)
                            val obj = GenericObject(wGlobal).apply { set("x", wGlobal.wrap(42.0)) }
                            jp.resolve(obj)
                            return jp
                        }
                        override fun name(): String = "json"
                    })
                }
                p.resolve(resp)
                p
            }
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument("<!DOCTYPE html><html><body></body></html>", WebDomHtmlParser.HTML_OPTIONS),
                url = "https://w.test/index.html",
                allowStorage = true
            )
            doc.readyState = "complete"
            engine.replaceDocument(doc)
            global.setHidden("document", registry.wrapNode(doc))
            val script = NjsEs6Preprocessor.preprocess(
                """
                (function() {
                    window.__wDone = false;
                    window.__wErr = null;
                    var mc = new MessageChannel();
                    mc.port1.onmessage = function(ev) {
                        window.__wReply = ev.data;
                        window.__wDone = true;
                    };
                    mc.port1.start();
                    var w = new Worker("/w.js");
                    w.onerror = function(ev) {
                        window.__wErr = (ev && ev.message) || String(ev);
                        window.__wDone = true;
                    };
                    w.postMessage({
                        port: mc.port2,
                        dt: new Date(1000),
                        buf: new Uint8Array([1, 2, 3])
                    }, [mc.port2]);
                    window.__wInst = w;
                })()
                """.trimIndent()
            )
            fun evalScoped(js: String): com.nexustools.njs.runtime.BaseObject? {
                scope.enter()
                return try {
                    global.compiler?.compile(js, "https://w.test/index.html", false)?.exec(global, scope)
                } finally {
                    scope.exit()
                }
            }
            evalScoped(script)

            val deadline = TimeSource.Monotonic.markNow()
            while (deadline.elapsedNow().inWholeMilliseconds < 10_000L) {
                scope.enter()
                try {
                    for (i in 0 until 4) {
                        scheduler.drainMicrotasks()
                        val wCount = workers.pump()
                        val tCount = scheduler.flushReadyTimersAndPump(maxTimers = 32)
                        scheduler.drainMicrotasks()
                        if (wCount == 0 && tCount == 0) break
                    }
                } finally {
                    scope.exit()
                }
                val done = evalScoped("window.__wDone === true")?.toBool() ?: false
                if (done) break
                runBlocking { delay(10) }
            }
            expect(evalScoped("window.__wErr")?.toString()).toEqual("null")
            val summary = evalScoped("JSON.stringify(window.__wReply)")?.toString()
            expect(summary).toEqual("""{"val":42,"badB64":true,"rndLen":4,"dateOk":true,"bytesLen":3}""")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(consoleErrors).toEqual(emptyList<String>())
        } finally {
            try {
                scope.enter()
                try {
                    global.compiler?.compile("window.__wInst && window.__wInst.terminate();", "https://w.test/", false)
                        ?.exec(global, scope)
                } finally {
                    scope.exit()
                }
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                println("Cleanup warning (terminate worker): ${t.message}")
            }
            workers.dispose()
            scheduler.clearAll()
            events.clearAll()
            registry.clearCache()
            engine.dispose()
        }
    }
}
