package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createDomTestRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    width: Int = 800,
    height: Int = 600
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = width,
        initialHeight = height,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsDomRegistryEventsAndCssomDepthSuite: JestSuiteNode = jestSuite("NjsDomRegistryEventsAndCssomDepthTest") {

    it("domNodeRegistryCoversNodesAttributesClassListDatasetStyleFormsTablesTemplatesAndShadowSlots", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDomTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <title>DOM Depth</title>
                  <style id="main-style">.box { color: #112233; }</style>
                </head>
                <body>
                  <div id="container" class="alpha beta" data-user-id="42" title="tip">
                    <span id="child1">One</span><!-- cmt -->
                  </div>
                  <template id="tpl"><p class="in-tpl">Templated</p></template>
                  <div id="shadow-host"><span slot="s1" id="slotted-a">SlotA</span><em id="slotted-default">Def</em></div>
                  <form id="frm">
                    <label id="lbl" for="txt">Name</label>
                    <input id="txt" name="username" type="text" value="alice" required />
                    <input id="chk" name="agree" type="checkbox" />
                    <textarea id="ta" name="bio">hello</textarea>
                    <select id="sel" name="role">
                      <option value="user" selected>User</option>
                      <option value="admin">Admin</option>
                    </select>
                    <button id="sub" type="submit">Go</button>
                  </form>
                  <table id="tbl">
                    <thead><tr><th>H</th></tr></thead>
                    <tbody><tr><td>D1</td></tr></tbody>
                    <tfoot><tr><td>F</td></tr></tfoot>
                  </table>
                  <script>
                    const c = document.getElementById('container');
                    const child1 = document.getElementById('child1');

                    // Instanceof hierarchy & document metadata
                    const protoOk = (c instanceof HTMLElement) && (c instanceof Element) && (c instanceof Node) &&
                      (document instanceof Document) && (document.doctype !== null) &&
                      document.compatMode === 'CSS1Compat' && document.characterSet === 'UTF-8' &&
                      document.title === 'DOM Depth' && document.readyState === 'loading';
                    document.title = 'Updated Title';
                    document.cookie = 'theme=dark';

                    // Attributes, NamedNodeMap, classList, dataset, inline style
                    c.toggleAttribute('data-flag');
                    c.setAttributeNS('http://www.w3.org/1999/xlink', 'xlink:href', '#id1');
                    const attrOk = c.hasAttribute('data-flag') &&
                      c.getAttributeNS('http://www.w3.org/1999/xlink', 'href') === '#id1' &&
                      c.attributes.length >= 4 &&
                      c.attributes['title'].value === 'tip' &&
                      c.getAttributeNames().includes('data-user-id');
                    c.classList.add('gamma');
                    c.classList.remove('alpha');
                    c.classList.toggle('delta', true);
                    c.classList.replace('beta', 'beta2');
                    const classOk = c.classList.contains('beta2') && c.classList.item(0) === 'beta2' &&
                      c.classList.length === 3 && c.classList.value.includes('gamma');

                    c.dataset.roleName = 'editor';
                    const dsRead = c.dataset.userId + '|' + c.dataset.roleName;
                    delete c.dataset.roleName;
                    const dsAfterDel = c.getAttribute('data-role-name');

                    c.style.setProperty('background-color', 'rgb(10, 20, 30)', 'important');
                    c.style.marginTop = '12px';
                    const styleOk = c.style.getPropertyValue('background-color') === 'rgb(10, 20, 30)' &&
                      c.style.getPropertyPriority('background-color') === 'important' &&
                      c.style.marginTop === '12px' &&
                      c.style.cssText.includes('margin-top');
                    c.style.removeProperty('margin-top');

                    // Tree mutations: createTextNode, splitText, normalize, cloneNode, insertAdjacentHTML, before/after/prepend/append/replaceWith
                    const tNode = document.createTextNode('HelloWorld');
                    c.appendChild(tNode);
                    const secondHalf = tNode.splitText(5);
                    const splitOk = tNode.data === 'Hello' && secondHalf.data === 'World' && secondHalf.length === 5;
                    c.normalize();

                    const frag = document.createDocumentFragment();
                    const p1 = document.createElement('p');
                    p1.className = 'frag-p';
                    p1.textContent = 'P1';
                    frag.append(p1, 'TailText');
                    c.prepend(frag);
                    child1.insertAdjacentHTML('beforebegin', '<b id="bb">B</b>');
                    child1.insertAdjacentHTML('afterend', '<i id="ae">I</i>');
                    const bb = document.getElementById('bb');
                    const ae = document.getElementById('ae');
                    const cloned = bb.cloneNode(true);
                    ae.replaceWith(cloned);
                    const treeOk = c.contains(child1) &&
                      child1.matches('span#child1') &&
                      child1.closest('#container') === c &&
                      (c.compareDocumentPosition(child1) & 16) !== 0 &&
                      c.getRootNode() === document &&
                      c.childNodes.item(0).textContent === 'P1';

                    // document.implementation.createHTMLDocument, importNode, adoptNode
                    const subDoc = document.implementation.createHTMLDocument('Sub');
                    const subDiv = subDoc.createElement('div');
                    subDiv.textContent = 'fromSub';
                    const imported = document.importNode(subDiv, true);
                    const adopted = document.adoptNode(subDoc.createElement('span'));
                    const docImpOk = subDoc.title === 'Sub' && imported.textContent === 'fromSub' && adopted.ownerDocument === document;

                    // Template & Shadow DOM slots
                    const tpl = document.getElementById('tpl');
                    const tplP = tpl.content.querySelector('.in-tpl');
                    const host = document.getElementById('shadow-host');
                    const sr = host.attachShadow({ mode: 'open', delegatesFocus: true });
                    sr.innerHTML = '<slot name="s1"></slot><slot id="def-slot"></slot>';
                    const namedSlot = sr.querySelector('slot[name="s1"]');
                    const defSlot = sr.getElementById('def-slot');
                    const slotOk = (tplP !== null) && (host.shadowRoot === sr) &&
                      sr.host === host && sr.delegatesFocus === true &&
                      namedSlot.assignedElements().length === 1 &&
                      namedSlot.assignedElements()[0].id === 'slotted-a' &&
                      defSlot.assignedNodes().length >= 1 &&
                      document.getElementById('slotted-a').getRootNode({ composed: false }) === document &&
                      namedSlot.getRootNode({ composed: false }) === sr &&
                      namedSlot.getRootNode({ composed: true }) === document;

                    // Forms & constraint validation & selection & label
                    const frm = document.getElementById('frm');
                    const txt = document.getElementById('txt');
                    const lbl = document.getElementById('lbl');
                    const sel = document.getElementById('sel');
                    txt.setSelectionRange(1, 4);
                    const selRangeOk = txt.selectionStart === 1 && txt.selectionEnd === 4 && lbl.control === txt;
                    txt.value = '';
                    const invalidWhenEmpty = !txt.checkValidity() && txt.validity.valueMissing;
                    txt.value = 'bob';
                    txt.setCustomValidity('custom err');
                    const customErrOk = !frm.checkValidity() && txt.validity.customError && txt.validationMessage === 'custom err';
                    txt.setCustomValidity('');
                    sel.selectedIndex = 1;
                    const selVal = sel.selectedOptions[0].value;
                    frm.reset();
                    const resetOk = txt.value === 'alice' && frm.elements.length >= 5;

                    // Tables
                    const tbl = document.getElementById('tbl');
                    const newRow = tbl.insertRow(1);
                    const newCell = newRow.insertCell(0);
                    newCell.colSpan = 2;
                    newCell.rowSpan = 1;
                    newCell.textContent = 'Inserted';
                    const tableOk = tbl.tHead !== null && tbl.tFoot !== null && tbl.tBodies.length === 1 &&
                      tbl.rows.length === 4 && newRow.cells.length === 1 && newCell.colSpan === 2;

                    window.__domRes = [
                      protoOk, attrOk, classOk, dsRead, String(dsAfterDel),
                      styleOk, splitOk, treeOk, docImpOk, slotOk,
                      selRangeOk, invalidWhenEmpty, customErrOk, selVal, resetOk, tableOk
                    ].join('|');
                  </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://dom.local/index.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("document.title").second).toEqual("Updated Title")
            expect(runtime.evaluateJavaScript("document.cookie").second).toEqual("theme=dark")
            expect(runtime.evaluateJavaScript("document.readyState").second).toEqual("complete")
            expect(runtime.evaluateJavaScript("window.__domRes").second).toEqual(
                "true|true|true|42|editor|null|true|true|true|true|true|true|true|true|admin|true|true"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("domEventSystemCoversCaptureTargetBubbleStopPropagationPassiveOnceAbortSignalAndHostInput", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDomTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    #outer { width: 300px; height: 200px; background-color: #1e293b; }
                    #inner { width: 140px; height: 60px; background-color: #38bdf8; }
                    #inp { width: 200px; height: 32px; }
                    #scroller { width: 180px; height: 60px; overflow: auto; }
                    #tall { width: 160px; height: 300px; }
                  </style>
                </head>
                <body>
                  <div id="outer">
                    <button id="inner" type="button">Hit</button>
                  </div>
                  <form id="f2">
                    <input id="chk2" type="checkbox" />
                    <label id="lbl2" for="chk2">Toggle</label>
                    <input id="inp" type="text" value="ab" />
                    <button id="rst" type="reset">Reset</button>
                  </form>
                  <div id="scroller"><div id="tall">ScrollBody</div></div>
                  <div id="sh-host"></div>
                  <script>
                    const outer = document.getElementById('outer');
                    const inner = document.getElementById('inner');
                    const trace = [];

                    // 1. Capture -> AtTarget -> Bubble + eventPhase + composedPath + once + AbortSignal
                    const ac = new AbortController();
                    window.addEventListener('custom-go', e => trace.push('win-cap:' + e.eventPhase), true);
                    outer.addEventListener('custom-go', e => trace.push('outer-cap:' + e.eventPhase), { capture: true });
                    inner.addEventListener('custom-go', e => trace.push('inner-target:' + e.eventPhase + ':' + (e.composedPath().length >= 4)), false);
                    outer.addEventListener('custom-go', e => trace.push('outer-bub:' + e.eventPhase), false);
                    outer.addEventListener('custom-go', () => trace.push('once-hit'), { once: true });
                    outer.addEventListener('custom-go', () => trace.push('aborted-skip'), { signal: ac.signal });
                    ac.abort();

                    const ce1 = new CustomEvent('custom-go', { bubbles: true, cancelable: true, detail: { n: 7 } });
                    const ok1 = inner.dispatchEvent(ce1);
                    const ok2 = inner.dispatchEvent(new CustomEvent('custom-go', { bubbles: true, detail: 8 }));

                    // 2. stopPropagation, stopImmediatePropagation, passive preventDefault, IDL on<event> returning false
                    const immTrace = [];
                    const stopFn = e => { immTrace.push('first'); e.stopImmediatePropagation(); };
                    inner.addEventListener('test-imm', stopFn);
                    inner.addEventListener('test-imm', () => immTrace.push('second'));
                    outer.addEventListener('test-imm', () => immTrace.push('bub-skip'));
                    inner.dispatchEvent(new Event('test-imm', { bubbles: true }));
                    inner.removeEventListener('test-imm', stopFn);

                    let passivePrevented = false;
                    inner.addEventListener('test-pass', e => { e.preventDefault(); passivePrevented = e.defaultPrevented; }, { passive: true });
                    const notPrevented = inner.dispatchEvent(new Event('test-pass', { cancelable: true }));

                    inner.ontestidl = () => false;
                    const idlPrevented = !inner.dispatchEvent(new Event('testidl', { cancelable: true }));

                    // 3. Shadow DOM composed vs non-composed retargeting
                    const shHost = document.getElementById('sh-host');
                    const sr = shHost.attachShadow({ mode: 'open' });
                    const shBtn = document.createElement('button');
                    sr.appendChild(shBtn);
                    let seenComposedTarget = null;
                    let seenNonComposed = false;
                    shHost.addEventListener('sh-comp', e => { seenComposedTarget = e.target; });
                    shHost.addEventListener('sh-local', () => { seenNonComposed = true; });
                    shBtn.dispatchEvent(new Event('sh-comp', { bubbles: true, composed: true }));
                    shBtn.dispatchEvent(new Event('sh-local', { bubbles: true, composed: false }));

                    // 4. Default control actions: label click -> checkbox toggle + input/change
                    const chk2 = document.getElementById('chk2');
                    const lbl2 = document.getElementById('lbl2');
                    let chkEvents = [];
                    chk2.addEventListener('input', () => chkEvents.push('input:' + chk2.checked));
                    chk2.addEventListener('change', () => chkEvents.push('change:' + chk2.checked));
                    lbl2.click();

                    // 5. Event constructors
                    const pe = new PointerEvent('pointerdown', { clientX: 10, clientY: 20, pointerType: 'pen' });
                    const we = new WheelEvent('wheel', { deltaY: 30 });
                    const ke = new KeyboardEvent('keydown', { key: 'A', code: 'KeyA', keyCode: 65, shiftKey: true });
                    const fe = new FocusEvent('focus', { relatedTarget: outer });
                    const ie = new InputEvent('input', { data: 'z' });
                    const me = new MessageEvent('message', { data: 'hi', origin: 'https://a.local' });
                    const ee = new ErrorEvent('error', { message: 'oops', lineno: 12 });
                    const ctorsOk = (pe instanceof MouseEvent) && (pe instanceof UIEvent) && (pe instanceof Event) &&
                      pe.pointerType === 'pen' && we.deltaY === 30 && ke.shiftKey === true &&
                      fe.relatedTarget === outer && ie.data === 'z' && me.data === 'hi' && ee.lineno === 12;

                    // 6. Host input hooks (pointer, wheel, keyboard, focus)
                    window.__hostEvts = [];
                    inner.addEventListener('click', e => window.__hostEvts.push('click:' + e.isTrusted));
                    const inp = document.getElementById('inp');
                    inp.addEventListener('keydown', e => window.__hostEvts.push('kd:' + e.key));
                    inp.addEventListener('input', () => window.__hostEvts.push('inp:' + inp.value));
                    const scroller = document.getElementById('scroller');
                    scroller.addEventListener('scroll', () => window.__hostEvts.push('scroll:' + scroller.scrollTop));
                    window.addEventListener('blur', () => window.__hostEvts.push('win-blur'));

                    window.__evtSummary = [
                      ok1, ok2, trace.join(','), immTrace.join(','),
                      !passivePrevented && notPrevented, idlPrevented,
                      seenComposedTarget === shHost && !seenNonComposed,
                      chkEvents.join(','), ctorsOk
                    ].join('|');
                  </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://events.local/index.html")
            expect(jsErrors).toEqual(emptyList<String>())

            // Verify DOM event system assertions
            val summary = runtime.evaluateJavaScript("window.__evtSummary").second.orEmpty()
            expect(summary).toEqual(
                "true|true|win-cap:1,outer-cap:1,inner-target:2:true,outer-bub:3,once-hit,win-cap:1,outer-cap:1,inner-target:2:true,outer-bub:3|first|true|true|true|input:true,change:true|true"
            )

            // Drive real host pointer, wheel, keyboard, and focus events through WebViewWorkerRuntime
            runtime.renderDirtyTiles()
            val innerRect = runtime.engine.computeDomRect(runtime.engine.document.getElementById("inner")!!)
            val ix = (innerRect.x + innerRect.width / 2.0).toFloat()
            val iy = (innerRect.y + innerRect.height / 2.0).toFloat()
            runtime.handlePointerEvent("move", ix, iy, 0)
            runtime.handlePointerEvent("down", ix, iy, 0)
            runtime.handlePointerEvent("up", ix, iy, 0)

            val inpEl = runtime.engine.document.getElementById("inp")!!
            val inpRect = runtime.engine.computeDomRect(inpEl)
            runtime.handlePointerEvent("down", (inpRect.x + 10).toFloat(), (inpRect.y + 10).toFloat(), 0)
            runtime.handlePointerEvent("up", (inpRect.x + 10).toFloat(), (inpRect.y + 10).toFloat(), 0)
            runtime.handleKeyEvent("keydown", "c", "KeyC", 67, shift = false, ctrl = false, alt = false, meta = false, text = "c")
            runtime.handleKeyEvent("keydown", "Backspace", "Backspace", 8, shift = false, ctrl = false, alt = false, meta = false, text = "")

            val scRect = runtime.engine.computeDomRect(runtime.engine.document.getElementById("scroller")!!)
            runtime.handleWheelEvent((scRect.x + 10).toFloat(), (scRect.y + 10).toFloat(), 0f, 40f)
            runtime.handleFocusEvent(false)

            val hostEvts = runtime.evaluateJavaScript("window.__hostEvts.join('|')").second.orEmpty()
            expect(hostEvts.contains("click:true")).toBe(true)
            expect(hostEvts.contains("kd:c")).toBe(true)
            expect(hostEvts.contains("inp:abc")).toBe(true)
            expect(hostEvts.contains("inp:ab")).toBe(true)
            expect(hostEvts.contains("scroll:40")).toBe(true)
            expect(hostEvts.contains("win-blur")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("cssomAndGeometryBridgeCoversComputedStyleMatchMediaSheetsGeometryScrollingAndAnimations", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDomTestRuntime(jsErrors = jsErrors, width = 800, height = 600)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style id="s0">
                    @keyframes slideFade {
                      0% { width: 100px; background-color: rgb(0, 0, 0); }
                      100% { width: 200px; background-color: rgb(200, 100, 50); }
                    }
                    #card {
                      width: 120px;
                      height: 80px;
                      border: 4px solid #334155;
                      padding: 6px;
                      color: rgb(15, 23, 42);
                      transition: width 100ms linear;
                    }
                    #card::before { content: ">>"; color: rgb(255, 0, 0); }
                    #anim {
                      width: 100px;
                      height: 40px;
                      animation: slideFade 100ms forwards;
                    }
                    #scroll-wrap { width: 150px; height: 60px; overflow-y: scroll; }
                    #scroll-target { width: 120px; height: 220px; }
                  </style>
                </head>
                <body>
                  <div id="card">Card</div>
                  <div id="anim">Anim</div>
                  <div id="scroll-wrap"><div id="scroll-target">Deep</div></div>
                  <script>
                    const card = document.getElementById('card');
                    const cs = getComputedStyle(card);
                    const csBefore = getComputedStyle(card, '::before');
                    const csOk = cs.getPropertyValue('color') === 'rgb(15, 23, 42)' &&
                      cs.width === '120px' &&
                      csBefore.getPropertyValue('color') === 'rgb(255, 0, 0)';

                    const mmTrue = matchMedia('(min-width: 600px) and (max-height: 700px)');
                    const mmFalse = matchMedia('(max-width: 400px)');

                    // document.styleSheets, style.sheet, insertRule, deleteRule, CSSStyleSheet.replace/replaceSync
                    const s0 = document.getElementById('s0').sheet;
                    const idx = s0.insertRule('.added { color: #00ff00; }', 0);
                    const addedRuleText = s0.cssRules[idx].selectorText;
                    s0.deleteRule(idx);

                    const adopted = new CSSStyleSheet();
                    adopted.replaceSync('#card { letter-spacing: 2px; }');
                    let replaceResolved = false;
                    adopted.replace('#card { opacity: 0.9; }').then(() => { replaceResolved = true; });
                    document.adoptedStyleSheets = [adopted];

                    // Geometry & scrolling
                    const rect = card.getBoundingClientRect();
                    const rects = card.getClientRects();
                    const geomOk = rect.width >= 120 && rect.height >= 80 &&
                      rect.right === rect.left + rect.width &&
                      rects.length === 1 &&
                      card.offsetWidth >= 120 && card.offsetHeight >= 80 &&
                      card.clientLeft === 4 && card.clientTop === 4 &&
                      card.offsetParent !== null;

                    const sw = document.getElementById('scroll-wrap');
                    const st = document.getElementById('scroll-target');
                    let scrollCount = 0;
                    sw.addEventListener('scroll', () => { scrollCount++; });
                    sw.scrollTop = 10;
                    sw.scrollBy({ top: 15 });
                    sw.scrollTo(0, 20);
                    st.scrollIntoView();

                    window.__animEnded = '';
                    document.getElementById('anim').addEventListener('animationend', e => {
                      window.__animEnded = e.animationName + ':' + (e.elapsedTime > 0);
                    });

                    window.__cssomRes = {
                      csOk: csOk,
                      mm: mmTrue.matches && !mmFalse.matches && mmTrue.media.includes('600px'),
                      sheet: (document.styleSheets.length >= 1) && addedRuleText === '.added',
                      geomOk: geomOk,
                      scrollCount: () => scrollCount,
                      replaceResolved: () => replaceResolved
                    };
                  </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://cssom.local/index.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__cssomRes.csOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__cssomRes.mm").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__cssomRes.sheet").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__cssomRes.geomOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__cssomRes.replaceResolved()").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__cssomRes.scrollCount() >= 3").second).toEqual("true")

            // Step CSS @keyframes animation halfway then to completion
            runtime.stepPeriodicTick(50f)
            val animEl = runtime.engine.document.getElementById("anim")!!
            expect(animEl.animatedStyleOverrides.isNotEmpty()).toBe(true)

            runtime.stepPeriodicTick(60f)
            expect(runtime.evaluateJavaScript("window.__animEnded").second).toEqual("slideFade:true")
            expect(animEl.animatedStyleOverrides["width"]).toEqual("200px")
        } finally {
            runtime.dispose()
        }
    }

    it("svgAnimatedStringDocumentReferrerNavigatorAndStringArrayEdgeCasesNeverLeakUndefined", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDomTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                  <svg id="svg1" class="icon octicon"><path id="p1" class="p-cls"/></svg>
                  <svg id="svg2"></svg>
                  <div id="div1" class="box"></div>
                  <div id="div2"></div>
                  <script>
                    const svg1 = document.getElementById('svg1');
                    const svg2 = document.getElementById('svg2');
                    const div1 = document.getElementById('div1');
                    const div2 = document.getElementById('div2');

                    const svgOk = (svg1 instanceof SVGElement) && (svg1 instanceof SVGSVGElement) &&
                      (typeof svg1.className === 'object') && (svg1.className instanceof SVGAnimatedString) &&
                      svg1.className.baseVal === 'icon octicon' &&
                      svg1.className.animVal === 'icon octicon' &&
                      svg1.className.baseVal.indexOf('octicon') === 5 &&
                      svg2.className.baseVal === '' &&
                      svg2.className.baseVal.indexOf('x') === -1;

                    svg1.className.baseVal = 'updated-svg another';
                    const svgMutOk = svg1.getAttribute('class') === 'updated-svg another' &&
                      svg1.className.animVal === 'updated-svg another' &&
                      Array.from(svg1.classList).join(',') === 'updated-svg,another';

                    const elemClassOk = div1.className === 'box' &&
                      div2.className === '' &&
                      div2.className.indexOf('x') === -1 &&
                      document.createElement('span').className === '';

                    const docBomOk = document.referrer === '' &&
                      document.referrer.indexOf('foo') === -1 &&
                      document.charset === 'UTF-8' &&
                      document.inputEncoding === 'UTF-8' &&
                      document.contentType === 'text/html' &&
                      document.cookie.indexOf('missing') === -1 &&
                      typeof navigator.appVersion === 'string' &&
                      navigator.appVersion.indexOf('AppleWebKit') >= 0 &&
                      navigator.appName === 'Netscape' &&
                      navigator.appCodeName === 'Mozilla' &&
                      navigator.product === 'Gecko' &&
                      window.origin === 'https://parity.local' &&
                      location.href.indexOf('parity.local') >= 0 &&
                      location.pathname === '/app' &&
                      location.search === '?q=1' &&
                      location.hash === '#sec';

                    const sp = new URLSearchParams('a=1&b=2');
                    const spCopy = new URLSearchParams(sp);
                    const polyOk = spCopy.get('a') === '1' && spCopy.get('b') === '2' &&
                      'abc'.includes() === false &&
                      ''.includes() === false &&
                      [10, 20, 30].includes(30, -1) === true &&
                      [10, 20, 30].indexOf(20, -2) === 1 &&
                      [10, 20, 30].lastIndexOf(20, -2) === 1;

                    window.__parityRes = svgOk + '|' + svgMutOk + '|' + elemClassOk + '|' + docBomOk + '|' + polyOk;
                  </script>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://parity.local/app?q=1#sec")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__parityRes").second)
                .toEqual("true|true|true|true|true")
        } finally {
            runtime.dispose()
        }
    }
}
