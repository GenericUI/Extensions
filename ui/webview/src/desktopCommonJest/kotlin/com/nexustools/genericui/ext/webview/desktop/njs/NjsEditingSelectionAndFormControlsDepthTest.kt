package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createEditFormRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val njsEditingSelectionAndFormControlsDepthSuite: JestSuiteNode = jestSuite("NjsEditingSelectionAndFormControlsDepthTest") {

    it("coversRangeCrossNodeSlicingSelectionOperationsExecCommandAndQueryCommands", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createEditFormRuntime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <div id="tree"><p id="p1">Alpha <b>Beta</b></p><p id="p2">Gamma <i>Delta</i></p></div>
                  <div id="ed" contenteditable="true">Hello World</div>
                  <div id="pt" contenteditable="plaintext-only">Plain</div>
                  <div id="noed" contenteditable="false">Locked</div>
                  <input id="inp" type="text" value="abcdef" />
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://editing-depth.test/")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__ed = {};
                  var sel = window.getSelection();
                  window.__ed.sameSel = (sel === document.getSelection());
                  try { new Selection(); window.__ed.selIllegal = false; } catch (e) { window.__ed.selIllegal = (e.name === 'TypeError'); }

                  // 1. Range boundary & cross-node cloneContents / extractContents / deleteContents / surroundContents / insertNode
                  var r = document.createRange();
                  var p1 = document.getElementById('p1');
                  var p2 = document.getElementById('p2');
                  var p1Text = p1.firstChild; // "Alpha "
                  var p2Text = p2.firstChild; // "Gamma "
                  r.setStart(p1Text, 2);
                  r.setEnd(p2Text, 3);
                  window.__ed.rangeStr = r.toString();
                  window.__ed.commonId = r.commonAncestorContainer.id;
                  window.__ed.inRange = r.isPointInRange(p1Text, 3) + ':' + r.isPointInRange(p1Text, 0);
                  window.__ed.cmpPt = r.comparePoint(p1Text, 0) + ':' + r.comparePoint(p1Text, 4) + ':' + r.comparePoint(p2Text, 5);
                  window.__ed.intersects = r.intersectsNode(document.getElementById('p1').querySelector('b')) + ':' + r.intersectsNode(document.getElementById('ed'));

                  var rClone = r.cloneRange();
                  window.__ed.cmpBound = [
                    r.compareBoundaryPoints(Range.START_TO_START, rClone),
                    r.compareBoundaryPoints(Range.START_TO_END, rClone),
                    r.compareBoundaryPoints(Range.END_TO_END, rClone),
                    r.compareBoundaryPoints(Range.END_TO_START, rClone)
                  ].join(',');

                  // Cross-doc WrongDocumentError
                  var otherDoc = document.implementation.createHTMLDocument('Other');
                  var otherR = otherDoc.createRange();
                  otherR.selectNodeContents(otherDoc.body);
                  try {
                    r.compareBoundaryPoints(Range.START_TO_START, otherR);
                    window.__ed.wrongDoc = 'NONE';
                  } catch (e) {
                    window.__ed.wrongDoc = e.name;
                  }

                  var clonedFrag = r.cloneContents();
                  window.__ed.clonedText = clonedFrag.textContent;
                  var rects = r.getClientRects();
                  var brect = r.getBoundingClientRect();
                  window.__ed.rectsOk = (rects.length >= 1 && typeof brect.width === 'number');

                  var ctxFrag = r.createContextualFragment('<span>Frag</span>');
                  window.__ed.ctxFragTag = ctxFrag.firstChild.tagName;

                  // insertNode splitting text node + surroundContents
                  var sr = document.createRange();
                  sr.setStart(p1Text, 1);
                  sr.setEnd(p1Text, 4);
                  var mark = document.createElement('mark');
                  sr.surroundContents(mark);
                  window.__ed.surrounded = mark.textContent;

                  var insR = document.createRange();
                  insR.setStart(p2Text, 2);
                  insR.collapse(true);
                  var insSpan = document.createElement('span');
                  insSpan.textContent = 'X';
                  insR.insertNode(insSpan);
                  window.__ed.afterInsertP2 = p2.textContent;

                  // extractContents on cross-node range
                  var exR = document.createRange();
                  exR.setStart(p1, 0);
                  exR.setEnd(p2, 1);
                  var extracted = exR.extractContents();
                  window.__ed.extractedLen = extracted.childNodes.length;
                  r.detach();

                  // 2. Selection methods: setBaseAndExtent (backward), extend, collapseToStart, collapseToEnd, selectAllChildren, containsNode, deleteFromDocument
                  var ed = document.getElementById('ed');
                  var selChanges = 0;
                  document.addEventListener('selectionchange', function() { selChanges++; });
                  var edTxt = ed.firstChild;
                  sel.setBaseAndExtent(edTxt, 5, edTxt, 0); // backward
                  window.__ed.backwardSel = sel.anchorOffset + ':' + sel.focusOffset + ':' + sel.isCollapsed + ':' + sel.type + ':' + sel.toString();
                  sel.extend(edTxt, 11);
                  window.__ed.extendedSel = sel.anchorOffset + ':' + sel.focusOffset + ':' + sel.toString();
                  sel.collapseToStart();
                  window.__ed.colStart = sel.anchorOffset + ':' + sel.isCollapsed + ':' + sel.type;
                  sel.selectAllChildren(ed);
                  window.__ed.selAll = sel.toString() + ':' + sel.containsNode(edTxt, false) + ':' + sel.containsNode(edTxt, true);
                  sel.collapseToEnd();
                  window.__ed.colEnd = sel.anchorOffset;

                  var delR = document.createRange();
                  delR.setStart(edTxt, 5);
                  delR.setEnd(edTxt, 11);
                  sel.removeAllRanges();
                  sel.addRange(delR);
                  sel.deleteFromDocument();
                  window.__ed.afterDelFromDoc = ed.textContent;
                  sel.removeRange(delR);
                  window.__ed.afterRemoveRange = sel.rangeCount + ':' + selChanges;

                  // 3. execCommand + queryCommand* suite on contentEditable
                  ed.focus();
                  sel.selectAllChildren(ed);
                  window.__ed.qSupported = document.queryCommandSupported('bold') + ':' + document.queryCommandSupported('bogusCmd');
                  window.__ed.qEnabledBefore = document.queryCommandEnabled('bold') + ':' + document.queryCommandEnabled('undo');

                  document.execCommand('bold', false, null);
                  document.execCommand('italic', false, null);
                  document.execCommand('underline', false, null);
                  document.execCommand('strikethrough', false, null);
                  document.execCommand('foreColor', false, '#ff0000');
                  document.execCommand('backColor', false, '#eeeeee');
                  document.execCommand('fontName', false, 'monospace');
                  document.execCommand('fontSize', false, '4');
                  document.execCommand('createLink', false, 'https://example.org');
                  document.execCommand('justifyCenter', false, null);
                  document.execCommand('formatBlock', false, '<h2>');

                  window.__ed.qStates = [
                    document.queryCommandState('bold'),
                    document.queryCommandState('italic'),
                    document.queryCommandState('underline'),
                    document.queryCommandState('strikethrough'),
                    document.queryCommandState('justifycenter'),
                    document.queryCommandIndeterm('bold')
                  ].join(',');
                  window.__ed.qVals = [
                    document.queryCommandValue('forecolor'),
                    document.queryCommandValue('backcolor'),
                    document.queryCommandValue('fontname'),
                    document.queryCommandValue('fontsize'),
                    document.queryCommandValue('createlink'),
                    document.queryCommandValue('formatblock')
                  ].join('|');

                  document.execCommand('insertOrderedList', false, null);
                  window.__ed.olState = document.queryCommandState('insertorderedlist');
                  document.execCommand('insertUnorderedList', false, null);
                  window.__ed.ulState = document.queryCommandState('insertunorderedlist') + ':' + document.queryCommandState('insertorderedlist');
                  document.execCommand('unlink', false, null);
                  document.execCommand('removeFormat', false, null);
                  window.__ed.afterUnlinkBold = document.queryCommandValue('createlink') + ':' + document.queryCommandState('bold');

                  document.execCommand('insertText', false, ' World');
                  document.execCommand('insertHTML', false, '<em>!</em>');
                  document.execCommand('insertLineBreak', false, null);
                  var htmlBeforeUndo = ed.innerHTML;
                  document.execCommand('undo', false, null);
                  var htmlAfterUndo = ed.innerHTML;
                  document.execCommand('redo', false, null);
                  window.__ed.undoRedoOk = (htmlBeforeUndo !== htmlAfterUndo && ed.innerHTML === htmlBeforeUndo);
                })();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__ed.sameSel").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__ed.selIllegal").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__ed.rangeStr").second).toBe("pha BetaGam")
            expect(runtime.evaluateJavaScript("window.__ed.commonId").second).toBe("tree")
            expect(runtime.evaluateJavaScript("window.__ed.inRange").second).toBe("true:false")
            expect(runtime.evaluateJavaScript("window.__ed.cmpPt").second).toBe("-1:0:1")
            expect(runtime.evaluateJavaScript("window.__ed.intersects").second).toBe("true:false")
            expect(runtime.evaluateJavaScript("window.__ed.cmpBound").second).toBe("0,1,0,-1")
            expect(runtime.evaluateJavaScript("window.__ed.wrongDoc").second).toBe("WrongDocumentError")
            expect(runtime.evaluateJavaScript("window.__ed.clonedText").second).toBe("pha BetaGam")
            expect(runtime.evaluateJavaScript("window.__ed.rectsOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__ed.ctxFragTag").second).toBe("SPAN")
            expect(runtime.evaluateJavaScript("window.__ed.surrounded").second).toBe("lph")
            expect(runtime.evaluateJavaScript("window.__ed.afterInsertP2").second).toBe("GaXmma Delta")
            expect(runtime.evaluateJavaScript("window.__ed.extractedLen").second).toBe("2")
            expect(runtime.evaluateJavaScript("window.__ed.backwardSel").second).toBe("5:0:false:Range:Hello")
            expect(runtime.evaluateJavaScript("window.__ed.extendedSel").second).toBe("5:11: World")
            expect(runtime.evaluateJavaScript("window.__ed.colStart").second).toBe("5:true:Caret")
            expect(runtime.evaluateJavaScript("window.__ed.selAll").second).toBe("Hello World:true:true")
            expect(runtime.evaluateJavaScript("window.__ed.colEnd").second).toBe("1")
            expect(runtime.evaluateJavaScript("window.__ed.afterDelFromDoc").second).toBe("Hello")
            expect(runtime.evaluateJavaScript("window.__ed.afterRemoveRange").second.orEmpty().startsWith("0:")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__ed.qSupported").second).toBe("true:false")
            expect(runtime.evaluateJavaScript("window.__ed.qEnabledBefore").second).toBe("true:false")
            expect(runtime.evaluateJavaScript("window.__ed.qStates").second).toBe("true,true,true,true,true,false")
            expect(runtime.evaluateJavaScript("window.__ed.qVals").second)
                .toBe("#ff0000|#eeeeee|monospace|4|https://example.org|h2")
            expect(runtime.evaluateJavaScript("window.__ed.olState").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__ed.ulState").second).toBe("true:false")
            expect(runtime.evaluateJavaScript("window.__ed.afterUnlinkBold").second).toBe(":false")
            expect(runtime.evaluateJavaScript("window.__ed.undoRedoOk").second).toBe("true")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversEditingBridgeKeyboardInputDesignModeAndBridgeHelpers", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createEditFormRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="ed" contenteditable="true">Hi</div>
                  <div id="pt" contenteditable="plaintext-only">A</div>
                  <div id="ro" contenteditable="false">Static</div>
                  <input id="inp" type="text" value="hello" />
                </body></html>
                """.trimIndent(),
                "https://editing-keys.test/"
            )

            val ctx = runtime.pluginContext
            val editing = NjsEditingAndSelectionBridge(ctx.jsGlobal, ctx.engine, ctx.registry, ctx.events, ctx.scheduler, ctx.windowObj).apply {
                install()
            }
            val edEl = runtime.engine.document.getElementById("ed")!!
            val ptEl = runtime.engine.document.getElementById("pt")!!
            val roEl = runtime.engine.document.getElementById("ro")!!
            val inpEl = runtime.engine.document.getElementById("inp")!!

            expect(editing.isElementEditable(edEl)).toBe(true)
            expect(editing.isElementEditable(ptEl)).toBe(true)
            expect(editing.isElementEditable(roEl)).toBe(false)

            // Test keyboard editing in contenteditable="true"
            runtime.evaluateJavaScript(
                """
                window.__inputLog = [];
                var ed = document.getElementById('ed');
                ed.addEventListener('beforeinput', function(e) {
                  window.__inputLog.push('before:' + e.inputType + ':' + (e.data || ''));
                  if (e.data === '!') e.preventDefault();
                });
                ed.addEventListener('input', function(e) {
                  window.__inputLog.push('input:' + e.inputType + ':' + (e.data || ''));
                });
                ed.focus();
                """.trimIndent()
            )
            expect(editing.handleKeyInput(edEl, " ", " ", false, false, false, false)).toBe(true)
            expect(editing.handleKeyInput(edEl, "!", "!", false, false, false, false)).toBe(true) // prevented by beforeinput
            expect(editing.handleKeyInput(edEl, "X", "X", false, false, false, false)).toBe(true)
            expect(edEl.textContent).toBe("Hi X")

            expect(editing.handleKeyInput(edEl, "ArrowLeft", "", false, false, false, false)).toBe(true)
            expect(editing.handleKeyInput(edEl, "Delete", "", false, false, false, false)).toBe(true)
            expect(edEl.textContent).toBe("Hi ")

            expect(editing.handleKeyInput(edEl, "Backspace", "", false, false, false, false)).toBe(true)
            expect(edEl.textContent).toBe("Hi")

            expect(editing.handleKeyInput(edEl, "ArrowLeft", "", false, true, false, false)).toBe(true)
            expect(editing.readSelectedText()).toBe("i")
            expect(editing.deleteSelectedRange()).toBe(true)
            expect(edEl.textContent).toBe("H")
            expect(editing.insertTextAtSelection("ey")).toBe(true)
            expect(edEl.textContent).toBe("Hey")

            expect(editing.handleKeyInput(edEl, "Enter", "", false, false, false, false)).toBe(true)
            expect(edEl.innerHTML.contains("<br>")).toBe(true)

            // Ctrl+Z undo & Ctrl+Y redo
            expect(editing.handleKeyInput(edEl, "z", "", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(edEl.textContent).toBe("Hey")
            expect(editing.handleKeyInput(edEl, "y", "", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)
            expect(edEl.innerHTML.contains("<br>")).toBe(true)

            // Ctrl+A
            expect(editing.handleKeyInput(edEl, "a", "", ctrl = true, shift = false, alt = false, meta = false)).toBe(true)

            // plaintext-only Enter inserts '\n'
            runtime.evaluateJavaScript("document.getSelection().removeAllRanges(); document.getElementById('pt').focus();")
            expect(editing.handleKeyInput(ptEl, "Enter", "", false, false, false, false)).toBe(true)
            expect(ptEl.textContent).toBe("A\n")

            // input element selection helpers
            runtime.evaluateJavaScript("var inp = document.getElementById('inp'); inp.focus(); inp.setSelectionRange(1, 4);")
            expect(editing.readSelectedText()).toBe("ell")
            expect(editing.insertTextAtSelection("XYZ")).toBe(true)
            expect(inpEl.value).toBe("hXYZo")
            runtime.evaluateJavaScript("document.getElementById('inp').setSelectionRange(1, 4);")
            expect(editing.deleteSelectedRange()).toBe(true)
            expect(inpEl.value).toBe("ho")

            // designMode = "on" makes non-editable element editable
            runtime.evaluateJavaScript("document.designMode = 'on';")
            expect(editing.isElementEditable(roEl)).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversFormControlsInputFilesSelectOptGroupFormValidationDialogDetailsProgressMeterAndOutput", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val pluginCalls = ArrayList<String>()
        val runtime = createEditFormRuntime(jsErrors) { pluginId, cmd, _ ->
            pluginCalls.add("$pluginId:$cmd")
            if (pluginId == WebFileListBuilder.PLUGIN_ID && cmd == WebFileListBuilder.CMD_OPEN) {
                BinaryValue.ofArray(
                    listOf(
                        BinaryValue.ofObject(
                            mapOf(
                                "name" to BinaryValue.ofString("avatar.png"),
                                "type" to BinaryValue.ofString("image/png"),
                                "size" to BinaryValue.ofInt(4),
                                "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3, 4))
                            )
                        )
                    )
                )
            } else {
                null
            }
        }
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <datalist id="dl"><option value="Opt1"></option><option value="Opt2"></option></datalist>
                  <form id="frm" action="/submit" method="post" enctype="multipart/form-data">
                    <fieldset id="fs">
                      <label id="lbl1" for="user">User</label>
                      <label id="lbl2"><input id="chk" type="checkbox" name="agree" /></label>
                      <input id="user" name="user" type="text" value="alice" minlength="3" maxlength="10" required list="dl" />
                      <input id="num" name="num" type="number" min="0" max="20" step="2" value="4" />
                      <input id="dt" name="dt" type="date" value="2025-01-15" />
                      <input id="r1" name="choice" type="radio" value="A" checked />
                      <input id="r2" name="choice" type="radio" value="B" />
                      <input id="fileIn" name="fileIn" type="file" accept=".png" />
                      <textarea id="ta" name="bio" rows="4" cols="30">hello world</textarea>
                      <select id="sel" name="role">
                        <optgroup id="og" label="Group" disabled>
                          <option id="o1" value="guest">Guest</option>
                        </optgroup>
                        <option id="o2" value="admin" selected>Admin</option>
                      </select>
                      <output id="outp" name="calc">init</output>
                      <progress id="prog" value="30" max="100"></progress>
                      <meter id="mtr" min="0" max="100" low="20" high="80" optimum="50" value="40"></meter>
                      <button id="subBtn" type="submit" formnovalidate>Send</button>
                    </fieldset>
                  </form>
                  <details id="det"><summary>S</summary>Body</details>
                  <dialog id="dlg">Modal</dialog>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://forms-depth.test/page.html")

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__f = {};
                  function catchName(fn) {
                    try { fn(); return 'NONE'; } catch (e) { return e && e.name ? e.name : 'ERR'; }
                  }

                  var frm = document.getElementById('frm');
                  var user = document.getElementById('user');
                  var num = document.getElementById('num');
                  var dt = document.getElementById('dt');
                  var fileIn = document.getElementById('fileIn');
                  var ta = document.getElementById('ta');
                  var sel = document.getElementById('sel');
                  var o1 = document.getElementById('o1');
                  var o2 = document.getElementById('o2');
                  var outp = document.getElementById('outp');
                  var prog = document.getElementById('prog');
                  var mtr = document.getElementById('mtr');
                  var det = document.getElementById('det');
                  var dlg = document.getElementById('dlg');
                  var lbl1 = document.getElementById('lbl1');
                  var lbl2 = document.getElementById('lbl2');
                  var subBtn = document.getElementById('subBtn');
                  var fs = document.getElementById('fs');

                  // 1. Input properties, stepUp/stepDown, valueAsNumber/valueAsDate, errors
                  user.width = 120; user.height = 30;
                  window.__f.sizeErr = catchName(function() { user.size = 0; });
                  window.__f.minLenErr = catchName(function() { user.minLength = -5; });
                  window.__f.userMeta = user.size + ':' + user.width + 'x' + user.height + ':' + user.list.options.length + ':' + user.labels.length;

                  num.stepUp(2);
                  var afterUp = num.valueAsNumber;
                  num.stepDown();
                  var afterDown = num.valueAsNumber;
                  var dtMs = dt.valueAsDate.getTime();
                  dt.valueAsDate = new Date(Date.UTC(2026, 4, 1));
                  window.__f.numDt = afterUp + ':' + afterDown + ':' + (dtMs > 0) + ':' + dt.value;

                  // 2. File input click + showPicker + files setter errors
                  var fileEvents = [];
                  fileIn.addEventListener('input', function() { fileEvents.push('input'); });
                  fileIn.addEventListener('change', function() { fileEvents.push('change'); });
                  fileIn.click();
                  window.__f.fileAfterClick = fileIn.files.length + ':' + fileIn.files[0].name + ':' + fileEvents.join(',');
                  window.__f.badFilesErr = catchName(function() { fileIn.files = 'nope'; });
                  fileIn.files = null;
                  window.__f.filesCleared = fileIn.files.length;
                  fileIn.disabled = true;
                  window.__f.pickerDisabledErr = catchName(function() { fileIn.showPicker(); });
                  fileIn.disabled = false;

                  // 3. Textarea APIs
                  ta.setSelectionRange(0, 5, 'forward');
                  ta.setRangeText('hi', 0, 5, 'end');
                  window.__f.ta = ta.type + ':' + ta.rows + ':' + ta.cols + ':' + ta.value + ':' + ta.textLength + ':' + ta.selectionStart + ':' + ta.selectionDirection;
                  window.__f.taErr = catchName(function() { ta.setRangeText(); });

                  // 4. Select, Option, OptGroup
                  var o3 = document.createElement('option');
                  o3.value = 'mod'; o3.text = 'Mod';
                  sel.options.add(o3, 1);
                  var optIter = [];
                  for (var o of sel.options) optIter.push(o.value);
                  window.__f.selInfo = sel.type + ':' + sel.length + ':' + o1.disabled + ':' + o2.index + ':' + sel.selectedOptions.length + ':' + optIter.join(',');
                  sel.length = 4;
                  var grownLen = sel.length;
                  sel.remove(3);
                  window.__f.selGrowShrink = grownLen + ':' + sel.length;

                  // 5. Form, RadioNodeList, FormData, requestSubmit, validation, reset
                  var radioList = frm.elements.namedItem('choice');
                  var rBefore = radioList.value;
                  radioList.value = 'B';
                  var rAfter = radioList.value;
                  var fd = new FormData(frm);
                  window.__f.formMeta = frm.method + ':' + frm.enctype + ':' + (frm.action.indexOf('/submit') > 0) + ':' + fs.elements.length + ':' + rBefore + '->' + rAfter + ':' + fd.get('user');

                  user.setCustomValidity('Bad user');
                  var invalidFired = false;
                  user.addEventListener('invalid', function() { invalidFired = true; });
                  var validBefore = frm.checkValidity();
                  var valMsg = user.validationMessage;
                  var customFlag = user.validity.customError;
                  user.setCustomValidity('');
                  var validAfter = frm.reportValidity();

                  var submitCount = 0;
                  frm.addEventListener('submit', function(ev) { ev.preventDefault(); submitCount++; window.__f.submitterId = ev.submitter ? ev.submitter.id : 'null'; });
                  frm.requestSubmit(subBtn);
                  window.__f.reqSubmitErrs = [
                    catchName(function() { frm.requestSubmit('str'); }),
                    catchName(function() { frm.requestSubmit(user); }),
                    catchName(function() { var otherFrm = document.createElement('form'); otherFrm.requestSubmit(subBtn); })
                  ].join(',');
                  window.__f.validation = invalidFired + ':' + validBefore + ':' + valMsg + ':' + customFlag + ':' + validAfter + ':' + submitCount;

                  outp.value = 'changed';
                  user.value = 'bob';
                  frm.reset();
                  window.__f.afterReset = user.value + ':' + outp.value + ':' + lbl1.control.id + ':' + lbl2.form.id;

                  // 6. Progress, Meter, Details, Dialog
                  window.__f.prog = prog.position + ':' + prog.value + ':' + prog.max;
                  window.__f.mtr = mtr.min + ':' + mtr.max + ':' + mtr.low + ':' + mtr.high + ':' + mtr.optimum + ':' + mtr.value;

                  window.__f.toggleFired = false;
                  det.addEventListener('toggle', function() { window.__f.toggleFired = true; });
                  det.open = true;

                  var closeFired = false;
                  dlg.addEventListener('close', function() { closeFired = true; });
                  dlg.show();
                  var modalWhileOpenErr = catchName(function() { dlg.showModal(); });
                  dlg.close('accepted');
                  dlg.showModal();
                  dlg.close('done2');
                  window.__f.dlg = modalWhileOpenErr + ':' + closeFired + ':' + dlg.open + ':' + dlg.returnValue;
                })();
                """.trimIndent()
            )
            for (i in 0 until 6) runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(pluginCalls.contains("${WebFileListBuilder.PLUGIN_ID}:${WebFileListBuilder.CMD_OPEN}")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__f.sizeErr").second).toBe("IndexSizeError")
            expect(runtime.evaluateJavaScript("window.__f.minLenErr").second).toBe("IndexSizeError")
            expect(runtime.evaluateJavaScript("window.__f.userMeta").second).toBe("20:120x30:2:1")
            expect(runtime.evaluateJavaScript("window.__f.numDt").second).toBe("8:6:true:2026-05-01")
            expect(runtime.evaluateJavaScript("window.__f.fileAfterClick").second).toBe("1:avatar.png:input,change")
            expect(runtime.evaluateJavaScript("window.__f.badFilesErr").second).toBe("TypeError")
            expect(runtime.evaluateJavaScript("window.__f.filesCleared").second).toBe("0")
            expect(runtime.evaluateJavaScript("window.__f.pickerDisabledErr").second).toBe("InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__f.ta").second).toBe("textarea:4:30:hi world:8:2:forward")
            expect(runtime.evaluateJavaScript("window.__f.taErr").second).toBe("TypeError")
            expect(runtime.evaluateJavaScript("window.__f.selInfo").second)
                .toBe("select-one:3:true:2:1:guest,mod,admin")
            expect(runtime.evaluateJavaScript("window.__f.selGrowShrink").second).toBe("4:3")
            expect(runtime.evaluateJavaScript("window.__f.formMeta").second)
                .toBe("post:multipart/form-data:true:11:A->B:alice")
            expect(runtime.evaluateJavaScript("window.__f.reqSubmitErrs").second)
                .toBe("TypeError,TypeError,NotFoundError")
            expect(runtime.evaluateJavaScript("window.__f.validation").second)
                .toBe("true:false:Bad user:true:true:1")
            expect(runtime.evaluateJavaScript("window.__f.submitterId").second).toBe("subBtn")
            expect(runtime.evaluateJavaScript("window.__f.afterReset").second).toBe("alice:init:user:frm")
            expect(runtime.evaluateJavaScript("window.__f.prog").second).toBe("0.3:30:100")
            expect(runtime.evaluateJavaScript("window.__f.mtr").second).toBe("0:100:20:80:50:40")
            expect(runtime.evaluateJavaScript("window.__f.toggleFired").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__f.dlg").second).toBe("InvalidStateError:true:false:done2")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}
