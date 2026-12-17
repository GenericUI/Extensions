package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.compiler.parseAST
import com.nexustools.njs.compiler.parser.ParsedExport
import com.nexustools.njs.compiler.parser.ParsedImport
import com.nexustools.njs.compiler.parser.ParsedCodeSegment.Type
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.NJSException
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Undefined
import kotlin.coroutines.cancellation.CancellationException

/**
 * Implements HTML `<script type="module">`, `<script nomodule>`, `<script type="importmap">`,
 * `import.meta`, dynamic `import(specifier)`, and structured `window.onerror` / `ErrorEvent`
 * handling for the isolated desktop WebView NJS runtime:
 * - WHATWG Import Maps (`imports` and `scopes` with longest-prefix matching)
 * - Lexer-aware ES6 module compiler translating `import`, `export`, `export default`,
 *   `export * from`, `export { ... } from`, `import.meta`, and `import(...)` into strict-mode
 *   live-binding NJS closures
 * - Recursive dependency graph fetching, topological post-order execution, circular dependency
 *   handling, and per-URL module namespace caching (`[Symbol.toStringTag] === "Module"`).
 */
class NjsEsModuleLoader(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine? = null,
    private val scheduler: NjsEventScheduler? = null,
    private val events: NjsDomEventSystem? = null,
    private val windowObj: GenericObject = jsGlobal,
    private val moduleFetcher: ((url: String, baseUrl: String?) -> WebResourceResult?)? =
        engine?.let { eng -> { url, base -> eng.resourceLoader.loadSubresourceSync(url, base ?: eng.document.url) } },
    private val preprocessScript: (String) -> String = { NjsEs6Preprocessor.preprocess(it) }
) {
    internal class ModuleLoadBudgetExpiredException(val moduleUrl: String) :
        RuntimeException("ES module load budget expired at '$moduleUrl'")

    private data class TransformedModule(
        val staticSpecifiers: List<String>,
        val wrappedSource: String,
        val hasTopLevelAwait: Boolean
    )

    private val topLevelImports = LinkedHashMap<String, String>()
    private val scopedImports = LinkedHashMap<String, LinkedHashMap<String, String>>()
    private val moduleCache = LinkedHashMap<String, GenericObject>()
    private val moduleEvaluationPromises = LinkedHashMap<String, JSPromise.Instance>()
    private val evaluatingModules = LinkedHashSet<String>()
    private val executedScriptElements = LinkedHashSet<WebDomElement>()
    private var lastExecutedModulePromise: JSPromise.Instance? = null

    fun install() {
        val importHelper = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val spec = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: return rejectedPromise(JSError.JavaException("TypeError", "import() requires a module specifier"))
                val parentUrl = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: currentBaseUrl()
                return dynamicImport(spec, parentUrl)
            }
            override fun name(): String = "__njsDynamicImport"
        }
        windowObj.setHidden("__njsDynamicImport", importHelper)
        jsGlobal.setHidden("__njsDynamicImport", importHelper)
        windowObj.setHidden("import", importHelper)
        jsGlobal.setHidden("import", importHelper)
    }

    fun clear() {
        topLevelImports.clear()
        scopedImports.clear()
        moduleCache.clear()
        moduleEvaluationPromises.clear()
        evaluatingModules.clear()
        executedScriptElements.clear()
        lastExecutedModulePromise = null
    }

    fun clearModuleCache() {
        moduleCache.clear()
        moduleEvaluationPromises.clear()
        evaluatingModules.clear()
        lastExecutedModulePromise = null
    }

    fun getPendingEvaluationPromise(moduleUrl: String): JSPromise.Instance? =
        moduleEvaluationPromises[normalizeUrlString(moduleUrl)]

    fun consumeLastExecutedModulePromise(): JSPromise.Instance? {
        val pending = lastExecutedModulePromise
        lastExecutedModulePromise = null
        return pending
    }

    fun shouldSkipClassicScriptForNoModule(scriptElement: WebDomElement): Boolean =
        scriptElement.hasAttribute("nomodule")

    fun isImportMapScript(scriptElement: WebDomElement): Boolean =
        scriptElement.getAttribute("type")?.trim()?.equals("importmap", ignoreCase = true) == true

    fun isModuleScript(scriptElement: WebDomElement): Boolean =
        scriptElement.getAttribute("type")?.trim()?.equals("module", ignoreCase = true) == true

    fun registerImportMap(jsonText: String, baseUrl: String = currentBaseUrl()) {
        val parsed = parseJsonObject(jsonText)
        val importsObj = parsed["imports"] as? Map<*, *>
        if (importsObj != null) {
            for ((k, v) in importsObj) {
                if (k is String && v is String && k.isNotEmpty() && v.isNotEmpty()) {
                    topLevelImports[k] = resolveAddressForImportMap(v, baseUrl)
                }
            }
        }
        val scopesObj = parsed["scopes"] as? Map<*, *>
        if (scopesObj != null) {
            for ((scopeKey, scopeMapRaw) in scopesObj) {
                if (scopeKey !is String || scopeMapRaw !is Map<*, *>) continue
                val normalizedScope = resolveAddressForImportMap(scopeKey, baseUrl)
                val targetMap = scopedImports.getOrPut(normalizedScope) { LinkedHashMap() }
                for ((k, v) in scopeMapRaw) {
                    if (k is String && v is String && k.isNotEmpty() && v.isNotEmpty()) {
                        targetMap[k] = resolveAddressForImportMap(v, baseUrl)
                    }
                }
            }
        }
    }

    fun resolveModuleSpecifier(specifier: String, parentUrl: String = currentBaseUrl()): String {
        val trimmed = specifier.trim()
        if (trimmed.isEmpty()) {
            throw JSError.JavaException("TypeError", "Failed to resolve empty module specifier")
        }
        val normalizedParent = normalizeUrlString(parentUrl)

        // 1. Check scopes ordered by longest scope prefix first
        val matchingScopes = scopedImports.entries
            .filter { (scopePrefix, _) ->
                normalizedParent == scopePrefix ||
                    (scopePrefix.endsWith("/") && normalizedParent.startsWith(scopePrefix)) ||
                    normalizedParent.startsWith(scopePrefix.trimEnd('/') + "/")
            }
            .sortedByDescending { it.key.length }

        for ((_, scopeMap) in matchingScopes) {
            matchSpecifierMap(trimmed, scopeMap)?.let { return it }
        }

        // 2. Check top-level imports
        matchSpecifierMap(trimmed, topLevelImports)?.let { return it }

        // 3. Relative or explicit URL specifier
        if (isRelativeOrUrlSpecifier(trimmed)) {
            return resolveUrlAgainstBase(trimmed, normalizedParent)
        }

        throw JSError.JavaException(
            "TypeError",
            "Failed to resolve module specifier '$trimmed'. Relative references must start with either '/', './', or '../'."
        )
    }

    fun processDocumentModuleScripts(doc: WebDomDocument? = engine?.document): Int {
        val targetDoc = doc ?: return 0
        val baseUrl = engine?.resolveDocumentBaseUrl() ?: targetDoc.url
        val scripts = ArrayList<WebDomElement>()
        fun collect(el: WebDomElement) {
            if (el.lowerTagName == "script") {
                scripts.add(el)
            } else {
                for (c in el.children) collect(c)
            }
        }
        targetDoc.documentElement?.let { collect(it) }

        var executedCount = 0
        for (el in scripts) {
            if (el in executedScriptElements) continue
            if (isImportMapScript(el)) {
                executedScriptElements.add(el)
                try {
                    registerImportMap(el.textContent, baseUrl)
                } catch (t: Throwable) {
                    handleExecutionThrowable(t, baseUrl)
                }
            }
        }
        for (el in scripts) {
            if (el in executedScriptElements) continue
            if (isModuleScript(el)) {
                try {
                    executeModuleElement(el, baseUrl)
                    executedCount++
                } catch (_: ModuleLoadBudgetExpiredException) {
                    break
                }
            }
        }
        return executedCount
    }

    fun executeModuleElement(
        scriptElement: WebDomElement,
        baseUrl: String = engine?.resolveDocumentBaseUrl() ?: currentBaseUrl(),
        deadlineCheck: (() -> Boolean)? = null
    ): GenericObject? {
        if (deadlineCheck?.invoke() == true) {
            throw ModuleLoadBudgetExpiredException(baseUrl)
        }
        lastExecutedModulePromise = null
        if (!executedScriptElements.add(scriptElement)) return null
        val srcAttr = scriptElement.getAttribute("src")?.trim()
        return if (!srcAttr.isNullOrEmpty()) {
            val resolved = try {
                resolveUrlAgainstBase(srcAttr, baseUrl)
            } catch (t: Throwable) {
                handleExecutionThrowable(t, baseUrl)
                return null
            }
            try {
                executeModuleUrl(resolved, baseUrl, deadlineCheck)
            } catch (e: ModuleLoadBudgetExpiredException) {
                executedScriptElements.remove(scriptElement)
                throw e
            } catch (t: Throwable) {
                handleExecutionThrowable(t, resolved)
                events?.dispatchSimpleEvent(scriptElement, "error", bubbles = false, cancelable = false)
                null
            }
        } else {
            val inlineCode = scriptElement.textContent
            if (inlineCode.isBlank()) return null
            val syntheticUrl = "${normalizeUrlString(baseUrl)}#inline-module-${executedScriptElements.size}"
            try {
                executeModuleSource(inlineCode, syntheticUrl, deadlineCheck)
            } catch (e: ModuleLoadBudgetExpiredException) {
                executedScriptElements.remove(scriptElement)
                throw e
            } catch (t: Throwable) {
                handleExecutionThrowable(t, syntheticUrl)
                null
            }
        }
    }

    fun executeModuleUrl(
        moduleUrl: String,
        parentUrl: String? = null,
        deadlineCheck: (() -> Boolean)? = null
    ): GenericObject {
        val resolved = if (parentUrl != null && !isExplicitUrl(moduleUrl)) {
            resolveModuleSpecifier(moduleUrl, parentUrl)
        } else {
            normalizeUrlString(moduleUrl)
        }
        return loadAndExecuteModule(resolved, inlineSource = null, deadlineCheck = deadlineCheck)
    }

    fun executeModuleSource(
        source: String,
        moduleUrl: String,
        deadlineCheck: (() -> Boolean)? = null
    ): GenericObject {
        val resolved = normalizeUrlString(moduleUrl)
        return loadAndExecuteModule(resolved, inlineSource = source, deadlineCheck = deadlineCheck)
    }

    fun dynamicImport(specifier: String, parentUrl: String = currentBaseUrl()): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        try {
            val resolved = resolveModuleSpecifier(specifier, parentUrl)
            val ns = executeModuleUrl(resolved, parentUrl)
            val pendingEval = getPendingEvaluationPromise(resolved) ?: consumeLastExecutedModulePromise()
            if (pendingEval != null) {
                pendingEval.then(
                    object : AbstractFunction(jsGlobal) {
                        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                            promise.resolve(ns)
                            return Undefined
                        }
                    },
                    object : AbstractFunction(jsGlobal) {
                        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                            promise.reject(params.getOrNull(0) ?: Undefined)
                            return Undefined
                        }
                    }
                )
            } else {
                promise.resolve(ns)
            }
        } catch (t: Throwable) {
            promise.reject(toJsErrorObject(t))
        }
        return promise
    }

    fun createErrorEvent(
        message: String,
        source: String,
        lineno: Int = 0,
        colno: Int = 0,
        error: BaseObject = Undefined
    ): GenericObject {
        val errEventCtor = jsGlobal.get("ErrorEvent", Scopable.OR_NULL) as? BaseFunction
        val evt = if (errEventCtor != null) {
            val initDict = GenericObject(jsGlobal).apply {
                set("bubbles", jsGlobal.wrap(false))
                set("cancelable", jsGlobal.wrap(true))
                set("message", jsGlobal.wrap(message))
                set("filename", jsGlobal.wrap(source))
                set("lineno", jsGlobal.wrap(lineno.toDouble()))
            }
            (errEventCtor.construct(jsGlobal.wrap("error"), initDict) as? GenericObject)
                ?: GenericObject(errEventCtor.prototype(), jsGlobal)
        } else {
            val fallback = GenericObject(jsGlobal)
            fallback.set("type", jsGlobal.wrap("error"))
            fallback.set("bubbles", jsGlobal.wrap(false))
            fallback.set("cancelable", jsGlobal.wrap(true))
            fallback.set("defaultPrevented", jsGlobal.wrap(false))
            fallback.setHidden("preventDefault", object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    fallback.set("defaultPrevented", jsGlobal.wrap(true))
                    return Undefined
                }
                override fun name(): String = "ErrorEvent_preventDefault"
            })
            fallback
        }
        evt.set("message", jsGlobal.wrap(message))
        evt.set("filename", jsGlobal.wrap(source))
        evt.set("lineno", jsGlobal.wrap(lineno.toDouble()))
        evt.set("colno", jsGlobal.wrap(colno.toDouble()))
        evt.set("error", error)
        return evt
    }

    fun dispatchWindowError(
        message: String,
        source: String,
        lineno: Int = 0,
        colno: Int = 0,
        error: BaseObject = Undefined
    ): Boolean {
        val evt = createErrorEvent(message, source, lineno, colno, error)
        var handled = false
        val dispatchFn = windowObj.get("dispatchEvent", Scopable.OR_NULL) as? BaseFunction
        if (dispatchFn != null) {
            val notCanceled = try {
                dispatchFn.call(windowObj, evt).toBool()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                true
            }
            if (!notCanceled || evt.get("defaultPrevented").toBool()) {
                handled = true
            }
        } else if (events != null) {
            val notCanceled = events.dispatchSimpleEvent(
                targetKey = windowObj,
                type = "error",
                bubbles = false,
                cancelable = true
            ) { ev ->
                ev.set("message", jsGlobal.wrap(message))
                ev.set("filename", jsGlobal.wrap(source))
                ev.set("lineno", jsGlobal.wrap(lineno.toDouble()))
                ev.set("colno", jsGlobal.wrap(colno.toDouble()))
                ev.set("error", error)
            }
            if (!notCanceled) handled = true
        } else {
            val onErrorFn = windowObj.get("onerror", Scopable.OR_NULL) as? BaseFunction
            if (onErrorFn != null) {
                val res = try {
                    onErrorFn.call(
                        windowObj,
                        jsGlobal.wrap(message),
                        jsGlobal.wrap(source),
                        jsGlobal.wrap(lineno.toDouble()),
                        jsGlobal.wrap(colno.toDouble()),
                        error
                    )
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    Undefined
                }
                if (res.toBool()) {
                    handled = true
                }
            }
        }
        return handled
    }

    private fun loadAndExecuteModule(
        resolvedUrl: String,
        inlineSource: String?,
        deadlineCheck: (() -> Boolean)? = null
    ): GenericObject {
        moduleCache[resolvedUrl]?.let { cached ->
            lastExecutedModulePromise = moduleEvaluationPromises[resolvedUrl]
            return cached
        }
        if (deadlineCheck?.invoke() == true) {
            throw ModuleLoadBudgetExpiredException(resolvedUrl)
        }

        val rawSource = inlineSource ?: run {
            val fetcher = moduleFetcher
                ?: throw JSError.JavaException("TypeError", "No module fetcher configured for '$resolvedUrl'")
            val res = fetcher(resolvedUrl, resolvedUrl)
                ?: throw JSError.JavaException("TypeError", "Failed to fetch module '$resolvedUrl'")
            if (!res.ok) {
                throw JSError.JavaException("TypeError", "Failed to fetch module '$resolvedUrl' (status ${res.status})")
            }
            res.decodeUtf8Text()
        }

        val transformed = transformEsModule(rawSource, resolvedUrl)
        val namespaceObj = createModuleNamespaceObject()
        moduleCache[resolvedUrl] = namespaceObj
        evaluatingModules.add(resolvedUrl)

        var succeeded = false
        var deferredCleanup = false
        try {
            val depPromises = ArrayList<JSPromise.Instance>()
            // Topological post-order: execute all static dependencies before this module's body
            for (rawSpec in transformed.staticSpecifiers) {
                if (deadlineCheck?.invoke() == true) {
                    throw ModuleLoadBudgetExpiredException(resolvedUrl)
                }
                val depUrl = resolveModuleSpecifier(rawSpec, resolvedUrl)
                if (depUrl !in moduleCache && depUrl !in evaluatingModules) {
                    loadAndExecuteModule(depUrl, inlineSource = null, deadlineCheck = deadlineCheck)
                }
                moduleEvaluationPromises[depUrl]?.let { depPromises.add(it) }
            }
            if (deadlineCheck?.invoke() == true) {
                throw ModuleLoadBudgetExpiredException(resolvedUrl)
            }

            val moduleObj = GenericObject(jsGlobal).apply {
                set("id", jsGlobal.wrap(resolvedUrl))
                set("exports", namespaceObj)
            }
            val requireFn = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    val spec = params.getOrNull(0)?.toString().orEmpty()
                    val depUrl = resolveModuleSpecifier(spec, resolvedUrl)
                    return loadAndExecuteModule(depUrl, inlineSource = null)
                }
                override fun name(): String = "__njsRequire"
            }
            val dynamicImportFn = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    val spec = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                        ?: return rejectedPromise(JSError.JavaException("TypeError", "import() requires a specifier"))
                    return dynamicImport(spec, resolvedUrl)
                }
                override fun name(): String = "__njsDynamicImport"
            }
            val importMetaObj = GenericObject(jsGlobal).apply {
                set("url", jsGlobal.wrap(resolvedUrl))
                setHidden("resolve", object : AbstractFunction(jsGlobal) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        val spec = params.getOrNull(0)?.toString().orEmpty()
                        return jsGlobal.wrap(resolveModuleSpecifier(spec, resolvedUrl))
                    }
                    override fun name(): String = "import_meta_resolve"
                })
            }
            val reExportAllFn = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    val target = params.getOrNull(0) as? GenericObject ?: return Undefined
                    val depNs = params.getOrNull(1) ?: return Undefined
                    for (k in depNs.ownPropertyNames()) {
                        if (k == "default") continue
                        val getterFn = object : AbstractFunction(jsGlobal) {
                            override fun call(_this2: BaseObject, vararg p2: BaseObject): BaseObject = depNs.get(k)
                        }
                        val prop = BaseObject.ExtendedProperty(getterFn, null, enumerable = true).apply {
                            configurable = true
                        }
                        target.setProperty(k, prop)
                    }
                    return Undefined
                }
                override fun name(): String = "__njsReExportAll"
            }
            val reExportNamedFn = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    val target = params.getOrNull(0) as? GenericObject ?: return Undefined
                    val depNs = params.getOrNull(1) ?: return Undefined
                    val pairs = params.getOrNull(2) ?: return Undefined
                    val len = pairs.get("length").toInt().coerceAtLeast(0)
                    for (i in 0 until len) {
                        val pair = pairs.get(i)
                        val importedName = pair.get(0).toString()
                        val exportedName = pair.get(1).toString()
                        val getterFn = object : AbstractFunction(jsGlobal) {
                            override fun call(_this2: BaseObject, vararg p2: BaseObject): BaseObject = depNs.get(importedName)
                        }
                        val prop = BaseObject.ExtendedProperty(getterFn, null, enumerable = true).apply {
                            configurable = true
                        }
                        target.setProperty(exportedName, prop)
                    }
                    return Undefined
                }
                override fun name(): String = "__njsReExportNamed"
            }

            val preprocessed = preprocessScript(transformed.wrappedSource)
            val compiler = jsGlobal.compiler ?: RuntimeCompiler()
            val compiled = NjsCompileSync.withLock {
                compiler.compile(preprocessed, resolvedUrl, false)
            }
            val factoryFn = compiled.exec(jsGlobal, Scope(jsGlobal)) as? BaseFunction
                ?: throw JSError.JavaException("SyntaxError", "Failed to compile ES module '$resolvedUrl'")

            fun invokeFactory(): BaseObject = factoryFn.call(
                Undefined,
                moduleObj,
                namespaceObj,
                requireFn,
                importMetaObj,
                dynamicImportFn,
                reExportAllFn,
                reExportNamedFn
            )

            if (depPromises.isEmpty()) {
                val evalResult = invokeFactory()
                val evalPromise = if (transformed.hasTopLevelAwait) evalResult as? JSPromise.Instance else null
                if (evalPromise != null) {
                    deferredCleanup = true
                    moduleEvaluationPromises[resolvedUrl] = evalPromise
                    lastExecutedModulePromise = evalPromise
                    attachEvaluationCleanup(resolvedUrl, evalPromise)
                } else {
                    lastExecutedModulePromise = null
                }
            } else {
                val combinedPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                deferredCleanup = true
                moduleEvaluationPromises[resolvedUrl] = combinedPromise
                lastExecutedModulePromise = combinedPromise
                attachEvaluationCleanup(resolvedUrl, combinedPromise)
                awaitAllModulePromises(depPromises).then(
                    object : AbstractFunction(jsGlobal) {
                        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                            try {
                                val res = invokeFactory()
                                combinedPromise.resolve(res)
                            } catch (t: Throwable) {
                                combinedPromise.reject(toJsErrorObject(t))
                            }
                            return Undefined
                        }
                    },
                    object : AbstractFunction(jsGlobal) {
                        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                            combinedPromise.reject(params.getOrNull(0) ?: Undefined)
                            return Undefined
                        }
                    }
                )
            }
            succeeded = true
            return namespaceObj
        } finally {
            if (!deferredCleanup) {
                evaluatingModules.remove(resolvedUrl)
                if (!succeeded) {
                    moduleCache.remove(resolvedUrl)
                    moduleEvaluationPromises.remove(resolvedUrl)
                }
            }
        }
    }

    private fun attachEvaluationCleanup(resolvedUrl: String, evalPromise: JSPromise.Instance) {
        evalPromise.then(
            object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    evaluatingModules.remove(resolvedUrl)
                    moduleEvaluationPromises.remove(resolvedUrl)
                    return Undefined
                }
            },
            object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                    evaluatingModules.remove(resolvedUrl)
                    moduleEvaluationPromises.remove(resolvedUrl)
                    moduleCache.remove(resolvedUrl)
                    return Undefined
                }
            }
        )
    }

    private fun awaitAllModulePromises(promises: List<JSPromise.Instance>): JSPromise.Instance {
        val allPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        if (promises.isEmpty()) {
            allPromise.resolve(Undefined)
            return allPromise
        }
        var remaining = promises.size
        var settled = false
        for (p in promises) {
            p.then(
                object : AbstractFunction(jsGlobal) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        if (!settled) {
                            remaining--
                            if (remaining <= 0) {
                                settled = true
                                allPromise.resolve(Undefined)
                            }
                        }
                        return Undefined
                    }
                },
                object : AbstractFunction(jsGlobal) {
                    override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                        if (!settled) {
                            settled = true
                            allPromise.reject(params.getOrNull(0) ?: Undefined)
                        }
                        return Undefined
                    }
                }
            )
        }
        return allPromise
    }

    private fun createModuleNamespaceObject(): GenericObject {
        val ns = GenericObject(jsGlobal)
        ns.setPrototypeOf(null)
        val tagSym = jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance
        if (tagSym != null) {
            ns.set(tagSym, jsGlobal.wrap("Module"))
        }
        return ns
    }

    private fun transformEsModule(source: String, moduleUrl: String): TransformedModule {
        val staticDeps = LinkedHashSet<String>()
        try {
            val ast = parseAST(source, moduleUrl)
            for (seg in ast.code) {
                when (seg.type) {
                    Type.Import -> (seg.rhs as? ParsedImport)?.let { imp ->
                        if (!imp.isTypeOnly && imp.source.isNotEmpty()) staticDeps.add(imp.source)
                    }
                    Type.Export -> (seg.rhs as? ParsedExport)?.let { exp ->
                        if (!exp.isTypeOnly && !exp.source.isNullOrEmpty()) staticDeps.add(exp.source!!)
                    }
                    else -> Unit
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            // Fall through to lexer-aware rewriter which will also collect specifiers or surface SyntaxError
        }

        val bodyOut = StringBuilder(source.length + 128)
        val hoistedExports = StringBuilder()
        val epilogueExports = StringBuilder()
        val impCounterRef = intArrayOf(0)

        transformModuleSegment(
            source = source,
            staticDeps = staticDeps,
            bodyOut = bodyOut,
            hoistedExports = hoistedExports,
            epilogueExports = epilogueExports,
            allowModuleStatements = true,
            impCounterRef = impCounterRef
        )

        val hasTopLevelAwait = NjsEs6Preprocessor.hasTopLevelAwait(bodyOut.toString())
        val wrapped = buildString(bodyOut.length + hoistedExports.length + epilogueExports.length + 220) {
            if (hasTopLevelAwait) {
                append("(async function(__njsModule, __njsExports, __njsRequire, __njsImportMeta, __njsDynamicImport, __njsReExportAll, __njsReExportNamed) {\n")
            } else {
                append("(function(__njsModule, __njsExports, __njsRequire, __njsImportMeta, __njsDynamicImport, __njsReExportAll, __njsReExportNamed) {\n")
            }
            append("\"use strict\";\n")
            if (!hasTopLevelAwait) {
                append(hoistedExports)
            }
            append(bodyOut)
            append('\n')
            if (hasTopLevelAwait) {
                append(hoistedExports)
            }
            append(epilogueExports)
            append("})")
        }
        return TransformedModule(staticDeps.toList(), wrapped, hasTopLevelAwait)
    }

    private fun transformModuleSegment(
        source: String,
        staticDeps: MutableSet<String>,
        bodyOut: StringBuilder,
        hoistedExports: StringBuilder,
        epilogueExports: StringBuilder,
        allowModuleStatements: Boolean,
        impCounterRef: IntArray
    ) {
        var i = 0
        val len = source.length
        var braceDepth = 0
        var parenDepth = 0
        var bracketDepth = 0
        var lastSigChar = ';'
        var lastIdent = ""

        while (i < len) {
            val c = source[i]
            // Line comment
            if (c == '/' && i + 1 < len && source[i + 1] == '/') {
                val end = source.indexOf('\n', i + 2).let { if (it < 0) len else it }
                bodyOut.append(source, i, end)
                i = end
                continue
            }
            // Block comment
            if (c == '/' && i + 1 < len && source[i + 1] == '*') {
                val end = source.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                bodyOut.append(source, i, end)
                i = end
                continue
            }
            // Quoted string
            if (c == '\'' || c == '"') {
                val end = scanQuotedStringEnd(source, i, c)
                bodyOut.append(source, i, end)
                i = end
                lastSigChar = c
                lastIdent = ""
                continue
            }
            // Template literal
            if (c == '`') {
                val end = scanTemplateLiteralEnd(source, i)
                bodyOut.append(source, i, end)
                i = end
                lastSigChar = '`'
                lastIdent = ""
                continue
            }
            // Regex literal
            if (c == '/' && canStartRegex(lastSigChar, lastIdent)) {
                val end = scanRegexLiteralEnd(source, i)
                bodyOut.append(source, i, end)
                i = end
                lastSigChar = '/'
                lastIdent = ""
                continue
            }

            if (c == '{') { braceDepth++; bodyOut.append(c); i++; lastSigChar = c; lastIdent = ""; continue }
            if (c == '}') { braceDepth = (braceDepth - 1).coerceAtLeast(0); bodyOut.append(c); i++; lastSigChar = c; lastIdent = ""; continue }
            if (c == '(') { parenDepth++; bodyOut.append(c); i++; lastSigChar = c; lastIdent = ""; continue }
            if (c == ')') { parenDepth = (parenDepth - 1).coerceAtLeast(0); bodyOut.append(c); i++; lastSigChar = c; lastIdent = ""; continue }
            if (c == '[') { bracketDepth++; bodyOut.append(c); i++; lastSigChar = c; lastIdent = ""; continue }
            if (c == ']') { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); bodyOut.append(c); i++; lastSigChar = c; lastIdent = ""; continue }

            // Check `import` keyword (either `import.meta`, `import(...)`, or top-level `import ...`)
            if (c == 'i' && source.startsWith("import", i) &&
                (i == 0 || !isIdentPart(source[i - 1])) &&
                (i + 6 >= len || !isIdentPart(source[i + 6])) &&
                lastSigChar != '.'
            ) {
                val afterKw = skipWsAndComments(source, i + 6)
                if (afterKw < len && source[afterKw] == '.') {
                    val afterDot = skipWsAndComments(source, afterKw + 1)
                    if (source.startsWith("meta", afterDot) && (afterDot + 4 >= len || !isIdentPart(source[afterDot + 4]))) {
                        bodyOut.append("__njsImportMeta")
                        i = afterDot + 4
                        lastSigChar = 'a'
                        lastIdent = "__njsImportMeta"
                        continue
                    }
                }
                if (afterKw < len && source[afterKw] == '(') {
                    bodyOut.append("__njsDynamicImport")
                    i = afterKw
                    lastSigChar = 't'
                    lastIdent = "__njsDynamicImport"
                    continue
                }
                if (allowModuleStatements && braceDepth == 0 && parenDepth == 0 && bracketDepth == 0) {
                    val stmtEnd = scanModuleStatementEnd(source, i)
                    val stmtText = source.substring(i, stmtEnd)
                    val rewritten = rewriteImportStatement(stmtText, impCounterRef[0]++, staticDeps)
                    bodyOut.append(rewritten)
                    i = stmtEnd
                    lastSigChar = ';'
                    lastIdent = ""
                    continue
                }
            }

            // Check top-level `export` keyword
            if (allowModuleStatements && braceDepth == 0 && parenDepth == 0 && bracketDepth == 0 &&
                c == 'e' && source.startsWith("export", i) &&
                (i == 0 || !isIdentPart(source[i - 1])) &&
                (i + 6 >= len || !isIdentPart(source[i + 6])) &&
                lastSigChar != '.'
            ) {
                val stmtEnd = scanExportStatementEnd(source, i)
                val stmtText = source.substring(i, stmtEnd)
                rewriteExportStatement(stmtText, impCounterRef, staticDeps, bodyOut, hoistedExports, epilogueExports)
                i = stmtEnd
                lastSigChar = ';'
                lastIdent = ""
                continue
            }

            if (isIdentStart(c)) {
                var end = i + 1
                while (end < len && isIdentPart(source[end])) end++
                val word = source.substring(i, end)
                bodyOut.append(word)
                lastIdent = word
                lastSigChar = word.last()
                i = end
                continue
            }

            bodyOut.append(c)
            if (!c.isWhitespace()) {
                lastSigChar = c
                lastIdent = ""
            }
            i++
        }
    }

    private fun rewriteImportStatement(
        stmtText: String,
        impIndex: Int,
        staticDeps: MutableSet<String>
    ): String {
        val trimmed = stmtText.trim().removeSuffix(";").trim()
        val body = trimmed.removePrefix("import").trim()
        if (body.startsWith("'") || body.startsWith("\"")) {
            val spec = unquoteStringLiteral(body)
            staticDeps.add(spec)
            return "__njsRequire(${quoteJsString(spec)});"
        }
        val fromIdx = findTopLevelFromKeyword(body)
        if (fromIdx < 0) return stmtText
        val clause = body.substring(0, fromIdx).trim()
        val specPart = body.substring(fromIdx + 4).trim()
        val spec = unquoteStringLiteral(specPart)
        staticDeps.add(spec)
        val tmpVar = "__njsImp_$impIndex"
        val sb = StringBuilder()
        sb.append("const ").append(tmpVar).append(" = __njsRequire(").append(quoteJsString(spec)).append(");")
        if (clause.startsWith("*")) {
            val nsAlias = clause.substringAfter("as").trim()
            if (nsAlias.isNotEmpty()) {
                sb.append(" const ").append(nsAlias).append(" = ").append(tmpVar).append(";")
            }
            return sb.toString()
        }
        val braceStart = clause.indexOf('{')
        if (braceStart >= 0) {
            val defaultPart = clause.substring(0, braceStart).trim().trimEnd(',').trim()
            if (defaultPart.isNotEmpty()) {
                sb.append(" const ").append(defaultPart).append(" = ").append(tmpVar).append("[\"default\"];")
            }
            val braceEnd = clause.lastIndexOf('}')
            if (braceEnd > braceStart) {
                val specList = clause.substring(braceStart + 1, braceEnd)
                for (entry in specList.split(',')) {
                    val item = entry.trim()
                    if (item.isEmpty()) continue
                    val asMatch = Regex("^([A-Za-z_\$][A-Za-z0-9_\$]*)\\s+as\\s+([A-Za-z_\$][A-Za-z0-9_\$]*)$").matchEntire(item)
                    if (asMatch != null) {
                        sb.append(" const ").append(asMatch.groupValues[2]).append(" = ").append(tmpVar).append(".").append(asMatch.groupValues[1]).append(";")
                    } else {
                        sb.append(" const ").append(item).append(" = ").append(tmpVar).append(".").append(item).append(";")
                    }
                }
            }
            return sb.toString()
        }
        val starIdx = clause.indexOf('*')
        if (starIdx > 0) {
            val defaultPart = clause.substring(0, starIdx).trim().trimEnd(',').trim()
            val nsAlias = clause.substring(starIdx + 1).substringAfter("as").trim()
            if (defaultPart.isNotEmpty()) {
                sb.append(" const ").append(defaultPart).append(" = ").append(tmpVar).append("[\"default\"];")
            }
            if (nsAlias.isNotEmpty()) {
                sb.append(" const ").append(nsAlias).append(" = ").append(tmpVar).append(";")
            }
            return sb.toString()
        }
        if (clause.isNotEmpty()) {
            sb.append(" const ").append(clause).append(" = ").append(tmpVar).append("[\"default\"];")
        }
        return sb.toString()
    }

    private fun rewriteExportStatement(
        stmtText: String,
        impCounterRef: IntArray,
        staticDeps: MutableSet<String>,
        bodyOut: StringBuilder,
        hoistedExports: StringBuilder,
        epilogueExports: StringBuilder
    ) {
        val raw = stmtText.trim()
        val afterExport = raw.removePrefix("export").trim()
        val noSemi = afterExport.removeSuffix(";").trim()

        fun emitRewritten(snippet: String) {
            transformModuleSegment(
                source = snippet,
                staticDeps = staticDeps,
                bodyOut = bodyOut,
                hoistedExports = hoistedExports,
                epilogueExports = epilogueExports,
                allowModuleStatements = false,
                impCounterRef = impCounterRef
            )
        }

        // export default ...
        if (afterExport.startsWith("default") && (afterExport.length == 7 || !isIdentPart(afterExport[7]))) {
            val rest = noSemi.removePrefix("default").trim()
            val fnMatch = Regex("^(async\\s+)?function\\s*(\\*\\s*)?([A-Za-z_\$][A-Za-z0-9_\$]*)?\\s*\\(").find(rest)
            if (fnMatch != null && fnMatch.groupValues[3].isNotEmpty()) {
                val fnName = fnMatch.groupValues[3]
                emitRewritten(rest)
                bodyOut.append('\n')
                hoistedExports.append(liveExportBinding("default", fnName))
                return
            }
            val clsMatch = Regex("^class\\s+([A-Za-z_\$][A-Za-z0-9_\$]*)").find(rest)
            if (clsMatch != null) {
                val clsName = clsMatch.groupValues[1]
                emitRewritten(rest)
                bodyOut.append('\n')
                epilogueExports.append(liveExportBinding("default", clsName))
                return
            }
            bodyOut.append("__njsExports[\"default\"] = (")
            emitRewritten(rest)
            bodyOut.append(");\n")
            return
        }

        // export * [as ns] from "spec"
        if (afterExport.startsWith("*")) {
            val fromIdx = findTopLevelFromKeyword(noSemi)
            if (fromIdx > 0) {
                val beforeFrom = noSemi.substring(0, fromIdx).trim()
                val spec = unquoteStringLiteral(noSemi.substring(fromIdx + 4).trim())
                staticDeps.add(spec)
                val nsAlias = if (beforeFrom.contains("as")) beforeFrom.substringAfter("as").trim() else null
                if (!nsAlias.isNullOrEmpty()) {
                    bodyOut.append("__njsExports.").append(nsAlias).append(" = __njsRequire(").append(quoteJsString(spec)).append(");\n")
                } else {
                    bodyOut.append("__njsReExportAll(__njsExports, __njsRequire(").append(quoteJsString(spec)).append("));\n")
                }
                return
            }
        }

        // export { ... } [from "spec"]
        if (afterExport.startsWith("{")) {
            val closeBrace = noSemi.indexOf('}')
            if (closeBrace > 0) {
                val specList = noSemi.substring(1, closeBrace)
                val tail = noSemi.substring(closeBrace + 1).trim()
                val pairs = ArrayList<Pair<String, String>>()
                for (entry in specList.split(',')) {
                    val item = entry.trim()
                    if (item.isEmpty()) continue
                    val asMatch = Regex("^([A-Za-z_\$][A-Za-z0-9_\$]*)\\s+as\\s+([A-Za-z_\$][A-Za-z0-9_\$]*)$").matchEntire(item)
                    if (asMatch != null) {
                        pairs.add(asMatch.groupValues[1] to asMatch.groupValues[2])
                    } else {
                        pairs.add(item to item)
                    }
                }
                if (tail.startsWith("from")) {
                    val spec = unquoteStringLiteral(tail.removePrefix("from").trim())
                    staticDeps.add(spec)
                    val pairArrJs = pairs.joinToString(", ") { (l, e) -> "[${quoteJsString(l)}, ${quoteJsString(e)}]" }
                    bodyOut.append("__njsReExportNamed(__njsExports, __njsRequire(").append(quoteJsString(spec)).append("), [").append(pairArrJs).append("]);\n")
                } else {
                    for ((localName, exportedName) in pairs) {
                        epilogueExports.append(liveExportBinding(exportedName, localName))
                    }
                }
                return
            }
        }

        // export [async] function [*] name(...) { ... }
        val fnDeclMatch = Regex("^(async\\s+)?function\\s*(\\*\\s*)?([A-Za-z_\$][A-Za-z0-9_\$]*)\\s*\\(").find(afterExport)
        if (fnDeclMatch != null) {
            val fnName = fnDeclMatch.groupValues[3]
            emitRewritten(afterExport)
            bodyOut.append('\n')
            hoistedExports.append(liveExportBinding(fnName, fnName))
            return
        }

        // export class Name ...
        val clsDeclMatch = Regex("^class\\s+([A-Za-z_\$][A-Za-z0-9_\$]*)").find(afterExport)
        if (clsDeclMatch != null) {
            val clsName = clsDeclMatch.groupValues[1]
            emitRewritten(afterExport)
            bodyOut.append('\n')
            bodyOut.append(liveExportBinding(clsName, clsName))
            return
        }

        // export var/let/const ...
        if (afterExport.startsWith("const ") || afterExport.startsWith("let ") || afterExport.startsWith("var ")) {
            emitRewritten(afterExport)
            bodyOut.append('\n')
            for (name in extractDeclaredNames(noSemi)) {
                bodyOut.append(liveExportBinding(name, name))
            }
            return
        }

        emitRewritten(afterExport)
        bodyOut.append('\n')
    }

    private fun liveExportBinding(exportedName: String, localExpr: String): String =
        "Object.defineProperty(__njsExports, ${quoteJsString(exportedName)}, { enumerable: true, configurable: true, get: function() { return $localExpr; } });\n"

    private fun extractDeclaredNames(declWithoutSemi: String): List<String> {
        val afterKw = declWithoutSemi.substringAfter(' ').trim()
        val out = ArrayList<String>()
        var i = 0
        val n = afterKw.length
        var depth = 0
        var inQuote: Char? = null

        fun addTargetIdentifiers(target: String) {
            val trimmed = target.trim()
            if (trimmed.isEmpty()) return
            if (trimmed.startsWith("{")) {
                val inner = trimmed.removeSurrounding("{", "}")
                for (part in splitTopLevelCommas(inner)) {
                    val noDef = stripTopLevelDefault(part)
                    val afterColon = if (':' in noDef) noDef.substringAfter(':').trim() else noDef
                    val clean = afterColon.removePrefix("...").trim()
                    if (clean.startsWith("{") || clean.startsWith("[")) {
                        addTargetIdentifiers(clean)
                    } else if (clean.isNotEmpty() && isValidIdent(clean)) {
                        out.add(clean)
                    }
                }
            } else if (trimmed.startsWith("[")) {
                val inner = trimmed.removeSurrounding("[", "]")
                for (part in splitTopLevelCommas(inner)) {
                    val noDef = stripTopLevelDefault(part).removePrefix("...").trim()
                    if (noDef.startsWith("{") || noDef.startsWith("[")) {
                        addTargetIdentifiers(noDef)
                    } else if (noDef.isNotEmpty() && isValidIdent(noDef)) {
                        out.add(noDef)
                    }
                }
            } else if (isValidIdent(trimmed)) {
                out.add(trimmed)
            }
        }

        val declarators = splitTopLevelCommas(afterKw)
        for (d in declarators) {
            var eqIdx = -1
            var dDepth = 0
            inQuote = null
            i = 0
            while (i < d.length) {
                val ch = d[i]
                if (inQuote != null) {
                    if (ch == '\\') { i += 2; continue }
                    if (ch == inQuote) inQuote = null
                    i++; continue
                }
                if (ch == '\'' || ch == '"') { inQuote = ch; i++; continue }
                if (ch == '{' || ch == '[' || ch == '(') dDepth++
                else if (ch == '}' || ch == ']' || ch == ')') dDepth = (dDepth - 1).coerceAtLeast(0)
                else if (ch == '=' && dDepth == 0) { eqIdx = i; break }
                i++
            }
            val lhs = if (eqIdx >= 0) d.substring(0, eqIdx) else d
            addTargetIdentifiers(lhs)
        }
        return out
    }

    private fun splitTopLevelCommas(text: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var quote: Char? = null
        var start = 0
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == '\\') { i += 2; continue }
                if (ch == quote) quote = null
                i++; continue
            }
            if (ch == '\'' || ch == '"' || ch == '`') { quote = ch; i++; continue }
            when (ch) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> depth = (depth - 1).coerceAtLeast(0)
                ',' -> if (depth == 0) {
                    out.add(text.substring(start, i).trim())
                    start = i + 1
                }
            }
            i++
        }
        out.add(text.substring(start).trim())
        return out
    }

    private fun stripTopLevelDefault(text: String): String {
        var depth = 0
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == '\\') { i += 2; continue }
                if (ch == quote) quote = null
                i++; continue
            }
            if (ch == '\'' || ch == '"' || ch == '`') { quote = ch; i++; continue }
            when (ch) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> depth = (depth - 1).coerceAtLeast(0)
                '=' -> if (depth == 0) return text.substring(0, i).trim()
            }
            i++
        }
        return text.trim()
    }

    private fun findTopLevelFromKeyword(text: String): Int {
        var depth = 0
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == '\\') { i += 2; continue }
                if (ch == quote) quote = null
                i++; continue
            }
            if (ch == '\'' || ch == '"') { quote = ch; i++; continue }
            when (ch) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> depth = (depth - 1).coerceAtLeast(0)
                'f' -> if (depth == 0 && text.startsWith("from", i) &&
                    (i == 0 || !isIdentPart(text[i - 1])) &&
                    (i + 4 >= text.length || !isIdentPart(text[i + 4]))
                ) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun scanModuleStatementEnd(source: String, start: Int): Int {
        var i = start
        val len = source.length
        var depth = 0
        while (i < len) {
            val ch = source[i]
            if (ch == '\'' || ch == '"') { i = scanQuotedStringEnd(source, i, ch); continue }
            if (ch == '/' && i + 1 < len && source[i + 1] == '/') {
                i = source.indexOf('\n', i + 2).let { if (it < 0) len else it }
                continue
            }
            if (ch == '/' && i + 1 < len && source[i + 1] == '*') {
                i = source.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                continue
            }
            when (ch) {
                '{', '(', '[' -> depth++
                '}', ')', ']' -> depth = (depth - 1).coerceAtLeast(0)
                ';' -> if (depth == 0) return i + 1
                '\n' -> if (depth == 0 && endsImportLikeStatement(source.substring(start, i))) return i
            }
            i++
        }
        return len
    }

    private fun scanExportStatementEnd(source: String, start: Int): Int {
        var i = skipWsAndComments(source, start + 6)
        val len = source.length
        if (source.startsWith("default", i) && (i + 7 >= len || !isIdentPart(source[i + 7]))) {
            val afterDef = skipWsAndComments(source, i + 7)
            if (source.startsWith("function", afterDef) || source.startsWith("async", afterDef) || source.startsWith("class", afterDef)) {
                return scanBlockDeclarationEnd(source, afterDef)
            }
        }
        if (source.startsWith("function", i) || source.startsWith("async", i) || source.startsWith("class", i)) {
            return scanBlockDeclarationEnd(source, i)
        }
        var depth = 0
        while (i < len) {
            val ch = source[i]
            if (ch == '\'' || ch == '"') { i = scanQuotedStringEnd(source, i, ch); continue }
            if (ch == '`') { i = scanTemplateLiteralEnd(source, i); continue }
            if (ch == '/' && i + 1 < len && source[i + 1] == '/') {
                i = source.indexOf('\n', i + 2).let { if (it < 0) len else it }
                continue
            }
            if (ch == '/' && i + 1 < len && source[i + 1] == '*') {
                i = source.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                continue
            }
            when (ch) {
                '{', '(', '[' -> depth++
                '}', ')', ']' -> depth = (depth - 1).coerceAtLeast(0)
                ';' -> if (depth == 0) return i + 1
                '\n' -> if (depth == 0 && endsStatementOnNewline(source, start, i)) return i
            }
            i++
        }
        return len
    }

    private fun scanBlockDeclarationEnd(source: String, start: Int): Int {
        var i = start
        val len = source.length
        var depth = 0
        var seenOpenBrace = false
        while (i < len) {
            val ch = source[i]
            if (ch == '\'' || ch == '"') { i = scanQuotedStringEnd(source, i, ch); continue }
            if (ch == '`') { i = scanTemplateLiteralEnd(source, i); continue }
            if (ch == '/' && i + 1 < len && source[i + 1] == '/') {
                i = source.indexOf('\n', i + 2).let { if (it < 0) len else it }
                continue
            }
            if (ch == '/' && i + 1 < len && source[i + 1] == '*') {
                i = source.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                continue
            }
            if (ch == '{') {
                seenOpenBrace = true
                depth++
            } else if (ch == '}') {
                depth = (depth - 1).coerceAtLeast(0)
                if (seenOpenBrace && depth == 0) return i + 1
            }
            i++
        }
        return len
    }

    private fun endsImportLikeStatement(prefix: String): Boolean {
        val t = prefix.trimEnd()
        return t.endsWith("'") || t.endsWith("\"")
    }

    private fun endsStatementOnNewline(source: String, start: Int, newlineIdx: Int): Boolean {
        val chunk = source.substring(start, newlineIdx).trimEnd()
        if (chunk.isEmpty()) return false
        val last = chunk.last()
        if (last == ',' || last == '+' || last == '-' || last == '*' || last == '/' ||
            last == '=' || last == '.' || last == '(' || last == '[' || last == '{' ||
            last == '?' || last == ':' || last == '&' || last == '|'
        ) {
            return false
        }
        val nextPos = skipWsAndComments(source, newlineIdx + 1)
        if (nextPos < source.length) {
            val nextChar = source[nextPos]
            if (nextChar == '.' || nextChar == ',' || nextChar == '?' || nextChar == ':' || nextChar == ')' || nextChar == ']') {
                return false
            }
            if (source.startsWith("from", nextPos) && (nextPos + 4 >= source.length || !isIdentPart(source[nextPos + 4]))) {
                return false
            }
        }
        return true
    }

    private fun matchSpecifierMap(specifier: String, map: Map<String, String>): String? {
        map[specifier]?.let { return it }
        var bestPrefix: String? = null
        var bestTarget: String? = null
        for ((k, v) in map) {
            if (k.endsWith("/") && specifier.startsWith(k)) {
                if (bestPrefix == null || k.length > bestPrefix.length) {
                    bestPrefix = k
                    bestTarget = v
                }
            }
        }
        if (bestPrefix != null && bestTarget != null) {
            val suffix = specifier.substring(bestPrefix.length)
            return if (bestTarget.endsWith("/")) "$bestTarget$suffix" else "$bestTarget/$suffix"
        }
        return null
    }

    private fun resolveAddressForImportMap(address: String, baseUrl: String): String {
        return if (isExplicitUrl(address)) normalizeUrlString(address) else resolveUrlAgainstBase(address, baseUrl)
    }

    private fun resolveUrlAgainstBase(specifier: String, baseUrl: String): String {
        engine?.resourceLoader?.let { loader ->
            return loader.resolveUrl(specifier, baseUrl)
        }
        if (isExplicitUrl(specifier)) return specifier
        val cleanBase = baseUrl.substringBefore('#').substringBefore('?')
        val schemeEnd = cleanBase.indexOf("://")
        return if (schemeEnd >= 0) {
            val authEnd = cleanBase.indexOf('/', schemeEnd + 3)
            val origin = if (authEnd >= 0) cleanBase.substring(0, authEnd) else cleanBase
            val basePath = if (authEnd >= 0) cleanBase.substring(authEnd) else "/"
            val dir = if (basePath.endsWith("/")) basePath else basePath.substringBeforeLast('/', "") + "/"
            val combined = if (specifier.startsWith("/")) specifier else "$dir$specifier"
            "$origin${normalizePathSegments(combined)}"
        } else {
            val dir = if (cleanBase.endsWith("/")) cleanBase else cleanBase.substringBeforeLast('/', "") + "/"
            normalizePathSegments(if (specifier.startsWith("/")) specifier else "$dir$specifier")
        }
    }

    private fun normalizePathSegments(path: String): String {
        val parts = ArrayList<String>()
        for (seg in path.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return "/" + parts.joinToString("/")
    }

    private fun normalizeUrlString(url: String): String =
        url.trim().ifEmpty { "about:blank" }

    private fun isRelativeOrUrlSpecifier(spec: String): Boolean =
        spec.startsWith("./") || spec.startsWith("../") || spec.startsWith("/") || isExplicitUrl(spec)

    private fun isExplicitUrl(spec: String): Boolean =
        spec.startsWith("http://", ignoreCase = true) ||
            spec.startsWith("https://", ignoreCase = true) ||
            spec.startsWith("file://", ignoreCase = true) ||
            spec.startsWith("data:", ignoreCase = true) ||
            spec.startsWith("blob:", ignoreCase = true)

    private fun currentBaseUrl(): String =
        engine?.resolveDocumentBaseUrl() ?: engine?.document?.url ?: "about:blank"

    private fun handleExecutionThrowable(t: Throwable, sourceUrl: String) {
        val jsErr = toJsErrorObject(t)
        val msg = when (t) {
            is JSError.JavaException -> "${t.type}: ${t.underlyingMessage ?: ""}"
            is NJSException -> "${t.type}: ${t.msg}"
            is JSError.Thrown -> t.what.toString()
            else -> t.message ?: t::class.simpleName ?: "Module Error"
        }
        dispatchWindowError(msg, sourceUrl, 0, 0, jsErr)
    }

    private fun toJsErrorObject(t: Throwable): BaseObject {
        if (t is JSError.Thrown) return t.what
        return jsGlobal.wrap(t)
    }

    private fun rejectedPromise(t: Throwable): JSPromise.Instance =
        JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { reject(toJsErrorObject(t)) }

    private fun unquoteStringLiteral(raw: String): String {
        val t = raw.trim()
        if (t.length >= 2 && ((t.startsWith("'") && t.endsWith("'")) || (t.startsWith("\"") && t.endsWith("\"")))) {
            return t.substring(1, t.length - 1)
        }
        return t
    }

    private fun quoteJsString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun isIdentStart(c: Char): Boolean =
        c == '_' || c == '$' || (c in 'a'..'z') || (c in 'A'..'Z')

    private fun isIdentPart(c: Char): Boolean =
        isIdentStart(c) || (c in '0'..'9')

    private fun isValidIdent(s: String): Boolean =
        s.isNotEmpty() && isIdentStart(s[0]) && s.all { isIdentPart(it) }

    private fun skipWsAndComments(src: String, start: Int): Int {
        var i = start
        val len = src.length
        while (i < len) {
            val c = src[i]
            if (c.isWhitespace()) { i++; continue }
            if (c == '/' && i + 1 < len && src[i + 1] == '/') {
                i = src.indexOf('\n', i + 2).let { if (it < 0) len else it + 1 }
                continue
            }
            if (c == '/' && i + 1 < len && src[i + 1] == '*') {
                i = src.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
                continue
            }
            break
        }
        return i
    }

    private fun scanQuotedStringEnd(src: String, start: Int, quote: Char): Int {
        var i = start + 1
        while (i < src.length) {
            val ch = src[i]
            if (ch == '\\') { i += 2; continue }
            if (ch == quote) return i + 1
            i++
        }
        return src.length
    }

    private fun scanTemplateLiteralEnd(src: String, start: Int): Int {
        var i = start + 1
        while (i < src.length) {
            val ch = src[i]
            if (ch == '\\') { i += 2; continue }
            if (ch == '`') return i + 1
            if (ch == '$' && i + 1 < src.length && src[i + 1] == '{') {
                i += 2
                var depth = 1
                while (i < src.length && depth > 0) {
                    val ec = src[i]
                    if (ec == '\'' || ec == '"') { i = scanQuotedStringEnd(src, i, ec); continue }
                    if (ec == '`') { i = scanTemplateLiteralEnd(src, i); continue }
                    if (ec == '{') depth++
                    else if (ec == '}') depth--
                    i++
                }
                continue
            }
            i++
        }
        return src.length
    }

    private fun canStartRegex(lastSigChar: Char, lastIdent: String): Boolean {
        if (lastIdent in setOf("return", "throw", "case", "else", "do", "typeof", "void", "delete", "await", "yield", "in", "instanceof")) {
            return true
        }
        return lastSigChar in charArrayOf(';', '{', '(', '[', ',', '=', ':', '?', '!', '&', '|', '^', '~', '+', '-', '*', '%', '<', '>', '/')
    }

    private fun scanRegexLiteralEnd(src: String, start: Int): Int {
        var i = start + 1
        var inClass = false
        while (i < src.length) {
            val ch = src[i]
            if (ch == '\\') { i += 2; continue }
            if (ch == '[') inClass = true
            else if (ch == ']') inClass = false
            else if (ch == '/' && !inClass) {
                i++
                while (i < src.length && src[i] in charArrayOf('d', 'g', 'i', 'm', 's', 'u', 'v', 'y')) i++
                return i
            } else if (ch == '\n' || ch == '\r') {
                return start + 1
            }
            i++
        }
        return src.length
    }

    private fun parseJsonObject(json: String): Map<String, Any?> {
        var pos = 0
        val len = json.length

        fun skipWs() {
            while (pos < len && json[pos].isWhitespace()) pos++
        }

        fun parseString(): String {
            if (pos >= len || json[pos] != '"') {
                throw JSError.JavaException("SyntaxError", "Invalid importmap JSON: expected string at $pos")
            }
            pos++
            val sb = StringBuilder()
            while (pos < len) {
                val ch = json[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= len) break
                        when (val esc = json[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = if (pos + 4 <= len) json.substring(pos, pos + 4).toIntOrNull(16) else null
                                if (hex != null) {
                                    sb.append(hex.toChar())
                                    pos += 4
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw JSError.JavaException("SyntaxError", "Invalid importmap JSON: unterminated string")
        }

        fun parseValue(): Any? {
            skipWs()
            if (pos >= len) throw JSError.JavaException("SyntaxError", "Unexpected end of importmap JSON")
            return when (json[pos]) {
                '{' -> {
                    pos++
                    val map = LinkedHashMap<String, Any?>()
                    skipWs()
                    if (pos < len && json[pos] == '}') {
                        pos++
                        return map
                    }
                    while (pos < len) {
                        skipWs()
                        val k = parseString()
                        skipWs()
                        if (pos >= len || json[pos] != ':') {
                            throw JSError.JavaException("SyntaxError", "Invalid importmap JSON: expected ':'")
                        }
                        pos++
                        val v = parseValue()
                        map[k] = v
                        skipWs()
                        if (pos < len && json[pos] == ',') {
                            pos++
                            continue
                        }
                        if (pos < len && json[pos] == '}') {
                            pos++
                            break
                        }
                        throw JSError.JavaException("SyntaxError", "Invalid importmap JSON: expected ',' or '}'")
                    }
                    map
                }
                '[' -> {
                    pos++
                    val list = ArrayList<Any?>()
                    skipWs()
                    if (pos < len && json[pos] == ']') {
                        pos++
                        return list
                    }
                    while (pos < len) {
                        list.add(parseValue())
                        skipWs()
                        if (pos < len && json[pos] == ',') { pos++; continue }
                        if (pos < len && json[pos] == ']') { pos++; break }
                        throw JSError.JavaException("SyntaxError", "Invalid importmap JSON array")
                    }
                    list
                }
                '"' -> parseString()
                't' -> if (json.startsWith("true", pos)) { pos += 4; true } else throw JSError.JavaException("SyntaxError", "Invalid JSON token")
                'f' -> if (json.startsWith("false", pos)) { pos += 5; false } else throw JSError.JavaException("SyntaxError", "Invalid JSON token")
                'n' -> if (json.startsWith("null", pos)) { pos += 4; null } else throw JSError.JavaException("SyntaxError", "Invalid JSON token")
                else -> {
                    val numStart = pos
                    while (pos < len && (json[pos] in '0'..'9' || json[pos] in charArrayOf('-', '+', '.', 'e', 'E'))) pos++
                    if (pos == numStart) throw JSError.JavaException("SyntaxError", "Unexpected JSON char '${json[pos]}'")
                    json.substring(numStart, pos).toDoubleOrNull() ?: 0.0
                }
            }
        }

        val root = parseValue()
        @Suppress("UNCHECKED_CAST")
        return root as? Map<String, Any?>
            ?: throw JSError.JavaException("TypeError", "Import map top-level value must be a JSON object")
    }
}
