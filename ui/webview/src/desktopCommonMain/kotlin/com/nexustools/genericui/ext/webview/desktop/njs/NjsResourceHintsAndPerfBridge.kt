package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import com.nexustools.njs.runtime.currentTimeMillis

/**
 * Implements HTML Resource Hints (`<link rel="preload" | "prefetch" | "preconnect" | "dns-prefetch" |
 * "modulepreload" | "canonical">`, `relList.supports(token)`) and full W3C Performance Timeline /
 * User Timing / Navigation Timing / Resource Timing / `PerformanceObserver` APIs:
 * - `performance.now()` (unified monotonic high-resolution milliseconds via [NjsEventScheduler.nowMs])
 * - `performance.timeOrigin` (epoch milliseconds captured at runtime origin)
 * - `performance.mark(name, options?)`, `measure(name, startOrOptions?, endMark?)`,
 *   `clearMarks(name?)`, `clearMeasures(name?)`, `clearResourceTimings()`
 * - `performance.getEntries()`, `getEntriesByType(type)`, `getEntriesByName(name, type?)`
 * - `PerformanceEntry`, `PerformanceMark`, `PerformanceMeasure`, `PerformanceNavigationTiming`,
 *   `PerformanceResourceTiming`, and `PerformanceObserver` (`observe({ entryTypes / type, buffered })`,
 *   `disconnect()`, `takeRecords()`).
 */
class NjsResourceHintsAndPerfBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine? = null,
    private val scheduler: NjsEventScheduler? = null,
    private val windowObj: GenericObject = jsGlobal,
    private val onResourceHint: ((rel: String, href: String, asType: String?, crossorigin: String?) -> Unit)? = null
) {
    companion object {
        val SUPPORTED_LINK_REL_TOKENS: Set<String> = setOf(
            "stylesheet",
            "icon",
            "preload",
            "prefetch",
            "preconnect",
            "dns-prefetch",
            "modulepreload",
            "canonical"
        )
        private val RESOURCE_HINT_RELS: Set<String> = setOf(
            "preload",
            "prefetch",
            "preconnect",
            "dns-prefetch",
            "modulepreload",
            "canonical"
        )
        private val SUPPORTED_ENTRY_TYPES: List<String> = listOf(
            "mark",
            "measure",
            "navigation",
            "resource",
            "paint",
            "longtask",
            "element",
            "layout-shift",
            "largest-contentful-paint",
            "first-input",
            "event"
        )
        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    data class ResourceHintRecord(
        val rel: String,
        val href: String,
        val asType: String?,
        val crossorigin: String?
    )

    private class PerfEntryBox(
        val name: String,
        val entryType: String,
        val startTime: Double,
        val duration: Double,
        val jsObject: GenericObject
    )

    private inner class ObserverBinding(
        val jsObserver: GenericObject,
        val callback: BaseFunction
    ) {
        val observedTypes = LinkedHashSet<String>()
        val pendingRecords = ArrayList<GenericObject>()
        var deliveryScheduled = false
    }

    val timeOriginMs: Double = currentTimeMillis().toDouble()

    private val entries = ArrayList<PerfEntryBox>()
    private val marksByName = LinkedHashMap<String, Double>()
    private val observers = ArrayList<ObserverBinding>()
    private val dispatchedHints = LinkedHashSet<String>()
    private val recordedHints = ArrayList<ResourceHintRecord>()

    private lateinit var perfEntryCtor: AbstractFunction
    private lateinit var perfMarkCtor: AbstractFunction
    private lateinit var perfMeasureCtor: AbstractFunction
    private lateinit var perfResourceTimingCtor: AbstractFunction
    private lateinit var perfNavTimingCtor: AbstractFunction
    private lateinit var perfCtor: AbstractFunction
    private lateinit var perfObj: GenericObject
    private lateinit var perfObserverCtor: AbstractFunction

    fun nowMs(): Double = scheduler?.nowMs() ?: 0.0

    fun isSupportedLinkRel(token: String): Boolean =
        token.trim().lowercase() in SUPPORTED_LINK_REL_TOKENS

    fun getDispatchedHints(): List<ResourceHintRecord> = recordedHints.toList()

    fun install() {
        installPerformanceConstructors()
        installPerformanceObject()
        installPerformanceObserver()
        installDomTokenListSupports()
    }

    fun processLinkElement(el: WebDomElement, baseUrl: String? = engine?.document?.url) {
        if (el.lowerTagName != "link") return
        val relAttr = el.getAttribute("rel")?.trim()?.lowercase().orEmpty()
        if (relAttr.isEmpty()) return
        val rawHref = el.getAttribute("href")?.trim().orEmpty()
        if (rawHref.isEmpty()) return
        val resolvedHref = engine?.resourceLoader?.resolveUrl(rawHref, baseUrl) ?: rawHref
        val asType = el.getAttribute("as")?.trim()?.takeIf { it.isNotEmpty() }
        val crossorigin = el.getAttribute("crossorigin")?.trim()?.takeIf { it.isNotEmpty() }

        for (token in relAttr.split(WHITESPACE_REGEX)) {
            if (token in RESOURCE_HINT_RELS) {
                val dedupeKey = "$token|$resolvedHref|${asType.orEmpty()}"
                if (dispatchedHints.add(dedupeKey)) {
                    recordedHints.add(ResourceHintRecord(token, resolvedHref, asType, crossorigin))
                    onResourceHint?.invoke(token, resolvedHref, asType, crossorigin)
                }
            }
        }
    }

    fun scanDocumentResourceHints(doc: WebDomDocument? = engine?.document): List<ResourceHintRecord> {
        val targetDoc = doc ?: return emptyList()
        val newlyFound = ArrayList<ResourceHintRecord>()
        fun visit(el: WebDomElement) {
            if (el.lowerTagName == "link") {
                val beforeSize = recordedHints.size
                processLinkElement(el, targetDoc.url)
                if (recordedHints.size > beforeSize) {
                    newlyFound.addAll(recordedHints.subList(beforeSize, recordedHints.size))
                }
            }
            for (c in el.children) {
                visit(c)
            }
        }
        targetDoc.documentElement?.let { visit(it) }
        return newlyFound
    }

    fun attachRelListSupports(linkJs: GenericObject, element: WebDomElement? = null) {
        val existing = linkJs.get("relList", Scopable.OR_NULL) as? GenericObject
        if (existing != null) {
            existing.setHidden("supports", fn("supports") { _, params ->
                jsGlobal.wrap(isSupportedLinkRel(params.getOrNull(0)?.toString().orEmpty()))
            })
            return
        }
        val relListObj = createDomTokenListWithSupports(element)
        linkJs.setHidden("relList", relListObj)
    }

    fun recordNavigationTiming(
        url: String,
        startMs: Double = 0.0,
        responseStartMs: Double = nowMs(),
        responseEndMs: Double = responseStartMs,
        domInteractiveMs: Double = responseEndMs,
        domContentLoadedStartMs: Double = domInteractiveMs,
        domContentLoadedEndMs: Double = domContentLoadedStartMs,
        domCompleteMs: Double = domContentLoadedEndMs,
        loadEventStartMs: Double = domCompleteMs,
        loadEventEndMs: Double = loadEventStartMs,
        transferSize: Long = 0L,
        navigationType: String = "navigate"
    ): GenericObject {
        ensureInstalled()
        val duration = (loadEventEndMs - startMs).coerceAtLeast(0.0)
        val js = GenericObject(perfNavTimingCtor, jsGlobal).apply {
            populateBaseEntry(this, url, "navigation", startMs, duration)
            populateResourceFields(
                obj = this,
                initiatorType = "navigation",
                startMs = startMs,
                responseStartMs = responseStartMs,
                responseEndMs = responseEndMs,
                transferSize = transferSize,
                encodedBodySize = transferSize,
                decodedBodySize = transferSize,
                nextHopProtocol = "http/1.1"
            )
            set("unloadEventStart", jsGlobal.wrap(0.0))
            set("unloadEventEnd", jsGlobal.wrap(0.0))
            set("domInteractive", jsGlobal.wrap(domInteractiveMs))
            set("domContentLoadedEventStart", jsGlobal.wrap(domContentLoadedStartMs))
            set("domContentLoadedEventEnd", jsGlobal.wrap(domContentLoadedEndMs))
            set("domComplete", jsGlobal.wrap(domCompleteMs))
            set("loadEventStart", jsGlobal.wrap(loadEventStartMs))
            set("loadEventEnd", jsGlobal.wrap(loadEventEndMs))
            set("type", jsGlobal.wrap(navigationType))
            set("redirectCount", jsGlobal.wrap(0.0))
        }
        recordEntry(PerfEntryBox(url, "navigation", startMs, duration, js))
        return js
    }

    fun recordResourceTiming(
        name: String,
        initiatorType: String,
        startMs: Double,
        endMs: Double,
        transferSize: Long = 0L,
        encodedBodySize: Long = transferSize,
        decodedBodySize: Long = encodedBodySize,
        nextHopProtocol: String = "http/1.1"
    ): GenericObject {
        ensureInstalled()
        val duration = (endMs - startMs).coerceAtLeast(0.0)
        val js = GenericObject(perfResourceTimingCtor, jsGlobal).apply {
            populateBaseEntry(this, name, "resource", startMs, duration)
            populateResourceFields(
                obj = this,
                initiatorType = initiatorType,
                startMs = startMs,
                responseStartMs = startMs + duration * 0.5,
                responseEndMs = endMs,
                transferSize = transferSize,
                encodedBodySize = encodedBodySize,
                decodedBodySize = decodedBodySize,
                nextHopProtocol = nextHopProtocol
            )
        }
        recordEntry(PerfEntryBox(name, "resource", startMs, duration, js))
        return js
    }

    fun flushObserverDeliveries() {
        for (obs in observers.toList()) {
            deliverObserverRecords(obs)
        }
    }

    fun resetEntries() {
        entries.clear()
        marksByName.clear()
        dispatchedHints.clear()
        recordedHints.clear()
    }

    private fun ensureInstalled() {
        if (!::perfEntryCtor.isInitialized) {
            install()
        }
    }

    private fun installPerformanceConstructors() {
        perfEntryCtor = markerCtor("PerformanceEntry", null)
        perfMarkCtor = markerCtor("PerformanceMark", perfEntryCtor)
        perfMeasureCtor = markerCtor("PerformanceMeasure", perfEntryCtor)
        perfResourceTimingCtor = markerCtor("PerformanceResourceTiming", perfEntryCtor)
        perfNavTimingCtor = markerCtor("PerformanceNavigationTiming", perfResourceTimingCtor)
        perfCtor = markerCtor("Performance", null)

        (perfEntryCtor.prototype() as? GenericObject)?.setHidden("toJSON", fn("toJSON") { _this, _ -> _this })

        for ((n, c) in listOf(
            "PerformanceEntry" to perfEntryCtor,
            "PerformanceMark" to perfMarkCtor,
            "PerformanceMeasure" to perfMeasureCtor,
            "PerformanceResourceTiming" to perfResourceTimingCtor,
            "PerformanceNavigationTiming" to perfNavTimingCtor,
            "Performance" to perfCtor
        )) {
            windowObj.setHidden(n, c)
            jsGlobal.setHidden(n, c)
        }
    }

    private fun installPerformanceObject() {
        val timingObj = GenericObject(jsGlobal).apply {
            setHidden("navigationStart", jsGlobal.wrap(timeOriginMs))
            setHidden("unloadEventStart", jsGlobal.wrap(0.0))
            setHidden("unloadEventEnd", jsGlobal.wrap(0.0))
            setHidden("redirectStart", jsGlobal.wrap(0.0))
            setHidden("redirectEnd", jsGlobal.wrap(0.0))
            setHidden("fetchStart", jsGlobal.wrap(timeOriginMs + 1.0))
            setHidden("domainLookupStart", jsGlobal.wrap(timeOriginMs + 1.0))
            setHidden("domainLookupEnd", jsGlobal.wrap(timeOriginMs + 1.0))
            setHidden("connectStart", jsGlobal.wrap(timeOriginMs + 1.0))
            setHidden("connectEnd", jsGlobal.wrap(timeOriginMs + 1.0))
            setHidden("secureConnectionStart", jsGlobal.wrap(timeOriginMs + 1.0))
            setHidden("requestStart", jsGlobal.wrap(timeOriginMs + 2.0))
            setHidden("responseStart", jsGlobal.wrap(timeOriginMs + 3.0))
            setHidden("responseEnd", jsGlobal.wrap(timeOriginMs + 4.0))
            setHidden("domLoading", jsGlobal.wrap(timeOriginMs + 5.0))
            setHidden("domInteractive", jsGlobal.wrap(timeOriginMs + 6.0))
            setHidden("domContentLoadedEventStart", jsGlobal.wrap(timeOriginMs + 7.0))
            setHidden("domContentLoadedEventEnd", jsGlobal.wrap(timeOriginMs + 8.0))
            setHidden("domComplete", jsGlobal.wrap(timeOriginMs + 9.0))
            setHidden("loadEventStart", jsGlobal.wrap(timeOriginMs + 10.0))
            setHidden("loadEventEnd", jsGlobal.wrap(timeOriginMs + 11.0))
        }

        perfObj = GenericObject(perfCtor, jsGlobal).apply {
            setHidden("timeOrigin", jsGlobal.wrap(timeOriginMs))
            setHidden("timing", timingObj)
            setHidden("now", fn("now") { _, _ -> jsGlobal.wrap(nowMs()) })
            setHidden("mark", fn("mark") { _, params ->
                val markName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throw JSError.JavaException("TypeError", "Failed to execute 'mark' on 'Performance': 1 argument required")
                val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val startTime = opts?.get("startTime", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toDouble()
                    ?: nowMs()
                val detail = opts?.get("detail", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
                marksByName[markName] = startTime
                val markObj = GenericObject(perfMarkCtor, jsGlobal).apply {
                    populateBaseEntry(this, markName, "mark", startTime, 0.0)
                    set("detail", detail)
                }
                recordEntry(PerfEntryBox(markName, "mark", startTime, 0.0, markObj))
                markObj
            })
            setHidden("measure", fn("measure") { _, params ->
                val measureName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throw JSError.JavaException("TypeError", "Failed to execute 'measure' on 'Performance': 1 argument required")
                val arg1 = params.getOrNull(1)
                val arg2 = params.getOrNull(2)
                var detail: BaseObject = Null
                val startTime: Double
                val endTime: Double

                if (arg1 is GenericObject && arg1 !is JSNumber.Instance && arg1 !is JSString.Instance && arg1 !is JSBoolean.Instance && arg1 !== Null && arg1 !== Undefined && arg2 == null) {
                    val optStart = arg1.get("start", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    val optEnd = arg1.get("end", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    val optDur = arg1.get("duration", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble()
                    detail = arg1.get("detail", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
                    if (optStart != null && optEnd != null) {
                        startTime = resolveMarkTimestamp(optStart)
                        endTime = resolveMarkTimestamp(optEnd)
                    } else if (optStart != null && optDur != null) {
                        startTime = resolveMarkTimestamp(optStart)
                        endTime = startTime + optDur
                    } else if (optEnd != null && optDur != null) {
                        endTime = resolveMarkTimestamp(optEnd)
                        startTime = endTime - optDur
                    } else {
                        startTime = optStart?.let { resolveMarkTimestamp(it) } ?: 0.0
                        endTime = optEnd?.let { resolveMarkTimestamp(it) } ?: nowMs()
                    }
                } else {
                    startTime = if (arg1 != null && arg1 !== Undefined && arg1 !== Null) {
                        resolveMarkTimestamp(arg1)
                    } else {
                        0.0
                    }
                    endTime = if (arg2 != null && arg2 !== Undefined && arg2 !== Null) {
                        resolveMarkTimestamp(arg2)
                    } else {
                        nowMs()
                    }
                }

                val duration = (endTime - startTime).coerceAtLeast(0.0)
                val measureObj = GenericObject(perfMeasureCtor, jsGlobal).apply {
                    populateBaseEntry(this, measureName, "measure", startTime, duration)
                    set("detail", detail)
                }
                recordEntry(PerfEntryBox(measureName, "measure", startTime, duration, measureObj))
                measureObj
            })
            setHidden("clearMarks", fn("clearMarks") { _, params ->
                val targetName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (targetName == null) {
                    marksByName.clear()
                    entries.removeAll { it.entryType == "mark" }
                } else {
                    marksByName.remove(targetName)
                    entries.removeAll { it.entryType == "mark" && it.name == targetName }
                }
                Undefined
            })
            setHidden("clearMeasures", fn("clearMeasures") { _, params ->
                val targetName = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (targetName == null) {
                    entries.removeAll { it.entryType == "measure" }
                } else {
                    entries.removeAll { it.entryType == "measure" && it.name == targetName }
                }
                Undefined
            })
            setHidden("clearResourceTimings", fn("clearResourceTimings") { _, _ ->
                entries.removeAll { it.entryType == "resource" }
                Undefined
            })
            setHidden("getEntries", fn("getEntries") { _, _ ->
                toJsEntryArray(entries.sortedBy { it.startTime })
            })
            setHidden("getEntriesByType", fn("getEntriesByType") { _, params ->
                val t = params.getOrNull(0)?.toString().orEmpty()
                toJsEntryArray(entries.filter { it.entryType == t }.sortedBy { it.startTime })
            })
            setHidden("getEntriesByName", fn("getEntriesByName") { _, params ->
                val n = params.getOrNull(0)?.toString().orEmpty()
                val t = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()
                toJsEntryArray(entries.filter { it.name == n && (t == null || it.entryType == t) }.sortedBy { it.startTime })
            })
            setHidden("toJSON", fn("toJSON") { _, _ ->
                GenericObject(jsGlobal).apply {
                    set("timeOrigin", jsGlobal.wrap(timeOriginMs))
                    set("timing", timingObj)
                }
            })
        }

        windowObj.setHidden("performance", perfObj)
        jsGlobal.setHidden("performance", perfObj)
    }

    private fun installPerformanceObserver() {
        val supportedTypesArr = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            SUPPORTED_ENTRY_TYPES.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray()
        )
        perfObserverCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Constructor PerformanceObserver requires 'new'")

            override fun construct(vararg params: BaseObject): BaseObject {
                val cb = params.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "Failed to construct 'PerformanceObserver': callback must be a function")
                val obsObj = GenericObject(this, jsGlobal)
                val binding = ObserverBinding(obsObj, cb)
                observers.add(binding)

                obsObj.setHidden("observe", fn("observe") { _, optsParams ->
                    val opts = optsParams.getOrNull(0)
                        ?: throw JSError.JavaException("TypeError", "Failed to execute 'observe' on 'PerformanceObserver': 1 argument required")
                    val typesArr = opts.get("entryTypes", Scopable.OR_NULL)
                    val singleType = opts.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    val buffered = opts.get("buffered", Scopable.OR_NULL)?.toBool() ?: false

                    val requested = ArrayList<String>()
                    if (typesArr != null && typesArr !== Undefined && typesArr !== Null) {
                        val len = if (typesArr is AbstractArray<*>) typesArr.length() else typesArr.get("length").toInt()
                        for (i in 0 until len.coerceAtLeast(0)) {
                            val item = if (typesArr is AbstractArray<*>) typesArr.get(i, Scopable.OR_NULL) else typesArr.get(i)
                            item?.takeIf { it !== Undefined && it !== Null }?.toString()?.let { requested.add(it) }
                        }
                    } else if (singleType != null) {
                        requested.add(singleType)
                    } else {
                        throw JSError.JavaException("TypeError", "PerformanceObserver.observe requires 'entryTypes' or 'type'")
                    }

                    binding.observedTypes.clear()
                    for (rt in requested) {
                        if (rt in SUPPORTED_ENTRY_TYPES) {
                            binding.observedTypes.add(rt)
                        }
                    }
                    if (buffered && singleType != null && singleType in binding.observedTypes) {
                        for (existing in entries) {
                            if (existing.entryType == singleType) {
                                binding.pendingRecords.add(existing.jsObject)
                            }
                        }
                        if (binding.pendingRecords.isNotEmpty()) {
                            scheduleObserverDelivery(binding)
                        }
                    }
                    Undefined
                })
                obsObj.setHidden("disconnect", fn("disconnect") { _, _ ->
                    binding.observedTypes.clear()
                    binding.pendingRecords.clear()
                    Undefined
                })
                obsObj.setHidden("takeRecords", fn("takeRecords") { _, _ ->
                    val snap = binding.pendingRecords.map { it as BaseObject? }.toTypedArray()
                    binding.pendingRecords.clear()
                    GenericArray(jsGlobal, jsGlobal.Array, snap)
                })
                return obsObj
            }

            override fun name(): String = "PerformanceObserver"
        }
        perfObserverCtor.setHidden("supportedEntryTypes", supportedTypesArr)
        windowObj.setHidden("PerformanceObserver", perfObserverCtor)
        jsGlobal.setHidden("PerformanceObserver", perfObserverCtor)
    }

    private fun installDomTokenListSupports() {
        val existingCtor = jsGlobal.get("DOMTokenList", Scopable.OR_NULL) as? BaseFunction
        val ctor = existingCtor ?: markerCtor("DOMTokenList", null).also {
            windowObj.setHidden("DOMTokenList", it)
            jsGlobal.setHidden("DOMTokenList", it)
        }
        (ctor.prototype() as? GenericObject)?.setHidden("supports", fn("supports") { _, params ->
            jsGlobal.wrap(isSupportedLinkRel(params.getOrNull(0)?.toString().orEmpty()))
        })
    }

    private fun createDomTokenListWithSupports(element: WebDomElement?): GenericObject {
        val ctor = jsGlobal.get("DOMTokenList", Scopable.OR_NULL) as? BaseFunction
        val listObj = GenericObject(ctor, jsGlobal)
        fun currentTokens(): List<String> {
            val raw = element?.getAttribute("rel")?.trim().orEmpty()
            return if (raw.isEmpty()) emptyList() else raw.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        }
        listObj.defineProperty("length", fn("get_length") { _, _ -> jsGlobal.wrap(currentTokens().size.toDouble()) }, jsGlobal.NOOP)
        listObj.defineProperty("value", fn("get_value") { _, _ -> jsGlobal.wrap(currentTokens().joinToString(" ")) }, fn("set_value") { _, p ->
            element?.setAttribute("rel", p.getOrNull(0)?.toString().orEmpty())
            Undefined
        })
        listObj.setHidden("contains", fn("contains") { _, p ->
            jsGlobal.wrap(p.getOrNull(0)?.toString() in currentTokens())
        })
        listObj.setHidden("supports", fn("supports") { _, p ->
            jsGlobal.wrap(isSupportedLinkRel(p.getOrNull(0)?.toString().orEmpty()))
        })
        return listObj
    }

    private fun resolveMarkTimestamp(arg: BaseObject): Double {
        if (arg is JSNumber.Instance) return arg.value
        val name = arg.toString()
        if (name == "navigationStart") return 0.0
        marksByName[name]?.let { return it }
        val lastMatching = entries.lastOrNull { it.name == name }
        if (lastMatching != null) return lastMatching.startTime
        throw createDomException(
            "Failed to execute 'measure' on 'Performance': The mark '$name' does not exist.",
            "SyntaxError"
        ).let { JSError.Thrown(it) }
    }

    private fun recordEntry(entry: PerfEntryBox) {
        entries.add(entry)
        for (obs in observers) {
            if (entry.entryType in obs.observedTypes) {
                obs.pendingRecords.add(entry.jsObject)
                scheduleObserverDelivery(obs)
            }
        }
    }

    private fun scheduleObserverDelivery(obs: ObserverBinding) {
        if (obs.deliveryScheduled) return
        obs.deliveryScheduled = true
        if (scheduler != null) {
            scheduler.queueMicrotask {
                deliverObserverRecords(obs)
            }
        } else {
            deliverObserverRecords(obs)
        }
    }

    private fun deliverObserverRecords(obs: ObserverBinding) {
        obs.deliveryScheduled = false
        if (obs.pendingRecords.isEmpty()) return
        val batch = obs.pendingRecords.toList()
        obs.pendingRecords.clear()
        val listObj = GenericObject(jsGlobal).apply {
            setHidden("getEntries", fn("getEntries") { _, _ ->
                GenericArray(jsGlobal, jsGlobal.Array, batch.map { it as BaseObject? }.toTypedArray())
            })
            setHidden("getEntriesByType", fn("getEntriesByType") { _, params ->
                val t = params.getOrNull(0)?.toString().orEmpty()
                val filtered = batch.filter { it.get("entryType").toString() == t }
                GenericArray(jsGlobal, jsGlobal.Array, filtered.map { it as BaseObject? }.toTypedArray())
            })
            setHidden("getEntriesByName", fn("getEntriesByName") { _, params ->
                val n = params.getOrNull(0)?.toString().orEmpty()
                val t = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()
                val filtered = batch.filter {
                    it.get("name").toString() == n && (t == null || it.get("entryType").toString() == t)
                }
                GenericArray(jsGlobal, jsGlobal.Array, filtered.map { it as BaseObject? }.toTypedArray())
            })
        }
        obs.callback.call(obs.jsObserver, listObj, obs.jsObserver)
    }

    private fun populateBaseEntry(
        obj: GenericObject,
        name: String,
        entryType: String,
        startTime: Double,
        duration: Double
    ) {
        obj.set("name", jsGlobal.wrap(name))
        obj.set("entryType", jsGlobal.wrap(entryType))
        obj.set("startTime", jsGlobal.wrap(startTime))
        obj.set("duration", jsGlobal.wrap(duration))
    }

    private fun populateResourceFields(
        obj: GenericObject,
        initiatorType: String,
        startMs: Double,
        responseStartMs: Double,
        responseEndMs: Double,
        transferSize: Long,
        encodedBodySize: Long,
        decodedBodySize: Long,
        nextHopProtocol: String
    ) {
        obj.set("initiatorType", jsGlobal.wrap(initiatorType))
        obj.set("nextHopProtocol", jsGlobal.wrap(nextHopProtocol))
        obj.set("workerStart", jsGlobal.wrap(0.0))
        obj.set("redirectStart", jsGlobal.wrap(0.0))
        obj.set("redirectEnd", jsGlobal.wrap(0.0))
        obj.set("fetchStart", jsGlobal.wrap(startMs))
        obj.set("domainLookupStart", jsGlobal.wrap(startMs))
        obj.set("domainLookupEnd", jsGlobal.wrap(startMs))
        obj.set("connectStart", jsGlobal.wrap(startMs))
        obj.set("secureConnectionStart", jsGlobal.wrap(startMs))
        obj.set("connectEnd", jsGlobal.wrap(startMs))
        obj.set("requestStart", jsGlobal.wrap(startMs))
        obj.set("responseStart", jsGlobal.wrap(responseStartMs))
        obj.set("responseEnd", jsGlobal.wrap(responseEndMs))
        obj.set("transferSize", jsGlobal.wrap(transferSize.toDouble()))
        obj.set("encodedBodySize", jsGlobal.wrap(encodedBodySize.toDouble()))
        obj.set("decodedBodySize", jsGlobal.wrap(decodedBodySize.toDouble()))
    }

    private fun toJsEntryArray(list: List<PerfEntryBox>): GenericArray =
        GenericArray(jsGlobal, jsGlobal.Array, list.map { it.jsObject as BaseObject? }.toTypedArray())

    private fun createDomException(message: String, name: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        if (ctor != null) {
            return ctor.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
        }
        return JSError.Instance(
            jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
            name, message, "$name: $message", jsGlobal.resolveErrorPrototype(name)
        )
    }

    private fun markerCtor(name: String, parent: AbstractFunction?): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parent != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parent.prototype())
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun name(): String = name
        }

    private inline fun fn(fnName: String, crossinline body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = fnName
        }
}
