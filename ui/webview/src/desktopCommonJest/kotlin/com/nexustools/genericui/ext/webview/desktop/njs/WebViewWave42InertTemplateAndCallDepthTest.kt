package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave42TestRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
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
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave42InertTemplateAndCallDepthSuite: JestSuiteNode = jestSuite("WebViewWave42InertTemplateAndCallDepthTest") {
    describe("Wave 42 WHATWG inert template document and call stack depth") {
        test("isolatesTemplateContentInInertDocumentAndDefersCustomElementUpgradesUntilImportedOrAdopted", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave42TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <template id="t1"><w42-widget data-kind="parsed"></w42-widget></template>
                    <script>
                      window.__w42CtorCount = 0;
                      window.__w42ConnCount = 0;
                      class W42Widget extends HTMLElement {
                        constructor() {
                          super();
                          window.__w42CtorCount++;
                        }
                        connectedCallback() {
                          window.__w42ConnCount++;
                        }
                      }
                      customElements.define("w42-widget", W42Widget);

                      var t1 = document.getElementById("t1");
                      var t2 = document.createElement("template");
                      t2.innerHTML = '<w42-widget data-kind="inner"></w42-widget>';

                      var inertDoc1 = t1.content.ownerDocument;
                      var inertDoc2 = t2.content.ownerDocument;

                      var el1 = t1.content.firstElementChild;
                      var el2 = t2.content.firstElementChild;
                      var inertCreated = inertDoc1.createElement("w42-widget");
                      var clonedFrag = t1.content.cloneNode(true);
                      var afterInertAccess = [
                        inertDoc1 !== document,
                        inertDoc1 === inertDoc2,
                        inertDoc1.defaultView === null,
                        el1 instanceof W42Widget,
                        el2 instanceof W42Widget,
                        inertCreated instanceof W42Widget,
                        clonedFrag.firstElementChild instanceof W42Widget,
                        window.__w42CtorCount,
                        window.__w42ConnCount
                      ].join("|");

                      var imported = document.importNode(t1.content, true);
                      var afterImport = [
                        imported.ownerDocument === document,
                        imported.firstElementChild instanceof W42Widget,
                        window.__w42CtorCount,
                        window.__w42ConnCount
                      ].join("|");

                      document.body.appendChild(imported);
                      var afterAppend = [
                        window.__w42CtorCount,
                        window.__w42ConnCount
                      ].join("|");

                      var adopted = document.adoptNode(inertCreated);
                      var afterAdopt = [
                        adopted.ownerDocument === document,
                        adopted instanceof W42Widget,
                        window.__w42CtorCount,
                        window.__w42ConnCount
                      ].join("|");

                      window.__w42Report = [afterInertAccess, afterImport, afterAppend, afterAdopt].join(";");
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave42-inert-template.local/index.html")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w42Report").second)
                    .toEqual("true|true|true|false|false|false|false|0|0;true|true|1|0;1|1;true|true|2|1")
            } finally {
                runtime.dispose()
            }
        }

        test("handlesDeepFiniteRecursionAndCatchableRangeErrorInWebView", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave42TestRuntime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                    <script>
                      function sumDown(n) {
                        return n <= 0 ? 0 : n + sumDown(n - 1);
                      }
                      function recurseInfinitely() {
                        return recurseInfinitely();
                      }
                      var deepSum = sumDown(350);
                      var caught = "";
                      try {
                        recurseInfinitely();
                      } catch (e) {
                        caught = e.name + ": " + e.message;
                      }
                      window.__w42DepthReport = deepSum + "|" + caught + "|" + sumDown(10);
                    </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave42-calldepth.local/index.html")
                expect(jsErrors).toEqual(emptyList<String>())
                expect(runtime.evaluateJavaScript("window.__w42DepthReport").second)
                    .toEqual("61425|RangeError: Maximum call stack size exceeded|55")
            } finally {
                runtime.dispose()
            }
        }
    }
}
