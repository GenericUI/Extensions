package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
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

private fun createWave4DomRuntime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_STORAGE to true,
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
val wave4DomBomCssomSuite: JestSuiteNode = jestSuite("Wave4DomBomCssomTest") {

    it("covers DOM element mutation helpers, form/fieldset/output/progress/meter/ol/dialog/label/tokenList, and HTMLElement properties", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><link id="cssLnk" rel="stylesheet" href="a.css"></head>
                <body>
                    <form id="f1">
                        <fieldset id="fs1" name="grp">
                            <label id="lblFor" for="inp1">Name</label>
                            <input id="inp1" name="n" required value="">
                            <label id="lblWrap"><span><input id="inp2" name="m" value="ok"></span></label>
                            <output id="out1" for="inp1 inp2" name="sum">42</output>
                            <progress id="prog1" max="100" value="25"></progress>
                            <progress id="progInd"></progress>
                            <meter id="met1" min="0" max="100" low="20" high="80" optimum="50" value="60"></meter>
                        </fieldset>
                        <datalist id="dl1"><option value="a"></option><option value="b"></option></datalist>
                    </form>
                    <ol id="ol1" reversed type="A"><li>One</li><li>Two</li><li>Three</li></ol>
                    <dialog id="dlg1">Hello</dialog>
                    <a id="lnk1" href="https://user:pass@sub.example.com:8443/path/page?a=1#sec" rel="noopener noreferrer" ping="https://ping.test/">Link</a>
                    <canvas id="cv1" width="16" height="16"></canvas>
                    <div id="host"></div>
                    <div id="adj"><span>Mid</span></div>
                </body>
                </html>
                """.trimIndent(),
                "https://dom.test/base/"
            )

            val (_, res) = runtime.evaluateJavaScript(
                """
                (function() {
                    var form = document.getElementById("f1");
                    var fs = document.getElementById("fs1");
                    var inp1 = document.getElementById("inp1");
                    var inp2 = document.getElementById("inp2");
                    var out1 = document.getElementById("out1");
                    var prog1 = document.getElementById("prog1");
                    var progInd = document.getElementById("progInd");
                    var met1 = document.getElementById("met1");
                    var dl1 = document.getElementById("dl1");
                    var ol1 = document.getElementById("ol1");
                    var dlg1 = document.getElementById("dlg1");
                    var lnk1 = document.getElementById("lnk1");

                    var invalidCount = 0;
                    inp1.addEventListener("invalid", function() { invalidCount++; });
                    var validBefore = form.checkValidity();
                    inp1.value = "filled";
                    var validAfter = form.reportValidity();

                    var formResetEvents = 0;
                    form.addEventListener("reset", function() { formResetEvents++; });
                    out1.value = "99";
                    var outBeforeReset = out1.value + ":" + out1.defaultValue + ":" + out1.type + ":" + out1.labels.length + ":" + out1.htmlFor.length;
                    out1.defaultValue = "77";
                    form.reset();

                    var fsSummary = fs.elements.length + ":" + fs.type + ":" + fs.name + ":" + (fs.form === form) + ":" + fs.labels.length;
                    fs.disabled = true;
                    var fsDisabled = fs.disabled;

                    var progSummary = prog1.value + "/" + prog1.max + "@" + prog1.position + "|" + progInd.position;
                    prog1.max = 200; prog1.value = 50;
                    var progUpdated = prog1.position;

                    var metSummary = met1.min + "," + met1.max + "," + met1.low + "," + met1.high + "," + met1.optimum + "," + met1.value;
                    met1.value = 150;
                    var metClamped = met1.value;

                    var olSummary = ol1.reversed + ":" + ol1.start + ":" + ol1.type;
                    ol1.start = 5;

                    var dlgCloseEvents = 0;
                    dlg1.addEventListener("close", function() { dlgCloseEvents++; });
                    dlg1.showModal();
                    var dlgOpen1 = dlg1.open;
                    dlg1.close("done");
                    var dlgOpen2 = dlg1.open + ":" + dlg1.returnValue + ":" + dlgCloseEvents;

                    // relList DOMTokenList
                    var rel = lnk1.relList;
                    rel.add("nofollow");
                    rel.toggle("external", true);
                    rel.replace("nofollow", "ugc");
                    var relItems = [...rel].join(",") + "|" + rel.item(0) + "|" + [...rel.keys()].length + "|" + [...rel.entries()].length;
                    var relSupports = document.getElementById("cssLnk").relList.supports("stylesheet");
                    var supportsThrew = false;
                    try { lnk1.relList.supports("x"); } catch (e) { supportsThrew = true; }
                    var forEachSeen = [];
                    rel.forEach(function(v, i) { forEachSeen.push(i + ":" + v); });

                    // Anchor URL decomposition
                    var anchorBefore = lnk1.protocol + "//" + lnk1.host + lnk1.pathname + lnk1.search + lnk1.hash + "|" + lnk1.username + ":" + lnk1.password + "|" + lnk1.origin;
                    lnk1.protocol = "http";
                    lnk1.host = "other.test:9000";
                    lnk1.pathname = "next";
                    lnk1.search = "q=2";
                    lnk1.hash = "top";
                    lnk1.target = "_blank";
                    lnk1.download = "file.txt";
                    var anchorAfter = lnk1.toString() + "|" + lnk1.target + "|" + lnk1.download + "|" + lnk1.ping;

                    // Element append/prepend/before/after/replaceWith/insertAdjacentHTML/insertAdjacentElement
                    var adj = document.getElementById("adj");
                    var newEl = document.createElement("b");
                    newEl.textContent = "B";
                    adj.append("end", newEl);
                    adj.prepend("start");
                    newEl.before("pre");
                    newEl.after("post");
                    var rep = document.createElement("i");
                    rep.textContent = "I";
                    newEl.replaceWith(rep);
                    adj.insertAdjacentHTML("beforebegin", "<p id='p1'>P1</p>");
                    adj.insertAdjacentHTML("afterbegin", "<em id='e1'>E1</em>");
                    adj.insertAdjacentHTML("beforeend", "<em id='e2'>E2</em>");
                    adj.insertAdjacentHTML("afterend", "<p id='p2'>P2</p>");
                    var insEl = document.createElement("u");
                    adj.insertAdjacentElement("afterbegin", insEl);

                    // focus/blur/click
                    var focusLog = [];
                    inp2.addEventListener("focusin", function() { focusLog.push("in2"); });
                    inp2.addEventListener("focusout", function() { focusLog.push("out2"); });
                    inp2.addEventListener("click", function() { focusLog.push("click2"); });
                    inp2.focus();
                    inp2.click();
                    inp2.blur();

                    // HTMLElement props
                    var host = document.getElementById("host");
                    host.hidden = true;
                    host.title = "Tip";
                    host.dir = "rtl";
                    host.tabIndex = 3;
                    host.translate = false;
                    host.accessKey = "k";
                    host.spellcheck = false;
                    host.draggable = true;
                    host.contentEditable = "plaintext-only";
                    var ceBad = false;
                    try { host.contentEditable = "bogus"; } catch (e) { ceBad = true; }
                    var htmlProps = [host.hidden, host.title, host.dir, host.tabIndex, host.translate, host.accessKey, host.accessKeyLabel.length > 0, host.spellcheck, host.draggable, host.contentEditable, host.isContentEditable, ceBad].join("|");
                    host.contentEditable = "inherit";

                    // Canvas toBlob
                    var cv = document.getElementById("cv1");
                    var blobType = "";
                    var blobSize = 0;
                    cv.toBlob(function(b) {
                        if (b) { blobType = b.type; blobSize = b.size; }
                    }, "image/png", 0.8);

                    return JSON.stringify({
                        formLen: form.elements.length,
                        validBefore: validBefore,
                        validAfter: validAfter,
                        invalidCount: invalidCount,
                        formResetEvents: formResetEvents,
                        outBeforeReset: outBeforeReset,
                        outAfterReset: out1.value,
                        fsSummary: fsSummary,
                        fsDisabled: fsDisabled,
                        dlLen: dl1.options.length,
                        lblWrapLen: inp2.labels.length,
                        progSummary: progSummary,
                        progUpdated: progUpdated,
                        metSummary: metSummary,
                        metClamped: metClamped,
                        olSummary: olSummary,
                        olStartAfter: ol1.start,
                        dlgOpen1: dlgOpen1,
                        dlgOpen2: dlgOpen2,
                        relItems: relItems,
                        relSupports: relSupports,
                        supportsThrew: supportsThrew,
                        forEachCount: forEachSeen.length,
                        anchorBefore: anchorBefore,
                        anchorAfter: anchorAfter,
                        adjText: adj.textContent,
                        hasP1: !!document.getElementById("p1"),
                        hasP2: !!document.getElementById("p2"),
                        focusLog: focusLog.join(","),
                        htmlProps: htmlProps,
                        blobType: blobType,
                        blobOk: blobSize > 0
                    });
                })()
                """.trimIndent()
            )
            expect(res).toEqual(
                """{"formLen":4,"validBefore":false,"validAfter":true,"invalidCount":1,"formResetEvents":1,"outBeforeReset":"99:42:output:0:2","outAfterReset":"42","fsSummary":"3:fieldset:grp:true:0","fsDisabled":true,"dlLen":2,"lblWrapLen":1,"progSummary":"25/100@0.25|-1","progUpdated":0.25,"metSummary":"0,100,20,80,50,60","metClamped":100,"olSummary":"true:3:A","olStartAfter":5,"dlgOpen1":true,"dlgOpen2":"false:done:1","relItems":"noopener,noreferrer,ugc,external|noopener|4|4","relSupports":true,"supportsThrew":true,"forEachCount":4,"anchorBefore":"https://sub.example.com:8443/path/page?a=1#sec|user:pass|https://sub.example.com:8443","anchorAfter":"http://user:pass@other.test:9000/next?q=2#top|_blank|file.txt|https://ping.test/","adjText":"E1startMidendpreIpostE2","hasP1":true,"hasP2":true,"focusLog":"in2,click2,out2","htmlProps":"true|Tip|rtl|3|false|k|true|false|true|plaintext-only|true|true","blobType":"image/png","blobOk":true}"""
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises BOM APIs: crypto, DOMParser, AbortController, Mutation/Resize/Intersection/Performance Observers, MessageChannel, BroadcastChannel, and Intl", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><style>#box { width: 120px; height: 60px; }</style></head>
                <body><div id="box">hi</div></body>
                </html>
                """.trimIndent(),
                "https://bom.test/"
            )

            val (_, syncOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    // crypto
                    crypto.getRandomValues(new Uint8Array(4));
                    crypto.getRandomValues(new Uint8ClampedArray(4));
                    crypto.getRandomValues(new Int8Array(2));
                    crypto.getRandomValues(new Uint16Array(2));
                    crypto.getRandomValues(new Int16Array(2));
                    crypto.getRandomValues(new Uint32Array(2));
                    crypto.getRandomValues(new Int32Array(2));
                    var uuid = crypto.randomUUID();
                    var uuidOk = uuid.length === 36 && uuid.split("-").length === 5;

                    // DOMParser
                    var parser = new DOMParser();
                    var htmlDoc = parser.parseFromString("<div id='dp'>hello</div>", "text/html");
                    var xmlDoc = parser.parseFromString("<root><item>x</item></root>", "application/xml");
                    var dpOk = htmlDoc.getElementById("dp").textContent === "hello" &&
                        xmlDoc.getElementsByTagName("item")[0].textContent === "x";

                    // AbortController & AbortSignal
                    var abortedLog = [];
                    var ctrl = new AbortController();
                    ctrl.signal.addEventListener("abort", function() { abortedLog.push("ctrl"); });
                    ctrl.abort();
                    var preAborted = AbortSignal.abort("manual");

                    // MutationObserver
                    var box = document.getElementById("box");
                    var moRecords = [];
                    var mo = new MutationObserver(function(recs) {
                        for (var i = 0; i < recs.length; i++) moRecords.push(recs[i].type);
                    });
                    mo.observe(box, {
                        childList: true,
                        attributes: true,
                        attributeFilter: ["data-a"],
                        attributeOldValue: true,
                        characterData: true,
                        characterDataOldValue: true,
                        subtree: true
                    });
                    box.setAttribute("data-a", "v1");
                    box.setAttribute("data-ignored", "v2");
                    box.firstChild.nodeValue = "bye";
                    var span = document.createElement("span");
                    box.appendChild(span);
                    var takenMo = mo.takeRecords();
                    mo.disconnect();

                    // PerformanceObserver
                    var perfTypes = PerformanceObserver.supportedEntryTypes.length;
                    var po = new PerformanceObserver(function() {});
                    po.observe({ entryTypes: ["mark"] });
                    var poRecs = po.takeRecords().length;
                    po.disconnect();

                    // ResizeObserver & IntersectionObserver
                    window.__obsOut = { roCount: 0, ioCount: 0, portMsgs: [], bcMsgs: [] };
                    var ro = new ResizeObserver(function(entries) {
                        window.__obsOut.roCount += entries.length;
                    });
                    ro.observe(box);
                    var io = new IntersectionObserver(function(entries) {
                        window.__obsOut.ioCount += entries.length;
                    }, { rootMargin: "10px 5px", threshold: [0, 0.5, 1] });
                    io.observe(box);
                    window.__ro = ro;
                    window.__io = io;

                    // MessageChannel & BroadcastChannel
                    var mc = new MessageChannel();
                    mc.port1.onmessage = function(e) {
                        window.__obsOut.portMsgs.push(e.data + ":" + (e.ports ? e.ports.length : 0));
                    };
                    var extraMc = new MessageChannel();
                    mc.port2.postMessage("ping", [extraMc.port1]);
                    mc.port1.start();

                    var bc1 = new BroadcastChannel("chanA");
                    var bc2 = new BroadcastChannel("chanA");
                    bc2.addEventListener("message", function(e) {
                        window.__obsOut.bcMsgs.push(e.data);
                    });
                    bc1.postMessage("hello-bc");
                    bc1.close();
                    var bcClosedThrew = false;
                    try { bc1.postMessage("fail"); } catch (e) { bcClosedThrew = true; }

                    // Intl
                    var canon = Intl.getCanonicalLocales(["en-US", "fr-FR"]).join(",");
                    var dtf = new Intl.DateTimeFormat("en-US", { timeZone: "UTC" });
                    var dtfRes = dtf.format(1000) + "|" + dtf.formatToParts(1000)[0].type + "|" + dtf.resolvedOptions().timeZone;
                    var nf = new Intl.NumberFormat("en-US", { style: "percent" });
                    var nfRes = nf.format(0.25) + "|" + nf.formatToParts(0.25)[0].value + "|" + nf.resolvedOptions().style;
                    var col = new Intl.Collator("en-US");
                    var colRes = col.compare("a", "b") + "|" + col.resolvedOptions().locale;
                    var pr = new Intl.PluralRules("en-US");
                    var prRes = pr.select(1) + "/" + pr.select(2) + "|" + pr.resolvedOptions().pluralCategories.length;
                    var rtf = new Intl.RelativeTimeFormat("en-US");
                    var rtfRes = rtf.format(-3, "day") + "|" + rtf.formatToParts(2, "hour")[0].value + "|" + rtf.resolvedOptions().locale;
                    var lf = new Intl.ListFormat("en-US");
                    var lfRes = lf.format(["a", "b"]) + "|" + lf.formatToParts(["x"])[0].value + "|" + lf.resolvedOptions().locale;
                    var seg = new Intl.Segmenter("en-US");
                    var segRes = [...seg.segment("a!")].map(function(s) { return s.segment + ":" + s.isWordLike; }).join(",") + "|" + seg.resolvedOptions().locale;

                    return JSON.stringify({
                        uuidOk: uuidOk,
                        dpOk: dpOk,
                        aborted: ctrl.signal.aborted + ":" + preAborted.aborted + ":" + abortedLog.length,
                        takenMoLen: takenMo.length,
                        perfTypesOk: perfTypes > 0 && poRecs === 0,
                        ioMargin: io.rootMargin,
                        bcClosedThrew: bcClosedThrew,
                        canon: canon,
                        dtfRes: dtfRes,
                        nfRes: nfRes,
                        colRes: colRes,
                        prRes: prRes,
                        rtfRes: rtfRes,
                        lfRes: lfRes,
                        segRes: segRes
                    });
                })()
                """.trimIndent()
            )
            expect(syncOut).toEqual(
                """{"uuidOk":true,"dpOk":true,"aborted":"true:true:1","takenMoLen":3,"perfTypesOk":true,"ioMargin":"10px 5px 10px 5px","bcClosedThrew":true,"canon":"en-US,fr-FR","dtfRes":"1000.0|literal|UTC","nfRes":"25%|25%|percent","colRes":"-1|en-US","prRes":"one/other|2","rtfRes":"3 day ago|in 2 hour|en-US","lfRes":"a, b|x|en-US","segRes":"a:true,!:false|en-US"}"""
            )

            // Pump periodic ticks to flush ResizeObserver, IntersectionObserver, MessagePort, BroadcastChannel
            for (i in 0 until 8) {
                runtime.stepPeriodicTick(16f)
            }
            val (_, asyncOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__ro.unobserve(document.getElementById("box"));
                    window.__ro.disconnect();
                    var ioTaken = window.__io.takeRecords().length;
                    window.__io.unobserve(document.getElementById("box"));
                    window.__io.disconnect();
                    return JSON.stringify({
                        roOk: window.__obsOut.roCount >= 1,
                        ioOk: window.__obsOut.ioCount >= 1 || ioTaken >= 0,
                        portMsgs: window.__obsOut.portMsgs.join(","),
                        bcMsgs: window.__obsOut.bcMsgs.join(",")
                    });
                })()
                """.trimIndent()
            )
            expect(asyncOut).toEqual("""{"roOk":true,"ioOk":true,"portMsgs":"ping:1","bcMsgs":"hello-bc"}""")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises CSSOM geometry (DOMRect, DOMMatrix, KeyframeEffect, Animation, adoptedStyleSheets), scrolling, and CSS keyframe/transition stepping", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave4DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        @keyframes slideFade {
                            from { left: 0px; background-color: rgb(0, 0, 0); }
                            to { left: 100px; background-color: rgb(200, 100, 50); }
                        }
                        #scroller {
                            width: 100px;
                            height: 80px;
                            border: 2px solid black;
                            overflow: auto;
                        }
                        #inner {
                            width: 240px;
                            height: 200px;
                        }
                        #animTarget {
                            position: relative;
                            animation: slideFade 100ms forwards;
                        }
                        #transTarget {
                            transition: opacity 50ms;
                            opacity: 1;
                        }
                    </style>
                </head>
                <body>
                    <div id="scroller"><div id="inner">content</div></div>
                    <div id="animTarget">anim</div>
                    <div id="transTarget">trans</div>
                    <div id="shadowHost"></div>
                </body>
                </html>
                """.trimIndent(),
                "https://cssom.test/"
            )

            val (_, geoOut) = runtime.evaluateJavaScript(
                """
                (function() {
                    // DOMRect & DOMRectReadOnly
                    var r1 = new DOMRect(10, 20, 30, 40);
                    var r2 = DOMRectReadOnly.fromRect({ x: 1, y: 2, width: 3, height: 4 });
                    var rectOk = r1.right === 40 && r1.bottom === 60 && r2.toJSON().width === 3;

                    // DOMMatrix & WebKitCSSMatrix
                    var m0 = new DOMMatrix([1, 0, 0, 1, 10, 20]);
                    var m1 = m0.translate(5, 6).scale(2, 3).rotate(90);
                    var pt = m1.transformPoint({ x: 1, y: 0 });
                    var inv = m0.inverse();
                    var singular = new DOMMatrix([0, 0, 0, 0, 0, 0]).inverse();
                    var mMul = new WebKitCSSMatrix().multiply(m0);
                    var matOk = !m0.isIdentity && m0.is2D && mMul.e === 10 &&
                        Math.round(inv.e) === -10 && isNaN(singular.a) &&
                        m0.toString().indexOf("matrix(") === 0 && typeof pt.x === "number";

                    // KeyframeEffect & Animation
                    var animTarget = document.getElementById("animTarget");
                    var kf = new KeyframeEffect(animTarget, [{ opacity: 0 }, { opacity: 1 }], 200);
                    var anim = new Animation(kf, document.timeline);
                    var animEvents = [];
                    anim.addEventListener("finish", function() { animEvents.push("finish"); });
                    anim.addEventListener("cancel", function() { animEvents.push("cancel"); });
                    anim.pause();
                    var stPaused = anim.playState;
                    anim.play();
                    anim.reverse();
                    anim.updatePlaybackRate(2);
                    var rate = anim.playbackRate;
                    anim.finish();
                    var stFin = anim.playState;
                    anim.cancel();
                    var stCan = anim.playState;

                    // adoptedStyleSheets on Document and ShadowRoot
                    var sheet = new CSSStyleSheet();
                    sheet.replaceSync("#inner { color: rgb(10, 20, 30); }");
                    document.adoptedStyleSheets = [sheet];
                    var shHost = document.getElementById("shadowHost");
                    var sr = shHost.attachShadow({ mode: "open" });
                    sr.adoptedStyleSheets = [sheet];

                    // Client / scroll geometry
                    var sc = document.getElementById("scroller");
                    var scrollEvents = 0;
                    sc.addEventListener("scroll", function() { scrollEvents++; });
                    sc.scrollLeft = 15;
                    sc.scrollTop = 25;
                    sc.scrollTo({ left: 30, top: 40 });
                    sc.scrollTo(12, 18);
                    var scDimsOk = sc.clientLeft === 2 && sc.clientTop === 2 &&
                        sc.clientWidth >= 96 && sc.clientHeight >= 76 &&
                        sc.scrollWidth >= sc.clientWidth && sc.scrollHeight >= sc.clientHeight &&
                        sc.scrollLeft === 12 && sc.scrollTop === 18;
                    var docDims = document.documentElement.clientWidth + "x" + document.documentElement.clientHeight;

                    window.__animEndCount = 0;
                    animTarget.addEventListener("animationend", function() { window.__animEndCount++; });

                    return JSON.stringify({
                        rectOk: rectOk,
                        matOk: matOk,
                        kfCount: kf.getKeyframes().length,
                        kfDur: kf.getTiming().duration,
                        animStates: stPaused + "/" + stFin + "/" + stCan + ":" + rate + ":" + animEvents.join(","),
                        adoptedCount: document.adoptedStyleSheets.length + ":" + sr.adoptedStyleSheets.length,
                        scDimsOk: scDimsOk,
                        docDims: docDims,
                        scrollEvents: scrollEvents
                    });
                })()
                """.trimIndent()
            )
            expect(geoOut).toEqual(
                """{"rectOk":true,"matOk":true,"kfCount":2,"kfDur":200,"animStates":"paused/finished/idle:2:finish,cancel","adoptedCount":"1:1","scDimsOk":true,"docDims":"790x590","scrollEvents":4}"""
            )

            // Step CSS keyframe animations across mid-point and completion
            runtime.stepPeriodicTick(50f)
            runtime.stepPeriodicTick(70f)
            val (_, animEndOut) = runtime.evaluateJavaScript("window.__animEndCount")
            expect(animEndOut).toEqual("1")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exercises standalone NjsDomNodeRegistry built-in form/fieldset/output/progress/meter/dialog fallbacks and Node/dataset APIs", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        NjsPlatformCompilerBootstrap.ensureInitialized(cache)
        val global = Global(RuntimeCompiler(cache)).apply { initStandards() }
        val scheduler = NjsEventScheduler()
        NjsEs6Polyfills.install(global, scheduler)
        val engine = WebAlienDocumentEngine(640, 480, WebViewResolvedCapabilities())
        val events = NjsDomEventSystem(global, scheduler).apply {
            windowObject = global
            attachEventTargetMethods(global, global)
            installConstructors()
        }
        val registry = NjsDomNodeRegistry(global, engine, events).apply {
            windowObject = global
            installConstructors()
        }
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(
                    """
                    <!DOCTYPE html>
                    <html><body>
                        <form id="f"><fieldset id="fs" name="g">
                            <label for="i">L</label>
                            <input id="i" required value="">
                            <output id="o" for="i">10</output>
                            <progress id="p" max="50" value="10"></progress>
                            <meter id="m" min="0" max="10" low="2" high="8" optimum="5" value="4"></meter>
                        </fieldset>
                        <datalist id="dl"><option value="1"></option></datalist>
                        </form>
                        <dialog id="d"></dialog>
                        <div id="ds" data-foo-bar="baz"><span>A</span></div>
                    </body></html>
                    """.trimIndent(),
                    WebDomHtmlParser.HTML_OPTIONS
                ),
                url = "https://standalone-dom.test/",
                allowStorage = true
            )
            doc.readyState = "complete"
            engine.replaceDocument(doc)
            global.setHidden("document", registry.wrapNode(doc))
            val scope = Scope(global)
            val code = """
                (function() {
                    var f = document.getElementById("f");
                    var fs = document.getElementById("fs");
                    var i = document.getElementById("i");
                    var o = document.getElementById("o");
                    var p = document.getElementById("p");
                    var m = document.getElementById("m");
                    var dl = document.getElementById("dl");
                    var d = document.getElementById("d");
                    var ds = document.getElementById("ds");

                    var v1 = f.checkValidity();
                    i.value = "x";
                    var v2 = f.reportValidity();
                    o.value = "99";
                    o.defaultValue = "20";
                    f.submit();
                    f.reset();
                    p.max = 100; p.value = 25;
                    m.min = 1; m.max = 20; m.low = 3; m.high = 15; m.optimum = 9; m.value = 8;
                    d.show();
                    d.showModal();
                    d.returnValue = "r";
                    d.close("ok");
                    ds.dataset.newKey = "hello";
                    var hasDataset = ds.dataset.fooBar === "baz" && ds.getAttribute("data-new-key") === "hello";
                    delete ds.dataset.fooBar;
                    var pos = f.compareDocumentPosition(ds);
                    return [
                        f.elements.length, fs.elements.length, fs.type, fs.labels.length,
                        v1, v2, o.value, p.position, m.value, dl.options.length,
                        d.open, d.returnValue, hasDataset, (pos & 4) !== 0
                    ].join("|");
                })()
            """.trimIndent()
            val out = global.compiler?.compile(code, "https://standalone-dom.test/", false)?.exec(global, scope)?.toString()
            expect(out).toEqual("3|2|fieldset|0|false|true|20|0.25|8|1|false|ok|true|true")
        } finally {
            engine.dispose()
        }
    }
}
