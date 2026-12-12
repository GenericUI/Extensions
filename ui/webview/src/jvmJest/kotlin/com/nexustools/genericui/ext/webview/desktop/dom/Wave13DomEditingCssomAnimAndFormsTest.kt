package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave13DomRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    allowSvg: Boolean = true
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
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun pumpWave13Dom(runtime: WebViewWorkerRuntime, expr: String, maxRounds: Int = 50) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(20f)
        if (runtime.evaluateJavaScript(expr).second == "true") break
    }
}

@JestSuite
val wave13DomEditingCssomAnimAndFormsSuite: JestSuiteNode = jestSuite("Wave13DomEditingCssomAnimAndFormsTest") {

    it("covers NjsDomNodeRegistry TreeWalker/NodeIterator, tables, progress/meter/dialog/output, canvas, dataset/classList/relList, and slot APIs", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave13DomRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head><title>InitialT</title></head>
                <body>
                    <div id="box" class="c1 c2" data-my-key="val1" title="tip" style="color: red;">HelloWorld<!--com--><span id="child1">A</span><span id="child2">B</span></div>
                    <form id="fm13">
                        <fieldset id="fs13">
                            <label id="lblFor" for="prog13">L</label>
                            <progress id="prog13" value="0.4" max="2"></progress>
                            <meter id="mtr13" min="0" max="10" low="2" high="8" optimum="5" value="6"></meter>
                            <output id="out13">initOut</output>
                        </fieldset>
                    </form>
                    <ol id="ol13" start="5"><li>One</li></ol>
                    <dialog id="dlg13">Dialog</dialog>
                    <table id="tbl13"><tbody><tr><td id="td13" colspan="2" rowspan="3">Cell</td></tr></tbody></table>
                    <canvas id="cv13" width="20" height="10"></canvas>
                    <a id="lnk13" rel="noopener noreferrer" href="/p">Link</a>
                    <div id="slotHost"></div>
                    <script>
                        // Document APIs
                        document.designMode = "on";
                        var dm = document.designMode;
                        document.designMode = "off";
                        document.title = "UpdatedT13";
                        document.dir = "rtl";
                        document.cookie = "a=1";
                        var byNameCnt = document.getElementsByName("none").length;
                        var nsEl = document.createElementNS("http://www.w3.org/2000/svg", "svg");
                        var comNode = document.createComment("c-node");
                        var legEvt = document.createEvent("Event");
                        var box = document.getElementById("box");
                        var txt = box.firstChild;
                        var splitTxt = txt.splitText(5);
                        splitTxt.data = "world!";

                        // NodeIterator & TreeWalker with acceptNode object filter
                        var ni = document.createNodeIterator(box, 1, { acceptNode: function(n) { return n.tagName === "SPAN" ? 1 : 3; } });
                        var ni1 = ni.nextNode();
                        var ni2 = ni.nextNode();
                        var niPrev = ni.previousNode();

                        var tw = document.createTreeWalker(box, 1, function(n) { return n.tagName === "SPAN" ? 1 : 3; });
                        var twFirst = tw.firstChild();
                        var twNextSib = tw.nextSibling();
                        var twParent = tw.parentNode();
                        var twLast = tw.lastChild();
                        var twPrevSib = tw.previousSibling();

                        // importNode & adoptNode & cloneNode & compareDocumentPosition
                        var otherDoc = document.implementation.createHTMLDocument("Sub");
                        var foreign = otherDoc.createElement("div");
                        foreign.innerHTML = "<span>F</span>";
                        var imp = document.importNode(foreign, true);
                        var adp = document.adoptNode(otherDoc.createElement("p"));
                        var cmpPos = box.compareDocumentPosition(document.getElementById("child1"));

                        // Element attributes, classList, style, dataset, insertAdjacent
                        var attrLen = box.attributes.length;
                        var attr0 = box.attributes.item(0);
                        var attrCls = box.attributes.getNamedItem("class");
                        box.setAttributeNS(null, "data-ns", "vns");
                        var gotNs = box.getAttributeNS(null, "data-ns");
                        box.toggleAttribute("data-tog", true);
                        var hasTog = box.hasAttribute("data-tog");
                        box.classList.toggle("c3", true);
                        box.classList.replace("c2", "c2b");
                        var clsItem = box.classList.item(1);
                        delete box.dataset.myKey;
                        box.style.setProperty("background-color", "blue", "important");
                        var bgVal = box.style.getPropertyValue("background-color");
                        var bgPrio = box.style.getPropertyPriority("background-color");
                        box.style.removeProperty("background-color");
                        box.hidden = true;
                        box.hidden = false;

                        var insEl = document.createElement("b");
                        insEl.textContent = "B";
                        box.insertAdjacentElement("beforebegin", insEl);
                        box.insertAdjacentHTML("afterend", "<i id='insAfter'>I</i>");

                        // Form / fieldset / progress / meter / output / dialog / ol / table / canvas / link / slot
                        var fs = document.getElementById("fs13");
                        var prog = document.getElementById("prog13");
                        prog.max = 4;
                        prog.value = 1;
                        var mtr = document.getElementById("mtr13");
                        mtr.min = 1; mtr.max = 20; mtr.low = 3; mtr.high = 15; mtr.optimum = 10; mtr.value = 8;
                        var out13 = document.getElementById("out13");
                        out13.defaultValue = "d0";
                        out13.value = "d1";
                        var lbl = document.getElementById("lblFor");
                        var ol = document.getElementById("ol13");
                        ol.start = 9;
                        var dlg = document.getElementById("dlg13");
                        dlg.showModal();
                        dlg.close("ret13");
                        var tbl = document.getElementById("tbl13");
                        var newRow = tbl.insertRow(0);
                        var newCell = newRow.insertCell(0);
                        newCell.textContent = "NC";
                        var rowCnt = tbl.rows.length;
                        var cellCnt = newRow.cells.length;
                        var td13 = document.getElementById("td13");
                        var spanSum = td13.colSpan + td13.rowSpan;

                        var cv = document.getElementById("cv13");
                        cv.width = 24;
                        cv.height = 12;
                        var ctx = cv.getContext("2d");
                        ctx.fillStyle = "#ff0000";
                        ctx.fillRect(0, 0, 10, 10);
                        var dUrl = cv.toDataURL("image/png");
                        window.__blobLen = -1;
                        cv.toBlob(function(b) { window.__blobLen = b ? b.size : 0; }, "image/png");

                        var lnk = document.getElementById("lnk13");
                        lnk.relList.add("nofollow");
                        lnk.relList.replace("noopener", "noreferrer2");
                        lnk.relList.toggle("tag", true);
                        var relItems = [];
                        lnk.relList.forEach(function(v) { relItems.push(v); });

                        var sh = document.getElementById("slotHost");
                        var sr = sh.attachShadow({ mode: "open" });
                        sr.innerHTML = "<slot name='s1'></slot>";
                        var slEl = sr.querySelector("slot");
                        var slChild = document.createElement("span");
                        slChild.setAttribute("slot", "s1");
                        sh.appendChild(slChild);
                        var assignedCnt = slEl.assignedNodes({ flatten: true }).length + slEl.assignedElements({ flatten: true }).length;

                        window.__w13DomReg = [
                            dm, document.title, document.dir, document.cookie,
                            nsEl.namespaceURI !== null, comNode.nodeType, legEvt.type !== undefined,
                            splitTxt.data, ni1.id, ni2.id, niPrev.id,
                            twFirst.nodeType, twNextSib.data, twParent.id, twLast.id, twPrevSib.id,
                            imp.childNodes.length, adp.tagName, (cmpPos & 16) !== 0,
                            attrLen > 0, attr0 !== null, attrCls !== null, gotNs, hasTog,
                            clsItem, box.dataset.myKey === undefined, bgVal, bgPrio,
                            document.getElementById("insAfter") !== null,
                            fs.form.id, lbl.htmlFor, lbl.control.id,
                            prog.position, mtr.optimum, out13.type, prog.labels.length, out13.labels.length,
                            ol.start, dlg.returnValue, rowCnt, cellCnt, spanSum,
                            dUrl.indexOf("data:image/png") === 0, relItems.length, assignedCnt,
                            byNameCnt
                        ].join("|");
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w13-domreg.test/index.html")
            pumpWave13Dom(runtime, "window.__blobLen > 0")

            val (_, res) = runtime.evaluateJavaScript("window.__w13DomReg")
            expect(res).toEqual(
                "on|UpdatedT13|rtl|a=1|true|8|true|world!|child1|child2|child1|3|world!|box|child2|child1|1|P|true|true|true|true|vns|true|c2b|true|blue|important|true|fm13|prog13|prog13|0.25|10|output|1|0|9|ret13|2|1|5|true|4|2|0"
            )
            expect(runtime.evaluateJavaScript("window.__blobLen > 0").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge cross-element Range extract/delete, formatBlock/justify/lists/undo/redo, and error guards", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave13DomRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="ed13" contenteditable="true"><p id="p1">Alpha <b>Beta</b> Gamma<!--c--></p><p id="p2">Delta</p></div>
                    <script>
                        var errs = 0;
                        function tryCatch(fn) { try { fn(); } catch (e) { errs++; } }
                        var ed = document.getElementById("ed13");
                        var p1 = document.getElementById("p1");
                        var p2 = document.getElementById("p2");

                        var r = document.createRange();
                        tryCatch(function() { r.setStart(document.doctype, 0); });
                        tryCatch(function() { r.setStart(p1.firstChild, 999); });
                        tryCatch(function() { r.insertNode(document); });
                        var od = document.implementation.createHTMLDocument("Other");
                        var odEl = od.createElement("div");
                        var odR = od.createRange();
                        odR.selectNodeContents(odEl);
                        tryCatch(function() { r.compareBoundaryPoints(0, odR); });

                        // Cross-element range extractContents & cloneContents
                        var bNode = p1.querySelector("b");
                        r.setStart(p1.firstChild, 2);
                        r.setEnd(p2.firstChild, 3);
                        var cloned = r.cloneContents();
                        var frag = document.createDocumentFragment();
                        var sp = document.createElement("span");
                        sp.textContent = "INS";
                        frag.appendChild(sp);
                        r.collapse(true);
                        r.insertNode(frag);
                        var rectsLen = r.getClientRects().length;
                        var bRect = r.getBoundingClientRect();

                        // Selection + execCommand formatting, lists, alignment, undo/redo
                        var sel = window.getSelection();
                        sel.selectAllChildren(p2);
                        document.execCommand("justifyCenter");
                        var alignVal = document.queryCommandValue("justifyCenter");
                        document.execCommand("justifyLeft");
                        document.execCommand("justifyRight");
                        document.execCommand("formatBlock", false, "h2");
                        document.execCommand("insertUnorderedList");
                        document.execCommand("insertUnorderedList");
                        var hasIns = ed.textContent.indexOf("INS") >= 0;
                        sel.selectAllChildren(ed);
                        document.execCommand("insertText", false, "Replaced13");
                        var afterText = ed.textContent;
                        document.execCommand("undo");
                        var afterUndo = ed.textContent;
                        document.execCommand("redo");
                        var afterRedo = ed.textContent;

                        window.__w13Edit = [
                            errs,
                            cloned.childNodes.length >= 2,
                            hasIns && afterText.indexOf("Replaced13") >= 0 && afterUndo.indexOf("Replaced13") === -1 && afterRedo.indexOf("Replaced13") >= 0,
                            rectsLen >= 0,
                            typeof bRect.width,
                            alignVal !== undefined
                        ].join("|");
                    </script>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w13-edit.test/index.html")
            expect(runtime.evaluateJavaScript("window.__w13Edit").second).toEqual("4|true|true|true|number|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsCssomAndGeometryBridge, NjsWebAnimationsBridge, and NjsFontLoaderBridge", timeoutMs = 25_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave13DomRuntime(jsErrors)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl.endsWith("/ok.woff2")) {
                    WebResourceResult(reqUrl, 200, "OK", "font/woff2", bytes = byteArrayOf(0x77, 0x4F, 0x46, 0x32, 1, 2, 3, 4))
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        @font-face { font-family: "CssOkFont"; src: url("/ok.woff2"); }
                        @font-face { font-family: "LocalOnly"; src: local("Arial"); }
                        .anim-tgt { width: 40px; height: 40px; opacity: 0.2; }
                    </style>
                </head>
                <body>
                    <div id="geomParent" style="position: relative; width: 200px; height: 150px; overflow: auto;">
                        <div id="geomChild" class="anim-tgt" style="position: absolute; left: 20px; top: 30px;">G</div>
                        <div id="geomFixed" style="position: fixed; left: 0; top: 0;">F</div>
                        <div id="geomHidden" style="display: none;">H</div>
                        <div style="width: 400px; height: 400px;">Spacer</div>
                    </div>
                    <div id="shAdopted"></div>
                    <script>
                        // CSSOM: CSSStyleSheet, adoptedStyleSheets, MediaQueryList, DOMMatrix, geometry
                        var sheet = new CSSStyleSheet();
                        sheet.replaceSync(".adopted-c { z-index: 42; }");
                        sheet.insertRule(".added-c { opacity: 0.9; }", 1);
                        sheet.deleteRule(1);
                        document.adoptedStyleSheets = [sheet];
                        sheet.disabled = false;

                        var sh = document.getElementById("shAdopted");
                        var sr = sh.attachShadow({ mode: "open" });
                        sr.adoptedStyleSheets = [sheet];
                        sr.innerHTML = "<div class='adopted-c'>S</div>";

                        var mql = window.matchMedia("(min-width: 500px)");
                        var mqlChanges = 0;
                        mql.onchange = function() { mqlChanges++; };
                        var legacyFn = function() { mqlChanges++; };
                        mql.addListener(legacyFn);
                        mql.removeListener(legacyFn);

                        var mat = new DOMMatrix().translate(10, 20).scale(2, 3).rotate(90);
                        var mat2 = mat.multiply(new DOMMatrix([1, 0, 0, 1, 5, 5]));
                        var pt = mat2.transformPoint({ x: 1, y: 2, z: 3, w: 1 });

                        var gp = document.getElementById("geomParent");
                        var gc = document.getElementById("geomChild");
                        var gf = document.getElementById("geomFixed");
                        var gh = document.getElementById("geomHidden");
                        gp.scrollLeft = 12;
                        gp.scrollTop = 18;
                        gp.scrollTo({ left: 20, top: 25 });
                        gc.scrollIntoView();
                        var cs = getComputedStyle(gc);
                        var geomStr = [
                            gc.offsetLeft >= 0, gc.offsetTop >= 0, gc.offsetParent !== null,
                            gf.offsetParent === null, gh.offsetParent === null,
                            gp.clientWidth > 0, gp.clientHeight > 0,
                            gp.scrollWidth >= gp.clientWidth, gp.scrollHeight >= gp.clientHeight,
                            cs.getPropertyValue("opacity") !== "", cs.getPropertyPriority("opacity") === ""
                        ].join(":");

                        // Web Animations: KeyframeEffect, Animation methods/events/easings, document.getAnimations
                        var animErrs = 0;
                        try { document.getAnimations(); } catch (e) { animErrs++; }
                        var eff = new KeyframeEffect(gc, { opacity: [0.1, 0.9], easing: "ease-in-out" }, { duration: 80, delay: 10, endDelay: 5, iterations: 2, direction: "alternate", fill: "both", easing: "steps(4, start)" });
                        eff.setKeyframes([{ opacity: 0.2 }, { opacity: 0.8 }]);
                        var kfs = eff.getKeyframes();
                        var timing = eff.getTiming();
                        var anim = new Animation(eff, document.timeline);
                        anim.id = "anim13";
                        anim.startTime = 0;
                        window.__animFinished = false;
                        anim.onfinish = function() { window.__animFinished = true; };
                        anim.play();
                        anim.pause();
                        anim.play();
                        anim.reverse();
                        anim.updatePlaybackRate(1.5);
                        anim.persist();
                        var docAnimsCnt = document.getAnimations().length;
                        var elAnimsCnt = gc.getAnimations().length;
                        anim.finish();

                        // FontFace & FontFaceSet
                        var fontErrs = 0;
                        try { new FontFace("OnlyOne"); } catch (e) { fontErrs++; }
                        try { new FontFace("", "url(/ok.woff2)"); } catch (e) { fontErrs++; }
                        try { new FontFaceSet(); } catch (e) { fontErrs++; }

                        var buf = new ArrayBuffer(8);
                        var u8 = new Uint8Array(buf);
                        u8[0] = 0x77; u8[1] = 0x4F; u8[2] = 0x46; u8[3] = 0x32;
                        var ffBin = new FontFace("BinFont13", u8, { weight: "700", style: "italic" });
                        ffBin.display = "swap";
                        var ffUrl = new FontFace("UrlFont13", "url(/ok.woff2)");
                        var ffFail = new FontFace("FailFont13", "url(/missing.woff2)");
                        document.fonts.add(ffBin);
                        document.fonts.add(ffUrl);
                        document.fonts.add(ffFail);
                        var iterated = 0;
                        document.fonts.forEach(function() { iterated++; });
                        var vals = 0;
                        for (var f of document.fonts.values()) vals++;

                        window.__w13FontsDone = false;
                        Promise.all([
                            ffBin.loaded,
                            ffUrl.load(),
                            ffFail.load().catch(function() { return "rejected"; }),
                            document.fonts.load("16px UrlFont13")
                        ]).then(function(arr) {
                            window.__w13FontsRes = [
                                ffBin.status, ffUrl.status, arr[2],
                                document.fonts.check("16px UrlFont13"),
                                document.fonts.check("16px sans-serif"),
                                iterated >= 3, vals >= 3,
                                document.fonts.delete(ffFail),
                                document.fonts.status
                            ].join("|");
                            window.__w13FontsDone = true;
                        });

                        window.__w13CssomAnim = [
                            geomStr,
                            mat.isIdentity,
                            typeof pt.x,
                            animErrs,
                            kfs.length,
                            timing.iterations,
                            anim.id,
                            docAnimsCnt >= 1,
                            elAnimsCnt >= 1,
                            fontErrs
                        ].join("|");
                    </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w13-cssom.test/index.html")
            runtime.resizeViewport(320, 240)
            pumpWave13Dom(runtime, "window.__w13FontsDone === true")

            expect(runtime.evaluateJavaScript("window.__w13CssomAnim").second)
                .toEqual("true:true:true:true:true:true:true:true:true:true:true|false|number|0|2|2|anim13|true|true|3")
            expect(runtime.evaluateJavaScript("window.__animFinished").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w13FontsRes").second)
                .toEqual("loaded|loaded|rejected|true|true|true|true|true|loaded")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebAlienDocumentEngine SVG bounds/clip/srcset/paint, WebDomSelectorMatcher, and WebFormInputValidator", timeoutMs = 25_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val diagMsgs = ArrayList<String>()
        val mediaEvents = ArrayList<String>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 640,
            initialHeight = 480,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_SHADOW_DOM to true,
                WebViewCapabilities.FEATURE_SVG to true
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
                WebResourceResult(reqUrl, 200, "OK", "image/png", bytes = tinyPngBytes)
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <base href="https://w13-eng.test/sub/">
                    <link rel="shortcut icon" href="fav.png">
                    <style>
                        .zero-rect { width: 40px; height: 40px; position: absolute; clip: rect(0, 0, 0, 0); }
                        .zero-inset { width: 40px; height: 40px; clip-path: inset(50% 50%); }
                        .zero-circle { width: 40px; height: 40px; clip-path: circle(0px); }
                        .zero-ellipse { width: 40px; height: 40px; clip-path: ellipse(0px 10px); }
                    </style>
                </head>
                <body>
                    <div id="hitBox" class="alpha beta" data-list="one two" lang="en-US" style="width: 100px; height: 50px; background: rgb(10, 20, 30);">
                        <a id="lnk" href="/x">Link</a>
                        <span id="emptySpan"></span>
                    </div>
                    <div class="zero-rect"></div>
                    <div class="zero-inset"></div>
                    <div class="zero-circle"></div>
                    <div class="zero-ellipse"></div>
                    <img id="srcsetImg" srcset="small.png 100w, big.png 800w" sizes="(min-width: 400px) 400px, 100px" style="width: 50px; height: 50px; object-fit: cover; object-position: left 10px top 20%;">
                    <svg id="svgRoot" width="120" height="80" viewBox="0 0 120 80">
                        <g id="svgGrp">
                            <circle id="svgC" cx="20" cy="20" r="10"/>
                            <ellipse id="svgE" cx="50" cy="20" rx="12" ry="6"/>
                            <rect id="svgR" x="10" y="30" width="20" height="15"/>
                            <line id="svgL" x1="0" y1="0" x2="30" y2="30"/>
                            <polygon id="svgPoly" points="5,5 25,5 15,20"/>
                            <path id="svgPath" d="M 10 10 L 40 30"/>
                            <text id="svgTxt" x="5" y="60" font-size="16">SVG</text>
                        </g>
                    </svg>
                    <canvas id="cvEng" width="16" height="16"></canvas>
                    <form id="vf">
                        <input id="num" type="number" min="2" max="10" step="2" value="4">
                        <input id="rng" type="range" min="0" max="10" step="2" value="15">
                        <input id="dt" type="date" min="2025-01-01" max="2025-12-31" value="2025-06-15">
                        <input id="mo" type="month" value="2025-06">
                        <input id="wk" type="week" value="2025-W24">
                        <input id="tm" type="time" value="12:30:00">
                        <input id="dtl" type="datetime-local" value="2025-06-15T12:30">
                        <input id="em" type="email" multiple value="a@b.com, bad-email">
                        <input id="ur" type="url" value="https://example.com">
                        <input id="pat" type="text" pattern="[a-z]+" minlength="3" maxlength="8" value="12">
                        <input id="chkReq" type="checkbox" required>
                        <input id="radReq1" type="radio" name="rgrp" required>
                        <input id="radReq2" type="radio" name="rgrp" required>
                        <input id="fileReq" type="file" required>
                        <datalist id="dl"><option id="dlIn" value="x"></option></datalist>
                        <input id="selTxt" type="text" value="abcdef">
                    </form>
                </body>
                </html>
            """.trimIndent()

            val parsedDoc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                url = "https://w13-eng.test/index.html",
                allowStorage = true
            )
            engine.replaceDocument(parsedDoc)
            engine.ensureLayoutSynced()
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            expect(engine.resolveDocumentBaseUrl()).toEqual("https://w13-eng.test/sub/")
            expect(engine.extractFaviconUrl()).toEqual("https://w13-eng.test/sub/fav.png")
            engine.emitMediaEvent(engine.document.getElementById("hitBox")!!, "play")
            expect(mediaEvents).toEqual(listOf("div:play"))

            // Paint path inspection hit + miss + hitTestElements
            val paintHit = engine.inspectPaintPathAt(20, 20)
            val paintMiss = engine.inspectPaintPathAt(5000, 5000)
            expect(paintHit.isNotEmpty()).toBe(true)
            expect(paintMiss.isNotEmpty()).toBe(true)
            expect(engine.hitTestElements(20.0, 20.0).isNotEmpty()).toBe(true)

            // Canvas dataUrl & SVG bounds
            val cvPng = engine.canvasToDataUrl(engine.document.getElementById("cvEng")!!, "image/png")
            val cvWebp = engine.canvasToDataUrl(engine.document.getElementById("cvEng")!!, "image/webp")
            expect(cvPng.startsWith("data:image/png;base64,")).toBe(true)
            expect(cvWebp.startsWith("data:image/webp;base64,")).toBe(true)
            for (svgId in listOf("svgGrp", "svgC", "svgE", "svgR", "svgL", "svgPoly", "svgPath", "svgTxt")) {
                val rect = engine.computeDomRect(engine.document.getElementById(svgId)!!)
                expect(rect.width >= 0.0 && rect.height >= 0.0).toBe(true)
            }

            // WebDomSelectorMatcher coverage
            val doc = engine.document
            val hitBox = doc.getElementById("hitBox")!!
            expect(WebDomSelectorMatcher.matches(hitBox, "div[data-list~='two'][lang|='en'][data-list^='one'][data-list$='two'][data-list*='ne t' i]")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("emptySpan")!!, ":empty:last-child:last-of-type")).toBe(true)
            expect(WebDomSelectorMatcher.matches(doc.getElementById("lnk")!!, ":link:first-of-type")).toBe(true)
            expect(WebDomSelectorMatcher.matches(hitBox, "div:has(> a#lnk)")).toBe(true)
            expect(WebDomSelectorMatcher.computeSpecificity("div#hitBox.alpha[lang|='en']:hover::before").ids).toEqual(1)

            // WebFormInputValidator coverage
            val numEl = doc.getElementById("num")!!
            val rngEl = doc.getElementById("rng")!!
            val dtEl = doc.getElementById("dt")!!
            val moEl = doc.getElementById("mo")!!
            val wkEl = doc.getElementById("wk")!!
            val tmEl = doc.getElementById("tm")!!
            val dtlEl = doc.getElementById("dtl")!!
            expect(WebFormInputValidator.getValue(rngEl)).toEqual("10")
            WebFormInputValidator.stepUp(numEl, 2)
            expect(WebFormInputValidator.getValue(numEl)).toEqual("8")
            WebFormInputValidator.stepDown(numEl, 1)
            expect(WebFormInputValidator.getValue(numEl)).toEqual("6")

            expect(WebFormInputValidator.valueAsNumber(dtEl).isFinite()).toBe(true)
            expect(WebFormInputValidator.valueAsNumber(moEl).isFinite()).toBe(true)
            expect(WebFormInputValidator.valueAsNumber(wkEl).isFinite()).toBe(true)
            expect(WebFormInputValidator.valueAsNumber(tmEl).isFinite()).toBe(true)
            expect(WebFormInputValidator.valueAsNumber(dtlEl).isFinite()).toBe(true)
            WebFormInputValidator.setValueAsNumber(moEl, 660.0)
            expect(WebFormInputValidator.getValue(moEl)).toEqual("2025-01")
            WebFormInputValidator.setValueAsDateEpochMs(dtEl, 1735689600000L)
            expect(WebFormInputValidator.getValue(dtEl)).toEqual("2025-01-01")
            WebFormInputValidator.stepUp(dtEl, 1)
            expect(WebFormInputValidator.getValue(dtEl)).toEqual("2025-01-02")

            expect(WebFormInputValidator.evaluateValidity(doc.getElementById("em")!!).typeMismatch).toEqual(true)
            expect(WebFormInputValidator.evaluateValidity(doc.getElementById("ur")!!).valid).toEqual(true)
            val patFlags = WebFormInputValidator.evaluateValidity(doc.getElementById("pat")!!)
            expect(patFlags.patternMismatch).toEqual(true)
            expect(patFlags.tooShort).toEqual(true)
            expect(WebFormInputValidator.evaluateValidity(doc.getElementById("chkReq")!!).valueMissing).toEqual(true)
            expect(WebFormInputValidator.evaluateValidity(doc.getElementById("radReq1")!!).valueMissing).toEqual(true)
            expect(WebFormInputValidator.evaluateValidity(doc.getElementById("fileReq")!!).valueMissing).toEqual(true)
            expect(WebFormInputValidator.willValidate(doc.getElementById("dlIn")!!)).toBe(false)

            val selTxt = doc.getElementById("selTxt")!!
            WebFormInputValidator.setSelectionRange(selTxt, 1, 4, "forward")
            WebFormInputValidator.setRangeText(selTxt, "XY", selectMode = "select")
            expect(WebFormInputValidator.getValue(selTxt)).toEqual("aXYef")
            expect(WebFormInputValidator.selectionStart(selTxt)).toEqual(1)
            expect(WebFormInputValidator.selectionEnd(selTxt)).toEqual(3)
            WebFormInputValidator.setRangeText(selTxt, "Z", 0, 1, "preserve")
            expect(WebFormInputValidator.getValue(selTxt)).toEqual("ZXYef")

            engine.resizeViewport(400, 300)
        } finally {
            engine.disposeDocumentResources()
        }
    }
}
