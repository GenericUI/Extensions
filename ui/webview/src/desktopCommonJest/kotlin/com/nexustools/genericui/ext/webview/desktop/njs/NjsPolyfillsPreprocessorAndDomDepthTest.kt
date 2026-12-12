package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createNjsPolyfillRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsPolyfillsPreprocessorAndDomDepthSuite: JestSuiteNode = jestSuite("NjsPolyfillsPreprocessorAndDomDepthTest") {

    it("coversDataViewTypedArraysPromisesMapSetProxyReflectAndUriPolyfills", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createNjsPolyfillRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://polyfills.test/")
            runtime.evaluateJavaScript(
                """
                (function() {
                  var r = {};
                  var ab = new ArrayBuffer(16);
                  var dv = new DataView(ab, 2, 12);
                  dv.setUint8(0, 250);
                  dv.setInt8(1, -5);
                  dv.setUint16(2, 0x1234, false);
                  dv.setUint16(4, 0xABCD, true);
                  dv.setInt16(2, -1234, true);
                  dv.setUint32(4, 0x12345678, false);
                  dv.setInt32(4, -99999, true);
                  dv.setFloat32(4, 1.5, true);
                  dv.setFloat64(4, 3.25, false);

                  r.u8 = dv.getUint8(0);
                  r.i8 = dv.getInt8(1);
                  r.i16 = dv.getInt16(2, true);
                  r.u16 = dv.getUint16(2, true);
                  r.f64 = dv.getFloat64(4, false);
                  dv.setFloat32(4, 2.5, false);
                  r.f32 = dv.getFloat32(4, false);
                  dv.setInt32(4, 424242, false);
                  r.i32 = dv.getInt32(4, false);
                  r.u32 = dv.getUint32(4, false);
                  r.dvOffset = dv.byteOffset;
                  r.dvLen = dv.byteLength;
                  r.isViewDv = ArrayBuffer.isView(dv);
                  r.isViewObj = ArrayBuffer.isView({});

                  var dvErrs = 0;
                  try { new ArrayBuffer(-1); } catch (e) { dvErrs++; }
                  try { new DataView({}, 0); } catch (e) { dvErrs++; }
                  try { new DataView(ab, 99); } catch (e) { dvErrs++; }
                  try { new DataView(ab, 2, 99); } catch (e) { dvErrs++; }
                  try { dv.getUint8(99); } catch (e) { dvErrs++; }
                  try { dv.setUint8(-1, 0); } catch (e) { dvErrs++; }
                  r.dvErrs = dvErrs;

                  var sab = new SharedArrayBuffer(8);
                  var i8 = new Int8Array(ab, 0, 4);
                  var u16 = new Uint16Array(sab, 0, 4);
                  var i16 = new Int16Array({ length: 2, 0: -10, 1: 20 });
                  var u32 = new Uint32Array(2);
                  var i32 = new Int32Array([1, -2]);
                  var f32 = new Float32Array([1.25, 2.5]);
                  var f64 = Float64Array.from([2, 4], function(v) { return v * 1.5; });
                  var uc = new Uint8ClampedArray([0, 255]);
                  var iterSrc = {};
                  iterSrc[Symbol.iterator] = function() {
                    var idx = 0;
                    return { next: function() { return idx < 2 ? { value: ++idx * 3, done: false } : { done: true }; } };
                  };
                  var fromIter = Int32Array.from(iterSrc);
                  var iterSum = 0;
                  for (var item of f64) iterSum += item;
                  r.typedOk = (i8.length === 4 && u16.length === 4 && i16[0] === -10 && u32.length === 2 &&
                    i32[1] === -2 && f32[0] === 1.25 && f64[1] === 6 && uc[1] === 255 &&
                    fromIter[0] === 3 && fromIter[1] === 6 && iterSum === 9);

                  // Map & Set full methods
                  var m = new Map([['a', 1], ['b', 2]]);
                  m.set(-0, 99);
                  var mKeys = [];
                  for (var mk of m.keys()) mKeys.push(mk);
                  var mVals = [];
                  for (var mv of m.values()) mVals.push(mv);
                  var mForEachCount = 0;
                  m.forEach(function() { mForEachCount++; });
                  r.mapOk = (m.get(0) === 99 && m.has('a') && m.delete('b') && mKeys.length === 3 && mVals.length === 3 && mForEachCount === 3);
                  m.clear();
                  r.mapCleared = (m.size === 0);

                  var s = new Set([10, 20, -0]);
                  s.add(30);
                  var sSum = 0;
                  s.forEach(function(v) { sSum += v; });
                  r.setOk = (s.has(0) && s.delete(20) && sSum === 60 && Array.from(s.entries()).length === 3);
                  s.clear();

                  // Proxy & Reflect
                  var target = { x: 1 };
                  var p = new Proxy(target, {
                    get: function(t, k) { return k === 'y' ? 42 : Reflect.get(t, k); },
                    set: function(t, k, v) { return Reflect.set(t, k, v * 2); },
                    has: function(t, k) { return k === 'secret' || Reflect.has(t, k); },
                    deleteProperty: function(t, k) { return Reflect.deleteProperty(t, k); }
                  });
                  p.z = 5;
                  var delOk = Reflect.deleteProperty(p, 'z');
                  r.proxyOk = (p.y === 42 && Reflect.get(target, 'z') === undefined && ('secret' in p) && delOk && !('z' in target));

                  // URI helpers
                  r.uriOk = (
                    decodeURIComponent(encodeURIComponent('a b+c?')) === 'a b+c?' &&
                    decodeURI(encodeURI('https://a.test/x y')) === 'https://a.test/x y'
                  );

                  // Promise.allSettled
                  r.settledDone = false;
                  Promise.allSettled([Promise.resolve('ok'), Promise.reject('no'), 7]).then(function(list) {
                    r.settledLen = list.length;
                    r.settled0 = list[0].status + ':' + list[0].value;
                    r.settled1 = list[1].status + ':' + list[1].reason;
                    r.settled2 = list[2].status + ':' + list[2].value;
                    Promise.allSettled([]).then(function(emptyList) {
                      r.emptySettled = emptyList.length;
                      r.settledDone = true;
                    });
                  });
                  window.__pr = r;
                })();
                """.trimIndent()
            )
            for (i in 0 until 20) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("window.__pr.settledDone").second == "true") break
            }
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__pr.u8").second).toBe("250")
            expect(runtime.evaluateJavaScript("window.__pr.i8").second).toBe("-5")
            expect(runtime.evaluateJavaScript("window.__pr.i16").second).toBe("-1234")
            expect(runtime.evaluateJavaScript("window.__pr.f64").second).toBe("3.25")
            expect(runtime.evaluateJavaScript("window.__pr.f32").second).toBe("2.5")
            expect(runtime.evaluateJavaScript("window.__pr.i32").second).toBe("424242")
            expect(runtime.evaluateJavaScript("window.__pr.isViewDv").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.isViewObj").second).toBe("false")
            expect(runtime.evaluateJavaScript("window.__pr.dvErrs").second).toBe("6")
            expect(runtime.evaluateJavaScript("window.__pr.typedOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.mapOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.mapCleared").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.setOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.proxyOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.uriOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.settledDone").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__pr.settled0").second).toBe("fulfilled:ok")
            expect(runtime.evaluateJavaScript("window.__pr.settled1").second).toBe("rejected:no")
            expect(runtime.evaluateJavaScript("window.__pr.settled2").second).toBe("fulfilled:7")
            expect(runtime.evaluateJavaScript("window.__pr.emptySettled").second).toBe("0")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversEs6PreprocessorClassesSuperArrowsAsyncGeneratorsAndDomNodeRegistryApis", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createNjsPolyfillRuntime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <base id="b1" href="https://domreg.test/sub/page.html" target="_blank"/>
                  <style id="st1">.x { color: red; }</style>
                  <link id="lnk1" rel="preload stylesheet" href="app.css" as="style" type="text/css" media="screen" hreflang="en" crossorigin="anonymous" integrity="sha256-abc"/>
                  <script id="sc1" type="text/javascript" charset="utf-8" crossorigin="anonymous" integrity="sha256-xyz" referrerpolicy="no-referrer"></script>
                </head>
                <body>
                  <div id="host"><span slot="s1" id="slotted">hi</span></div>
                  <div id="attrEl" data-a="1" data-b="2">hello world</div>
                </body>
                </html>
                """.trimIndent(),
                "https://domreg.test/"
            )
            runtime.evaluateJavaScript(
                """
                (function() {
                  // ES6 Preprocessor: derived class, super.method, super['comp'], super.prop, bare return in ctor
                  class BaseBox {
                    constructor(v) { this.baseVal = v; }
                    compute(n) { return this.baseVal + n; }
                    ['dynCompute'](n) { return n * 3; }
                  }
                  class SubBox extends BaseBox {
                    constructor(v, early) {
                      super(v);
                      this.extra = 5;
                      if (early) return;
                      this.extra = 9;
                    }
                    compute(n) { return super.compute(n) + super['dynCompute'](2); }
                  }
                  var sb1 = new SubBox(10, true);
                  var sb2 = new SubBox(10, false);

                  // Arrow with destructuring, defaults, and rest + function* with defaults
                  var arrowCalc = (a = 2, { x, y = 4 }, [z], ...rest) => a + x + y + z + rest.length;
                  var arrowRes = arrowCalc(undefined, { x: 3 }, [5], 'a', 'b');

                  function* genWithDefaults(start = 1, { step = 2 } = {}) {
                    yield start;
                    yield start + step;
                  }
                  var g = genWithDefaults(10, { step: 5 });
                  var g1 = g.next().value;
                  var g2 = g.next().value;

                  // Async functions, arrow async, object method async
                  async function asyncNamed(v) { return await Promise.resolve(v + 1); }
                  var asyncArrow = async v => await Promise.resolve(v + 2);
                  var objKey = 'dynAsync';
                  var asyncObj = {
                    async m(v) { return await Promise.resolve(v + 3); },
                    async [objKey](v) { return await Promise.resolve(v + 4); }
                  };

                  // NjsDomNodeRegistry: attributes NamedNodeMap, <slot>, <script>, <link>, <base>, <style>, Text.splitText, designMode
                  var attrEl = document.getElementById('attrEl');
                  var attrNames = [];
                  for (var at of attrEl.attributes) attrNames.push(at.name + '=' + at.value);
                  var namedA = attrEl.attributes.getNamedItem('data-a');
                  var removedB = attrEl.attributes.removeNamedItem('data-b');
                  var item0 = attrEl.attributes.item(0);

                  var txt = attrEl.firstChild;
                  var rightTxt = txt.splitText(5);
                  txt.data = 'HELLO';

                  var host = document.getElementById('host');
                  var sr = host.attachShadow({ mode: 'open', delegatesFocus: true });
                  sr.innerHTML = '<slot name="s1"></slot>';
                  var slotEl = sr.querySelector('slot');
                  var assignedN = slotEl.assignedNodes({ flatten: true });
                  var assignedE = slotEl.assignedElements({ flatten: true });

                  var b1 = document.getElementById('b1');
                  var lnk1 = document.getElementById('lnk1');
                  var sc1 = document.getElementById('sc1');
                  var st1 = document.getElementById('st1');
                  sc1.async = true;
                  sc1.defer = true;
                  sc1.noModule = true;
                  sc1.text = '/*noop*/';
                  lnk1.disabled = false;
                  document.designMode = 'on';

                  // Event capture, stopImmediatePropagation, stopPropagation, once, CustomEvent
                  var evLog = [];
                  var child = document.createElement('div');
                  attrEl.appendChild(child);
                  attrEl.addEventListener('ping', function() { evLog.push('cap'); }, true);
                  child.addEventListener('ping', function(e) { evLog.push('c1:' + e.detail); e.stopImmediatePropagation(); });
                  child.addEventListener('ping', function() { evLog.push('c2'); });
                  child.dispatchEvent(new CustomEvent('ping', { bubbles: true, cancelable: true, detail: 77 }));

                  var res = {
                    subOk: (sb1.extra === 5 && sb2.extra === 9 && sb2.compute(4) === 20),
                    arrowOk: (arrowRes === 16 && g1 === 10 && g2 === 15),
                    domOk: (attrNames.length >= 2 && namedA.value === '1' && removedB.value === '2' && item0 !== null &&
                      txt.data === 'HELLO' && rightTxt.length === 6 &&
                      sr.mode === 'open' && sr.delegatesFocus === true && sr.host === host &&
                      assignedN.length === 1 && assignedE.length === 1 &&
                      b1.target === '_blank' && lnk1.relList.contains('preload') && sc1.noModule === true &&
                      st1.sheet !== null && document.designMode === 'on' && document.defaultView === window),
                    evOk: (evLog.join(',') === 'cap,c1:77'),
                    asyncSum: 0,
                    asyncDone: false
                  };
                  Promise.all([asyncNamed(1), asyncArrow(1), asyncObj.m(1), asyncObj.dynAsync(1)]).then(function(vals) {
                    res.asyncSum = vals[0] + vals[1] + vals[2] + vals[3];
                    res.asyncDone = true;
                  });
                  window.__es6r = res;
                })();
                """.trimIndent()
            )
            for (i in 0 until 20) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("window.__es6r.asyncDone").second == "true") break
            }
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__es6r.subOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__es6r.arrowOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__es6r.domOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__es6r.evOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__es6r.asyncDone").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__es6r.asyncSum").second).toBe("14")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}
