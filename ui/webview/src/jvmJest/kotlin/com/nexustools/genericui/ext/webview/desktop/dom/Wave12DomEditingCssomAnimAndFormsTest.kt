package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebFormControlPainter
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostClipboard
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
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

private fun createWave12DomRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    allowSvg: Boolean = true,
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_SVG to allowSvg,
            WebViewCapabilities.FEATURE_CANVAS2D to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

private fun pumpWave12Dom(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 40) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, v) = runtime.evaluateJavaScript(checkExpr)
        if (v == "true") break
    }
}

@JestSuite
val wave12DomEditingCssomAnimAndFormsSuite: JestSuiteNode = jestSuite("Wave12DomEditingCssomAnimAndFormsTest") {

    it("covers WebDomSelectorMatcher, WebAlienDocumentEngine, and WebFormControlPainter edge paths", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val diagMsgs = ArrayList<String>()
        val mediaEvents = ArrayList<String>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 640,
            initialHeight = 480,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_SHADOW_DOM to true,
                WebViewCapabilities.FEATURE_SVG to false
            ),
            allowFileAccess = false
        )
        engine.onDiagnosticMessage = { lvl, msg -> diagMsgs.add("$lvl:$msg") }
        engine.onMediaEvent = { el, ev -> mediaEvents.add("${el.lowerTagName}:$ev") }
        try {
            val tinyPngBytes = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            )
            engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/boom.png") -> throw RuntimeException("fetch boom")
                    reqUrl.endsWith("/bad.svg") -> WebResourceResult(reqUrl, 200, "OK", "image/svg+xml", bytes = "<svg/>".encodeToByteArray())
                    reqUrl.endsWith("/notimg.bin") -> WebResourceResult(reqUrl, 200, "OK", "application/octet-stream", bytes = byteArrayOf(1, 2, 3, 4))
                    else -> WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = tinyPngBytes)
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <link rel="icon" href="/favicon.png">
                    <style>
                        .pseudo-attr::before { content: attr(data-badge); }
                        .pseudo-none::before { content: none; }
                        .pre-wrap { white-space: pre-wrap; width: 120px; }
                        .masked-svg { width: 20px; height: 20px; mask-image: url("/bad.svg"); }
                        .masked-bin { width: 20px; height: 20px; mask-image: url("/notimg.bin"); }
                    </style>
                </head>
                <body>
                    <details id="det"><summary>S</summary><div id="hiddenInDetails">Hidden</div></details>
                    <div id="pa" class="pseudo-attr" data-badge="B1"></div>
                    <div id="pn" class="pseudo-none"></div>
                    <div id="pw" class="pre-wrap">short

