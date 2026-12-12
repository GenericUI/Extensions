package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave29Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave29PolymerMixinAndCoroutineMachineSuite: JestSuiteNode =
    jestSuite("WebViewWave29PolymerMixinAndCoroutineMachineTest") {

        it("polymerStyleMixinRemoveAttributeCallsSuperRemoveAttributeOverShadyDomPatch", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave29Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <my-app disable-upgrade="true"><my-header disable-upgrade="true"></my-header></my-app>
                      <script>
                        window.__w29MixinErrors = [];
                        window.__w29AppAttrChanges = [];
                        window.__w29HeaderAttrChanges = [];
                        (function () {
                          var origRemove = Element.prototype.removeAttribute;
                          Element.prototype.__shady_native_removeAttribute = origRemove;
                          Element.prototype.removeAttribute = function (name) {
                            return this.__shady_native_removeAttribute(name);
                          };

                          var Wrap = function (base) { return base; };
                          var Mixin = function (f) {
                            f = Wrap(f);
                            class Q extends f {
                              constructor() {
                                super();
                                this._legacy = false;
                                this.__reactions = [];
                              }
                              removeAttribute(name) {
                                if (!this._legacy) {
                                  let old = this.getAttribute(name);
                                  super.removeAttribute(name);
                                  this.__attrReaction(name, old, null);
                                } else {
                                  super.removeAttribute(name);
                                }
                              }
                              __attrReaction(n, o, v) {
                                this.__reactions.push(n + ":" + o + "->" + v);
                              }
                            }
                            return Q;
                          };

                          var MixedBase = Mixin(HTMLElement);
                          class MyApp extends MixedBase {
                            static get observedAttributes() { return ["disable-upgrade"]; }
                            attributeChangedCallback(name, oldVal, newVal) {
                              window.__w29AppAttrChanges.push(name + ":" + String(oldVal) + "->" + String(newVal));
                            }
                          }
                          class MyHeader extends MixedBase {
                            static get observedAttributes() { return ["disable-upgrade"]; }
                            attributeChangedCallback(name, oldVal, newVal) {
                              window.__w29HeaderAttrChanges.push(name + ":" + String(oldVal) + "->" + String(newVal));
                            }
                          }
                          customElements.define("my-header", MyHeader);
                          customElements.define("my-app", MyApp);

                          var app = document.querySelector("my-app");
                          var header = app.querySelector("my-header");
                          header.removeAttribute("disable-upgrade");
                          app.removeAttribute("disable-upgrade");

                          window.__w29MixinResult = JSON.stringify({
                            appHasDisableUpgrade: app.hasAttribute("disable-upgrade"),
                            headerHasDisableUpgrade: header.hasAttribute("disable-upgrade"),
                            appReactions: app.__reactions,
                            headerReactions: header.__reactions,
                            appAttrChanges: window.__w29AppAttrChanges,
                            headerAttrChanges: window.__w29HeaderAttrChanges
                          });
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave29.test/polymer-mixin.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val res = runtime.evaluateJavaScript("window.__w29MixinResult").second
                expect(res).toBe(
                    """{"appHasDisableUpgrade":false,"headerHasDisableUpgrade":false,"appReactions":["disable-upgrade:true->null"],"headerReactions":["disable-upgrade:true->null"],"appAttrChanges":["disable-upgrade:null->true","disable-upgrade:true->null"],"headerAttrChanges":["disable-upgrade:null->true","disable-upgrade:true->null"]}"""
                )
            } finally {
                runtime.dispose()
            }
        }

        it("destructuringWithNestedObjectDefaultAndYieldStarCoroutineRecoversViaThrow", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave29Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__w29CoroutineOut = "";
                        (function () {
                          function pwa() {
                            var asObj = { thenCallbacks: [], catchCallbacks: [], state: "pending", val: undefined };
                            return {
                              AS: asObj,
                              resolve: function (v) {
                                asObj.state = "fulfilled";
                                asObj.val = v;
                                for (var i = 0; i < asObj.thenCallbacks.length; i++) asObj.thenCallbacks[i](v);
                              },
                              reject: function (e) {
                                asObj.state = "rejected";
                                asObj.val = e;
                                for (var i = 0; i < asObj.catchCallbacks.length; i++) asObj.catchCallbacks[i](e);
                              }
                            };
                          }
                          function fw(p) {
                            if (p && p.thenCallbacks) return p;
                            var box = pwa();
                            Promise.resolve(p).then(function (v) { box.resolve(v); }, function (e) { box.reject(e); });
                            return box.AS;
                          }
                          function hw(a, b, c) {
                            var box = pwa();
                            var onF = function (h) {
                              if (b) {
                                try {
                                  var k = b(h);
                                  if (k && k.thenCallbacks) hw(k, function (v) { box.resolve(v); }, function (e) { box.reject(e); });
                                  else box.resolve(k);
                                } catch (err) { box.reject(err); }
                              } else box.resolve(h);
                            };
                            var onR = function (h) {
                              if (c) {
                                try {
                                  var k = c(h);
                                  if (k && k.thenCallbacks) hw(k, function (v) { box.resolve(v); }, function (e) { box.reject(e); });
                                  else box.resolve(k);
                                } catch (err) { box.reject(err); }
                              } else box.reject(h);
                            };
                            if (a.state === "fulfilled") onF(a.val);
                            else if (a.state === "rejected") onR(a.val);
                            else { a.thenCallbacks.push(onF); a.catchCallbacks.push(onR); }
                            return box.AS;
                          }
                          function jw(a, b) { return hw(a, void 0, b); }
                          function lw(a) {
                            return function* () {
                              return yield { AS: fw(a) };
                            }();
                          }
                          function mw(a, b) {
                            return b.done ? fw(b.value) : jw(
                              hw(b.value.AS, function (c) { return mw(a, a.next(c)); }),
                              function (c) { return mw(a, a.throw(c)); }
                            );
                          }
                          function uwa(a) { return mw(a, a.next()); }
                          function kw(selfObj, fn) { return uwa(fn.call(selfObj)); }

                          var failOnce = function (tag) {
                            return Promise.reject(new Error("boom:" + tag));
                          };
                          var resolveOk = function (val) {
                            return Promise.resolve(val);
                          };

                          class Base {
                            run(startState, args) {
                              return kw(this, function () {
                                var self = this;
                                return function* () {
                                  var d = startState;
                                  var e = args;
                                  for (;;) {
                                    e = yield* lw(self.handlers[d].execute(e));
                                    if (e && e.nextState === "DONE") return e.value;
                                  }
                                }();
                              });
                            }
                          }
                          class Aw extends Base {
                            constructor() {
                              super();
                              this.handlers = {
                                START: {
                                  execute: (a) => {
                                    return kw(this, function () {
                                      return function* () {
                                        var { req: b, path: c, cfg: e = { vo: { id: 7 } }, flag: f = !0 } = a;
                                        try {
                                          var r = yield* lw(failOnce(b + ":" + c + ":" + e.vo.id + ":" + f));
                                          return { nextState: "DONE", value: r };
                                        } catch (err) {
                                          var r2 = yield* lw(resolveOk("recovered:" + err.message));
                                          return { nextState: "DONE", value: r2 };
                                        }
                                      }();
                                    });
                                  }
                                }
                              };
                            }
                          }

                          var machine = new Aw();
                          hw(
                            machine.run("START", { req: "req1", path: "/p" }),
                            function (res) { window.__w29CoroutineOut = String(res); },
                            function (err) { window.__w29CoroutineOut = "ERR:" + String(err && err.message ? err.message : err); }
                          );
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave29.test/aw-coroutine.html")
                for (i in 0 until 8) runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val out = runtime.evaluateJavaScript("window.__w29CoroutineOut").second
                expect(out).toBe("recovered:boom:req1:/p:7:true")
            } finally {
                runtime.dispose()
            }
        }
    }
