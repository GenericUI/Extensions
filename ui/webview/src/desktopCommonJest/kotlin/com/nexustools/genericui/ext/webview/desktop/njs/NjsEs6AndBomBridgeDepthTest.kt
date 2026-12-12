package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun createDepthRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    userAgentOverride: String? = null,
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList(),
    navRequests: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = userAgentOverride,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { url, _, _ -> navRequests.add(url) },
        onWebMessageToHost = { },
        onHostBridgeCall = { name, payload -> "$name:$payload" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val njsEs6AndBomBridgeDepthSuite: JestSuiteNode = jestSuite("NjsEs6AndBomBridgeDepthTest") {

    it("preprocessorHandlesClassesPrivateFieldsAsyncAwaitDestructuringForOfAndOperators", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            // Verify preprocessor handles return-prefixed nullish coalescing at index 0
            val preReturn = NjsEs6Preprocessor.preprocess("return a ?? b;")
            expect(preReturn.startsWith("return ")).toBe(true)
            expect(preReturn.contains("??")).toBe(false)

            val preReturnIdent = NjsEs6Preprocessor.preprocess("return returnValue ?? 7;")
            expect(preReturnIdent.contains("returnValue")).toBe(true)

            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  // 1. Template literals (nested, escaped, multiline)
                  const who = 'NJS';
                  const tpl = `hello ${'$'}{who}-\`${'$'} -> ${'$'}{`[1+2=${'$'}{1 + 2}]`}`;
                  window.__tpl = tpl;

                  // 2. Classes, inheritance, super(), super.method(), getters/setters, static, #private fields
                  class Animal {
                    static kingdom = 'Animalia';
                    #tag = 'base';
                    constructor(name = 'unnamed') {
                      this.name = name;
                    }
                    speak() {
                      return this.name + ':' + this.#tag;
                    }
                    static describe() {
                      return Animal.kingdom;
                    }
                  }
                  class Dog extends Animal {
                    #barks = 0;
                    _mood = 'happy';
                    constructor(name, breed = 'mutt') {
                      super(name);
                      this.breed = breed;
                    }
                    get mood() { return this._mood; }
                    set mood(v) { this._mood = v; }
                    speak() {
                      this.#barks += 1;
                      return super.speak() + '/' + this.breed + '#' + this.#barks;
                    }
                  }
                  const dog = new Dog('Rex');
                  dog.mood = 'alert';
                  const Anon = class { val = 99; double() { return this.val * 2; } };

                  // 3. Default params & rest params
                  function sumWithBase(base = 10, ...nums) {
                    let s = base;
                    for (const n of nums) s += n;
                    return s;
                  }

                  // 4. Array & Object destructuring with defaults & rest
                  const [first, second = 20, ...tail] = [5];
                  const { a, b: renamed = 42 } = { a: 7 };

                  // 5. Optional chaining, nullish coalescing, logical assignment, regex literal safety
                  const cfg = { nested: { fn: (x) => x + 1 }, zero: 0, empty: '' };
                  const optHit = cfg?.nested?.fn?.(9);
                  const optMiss = cfg?.nope?.deep?.[0] ?? 'fallback';
                  const optBracket = cfg?.['zero'] ?? 99;
                  const rx = /abc\/def/i;
                  let logAssign = { a: 0, b: 1, c: null };
                  logAssign.a ||= 11;
                  logAssign.b &&= 22;
                  logAssign.c ??= 33;
                  function retNullish(v) {
                    return v ?? 'defaulted';
                  }

                  // 6. for..of over Set, Map.entries(), String, and custom iterator
                  const setSum = (() => {
                    let t = 0;
                    for (const v of new Set([2, 4, 6])) t += v;
                    return t;
                  })();
                  let strChars = '';
                  for (const ch of 'AB') strChars += ch + '-';

                  // 7. async function & async arrows + try/catch/finally + inline await
                  async function asyncPipeline(seed) {
                    const step1 = await Promise.resolve(seed + 1);
                    let step2 = 0;
                    step2 = await Promise.resolve(step1 * 2);
                    let finallyRan = false;
                    let caughtMsg = '';
                    try {
                      await Promise.reject('boom');
                    } catch (err) {
                      caughtMsg = String(err);
                    } finally {
                      finallyRan = true;
                    }
                    const add = (x, y) => x + y;
                    const inlineRes = add(await Promise.resolve(3), await Promise.resolve(4));
                    return await Promise.resolve(step2 + ':' + caughtMsg + ':' + finallyRan + ':' + inlineRes);
                  }
                  const asyncArrow = async x => x * 3;
                  const asyncArrowBlock = async (a, b = 5) => {
                    const v = await Promise.resolve(a + b);
                    return v;
                  };
                  window.__asyncDone = '';
                  asyncPipeline(4).then(res => {
                    return asyncArrow(5).then(ar1 => {
                      return asyncArrowBlock(10).then(ar2 => {
                        window.__asyncDone = res + '|' + ar1 + '|' + ar2;
                      });
                    });
                  });

                  window.__es6Report = {
                    dogSpeak: dog.speak(),
                    dogMood: dog.mood,
                    kingdom: Animal.describe(),
                    anon: new Anon().double(),
                    restSum: sumWithBase(undefined, 1, 2, 3),
                    destr: first + ':' + second + ':' + tail.length + ':' + a + ':' + renamed,
                    opt: optHit + '|' + optMiss + '|' + optBracket + '|' + rx.test('ABC/def'),
                    assign: logAssign.a + ',' + logAssign.b + ',' + logAssign.c + ',' + retNullish(undefined),
                    iter: setSum + '|' + strChars
                  };
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://es6.local/index.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__tpl").second).toEqual("hello NJS-`$ -> [1+2=3]")
            expect(runtime.evaluateJavaScript("window.__es6Report.dogSpeak").second).toEqual("Rex:base/mutt#1")
            expect(runtime.evaluateJavaScript("window.__es6Report.dogMood").second).toEqual("alert")
            expect(runtime.evaluateJavaScript("window.__es6Report.kingdom").second).toEqual("Animalia")
            expect(runtime.evaluateJavaScript("window.__es6Report.anon").second).toEqual("198")
            expect(runtime.evaluateJavaScript("window.__es6Report.restSum").second).toEqual("16")
            expect(runtime.evaluateJavaScript("window.__es6Report.destr").second).toEqual("5:20:0:7:42")
            expect(runtime.evaluateJavaScript("window.__es6Report.opt").second).toEqual("10|fallback|0|true")
            expect(runtime.evaluateJavaScript("window.__es6Report.assign").second).toEqual("11,22,33,defaulted")
            expect(runtime.evaluateJavaScript("window.__es6Report.iter").second).toEqual("12|A-B-")
            expect(runtime.evaluateJavaScript("window.__asyncDone").second).toEqual("10:boom:true:7|15|15")
        } finally {
            runtime.dispose()
        }
    }

    it("polyfillsCoverStdlibCollectionsProxyReflectDataViewTypedArraysAndStructuredClone", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            val script = """
                (function () {
                  // Errors & Symbol
                  const te = new TypeError('bad type');
                  const re = new RangeError('oob');
                  const se = new SyntaxError('syn');
                  const rfe = new ReferenceError('ref');
                  const ue = new URIError('uri');
                  const de = new DOMException('aborted', 'AbortError');
                  const sym = Symbol.for('shared.key');
                  const symMatch = (Symbol.keyFor(sym) === 'shared.key') && (Symbol.for('shared.key') === sym);

                  // String extensions
                  const s = '  hello world  ';
                  const strOk = 'abcdef'.startsWith('cd', 2) &&
                    'abcdef'.endsWith('de', 5) &&
                    'abcdef'.includes('bcd', 1) &&
                    'ha'.repeat(3) === 'hahaha' &&
                    '5'.padStart(3, '0') === '005' &&
                    '5'.padEnd(3, '_') === '5__' &&
                    s.trimStart() === 'hello world  ' &&
                    s.trimEnd() === '  hello world' &&
                    'abc'.charAt(1) === 'b' &&
                    'abc'.charCodeAt(0) === 97 &&
                    'abc'.codePointAt(2) === 99 &&
                    'ababa'.lastIndexOf('ba') === 3 &&
                    'a-b-a'.replaceAll('-', '+') === 'a+b+a' &&
                    'x'.concat('y', 'z') === 'xyz';

                  // Array extensions
                  const arr = [1, 2, 3, 2, 4];
                  const poppedShift = arr.shift();
                  const newLen = arr.unshift(9);
                  const spliced = arr.splice(1, 2, 8, 7);
                  const arrOk = poppedShift === 1 &&
                    newLen === 5 &&
                    spliced.join(',') === '2,3' &&
                    arr.join(',') === '9,8,7,2,4' &&
                    arr.includes(7) &&
                    arr.indexOf(8) === 1 &&
                    [1, 2, 1].lastIndexOf(1) === 2 &&
                    [1, 2, 3, 4].filter(v => v % 2 === 0).join(',') === '2,4' &&
                    [1, 2, 3].find(v => v > 1) === 2 &&
                    [1, 2, 3].findIndex(v => v > 1) === 1 &&
                    [1, 2, 3].some(v => v === 3) &&
                    [2, 4].every(v => v % 2 === 0) &&
                    [1, 2, 3].reduce((a, b) => a + b, 10) === 16 &&
                    [1, 2].concat([3, 4], 5).join(',') === '1,2,3,4,5' &&
                    [1, 2, 3].reverse().join(',') === '3,2,1' &&
                    [1, [2, [3]]].flat(2).join(',') === '1,2,3' &&
                    Array.from(new Set([4, 5]), x => x * 2).join(',') === '8,10';

                  // Object, Number, Math, URI
                  const obj = Object.fromEntries([['k1', 1], ['k2', 2]]);
                  Object.defineProperties(obj, { k3: { value: 3, enumerable: true } });
                  Object.freeze(obj);
                  const objOk = Object.values(obj).length === 3 &&
                    Object.entries(obj).length === 3 &&
                    Object.hasOwn(obj, 'k1') &&
                    Object.is(NaN, NaN) &&
                    !Object.is(1, 2) &&
                    Number.isFinite(42) &&
                    Number.isNaN(NaN) &&
                    Number.isInteger(5.0) &&
                    Number.MAX_SAFE_INTEGER > 0 &&
                    Math.hypot(3, 4) === 5 &&
                    Math.trunc(-3.9) === -3 &&
                    Math.sign(-42) === -1 &&
                    decodeURIComponent(encodeURIComponent('a b&c=1')) === 'a b&c=1' &&
                    decodeURI(encodeURI('https://a.local/p q')) === 'https://a.local/p q';

                  // Map, Set, WeakMap, WeakSet
                  const m = new Map([['a', 1]]);
                  m.set('b', 2).set('a', 10);
                  const mDel = m.delete('b');
                  let mForEach = 0;
                  m.forEach((v) => { mForEach += v; });
                  const st = new Set([1, 2, 2]);
                  st.add(3);
                  st.delete(1);
                  const wmKey = {};
                  const wm = new WeakMap([[wmKey, 'secret']]);
                  const ws = new WeakSet([wmKey]);
                  const collOk = m.size === 1 && m.get('a') === 10 && m.has('a') && mDel && mForEach === 10 &&
                    st.size === 2 && st.has(3) && !st.has(1) &&
                    wm.get(wmKey) === 'secret' && wm.has(wmKey) && wm.delete(wmKey) && !wm.has(wmKey) &&
                    ws.has(wmKey) && ws.delete(wmKey) && !ws.has(wmKey);

                  // Reflect & Proxy + revocable
                  const target = { x: 10 };
                  Reflect.set(target, 'y', 20);
                  const fnTarget = function (n) { return n + 1; };
                  const p = new Proxy(target, {
                    get(t, k) { return k === 'x' ? 99 : Reflect.get(t, k); },
                    has(t, k) { return k === 'virtual' || Reflect.has(t, k); },
                    deleteProperty(t, k) { return Reflect.deleteProperty(t, k); }
                  });
                  const fnProxy = new Proxy(fnTarget, {
                    apply(t, thisArg, args) { return Reflect.apply(t, thisArg, args) * 10; }
                  });
                  const rev = Proxy.revocable({ ok: 1 }, {});
                  rev.revoke();
                  let revokedThrew = false;
                  try { void rev.proxy.ok; } catch (e) { revokedThrew = true; }
                  const proxyOk = p.x === 99 && ('virtual' in p) && Reflect.ownKeys(target).length >= 2 &&
                    fnProxy(4) === 50 && revokedThrew;

                  // ArrayBuffer, DataView, TypedArrays
                  const ab = new ArrayBuffer(16);
                  const dv = new DataView(ab, 0, 16);
                  dv.setInt8(0, -5);
                  dv.setUint16(1, 0x1234, true);
                  dv.setInt32(4, -987654, false);
                  dv.setFloat32(8, 3.5, true);
                  dv.setFloat64(8, 12.25, false);
                  let dvOob = false;
                  try { dv.getUint32(14); } catch (e) { dvOob = true; }
                  const u8 = new Uint8Array([1, 2, 3, 4]);
                  const sub = u8.subarray(1, 3);
                  const f32 = Float32Array.from([1.5, 2.5]);
                  const i16 = new Int16Array(ab, 0, 2);
                  const dvOk = dv.getInt8(0) === -5 &&
                    dv.getUint16(1, true) === 0x1234 &&
                    dv.getInt32(4, false) === -987654 &&
                    dv.getFloat64(8, false) === 12.25 &&
                    dvOob &&
                    sub.length === 2 && sub[0] === 2 &&
                    u8.buffer.byteLength === 4 &&
                    f32.length === 2 && i16.length === 2;

                  // structuredClone + Promise.finally / race / allSettled + queueMicrotask
                  const orig = { a: 1, b: [2, 3], d: new Date(1000), u: new Uint8Array([9, 8]) };
                  const cloned = structuredClone(orig);
                  cloned.b.push(4);
                  cloned.u[0] = 0;
                  const cloneOk = orig.b.length === 2 && orig.u[0] === 9 && cloned.d.getTime() === 1000;

                  window.__promiseStats = '';
                  let finRan = false;
                  Promise.resolve('win')
                    .finally(() => { finRan = true; })
                    .then(() => Promise.race([Promise.resolve('first'), Promise.resolve('second')]))
                    .then(r => Promise.allSettled([Promise.resolve(r), Promise.reject('fail')]))
                    .then(all => {
                      window.__promiseStats = finRan + '|' + all[0].status + ':' + all[0].value + '|' + all[1].status + ':' + all[1].reason;
                    });
                  queueMicrotask(() => { window.__qmRan = true; });

                  return [
                    te.name + ':' + de.name,
                    symMatch, strOk, arrOk, objOk, collOk, proxyOk, dvOk, cloneOk
                  ].join('|');
                })();
            """.trimIndent()

            val evalRes = runtime.evaluateJavaScript(script)
            expect(jsErrors).toEqual(emptyList<String>())
            expect(evalRes.second).toEqual("TypeError:AbortError|true|true|true|true|true|true|true|true")
            expect(runtime.evaluateJavaScript("window.__qmRan").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__promiseStats").second).toEqual("true|fulfilled:first|rejected:fail")
        } finally {
            runtime.dispose()
        }
    }

    it("bomApisCoverTimersEncodingUrlHistoryStorageCryptoDomParserAbortAndObservers", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = "CustomAgent/2.0",
            jsErrors = jsErrors
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <div id="box" style="width: 120px; height: 80px;" data-state="init">hello</div>
                  <script>
                    // Timers + rAF
                    window.__timerLog = [];
                    const t1 = setTimeout((a, b) => window.__timerLog.push('to:' + a + b), 0, 'X', 'Y');
                    const tCancelled = setTimeout(() => window.__timerLog.push('bad'), 0);
                    clearTimeout(tCancelled);
                    let ivCount = 0;
                    const iv = setInterval(() => {
                      ivCount++;
                      window.__timerLog.push('iv:' + ivCount);
                      if (ivCount >= 1) clearInterval(iv);
                    }, 4);
                    const rafGood = requestAnimationFrame(ts => window.__timerLog.push('raf:' + (ts >= 0)));
                    const rafBad = requestAnimationFrame(() => window.__timerLog.push('rafBad'));
                    cancelAnimationFrame(rafBad);

                    // Base64 & TextEncoder / TextDecoder
                    const b64 = btoa('Hi!');
                    const decodedB64 = atob(b64);
                    let btoaErr = false;
                    try { btoa('\u2603'); } catch (e) { btoaErr = true; }
                    let atobErr = false;
                    try { atob('abc'); } catch (e) { atobErr = true; }
                    const enc = new TextEncoder();
                    const u8 = enc.encode('Hello');
                    const dst = new Uint8Array(3);
                    const encInto = enc.encodeInto('World', dst);
                    const decUtf8 = new TextDecoder().decode(new Uint8Array([0xEF, 0xBB, 0xBF, 0x41, 0x42]));
                    const decLatin = new TextDecoder('latin1').decode(new Uint8Array([0x41, 0xE9]));

                    // URL & URLSearchParams & Blob URL
                    const u = new URL('/path?a=1&b=2#sec', 'https://example.com:8443');
                    u.searchParams.append('b', '3');
                    u.searchParams.set('a', '9');
                    const urlStr = u.origin + '|' + u.hostname + '|' + u.port + '|' + u.pathname + '|' + u.searchParams.getAll('b').join(',') + '|' + u.hash;
                    const objUrl = URL.createObjectURL(new Blob(['abc'], { type: 'text/plain' }));
                    URL.revokeObjectURL(objUrl);

                    // History & Location hashchange + popstate
                    window.__events = [];
                    window.addEventListener('hashchange', () => window.__events.push('hash:' + location.hash));
                    window.addEventListener('popstate', e => window.__events.push('pop:' + (e.state && e.state.step)));
                    location.hash = 'part1';
                    history.pushState({ step: 1 }, '', '/step1');
                    history.pushState({ step: 2 }, '', '/step2');
                    history.replaceState({ step: 22 }, '', '/step2b');
                    history.back();

                    // Navigator, TrustedTypes, Screen, Performance, Scroll
                    const ttPolicy = trustedTypes.createPolicy('p1', {
                      createHTML: s => 'safe:' + s,
                      createScript: s => s,
                      createScriptURL: s => s
                    });
                    const th = ttPolicy.createHTML('<i>ok</i>');
                    const ttOk = trustedTypes.isHTML(th) &&
                      trustedTypes.getAttributeType('script', 'src') === 'TrustedScriptURL' &&
                      trustedTypes.getPropertyType('div', 'innerHTML') === 'TrustedHTML';
                    performance.mark('m1');
                    const meas = performance.measure('dur', 'm1');
                    window.scrollTo({ left: 10, top: 20 });

                    // localStorage & sessionStorage
                    localStorage.setItem('k1', 'v1');
                    localStorage.setItem('k2', 'v2');
                    localStorage.removeItem('k1');
                    sessionStorage.setItem('s1', 'sv1');
                    const storageOk = localStorage.length === 1 && localStorage.key(0) === 'k2' &&
                      localStorage.getItem('k2') === 'v2' && sessionStorage.getItem('s1') === 'sv1';

                    // Crypto, DOMParser, AbortController
                    const rnd = crypto.getRandomValues(new Uint32Array(4));
                    const uuid = crypto.randomUUID();
                    const parsedDoc = new DOMParser().parseFromString('<root><item id="x">val</item></root>', 'text/xml');
                    const ac = new AbortController();
                    let abortFired = false;
                    ac.signal.addEventListener('abort', () => { abortFired = true; });
                    ac.abort('stop');
                    const preAborted = AbortSignal.abort('done');

                    // MutationObserver, ResizeObserver, IntersectionObserver
                    window.__moRecords = [];
                    window.__roCount = 0;
                    window.__ioIntersecting = null;
                    const box = document.getElementById('box');
                    const mo = new MutationObserver(recs => {
                      for (const r of recs) window.__moRecords.push(r.type + ':' + (r.attributeName || '') + ':' + (r.oldValue || ''));
                    });
                    mo.observe(box, { attributes: true, attributeOldValue: true, attributeFilter: ['data-state'], childList: true, subtree: true });
                    box.setAttribute('data-state', 'updated');
                    box.appendChild(document.createElement('span'));

                    const ro = new ResizeObserver(entries => {
                      if (entries.length > 0 && entries[0].contentRect.width > 0) window.__roCount += entries.length;
                    });
                    ro.observe(box);
                    const io = new IntersectionObserver(entries => {
                      if (entries.length > 0) window.__ioIntersecting = entries[0].isIntersecting + ':' + (entries[0].intersectionRatio > 0);
                    });
                    io.observe(box);

                    // Worker
                    window.__workerReply = '';
                    const w = new Worker('data:text/javascript,self.onmessage = function(e) { self.postMessage("pong:" + e.data); };');
                    w.addEventListener('message', ev => {
                      window.__workerReply = ev.data;
                      w.terminate();
                    });
                    w.postMessage('ping');

                    window.__bomCheck = {
                      b64: b64 + '|' + decodedB64 + '|' + btoaErr + '|' + atobErr,
                      enc: u8.length + '|' + encInto.written + '|' + decUtf8 + '|' + decLatin.length,
                      urlStr: urlStr + '|' + objUrl.startsWith('blob:'),
                      ua: navigator.userAgent,
                      ttOk: ttOk,
                      perf: performance.now() >= 0 && meas.duration >= 0 && window.scrollY === 20,
                      storageOk: storageOk,
                      cryptoOk: rnd.length === 4 && uuid.length === 36 && uuid[14] === '4',
                      xmlOk: parsedDoc.getElementById('x').textContent,
                      abortOk: abortFired && ac.signal.aborted && preAborted.reason === 'done'
                    };
                  </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://bom.local/app")
            runBlocking { delay(20L) }
            runtime.stepPeriodicTick(20f)
            runBlocking { delay(15L) }
            runtime.stepPeriodicTick(20f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__bomCheck.b64").second).toEqual("SGkh|Hi!|true|true")
            expect(runtime.evaluateJavaScript("window.__bomCheck.enc").second).toEqual("5|3|AB|2")
            expect(runtime.evaluateJavaScript("window.__bomCheck.urlStr").second).toEqual("https://example.com:8443|example.com|8443|/path|2,3|#sec|true")
            expect(runtime.evaluateJavaScript("window.__bomCheck.ua").second).toEqual("CustomAgent/2.0")
            expect(runtime.evaluateJavaScript("window.__bomCheck.ttOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__bomCheck.perf").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__bomCheck.storageOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__bomCheck.cryptoOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__bomCheck.xmlOk").second).toEqual("val")
            expect(runtime.evaluateJavaScript("window.__bomCheck.abortOk").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__events.join(',')").second).toEqual("hash:#part1,pop:1")
            expect(runtime.evaluateJavaScript("window.__timerLog.join(',')").second?.contains("to:XY")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__timerLog.join(',')").second?.contains("raf:true")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__timerLog.join(',')").second?.contains("iv:1")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__timerLog.join(',')").second?.contains("bad")).toBe(false)
            expect(runtime.evaluateJavaScript("window.__moRecords.join('|')").second).toEqual("attributes:data-state:init|childList::")
            expect(runtime.evaluateJavaScript("window.__roCount > 0").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__ioIntersecting").second).toEqual("true:true")
            expect(runtime.evaluateJavaScript("window.__workerReply").second).toEqual("pong:ping")
            expect(runtime.canGoBack).toBe(true)
            expect(runtime.canGoForward).toBe(true)
            runtime.goBack()
            expect(runtime.canGoBack).toBe(false)
        } finally {
            runtime.dispose()
        }
    }

    it("customElementsLifecycleUpgradeWhenDefinedAndValidationErrorsWork", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <x-card id="pre" label="alpha"></x-card>
                  <div id="host"></div>
                  <script>
                    window.__ceLog = [];
                    window.__whenDefResolved = false;
                    customElements.whenDefined('x-card').then(ctor => {
                      window.__whenDefResolved = (ctor === XCard);
                    });

                    class XCard extends HTMLElement {
                      static observedAttributes = ['label'];
                      constructor() {
                        super();
                        window.__ceLog.push('ctor:' + this.getAttribute('label'));
                      }
                      connectedCallback() {
                        window.__ceLog.push('conn:' + this.getAttribute('label'));
                      }
                      disconnectedCallback() {
                        window.__ceLog.push('disc:' + this.getAttribute('label'));
                      }
                      attributeChangedCallback(name, oldVal, newVal) {
                        window.__ceLog.push('attr:' + name + ':' + oldVal + '->' + newVal);
                      }
                    }

                    customElements.define('x-card', XCard);
                    const preEl = document.getElementById('pre');
                    preEl.setAttribute('label', 'beta');

                    const dyn = new XCard();
                    dyn.setAttribute('label', 'gamma');
                    document.getElementById('host').appendChild(dyn);
                    dyn.remove();

                    // upgrade() on detached subtree
                    const frag = document.createDocumentFragment();
                    const late = document.createElement('x-late');
                    frag.appendChild(late);
                    class XLate extends HTMLElement {
                      constructor() { super(); window.__ceLog.push('lateCtor'); }
                    }
                    customElements.define('x-late', XLate);
                    customElements.upgrade(frag);

                    // Validation errors
                    let badNameErr = false;
                    try { customElements.define('invalidname', class extends HTMLElement {}); } catch (e) { badNameErr = true; }
                    let dupNameErr = false;
                    try { customElements.define('x-card', class extends HTMLElement {}); } catch (e) { dupNameErr = true; }
                    let whenDefBadReject = false;
                    customElements.whenDefined('font-face').catch(() => { whenDefBadReject = true; });

                    window.__ceMeta = (customElements.get('x-card') === XCard) + '|' + badNameErr + '|' + dupNameErr;
                    window.__whenDefBad = () => whenDefBadReject;
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://ce.local/index.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__whenDefResolved").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__whenDefBad()").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__ceMeta").second).toEqual("true|true|true")
            val log = runtime.evaluateJavaScript("window.__ceLog.join('|')").second.orEmpty()
            expect(log.contains("ctor:alpha")).toBe(true)
            expect(log.contains("attr:label:null->alpha")).toBe(true)
            expect(log.contains("conn:alpha")).toBe(true)
            expect(log.contains("attr:label:alpha->beta")).toBe(true)
            expect(log.contains("conn:gamma")).toBe(true)
            expect(log.contains("disc:gamma")).toBe(true)
            expect(log.contains("lateCtor")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("bomCapabilityFlagsRejectStorageAndWorkers", timeoutMs = 20_000L) {
        val runtime = createDepthRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_STORAGE to false,
                WebViewCapabilities.FEATURE_WORKERS to false
            )
        )
        try {
            runtime.loadHtml("<html><body></body></html>", "https://cap.local/")
            val res = runtime.evaluateJavaScript(
                """
                (function () {
                  var lsErr = false;
                  try { localStorage.setItem('a', '1'); } catch (e) { lsErr = true; }
                  var ssErr = false;
                  try { sessionStorage.getItem('a'); } catch (e) { ssErr = true; }
                  var wErr = false;
                  try { new Worker('data:text/javascript,1'); } catch (e) { wErr = true; }
                  return navigator.cookieEnabled + '|' + lsErr + '|' + ssErr + '|' + wErr;
                })();
                """.trimIndent()
            )
            expect(res.second).toEqual("false|true|true|true")
        } finally {
            runtime.dispose()
        }
    }

    it("preprocessorControlFlowBoundariesRegexSafetyAndEs6IteratorProtocol", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            val rxPre = NjsEs6Preprocessor.preprocess("var r = /a?.b??c/; var s = 1;")
            expect(rxPre.contains("/a?.b??c/")).toBe(true)

            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  // 1. Nullish coalescing and optional chaining after control flow headers & keywords
                  function testControlFlowOps(Q, C, F, f, O, m, V, q) {
                    if (Q && C) F ?? (F = f.length - 1);
                    if (V.length !== 0) if (O[m]) for (let P of V) { F += P; } else q?.(f, m, V);
                    return F;
                  }
                  const calledElse = [];
                  const cf1 = testControlFlowOps(true, true, null, [10, 20, 30], {}, 'k', [5], (a, b, c) => calledElse.push(b + ':' + c[0]));
                  const cf2 = testControlFlowOps(false, false, 1, [10], { k: true }, 'k', [4, 5], null);

                  // 2. Class expression after return keyword (must not emit 'var Name =')
                  function makeExprClass() {
                    return class NamedExpr { value() { return 88; } };
                  }
                  const exprClassVal = new (makeExprClass())().value();

                  // 3. Array, String, Map, Set ES6 Iterator protocol (Symbol.iterator & next())
                  const arrIt = [10, 20][Symbol.iterator]();
                  const aStep1 = arrIt.next();
                  const aStep2 = arrIt.next();
                  const aStep3 = arrIt.next();

                  const strIt = "hi"[Symbol.iterator]();
                  const sStep1 = strIt.next();
                  const sStep2 = strIt.next();
                  const sStep3 = strIt.next();

                  const m = new Map([["x", 1], ["y", 2]]);
                  const mIt = m.entries();
                  const mStep1 = mIt.next();
                  const mFrom = Object.fromEntries(new Map([["p", 7], ["q", 9]]));
                  const arrFromMap = Array.from(m.keys());

                  const st = new Set(["u", "v"]);
                  const stIt = st.values();
                  const stStep1 = stIt.next();

                  const bigOk = (123n + 7n === 130) && (BigInt("0x10") === 16);

                  window.__cfReport = [
                    cf1,
                    calledElse.join(','),
                    cf2,
                    exprClassVal,
                    aStep1.value + ':' + aStep1.done + ':' + aStep2.value + ':' + aStep3.done,
                    sStep1.value + ':' + sStep2.value + ':' + sStep3.done,
                    mStep1.value[0] + '=' + mStep1.value[1] + ':' + mStep1.done,
                    mFrom.p + '+' + mFrom.q + '|' + arrFromMap.join(','),
                    stStep1.value + ':' + stStep1.done,
                    bigOk
                  ].join('|');
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://cf-iter.local/index.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__cfReport").second).toEqual(
                "2|k:5|10|88|10:false:20:true|h:i:true|x=1:false|7+9|x,y|u:false|true"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("asyncMultiDeclaratorAndCommaSequenceAwaitEvaluateStrictlyLeftToRight", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  window.__asyncSeq = null;
                  async function runSeq() {
                    const wrap = v => v;
                    const p1 = Promise.resolve(5);
                    let q = wrap(await p1), F = () => Promise.resolve(q + 10), Q = wrap(await F());
                    let a = await Promise.resolve(3), uninit, b = await Promise.resolve(a * 4);
                    let x = 0, y = 0;
                    (x = await Promise.resolve(7), y = await Promise.resolve(x + 2));
                    return q + '|' + Q + '|' + a + '|' + b + '|' + (uninit === undefined) + '|' + x + '|' + y;
                  }
                  runSeq().then(res => { window.__asyncSeq = res; });
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://async-seq.local/index.html")
            runtime.stepPeriodicTick(16f)
            runBlocking { delay(20L) }
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__asyncSeq").second).toEqual("5|15|3|12|true|7|9")
        } finally {
            runtime.dispose()
        }
    }

    it("globalReadableStreamAndIndexedDbCompoundKeysAndCursorsWork", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  window.__streamAndIdb = null;
                  async function testAll() {
                    // 1. Global ReadableStream & Response.body instanceof ReadableStream
                    const manualStream = new ReadableStream({
                      start(ctrl) {
                        ctrl.enqueue("hello-");
                        ctrl.enqueue("world");
                        ctrl.close();
                      }
                    });
                    const reader = manualStream.getReader();
                    const r1 = await reader.read();
                    const r2 = await reader.read();
                    const r3 = await reader.read();
                    const resp = new Response("payload");
                    const isRs = (manualStream instanceof ReadableStream) && (resp.body instanceof ReadableStream);

                    // 2. IndexedDB with compound keyPath, index, IDBKeyRange.only, and cursor
                    const idbResult = await new Promise((resolve, reject) => {
                      const req = indexedDB.open("yt-it-response-store", 1);
                      req.onupgradeneeded = () => {
                        const db = req.result;
                        const store = db.createObjectStore("ResponseStore", { keyPath: ["key", "clientName"] });
                        store.createIndex("byClient", "clientName", { unique: false });
                      };
                      req.onerror = () => reject(req.error);
                      req.onsuccess = () => {
                        const db = req.result;
                        const tx = db.transaction(["ResponseStore"], "readwrite");
                        const st = tx.objectStore("ResponseStore");
                        st.put({ key: "k1", clientName: "WEB", payload: "alpha" });
                        st.put({ key: "k2", clientName: "WEB", payload: "beta" });
                        tx.oncomplete = () => {
                          const rtx = db.transaction(["ResponseStore"], "readonly");
                          const rst = rtx.objectStore("ResponseStore");
                          const gReq = rst.get(["k1", "WEB"]);
                          const aReq = rst.getAll(IDBKeyRange.bound(["k1", "WEB"], ["k2", "WEB"]));
                          const cReq = rst.index("byClient").openCursor(IDBKeyRange.only("WEB"));
                          const cursorPayloads = [];
                          cReq.onsuccess = () => {
                            const cur = cReq.result;
                            if (cur) {
                              cursorPayloads.push(cur.value.payload);
                              cur.continue();
                            } else {
                              resolve(
                                ("objectStoreNames" in IDBTransaction.prototype) + "|" +
                                (gReq.result && gReq.result.payload) + "|" +
                                (aReq.result ? aReq.result.length : -1) + "|" +
                                cursorPayloads.join(",")
                              );
                            }
                          };
                          cReq.onerror = () => reject(cReq.error);
                        };
                        tx.onerror = () => reject(tx.error);
                      };
                    });

                    window.__streamAndIdb = [isRs, r1.value + r2.value, r3.done, idbResult].join("::");
                  }
                  testAll().then(() => {}, e => { window.__streamAndIdb = "ERR:" + (e && e.message || e); });
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://idb-stream.local/index.html")
            for (i in 0 until 8) {
                runBlocking { delay(15L) }
                runtime.stepPeriodicTick(16f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__streamAndIdb").second)
                .toEqual("true::hello-world::true::true|alpha|2|alpha,beta")
        } finally {
            runtime.dispose()
        }
    }

    it("preprocessorHandlesRegexAndStringReceiversWithOptionalChainingAndNullishCoalescing", timeoutMs = 30_000L) {
        expect(NjsEs6Preprocessor.PREPROCESSOR_VERSION >= 30).toBe(true)
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                <script>
                  const ytOrigin = /https?:\/\/[^\/]+/.exec("https://www.youtube.com/watch?v=dQw4w9WgXcQ")?.[0] ?? "";
                  const rxFlags = /([a-z]+):(\d+)/gi.exec("foo:42")?.[2] ?? "0";
                  const rxParen = /[(]/.exec("(")?.[0] ?? "none";
                  const rxQuoted = /["]/.exec('"')?.[0] ?? "none";
                  const strOpt = "hello"?.toUpperCase?.() ?? "";
                  const strTrim = "  hi  ".trim()?.slice(0, 2) ?? "";
                  let la = 0;
                  la ||= (1 > 0 ? 7 : 9);
                  let lb = null;
                  lb ??= (undefined ?? 42);
                  let inc = 10;
                  const divRes = inc++ / 2;
                  const objRet = { return: 8 };
                  const retDiv = objRet.return / 2;
                  window.__rxReport = [
                    ytOrigin,
                    rxFlags,
                    rxParen,
                    rxQuoted,
                    strOpt,
                    strTrim,
                    la,
                    lb,
                    divRes,
                    retDiv
                  ].join("|");
                </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://yt-pre.local/index.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__rxReport").second)
                .toEqual("https://www.youtube.com|42|(|\"|HELLO|hi|7|42|5|4")
        } finally {
            runtime.dispose()
        }
    }

    it("esModuleLoaderYieldsCleanlyWhenBudgetExpiresAndResumesWithoutError", timeoutMs = 30_000L) {
        expect(WebViewWorkerRuntime.DEFAULT_PAGE_SCRIPT_BUDGET_MS).toEqual(120_000L)
        val jsErrors = ArrayList<String>()
        val runtime = createDepthRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                "<!DOCTYPE html><html><body><script type=\"module\" id=\"m\"></script></body></html>",
                "https://budget.local/index.html"
            )
            var fetchCount = 0
            val moduleFiles = mapOf(
                "https://budget.local/entry.js" to "import { a } from './depA.js'; import { b } from './depB.js'; window.__modOut = a + ':' + b;",
                "https://budget.local/depA.js" to "window.__depACount = (window.__depACount || 0) + 1; export const a = 'A';",
                "https://budget.local/depB.js" to "export const b = 'B';"
            )
            val modScheduler = NjsEventScheduler()
            val modGlobal = com.nexustools.njs.runtime.Global(runtime.runtimeCompiler).apply {
                initStandards()
                setHidden("window", this)
            }
            NjsEs6Polyfills.install(modGlobal, modScheduler)
            val loader = NjsEsModuleLoader(
                jsGlobal = modGlobal,
                scheduler = modScheduler,
                moduleFetcher = { url, _ ->
                    fetchCount++
                    val text = moduleFiles[url]
                    if (text != null) {
                        com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult(
                            url = url,
                            status = 200,
                            statusText = "OK",
                            mimeType = "application/javascript",
                            bytes = text.encodeToByteArray()
                        )
                    } else null
                }
            )
            val doc = runtime.engine.document
            val scriptEl = doc.createElement("script").apply {
                setAttribute("type", "module")
                setAttribute("src", "https://budget.local/entry.js")
            }
            var expired = false
            var threwBudget = false
            try {
                loader.executeModuleElement(scriptEl, "https://budget.local/index.html") {
                    // Expire right after depA.js has been fetched/evaluated, before depB.js
                    if (fetchCount >= 2) expired = true
                    expired
                }
            } catch (_: NjsEsModuleLoader.ModuleLoadBudgetExpiredException) {
                threwBudget = true
            }
            expect(threwBudget).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())

            // Second attempt with budget available should finish cleanly without re-running depA
            loader.executeModuleElement(scriptEl, "https://budget.local/index.html") { false }
            val outVal = loader.executeModuleSource("export const check = window.__modOut + '|' + window.__depACount;", "https://budget.local/check.js")
                .get("check").toString()
            expect(outVal).toEqual("A:B|1")
        } finally {
            runtime.dispose()
        }
    }
}
