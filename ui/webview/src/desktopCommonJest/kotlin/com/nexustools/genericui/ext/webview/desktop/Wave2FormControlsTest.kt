@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebFormControlPainter
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsCssomAndGeometryBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.NjsFormControlsBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebFileListBuilder
import com.nexustools.genericui.ext.webview.desktop.njs.WebFormInputValidator
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined

private class Wave2FormTestHarness(
    val global: Global,
    val engine: WebAlienDocumentEngine,
    val scheduler: NjsEventScheduler,
    val events: NjsDomEventSystem,
    val registry: NjsDomNodeRegistry,
    val formBridge: NjsFormControlsBridge
) {
    fun loadHtmlAndRun(html: String, url: String = "https://wave2.test/index.html") {
        val doc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
            url = url,
            allowStorage = true
        )
        engine.replaceDocument(doc)
        global.setHidden("document", registry.wrapNode(doc))
        engine.ensureLayoutSynced()
        val scripts = doc.getElementsByTagName("script")
        for (sc in scripts) {
            val raw = sc.textContent
            if (raw.isNotBlank()) {
                evalJs(raw, url)
            }
        }
        pump()
    }

    fun evalJs(code: String, sourceId: String = "https://wave2.test/eval.js"): String {
        val pre = NjsEs6Preprocessor.preprocess(code)
        val res = global.compiler?.compile(pre, sourceId, false)?.exec(global, Scope(global)) ?: Undefined
        pump()
        return res.toString()
    }

    fun pump() {
        repeat(4) {
            scheduler.drainMicrotasks()
            scheduler.flushReadyTimersAndPump(maxTimers = 64)
            scheduler.drainMicrotasks()
        }
    }

    fun dispose() {
        formBridge.clearTransientState()
        scheduler.clearAll()
        events.clearAll()
        engine.dispose()
    }
}

private fun createWave2Harness(
    width: Int = 400,
    height: Int = 300,
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
): Wave2FormTestHarness {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    val cache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    NjsPlatformCompilerBootstrap.ensureInitialized(cache)
    val global = Global(RuntimeCompiler(cache)).apply { initStandards() }
    val scheduler = NjsEventScheduler()
    NjsEs6Polyfills.install(global, scheduler)
    val events = NjsDomEventSystem(global, scheduler)
    events.windowObject = global
    events.attachEventTargetMethods(global, global)
    events.installConstructors()
    global.setHidden("window", global)
    global.setHidden("self", global)
    global.setHidden("globalThis", global)

    val engine = WebAlienDocumentEngine(width, height, WebViewResolvedCapabilities(), allowFileAccess = false)
    val registry = NjsDomNodeRegistry(global, engine, events).apply {
        windowObject = global
        installConstructors()
    }
    NjsCssomAndGeometryBridge(global, engine, registry, events, global).install()
    val formBridge = NjsFormControlsBridge(
        jsGlobal = global,
        engine = engine,
        registry = registry,
        events = events,
        scheduler = scheduler,
        onHostPluginRequest = onHostPluginRequest
    ).apply { install() }
    return Wave2FormTestHarness(global, engine, scheduler, events, registry, formBridge)
}

