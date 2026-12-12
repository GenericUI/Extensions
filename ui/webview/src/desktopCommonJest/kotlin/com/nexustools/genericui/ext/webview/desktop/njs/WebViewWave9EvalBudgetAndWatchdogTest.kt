package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private fun hasBudgetExceededInChain(t: Throwable?): Boolean {
    var cur = t
    var depth = 0
    while (cur != null && depth < 16) {
        if (cur is NjsExecutionBudgetExceededException) return true
        cur = when (cur) {
            is JSError.JavaException -> cur.cause
            else -> cur.cause
        }
        depth++
    }
    return false
}

@JestSuite
val webViewWave9EvalBudgetAndWatchdogSuite: JestSuiteNode = jestSuite("WebViewWave9EvalBudgetAndWatchdogTest") {

    it("startLoadWatchdogFiresWithStackSummaryAndHonorsCancel", timeoutMs = 15_000L) {
        var uncancelledSummary: String? = null
        var uncancelledFiredCount = 0
        val cancelUncancelled = WorkerPlatformServices.startLoadWatchdog(50L) { stack ->
            uncancelledSummary = stack
            uncancelledFiredCount++
        }
        try {
            if (WorkerPlatformServices.backendTarget == BackendTarget.Swing) {
                var waitedMs = 0L
                while (uncancelledFiredCount == 0 && waitedMs < 1_500L) {
                    runBlocking { delay(20L) }
                    waitedMs += 20L
                }
                expect(uncancelledFiredCount).toBe(1)
                val summary = uncancelledSummary.orEmpty()
                expect(summary.isNotBlank()).toBe(true)
                expect(summary.contains(".")).toBe(true)
                expect(summary.contains(":")).toBe(true)
            } else {
                runBlocking { delay(100L) }
                expect(uncancelledFiredCount).toBe(0)
            }
        } finally {
            cancelUncancelled()
        }

        var cancelledFired = false
        val cancelImmediate = WorkerPlatformServices.startLoadWatchdog(50L) {
            cancelledFired = true
        }
        cancelImmediate()
        runBlocking { delay(150L) }
        expect(cancelledFired).toBe(false)
    }

    it("evalRespectsCompileAndExecutionBudgetWithoutSwallowing", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()

        // 1. Direct Global.activeCompileDeadlineCheck triggering during eval("1 + 2")
        var armed = false
        val directRuntime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = { },
            onHostBridgeCall = { name, _ ->
                if (name == "armCompileDeadline") armed = true
                ""
            },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            Global.activeCompileDeadlineCheck = { armed }
            var caught: Throwable? = null
            try {
                directRuntime.evaluateJavaScript(
                    "window.genericUi.callCommunicationFunction('armCompileDeadline', ''); eval('1 + 2');"
                )
            } catch (t: Throwable) {
                caught = t
            }
            expect(caught != null).toBe(true)
            expect(hasBudgetExceededInChain(caught)).toBe(true)
        } finally {
            Global.activeCompileDeadlineCheck = null
            directRuntime.dispose()
        }

        // 2. executeScriptElement extends Global.activeCompileDeadlineCheck across exec so eval("1 + 2") aborts on budget
        val jsErrors = ArrayList<String>()
        val consoleMessages = ArrayList<Pair<String, String>>()
        lateinit var pageRuntime: WebViewWorkerRuntime
        pageRuntime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { level, message, _, _ -> consoleMessages.add(level to message) },
            onJavaScriptError = { err -> jsErrors.add(err) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = { },
            onHostBridgeCall = { name, _ ->
                if (name == "abortPageBudget") pageRuntime.stopLoading()
                ""
            },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            pageRuntime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body>
                  <script>
                    window.genericUi.callCommunicationFunction('abortPageBudget', '');
                    window.__evalResult = eval("1 + 2");
                  </script>
                </body></html>
                """.trimIndent(),
                "https://wave9-eval-budget.test/index.html"
            )
            expect(jsErrors).toEqual(emptyList<String>())
            expect(consoleMessages.any { it.first == "warn" && it.second.contains("Aborted script") }).toBe(true)
            expect(pageRuntime.evaluateJavaScript("typeof window.__evalResult").second).toEqual("undefined")
        } finally {
            Global.activeCompileDeadlineCheck = null
            pageRuntime.dispose()
        }
    }
}
