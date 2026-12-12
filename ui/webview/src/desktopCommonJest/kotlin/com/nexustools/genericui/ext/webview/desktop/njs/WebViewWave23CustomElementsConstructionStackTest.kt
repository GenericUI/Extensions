package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave23CustomElementTestRuntime(
    jsErrors: MutableList<String> = ArrayList()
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
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave23CustomElementsConstructionStackSuite: JestSuiteNode = jestSuite("WebViewWave23CustomElementsConstructionStackTest") {

    it("reflectConstructUpgradesPreParsedConnectedPolymerElementWithIdentityAndState", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave23CustomElementTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <x-polymer-host id="host"><em id="existing-child">initial</em></x-polymer-host>
                  <script>
                    window.__ctorCount = 0;
                    window.__ctorSelf = null;
                    window.__seenBootedInConnected = false;
                    window.__connectedThisMatches = false;

                    function XPolymerHost() {
                      window.__ctorCount++;
                      var self = Reflect.construct(HTMLElement, [], this.constructor);
                      self.booted = true;
                      self.childCountInCtor = self.children.length;
                      window.__ctorSelf = self;
                      return self;
                    }
                    XPolymerHost.prototype = Object.create(HTMLElement.prototype);
                    XPolymerHost.prototype.constructor = XPolymerHost;
                    XPolymerHost.prototype.connectedCallback = function () {
                      window.__seenBootedInConnected = this.booted === true;
                      window.__connectedThisMatches = this === document.querySelector('x-polymer-host');
                      var stamped = document.createElement('span');
                      stamped.className = 'stamped';
                      stamped.textContent = 'stamped-ok';
                      this.appendChild(stamped);
                    };

                    customElements.define('x-polymer-host', XPolymerHost);

                    var hostEl = document.querySelector('x-polymer-host');
                    window.__results = [
                      window.__ctorCount === 1,
                      window.__ctorSelf === hostEl,
                      hostEl.booted === true,
                      hostEl.childCountInCtor === 1,
                      window.__seenBootedInConnected === true,
                      window.__connectedThisMatches === true,
                      hostEl.isConnected === true,
                      hostEl instanceof XPolymerHost,
                      hostEl instanceof HTMLElement,
                      document.querySelectorAll('x-polymer-host').length === 1,
                      hostEl.querySelector('.stamped') !== null && hostEl.querySelector('.stamped').textContent === 'stamped-ok',
                      hostEl.querySelector('#existing-child') !== null
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://ce.local/polymer-upgrade.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__results").second)
                .toEqual("true|true|true|true|true|true|true|true|true|true|true|true")
        } finally {
            runtime.dispose()
        }
    }

    it("es6ClassExtendsHtmlElementWorksForPreParsedUpgradeAndDirectNew", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave23CustomElementTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <x-native id="pre-native"><span class="inner">pre</span></x-native>
                  <script>
                    window.__nativeCtorRefs = [];
                    class XNative extends HTMLElement {
                      constructor() {
                        super();
                        this.flag = 42;
                        window.__nativeCtorRefs.push(this);
                      }
                      connectedCallback() {
                        this.connectedCount = (this.connectedCount || 0) + 1;
                      }
                    }

                    customElements.define('x-native', XNative);
                    const pre = document.getElementById('pre-native');

                    const dyn = new XNative();
                    const dynConnectedBeforeAppend = dyn.connectedCount || 0;
                    document.body.appendChild(dyn);

                    window.__results = [
                      window.__nativeCtorRefs.length === 2,
                      pre === window.__nativeCtorRefs[0],
                      pre.flag === 42,
                      pre.connectedCount === 1,
                      pre.children.length === 1,
                      pre instanceof XNative,
                      pre instanceof HTMLElement,
                      dyn === window.__nativeCtorRefs[1],
                      dyn.flag === 42,
                      dyn.tagName === 'X-NATIVE',
                      dyn instanceof XNative,
                      dyn instanceof HTMLElement,
                      dynConnectedBeforeAppend === 0,
                      dyn.connectedCount === 1,
                      dyn.isConnected === true,
                      document.body.lastElementChild === dyn
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://ce.local/es6-class.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__results").second)
                .toEqual("true|true|true|true|true|true|true|true|true|true|true|true|true|true|true|true")
        } finally {
            runtime.dispose()
        }
    }

    it("directNewViaReflectConstructCreatesValidElementAndTriggersConnectedCallback", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave23CustomElementTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <script>
                    function XPolymer() {
                      var self = Reflect.construct(HTMLElement, [], this.constructor);
                      self.createdDirect = true;
                      return self;
                    }
                    XPolymer.prototype = Object.create(HTMLElement.prototype);
                    XPolymer.prototype.constructor = XPolymer;
                    XPolymer.prototype.connectedCallback = function () {
                      this.didConnect = true;
                      this.connectCalls = (this.connectCalls || 0) + 1;
                    };

                    customElements.define('x-polymer', XPolymer);

                    var el = new XPolymer();
                    var beforeAppendOk = (el instanceof XPolymer) &&
                      (el instanceof HTMLElement) &&
                      el.tagName === 'X-POLYMER' &&
                      el.createdDirect === true &&
                      el.isConnected === false &&
                      el.didConnect === undefined;

                    document.body.appendChild(el);
                    var afterAppendOk = el.isConnected === true &&
                      el.didConnect === true &&
                      el.connectCalls === 1 &&
                      document.querySelector('x-polymer') === el;

                    window.__results = beforeAppendOk + '|' + afterAppendOk;
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://ce.local/direct-reflect.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__results").second).toEqual("true|true")
        } finally {
            runtime.dispose()
        }
    }

    it("importNodeUpgradesTemplateCustomElementsViaReflectConstructAndPreservesState", timeoutMs = 30_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave23CustomElementTestRuntime(jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <template id="tpl">
                    <x-tpl-item data-kind="card"><span class="slot-child">Hello</span></x-tpl-item>
                  </template>
                  <div id="mount"></div>
                  <script>
                    window.__tplCtorInstances = [];

                    function XTplItem() {
                      var self = Reflect.construct(HTMLElement, [], this.constructor);
                      self.fromCtor = 'ok';
                      self.kindInCtor = self.getAttribute('data-kind');
                      self.ctorChildCount = self.children.length;
                      window.__tplCtorInstances.push(self);
                      return self;
                    }
                    XTplItem.prototype = Object.create(HTMLElement.prototype);
                    XTplItem.prototype.constructor = XTplItem;
                    XTplItem.prototype.connectedCallback = function () {
                      this.connectedAfterImport = true;
                    };

                    customElements.define('x-tpl-item', XTplItem);

                    var beforeImportCount = window.__tplCtorInstances.length;
                    var tpl = document.getElementById('tpl');
                    var importedFrag = document.importNode(tpl.content, true);
                    var importedEl = importedFrag.querySelector('x-tpl-item');
                    var afterImportBeforeMountOk = beforeImportCount === 0 &&
                      window.__tplCtorInstances.length === 1 &&
                      importedEl === window.__tplCtorInstances[0] &&
                      importedEl.fromCtor === 'ok' &&
                      importedEl.kindInCtor === 'card' &&
                      importedEl.ctorChildCount === 1 &&
                      (importedEl instanceof XTplItem) &&
                      (importedEl instanceof HTMLElement) &&
                      importedEl.isConnected === false;

                    document.getElementById('mount').appendChild(importedFrag);
                    var afterMountOk = document.querySelector('#mount x-tpl-item') === importedEl &&
                      importedEl.isConnected === true &&
                      importedEl.connectedAfterImport === true &&
                      importedEl.fromCtor === 'ok' &&
                      importedEl.querySelector('.slot-child').textContent === 'Hello';

                    window.__results = afterImportBeforeMountOk + '|' + afterMountOk;
                  </script>
                </body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://ce.local/import-node.html")
            runtime.stepPeriodicTick(16f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__results").second).toEqual("true|true")
        } finally {
            runtime.dispose()
        }
    }
}