@JestSuite
val wave2FormControlsSuite: JestSuiteNode = jestSuite("Wave2FormControlsTest") {

    it("supportsAll22InputTypesUnknownTypeReflectionAndWhatwgValueSanitization", timeoutMs = 30_000L) {
        val h = createWave2Harness()
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <input id="unk" type="foobar" value="hello" />
                  <input id="colDef" type="color" />
                  <input id="colBad" type="color" value="red" />
                  <input id="colUp" type="color" value="#AABBCC" />
                  <input id="num" type="number" />
                  <input id="rngDef" type="range" min="10" max="50" step="5" />
                  <input id="dt" type="date" />
                  <input id="mo" type="month" />
                  <input id="wk" type="week" />
                  <input id="tm" type="time" />
                  <input id="dtl" type="datetime-local" />
                  <input id="em" type="email" />
                  <input id="emM" type="email" multiple />
                  <input id="ur" type="url" />
                  <script>
                    const allTypes = [
                      'text','search','tel','url','email','password',
                      'date','month','week','time','datetime-local',
                      'number','range','color','checkbox','radio','file',
                      'submit','image','reset','button','hidden'
                    ];
                    const allTypeOk = allTypes.every(t => {
                      const el = document.createElement('input');
                      el.type = t;
                      return el.type === t && (el instanceof HTMLInputElement);
                    });

                    const unk = document.getElementById('unk');
                    const colDef = document.getElementById('colDef');
                    const colBad = document.getElementById('colBad');
                    const colUp = document.getElementById('colUp');
                    const num = document.getElementById('num');
                    const rngDef = document.getElementById('rngDef');
                    const dt = document.getElementById('dt');
                    const mo = document.getElementById('mo');
                    const wk = document.getElementById('wk');
                    const tm = document.getElementById('tm');
                    const dtl = document.getElementById('dtl');
                    const em = document.getElementById('em');
                    const emM = document.getElementById('emM');
                    const ur = document.getElementById('ur');

                    num.value = '  42.5 ';
                    const numValid = num.value;
                    num.value = 'not-a-number';
                    const numInvalid = num.value;

                    rngDef.value = '999';
                    const rngClamped = rngDef.value;
                    rngDef.value = '27';
                    const rngSnapped = rngDef.value;

                    dt.value = '2024-02-29';
                    const dtLeap = dt.value;
                    dt.value = '2023-02-29';
                    const dtBadLeap = dt.value;

                    mo.value = '2026-12';
                    const moOk = mo.value;
                    mo.value = '2026-13';
                    const moBad = mo.value;

                    wk.value = '2026-W05';
                    const wkOk = wk.value;
                    wk.value = '2026-W99';
                    const wkBad = wk.value;

                    tm.value = '09:30:15.5';
                    const tmOk = tm.value;
                    tm.value = '25:00';
                    const tmBad = tm.value;

                    dtl.value = '2026-12-01 14:30';
                    const dtlOk = dtl.value;

                    em.value = '  user@ex\r\nample.com  ';
                    emM.value = ' a@b.com , c@d.org\n ';
                    ur.value = '  https://exa\rmple.com/p\nath  ';

                    window.__san = [
                      allTypeOk,
                      unk.type === 'text',
                      colDef.value === '#000000',
                      colBad.value === '#000000',
                      colUp.value === '#aabbcc',
                      numValid === '42.5',
                      numInvalid === '',
                      rngClamped === '50',
                      rngSnapped === '25',
                      dtLeap === '2024-02-29',
                      dtBadLeap === '',
                      moOk === '2026-12',
                      moBad === '',
                      wkOk === '2026-W05',
                      wkBad === '',
                      tmOk === '09:30:15.5',
                      tmBad === '',
                      dtlOk === '2026-12-01T14:30',
                      em.value === 'user@example.com',
                      emM.value === 'a@b.com,c@d.org',
                      ur.value === 'https://example.com/path'
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            h.loadHtmlAndRun(html)
            expect(h.evalJs("window.__san")).toEqual(List(21) { "true" }.joinToString("|"))
        } finally {
            h.dispose()
        }
    }

    it("handlesValueAsNumberValueAsDateStepUpStepDownAndInvalidStateErrors", timeoutMs = 30_000L) {
        val h = createWave2Harness()
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <input id="num" type="number" min="0" max="10" step="2.5" value="5" />
                  <input id="dt" type="date" value="2026-01-01" />
                  <input id="mo" type="month" value="1971-02" />
                  <input id="wk" type="week" value="2026-W01" />
                  <input id="tm" type="time" value="01:30" />
                  <input id="dtl" type="datetime-local" value="2026-01-01T12:00" />
                  <input id="txt" type="text" value="abc" />
                  <input id="anyNum" type="number" step="any" value="3" />
                  <script>
                    const num = document.getElementById('num');
                    const dt = document.getElementById('dt');
                    const mo = document.getElementById('mo');
                    const wk = document.getElementById('wk');
                    const tm = document.getElementById('tm');
                    const dtl = document.getElementById('dtl');
                    const txt = document.getElementById('txt');
                    const anyNum = document.getElementById('anyNum');

                    num.stepUp();
                    const afterUp1 = num.value;
                    num.stepUp(5);
                    const afterClampMax = num.value;
                    num.stepDown(2);
                    const afterDown2 = num.value;

                    const dtDate = dt.valueAsDate;
                    const dtRoundtripOk = (dtDate instanceof Date) &&
                      dtDate.getUTCFullYear() === 2026 &&
                      dtDate.getUTCMonth() === 0 &&
                      dtDate.getUTCDate() === 1;
                    dt.stepUp(3);
                    const dtAfterStep = dt.value;

                    const moNum = mo.valueAsNumber; // (1971-1970)*12 + 1 = 13
                    mo.valueAsNumber = 24; // 1972-01
                    const moSetOk = mo.value === '1972-01';

                    const tmMs = tm.valueAsNumber; // 90 * 60 * 1000 = 5400000
                    tm.stepUp(); // +60s => 01:31
                    const tmStepOk = tm.value === '01:31';

                    const dtlDateNull = (dtl.valueAsDate === null);
                    const dtlNumFinite = Number.isFinite(dtl.valueAsNumber);

                    let txtStepErr = false;
                    try { txt.stepUp(); } catch (e) { txtStepErr = (e.name === 'InvalidStateError'); }

                    let anyStepErr = false;
                    try { anyNum.stepDown(); } catch (e) { anyStepErr = (e.name === 'InvalidStateError'); }

                    let dtlSetDateErr = false;
                    try { dtl.valueAsDate = new Date(); } catch (e) { dtlSetDateErr = (e.name === 'InvalidStateError'); }

                    let wkOk = (wk.valueAsDate instanceof Date) && Number.isFinite(wk.valueAsNumber);
                    wk.stepUp();
                    wkOk = wkOk && wk.value === '2026-W02';

                    window.__stepRes = [
                      afterUp1 === '7.5',
                      afterClampMax === '10',
                      afterDown2 === '5',
                      dtRoundtripOk,
                      dtAfterStep === '2026-01-04',
                      moNum === 13,
                      moSetOk,
                      tmMs === 5400000,
                      tmStepOk,
                      dtlDateNull,
                      dtlNumFinite,
                      txtStepErr,
                      anyStepErr,
                      dtlSetDateErr,
                      wkOk
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            h.loadHtmlAndRun(html)
            expect(h.evalJs("window.__stepRes")).toEqual(List(15) { "true" }.joinToString("|"))
        } finally {
            h.dispose()
        }
    }

    it("enforcesConstraintValidationInvalidEventsFormNoValidateAndTextSelectionApis", timeoutMs = 30_000L) {
        val h = createWave2Harness()
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <form id="frm" action="/submit">
                    <input id="req" type="text" required minlength="3" maxlength="6" pattern="[a-z]+" />
                    <input id="em" type="email" value="bad-email" />
                    <input id="num" type="number" min="10" max="20" step="2" value="5" />
                    <button id="sub" type="submit" formaction="/alt" formenctype="multipart/form-data" formmethod="post" formnovalidate formtarget="_blank">Go</button>
                  </form>
                  <script>
                    const frm = document.getElementById('frm');
                    const req = document.getElementById('req');
                    const em = document.getElementById('em');
                    const num = document.getElementById('num');
                    const sub = document.getElementById('sub');

                    let invalidCount = 0;
                    req.addEventListener('invalid', () => { invalidCount++; });

                    // valueMissing
                    const missingOk = !req.checkValidity() &&
                      (req.validity instanceof ValidityState) &&
                      req.validity.valueMissing === true &&
                      req.validity.valid === false &&
                      req.validationMessage.length > 0 &&
                      invalidCount === 1;

                    // tooShort & patternMismatch
                    req.value = 'ab';
                    const shortOk = !req.checkValidity() && req.validity.tooShort === true;
                    req.value = 'ABC1';
                    const patOk = !req.checkValidity() && req.validity.patternMismatch === true;
                    req.value = 'abcdefg';
                    const longOk = !req.checkValidity() && req.validity.tooLong === true;
                    req.value = 'abcd';
                    const reqValid = req.checkValidity() && req.validity.valid === true;

                    // typeMismatch
                    const emBad = !em.checkValidity() && em.validity.typeMismatch === true;
                    em.value = 'ok@example.com';

                    // rangeUnderflow & stepMismatch
                    const numUnder = !num.checkValidity() && num.validity.rangeUnderflow === true && num.validity.stepMismatch === true;
                    num.value = '25';
                    const numOver = !num.checkValidity() && num.validity.rangeOverflow === true;
                    num.value = '14';
                    const numValid = num.checkValidity();

                    // form.noValidate + requestSubmit
                    req.value = '';
                    let submitCount = 0;
                    frm.addEventListener('submit', e => { submitCount++; e.preventDefault(); });
                    frm.requestSubmit();
                    const blockedInvalid = (submitCount === 0);
                    frm.noValidate = true;
                    frm.requestSubmit();
                    const allowedNoValidate = (submitCount === 1);
                    frm.noValidate = false;
                    frm.requestSubmit(sub); // sub has formnovalidate
                    const allowedSubmitterNoVal = (submitCount === 2);

                    const formAttrsOk = sub.formAction === 'https://wave2.test/alt' &&
                      sub.formEnctype === 'multipart/form-data' &&
                      sub.formMethod === 'post' &&
                      sub.formNoValidate === true &&
                      sub.formTarget === '_blank';

                    // Selection APIs + setRangeText modes
                    const tx = document.createElement('input');
                    tx.type = 'text';
                    tx.value = 'hello world';
                    tx.setSelectionRange(6, 11, 'backward');
                    const selInitOk = tx.selectionStart === 6 && tx.selectionEnd === 11 && tx.selectionDirection === 'backward';
                    tx.setRangeText('NJS', 6, 11, 'select');
                    const selSelectOk = tx.value === 'hello NJS' && tx.selectionStart === 6 && tx.selectionEnd === 9;
                    tx.setRangeText('!', 9, 9, 'end');
                    const selEndOk = tx.value === 'hello NJS!' && tx.selectionStart === 10 && tx.selectionEnd === 10;
                    tx.setSelectionRange(0, 5, 'forward');
                    tx.setRangeText('hi', 0, 5, 'start');
                    const selStartOk = tx.value === 'hi NJS!' && tx.selectionStart === 0 && tx.selectionEnd === 0;
                    tx.setSelectionRange(3, 6, 'forward');
                    tx.setRangeText('XXX', 0, 2, 'preserve');
                    const selPreserveOk = tx.value === 'XXX NJS!' && tx.selectionStart === 4 && tx.selectionEnd === 7;

                    let numSelErr = false;
                    try { num.setSelectionRange(0, 1); } catch (e) { numSelErr = (e.name === 'InvalidStateError'); }

                    window.__valRes = [
                      missingOk, shortOk, patOk, longOk, reqValid,
                      emBad, numUnder, numOver, numValid,
                      blockedInvalid, allowedNoValidate, allowedSubmitterNoVal, formAttrsOk,
                      selInitOk, selSelectOk, selEndOk, selStartOk, selPreserveOk,
                      num.selectionStart === null, numSelErr
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            h.loadHtmlAndRun(html)
            expect(h.evalJs("window.__valRes")).toEqual(List(20) { "true" }.joinToString("|"))
        } finally {
            h.dispose()
        }
    }

    it("supportsFileFileListHostPluginAndAllHtml5FormAndInteractiveElements", timeoutMs = 30_000L) {
        // Verify headless host file chooser returns empty array without blocking
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(false)
        try {
            val headlessReply = WebFileListBuilder.handleHostFileChooserRequest(
                WebFileListBuilder.CMD_OPEN,
                BinaryValue.ofObject(mapOf("accept" to BinaryValue.ofString(".png"), "multiple" to BinaryValue.ofBoolean(true)))
            )
            expect(headlessReply?.isArray).toBe(true)
            expect(headlessReply?.arrayElements?.size).toEqual(0)
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
        }

        var chooserCalls = 0
        var lastAccept = ""
        var lastMultiple = false
        val h = createWave2Harness { pluginId, command, payload ->
            if (pluginId == WebFileListBuilder.PLUGIN_ID && command == WebFileListBuilder.CMD_OPEN) {
                chooserCalls++
                lastAccept = payload?.get("accept")?.asString().orEmpty()
                lastMultiple = payload?.get("multiple")?.asBoolean(false) ?: false
                BinaryValue.ofArray(
                    listOf(
                        BinaryValue.ofObject(
                            mapOf(
                                "path" to BinaryValue.ofString("/tmp/report.txt"),
                                "name" to BinaryValue.ofString("report.txt"),
                                "size" to BinaryValue.ofLong(12L),
                                "lastModified" to BinaryValue.ofLong(1700000000L),
                                "mimeType" to BinaryValue.ofString("text/plain"),
                                "bytes" to BinaryValue.ofBytes("hello report".encodeToByteArray())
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
                  <form id="f">
                    <fieldset id="fs" name="grp" disabled>
                      <legend>Legend <input id="inLegend" name="inLeg" type="text" value="ok" /></legend>
                      <input id="inDisabled" name="inDis" type="text" value="no" />
                    </fieldset>
                    <input id="r1" type="radio" name="choice" value="A" />
                    <input id="r2" type="radio" name="choice" value="B" checked />
                    <input id="fi" type="file" accept=".txt,.md" multiple />
                    <input id="dlIn" list="dl" />
                    <datalist id="dl">
                      <option value="one">One</option>
                      <option value="two">Two</option>
                    </datalist>
                    <textarea id="ta" minlength="2" maxlength="20" wrap="hard" rows="4" cols="30">init</textarea>
                    <select id="sel">
                      <optgroup id="og" label="G1">
                        <option id="opt1" value="v1">First</option>
                        <option id="opt2" value="v2">Second</option>
                      </optgroup>
                    </select>
                    <label id="lbl" for="ta">Bio</label>
                    <output id="out" for="r1 r2">0</output>
                    <progress id="prog" value="25" max="50"></progress>
                    <meter id="mtr" min="0" max="100" low="20" high="80" optimum="50" value="40"></meter>
                  </form>
                  <details id="det"><summary id="sum">Toggle</summary><p>Inside</p></details>
                  <dialog id="dlg">Modal body</dialog>
                  <script>
                    const f = document.getElementById('f');
                    const fs = document.getElementById('fs');
                    const inLegend = document.getElementById('inLegend');
                    const inDisabled = document.getElementById('inDisabled');
                    const fi = document.getElementById('fi');
                    const dlIn = document.getElementById('dlIn');
                    const ta = document.getElementById('ta');
                    const sel = document.getElementById('sel');
                    const og = document.getElementById('og');
                    const opt2 = document.getElementById('opt2');
                    const lbl = document.getElementById('lbl');
                    const out = document.getElementById('out');
                    const prog = document.getElementById('prog');
                    const mtr = document.getElementById('mtr');
                    const det = document.getElementById('det');
                    const dlg = document.getElementById('dlg');

                    // RadioNodeList on form.elements['choice']
                    const rnl = f.elements.namedItem('choice');
                    const rnlBefore = (rnl instanceof RadioNodeList) && rnl.length === 2 && rnl.value === 'B';
                    rnl.value = 'A';
                    const rnlAfter = rnl.value === 'A' && document.getElementById('r1').checked === true;

                    // Fieldset legend exemption vs disabled child
                    const fsOk = (fs instanceof HTMLFieldSetElement) &&
                      fs.elements.length >= 2 &&
                      inLegend.disabled === false &&
                      inDisabled.disabled === true;

                    // File / FileList + showPicker + value clearing/throwing
                    let fileInputEvt = 0;
                    let fileChangeEvt = 0;
                    fi.addEventListener('input', () => fileInputEvt++);
                    fi.addEventListener('change', () => fileChangeEvt++);
                    fi.showPicker();
                    const pickedList = fi.files;
                    const pickedFile = pickedList.item(0);
                    let pickedText = '';
                    pickedFile.text().then(t => { pickedText = t; });
                    window.__pickedText = () => pickedText;

                    let nonEmptyFileErr = false;
                    try { fi.value = 'C:\\hack.txt'; } catch (e) { nonEmptyFileErr = (e.name === 'InvalidStateError'); }
                    const fakePathBeforeClear = fi.value;
                    fi.value = '';
                    const clearedOk = (fi.files.length === 0) && (fi.value === '');

                    // Standalone File constructor + Blob inheritance
                    const customFile = new File(['abc'], 'note.txt', { type: 'text/plain', lastModified: 123 });
                    const fileCtorOk = (customFile instanceof File) && (customFile instanceof Blob) &&
                      customFile.name === 'note.txt' && customFile.size === 3 &&
                      customFile.lastModified === 123 && customFile.webkitRelativePath === '';

                    // Textarea, Select, OptGroup, Option, Label, Datalist, Output, Progress, Meter, Details, Dialog
                    const taOk = (ta instanceof HTMLTextAreaElement) && ta.minLength === 2 && ta.maxLength === 20 &&
                      ta.wrap === 'hard' && ta.rows === 4 && ta.cols === 30 && ta.textLength === 4 && ta.labels.length === 1;
                    const selOk = (sel instanceof HTMLSelectElement) && (og instanceof HTMLOptGroupElement) &&
                      (opt2 instanceof HTMLOptionElement) && sel.options.length === 2 && lbl.control === ta && lbl.htmlFor === 'ta';
                    const dlOk = (dlIn.list === document.getElementById('dl')) && dlIn.list.options.length === 2;
                    out.value = '99';
                    const outOk = (out instanceof HTMLOutputElement) && out.htmlFor.contains('r1') && out.value === '99';
                    const progOk = (prog instanceof HTMLProgressElement) && prog.value === 25 && prog.max === 50 && prog.position === 0.5;
                    const mtrOk = (mtr instanceof HTMLMeterElement) && mtr.value === 40 && mtr.optimum === 50;

                    let toggleHits = 0;
                    det.addEventListener('toggle', () => toggleHits++);
                    det.open = true;

                    let closeHits = 0;
                    dlg.addEventListener('close', () => closeHits++);
                    dlg.showModal();
                    const dlgOpen = dlg.open;
                    dlg.close('done');

                    window.__controlsOk = [
                      rnlBefore, rnlAfter, fsOk,
                      (pickedList instanceof FileList), pickedList.length === 1,
                      (pickedFile instanceof File), (pickedFile instanceof Blob),
                      pickedFile.name === 'report.txt', pickedFile.size === 12, pickedFile.type === 'text/plain',
                      fileInputEvt === 1, fileChangeEvt === 1,
                      fakePathBeforeClear === 'C:\\fakepath\\report.txt',
                      nonEmptyFileErr, clearedOk, fileCtorOk,
                      taOk, selOk, dlOk, outOk, progOk, mtrOk,
                      det.open === true, dlgOpen === true, !dlg.open, dlg.returnValue === 'done', closeHits === 1
                    ].join('|');
                    window.__toggleHits = () => toggleHits;
                  </script>
                </body></html>
            """.trimIndent()
            h.loadHtmlAndRun(html)
            expect(chooserCalls).toEqual(1)
            expect(lastAccept).toEqual(".txt,.md")
            expect(lastMultiple).toBe(true)
            expect(h.evalJs("window.__controlsOk")).toEqual(List(27) { "true" }.joinToString("|"))
            expect(h.evalJs("window.__pickedText()")).toEqual("hello report")
            expect(h.evalJs("window.__toggleHits()")).toEqual("1")

            // Direct FileList payload builder & unwrapFileList verification
            val payload = BinaryValue.ofArray(
                listOf(
                    BinaryValue.ofObject(
                        mapOf(
                            "name" to BinaryValue.ofString("a.bin"),
                            "mimeType" to BinaryValue.ofString("application/octet-stream"),
                            "bytes" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3, 4))
                        )
                    )
                )
            )
            val builtList = WebFileListBuilder.createFileListFromPayload(h.global, payload)
            expect(WebFileListBuilder.isFileList(builtList)).toBe(true)
            expect(WebFileListBuilder.unwrapFileList(builtList).size).toEqual(1)
        } finally {
            h.dispose()
        }
    }

    it("evaluatesRangeReadWritePseudoClassesAndRendersRealControlPixels", timeoutMs = 30_000L) {
        val h = createWave2Harness(width = 320, height = 240)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    body { margin: 0; background-color: #ffffff; }
                    input:in-range { color: rgb(0, 128, 0); }
                    input:out-of-range { color: rgb(255, 0, 0); }
                    .rw:read-write { border-color: rgb(0, 0, 255); }
                    .rw:read-only { border-color: rgb(128, 128, 128); }
                    #prog { display: block; width: 100px; height: 20px; }
                    #mtr { display: block; width: 100px; height: 20px; }
                    #col { display: block; width: 60px; height: 30px; }
                    #rng { display: block; width: 120px; height: 24px; }
                  </style>
                </head>
                <body>
                  <progress id="prog" value="50" max="100"></progress>
                  <meter id="mtr" min="0" max="100" low="20" high="80" optimum="50" value="40"></meter>
                  <input id="col" type="color" value="#ff3366" />
                  <input id="rng" type="range" min="0" max="100" value="75" />
                  <input id="numIn" class="rw" type="number" min="1" max="10" value="5" />
                  <input id="numOut" class="rw" type="number" min="1" max="10" value="42" />
                  <input id="numRo" class="rw" type="text" value="ro" readonly />
                </body>
                </html>
            """.trimIndent()
            h.loadHtmlAndRun(html, "https://wave2-paint.test/")

            val doc = h.engine.document
            val progEl = doc.getElementById("prog")!!
            val meterEl = doc.getElementById("mtr")!!
            val colorEl = doc.getElementById("col")!!
            val rangeEl = doc.getElementById("rng")!!
            val numIn = doc.getElementById("numIn")!!
            val numOut = doc.getElementById("numOut")!!
            val numRo = doc.getElementById("numRo")!!

            // Verify WebFormInputValidator selector helpers + WebDomSelectorMatcher
            expect(WebFormInputValidator.isInRange(numIn)).toEqual(true)
            expect(WebFormInputValidator.isInRange(numOut)).toEqual(false)
            expect(WebFormInputValidator.isReadOnlyControl(numIn)).toEqual(false)
            expect(WebFormInputValidator.isReadOnlyControl(numRo)).toEqual(true)
            expect(WebFormInputValidator.isValidControl(numIn)).toEqual(true)
            expect(WebDomSelectorMatcher.matches(numIn, ":in-range:read-write")).toBe(true)
            expect(WebDomSelectorMatcher.matches(numOut, ":out-of-range")).toBe(true)
            expect(WebDomSelectorMatcher.matches(numRo, ":read-only")).toBe(true)

            // Paint controls via WebFormControlPainter and render into offscreen ImageBuffer
            for (el in listOf(progEl, meterEl, colorEl, rangeEl, numIn)) {
                val style = h.engine.cssResolver.resolveElementStyle(el, 320, 240)
                WebFormControlPainter.tryCreateOrUpdateAlienNode(el, h.engine, style)
            }
            h.engine.markDomTreeDirty()
            val tiles = h.engine.renderAndConsumeDirtyTiles(fullFrame = true)
            expect(tiles.isNotEmpty()).toBe(true)

            val buf = h.engine.session.offscreenBuffer

            // 1. <progress value="50" max="100"> -> left half filled blue (13, 110, 253), right half track (233, 236, 239)
            val progBounds = progEl.alienNode!!.bounds
            val progFillPx = buf.getPixel(progBounds.x + 15, progBounds.y + progBounds.height / 2)
            expect(progFillPx.r).toEqual(13)
            expect(progFillPx.g).toEqual(110)
            expect(progFillPx.b).toEqual(253)
            val progTrackPx = buf.getPixel(progBounds.x + 80, progBounds.y + progBounds.height / 2)
            expect(progTrackPx.r).toEqual(233)
            expect(progTrackPx.g).toEqual(236)
            expect(progTrackPx.b).toEqual(239)

            // 2. <meter value="40" optimum="50"> -> green optimum fill (25, 135, 84) on left 40%
            val mtrBounds = meterEl.alienNode!!.bounds
            val mtrFillPx = buf.getPixel(mtrBounds.x + 15, mtrBounds.y + mtrBounds.height / 2)
            expect(mtrFillPx.r).toEqual(25)
            expect(mtrFillPx.g).toEqual(135)
            expect(mtrFillPx.b).toEqual(84)

            // 3. <input type="color" value="#ff3366"> -> center swatch exact RGB (255, 51, 102)
            val colBounds = colorEl.alienNode!!.bounds
            val colCenterPx = buf.getPixel(colBounds.x + colBounds.width / 2, colBounds.y + colBounds.height / 2)
            expect(colCenterPx.r).toEqual(255)
            expect(colCenterPx.g).toEqual(51)
            expect(colCenterPx.b).toEqual(102)

            // 4. <input type="range" value="75"> -> active blue track at 25% width & track center
            val rngBounds = rangeEl.alienNode!!.bounds
            val rngActivePx = buf.getPixel(rngBounds.x + 30, rngBounds.y + rngBounds.height / 2)
            expect(rngActivePx.r).toEqual(13)
            expect(rngActivePx.g).toEqual(110)
            expect(rngActivePx.b).toEqual(253)

            // 5. Click interaction on <input type="range"> & <input type="number">
            var changedCount = 0
            val rangeClickHandled = WebFormControlPainter.handleControlClick(
                element = rangeEl,
                localX = 8f + (rngBounds.width - 16f) * 0.25f,
                localY = rngBounds.height * 0.5f,
                engine = h.engine,
                onValueChanged = { changedCount++ }
            )
            expect(rangeClickHandled).toBe(true)
            expect(changedCount).toEqual(1)
            expect(WebFormInputValidator.getValue(rangeEl)).toEqual("25")

            val numBounds = numIn.alienNode!!.bounds
            val numClickHandled = WebFormControlPainter.handleControlClick(
                element = numIn,
                localX = (numBounds.width - 6).toFloat(),
                localY = 4f,
                engine = h.engine,
                onValueChanged = { changedCount++ }
            )
            expect(numClickHandled).toBe(true)
            expect(changedCount).toEqual(2)
            expect(WebFormInputValidator.getValue(numIn)).toEqual("6")
        } finally {
            h.dispose()
        }
    }
}
