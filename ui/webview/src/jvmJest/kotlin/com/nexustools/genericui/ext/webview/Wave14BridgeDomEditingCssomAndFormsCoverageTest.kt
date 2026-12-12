@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import java.nio.file.Files

private fun createW14DomRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_SVG to true,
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

@JestSuite
val wave14BridgeDomEditingCssomAndFormsCoverageSuite: JestSuiteNode = jestSuite("Wave14BridgeDomEditingCssomAndFormsCoverageTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers WebFormInputValidator direct edge cases and WebFileListBuilder payload/blob branches", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val validator = WebFormInputValidator
        val doc = WebDomDocument("https://w14-forms.test/index.html")

        val divEl = doc.createElement("div")
        val outEl = doc.createElement("output").apply { textContent = "out0" }
        val selEl = doc.createElement("select").apply { setAttribute("required", "") }
        val optEl = doc.createElement("option").apply { value = "" }
        selEl.appendChild(optEl)
        val submitEl = doc.createElement("input").apply { setAttribute("type", "submit"); setAttribute("value", "Go") }
        val textEl = doc.createElement("input").apply { setAttribute("type", "text"); setAttribute("pattern", "[unclosed(") }
        val numEl = doc.createElement("input").apply {
            setAttribute("type", "number")
            setAttribute("min", "5")
            setAttribute("max", "20")
            setAttribute("step", "3")
        }
        val rangeEl = doc.createElement("input").apply {
            setAttribute("type", "range")
            setAttribute("min", "10")
            setAttribute("max", "20")
            setAttribute("step", "4")
        }
        val timeEl = doc.createElement("input").apply { setAttribute("type", "time") }
        val dtEl = doc.createElement("input").apply { setAttribute("type", "datetime-local") }
        val urlEl = doc.createElement("input").apply { setAttribute("type", "url"); setAttribute("value", "mailto:test@example.com") }
        val weekEl = doc.createElement("input").apply { setAttribute("type", "week") }
        val taEl = doc.createElement("textarea")

        val radio1 = doc.createElement("input").apply { setAttribute("type", "radio"); setAttribute("name", "grp"); setAttribute("required", "") }
        val radio2 = doc.createElement("input").apply { setAttribute("type", "radio"); setAttribute("name", "grp"); checked = true }
        val formEl = doc.createElement("form")
        formEl.appendChild(radio1)
        formEl.appendChild(radio2)
        formEl.appendChild(selEl)
        formEl.appendChild(textEl)
        formEl.appendChild(numEl)
        formEl.appendChild(rangeEl)
        formEl.appendChild(timeEl)
        formEl.appendChild(dtEl)
        formEl.appendChild(urlEl)
        formEl.appendChild(weekEl)
        formEl.appendChild(taEl)
        doc.body?.appendChild(formEl)
        doc.body?.appendChild(divEl)
        doc.body?.appendChild(outEl)
        doc.body?.appendChild(submitEl)

        // getValue / setValue across non-standard tags
        expect(validator.resolveInputType(divEl)).toEqual("div")
        expect(validator.getValue(outEl)).toEqual("out0")
        validator.setValue(outEl, "out1")
        expect(outEl.textContent).toEqual("out1")
        expect(validator.getValue(submitEl)).toEqual("Go")
        validator.setValue(selEl, "chosen")
        validator.setValue(optEl, "optVal")
        validator.setValue(divEl, "rawDiv")
        expect(validator.valueAsNumber(textEl).isNaN()).toBe(true)
        expect(validator.valueAsDateEpochMs(dtEl) == null).toBe(true)

        // stepUp / stepDown & error branches
        validator.stepUp(numEl, 1)
        expect(validator.getValue(numEl)).toEqual("5")
        validator.stepDown(numEl, 5)
        expect(validator.getValue(numEl)).toEqual("5")
        validator.stepUp(numEl, 10)
        expect(validator.getValue(numEl)).toEqual("20")
        validator.stepUp(weekEl, 1)

        var invalidStateCount = 0
        fun expectJsErr(block: () -> Unit) {
            try { block() } catch (_: JSError.JavaException) { invalidStateCount++ }
        }
        expectJsErr { validator.setValueAsNumber(taEl, 1.0) }
        expectJsErr { validator.setValueAsDateEpochMs(taEl, 0L) }
        expectJsErr { validator.stepUp(taEl, 1) }
        expectJsErr { validator.stepDown(taEl, 1) }

        // Validity flags & validation messages
        validator.setValue(textEl, "abc")
        expect(validator.evaluateValidity(textEl).patternMismatch).toBe(false)
        expect(validator.validationMessage(textEl)).toEqual("")
        validator.setValue(selEl, "")
        expect(validator.evaluateValidity(selEl).valueMissing).toBe(true)
        expect(validator.evaluateValidity(radio1).valueMissing).toBe(false)
        expect(validator.isValidControl(divEl) == null).toBe(true)
        expect(validator.supportsSelection(divEl)).toBe(false)
        expect(validator.isInRange(divEl) == null).toBe(true)

        // Range clamping + time 2-digit fractional ms + url without ://
        validator.setValue(rangeEl, "2")
        expect(validator.getValue(rangeEl)).toEqual("10")
        validator.setValue(rangeEl, "99")
        expect(validator.getValue(rangeEl)).toEqual("18")
        validator.setValue(timeEl, "12:30:45.12")
        expect(validator.getValue(timeEl)).toEqual("12:30:45.12")
        expect(validator.evaluateValidity(urlEl).typeMismatch).toBe(false)

        // setRangeText modes + invalid mode
        validator.setValue(taEl, "abcdef")
        validator.setSelectionRange(taEl, 1, 4, "forward")
        validator.setRangeText(taEl, "XY", 1, 4, "select")
        expect(validator.selectionStart(taEl)).toEqual(1)
        expect(validator.selectionEnd(taEl)).toEqual(3)
        validator.setRangeText(taEl, "Z", 0, 1, "preserve")
        expectJsErr { validator.setRangeText(taEl, "!", 0, 1, "bad-mode") }
        expect(invalidStateCount).toEqual(5)

        // WebFileListBuilder direct edge cases
        val tempFile = Files.createTempFile("w14-file-", ".txt")
        Files.writeString(tempFile, "real-file-bytes")
        try {
            val global = Global(RuntimeCompiler(WebViewDiskNjsCompilationCache(enableDiskPersistence = false))).apply {
                initStandards()
            }
            WebFileListBuilder.installConstructors(global)

            val badPayloadFl = WebFileListBuilder.createFileListFromPayload(global, BinaryValue.ofString("invalid"))
            expect(WebFileListBuilder.unwrapFileList(badPayloadFl).isEmpty()).toBe(true)

            val filePayload = BinaryValue.ofArray(
                listOf(
                    BinaryValue.ofObject(
                        mapOf(
                            "path" to BinaryValue.ofString(tempFile.toAbsolutePath().toString()),
                            "name" to BinaryValue.ofString("w14.txt"),
                            "size" to BinaryValue.ofLong(15L),
                            "mimeType" to BinaryValue.ofString("text/plain")
                        )
                    )
                )
            )
            val fl = WebFileListBuilder.createFileListFromPayload(global, filePayload)
            expect(WebFileListBuilder.isFileList(fl)).toBe(true)
            val jsArr = GenericArray(global, global.Array, arrayOf(fl.get(0)))
            expect(WebFileListBuilder.unwrapFileList(jsArr).size).toEqual(1)

            // File.text() resolving lazy backingPath
            val fileObj = fl.get(0) as GenericObject
            val textPromise = (fileObj.get("text", Scopable.OR_NULL) as com.nexustools.njs.runtime.BaseFunction).call(fileObj)
            var resolvedText = ""
            val thenFn = textPromise.get("then", Scopable.OR_NULL) as com.nexustools.njs.runtime.BaseFunction
            thenFn.call(textPromise, object : com.nexustools.njs.runtime.AbstractFunction(global) {
                override fun call(_this: com.nexustools.njs.runtime.BaseObject, vararg params: com.nexustools.njs.runtime.BaseObject): com.nexustools.njs.runtime.BaseObject {
                    resolvedText = params.getOrNull(0)?.toString().orEmpty()
                    return com.nexustools.njs.runtime.Undefined
                }
            })
            com.nexustools.njs.runtime.EventLoop.drainMicrotasks()
            expect(resolvedText).toEqual("real-file-bytes")

            // Blob / File with array-like parts & Blob-inside-Blob (__bytes)
            val blobCtor = global.get("Blob", Scopable.OR_NULL) as com.nexustools.njs.runtime.BaseFunction
            val fileCtor = global.get("File", Scopable.OR_NULL) as com.nexustools.njs.runtime.BaseFunction
            val u8 = Uint8Array.Instance(global, global.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array, byteArrayOf(65, 66))
            val innerBlob = blobCtor.call(com.nexustools.njs.runtime.Undefined, GenericArray(global, global.Array, arrayOf(u8)))
            val arrayLikeParts = GenericObject(global).apply {
                set("length", global.wrap(2.0))
                set("0", innerBlob)
                set("1", global.wrap("CD"))
            }
            val combinedFile = fileCtor.call(com.nexustools.njs.runtime.Undefined, arrayLikeParts, global.wrap("comb.txt"))
            expect(combinedFile.get("size").toInt()).toEqual(4)
            expect(fileCtor.name()).toEqual("File")

            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
            val emptyChoice = WebFileListBuilder.handleHostFileChooserRequest(WebFileListBuilder.CMD_OPEN, null)
            expect(emptyChoice?.arrayElements?.isEmpty() == true).toBe(true)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            try { Files.deleteIfExists(tempFile) } catch (_: Throwable) {}
        }
    }

    it("covers NjsDomNodeRegistry node/element/form/dataset/classList/editable/attribute branches", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14DomRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="host" class="a b" data-foo-bar="123" contenteditable="true" translate="no" spellcheck="false">
                        Hello<!--cm1--><span id="s1">S1</span>
                    </div>
                    <div id="repWrap"><span id="repTarget">old</span></div>
                    <ol id="olRev" reversed><li>1</li><li>2</li><li>3</li></ol>
                    <label><meter id="mtr" min="0" max="10" low="2" high="8" optimum="5" value="4"></meter></label>
                    <progress id="prg" value="2" max="5"></progress>
                    <fieldset id="fs"><input id="fsIn" required></fieldset>
                    <script>
                        function runDomChecks() {
                            var errs = 0;
                            try { new HTMLElement(); } catch (e) { errs++; }
                            var host = document.getElementById("host");
                            var cm = host.childNodes[1];
                            cm.nodeValue = "cm2";
                            var docUrlOk = document.URL.indexOf("w14-dom.test") >= 0 && document.documentURI === document.URL;
                            var tlOk = typeof document.timeline.currentTime === "number";

                            // classList remove / toggle / replace / value
                            host.classList.remove("a");
                            host.classList.toggle("c", true);
                            host.classList.toggle("b", false);
                            var repTrue = host.classList.replace("c", "d");
                            var repFalse = host.classList.replace("nope", "x");
                            var clsVal = host.classList.value;

                            // dataset delete + attributes out-of-range
                            delete host.dataset.fooBar;
                            var attrOob = host.attributes[99] === null;
                            host.setAttribute("onclick", "function broken(((");
                            host.removeAttribute("oncustom");

                            // innerText & outerHTML replacement
                            var rep = document.getElementById("repTarget");
                            rep.outerHTML = "<em id='repNew'>new</em>";
                            var repOk = document.getElementById("repNew").innerText === "new";
                            document.getElementById("repNew").innerText = "upd";

                            // contentEditable variants + invalid throws SyntaxError
                            var edEl = document.createElement("div");
                            edEl.contentEditable = "plaintext-only";
                            var ce1 = edEl.contentEditable;
                            edEl.contentEditable = "false";
                            var ce2 = edEl.contentEditable;
                            edEl.contentEditable = "inherit";
                            var ce3 = edEl.contentEditable;
                            try { edEl.contentEditable = "bogus"; } catch (e) { errs++; }

                            // translate / spellcheck inheritance
                            var childSpan = document.getElementById("s1");
                            var flagsOk = childSpan.translate === false && childSpan.spellcheck === false && host.isContentEditable === true;

                            // meter, progress, ol[reversed], fieldset validity
                            var mtr = document.getElementById("mtr");
                            mtr.low = 3; mtr.high = 7; mtr.optimum = 6;
                            var mtrOk = mtr.low === 3 && mtr.high === 7 && mtr.optimum === 6 && mtr.labels.length === 1;
                            var prg = document.getElementById("prg");
                            prg.max = 10; prg.value = 5;
                            var prgOk = prg.max === 10 && prg.value === 5 && prg.position === 0.5;
                            var ol = document.getElementById("olRev");
                            var olStart = ol.start;
                            var fsIn = document.getElementById("fsIn");
                            fsIn.setCustomValidity("bad");
                            var fsValid = fsIn.validationMessage === "bad" && fsIn.validity.customError === true;
                            fsIn.setCustomValidity("");

                            // element.animate + getAnimations
                            var anim = host.animate([{ opacity: "0" }, { opacity: "1" }], { duration: 100 });
                            var animOk = typeof anim.play === "function" && host.getAnimations().length >= 0;

                            return [
                                errs, docUrlOk, tlOk, repTrue, repFalse, clsVal,
                                host.hasAttribute("data-foo-bar"), attrOob, repOk, document.getElementById("repNew").innerText,
                                ce1, ce2, ce3, flagsOk, mtrOk, prgOk, olStart, fsValid, animOk
                            ].join("|");
                        }
                        window.__w14DomRes = runDomChecks();
                    </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w14-dom.test/index.html")
            val (_, out) = runtime.evaluateJavaScript("window.__w14DomRes")
            expect(out).toEqual("2|true|true|true|false|d|false|true|true|upd|plaintext-only|false|inherit|true|true|true|3|true|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsEditingAndSelectionBridge Range, Selection, execCommand, and NjsCssomAndGeometryBridge keyframes/geometry", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createW14DomRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        @keyframes slideFade {
                            0% { left: 0px; color: rgb(0, 0, 0); }
                            100% { left: 100px; color: rgb(200, 100, 50); }
                        }
                        #animBox {
                            animation: slideFade 100ms ease-in forwards;
                            transition: opacity 40ms linear;
                            opacity: 0.5;
                        }
                        #scroller { height: 50px; overflow-y: auto; }
                    </style>
                </head>
                <body>
                    <div id="animBox">Anim</div>
                    <div id="scroller"><div id="scrollTarget" style="margin-top: 120px;">Target</div></div>
                    <div id="editor" contenteditable="true"><p id="p1">Alpha<!--mid-->Beta</p><p id="p2">Gamma</p></div>
                    <div id="rBox"><span id="rs1">One</span><!--rc--><span id="rs2">Two</span></div>
                    <script>
                        function runRangeAndSelErrors() {
                            var errs = 0;
                            function mustThrow(fn) { try { fn(); } catch (e) { errs++; } }
                            var rCall = Range();
                            var dt = document.doctype;
                            if (dt) {
                                mustThrow(function() { rCall.selectNodeContents(dt); });
                            }
                            mustThrow(function() { rCall.compareBoundaryPoints(99, rCall); });
                            var rBox = document.getElementById("rBox");
                            mustThrow(function() { rCall.selectNodeContents(rBox); rCall.insertNode(rBox); });
                            mustThrow(function() { rCall.surroundContents(document.createTextNode("txt")); });
                            var rPart = document.createRange();
                            rPart.setStart(document.getElementById("rs1").firstChild, 1);
                            rPart.setEnd(document.getElementById("rs2").firstChild, 2);
                            mustThrow(function() { rPart.surroundContents(document.createElement("div")); });

                            // Selection error paths + backwards extend + setBaseAndExtent
                            var sel = window.getSelection();
                            sel.removeAllRanges();
                            Selection();
                            mustThrow(function() { sel.getRangeAt(0); });
                            mustThrow(function() { sel.removeRange(rCall); });
                            mustThrow(function() { sel.collapseToStart(); });
                            mustThrow(function() { sel.collapseToEnd(); });
                            mustThrow(function() { sel.extend(rBox, 0); });
                            if (dt) mustThrow(function() { sel.selectAllChildren(dt); });

                            var t1 = document.getElementById("rs1").firstChild;
                            var t2 = document.getElementById("rs2").firstChild;
                            sel.setBaseAndExtent(t2, 2, t1, 1);
                            sel.extend(t1, 0);
                            var extOk = sel.toString().length >= 3;

                            // extractContents / cloneContents across Comment + Element nodes
                            var rMulti = document.createRange();
                            rMulti.setStart(t1, 1);
                            rMulti.setEnd(t2, 2);
                            var cloned = rMulti.cloneContents();
                            var ext = rMulti.extractContents();
                            return errs + "|" + extOk + "|" + (cloned.childNodes.length >= 2) + "|" + (ext.childNodes.length >= 2);
                        }

                        function runExecCommandChecks() {
                            var ed = document.getElementById("editor");
                            var p1 = document.getElementById("p1");
                            var sel = window.getSelection();
                            var r = document.createRange();
                            r.setStart(p1.firstChild, 0);
                            r.setEnd(p1.firstChild, 5);
                            sel.removeAllRanges();
                            sel.addRange(r);

                            document.execCommand("bold");
                            var bOn = document.queryCommandState("bold");
                            document.execCommand("italic");
                            var iOn = document.queryCommandState("italic");
                            document.execCommand("underline");
                            var uOn = document.queryCommandState("underline");
                            document.execCommand("strikethrough");
                            var sOn = document.queryCommandState("strikethrough");

                            document.execCommand("bold");
                            var bOff = document.queryCommandState("bold");
                            document.execCommand("forecolor", false, "red");
                            document.execCommand("backcolor", false, "yellow");
                            document.execCommand("fontsize", false, "18");
                            document.execCommand("justifyleft");
                            var jl = document.queryCommandState("justifyleft");
                            document.execCommand("justifycenter");
                            var jc = document.queryCommandState("justifycenter");
                            document.execCommand("justifyright");
                            var jr = document.queryCommandState("justifyright");
                            document.execCommand("justifyfull");
                            var jf = document.queryCommandState("justifyfull");

                            document.execCommand("insertunorderedlist");
                            var ulOn = document.queryCommandState("insertunorderedlist");
                            document.execCommand("insertunorderedlist");
                            var ulGone = document.querySelectorAll("#editor ul").length === 0;
                            var rOl = document.createRange();
                            rOl.selectNodeContents(p1);
                            sel.removeAllRanges();
                            sel.addRange(rOl);
                            document.execCommand("insertorderedlist");
                            var olOn = document.queryCommandState("insertorderedlist");
                            document.execCommand("inserthtml", false, "<b>Ins</b>");
                            document.execCommand("insertlinebreak");
                            document.execCommand("forwarddelete");
                            return [bOn, iOn, uOn, sOn, bOff, jl, jc, jr, jf, ulOn, ulGone, olOn].join(",");
                        }

                        function runCssomChecks() {
                            StyleSheet(); CSSStyleSheet(); CSSStyleDeclaration(); CSSRule(); StyleSheetList();
                            var mqlEv = MediaQueryListEvent("change", { media: "(min-width: 1px)", matches: true });
                            var dr = DOMRect(1, 2, 3, 4);
                            var drRo = DOMRectReadOnly(5, 6, 7, 8);
                            var dm = DOMMatrix([1, 0, 0, 1, 10, 20]);
                            var wm = WebKitCSSMatrix([1, 0, 0, 1, 5, 6]);
                            var kf = KeyframeEffect(document.getElementById("animBox"), [{ opacity: 0 }, { opacity: 1 }], { duration: 50 });
                            var an = Animation(kf, document.timeline);
                            an.reverse();
                            an.finish();
                            an.cancel();
                            document.getElementById("scrollTarget").scrollIntoView();
                            return [
                                mqlEv.matches, dr.width === 3, drRo.x === 5, dm.e === 10, wm.f === 6,
                                kf.getKeyframes().length === 2, an.playState === "idle"
                            ].join(",");
                        }

                        window.__w14RangeRes = runRangeAndSelErrors();
                        window.__w14CmdRes = runExecCommandChecks();
                        window.__w14CssomRes = runCssomChecks();
                    </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://w14-edit.test/index.html")
            // Trigger CSS transition on #animBox and step keyframes & transitions through midpoint and completion
            runtime.evaluateJavaScript("document.getElementById('animBox').style.opacity = '1.0';")
            runtime.stepPeriodicTick(50f)
            runtime.stepPeriodicTick(60f)
            runtime.evaluateJavaScript("var ab = document.getElementById('animBox'); if (ab && ab.parentNode) ab.parentNode.removeChild(ab);")
            runtime.stepPeriodicTick(20f)

            // Also test keyboard shortcuts via runtime.handleKeyEvent
            val editorEl = runtime.engine.document.getElementById("editor")!!
            runtime.engine.document.activeElement = editorEl
            runtime.handleKeyEvent("down", "ArrowRight", "ArrowRight", 39, shift = true, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "Home", "Home", 36, shift = false, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "End", "End", 35, shift = true, ctrl = false, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "z", "KeyZ", 90, shift = false, ctrl = true, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "z", "KeyZ", 90, shift = true, ctrl = true, alt = false, meta = false, text = "")
            runtime.handleKeyEvent("down", "y", "KeyY", 89, shift = false, ctrl = true, alt = false, meta = false, text = "")

            val (_, rangeOut) = runtime.evaluateJavaScript("window.__w14RangeRes")
            val (_, cmdOut) = runtime.evaluateJavaScript("window.__w14CmdRes")
            val (_, cssomOut) = runtime.evaluateJavaScript("window.__w14CssomRes")
            expect(rangeOut).toEqual("11|true|true|true")
            expect(cmdOut).toEqual("true,true,true,true,false,true,true,true,true,true,true,true")
            expect(cssomOut).toEqual("true,true,true,true,true,true,true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
