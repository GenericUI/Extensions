package com.nexustools.genericui.ext.webview.desktop.dom

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global

private fun createWave11DomRuntime(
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
val wave11DomRegistrySelectorAndEditingSuite: JestSuiteNode = jestSuite("Wave11DomRegistrySelectorAndEditingTest") {

    it("covers standalone NjsDomNodeRegistry select/input/label/validity APIs and WebDomElement CssSelectorNode, template, and style removal", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        val standaloneGlobal = Global(RuntimeCompiler(cache)).apply { initStandards() }
        val scheduler = NjsEventScheduler()
        val events = NjsDomEventSystem(standaloneGlobal, scheduler)
        events.installConstructors()
        events.windowObject = GenericObject(standaloneGlobal)
        val engine = WebAlienDocumentEngine(
            initialWidth = 800,
            initialHeight = 600,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_STORAGE to true),
            allowFileAccess = false
        )
        try {
            val registry = NjsDomNodeRegistry(standaloneGlobal, engine, events)
            registry.installConstructors()

            val doc = engine.document
            val html = doc.createElement("html")
            val body = doc.createElement("body")
            html.appendChild(body)
            doc.appendChild(html)
            doc.documentElement = html

            val sel = doc.createElement("select").apply { setAttribute("id", "s1") }
            val optA = doc.createElement("option").apply { setAttribute("value", "a"); textContent = "A" }
            val optB = doc.createElement("option").apply { setAttribute("value", "b"); textContent = "B" }
            sel.appendChild(optA)
            sel.appendChild(optB)

            val inp = doc.createElement("input").apply {
                setAttribute("id", "i1")
                setAttribute("type", "text")
                setAttribute("required", "")
                setAttribute("placeholder", "hint")
            }
            val lblWrap = doc.createElement("label")
            val spanWrap = doc.createElement("span")
            spanWrap.appendChild(inp)
            lblWrap.appendChild(spanWrap)

            val tpl = doc.createElement("template")
            tpl.innerHTML = "<p>tpl</p>"
            val sty = doc.createElement("style").apply { appendChild(doc.createTextNode("a{}")) }
            val scr = doc.createElement("script").apply { appendChild(doc.createTextNode("var x=1;")) }

            body.appendChild(sel)
            body.appendChild(lblWrap)
            body.appendChild(tpl)
            body.appendChild(sty)
            body.appendChild(scr)

            // Exercise standalone NjsDomNodeRegistry property wrappers directly
            val jsSel = registry.wrapNode(sel)
            expect(jsSel.get("selectedIndex").toInt()).toBe(0)
            expect(jsSel.get("selectedOptions").get("length").toInt()).toBe(1)
            jsSel.set("selectedIndex", standaloneGlobal.wrap(1.0))
            expect(optB.checked).toBe(true)

            val jsInp = registry.wrapNode(inp)
            inp.value = "abcdef"
            (jsInp.get("setSelectionRange") as BaseFunction).call(jsInp, standaloneGlobal.wrap(1.0), standaloneGlobal.wrap(4.0))
            expect(jsInp.get("selectionStart").toInt()).toBe(1)
            expect(jsInp.get("selectionEnd").toInt()).toBe(4)
            jsInp.set("selectionStart", standaloneGlobal.wrap(2.0))
            jsInp.set("selectionEnd", standaloneGlobal.wrap(5.0))
            expect(jsInp.get("selectionStart").toInt()).toBe(2)
            expect(jsInp.get("selectionEnd").toInt()).toBe(5)

            inp.value = ""
            var invalidEventFired = false
            events.attachEventTargetMethods(jsInp, jsInp)
            (jsInp.get("addEventListener") as BaseFunction).call(
                jsInp,
                standaloneGlobal.wrap("invalid"),
                object : com.nexustools.njs.runtime.AbstractFunction(standaloneGlobal) {
                    override fun call(_this: com.nexustools.njs.runtime.BaseObject, vararg params: com.nexustools.njs.runtime.BaseObject): com.nexustools.njs.runtime.BaseObject {
                        invalidEventFired = true
                        return standaloneGlobal.wrap(Unit)
                    }
                }
            )
            val validResult = (jsInp.get("checkValidity") as BaseFunction).call(jsInp).toBool()
            expect(validResult).toBe(false)
            expect(invalidEventFired).toBe(true)

            val jsLbl = registry.wrapNode(lblWrap)
            expect(jsLbl.get("control") === jsInp).toBe(true)

            // WebDomElement CssSelectorNode properties, detached innerHTML, template/style/script outerHTML, removeAttribute("style"), dataset/type
            body.setInlineStyleProperty("--parent-var", "10px")
            body.computedStyleSnapshot["--snap-var"] = "20px"
            inp.isHoveredState = true
            inp.isFocusedState = true
            inp.isActiveState = true
            expect(inp.selectorTagName).toEqual("input")
            expect(inp.selectorId).toEqual("i1")
            expect(inp.selectorClasses.isEmpty()).toBe(true)
            expect(inp.selectorAttributes.containsKey("id")).toBe(true)
            expect(inp.selectorParent === spanWrap).toBe(true)
            expect(body.selectorChildren.isNotEmpty()).toBe(true)
            expect(sty.selectorHasTextContent).toBe(true)
            expect(inp.selectorIsHovered).toBe(true)
            expect(inp.selectorIsFocused).toBe(true)
            expect(inp.selectorIsActive).toBe(true)
            expect(inp.selectorIsEnabled).toBe(true)
            expect(inp.selectorIsChecked).toBe(false)
            expect(inp.selectorIsValid).toBe(false)
            expect(inp.selectorIsPlaceholderShown).toBe(true)
            val inheritedVars = inp.selectorInheritedCustomProperties
            expect(inheritedVars["--parent-var"]).toEqual("10px")
            expect(inheritedVars["--snap-var"]).toEqual("20px")

            expect(tpl.serializeOuterHtml().contains("<p>tpl</p>")).toBe(true)
            expect(sty.serializeOuterHtml().contains("a{}")).toBe(true)
            expect(scr.serializeOuterHtml().contains("var x=1;")).toBe(true)

            val detached = WebDomElement("div")
            detached.innerHTML = "<span>detached</span>"
            expect(detached.children.size).toBe(1)
            expect(detached.inputType).toEqual("")
            val ta = doc.createElement("textarea")
            expect(ta.inputType).toEqual("textarea")

            detached.setAttribute("style", "content: 'a\\'b'; color: red;")
            detached.removeAttribute("style")
            expect(detached.inlineStyleMap.isEmpty()).toBe(true)

            // WebDomSelectorMatcher :last-child, :first-of-type, :last-of-type, escaped attribute quote inside :nth-child(of ...)
            val listParent = doc.createElement("div")
            val item1 = doc.createElement("span").apply { setAttribute("class", "it"); setAttribute("data-q", "a\\\"b") }
            val item2 = doc.createElement("span").apply { setAttribute("class", "it"); setAttribute("data-q", "c") }
            val item3 = doc.createElement("p").apply { setAttribute("class", "it") }
            listParent.appendChild(item1)
            listParent.appendChild(item2)
            listParent.appendChild(item3)
            body.appendChild(listParent)
            expect(WebDomSelectorMatcher.matches(item1, "span:first-of-type")).toBe(true)
            expect(WebDomSelectorMatcher.matches(item2, "span:last-of-type")).toBe(true)
            expect(WebDomSelectorMatcher.matches(item3, "p:last-child")).toBe(true)
            expect(WebDomSelectorMatcher.matches(item1, "span:nth-child(1 of .it[data-q=\"a\\\"b\"])")).toBe(true)
            expect(WebDomSelectorMatcher.matches(inp, ":read-write")).toBe(true)
            expect(WebDomSelectorMatcher.matches(ta, ":read-write")).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge unboxed host list, forwardDelete/delete, removeFormat unwrap, font tags, and selectAll body fallback", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="inlineEd" contenteditable="true">alpha <b><i><u>fmt</u></i></b> omega</div>
                    <div id="fontHost" contenteditable="true"><font id="fnt" face="Courier" size="4">styled</font></div>
                    <div id="delHost" contenteditable="true">hello<span>tag</span>world</div>
                </body>
                </html>
                """.trimIndent(),
                "https://w11-edit.test/"
            )

            val res = runtime.evaluateJavaScript(
                """
                (function() {
                    var sel = window.getSelection();

                    // 1. selectAll before focusing any editing host -> hits document.body text fallback
                    document.execCommand("selectAll");
                    var bodyFallbackCount = sel.rangeCount;

                    // 2. queryCommandValue on <font face="Courier" size="4">
                    var fnt = document.getElementById("fnt");
                    var rf = document.createRange();
                    rf.selectNodeContents(fnt.firstChild);
                    sel.removeAllRanges();
                    sel.addRange(rf);
                    var fFace = document.queryCommandValue("fontName");
                    var fSize = document.queryCommandValue("fontSize");

                    // 3. insertUnorderedList on host with no block wrapper (moves host childNodes directly into <ul><li>)
                    // and removeFormat on nested <b><i><u>
                    var inlineEd = document.getElementById("inlineEd");
                    var rIn = document.createRange();
                    rIn.selectNodeContents(inlineEd);
                    sel.removeAllRanges();
                    sel.addRange(rIn);
                    document.execCommand("removeFormat");
                    var hadB = inlineEd.getElementsByTagName("b").length;
                    document.execCommand("insertUnorderedList");
                    var listCount = inlineEd.getElementsByTagName("ul").length;

                    // 4. Non-collapsed delete and element-container forwardDelete (text child + element child)
                    var delHost = document.getElementById("delHost");
                    var rDel = document.createRange();
                    rDel.setStart(delHost.firstChild, 1);
                    rDel.setEnd(delHost.firstChild, 3);
                    sel.removeAllRanges();
                    sel.addRange(rDel);
                    document.execCommand("delete");

                    var rFwd = document.createRange();
                    rFwd.setStart(delHost, 0);
                    rFwd.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(rFwd);
                    document.execCommand("forwardDelete");
                    // Now position at element index 1 (<span>) and forwardDelete element
                    var rFwdEl = document.createRange();
                    rFwdEl.setStart(delHost, 1);
                    rFwdEl.collapse(true);
                    sel.removeAllRanges();
                    sel.addRange(rFwdEl);
                    document.execCommand("forwardDelete");

                    return JSON.stringify({
                        bodyFallbackCount: bodyFallbackCount,
                        fFace: fFace,
                        fSize: fSize,
                        hadB: hadB,
                        listCount: listCount,
                        delHtml: delHost.innerHTML
                    });
                })();
                """.trimIndent()
            ).second.orEmpty()

            expect(jsErrors).toEqual(emptyList<String>())
            expect(res.contains("\"bodyFallbackCount\":1")).toBe(true)
            expect(res.contains("\"fFace\":\"Courier\"")).toBe(true)
            expect(res.contains("\"fSize\":\"4\"")).toBe(true)
            expect(res.contains("\"hadB\":0")).toBe(true)
            expect(res.contains("\"listCount\":1")).toBe(true)
            expect(res.contains("\"delHtml\":\"loworld\"")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsFormControlsBridge button/fieldset/select/select() and WebFormInputValidator month/week/time/output/setRangeText", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11DomRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <form id="frm11">
                        <fieldset id="fs" disabled>
                            <input id="fsIn" type="text" value="locked" />
                        </fieldset>
                        <button id="btn" type="submit">Go</button>
                        <select id="sel11">
                            <option value="one">One</option>
                            <option value="two">Two</option>
                        </select>
                        <input id="txt11" type="text" value="hello world" />
                        <input id="monthIn" type="month" min="2024-01" max="2024-12" step="2" value="2024-05" />
                        <input id="weekIn" type="week" value="2024-W10" />
                        <input id="timeIn" type="time" value="10:30" />
                        <output id="outEl">0</output>
                    </form>
                </body>
                </html>
                """.trimIndent(),
                "https://w11-forms.test/"
            )

            val out = runtime.evaluateJavaScript(
                """
                (function() {
                    var btn = document.getElementById("btn");
                    var btnType1 = btn.type;
                    btn.type = "button";
                    var btnType2 = btn.type;
                    btn.disabled = true;
                    var btnDis = btn.disabled;
                    btn.disabled = false;

                    var fsIn = document.getElementById("fsIn");
                    var fsDis1 = fsIn.disabled;
                    document.getElementById("fs").disabled = false;
                    var fsDis2 = fsIn.disabled;

                    var sel11 = document.getElementById("sel11");
                    sel11.value = "two";
                    var selVal = sel11.value;

                    var txt11 = document.getElementById("txt11");
                    txt11.select();
                    var selSpan = [txt11.selectionStart, txt11.selectionEnd];
                    txt11.setRangeText("THERE", 6, 11, "select");

                    var monthIn = document.getElementById("monthIn");
                    monthIn.stepUp();
                    var monthUp = monthIn.value;
                    monthIn.stepDown();
                    var monthDown = monthIn.value;

                    var weekIn = document.getElementById("weekIn");
                    var weekMs = weekIn.valueAsNumber;

                    var timeIn = document.getElementById("timeIn");
                    var timeMs = timeIn.valueAsNumber;

                    var outEl = document.getElementById("outEl");
                    outEl.value = "99";

                    return JSON.stringify({
                        btnTypes: [btnType1, btnType2],
                        btnDis: btnDis,
                        fsDis: [fsDis1, fsDis2],
                        selVal: selVal,
                        selSpan: selSpan,
                        txtVal: txt11.value,
                        monthUp: monthUp,
                        monthDown: monthDown,
                        weekMsOk: typeof weekMs === "number" && weekMs > 0,
                        timeMs: timeMs,
                        outVal: outEl.value
                    });
                })();
                """.trimIndent()
            ).second.orEmpty()

            expect(jsErrors).toEqual(emptyList<String>())
            expect(out.contains("\"btnTypes\":[\"submit\",\"button\"]")).toBe(true)
            expect(out.contains("\"btnDis\":true")).toBe(true)
            expect(out.contains("\"fsDis\":[true,false]")).toBe(true)
            expect(out.contains("\"selVal\":\"two\"")).toBe(true)
            expect(out.contains("\"selSpan\":[0,11]")).toBe(true)
            expect(out.contains("\"txtVal\":\"hello THERE\"")).toBe(true)
            expect(out.contains("\"monthUp\":\"2024-07\"")).toBe(true)
            expect(out.contains("\"monthDown\":\"2024-05\"")).toBe(true)
            expect(out.contains("\"weekMsOk\":true")).toBe(true)
            expect(out.contains("\"timeMs\":37800000")).toBe(true)
            expect(out.contains("\"outVal\":\"99\"")).toBe(true)

            // Direct WebFormInputValidator checks for badInput, setRangeText default args, and month/week/time epoch ms
            val doc = runtime.engine.document
            val monthEl = doc.getElementById("monthIn")!!
            val weekEl = doc.getElementById("weekIn")!!
            val timeEl = doc.getElementById("timeIn")!!
            val txtEl = doc.getElementById("txt11")!!
            expect(WebFormInputValidator.valueAsDateEpochMs(monthEl) != null).toBe(true)
            expect(WebFormInputValidator.valueAsDateEpochMs(weekEl) != null).toBe(true)
            expect(WebFormInputValidator.valueAsDateEpochMs(timeEl) != null).toBe(true)
            WebFormInputValidator.setBadInput(txtEl, true)
            expect(WebFormInputValidator.evaluateValidity(txtEl).badInput).toBe(true)
            WebFormInputValidator.setBadInput(txtEl, false)
            WebFormInputValidator.setRangeText(txtEl, "!", 0, 1)
            expect(WebFormInputValidator.getValue(txtEl).startsWith("!")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}
