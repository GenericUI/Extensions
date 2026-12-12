package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebCssCascadeResolver
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.EventLoop
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException

private fun createWave56Runtime(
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
val webViewWave56MicrotaskDrainAndPseudoStyleSuite: JestSuiteNode =
    jestSuite("WebViewWave56MicrotaskDrainAndPseudoStyleTest") {
        describe("Wave 56 EventLoop microtask drain & pseudo-element fast-path") {

            test("drainMicrotasksInvokesCallbackPerTaskAndPreservesRemainingTasksOnBudgetExceeded", timeoutMs = 15_000L) {
                EventLoop.clearPending()
                try {
                    val ran = ArrayList<String>()
                    var startCallbacks = 0

                    EventLoop.queueMicrotask { ran.add("first") }
                    EventLoop.queueMicrotask {
                        ran.add("aborting")
                        throw NjsExecutionBudgetExceededException("simulated budget cutoff")
                    }
                    EventLoop.queueMicrotask { ran.add("third") }
                    EventLoop.queueMicrotask { ran.add("fourth") }

                    var caughtAbort = false
                    try {
                        EventLoop.drainMicrotasks(onMicrotaskStart = { startCallbacks++ })
                    } catch (_: NjsExecutionBudgetExceededException) {
                        caughtAbort = true
                    }

                    expect(caughtAbort).toBe(true)
                    expect(startCallbacks).toBe(2)
                    expect(ran).toEqual(listOf("first", "aborting"))
                    expect(EventLoop.pendingMicrotaskCount()).toBe(2)

                    EventLoop.drainMicrotasks(onMicrotaskStart = { startCallbacks++ })

                    expect(startCallbacks).toBe(4)
                    expect(ran).toEqual(listOf("first", "aborting", "third", "fourth"))
                    expect(EventLoop.pendingMicrotaskCount()).toBe(0)
                } finally {
                    EventLoop.clearPending()
                }
            }

            test("resolvePseudoElementStyleIfMatchedSkipsUnmatchedAndKeepsGetComputedStyleInheritance", timeoutMs = 25_000L) {
                val html = """
                    <!DOCTYPE html>
                    <html>
                      <head>
                        <style>
                          #plain { color: rgb(12, 34, 56); }
                          #with-before { color: rgb(12, 34, 56); }
                          #with-before::before { content: "hi"; }
                        </style>
                      </head>
                      <body>
                        <div id="plain">Plain</div>
                        <div id="with-before">WithBefore</div>
                      </body>
                    </html>
                """.trimIndent()

                val doc = WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                    "https://wave56.local/pseudo"
                )
                val resolver = WebCssCascadeResolver(WebResourceLoader(allowFileAccess = false))
                resolver.rebuildFromDocument(doc, 800, 600)

                val plainEl = WebDomSelectorMatcher.querySelector(doc, "#plain")
                    ?: throw AssertionError("Expected #plain element")
                val beforeEl = WebDomSelectorMatcher.querySelector(doc, "#with-before")
                    ?: throw AssertionError("Expected #with-before element")

                expect(resolver.resolvePseudoElementStyleIfMatched(plainEl, 800, 600, "before")).toBeNull()
                val matchedStyle = resolver.resolvePseudoElementStyleIfMatched(beforeEl, 800, 600, "before")
                expect(matchedStyle).toBeNotNull()
                val contentVal = matchedStyle?.mergedStyle?.content
                expect((contentVal as? CssContentValue.Text)?.text).toEqual("hi")

                val jsErrors = ArrayList<String>()
                val runtime = createWave56Runtime(jsErrors = jsErrors)
                try {
                    runtime.loadHtml(html, "https://wave56.local/pseudo-runtime")
                    val res = runtime.evaluateJavaScript(
                        """
                        (function() {
                          var p = document.getElementById('plain');
                          var w = document.getElementById('with-before');
                          var csPlain = window.getComputedStyle(p, '::before');
                          var csWith = window.getComputedStyle(w, '::before');
                          return JSON.stringify({
                            plainColor: csPlain ? csPlain.color : null,
                            plainContent: csPlain ? csPlain.content : null,
                            withContent: csWith ? csWith.content : null
                          });
                        })()
                        """.trimIndent()
                    ).second.orEmpty()
                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(res).toContain(""""plainColor":"rgb(12, 34, 56)"""")
                    expect(res).toContain(""""withContent":"\"hi\""""")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }
