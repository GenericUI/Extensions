package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject

private fun createWave1TestRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue? = { _, _, _ -> null }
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
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val njsWave1DomAndPluginSpiSuite: JestSuiteNode = jestSuite("NjsWave1DomAndPluginSpiTest") {

    it("covers defaultView, HTMLUnknownElement, typed HTML5 elements, HTMLElement attributes, createEvent, and GlobalEventHandlers", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave1TestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <link id="lnk" rel="stylesheet preload" href="https://wave1.test/app.css" />
                </head>
                <body>
                  <a id="anc" href="https://wave1.test/next" rel="noopener noreferrer" ping="https://wave1.test/ping">Go</a>
                  <img id="picImg" src="data:image/png;base64,iVBORw0KGgo=" />
                  <picture id="pic"><source srcset="a.png" /><img src="b.png" /></picture>
                  <video id="vid"><track id="trk" kind="captions" src="subs.vtt" srclang="en" label="English" default /></video>
                  <time id="tm" datetime="2026-12-01">Dec 1</time>
                  <data id="dt" value="99">Ninety-Nine</data>
                  <details id="det">
                    <summary id="sum">More</summary>
                    <p id="detBody">Hidden details content</p>
                  </details>
                  <dialog id="dlg">Dialog body</dialog>
                  <form id="frm">
                    <fieldset id="fs" name="groupA">
                      <label id="lblOut" for="out">Total</label>
                      <input id="num" type="number" min="1" max="10" value="5" />
                      <output id="out" name="total" for="num">5</output>
                      <progress id="prog" value="30" max="100"></progress>
                      <meter id="mtr" min="0" max="100" low="20" high="80" optimum="50" value="40"></meter>
                    </fieldset>
                    <datalist id="dl">
                      <option value="alpha">Alpha</option>
                      <option value="beta">Beta</option>
                    </datalist>
                  </form>
                  <ol id="ol" reversed start="5" type="A">
                    <li>First</li>
                    <li>Second</li>
                  </ol>
                  <div id="trParent" translate="no">
                    <span id="trChild">Inherited no</span>
                  </div>
                  <div id="ceParent" contenteditable="true">
                    <span id="ceChild">Editable</span>
                    <span id="ceFalse" contenteditable="false">Locked</span>
                  </div>
                  <button id="akBtn" accesskey="k">Key</button>
                  <svg id="svgEl" width="20" height="20"></svg>
                  <script>
                    const defaultViewOk = document.defaultView === window &&
                      document.implementation.createHTMLDocument('X').defaultView === null;

                    const unk = document.createElement('customunknown');
                    const markEl = document.createElement('mark');
                    const unknownOk = (unk instanceof HTMLUnknownElement) && (unk instanceof HTMLElement) &&
                      !(markEl instanceof HTMLUnknownElement) && (markEl instanceof HTMLElement);

                    const pic = document.getElementById('pic');
                    const tm = document.getElementById('tm');
                    const dt = document.getElementById('dt');
                    const det = document.getElementById('det');
                    const sum = document.getElementById('sum');
                    const dlg = document.getElementById('dlg');
                    const fs = document.getElementById('fs');
                    const dl = document.getElementById('dl');
                    const out = document.getElementById('out');
                    const prog = document.getElementById('prog');
                    const mtr = document.getElementById('mtr');
                    const ol = document.getElementById('ol');
                    const anc = document.getElementById('anc');
                    const lnk = document.getElementById('lnk');

                    let toggleCount = 0;
                    det.ontoggle = () => { toggleCount++; };
                    const detBefore = det.open;
                    sum.click();
                    const detAfterClick = det.open;

                    let closeCount = 0;
                    dlg.onclose = () => { closeCount++; };
                    const dlgBefore = dlg.open;
                    dlg.showModal();
                    const dlgShown = dlg.open;
                    dlg.close('accepted');
                    const dlgClosed = !dlg.open && dlg.returnValue === 'accepted' && closeCount === 1;

                    out.value = '42';
                    const outOk = (out instanceof HTMLOutputElement) &&
                      out.type === 'output' &&
                      out.name === 'total' &&
                      out.defaultValue === '5' &&
                      out.value === '42' &&
                      out.htmlFor.contains('num') &&
                      out.form === document.getElementById('frm') &&
                      out.labels.length === 1;
                    document.getElementById('frm').reset();
                    const outResetOk = out.value === '5';

                    const elementsOk = (pic instanceof HTMLPictureElement) &&
                      (tm instanceof HTMLTimeElement) && tm.dateTime === '2026-12-01' &&
                      (dt instanceof HTMLDataElement) && dt.value === '99' &&
                      (det instanceof HTMLDetailsElement) && !detBefore && detAfterClick && toggleCount === 1 &&
                      (dlg instanceof HTMLDialogElement) && !dlgBefore && dlgShown && dlgClosed &&
                      (fs instanceof HTMLFieldSetElement) && fs.type === 'fieldset' && fs.name === 'groupA' &&
                      fs.elements.length >= 2 &&
                      (dl instanceof HTMLDataListElement) && dl.options.length === 2 &&
                      (prog instanceof HTMLProgressElement) && prog.value === 30 && prog.max === 100 && prog.position === 0.3 &&
                      (mtr instanceof HTMLMeterElement) && mtr.value === 40 && mtr.min === 0 && mtr.max === 100 &&
                      mtr.low === 20 && mtr.high === 80 && mtr.optimum === 50 &&
                      (ol instanceof HTMLOListElement) && ol.reversed === true && ol.start === 5 && ol.type === 'A' &&
                      anc.ping === 'https://wave1.test/ping' && anc.relList.contains('noopener') &&
                      lnk.relList.contains('stylesheet') && lnk.relList.supports('preload') && !lnk.relList.supports('invalid-rel');

                    const trChild = document.getElementById('trChild');
                    const ceParent = document.getElementById('ceParent');
                    const ceChild = document.getElementById('ceChild');
                    const ceFalse = document.getElementById('ceFalse');
                    const akBtn = document.getElementById('akBtn');
                    const picImg = document.getElementById('picImg');
                    const attrsOk = trChild.translate === false &&
                      akBtn.accessKey === 'k' && akBtn.accessKeyLabel.endsWith('K') &&
                      ceChild.spellcheck === true &&
                      picImg.draggable === true && anc.draggable === true && trChild.draggable === false &&
                      ceParent.contentEditable === 'true' && ceParent.isContentEditable === true &&
                      ceChild.isContentEditable === true && ceFalse.isContentEditable === false;

                    document.designMode = 'on';
                    const designModeOk = document.designMode === 'on' && trChild.isContentEditable === true;
                    document.designMode = 'off';

                    // document.createEvent
                    const ev = document.createEvent('Event');
                    ev.initEvent('ping', true, true);
                    const cev = document.createEvent('CustomEvent');
                    cev.initCustomEvent('cping', true, false, 123);
                    const mev = document.createEvent('MouseEvent');
                    mev.initMouseEvent('click', true, true, window, 1, 10, 20, 30, 40, false, true, false, false, 0, null);
                    const kev = document.createEvent('KeyboardEvent');
                    kev.initKeyEvent('keydown', true, true, window, true, false, false, false, 65, 0);
                    const createEventOk = ev.type === 'ping' && cev.detail === 123 &&
                      mev.clientX === 30 && mev.altKey === true &&
                      kev.ctrlKey === true && kev.keyCode === 65;

                    // GlobalEventHandlers & inline on* compilation
                    const svgEl = document.getElementById('svgEl');
                    const handlerCheck = ('onclick' in HTMLElement.prototype) &&
                      ('ontoggle' in HTMLElement.prototype) &&
                      ('onclose' in HTMLElement.prototype) &&
                      ('oninput' in window) &&
                      ('onclick' in svgEl) &&
                      unk.onclick === null;

                    unk.setAttribute('onerror', '');
                    const onerrorEmptyOk = typeof unk.onerror === 'function';

                    window.__inlineHits = 0;
                    unk.setAttribute('onclick', 'window.__inlineHits += 1;');
                    unk.click();
                    const inlineClickOk = typeof unk.onclick === 'function' && window.__inlineHits === 1;

                    window.__wave1Res = [
                      defaultViewOk, unknownOk, elementsOk, outOk, outResetOk,
                      attrsOk, designModeOk, createEventOk, handlerCheck, onerrorEmptyOk, inlineClickOk
                    ].join('|');
                  </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://wave1.test/index.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__wave1Res").second).toEqual(
                List(11) { "true" }.joinToString("|")
            )
        } finally {
            runtime.dispose()
        }
    }

    it("applies UA CSS rules for mark, rp, ruby, rt, dialog, details and compiled selectors :in-range, :out-of-range, :read-write, :read-only", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave1TestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    input:in-range { color: rgb(0, 128, 0); }
                    input:out-of-range { color: rgb(255, 0, 0); }
                    .rw-check:read-write { background-color: rgb(200, 250, 200); }
                    .rw-check:read-only { background-color: rgb(230, 230, 230); }
                  </style>
                </head>
                <body>
                  <p><mark id="mk">Highlight</mark> <ruby id="rb">漢<rp id="rpL">(</rp><rt id="rtT">かん</rt><rp id="rpR">)</rp></ruby></p>
                  <dialog id="dlgClosed">Closed</dialog>
                  <dialog id="dlgOpen" open>Open</dialog>
                  <details id="detClosed">
                    <summary id="detSum">Summary</summary>
                    <div id="detChild">Details body</div>
                  </details>
                  <details id="detOpen" open>
                    <summary id="detSumOpen">Summary Open</summary>
                    <div id="detChildOpen">Open details body</div>
                  </details>
                  <input id="inOk" type="number" min="1" max="10" value="5" />
                  <input id="inBad" type="number" min="1" max="10" value="25" />
                  <input id="inpRw" class="rw-check" type="text" value="abc" />
                  <input id="inpRo" class="rw-check" type="text" readonly value="abc" />
                  <div id="divRo" class="rw-check">RO</div>
                  <div id="divRw" class="rw-check" contenteditable="true">RW</div>
                  <script>
                    const mk = getComputedStyle(document.getElementById('mk'));
                    const rp = getComputedStyle(document.getElementById('rpL'));
                    const rb = getComputedStyle(document.getElementById('rb'));
                    const rt = getComputedStyle(document.getElementById('rtT'));
                    const dlgClosed = getComputedStyle(document.getElementById('dlgClosed'));
                    const dlgOpen = getComputedStyle(document.getElementById('dlgOpen'));
                    const detSum = getComputedStyle(document.getElementById('detSum'));
                    const detChild = getComputedStyle(document.getElementById('detChild'));
                    const detChildOpen = getComputedStyle(document.getElementById('detChildOpen'));

                    const uaOk = mk.backgroundColor === 'rgb(255, 255, 0)' &&
                      mk.color === 'rgb(0, 0, 0)' &&
                      rp.display === 'none' &&
                      rb.display === 'inline' &&
                      rt.fontSize === '8px' &&
                      dlgClosed.display === 'none' &&
                      dlgOpen.display === 'block' &&
                      detSum.display === 'block' &&
                      detChild.display === 'none' &&
                      detChildOpen.display === 'block';

                    const inOk = getComputedStyle(document.getElementById('inOk'));
                    const inBad = getComputedStyle(document.getElementById('inBad'));
                    const inpRw = getComputedStyle(document.getElementById('inpRw'));
                    const inpRo = getComputedStyle(document.getElementById('inpRo'));
                    const divRo = getComputedStyle(document.getElementById('divRo'));
                    const divRw = getComputedStyle(document.getElementById('divRw'));

                    const pseudoOk = inOk.color === 'rgb(0, 128, 0)' &&
                      inBad.color === 'rgb(255, 0, 0)' &&
                      inpRw.backgroundColor === 'rgb(200, 250, 200)' &&
                      inpRo.backgroundColor === 'rgb(230, 230, 230)' &&
                      divRo.backgroundColor === 'rgb(230, 230, 230)' &&
                      divRw.backgroundColor === 'rgb(200, 250, 200)';

                    window.__uaAndPseudoOk = uaOk + '|' + pseudoOk;
                  </script>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://wave1-css.test/")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__uaAndPseudoOk").second).toEqual("true|true")
        } finally {
            runtime.dispose()
        }
    }

    it("registers WebViewFeaturePlugin idempotently, installs worker APIs, handles host requests, and dispatches events", timeoutMs = 30_000L) {
        val pluginId = "test.wave1.echo"
        var installCount = 0
        var receivedHostEvent: Pair<String, String?>? = null
        val testPlugin = object : WebViewFeaturePlugin {
            override val pluginId: String = pluginId

            override fun installWorkerApis(context: WebViewWorkerPluginContext) {
                installCount++
                context.addHostEventListener(pluginId) { eventName, payload ->
                    receivedHostEvent = eventName to payload?.asString()
                    context.dispatchWindowEvent("pluginping") { evt ->
                        evt.set("detail", context.jsGlobal.wrap(payload?.asString().orEmpty()))
                    }
                }
                val fn = object : AbstractFunction(context.jsGlobal) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        val msg = params.getOrNull(0)?.toString().orEmpty()
                        val reply = context.sendHostPluginRequest(
                            pluginId = pluginId,
                            command = "echo",
                            payload = BinaryValue.ofString(msg)
                        )
                        return context.jsGlobal.wrap(reply?.asString().orEmpty())
                    }
                    override fun name(): String = "__wave1Echo"
                }
                context.jsGlobal.setHidden("__wave1Echo", fn)
            }

            override fun handleHostPluginRequest(
                requestId: String,
                payload: BinaryValue?,
                context: WebViewHostPluginContext
            ): BinaryValue? {
                return if (requestId == "echo") {
                    BinaryValue.ofString("host:${context.webViewId}:${payload?.asString().orEmpty()}")
                } else {
                    null
                }
            }
        }

        WebViewFeaturePluginRegistry.unregister(pluginId)
        try {
            WebViewFeaturePluginRegistry.register(testPlugin)
            WebViewFeaturePluginRegistry.register(testPlugin)
            expect(WebViewFeaturePluginRegistry.find(pluginId)).toBe(testPlugin)
            expect(WebViewFeaturePluginRegistry.all().count { it.pluginId == pluginId }).toBe(1)

            val hostCtx = WebViewHostPluginContext(
                webViewId = "wv-test-1",
                config = WebViewConfig(),
                workerEventEmitter = { _, _, _ -> true }
            )
            val jsErrors = ArrayList<String>()
            val runtime = createWave1TestRuntime(
                jsErrors = jsErrors,
                onHostPluginRequest = { reqPluginId, command, payload ->
                    WebViewFeaturePluginRegistry.find(reqPluginId)
                        ?.handleHostPluginRequest(command, payload, hostCtx)
                }
            )
            try {
                expect(installCount).toBe(1)
                val echoRes = runtime.evaluateJavaScript("window.__wave1Echo('hello')").second
                expect(echoRes).toEqual("host:wv-test-1:hello")

                runtime.evaluateJavaScript(
                    "window.__gotEvt = ''; window.addEventListener('pluginping', function(e) { window.__gotEvt = e.detail; });"
                )
                runtime.dispatchWorkerPluginEvent(pluginId, "notify", BinaryValue.ofString("wave1-evt"))
                expect(receivedHostEvent).toEqual("notify" to "wave1-evt")
                expect(runtime.evaluateJavaScript("window.__gotEvt").second).toEqual("wave1-evt")

                // evalAsync via WebViewWorkerPluginContext
                runtime.pluginContext.evalAsync("window.__asyncRan = 'yes';")
                runtime.stepPeriodicTick(5f)
                expect(runtime.evaluateJavaScript("window.__asyncRan").second).toEqual("yes")
                expect(jsErrors).toEqual(emptyList<String>())
            } finally {
                runtime.dispose()
            }
        } finally {
            WebViewFeaturePluginRegistry.unregister(pluginId)
        }
    }
}
