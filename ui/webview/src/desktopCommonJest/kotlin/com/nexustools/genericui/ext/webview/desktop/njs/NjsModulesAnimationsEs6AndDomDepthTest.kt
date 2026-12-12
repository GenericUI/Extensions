package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createTarget4Runtime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_CANVAS2D to true),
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
val njsModulesAnimationsEs6AndDomDepthSuite: JestSuiteNode = jestSuite("NjsModulesAnimationsEs6AndDomDepthTest") {

    it("coversEsModuleLoaderCircularDepsReExportAliasesDefaultClassesDestructuringAndErrorPaths", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createTarget4Runtime(jsErrors)
        try {
            val modules = mapOf(
                "https://esm.test/vendor/pkg/index.mjs" to """
                    export default class Box {
                      constructor(v) { this.v = v; }
                      getVal() { return this.v * 2; }
                    }
                    export function tagFn() { return 'tagged'; }
                    export const [firstItem, secondItem] = [10, 20];
                    export const { nested: { val: deepVal = 7 }, ...restMeta } = { nested: { val: 42 }, extra: 'ok' };
                """.trimIndent(),
                "https://esm.test/sub/helper.mjs" to """
                    export const subVal = 99;
                    export function doubleIt(n) { return n * 2; }
                """.trimIndent(),
                "https://esm.test/reexport.mjs" to """
                    export * as helperNs from "./sub/helper.mjs";
                    export { subVal as renamedSub } from "./sub/helper.mjs";
                    const localSecret = 77;
                    export { localSecret as publicSecret };
                """.trimIndent(),
                "https://esm.test/circA.mjs" to """
                    import { getB } from "./circB.mjs";
                    export const aTag = "A";
                    export function fromA() { return "A->" + getB(); }
                """.trimIndent(),
                "https://esm.test/circB.mjs" to """
                    import * as modA from "./circA.mjs";
                    export function getB() { return "B(" + modA.aTag + ")"; }
                """.trimIndent(),
                "https://esm.test/side.mjs" to """
                    window.__sideEffectRan = (window.__sideEffectRan || 0) + 1;
                """.trimIndent(),
                "https://esm.test/entry.mjs" to """
                    import Box, * as boxNs from "pkg/index.mjs";
                    import "./side.mjs";
                    import { helperNs, renamedSub, publicSecret } from "./reexport.mjs";
                    import { fromA } from "./circA.mjs";

                    const b = new Box(15);
                    window.__esmOut = {
                      clsVal: b.getVal(),
                      tagStr: boxNs.tagFn(),
                      destArr: boxNs.firstItem + ':' + boxNs.secondItem,
                      destObj: boxNs.deepVal + ':' + boxNs.restMeta.extra,
                      reexp: helperNs.doubleIt(5) + ':' + renamedSub + ':' + publicSecret,
                      circ: fromA(),
                      side: window.__sideEffectRan,
                      metaResolved: import.meta.resolve("./sub/helper.mjs"),
                      nsTag: Object.prototype.toString.call(boxNs)
                    };
                """.trimIndent()
            )

            runtime.engine.resourceLoader.customFetcher = { url, _ ->
                val src = modules[url]
                if (src != null) WebResourceResult(url, 200, "OK", "application/javascript", bytes = src.encodeToByteArray())
                else WebResourceResult(url, 404, "Not Found", "text/plain")
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <script>
                    window.__esmErrs = [];
                    window.onerror = function(m, s) { window.__esmErrs.push(String(m) + '@' + String(s)); return true; };
                  </script>
                  <script type="importmap">
                    {
                      "imports": {
                        "pkg/": "/vendor/pkg/"
                      }
                    }
                  </script>
                  <script type="module" src="/entry.mjs"></script>
                  <script id="bad-mod" type="module" src="/missing-mod.mjs"></script>
                </head>
                <body></body>
                </html>
                """.trimIndent(),
                "https://esm.test/index.html"
            )

            runtime.evaluateJavaScript(
                """
                window.__dynErr = '';
                import('unmapped-bare').catch(function(e) { window.__dynErr = String(e); });
                """.trimIndent()
            )

            for (i in 0 until 8) runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__esmOut.clsVal").second).toBe("30")
            expect(runtime.evaluateJavaScript("window.__esmOut.tagStr").second).toBe("tagged")
            expect(runtime.evaluateJavaScript("window.__esmOut.destArr").second).toBe("10:20")
            expect(runtime.evaluateJavaScript("window.__esmOut.destObj").second).toBe("42:ok")
            expect(runtime.evaluateJavaScript("window.__esmOut.reexp").second).toBe("10:99:77")
            expect(runtime.evaluateJavaScript("window.__esmOut.circ").second).toBe("A->B(A)")
            expect(runtime.evaluateJavaScript("window.__esmOut.side").second).toBe("1")
            expect(runtime.evaluateJavaScript("window.__esmOut.metaResolved").second).toBe("https://esm.test/sub/helper.mjs")
            expect(runtime.evaluateJavaScript("window.__esmOut.nsTag").second).toBe("[object Module]")
            expect(runtime.evaluateJavaScript("window.__dynErr.length > 0").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__esmErrs.length > 0").second).toBe("true")

            // Test standalone NjsEsModuleLoader clearModuleCache, registerImportMap array/unicode JSON, and deadlineCheck budget expiration
            val ctx = runtime.pluginContext
            val standaloneLoader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    val src = modules[url]
                    if (src != null) WebResourceResult(url, 200, "OK", "application/javascript", bytes = src.encodeToByteArray())
                    else WebResourceResult(url, 404, "Not Found", "text/plain")
                }
            )
            standaloneLoader.registerImportMap("""{"imports":{"\u0061lias":"/sub/helper.mjs"}}""", "https://esm.test/index.html")
            expect(standaloneLoader.resolveModuleSpecifier("alias", "https://esm.test/index.html"))
                .toBe("https://esm.test/sub/helper.mjs")
            standaloneLoader.clearModuleCache()
            var threwBudget = false
            try {
                standaloneLoader.executeModuleSource("export const z = 1;", "https://esm.test/budget.mjs") { true }
            } catch (_: NjsEsModuleLoader.ModuleLoadBudgetExpiredException) {
                threwBudget = true
            }
            expect(threwBudget).toBe(true)
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversWebAnimationsEasingsColorsTransformsControlsCancelCommitAndTimeline", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createTarget4Runtime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="target" style="opacity: 0.2; color: rgb(0, 0, 0);">Anim</div>
                </body></html>
                """.trimIndent(),
                "https://waapi-depth.test/"
            )

            val ctx = runtime.pluginContext
            val waapi = NjsWebAnimationsBridge(ctx.jsGlobal, ctx.engine, ctx.scheduler, ctx.events).also {
                it.install()
                ctx.registry.documentTimelineProvider = { it.getDocumentTimeline() }
                ctx.registry.documentGetAnimationsHandler = { it.getDocumentAnimations() }
                ctx.registry.elementAnimateHandler = { el, kf, opts -> it.animateElement(el, kf, opts) }
            }

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__wa = {};
                  try { new AnimationTimeline(); window.__wa.illegalTl = false; }
                  catch (e) { window.__wa.illegalTl = (e.name === 'TypeError'); }

                  var tl = new DocumentTimeline({ originTime: 50 });
                  window.__wa.tlOk = (tl instanceof AnimationTimeline) && (typeof tl.currentTime === 'number') && (document.timeline.currentTime >= 0);

                  var el = document.getElementById('target');
                  // Property-indexed keyframes + transforms + colors + steps easing
                  var eff = new KeyframeEffect(
                    el,
                    {
                      color: ['#000000', '#ff0000'],
                      transform: ['translateX(0px) scale(1)', 'translateX(100px) scale(2)']
                    },
                    { duration: 400, delay: 100, iterations: 2, direction: 'alternate', fill: 'both', easing: 'steps(4, end)' }
                  );
                  eff.updateTiming({ endDelay: 50 });
                  var kfs = eff.getKeyframes();
                  var cTiming = eff.getComputedTiming();
                  window.__wa.effMeta = kfs.length + ':' + kfs[0].computedOffset + ':' + kfs[1].computedOffset + ':' + cTiming.activeDuration + ':' + cTiming.endTime;

                  var anim = new Animation(eff, document.timeline);
                  anim.id = 'hero';
                  window.__wa.idleState = anim.playState;
                  var eventsSeen = [];
                  anim.onfinish = function(ev) { eventsSeen.push('onfinish:' + ev.type); };
                  anim.addEventListener('cancel', function(ev) { eventsSeen.push('cancel:' + ev.type); });
                  anim.oncancel = function(ev) { eventsSeen.push('oncancel:' + ev.type); };

                  anim.play();
                  window.__wa.playState = anim.playState;
                  anim.currentTime = 200; // activeTime = 100ms = 25% of 400ms -> steps(4, end) = 0.25
                  window.__wa.mid25 = el.style.color + '|' + el.style.transform;

                  anim.pause();
                  var pausedState = anim.playState;
                  anim.updatePlaybackRate(2);
                  anim.reverse();
                  var revRate = anim.playbackRate;
                  anim.updatePlaybackRate(1);
                  anim.currentTime = 300;
                  anim.commitStyles();
                  var committedColor = el.style.color;

                  anim.finish();
                  window.__wa.afterFinish = pausedState + ':' + revRate + ':' + anim.playState + ':' + committedColor;

                  // Cancel another animation and verify style restoration + AbortError rejection
                  el.style.opacity = '0.2';
                  var anim2 = el.animate(
                    [{ opacity: 0 }, { opacity: 0.5 }, { opacity: 1 }],
                    { duration: 500, easing: 'cubic-bezier(0.25, 0.1, 0.25, 1.0)', fill: 'forwards' }
                  );
                  anim2.currentTime = 250;
                  var midOpacity = parseFloat(el.style.opacity);
                  window.__wa.cancelRejected = false;
                  anim2.finished.catch(function(err) { window.__wa.cancelRejected = (err && err.name === 'AbortError'); });
                  anim2.cancel();
                  window.__wa.afterCancel = (midOpacity > 0.75 && midOpacity < 0.85) + '->' + el.style.opacity + ':' + anim2.playState;

                  // Infinite animation finish() throws InvalidStateError
                  var infAnim = el.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 100, iterations: Infinity, easing: 'ease-in-out' });
                  try { infAnim.finish(); window.__wa.infErr = 'NONE'; }
                  catch (e) { window.__wa.infErr = e.name; }
                  window.__wa.events = eventsSeen;
                })();
                """.trimIndent()
            )
            expect(waapi.hasActiveAnimations()).toBe(true)
            waapi.stepAnimationsByDelta(50f)
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__wa.illegalTl").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__wa.tlOk").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__wa.effMeta").second).toBe("2:0:1:800:950")
            expect(runtime.evaluateJavaScript("window.__wa.idleState").second).toBe("idle")
            expect(runtime.evaluateJavaScript("window.__wa.playState").second).toBe("running")
            expect(runtime.evaluateJavaScript("window.__wa.mid25").second)
                .toBe("rgb(64, 0, 0)|translateX(25px) scale(1.25)")
            expect(runtime.evaluateJavaScript("window.__wa.afterFinish").second)
                .toBe("paused:-2:finished:rgb(128, 0, 0)")
            expect(runtime.evaluateJavaScript("window.__wa.cancelRejected").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__wa.afterCancel").second).toBe("true->0.2:idle")
            expect(runtime.evaluateJavaScript("window.__wa.infErr").second).toBe("InvalidStateError")
            expect(runtime.evaluateJavaScript("window.__wa.events.indexOf('onfinish:finish') >= 0").second).toBe("true")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("coversEs6PreprocessorTaggedTemplatesAsyncMethodsForOfDestructuringAndDomNodeRegistryApis", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        val jsErrors = ArrayList<String>()
        val runtime = createTarget4Runtime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <div id="walk-root" class="cls" data-k="1" title="Tip" dir="rtl" tabindex="3" accesskey="s" spellcheck="false" translate="no" draggable="true">
                    <span id="w1">First</span><!-- cmt --><p id="w2">Second</p>
                  </div>
                  <div id="adj-host"><em id="adj-ref">Mid</em></div>
                  <svg id="svg-el" class="icon"></svg>
                  <div id="ce-host" contenteditable="plaintext-only"><span id="ce-child">Edit</span></div>
                </body></html>
                """.trimIndent(),
                "https://es6-dom-depth.test/"
            )

            runtime.evaluateJavaScript(
                """
                (function() {
                  window.__d4 = { done: false };

                  // 1. ES6 Preprocessor edge cases: tagged templates, async arrows/methods, for..of destructuring, computed methods, static private, logical assign
                  function myTag(strings, a, b) {
                    return strings[0] + '|' + strings.raw[0] + '|' + a + '|' + b;
                  }
                  var tagOut = myTag`line1\n${'$'}{10 + 5}:${'$'}{20}`;

                  const symMethod = Symbol('comp');
                  class BaseC {
                    static #count = 2;
                    static getCount() { return BaseC.#count; }
                    #hidden(x) { return x + 1; }
                    [symMethod]() { return this.#hidden(40); }
                    greet(...args) { return args.join('-'); }
                  }
                  class SubC extends BaseC {
                    constructor(a, ...rest) {
                      super();
                      this.label = a + ':' + rest.length;
                    }
                    greet(...args) {
                      return super.greet(...args) + '!';
                    }
                    async fetchPlus(v = 5) {
                      return await Promise.resolve(v + 10);
                    }
                  }
                  const sub = new SubC('ok', 1, 2);

                  const objAsync = {
                    async compute(k = 3) {
                      return await Promise.resolve(k * 7);
                    }
                  };
                  const asyncArrow = async ({ a = 4, b = 6 } = {}) => await Promise.resolve(a + b);

                  const pairs = [['x', 1], ['y']];
                  const pairOut = [];
                  for (const [k, v = 99] of pairs) {
                    pairOut.push(k + '=' + v);
                  }
                  const rows = [{ id: 1, name: 'A' }, { id: 2 }];
                  const rowOut = [];
                  for (const { id, name: nm = 'Anon' } of rows) {
                    rowOut.push(id + ':' + nm);
                  }

                  const state = { nested: { items: [77] }, a: null, b: 0, c: 2 };
                  state.a ??= 11;
                  state.b ||= 22;
                  state.c &&= 33;
                  const optVal = state.nested?.items?.[0] ?? 0;
                  function testRegexAfterReturn(s) {
                    return /foo\/bar/i.test(s);
                  }

                  Promise.all([sub.fetchPlus(8), objAsync.compute(), asyncArrow({ a: 10 })]).then(function(asyncRes) {
                    window.__d4.es6 = [
                      tagOut === 'line1\n|line1\\n|15|20',
                      BaseC.getCount(),
                      sub[symMethod](),
                      sub.label,
                      sub.greet('hi', 'there'),
                      pairOut.join(','),
                      rowOut.join(','),
                      state.a + ':' + state.b + ':' + state.c + ':' + optVal,
                      testRegexAfterReturn('FOO/BAR'),
                      asyncRes.join(':')
                    ].join('|');
                    window.__d4.done = true;
                  });

                  // 2. NjsDomNodeRegistry uncovered APIs: TreeWalker, NodeIterator, createHTMLDocument, document.all, HTMLElement props, SVGElement.className, insertAdjacentElement, NamedNodeMap
                  var wr = document.getElementById('walk-root');
                  var tw = document.createTreeWalker(wr, 1 /* SHOW_ELEMENT */, function(node) {
                    return node.id === 'w1' || node.id === 'w2' ? 1 : 3;
                  });
                  var twNodes = [];
                  while (tw.nextNode()) twNodes.push(tw.currentNode.id);
                  var twPrev = tw.previousNode();

                  var ni = document.createNodeIterator(wr, 1 | 4, {
                    acceptNode: function(n) { return (n.nodeType === 3 && n.data.trim().length > 0) ? 1 : 3; }
                  });
                  var niTexts = [];
                  var curN;
                  while ((curN = ni.nextNode()) !== null) niTexts.push(curN.data);

                  var subDoc = document.implementation.createHTMLDocument('SubTitle');
                  var impW1 = subDoc.importNode(document.getElementById('w1'), true);
                  subDoc.body.appendChild(impW1);
                  var orphan = subDoc.createElement('i');
                  orphan.textContent = 'Adopted';
                  var adopted = document.adoptNode(orphan);

                  var ceChild = document.getElementById('ce-child');
                  var ceHost = document.getElementById('ce-host');
                  var badCeErr = false;
                  try { ceHost.contentEditable = 'invalid-mode'; } catch (e) { badCeErr = (e.name === 'SyntaxError'); }

                  var svgEl = document.getElementById('svg-el');
                  var svgBefore = svgEl.className.baseVal + ':' + svgEl.className.animVal + ':' + String(svgEl.className);
                  svgEl.className.baseVal = 'icon-active';

                  var adjHost = document.getElementById('adj-host');
                  var adjRef = document.getElementById('adj-ref');
                  var bEl = document.createElement('b'); bEl.textContent = 'B';
                  var uEl = document.createElement('u'); uEl.textContent = 'U';
                  adjRef.insertAdjacentElement('beforebegin', bEl);
                  adjRef.insertAdjacentElement('afterend', uEl);

                  var attrIter = [];
                  for (var aNode of wr.attributes) attrIter.push(aNode.name);
                  var removedAttr = wr.attributes.removeNamedItem('title');

                  window.__d4.dom = [
                    twNodes.join(',') + ':' + (twPrev ? twPrev.id : 'null'),
                    niTexts.join('|'),
                    subDoc.title + ':' + subDoc.body.firstChild.textContent + ':' + adopted.textContent,
                    (document.all.length > 0) + ':' + (document.all.namedItem('walk-root') === wr),
                    wr.dir + ':' + wr.tabIndex + ':' + wr.translate + ':' + wr.spellcheck + ':' + wr.draggable + ':' + (wr.accessKeyLabel.length > 0),
                    ceHost.contentEditable + ':' + ceChild.isContentEditable + ':' + badCeErr,
                    svgBefore + '->' + svgEl.className.baseVal,
                    adjHost.textContent,
                    (removedAttr.value === 'Tip') + ':' + (attrIter.indexOf('title') >= 0)
                  ].join(' || ');
                })();
                """.trimIndent()
            )
            for (i in 0 until 15) {
                runtime.stepPeriodicTick(16f)
                if (runtime.evaluateJavaScript("window.__d4.done").second == "true") break
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__d4.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__d4.es6").second)
                .toBe("true|2|41|ok:2|hi-there!|x=1,y=99|1:A,2:Anon|11:22:33:77|true|18:21:16")
            expect(runtime.evaluateJavaScript("window.__d4.dom").second)
                .toBe("w1,w2:w1 || First|Second || SubTitle:First:Adopted || true:true || rtl:3:false:false:true:true || plaintext-only:true:true || icon:icon:icon->icon-active || BMidU || true:true")
        } finally {
            runtime.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}
