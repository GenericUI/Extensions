package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.Scopable

private fun createWave10EditingFormRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onPluginReq: (String, String, BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_STORAGE to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onPluginReq
    )
}

@JestSuite
val wave10EditingFormControlsAndValidationSuite: JestSuiteNode = jestSuite("Wave10EditingFormControlsAndValidationTest") {

    it("covers NjsEditingAndSelectionBridge execCommand suite, queryCommandState/Value/Enabled, Range, Selection, and undo/redo", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave10EditingFormRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <div id="ed" contenteditable="true"><p id="p1">Hello <b>world</b>!</p></div>
                </body>
                </html>
                """.trimIndent(),
                "https://edit.test/"
            )

            val out = runtime.evaluateJavaScript(
                """
                (function() {
                    var ed = document.getElementById("ed");
                    var p1 = document.getElementById("p1");
                    ed.focus();

                    var sel = window.getSelection();
                    var rng = document.createRange();
                    rng.selectNodeContents(p1);
                    sel.removeAllRanges();
                    sel.addRange(rng);

                    var enabledBefore = [
                        document.queryCommandEnabled("selectAll"),
                        document.queryCommandEnabled("bold"),
                        document.queryCommandEnabled("undo"),
                        document.queryCommandEnabled("bogusCmd")
                    ];

                    document.execCommand("bold");
                    var boldState = document.queryCommandState("bold");
                    document.execCommand("italic");
                    var italicState = document.queryCommandState("italic");
                    document.execCommand("underline");
                    var ulState = document.queryCommandState("underline");
                    document.execCommand("strikeThrough");
                    var strikeState = document.queryCommandState("strikeThrough");

                    document.execCommand("foreColor", false, "red");
                    var fcVal = document.queryCommandValue("foreColor");
                    document.execCommand("backColor", false, "yellow");
                    var bcVal = document.queryCommandValue("backColor");
                    document.execCommand("fontName", false, "Georgia");
                    var fnVal = document.queryCommandValue("fontName");
                    document.execCommand("fontSize", false, "5");
                    var fsVal = document.queryCommandValue("fontSize");

                    document.execCommand("createLink", false, "https://link.test/");
                    var linkVal = document.queryCommandValue("createLink");
                    document.execCommand("unlink");

                    document.execCommand("justifyCenter");
                    var jcState = document.queryCommandState("justifyCenter");
                    document.execCommand("justifyRight");
                    var jrState = document.queryCommandState("justifyRight");
                    document.execCommand("justifyFull");
                    var jfState = document.queryCommandState("justifyFull");
                    document.execCommand("justifyLeft");
                    var jlState = document.queryCommandState("justifyLeft");

                    document.execCommand("formatBlock", false, "<h2>");
                    var fbVal = document.queryCommandValue("formatBlock");

                    document.execCommand("insertUnorderedList");
                    var uolState = document.queryCommandState("insertUnorderedList");
                    document.execCommand("insertUnorderedList"); // toggle off
                    document.execCommand("insertOrderedList");
                    var olState = document.queryCommandState("insertOrderedList");

                    document.execCommand("insertText", false, "ABC");
                    document.execCommand("insertHTML", false, "<span>XYZ</span>");
                    document.execCommand("insertLineBreak");
                    document.execCommand("delete");
                    document.execCommand("forwardDelete");
                    document.execCommand("removeFormat");

                    var undoEnabled = document.queryCommandEnabled("undo");
                    var undoOk = document.execCommand("undo");
                    var redoEnabled = document.queryCommandEnabled("redo");
                    var redoOk = document.execCommand("redo");
                    document.execCommand("selectAll");

                    // Range extract/clone/surround/delete operations on fresh subtree
                    var sandbox = document.createElement("div");
                    sandbox.innerHTML = "<p>First <em>mid</em> last</p>";
                    document.body.appendChild(sandbox);
                    var r2 = document.createRange();
                    r2.setStart(sandbox.firstChild.firstChild, 2);
                    r2.setEnd(sandbox.firstChild.lastChild, 3);
                    var cloned = r2.cloneContents();
                    var extracted = r2.extractContents();
                    var wrap = document.createElement("mark");
                    var r3 = document.createRange();
                    r3.selectNodeContents(sandbox.firstChild);
                    r3.surroundContents(wrap);
                    r3.deleteContents();

                    return JSON.stringify({
                        enabledBefore: enabledBefore,
                        states: [boldState, italicState, ulState, strikeState, jcState, jrState, jfState, jlState, uolState, olState],
                        vals: [fcVal, bcVal, fnVal, fsVal, linkVal, fbVal],
                        undoRedo: [undoEnabled, undoOk, redoEnabled, redoOk],
                        clonedKids: cloned.childNodes.length,
                        extractedKids: extracted.childNodes.length
                    });
                })();
                """.trimIndent()
            ).second
            expect(jsErrors).toEqual(emptyList<String>())
            val outStr = out.orEmpty()
            expect(outStr.contains("\"enabledBefore\":[true,true,false,false]")).toBe(true)
            expect(outStr.contains("\"undoRedo\":[true,true,true,true]")).toBe(true)
            expect(outStr.contains("\"linkVal\"") || outStr.contains("https://link.test/")).toBe(true)
            expect(outStr.contains("\"fbVal\"") || outStr.contains("\"h2\"")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsFormControlsBridge & WebFormInputValidator valueAsNumber/valueAsDate/stepUp/stepDown/setRangeText/select/form/RadioNodeList", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        var fileDialogRequested = false
        val runtime = createWave10EditingFormRuntime(jsErrors) { pluginId, cmd, _ ->
            if (pluginId == WebFileListBuilder.PLUGIN_ID && cmd == WebFileListBuilder.CMD_OPEN) {
                fileDialogRequested = true
                BinaryValue.ofArray(
                    listOf(
                        BinaryValue.ofObject(
                            mapOf(
                                "name" to BinaryValue.ofString("pick.txt"),
                                "bytes" to BinaryValue.ofBytes("hello-file".encodeToByteArray()),
                                "mimeType" to BinaryValue.ofString("text/plain"),
                                "lastModified" to BinaryValue.ofLong(123456L)
                            )
                        )
                    )
                )
            } else null
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body>
                    <datalist id="dl"><option value="10">Ten</option></datalist>
                    <form id="f1" name="mainForm" method="post" enctype="multipart/form-data" action="/submit">
                        <input id="inNum" name="n" type="number" min="0" max="10" step="2" value="4" list="dl" />
                        <input id="inDate" name="d" type="date" min="2020-01-01" max="2030-12-31" value="2024-06-15" />
                        <input id="inMonth" name="m" type="month" value="2024-05" />
                        <input id="inWeek" name="w" type="week" value="2024-W10" />
                        <input id="inTime" name="t" type="time" value="12:30:00" step="60" />
                        <input id="inDtl" name="dtl" type="datetime-local" value="2024-06-15T12:30" />
                        <input id="inTxt" name="txt" type="text" value="abcdef" />
                        <input id="inFile" name="fi" type="file" accept=".txt,text/plain" multiple />
                        <input id="radA" name="choice" type="radio" value="A" checked />
                        <input id="radB" name="choice" type="radio" value="B" />
                        <select id="sel">
                            <optgroup label="G" disabled>
                                <option id="opt1" value="v1">One</option>
                            </optgroup>
                            <option id="opt2" value="v2" selected>Two</option>
                        </select>
                        <textarea id="ta">hello world</textarea>
                        <button id="btn" type="submit" value="go">Go</button>
                    </form>
                </body>
                </html>
                """.trimIndent(),
                "https://forms.test/app/"
            )
            val res = runtime.evaluateJavaScript(
                """
                (function() {
                    var inNum = document.getElementById("inNum");
                    var nBefore = inNum.valueAsNumber;
                    inNum.stepUp(2);
                    var nAfterUp = inNum.valueAsNumber;
                    inNum.stepDown(1);
                    var nAfterDown = inNum.valueAsNumber;
                    inNum.valueAsNumber = NaN;
                    var nCleared = inNum.value;

                    var sizeErr = false;
                    try { inNum.size = 0; } catch (e) { sizeErr = true; }
                    inNum.size = 12;
                    inNum.width = 100;
                    inNum.height = 30;
                    var hasDatalist = inNum.list !== null;

                    var inDate = document.getElementById("inDate");
                    var dtObj = inDate.valueAsDate;
                    inDate.stepUp(1);
                    var dtAfterUp = inDate.value;
                    inDate.valueAsDate = null;
                    var dtCleared = inDate.value;
                    inDate.valueAsDate = new Date(Date.UTC(2025, 0, 2));
                    var dtSet = inDate.value;

                    var inMonth = document.getElementById("inMonth");
                    var mNum = inMonth.valueAsNumber;
                    inMonth.stepUp(1);
                    var mAfter = inMonth.value;

                    var inWeek = document.getElementById("inWeek");
                    var wNum = inWeek.valueAsNumber;
                    inWeek.stepUp(1);
                    var wAfter = inWeek.value;

                    var inTime = document.getElementById("inTime");
                    var tNum = inTime.valueAsNumber;
                    inTime.stepUp(1);
                    var tAfter = inTime.value;

                    var inDtl = document.getElementById("inDtl");
                    var dtlNum = inDtl.valueAsNumber;
                    inDtl.valueAsNumber = dtlNum + 60000;
                    var dtlAfter = inDtl.value;

                    var inTxt = document.getElementById("inTxt");
                    inTxt.setRangeText("XYZ", 1, 4, "select");
                    var txtAfter = [inTxt.value, inTxt.selectionStart, inTxt.selectionEnd, inTxt.selectionDirection];
                    inTxt.selectionDirection = "backward";
                    var txtDir = inTxt.selectionDirection;
                    var nonStepErr = false;
                    try { inTxt.stepUp(); } catch (e) { nonStepErr = true; }
                    var nonNumErr = false;
                    try { inTxt.valueAsNumber = 5; } catch (e) { nonNumErr = true; }
                    var nonDateErr = false;
                    try { inTxt.valueAsDate = new Date(); } catch (e) { nonDateErr = true; }

                    // File input showPicker & error checks
                    var inFile = document.getElementById("inFile");
                    var fileValErr = false;
                    try { inFile.value = "C:\\fake.txt"; } catch (e) { fileValErr = true; }
                    var badFilesErr = false;
                    try { inFile.files = "not-a-filelist"; } catch (e) { badFilesErr = true; }
                    inFile.showPicker();
                    var pickedCount = inFile.files.length;
                    var pickedName = inFile.files[0].name;
                    inFile.value = "";
                    var clearedFiles = inFile.files.length;

                    // Select & Option & Form & RadioNodeList
                    var sel = document.getElementById("sel");
                    var opt1 = document.getElementById("opt1");
                    var opt1Dis = opt1.disabled;
                    var newOpt = document.createElement("option");
                    newOpt.value = "v3";
                    newOpt.text = "Three";
                    sel.add(newOpt);
                    var selLen = sel.length;
                    var byNamed = sel.namedItem("opt1") === opt1;
                    sel.remove(0);

                    var f1 = document.getElementById("f1");
                    var rnl = f1.elements.namedItem("choice");
                    var rnlValBefore = rnl.value;
                    rnl.value = "B";
                    var radBChecked = document.getElementById("radB").checked;

                    return JSON.stringify({
                        num: [nBefore, nAfterUp, nAfterDown, nCleared, sizeErr, inNum.size, hasDatalist],
                        date: [dtObj !== null, dtAfterUp, dtCleared, dtSet],
                        month: [mNum > 0, mAfter],
                        week: [wNum > 0, wAfter],
                        time: [tNum > 0, tAfter],
                        dtl: [dtlNum > 0, dtlAfter.indexOf("2024-06-15T12:31") === 0],
                        txt: [txtAfter, txtDir, nonStepErr, nonNumErr, nonDateErr],
                        file: [fileValErr, badFilesErr, pickedCount, pickedName, clearedFiles],
                        sel: [opt1Dis, selLen, byNamed, sel.length],
                        form: [f1.action.indexOf("/submit") > 0, f1.method, f1.encoding, rnlValBefore, radBChecked]
                    });
                })();
                """.trimIndent()
            ).second
            expect(jsErrors).toEqual(emptyList<String>())
            expect(fileDialogRequested).toBe(true)
            val resStr = res.orEmpty()
            expect(resStr.contains("\"num\":[4,8,6,\"\",true,12,true]")).toBe(true)
            expect(resStr.contains("\"date\":[true,\"2024-06-16\",\"\",\"2025-01-02\"]")).toBe(true)
            expect(resStr.contains("\"month\":[true,\"2024-06\"]")).toBe(true)
            expect(resStr.contains("\"week\":[true,\"2024-W11\"]")).toBe(true)
            expect(resStr.contains("\"time\":[true,\"12:31\"]")).toBe(true)
            expect(resStr.contains("\"dtl\":[true,true]")).toBe(true)
            expect(resStr.contains("\"file\":[true,true,1,\"pick.txt\",0]")).toBe(true)
            expect(resStr.contains("\"sel\":[true,3,true,2]")).toBe(true)
            expect(resStr.contains("\"form\":[true,\"post\",\"multipart/form-data\",\"A\",true]")).toBe(true)

            // Direct WebFileListBuilder checks: inactive UI loop & non-open command
            expect(WebFileListBuilder.handleHostFileChooserRequest("other", null)).toBe(null)
            val emptyRes = WebFileListBuilder.handleHostFileChooserRequest(WebFileListBuilder.CMD_OPEN, null)
            expect(emptyRes?.isArray).toBe(true)
            expect(emptyRes?.arrayElements?.isEmpty()).toBe(true)

            val fileObj = WebFileListBuilder.createFileObject(
                jsGlobal = runtime.pluginContext.jsGlobal,
                name = "hello.json",
                bytes = "{\"ok\":true}".encodeToByteArray(),
                mimeType = "application/json",
                lastModified = 1000.0
            )
            expect(fileObj.get("name", Scopable.OR_NULL)?.toString()).toEqual("hello.json")
            expect(fileObj.get("type", Scopable.OR_NULL)?.toString()).toEqual("application/json")
        } finally {
            runtime.dispose()
        }
    }
}
