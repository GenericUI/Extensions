package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsCustomElementsRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomNodeRegistry
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.EventLoop
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import com.nexustools.njs.runtime.Scopable

@JestSuite
val webViewWave10BudgetPropagationSuite: JestSuiteNode = jestSuite("WebViewWave10BudgetPropagationTest") {

    it("invokeJsCallbackSafelyRethrowsBudgetExceededAndSkipsOnError", timeoutMs = 15_000L) {
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        val scheduler = NjsEventScheduler()
        var errorCount = 0
        scheduler.onError = { errorCount++ }

        val directThrowFn = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                throw NjsExecutionBudgetExceededException("direct budget exceeded")
            }
            override fun name(): String = "directBudgetThrow"
        }
        var caughtDirect: Throwable? = null
        try {
            scheduler.invokeJsCallbackSafely(directThrowFn)
        } catch (t: Throwable) {
            caughtDirect = t
        }
        expect(caughtDirect is NjsExecutionBudgetExceededException).toBe(true)
        expect(errorCount).toBe(0)

        val wrappedThrowFn = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                throw JSError.JavaException("BudgetError", NjsExecutionBudgetExceededException("wrapped budget exceeded"))
            }
            override fun name(): String = "wrappedBudgetThrow"
        }
        var caughtWrapped: Throwable? = null
        try {
            scheduler.invokeJsCallbackSafely(wrappedThrowFn)
        } catch (t: Throwable) {
            caughtWrapped = t
        }
        expect(caughtWrapped is JSError.JavaException).toBe(true)
        expect(caughtWrapped?.cause is NjsExecutionBudgetExceededException).toBe(true)
        expect(errorCount).toBe(0)

        val normalErrorFn = object : AbstractFunction(global) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                throw IllegalStateException("regular callback failure")
            }
            override fun name(): String = "normalFailure"
        }
        scheduler.invokeJsCallbackSafely(normalErrorFn)
        expect(errorCount).toBe(1)
    }

    it("schedulerMicrotaskTimerAndRafRethrowBudgetExceededWithoutSwallowing", timeoutMs = 15_000L) {
        EventLoop.clearPending()
        val scheduler = NjsEventScheduler()
        var errorCount = 0
        scheduler.onError = { errorCount++ }

        try {
            scheduler.queueMicrotask {
                throw NjsExecutionBudgetExceededException("microtask budget exceeded")
            }
            var caughtMicrotask: Throwable? = null
            try {
                scheduler.drainMicrotasks()
            } catch (t: Throwable) {
                caughtMicrotask = t
            }
            expect(caughtMicrotask is NjsExecutionBudgetExceededException).toBe(true)
            expect(errorCount).toBe(0)

            scheduler.setTimeout(0.0) {
                throw NjsExecutionBudgetExceededException("timer budget exceeded")
            }
            var caughtTimer: Throwable? = null
            try {
                scheduler.flushReadyTimersAndPump()
            } catch (t: Throwable) {
                caughtTimer = t
            }
            expect(caughtTimer is NjsExecutionBudgetExceededException).toBe(true)
            expect(errorCount).toBe(0)

            scheduler.requestAnimationFrame {
                throw NjsExecutionBudgetExceededException("raf budget exceeded")
            }
            var caughtRaf: Throwable? = null
            try {
                scheduler.stepAnimationFrames()
            } catch (t: Throwable) {
                caughtRaf = t
            }
            expect(caughtRaf is NjsExecutionBudgetExceededException).toBe(true)
            expect(errorCount).toBe(0)

            scheduler.setTimeout(0.0) {
                throw IllegalArgumentException("non-budget timer error")
            }
            scheduler.flushReadyTimersAndPump()
            expect(errorCount).toBe(1)
        } finally {
            scheduler.clearAll()
            EventLoop.clearPending()
        }
    }

    it("domEventSystemInlineIdlHandlerPropagatesBudgetExceeded", timeoutMs = 15_000L) {
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        val scheduler = NjsEventScheduler()
        var schedulerErrors = 0
        scheduler.onError = { schedulerErrors++ }

        val events = NjsDomEventSystem(global, scheduler)
        events.windowObject = global
        events.installConstructors()

        val targetObj = GenericObject(global)
        events.attachEventTargetMethods(targetObj, targetObj)
        targetObj.set(
            "onclick",
            object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    throw NjsExecutionBudgetExceededException("inline onclick budget exceeded")
                }
                override fun name(): String = "onclick"
            }
        )

        var caughtClick: Throwable? = null
        try {
            events.dispatchSimpleEvent(targetObj, "click", bubbles = false, cancelable = true)
        } catch (t: Throwable) {
            caughtClick = t
        }
        expect(caughtClick is NjsExecutionBudgetExceededException).toBe(true)
        expect(schedulerErrors).toBe(0)

        targetObj.set(
            "oncustom",
            object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    throw JSError.JavaException("Budget", NjsExecutionBudgetExceededException("wrapped oncustom budget"))
                }
                override fun name(): String = "oncustom"
            }
        )

        var caughtCustom: Throwable? = null
        try {
            events.dispatchSimpleEvent(targetObj, "custom", bubbles = false, cancelable = true)
        } catch (t: Throwable) {
            caughtCustom = t
        }
        expect(caughtCustom is JSError.JavaException).toBe(true)
        expect(caughtCustom?.cause is NjsExecutionBudgetExceededException).toBe(true)
        expect(schedulerErrors).toBe(0)
    }

    it("customElementsConstructorAndLifecycleUpgradePropagateBudgetExceeded", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val global = Global(RuntimeCompiler()).apply { initStandards() }
        val engine = WebAlienDocumentEngine(
            initialWidth = 320,
            initialHeight = 240,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        val parsedDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument("<html><body><x-budget-ctor></x-budget-ctor></body></html>", WebDomHtmlParser.HTML_OPTIONS),
            url = "https://wave10-custom-elements.test/",
            allowStorage = false
        )
        engine.replaceDocument(parsedDoc)

        val scheduler = NjsEventScheduler()
        val events = NjsDomEventSystem(global, scheduler).also {
            it.windowObject = global
            it.installConstructors()
        }
        val registry = NjsDomNodeRegistry(global, engine, events).also {
            it.windowObject = global
            it.installConstructors()
        }
        var customElementErrors = 0
        val customElements = NjsCustomElementsRegistry(global, engine, registry, global) {
            customElementErrors++
        }.also {
            registry.customElementsRegistry = it
            it.install()
        }

        try {
            val ceObj = global.get("customElements", Scopable.OR_NULL) as GenericObject
            val defineFn = ceObj.get("define", Scopable.OR_NULL) as BaseFunction

            val throwingCtor = object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    throw NjsExecutionBudgetExceededException("custom element ctor budget exceeded")
                }
                override fun name(): String = "BudgetCtorElement"
            }

            var caughtCtor: Throwable? = null
            try {
                defineFn.call(ceObj, global.wrap("x-budget-ctor"), throwingCtor)
            } catch (t: Throwable) {
                caughtCtor = t
            }
            expect(caughtCtor is NjsExecutionBudgetExceededException).toBe(true)
            expect(customElementErrors).toBe(0)

            val lifecycleCtor = object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = _this
                override fun name(): String = "BudgetLifecycleElement"
            }
            val lifecycleProto = lifecycleCtor.prototype() as GenericObject
            lifecycleProto.set(
                "connectedCallback",
                object : AbstractFunction(global) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        throw NjsExecutionBudgetExceededException("connectedCallback budget exceeded")
                    }
                    override fun name(): String = "connectedCallback"
                }
            )
            defineFn.call(ceObj, global.wrap("x-budget-lifecycle"), lifecycleCtor)

            val lifecycleEl = parsedDoc.createElement("x-budget-lifecycle")
            parsedDoc.body?.appendChild(lifecycleEl)
            var caughtLifecycle: Throwable? = null
            try {
                customElements.onElementConnected(lifecycleEl)
            } catch (t: Throwable) {
                caughtLifecycle = t
            }
            expect(caughtLifecycle is NjsExecutionBudgetExceededException).toBe(true)
            expect(customElementErrors).toBe(0)

            val normalFailCtor = object : AbstractFunction(global) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = _this
                override fun name(): String = "NormalFailElement"
            }
            (normalFailCtor.prototype() as GenericObject).set(
                "connectedCallback",
                object : AbstractFunction(global) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        throw IllegalStateException("normal lifecycle failure")
                    }
                    override fun name(): String = "connectedCallback"
                }
            )
            defineFn.call(ceObj, global.wrap("x-normal-fail"), normalFailCtor)
            val normalFailEl = parsedDoc.createElement("x-normal-fail")
            parsedDoc.body?.appendChild(normalFailEl)
            customElements.onElementConnected(normalFailEl)
            expect(customElementErrors).toBe(1)
        } finally {
            engine.dispose()
        }
    }
}