very_long_word_that_exceeds_available_width</div>
                    <div class="masked-svg"></div>
                    <div class="masked-bin"></div>
                    <img id="imgNone" src="/pic.png" style="width: 40px; height: 40px; object-fit: none; object-position: right bottom;">
                    <img id="imgBoom" src="/boom.png">
                    <canvas id="cv" width="12" height="10"></canvas>
                    <form id="frm">
                        <input id="hid" type="hidden" value="h">
                        <input id="rng" type="range" min="0" max="10" step="any" style="accent-color: rgb(200, 10, 10);">
                        <input id="num" type="number" min="5" max="10" value="7">
                        <input id="dt" type="date" min="2020-01-01" max="2025-01-01" value="2022-06-01">
                        <input id="tm" type="time">
                        <input id="dtl" type="datetime-local">
                        <input id="imIn" type="image" src="/pic.png" alt="Go">
                        <input id="imNoBuf" type="image" alt="SubmitMe">
                        <meter id="mLow" min="0" max="100" low="20" high="80" optimum="10" value="50"></meter>
                        <meter id="mCrit" min="0" max="100" low="20" high="80" optimum="10" value="95"></meter>
                        <meter id="mHi1" min="0" max="100" low="20" high="80" optimum="90" value="85"></meter>
                        <meter id="mHi2" min="0" max="100" low="20" high="80" optimum="90" value="50"></meter>
                        <meter id="mHi3" min="0" max="100" low="20" high="80" optimum="90" value="5"></meter>
                        <select id="sel"><option id="opt1">One</option></select>
                        <textarea id="ta" contenteditable="plaintext-only">hi</textarea>
                    </form>
                    <dialog id="dlg" open>DialogBody</dialog>
                    <video id="vid"></video>
                    <div id="chainOuter"><div><div id="chainInner" class="item"><span id="onlySpan">Only</span></div></div></div>
                </body>
                </html>
            """.trimIndent()

            val parsedDoc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                url = "https://w12-dom.test/index.html",
                allowStorage = true
            )
            engine.replaceDocument(parsedDoc)
            val dlgEl = engine.document.getElementById("dlg")!!
            dlgEl.setPluginAttachment("webview.dialogModal", true)
            engine.ensureLayoutSynced()
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            expect(engine.extractFaviconUrl()).toEqual("https://w12-dom.test/favicon.png")
            engine.emitMediaEvent(engine.document.getElementById("vid")!!, "play")
            expect(mediaEvents.contains("video:play")).toBe(true)

            val hiddenRect = engine.computeDomRect(engine.document.getElementById("hiddenInDetails")!!)
            expect(hiddenRect.width).toBe(0.0)

            val (pngBytes, pngMime) = engine.encodeCanvasBytes(engine.document.getElementById("cv")!!)
            expect(pngMime).toEqual("image/png")
            expect(pngBytes.isNotEmpty()).toBe(true)
            expect(engine.resolveCanvasBackingBuffer(engine.document.getElementById("imgNone")!!) != null).toBe(true)

            val paintTrace = engine.inspectPaintPathAt(10, 10)
            expect(paintTrace.isNotEmpty()).toBe(true)

            // WebFormControlPainter pointer press on range(step=any) and number(stepUp/stepDown)
            val rngEl = engine.document.getElementById("rng")!!
            val numEl = engine.document.getElementById("num")!!
            rngEl.isFocusedState = true
            var changedCount = 0
            expect(WebFormControlPainter.handleControlClick(rngEl, 40f, 8f, engine) { changedCount++ }).toBe(true)
            expect(WebFormControlPainter.handleControlClick(numEl, numEl.cachedLayoutWidth.toFloat() - 4f, numEl.cachedLayoutHeight.toFloat() * 0.8f, engine) { changedCount++ }).toBe(true)
            expect(numEl.value).toEqual("6")
            expect(changedCount > 0).toBe(true)

            // WebDomSelectorMatcher extra pseudo & range & specificity branches
            val onlySpan = engine.document.getElementById("onlySpan")!!
            val selEl = engine.document.getElementById("sel")!!
            val optEl = engine.document.getElementById("opt1")!!
            val numEl2 = engine.document.getElementById("num")!!
            val dtEl = engine.document.getElementById("dt")!!
            val taEl = engine.document.getElementById("ta")!!
            onlySpan.isFullscreenState = true
            expect(WebDomSelectorMatcher.matches(onlySpan, ":fullscreen:only-child")).toBe(true)
            expect(WebDomSelectorMatcher.matches(selEl, ":enabled")).toBe(true)
            expect(WebDomSelectorMatcher.matches(optEl, ":enabled")).toBe(true)
            expect(WebDomSelectorMatcher.matches(numEl2, ":in-range")).toBe(true)
            WebFormInputValidator.setValue(numEl2, "99")
            expect(WebDomSelectorMatcher.matches(numEl2, ":out-of-range")).toBe(true)
            expect(WebDomSelectorMatcher.matches(dtEl, ":in-range")).toBe(true)
            expect(WebDomSelectorMatcher.matches(taEl, ":read-write")).toBe(true)
            expect(WebDomSelectorMatcher.maxMatchingSpecificity(onlySpan, "div > span:nth-child(n+1 of span)") != null).toBe(true)
            val compiledList = WebCssStylesheetCompiler.compileSelectorList("div > span")
            expect(WebDomSelectorMatcher.matchesCompiledList(onlySpan, compiledList)).toBe(true)
            engine.document.designMode = "on"
            expect(WebDomSelectorMatcher.matches(onlySpan, ":read-write")).toBe(true)
            engine.document.designMode = "off"
        } finally {
            engine.dispose()
        }
    }

    it("covers NjsDomNodeRegistry and NjsImageAndElementBridge DOM/Image/Picture/Canvas/Form/TokenList APIs", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave12DomRuntime(jsErrors)
        try {
            val tinyPngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            val tinyPngBytes = java.util.Base64.getDecoder().decode(tinyPngBase64)
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/broken.png") -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                    reqUrl.endsWith("/ok.js") -> WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = "window.__w12OkJs = true;".encodeToByteArray())
                    else -> WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = tinyPngBytes)
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="host" class="a b" data-my-key="val1"><!-- cmt --><span>1</span><span>2</span></div>
                    <form id="f1">
                        <label id="lbl"><span class="wrap"><input id="in1" type="text" value="abc"></span></label>
                        <output id="out1">init</output>
                        <progress id="prog1" value="30" max="100"></progress>
                        <meter id="met1" min="0" max="100" low="20" high="80" optimum="50" value="40"></meter>
                    </form>
                    <ol id="ol1" reversed><li>A</li><li>B</li></ol>
                    <table id="tbl1"></table>
                    <canvas id="cv1" width="10" height="10"></canvas>
                    <picture id="pic1">
                        <source id="src1" media="(min-width: 5000px)" srcset="/never.png">
                        <source id="src2" type="image/avif" srcset="/never2.avif">
                        <source id="src3" src="/ok-pic.png">
                        <img id="picImg" sizes="(min-width: 100px) 50vw, 100vw">
                    </picture>
                    <img id="brokenImg" src="/broken.png">
                    <script id="sc1" src="/ok.js">console.log(1);</script>
                    <script>
                        window.__w12DomOut = {};
                        var host = document.getElementById("host");
                        var cmt = host.firstChild;
                        var sp1 = host.firstElementChild;
                        var sp2 = sp1.nextElementSibling;
                        var tw = document.createTreeWalker(host, 128);
                        tw.currentNode = cmt;
                        host.classList.remove("a");
                        host.classList.toggle("b", false);
                        var repFail = host.classList.replace("missing", "x");
                        var clVal = host.classList.value + "|" + host.classList[0];
                        var dsKeys = Object.keys(host.dataset).join(",");
                        delete host.dataset.myKey;
                        host.style.cssText = "color: rgb(1, 2, 3);";
                        var attr0 = host.attributes[0] ? host.attributes[0].name : "";
                        var svgEl = document.createElementNS("http://www.w3.org/2000/svg", "rect");
                        var byCls = document.getElementsByClassName("wrap").length;
                        var byElCls = host.getElementsByClassName("nope").length;
                        var adjBad = host.insertAdjacentElement("badpos", document.createElement("div"));

                        var out1 = document.getElementById("out1");
                        out1.defaultValue = "d1";
                        out1.value = "v2";
                        var prog1 = document.getElementById("prog1");
                        var met1 = document.getElementById("met1");
                        var lblLen = out1.labels.length + prog1.labels.length + met1.labels.length;

                        var in1 = document.getElementById("in1");
                        in1.setCustomValidity("bad");
                        var valMsg = in1.validationMessage + ":" + in1.validity.customError;

                        var tbl1 = document.getElementById("tbl1");
                        var newRow = tbl1.insertRow(-1);
                        var tbodyRows = tbl1.getElementsByTagName("tbody")[0].rows.length;

                        var frag = document.createDocumentFragment();
                        var p1 = document.createElement("p");
                        p1.className = "fp";
                        frag.prepend(p1);
                        var fragInfo = frag.children.length + ":" + frag.childElementCount + ":" + frag.lastElementChild.tagName + ":" + frag.querySelectorAll(".fp").length;

                        var sibCheck = sp2.previousElementSibling === sp1 && sp1.nextElementSibling === sp2;
                        var cv1 = document.getElementById("cv1");
                        window.__blobMime = "";
                        cv1.toBlob(function(b) { window.__blobMime = b ? b.type : "none"; }, "image/png");
                        var offscreenFirst = cv1.transferControlToOffscreen();
                        var offscreenThrew = false;
                        try { cv1.transferControlToOffscreen(); } catch (e) { offscreenThrew = !!offscreenFirst; }

                        var imCtor = new Image(16, 16);
                        var optCtor = new Option("lbl", "val", true, true);
                        var picImg = document.getElementById("picImg");
                        picImg.srcset = "/ok-pic.png 1x";
                        picImg.sizes = "(min-width: 100px) 50vw, 100vw";
                        var src3 = document.getElementById("src3");
                        src3.src = "/ok-pic.png";
                        src3.media = "all";
                        src3.type = "image/png";
                        window.__decodeBadImg = false;
                        window.__decodeNonImg = false;
                        document.getElementById("brokenImg").decode().catch(function() { window.__decodeBadImg = true; });
                        HTMLImageElement.prototype.decode.call(host).catch(function() { window.__decodeNonImg = true; });

                        var sc1 = document.getElementById("sc1");
                        var illegalHtmlEl = false;
                        try { new HTMLElement(); } catch (e) { illegalHtmlEl = true; }
                        host.innerText = "replaced";
                        var animList = host.getAnimations();

                        window.__w12DomOut = {
                            cmt: cmt.data,
                            twSame: tw.currentNode === cmt,
                            sib: sibCheck,
                            repFail: repFail,
                            attr0: attr0,
                            svgNs: svgEl.namespaceURI + ":" + svgEl.localName,
                            byCls: byCls,
                            byElCls: byElCls,
                            adjBad: adjBad === null,
                            outVal: out1.defaultValue + ":" + out1.value,
                            progVal: prog1.max + ":" + prog1.value,
                            metVal: met1.min + ":" + met1.max + ":" + met1.low + ":" + met1.high + ":" + met1.optimum,
                            valMsg: valMsg,
                            tbodyRows: tbodyRows,
                            fragInfo: fragInfo,
                            offscreenThrew: offscreenThrew,
                            imOpt: imCtor.width + ":" + optCtor.value + ":" + optCtor.selected,
                            picSrc: picImg.currentSrc.indexOf("ok-pic.png") >= 0 && src3.src.indexOf("ok-pic.png") >= 0 && src3.type === "image/png",
                            scSrc: sc1.src.indexOf("/ok.js") >= 0 && sc1.text.length >= 0,
                            illegalHtmlEl: illegalHtmlEl,
                            animLen: animList.length,
                            hasActive: document.activeElement !== null
                        };
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-dom2.test/index.html")
            pumpWave12Dom(runtime, "window.__decodeBadImg && window.__decodeNonImg && window.__blobMime.length > 0")

            val (_, summary) = runtime.evaluateJavaScript(
                "[__w12DomOut.cmt, __w12DomOut.twSame, __w12DomOut.sib, __w12DomOut.repFail, __w12DomOut.byCls, __w12DomOut.adjBad, __w12DomOut.outVal, __w12DomOut.progVal, __w12DomOut.metVal, __w12DomOut.valMsg, __w12DomOut.tbodyRows, __w12DomOut.fragInfo, __w12DomOut.offscreenThrew, __w12DomOut.imOpt, __w12DomOut.picSrc, __w12DomOut.scSrc, __w12DomOut.illegalHtmlEl, __w12DomOut.animLen, __w12DomOut.hasActive, window.__blobMime, window.__decodeBadImg, window.__decodeNonImg].join('|')"
            )
            expect(summary).toEqual(
                " cmt |true|true|false|1|true|d1:v2|100:30|0:100:20:80:50|bad:true|1|1:1:P:1|true|16:val:true|true|true|true|0|true|image/png|true|true"
            )
            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge Range/Selection errors, execCommand, designMode, and NjsClipboardAndDnDBridge", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        var failClipboardWrite = false
        var osClipText = "os-clip-text"
        val runtime = createWave12DomRuntime(jsErrors) { pluginId, cmd, payload ->
            if (pluginId == WebViewHostClipboard.PLUGIN_ID) {
                when (cmd) {
                    WebViewHostClipboard.CMD_WRITE_TEXT -> {
                        if (!failClipboardWrite) {
                            osClipText = payload?.get("text")?.asString().orEmpty()
                        }
                        BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(!failClipboardWrite)))
                    }
                    WebViewHostClipboard.CMD_READ_TEXT -> {
                        BinaryValue.ofObject(linkedMapOf("text" to BinaryValue.ofString(osClipText)))
                    }
                    else -> null
                }
            } else null
        }
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="ed" contenteditable="true" style="width: 300px; height: 60px;">Hello <b>Bold</b> <!-- c --> World</div>
                    <div id="dragSrc" draggable="true" style="position: absolute; left: 10px; top: 100px; width: 40px; height: 40px;">D</div>
                    <div id="dropTgt" style="position: absolute; left: 100px; top: 100px; width: 60px; height: 60px;">T</div>
                    <script>
                        var errCount = 0;
                        function expectThrow(fn) {
                            try { fn(); } catch (e) { errCount++; }
                        }

                        var r = document.createRange();
                        expectThrow(function() { r.selectNodeContents(document.doctype); });
                        expectThrow(function() { r.compareBoundaryPoints(99, r); });
                        var detached = document.createElement("div");
                        expectThrow(function() { r.isPointInRange(detached, 0); });
                        var isInDetached = r.intersectsNode(detached);
                        expectThrow(function() { r.insertNode(document); });
                        expectThrow(function() { r.surroundContents(document.createTextNode("x")); });

                        var ed = document.getElementById("ed");
                        var bEl = ed.querySelector("b");
                        // Partial selection across element boundary for surroundContents error
                        r.setStart(ed.firstChild, 1);
                        r.setEnd(bEl.firstChild, 2);
                        expectThrow(function() { r.surroundContents(document.createElement("span")); });
                        var cloned = r.cloneContents();

                        // Selection error branches
                        var sel = window.getSelection();
                        sel.removeAllRanges();
                        expectThrow(function() { sel.getRangeAt(0); });
                        expectThrow(function() { sel.collapseToStart(); });
                        expectThrow(function() { sel.collapseToEnd(); });
                        expectThrow(function() { sel.extend(ed, 0); });
                        expectThrow(function() { sel.selectAllChildren(document.doctype); });
                        expectThrow(function() { sel.removeRange(r); });
                        expectThrow(function() { new Selection(); });

                        sel.setBaseAndExtent(ed.firstChild, 0, bEl.firstChild, 2);
                        sel.extend(ed.firstChild, 1);
                        sel.selectAllChildren(ed);
                        var supBad = document.queryCommandSupported("nonexistent");
                        var enaPaste = document.queryCommandEnabled("paste");
                        document.execCommand("bold");
                        document.execCommand("italic");
                        document.execCommand("underline");
                        document.execCommand("strikethrough");
                        document.execCommand("fontName", false, "monospace");
                        document.execCommand("fontSize", false, "14");
                        document.execCommand("formatBlock", false, "p");
                        document.execCommand("createLink", false, "https://example.com");
                        var stateStr = [
                            document.queryCommandState("bold"),
                            document.queryCommandState("italic"),
                            document.queryCommandState("underline"),
                            document.queryCommandState("strikethrough"),
                            document.queryCommandValue("fontName"),
                            document.queryCommandValue("fontSize"),
                            document.queryCommandValue("createlink")
                        ].join(",");
                        document.execCommand("insertOrderedList");
                        document.execCommand("insertOrderedList");
                        document.execCommand("removeFormat");
                        document.execCommand("insertHTML", false, "<em>Hi</em>");
                        document.execCommand("insertLineBreak");
                        document.execCommand("forwardDelete");
                        document.execCommand("copy");

                        // DataTransfer + DragEvent + ClipboardEvent + ClipboardItem
                        var dt = new DataTransfer();
                        dt.effectAllowed = "copyMove";
                        dt.setData("text/plain", "hello");
                        dt.clearData();
                        var badAdd = dt.items.add();
                        var de = new DragEvent("dragstart", { dataTransfer: dt });
                        var ce = new ClipboardEvent("copy", { clipboardData: dt });
                        expectThrow(function() { new ClipboardItem(null); });
                        expectThrow(function() { new ClipboardItem({}); });
                        var ci = new ClipboardItem({ "text/plain": Promise.resolve("clip-txt") }, { presentationStyle: "inline" });
                        window.__w12ClipRes = {
                            errCount: errCount,
                            isInDetached: isInDetached,
                            clonedChildren: cloned.childNodes.length,
                            supBad: supBad,
                            enaPaste: enaPaste,
                            stateStr: stateStr,
                            dtEff: dt.effectAllowed,
                            badAddNull: badAdd === null,
                            deType: de.type,
                            ceType: ce.type,
                            ciStyle: ci.presentationStyle,
                            readOk: false,
                            missingErr: false,
                            writeNullErr: false,
                            writeNoPlainOk: false,
                            writeRejectOk: false
                        };

                        ci.getType("text/html").catch(function() { window.__w12ClipRes.missingErr = true; });
                        navigator.clipboard.write(null).catch(function() { window.__w12ClipRes.writeNullErr = true; });
                        var ciHtml = new ClipboardItem({ "text/html": "<b>h</b>" });
                        navigator.clipboard.write([ciHtml]).then(function() { window.__w12ClipRes.writeNoPlainOk = true; });
                        navigator.clipboard.read().then(function(items) {
                            window.__w12ClipRes.readOk = items.length === 1;
                        });
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-edit.test/index.html")
            pumpWave12Dom(runtime, "window.__w12ClipRes.missingErr && window.__w12ClipRes.writeNullErr && window.__w12ClipRes.writeNoPlainOk && window.__w12ClipRes.readOk")

            // Test clipboard writeText failure path
            failClipboardWrite = true
            runtime.evaluateJavaScript(
                "navigator.clipboard.writeText('fail').catch(function(e) { window.__w12ClipRes.writeRejectOk = e.name === 'NotAllowedError'; });"
            )
            pumpWave12Dom(runtime, "window.__w12ClipRes.writeRejectOk")

            // Test keyboard & DnD events through runtime
            runtime.handleKeyEvent("down", "ArrowUp", "ArrowUp", 38, false, false, false, false, "")
            runtime.handleKeyEvent("down", "z", "KeyZ", 90, false, true, false, false, "")
            runtime.handlePointerEvent("down", 20f, 110f, 2) // button != 0
            runtime.handlePointerEvent("down", 20f, 110f, 0)
            runtime.handlePointerEvent("move", 120f, 120f, 0)
            runtime.handlePointerEvent("up", 120f, 120f, 0)

            val (_, resStr) = runtime.evaluateJavaScript(
                "[__w12ClipRes.errCount, __w12ClipRes.isInDetached, __w12ClipRes.supBad, __w12ClipRes.dtEff, __w12ClipRes.badAddNull, __w12ClipRes.ciStyle, __w12ClipRes.missingErr, __w12ClipRes.writeNullErr, __w12ClipRes.writeNoPlainOk, __w12ClipRes.readOk, __w12ClipRes.writeRejectOk].join('|')"
            )
            expect(resStr).toEqual("15|false|false|copyMove|true|inline|true|true|true|true|true")
            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsCssomAndGeometryBridge, NjsWebAnimationsBridge, and NjsFormControlsBridge", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave12DomRuntime(jsErrors) { pluginId, cmd, _ ->
            if (pluginId == WebFileListBuilder.PLUGIN_ID && cmd == WebFileListBuilder.CMD_OPEN) {
                BinaryValue.ofObject(
                    linkedMapOf(
                        "files" to BinaryValue.ofArray(
                            listOf(
                                BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("a.txt"), "size" to BinaryValue.ofInt(3), "mimeType" to BinaryValue.ofString("text/plain"))),
                                BinaryValue.ofObject(linkedMapOf("name" to BinaryValue.ofString("b.txt"), "size" to BinaryValue.ofInt(4), "mimeType" to BinaryValue.ofString("text/plain")))
                            )
                        )
                    )
                )
            } else null
        }
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        @keyframes cssKf { from { opacity: 0; } to { opacity: 1; } }
                        #cssBox { animation: cssKf 100ms linear 0ms 1 forwards; transition: opacity 50ms linear; }
                    </style>
                </head>
                <body>
                    <div id="scroller" style="width: 100px; height: 100px; overflow: auto;">
                        <div id="cssBox" style="width: 200px; height: 250px;">Box</div>
                    </div>
                    <div id="animBox" style="width: 50px; height: 50px;">Anim</div>
                    <form id="fm" action="/submit">
                        <input id="chk" type="checkbox">
                        <input id="dtIn" type="date">
                        <input id="txtIn" type="text" maxlength="10">
                        <input id="fileIn" type="file" multiple>
                        <input id="r1" type="radio" name="rg" value="A">
                        <input id="r2" type="radio" name="rg" value="B" checked>
                        <input id="solo" type="text" name="soloName" value="S">
                        <select id="sel2" size="3">
                            <option id="opA" value="a" label="OptA">A</option>
                            <option id="opB" value="b" selected>B</option>
                        </select>
                        <output id="out2">o0</output>
                    </form>
                    <script>
                        var cssBox = document.getElementById("cssBox");
                        var scroller = document.getElementById("scroller");
                        scroller.scrollBy(5, 15);
                        cssBox.scrollIntoView();

                        var cs = new CSSStyleSheet();
                        var mqlEvt = new MediaQueryListEvent("change", { matches: true, media: "(min-width: 10px)" });
                        var rect1 = DOMRectReadOnly.fromRect({ x: 1, y: 2, width: 3, height: 4 });
                        var rect2 = new DOMRect(5, 6, 7, 8);
                        var mat = new DOMMatrix();

                        var illegalTl = false;
                        try { new AnimationTimeline(); } catch (e) { illegalTl = true; }
                        var dtTl = new DocumentTimeline({ originTime: 25 });
                        var animBox = document.getElementById("animBox");
                        var eff = new KeyframeEffect(animBox, [
                            { opacity: 0, backgroundColor: "rgba(10, 20, 30, 0.2)", transform: "translateX(0px)" },
                            { opacity: 1, backgroundColor: "rgba(110, 120, 130, 0.8)", transform: "translateX(20px) scale(2)" }
                        ], { duration: "auto", iterationStart: 0.25, direction: "alternate-reverse", easing: "cubic-bezier(0, 1, 1, 0)", fill: "forwards" });
                        eff.target = animBox;
                        var wa = new Animation(eff, dtTl);
                        wa.effect = eff;
                        wa.timeline = dtTl;
                        wa.playbackRate = 0;
                        wa.currentTime = null;
                        wa.onremove = function() {};
                        var wa2 = animBox.animate([
                            { "background-color": "rgb(0, 0, 0)", opacity: 0.2 },
                            { "background-color": "rgb(100, 100, 100)", opacity: 0.8 }
                        ], { duration: 60, direction: "reverse", fill: "forwards" });
                        window.__wa2Canceled = false;
                        var wa3 = animBox.animate({ opacity: 0.5 }, 40);
                        wa3.finished.catch(function(err) { window.__wa3Canceled = err && err.name === "AbortError"; });
                        wa3.cancel();

                        // Form controls APIs
                        var chk = document.getElementById("chk");
                        chk.checked = true;
                        chk.defaultChecked = true;
                        var dtIn = document.getElementById("dtIn");
                        var nullDate = dtIn.valueAsDate;
                        dtIn.valueAsDate = NaN;
                        var txtIn = document.getElementById("txtIn");
                        var nonFileFiles = txtIn.files;
                        txtIn.files = null;
                        txtIn.formAction = "/override";
                        txtIn.maxLength = -1;
                        var badInputFlag = txtIn.validity.badInput;
                        var willVal = txtIn.willValidate;

                        var sel2 = document.getElementById("sel2");
                        sel2.disabled = false;
                        sel2.size = 4;
                        var opA = document.getElementById("opA");
                        opA.disabled = false;
                        opA.label = "NewOptA";
                        opA.defaultSelected = false;
                        var optItem0 = sel2.options.item(0);
                        var selIdx = sel2.options.selectedIndex;
                        sel2.options.remove(0);

                        var fm = document.getElementById("fm");
                        fm.method = "post";
                        fm.enctype = "multipart/form-data";
                        var rgList = fm.elements["rg"];
                        var soloEl = fm.elements["soloName"];
                        var missingEl = fm.elements["missing"];
                        var rgInfo = rgList.item(1).value + ":" + rgList[0].value + ":" + fm.elements.item(0).id + ":" + fm.length + ":" + (soloEl && soloEl.id === "solo") + ":" + (missingEl === undefined);
                        var iterCount = 0;
                        for (var fe of fm.elements) iterCount++;
                        var rIterCount = 0;
                        for (var re of rgList) rIterCount++;
                        fm.submit();

                        var out2 = document.getElementById("out2");
                        out2.defaultValue = "o1";
                        out2.value = "o2";

                        // Trigger file chooser via click() on fileIn
                        var fileIn = document.getElementById("fileIn");
                        fileIn.click();

                        window.__w12FormAnim = {
                            scrollLeft: scroller.scrollLeft,
                            mqlMatches: mqlEvt.matches,
                            rectSum: rect1.width + rect2.height,
                            illegalTl: illegalTl,
                            chkOk: chk.checked && chk.defaultChecked,
                            nullDateOk: nullDate === null && nonFileFiles === null,
                            badInputOk: badInputFlag === false && willVal === true,
                            selInfo: sel2.size + ":" + selIdx + ":" + optItem0.label + ":" + sel2.options.length,
                            rgInfo: rgInfo + ":" + iterCount + ":" + rIterCount,
                            out2Val: out2.defaultValue + ":" + out2.value,
                            fileCount: fileIn.files ? fileIn.files.length : -1
                        };
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w12-formanim.test/index.html")
            pumpWave12Dom(runtime, "window.__wa3Canceled === true")

            // Step CSS & Web animations through finish and commitStyles/play/orphan cleanup
            for (i in 0..8) runtime.stepPeriodicTick(30f)
            runtime.evaluateJavaScript("wa2.commitStyles(); wa2.play(); cssBox.parentNode.removeChild(cssBox);")
            runtime.stepPeriodicTick(30f)

            val (_, fa) = runtime.evaluateJavaScript(
                "[__w12FormAnim.scrollLeft, __w12FormAnim.mqlMatches, __w12FormAnim.rectSum, __w12FormAnim.illegalTl, __w12FormAnim.chkOk, __w12FormAnim.nullDateOk, __w12FormAnim.badInputOk, __w12FormAnim.selInfo, __w12FormAnim.rgInfo, __w12FormAnim.out2Val, __w12FormAnim.fileCount, window.__wa3Canceled].join('|')"
            )
            expect(fa).toEqual("5|true|11|true|true|true|true|4:1:NewOptA:1|B:A:chk:9:true:true:9:2|o1:o2|2|true")
            expect(jsErrors.isEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
