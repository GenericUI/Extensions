package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave10DomRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true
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
val wave10DomSelectorAndRegistrySuite: JestSuiteNode = jestSuite("Wave10DomSelectorAndRegistryTest") {

    it("covers NjsDomNodeRegistry Document, Progress/Meter/OList/Dialog/Label/Form/Iframe APIs, Element & HTMLElement prototypes", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html lang="en">
                <head><title>InitialTitle</title></head>
                <body>
                    <form id="frm">
                        <label id="lblFor" for="txt1">Name:</label>
                        <input id="txt1" name="username" type="text" value="hello" required minlength="2" maxlength="10" />
                        <label id="lblWrap"><span><input id="chk1" type="checkbox" /></span></label>
                        <input id="rad1" type="radio" name="grp" />
                        <select id="sel1" multiple>
                            <option value="a">Alpha</option>
                            <option value="b" selected>Beta</option>
                        </select>
                        <textarea id="ta1">body</textarea>
                        <progress id="prog" value="30" max="100"></progress>
                        <meter id="mtr" min="0" max="10" low="2" high="8" optimum="5" value="6"></meter>
                        <input id="subBtn" type="submit" value="Go" />
                        <input id="rstBtn" type="reset" value="Reset" />
                    </form>
                    <ol id="ol1" reversed><li>1</li><li>2</li><li>3</li></ol>
                    <dialog id="dlg">Dialog</dialog>
                    <a id="lnk" href="https://example.com" rel="noopener noreferrer" ping="/ping">Link</a>
                    <iframe id="ifr" sandbox="allow-scripts" name="subf" allow="autoplay" referrerpolicy="no-referrer" loading="lazy"></iframe>
                    <details id="det"><summary id="sum">More</summary><p>Detail</p></details>
                    <div id="host"></div>
                </body>
                </html>
                """.trimIndent(),
                "https://dom.test/page.html"
            )

            val out = runtime.evaluateJavaScript(
                """
                (function() {
                    // Document properties & collections
                    document.title = "UpdatedTitle";
                    document.dir = "ltr";
                    document.designMode = "on";
                    var dmOn = document.designMode;
                    document.designMode = "off";
                    var docProps = [
                        document.defaultView === window,
                        document.title,
                        document.dir,
                        document.URL,
                        document.documentURI,
                        document.baseURI,
                        document.domain,
                        document.characterSet,
                        document.charset,
                        document.inputEncoding,
                        document.contentType,
                        document.compatMode,
                        document.hidden,
                        document.visibilityState,
                        document.all.length > 5,
                        document.all.item(0) !== null,
                        document.all.namedItem("frm") !== null,
                        document.all.namedItem("username") !== null,
                        typeof document.timeline.currentTime === "number",
                        Array.isArray(document.getAnimations()),
                        document.getElementsByName("username").length
                    ];

                    var newDoc = document.implementation.createHTMLDocument("SubDoc");
                    var cmt = document.createComment("c");
                    var frag = document.createDocumentFragment();
                    frag.appendChild(cmt);
                    var imported = document.importNode(frag, true);
                    var adopted = document.adoptNode(newDoc.createElement("span"));
                    var tw = document.createTreeWalker(document.body, -1, null);
                    var ni = document.createNodeIterator(document.body, -1, null);

                    // Progress & Meter & OList
                    var prog = document.getElementById("prog");
                    prog.value = 50;
                    prog.max = 200;
                    var progPos = prog.position;
                    var progLbls = prog.labels.length;

                    var mtr = document.getElementById("mtr");
                    mtr.min = 1;
                    mtr.max = 20;
                    mtr.low = 3;
                    mtr.high = 15;
                    mtr.optimum = 10;
                    mtr.value = 12;

                    var ol1 = document.getElementById("ol1");
                    var olStart = ol1.start;
                    ol1.start = 5;
                    ol1.type = "a";

                    // Dialog show / showModal / close / returnValue
                    var dlg = document.getElementById("dlg");
                    var dlgClosedEvents = 0;
                    dlg.addEventListener("close", function() { dlgClosedEvents++; });
                    dlg.show();
                    var open1 = dlg.open;
                    dlg.close("ok");
                    var open2 = dlg.open;
                    var retVal = dlg.returnValue;
                    dlg.showModal();
                    dlg.returnValue = "manual";
                    dlg.close(null);

                    // Anchor ping / relList & Iframe
                    var lnk = document.getElementById("lnk");
                    var ifr = document.getElementById("ifr");
                    ifr.sandbox = "allow-same-origin";

                    // Label & Form controls
                    var lblFor = document.getElementById("lblFor");
                    var lblWrap = document.getElementById("lblWrap");
                    var txt1 = document.getElementById("txt1");
                    txt1.setSelectionRange(1, 4);
                    var selRange = [txt1.selectionStart, txt1.selectionEnd];
                    txt1.selectionStart = 2;
                    txt1.selectionEnd = 5;

                    var sel1 = document.getElementById("sel1");
                    var selCountBefore = sel1.selectedOptions.length;
                    sel1.selectedIndex = 0;
                    var selIdxAfter = sel1.selectedIndex;
                    sel1.options[1].selected = true;
                    sel1.options[1].text = "Beta2";

                    txt1.setCustomValidity("custom fail");
                    var invalidFlag = txt1.validity.customError;
                    var valMsg = txt1.validationMessage;
                    var checkFail = txt1.checkValidity();
                    txt1.setCustomValidity("");
                    var checkOk = txt1.reportValidity();

                    // Element & HTMLElement prototype methods
                    var host = document.getElementById("host");
                    host.setAttributeNS("http://www.w3.org/1999/xlink", "xlink:title", "tip");
                    var attrNs = host.getAttributeNS("http://www.w3.org/1999/xlink", "title");
                    host.toggleAttribute("data-t", true);
                    var hasAttrs = host.hasAttributes();
                    var attrNames = host.getAttributeNames();
                    host.append(adopted, "tail");
                    host.prepend("head");
                    var sib = document.createElement("b");
                    host.before(sib);
                    host.after("afterText");
                    host.insertAdjacentHTML("beforeend", "<i>i1</i>");
                    host.insertAdjacentHTML("afterbegin", "<u>u1</u>");
                    var insEl = document.createElement("em");
                    host.insertAdjacentElement("beforeend", insEl);
                    sib.replaceWith(document.createElement("strong"));

                    host.hidden = true;
                    host.hidden = false;
                    host.title = "ht";
                    host.dir = "rtl";
                    host.tabIndex = 2;
                    host.translate = false;
                    host.accessKey = "k";
                    var akl = host.accessKeyLabel;
                    host.spellcheck = false;
                    host.draggable = true;
                    host.contentEditable = "plaintext-only";
                    var ceState = [host.contentEditable, host.isContentEditable];
                    var ceBad = false;
                    try { host.contentEditable = "bogus"; } catch (e) { ceBad = true; }
                    host.contentEditable = "inherit";

                    var clickedByAttr = 0;
                    window.__onAttrFn = function() { clickedByAttr++; };
                    host.setAttribute("onclick", "window.__onAttrFn()");
                    host.click();
                    host.removeAttribute("onclick");
                    host.click();

                    var focusLog = [];
                    host.addEventListener("focus", function() { focusLog.push("f"); });
                    host.addEventListener("blur", function() { focusLog.push("b"); });
                    host.focus();
                    host.blur();

                    var sr = host.attachShadow({ mode: "open" });
                    var anim = host.animate([{ opacity: 0 }, { opacity: 1 }], 100);
                    var anims = host.getAnimations();

                    return JSON.stringify({
                        dmOn: dmOn,
                        docProps: docProps,
                        newDocTitle: newDoc.title,
                        importedNodes: imported.childNodes.length,
                        hasWalkers: tw !== null && ni !== null,
                        progPos: progPos,
                        progLbls: progLbls,
                        mtrVals: [mtr.min, mtr.max, mtr.low, mtr.high, mtr.optimum, mtr.value],
                        olStart: olStart,
                        olType: ol1.type,
                        dlg: [open1, open2, retVal, dlgClosedEvents, dlg.returnValue],
                        lnkPing: lnk.ping,
                        lnkRel: lnk.relList.contains("noopener"),
                        ifrName: ifr.name,
                        lblForOk: lblFor.htmlFor === "txt1" && lblFor.control === txt1,
                        lblWrapOk: lblWrap.control !== null,
                        selRange: selRange,
                        sel: [selCountBefore, selIdxAfter, sel1.options[1].text],
                        val: [invalidFlag, valMsg, checkFail, checkOk],
                        attrNs: attrNs,
                        hasAttrs: hasAttrs,
                        attrCount: attrNames.length,
                        ceState: ceState,
                        ceBad: ceBad,
                        clickedByAttr: clickedByAttr,
                        focusLog: focusLog,
                        hasSr: sr !== null && host.shadowRoot === sr,
                        hasAnim: anim !== null && Array.isArray(anims)
                    });
                })();
                """.trimIndent()
            ).second
            expect(jsErrors).toEqual(emptyList<String>())
            val outStr = out.orEmpty()
            expect(outStr.contains("\"dmOn\":\"on\"")).toBe(true)
            expect(outStr.contains("\"newDocTitle\":\"SubDoc\"")).toBe(true)
            expect(outStr.contains("\"progPos\":0.25")).toBe(true)
            expect(outStr.contains("\"mtrVals\":[1,20,3,15,10,12]")).toBe(true)
            expect(outStr.contains("\"olStart\":3")).toBe(true)
            expect(outStr.contains("\"dlg\":[true,false,\"ok\",2,\"\"]")).toBe(true)
            expect(outStr.contains("\"lblForOk\":true")).toBe(true)
            expect(outStr.contains("\"lblWrapOk\":true")).toBe(true)
            expect(outStr.contains("\"val\":[true,\"custom fail\",false,true]")).toBe(true)
            expect(outStr.contains("\"ceState\":[\"plaintext-only\",true]")).toBe(true)
            expect(outStr.contains("\"ceBad\":true")).toBe(true)
            expect(outStr.contains("\"clickedByAttr\":1")).toBe(true)
            expect(outStr.contains("\"focusLog\":[\"f\",\"b\"]")).toBe(true)
            expect(outStr.contains("\"hasSr\":true")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsDomEventSystem legacy initEvent/MouseEvent/KeyboardEvent and default control actions (checkbox, radio, label, details/summary, submit/reset)", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <form id="f">
                        <label id="lbl" for="cb">Toggle</label>
                        <input id="cb" type="checkbox" />
                        <input id="r1" type="radio" name="rg" />
                        <input id="r2" type="radio" name="rg" />
                        <input id="t1" type="text" value="init" />
                        <input id="rst" type="reset" />
                        <input id="sub" type="submit" />
                    </form>
                    <details id="det"><summary id="sum">Sum</summary><p>Body</p></details>
                </body>
                </html>
                """.trimIndent(),
                "https://events.test/"
            )
            val res = runtime.evaluateJavaScript(
                """
                (function() {
                    var e1 = document.createEvent("Event");
                    e1.initEvent("myev", true, true);
                    var e2 = document.createEvent("CustomEvent");
                    e2.initCustomEvent("mycev", true, false, { k: 9 });
                    var e3 = document.createEvent("UIEvent");
                    e3.initUIEvent("myui", false, false, window, 2);
                    var e4 = document.createEvent("MouseEvent");
                    e4.initMouseEvent("click", true, true, window, 1, 10, 20, 30, 40, true, false, true, false, 0, null);
                    var e5 = document.createEvent("KeyboardEvent");
                    e5.initKeyEvent("keydown", true, true, window, false, true, false, false, 13, 0);
                    var badCreate = false;
                    try { document.createEvent("BogusEvent"); } catch (err) { badCreate = true; }

                    var cb = document.getElementById("cb");
                    var r1 = document.getElementById("r1");
                    var lbl = document.getElementById("lbl");
                    var sum = document.getElementById("sum");
                    var det = document.getElementById("det");
                    var t1 = document.getElementById("t1");
                    var rst = document.getElementById("rst");
                    var sub = document.getElementById("sub");
                    var frm = document.getElementById("f");

                    var submitCount = 0;
                    var resetCount = 0;
                    var toggleCount = 0;
                    frm.addEventListener("submit", function(ev) { ev.preventDefault(); submitCount++; });
                    frm.addEventListener("reset", function() { resetCount++; });
                    det.addEventListener("toggle", function() { toggleCount++; });

                    lbl.click(); // clicks #cb -> checked=true
                    var cbAfterLbl = cb.checked;
                    r1.click(); // checks r1
                    var r1Checked = r1.checked;
                    t1.value = "changed";
                    rst.click(); // resets t1 to "init" and unchecks r1
                    var t1AfterReset = t1.value;
                    sub.click();
                    sum.click(); // opens details

                    return JSON.stringify({
                        e1Type: e1.type,
                        e2Detail: e2.detail.k,
                        e3Detail: e3.detail,
                        e4Coords: [e4.clientX, e4.clientY, e4.ctrlKey, e4.shiftKey],
                        e5Key: [e5.keyCode, e5.altKey, e5.which],
                        badCreate: badCreate,
                        cbAfterLbl: cbAfterLbl,
                        r1Checked: r1Checked,
                        t1AfterReset: t1AfterReset,
                        submitCount: submitCount,
                        resetCount: resetCount,
                        toggleCount: toggleCount,
                        detOpen: det.hasAttribute("open")
                    });
                })();
                """.trimIndent()
            ).second
            expect(jsErrors).toEqual(emptyList<String>())
            val resStr = res.orEmpty()
            expect(resStr.contains("\"e1Type\":\"myev\"")).toBe(true)
            expect(resStr.contains("\"e2Detail\":9")).toBe(true)
            expect(resStr.contains("\"e4Coords\":[30,40,true,true]")).toBe(true)
            expect(resStr.contains("\"e5Key\":[13,true,13]")).toBe(true)
            expect(resStr.contains("\"badCreate\":true")).toBe(true)
            expect(resStr.contains("\"cbAfterLbl\":true")).toBe(true)
            expect(resStr.contains("\"r1Checked\":true")).toBe(true)
            expect(resStr.contains("\"t1AfterReset\":\"init\"")).toBe(true)
            expect(resStr.contains("\"submitCount\":1")).toBe(true)
            expect(resStr.contains("\"resetCount\":1")).toBe(true)
            expect(resStr.contains("\"toggleCount\":1")).toBe(true)
            expect(resStr.contains("\"detOpen\":true")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebDomElement validity flags, plugin attachments, outerHTML, inline style priority, and WebDomSelectorMatcher range/read-write/nth-of", timeoutMs = 15_000L) {
        val doc = WebDomDocument("https://sel.test/")
        val html = doc.createElement("html")
        val body = doc.createElement("body")
        html.appendChild(body)
        doc.appendChild(html)
        doc.documentElement = html

        val numIn = doc.createElement("input").apply {
            setAttribute("type", "number")
            setAttribute("min", "10")
            setAttribute("max", "20")
            setAttribute("step", "2")
            setAttribute("value", "25")
            value = "25"
        }
        val rngIn = doc.createElement("input").apply {
            setAttribute("type", "range")
            setAttribute("value", "50")
            value = "50"
        }
        val dateIn = doc.createElement("input").apply {
            setAttribute("type", "date")
            setAttribute("min", "2022-01-01")
            setAttribute("max", "2024-12-31")
            setAttribute("value", "2021-01-01")
            value = "2021-01-01"
        }
        val ceDiv = doc.createElement("div").apply {
            setAttribute("contenteditable", "plaintext-only")
            setAttribute("Data-Custom", "Val")
            setInlineStyleProperty("color", "red", "important")
        }
        val roDiv = doc.createElement("div").apply {
            setAttribute("contenteditable", "false")
        }
        ceDiv.setPluginAttachment("k1", 42)
        expect(ceDiv.getPluginAttachment("k1")).toEqual(42)
        expect(ceDiv.removePluginAttachment("k1")).toEqual(42)
        expect(ceDiv.getSelectorAttribute("DATA-CUSTOM")).toEqual("Val")
        expect(ceDiv.serializeOuterHtml().contains("data-custom=\"Val\"")).toBe(true)

        val textReq = doc.createElement("input").apply {
            setAttribute("type", "text")
            setAttribute("required", "")
        }
        expect(textReq.computeValidityFlags()["valueMissing"]).toBe(true)
        expect(textReq.computeValidationMessage().isNotEmpty()).toBe(true)

        val shortIn = doc.createElement("input").apply {
            setAttribute("type", "text")
            setAttribute("minlength", "5")
            value = "ab"
        }
        expect(shortIn.computeValidityFlags()["tooShort"]).toBe(true)
        expect(shortIn.computeValidationMessage().isNotEmpty()).toBe(true)

        expect(numIn.computeValidityFlags()["rangeOverflow"]).toBe(true)
        expect(numIn.computeValidityFlags()["stepMismatch"]).toBe(true)
        expect(numIn.computeValidationMessage().isNotEmpty()).toBe(true)

        val emailIn = doc.createElement("input").apply { setAttribute("type", "email"); value = "bad-email" }
        expect(emailIn.computeValidationMessage()).toEqual("Please enter a valid email.")
        val patIn = doc.createElement("input").apply { setAttribute("type", "text"); setAttribute("pattern", "[0-9]+"); value = "abc" }
        expect(patIn.computeValidationMessage()).toEqual("Please match the requested format.")
        val longIn = doc.createElement("input").apply { setAttribute("type", "text"); setAttribute("maxlength", "2"); value = "abcd" }
        expect(longIn.computeValidationMessage()).toEqual("Value exceeds maximum length.")
        val underIn = doc.createElement("input").apply { setAttribute("type", "number"); setAttribute("min", "10"); value = "5" }
        expect(underIn.computeValidationMessage()).toEqual("Value must be greater than or equal to 10.")
        val stepIn = doc.createElement("input").apply { setAttribute("type", "number"); setAttribute("min", "0"); setAttribute("step", "5"); value = "3" }
        expect(stepIn.computeValidationMessage()).toEqual("Please enter a valid value matching step.")
        val badIn = doc.createElement("input").apply { setAttribute("type", "number"); value = "notanumber" }
        expect(badIn.computeValidationMessage()).toEqual("Please enter a number.")

        body.appendChild(numIn)
        body.appendChild(rngIn)
        body.appendChild(dateIn)
        body.appendChild(ceDiv)
        body.appendChild(roDiv)
        body.appendChild(textReq)
        body.appendChild(shortIn)

        // Selector matcher pseudos
        expect(WebDomSelectorMatcher.matches(numIn, ":out-of-range")).toBe(true)
        expect(WebDomSelectorMatcher.matches(rngIn, ":in-range")).toBe(true)
        expect(WebDomSelectorMatcher.matches(dateIn, ":out-of-range")).toBe(true)
        expect(WebDomSelectorMatcher.matches(ceDiv, ":read-write")).toBe(true)
        expect(WebDomSelectorMatcher.matches(roDiv, ":read-only")).toBe(true)
        expect(WebDomSelectorMatcher.matches(textReq, ":required")).toBe(true)
        expect(WebDomSelectorMatcher.matches(shortIn, ":optional")).toBe(true)
        expect(WebDomSelectorMatcher.matches(ceDiv, "div[data-custom^=\"val\" i]")).toBe(true)
        expect(WebDomSelectorMatcher.matches(numIn, "input:nth-child(1 of input[type=\"number\"])")).toBe(true)

        doc.designMode = "on"
        expect(WebDomSelectorMatcher.matches(roDiv, ":read-write")).toBe(true)
    }
}
