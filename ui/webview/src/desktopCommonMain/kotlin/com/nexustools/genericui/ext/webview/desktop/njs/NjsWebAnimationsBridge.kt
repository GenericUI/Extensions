package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Full W3C Web Animations API (`AnimationTimeline`, `DocumentTimeline`, `KeyframeEffect`,
 * `Animation`, `document.timeline`, `document.getAnimations()`, `Element.animate()`,
 * `Element.getAnimations()`) with real keyframe offset resolution, `linear`/`ease`/`ease-in`/
 * `ease-out`/`ease-in-out`/`cubic-bezier(...)`/`steps(...)` timing functions, numeric/color/
 * transform interpolation, `finished`/`ready` promises, and DOM/layout dirty propagation.
 */
class NjsWebAnimationsBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem
) {
    private data class KeyframeStop(
        var offset: Double?,
        val easing: String,
        val properties: LinkedHashMap<String, String>
    )

    private data class AnimationTiming(
        var durationMs: Double = 0.0,
        var delayMs: Double = 0.0,
        var endDelayMs: Double = 0.0,
        var iterations: Double = 1.0,
        var iterationStart: Double = 0.0,
        var direction: String = "normal",
        var fill: String = "none",
        var easing: String = "linear"
    ) {
        val activeDurationMs: Double
            get() = if (iterations.isInfinite()) Double.POSITIVE_INFINITY else durationMs * iterations

        val endTimeMs: Double
            get() = if (activeDurationMs.isInfinite()) Double.POSITIVE_INFINITY else delayMs + activeDurationMs + endDelayMs
    }

    private inner class EffectState(
        val jsObj: GenericObject,
        var target: WebDomElement?,
        var targetJs: BaseObject,
        val stops: MutableList<KeyframeStop>,
        val timing: AnimationTiming
    )

    private inner class AnimationState(
        val jsObj: GenericObject,
        var effect: EffectState?,
        var timelineJs: BaseObject
    ) {
        var id: String = ""
        var playState: String = "idle"
        var playbackRate: Double = 1.0
        var startTimeMs: Double? = null
        var holdTimeMs: Double? = null
        var readyPromise: JSPromise.Instance = createResolvedPromise(jsObj)
        var finishedPromise: JSPromise.Instance = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        var finishedSettled: Boolean = false
        var onFinishHandler: BaseObject = Null
        var onCancelHandler: BaseObject = Null
        var onRemoveHandler: BaseObject = Null
        val savedInlineOriginals = LinkedHashMap<String, Pair<String, String>?>()
        var appliedActiveStyles: Boolean = false
    }

    private val effectMap = LinkedHashMap<BaseObject, EffectState>()
    private val animationMap = LinkedHashMap<BaseObject, AnimationState>()
    private val trackedAnimations = ArrayList<AnimationState>()

    private lateinit var animationTimelineCtor: AbstractFunction
    private lateinit var documentTimelineCtor: AbstractFunction
    private lateinit var keyframeEffectCtor: AbstractFunction
    private lateinit var animationCtor: AbstractFunction
    private lateinit var documentTimelineObj: GenericObject

    private var virtualOffsetMs: Double = 0.0

    fun install() {
        animationTimelineCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: AnimationTimeline")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: AnimationTimeline")
            override fun name(): String = "AnimationTimeline"
        }

        documentTimelineCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(animationTimelineCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val opts = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val originTime = opts?.get("originTime", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
                return createTimelineObject(originTime)
            }
            override fun name(): String = "DocumentTimeline"
        }

        documentTimelineObj = createTimelineObject(0.0)

        keyframeEffectCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val targetArg = params.getOrNull(0) ?: Null
                val keyframesArg = params.getOrNull(1) ?: Null
                val optionsArg = params.getOrNull(2)
                return createKeyframeEffect(targetArg, keyframesArg, optionsArg)
            }
            override fun name(): String = "KeyframeEffect"
        }

        animationCtor = object : AbstractFunction(jsGlobal) {
            init {
                val etProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
                if (etProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(etProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val effectArg = params.getOrNull(0)
                val timelineArg = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null } ?: documentTimelineObj
                val effState = effectArg?.let { effectMap[it] }
                return createAnimation(effState, timelineArg)
            }
            override fun name(): String = "Animation"
        }

        exposeGlobal("AnimationTimeline", animationTimelineCtor)
        exposeGlobal("DocumentTimeline", documentTimelineCtor)
        exposeGlobal("KeyframeEffect", keyframeEffectCtor)
        exposeGlobal("Animation", animationCtor)

        (jsGlobal.get("Document", Scopable.OR_NULL) as? BaseFunction)?.prototype()?.let { rawProto ->
            val docProto = rawProto as? GenericObject ?: return@let
            docProto.defineProperty("timeline", fn("get_timeline") { _, _ -> documentTimelineObj }, jsGlobal.NOOP)
            docProto.setHidden("getAnimations", fn("getAnimations") { _, _ -> getDocumentAnimations() })
        }
        (jsGlobal.get("document", Scopable.OR_NULL) as? GenericObject)?.let { activeDocJs ->
            activeDocJs.setHidden("timeline", documentTimelineObj)
            activeDocJs.setHidden("getAnimations", fn("getAnimations") { _, _ -> getDocumentAnimations() })
        }

        (jsGlobal.get("Element", Scopable.OR_NULL) as? BaseFunction)?.prototype()?.let { rawProto ->
            val elemProto = rawProto as? GenericObject ?: return@let
            elemProto.setHidden("animate", fn("animate") { _this, params ->
                val el = events.reverseNodeResolver?.invoke(_this) as? WebDomElement
                    ?: throw JSError.JavaException("TypeError", "Element.animate called on non-Element")
                animateElement(el, params.getOrNull(0) ?: Null, params.getOrNull(1) ?: Undefined)
            })
            elemProto.setHidden("getAnimations", fn("getAnimations") { _this, _ ->
                val el = events.reverseNodeResolver?.invoke(_this) as? WebDomElement
                    ?: return@fn GenericArray(jsGlobal)
                getElementAnimations(el)
            })
        }
    }

    fun getDocumentTimeline(): GenericObject = documentTimelineObj

    fun hasActiveAnimations(): Boolean =
        trackedAnimations.any { it.playState == "running" }

    fun resetForNewDocument() {
        trackedAnimations.clear()
        animationMap.clear()
        effectMap.clear()
        virtualOffsetMs = 0.0
    }

    fun animateElement(
        el: WebDomElement,
        keyframes: BaseObject,
        options: BaseObject = Undefined
    ): GenericObject {
        val elJs = events.nodeResolver?.invoke(el) ?: Null
        val effObj = createKeyframeEffect(elJs, keyframes, options)
        val effState = effectMap[effObj]
        val animObj = createAnimation(effState, documentTimelineObj)
        val animState = animationMap[animObj]!!
        playAnimation(animState)
        return animObj
    }

    fun getElementAnimations(el: WebDomElement): GenericArray {
        val matches = trackedAnimations.filter { st ->
            st.effect?.target === el && isRelevantAnimation(st)
        }.map { it.jsObj as BaseObject? }.toTypedArray()
        return GenericArray(jsGlobal, jsGlobal.Array, matches)
    }

    fun getDocumentAnimations(): GenericArray {
        val matches = trackedAnimations.filter { isRelevantAnimation(it) }
            .map { it.jsObj as BaseObject? }
            .toTypedArray()
        return GenericArray(jsGlobal, jsGlobal.Array, matches)
    }

    fun stepAnimationsByDelta(deltaMs: Float) {
        if (deltaMs > 0f) {
            virtualOffsetMs += deltaMs.toDouble()
        }
        stepAnimations(currentTimelineMs())
    }

    fun stepAnimations(nowMs: Double = scheduler.nowMs()) {
        val baseNow = scheduler.nowMs()
        val cur = baseNow + virtualOffsetMs
        if (nowMs > cur) {
            virtualOffsetMs = nowMs - baseNow
        }
        val effectiveNow = maxOf(baseNow + virtualOffsetMs, nowMs)
        if (trackedAnimations.isEmpty()) return

        var anyDomChanged = false
        val justFinished = ArrayList<AnimationState>()

        for (st in trackedAnimations.toList()) {
            if (st.playState != "running") continue
            val eff = st.effect ?: continue
            val localTime = computeAnimationCurrentTime(st, effectiveNow) ?: 0.0
            val endTime = eff.timing.endTimeMs
            val finishedNow = when {
                st.playbackRate > 0.0 && endTime.isFinite() && localTime + 1e-6 >= endTime -> true
                st.playbackRate < 0.0 && localTime <= 1e-6 -> true
                eff.timing.durationMs <= 0.0 && !eff.timing.iterations.isInfinite() && localTime + 1e-6 >= eff.timing.delayMs -> true
                else -> false
            }

            if (finishedNow) {
                val clampedTime = if (st.playbackRate >= 0.0) endTime else 0.0
                st.holdTimeMs = clampedTime
                st.playState = "finished"
                if (applyEffectAtTime(st, clampedTime)) {
                    anyDomChanged = true
                }
                justFinished.add(st)
            } else {
                if (applyEffectAtTime(st, localTime)) {
                    anyDomChanged = true
                }
            }
        }

        if (anyDomChanged) {
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
        }

        for (st in justFinished) {
            settleFinishedSuccess(st)
            dispatchAnimationEvent(st, "finish", st.onFinishHandler, st.holdTimeMs ?: 0.0)
        }
    }

    private fun currentTimelineMs(): Double = scheduler.nowMs() + virtualOffsetMs

    private fun isRelevantAnimation(st: AnimationState): Boolean =
        when (st.playState) {
            "running", "paused" -> true
            "finished" -> {
                val fill = st.effect?.timing?.fill ?: "none"
                fill == "forwards" || fill == "both"
            }
            else -> false
        }

    private fun createTimelineObject(originTime: Double): GenericObject =
        GenericObject(documentTimelineCtor, jsGlobal).apply {
            defineProperty("currentTime", fn("get_currentTime") { _, _ ->
                jsGlobal.wrap(currentTimelineMs() - originTime)
            }, jsGlobal.NOOP)
        }

    private fun createKeyframeEffect(
        targetArg: BaseObject,
        keyframesArg: BaseObject,
        optionsArg: BaseObject?
    ): GenericObject {
        val targetEl = events.reverseNodeResolver?.invoke(targetArg) as? WebDomElement
        val stops = parseKeyframes(keyframesArg)
        val timing = parseTimingOptions(optionsArg)
        val js = GenericObject(keyframeEffectCtor, jsGlobal)
        val state = EffectState(
            jsObj = js,
            target = targetEl,
            targetJs = if (targetEl != null) targetArg else Null,
            stops = stops,
            timing = timing
        )
        effectMap[js] = state

        js.defineProperty("target", fn("get_target") { _, _ -> state.targetJs }, fn("set_target") { _, p ->
            val next = p.getOrNull(0) ?: Null
            state.target = events.reverseNodeResolver?.invoke(next) as? WebDomElement
            state.targetJs = if (state.target != null) next else Null
            Undefined
        })
        js.setHidden("getKeyframes", fn("getKeyframes") { _, _ -> serializeKeyframes(state.stops) })
        js.setHidden("setKeyframes", fn("setKeyframes") { _, p ->
            state.stops.clear()
            state.stops.addAll(parseKeyframes(p.getOrNull(0) ?: Null))
            Undefined
        })
        js.setHidden("getTiming", fn("getTiming") { _, _ -> serializeTiming(state.timing) })
        js.setHidden("getComputedTiming", fn("getComputedTiming") { _, _ -> serializeComputedTiming(state) })
        js.setHidden("updateTiming", fn("updateTiming") { _, p ->
            mergeTimingOptions(state.timing, p.getOrNull(0))
            Undefined
        })
        return js
    }

    private fun createAnimation(effectState: EffectState?, timelineJs: BaseObject): GenericObject {
        val js = GenericObject(animationCtor, jsGlobal)
        events.attachEventTargetMethods(js, js)
        val state = AnimationState(jsObj = js, effect = effectState, timelineJs = timelineJs)
        animationMap[js] = state
        trackedAnimations.add(state)

        js.defineProperty("id", fn("get_id") { _, _ -> jsGlobal.wrap(state.id) }, fn("set_id") { _, p ->
            state.id = p.getOrNull(0)?.takeIf { it !== Null && it !== Undefined }?.toString().orEmpty()
            Undefined
        })
        js.defineProperty("effect", fn("get_effect") { _, _ ->
            state.effect?.jsObj ?: Null
        }, fn("set_effect") { _, p ->
            state.effect = p.getOrNull(0)?.let { effectMap[it] }
            Undefined
        })
        js.defineProperty("timeline", fn("get_timeline") { _, _ -> state.timelineJs }, fn("set_timeline") { _, p ->
            state.timelineJs = p.getOrNull(0) ?: Null
            Undefined
        })
        js.defineProperty("playState", fn("get_playState") { _, _ -> jsGlobal.wrap(state.playState) }, jsGlobal.NOOP)
        js.defineProperty("pending", fn("get_pending") { _, _ -> jsGlobal.wrap(false) }, jsGlobal.NOOP)
        js.defineProperty("playbackRate", fn("get_playbackRate") { _, _ -> jsGlobal.wrap(state.playbackRate) },
            fn("set_playbackRate") { _, p ->
                updatePlaybackRateInternal(state, p.getOrNull(0)?.toDouble() ?: 1.0)
                Undefined
            })
        js.defineProperty("startTime", fn("get_startTime") { _, _ ->
            state.startTimeMs?.let { jsGlobal.wrap(it) } ?: Null
        }, fn("set_startTime") { _, p ->
            val v = p.getOrNull(0)
            state.startTimeMs = if (v == null || v === Null || v === Undefined) null else v.toDouble()
            Undefined
        })
        js.defineProperty("currentTime", fn("get_currentTime") { _, _ ->
            val t = computeAnimationCurrentTime(state, currentTimelineMs())
            t?.let { jsGlobal.wrap(it) } ?: Null
        }, fn("set_currentTime") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) {
                state.holdTimeMs = null
                state.startTimeMs = null
                if (state.playState != "idle") state.playState = "paused"
            } else {
                val targetTime = v.toDouble()
                state.holdTimeMs = targetTime
                if (state.playState == "running" && state.playbackRate != 0.0) {
                    state.startTimeMs = currentTimelineMs() - (targetTime / state.playbackRate)
                }
                if (applyEffectAtTime(state, targetTime)) {
                    engine.markStyleAndDomDirty()
                    engine.ensureLayoutSynced()
                }
            }
            Undefined
        })
        js.defineProperty("ready", fn("get_ready") { _, _ -> state.readyPromise }, jsGlobal.NOOP)
        js.defineProperty("finished", fn("get_finished") { _, _ -> state.finishedPromise }, jsGlobal.NOOP)
        js.defineProperty("onfinish", fn("get_onfinish") { _, _ -> state.onFinishHandler }, fn("set_onfinish") { _, p ->
            val h = p.getOrNull(0) ?: Null
            state.onFinishHandler = if (h is BaseFunction) h else Null
            Undefined
        })
        js.defineProperty("oncancel", fn("get_oncancel") { _, _ -> state.onCancelHandler }, fn("set_oncancel") { _, p ->
            val h = p.getOrNull(0) ?: Null
            state.onCancelHandler = if (h is BaseFunction) h else Null
            Undefined
        })
        js.defineProperty("onremove", fn("get_onremove") { _, _ -> state.onRemoveHandler }, fn("set_onremove") { _, p ->
            val h = p.getOrNull(0) ?: Null
            state.onRemoveHandler = if (h is BaseFunction) h else Null
            Undefined
        })

        js.setHidden("play", fn("play") { _, _ ->
            playAnimation(state)
            Undefined
        })
        js.setHidden("pause", fn("pause") { _, _ ->
            pauseAnimation(state)
            Undefined
        })
        js.setHidden("cancel", fn("cancel") { _, _ ->
            cancelAnimation(state)
            Undefined
        })
        js.setHidden("finish", fn("finish") { _, _ ->
            finishAnimation(state)
            Undefined
        })
        js.setHidden("reverse", fn("reverse") { _, _ ->
            reverseAnimation(state)
            Undefined
        })
        js.setHidden("updatePlaybackRate", fn("updatePlaybackRate") { _, p ->
            updatePlaybackRateInternal(state, p.getOrNull(0)?.toDouble() ?: 1.0)
            Undefined
        })
        js.setHidden("commitStyles", fn("commitStyles") { _, _ ->
            val t = computeAnimationCurrentTime(state, currentTimelineMs()) ?: 0.0
            state.savedInlineOriginals.clear()
            if (applyEffectAtTime(state, t, commitMode = true)) {
                engine.markStyleAndDomDirty()
                engine.ensureLayoutSynced()
            }
            Undefined
        })
        js.setHidden("persist", fn("persist") { _, _ -> Undefined })

        return js
    }

    private fun playAnimation(st: AnimationState) {
        val now = currentTimelineMs()
        val endTime = st.effect?.timing?.endTimeMs ?: 0.0
        if (st.finishedSettled) {
            st.finishedPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            st.finishedSettled = false
        }
        val cur = computeAnimationCurrentTime(st, now)
        val initialTime = when {
            st.playState == "finished" && st.playbackRate > 0.0 -> 0.0
            st.playState == "finished" && st.playbackRate < 0.0 && endTime.isFinite() -> endTime
            cur != null -> cur
            st.playbackRate < 0.0 && endTime.isFinite() -> endTime
            else -> 0.0
        }
        st.playState = "running"
        st.holdTimeMs = if (st.playbackRate == 0.0) initialTime else null
        st.startTimeMs = if (st.playbackRate != 0.0) now - (initialTime / st.playbackRate) else null
        st.readyPromise = createResolvedPromise(st.jsObj)

        if (applyEffectAtTime(st, initialTime)) {
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
        }
    }

    private fun pauseAnimation(st: AnimationState) {
        if (st.playState == "paused") return
        val cur = computeAnimationCurrentTime(st, currentTimelineMs()) ?: 0.0
        st.holdTimeMs = cur
        st.startTimeMs = null
        st.playState = "paused"
        st.readyPromise = createResolvedPromise(st.jsObj)
    }

    private fun cancelAnimation(st: AnimationState) {
        if (st.playState == "idle") return
        val hadActive = st.appliedActiveStyles
        restoreSavedInlineStyles(st)
        st.appliedActiveStyles = false
        st.playState = "idle"
        st.holdTimeMs = null
        st.startTimeMs = null
        if (!st.finishedSettled) {
            st.finishedSettled = true
            val abortErr = (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
                ?.construct(jsGlobal.wrap("The animation was canceled"), jsGlobal.wrap("AbortError"))
                ?: GenericObject(jsGlobal).apply {
                    set("name", jsGlobal.wrap("AbortError"))
                    set("message", jsGlobal.wrap("The animation was canceled"))
                }
            st.finishedPromise.markRejectionHandled()
            st.finishedPromise.reject(abortErr)
        }
        st.finishedPromise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        st.finishedSettled = false
        if (hadActive) {
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
        }
        dispatchAnimationEvent(st, "cancel", st.onCancelHandler, 0.0)
    }

    private fun finishAnimation(st: AnimationState) {
        val eff = st.effect
        val endTime = eff?.timing?.endTimeMs ?: 0.0
        if (st.playbackRate > 0.0 && endTime.isInfinite()) {
            throw JSError.JavaException("InvalidStateError", "Cannot finish an infinite animation")
        }
        val finalTime = if (st.playbackRate >= 0.0) endTime else 0.0
        st.holdTimeMs = finalTime
        st.startTimeMs = null
        st.playState = "finished"
        if (applyEffectAtTime(st, finalTime)) {
            engine.markStyleAndDomDirty()
            engine.ensureLayoutSynced()
        }
        settleFinishedSuccess(st)
        dispatchAnimationEvent(st, "finish", st.onFinishHandler, finalTime)
    }

    private fun reverseAnimation(st: AnimationState) {
        updatePlaybackRateInternal(st, -st.playbackRate)
        if (st.playState != "running") {
            playAnimation(st)
        }
    }

    private fun updatePlaybackRateInternal(st: AnimationState, nextRate: Double) {
        val now = currentTimelineMs()
        val cur = computeAnimationCurrentTime(st, now)
        st.playbackRate = nextRate
        if (st.playState == "running" && cur != null) {
            if (nextRate == 0.0) {
                st.holdTimeMs = cur
                st.startTimeMs = null
            } else {
                st.holdTimeMs = null
                st.startTimeMs = now - (cur / nextRate)
            }
        }
    }

    private fun computeAnimationCurrentTime(st: AnimationState, timelineNowMs: Double): Double? {
        st.holdTimeMs?.let { return it }
        val start = st.startTimeMs ?: return null
        return (timelineNowMs - start) * st.playbackRate
    }

    private fun settleFinishedSuccess(st: AnimationState) {
        if (!st.finishedSettled) {
            st.finishedSettled = true
            st.finishedPromise.resolve(st.jsObj)
        }
    }

    private fun dispatchAnimationEvent(st: AnimationState, type: String, inlineHandler: BaseObject, currentTimeMs: Double) {
        val timelineTime = currentTimelineMs()
        events.dispatchSimpleEvent(
            targetKey = st.jsObj,
            type = type,
            bubbles = false,
            cancelable = false,
            extraProps = { evt ->
                evt.set("currentTime", jsGlobal.wrap(currentTimeMs))
                evt.set("timelineTime", jsGlobal.wrap(timelineTime))
            }
        )
        if (inlineHandler is BaseFunction) {
            val evtObj = GenericObject(jsGlobal).apply {
                set("type", jsGlobal.wrap(type))
                set("target", st.jsObj)
                set("currentTarget", st.jsObj)
                set("currentTime", jsGlobal.wrap(currentTimeMs))
                set("timelineTime", jsGlobal.wrap(timelineTime))
            }
            scheduler.invokeJsCallbackSafely(inlineHandler, st.jsObj, evtObj)
        }
    }

    private fun applyEffectAtTime(st: AnimationState, localTimeMs: Double, commitMode: Boolean = false): Boolean {
        val eff = st.effect ?: return false
        val target = eff.target ?: return false
        val timing = eff.timing
        if (eff.stops.isEmpty()) return false

        val inBefore = localTimeMs < timing.delayMs
        val activeEnd = if (timing.activeDurationMs.isInfinite()) Double.POSITIVE_INFINITY else timing.delayMs + timing.activeDurationMs
        val inAfter = localTimeMs >= activeEnd

        val fill = timing.fill
        val active = when {
            inBefore -> fill == "backwards" || fill == "both"
            inAfter -> fill == "forwards" || fill == "both"
            else -> true
        }

        if (!active) {
            if (st.appliedActiveStyles) {
                restoreSavedInlineStyles(st)
                st.appliedActiveStyles = false
                return true
            }
            return false
        }

        val overallProgress = when {
            inBefore -> 0.0
            inAfter -> {
                val iters = timing.iterations
                if (iters <= 0.0) 0.0 else {
                    val lastIter = timing.iterationStart + iters
                    val frac = lastIter - floor(lastIter)
                    if (frac == 0.0 && lastIter > 0.0) 1.0 else frac
                }
            }
            timing.durationMs <= 0.0 -> 1.0
            else -> {
                val activeTime = (localTimeMs - timing.delayMs).coerceAtLeast(0.0)
                val rawIter = timing.iterationStart + activeTime / timing.durationMs
                val iterIndex = floor(rawIter).toInt()
                val frac = rawIter - floor(rawIter)
                val isReverse = when (timing.direction) {
                    "reverse" -> true
                    "alternate" -> (iterIndex and 1) == 1
                    "alternate-reverse" -> (iterIndex and 1) == 0
                    else -> false
                }
                if (isReverse) 1.0 - frac else frac
            }
        }.coerceIn(0.0, 1.0)

        val easedProgress = evaluateEasing(timing.easing, overallProgress)
        val interpolated = interpolateStops(eff.stops, easedProgress)
        var changed = false
        for ((prop, value) in interpolated) {
            if (!commitMode && !st.savedInlineOriginals.containsKey(prop)) {
                val existingVal = target.getInlineStyleProperty(prop)
                val existingPrio = target.getInlineStylePriority(prop)
                st.savedInlineOriginals[prop] = if (existingVal.isEmpty()) null else (existingVal to existingPrio)
            }
            if (target.getInlineStyleProperty(prop) != value) {
                target.setInlineStyleProperty(prop, value)
                changed = true
            }
        }
        st.appliedActiveStyles = true
        return changed
    }

    private fun restoreSavedInlineStyles(st: AnimationState) {
        val target = st.effect?.target ?: return
        for ((prop, prev) in st.savedInlineOriginals) {
            if (prev == null) {
                target.removeInlineStyleProperty(prop)
            } else {
                target.setInlineStyleProperty(prop, prev.first, prev.second)
            }
        }
        st.savedInlineOriginals.clear()
    }

    private fun interpolateStops(stops: List<KeyframeStop>, progress: Double): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (stops.isEmpty()) return out
        if (stops.size == 1) {
            out.putAll(stops[0].properties)
            return out
        }

        val allProps = LinkedHashSet<String>()
        for (s in stops) allProps.addAll(s.properties.keys)

        for (prop in allProps) {
            val propStops = stops.filter { it.properties.containsKey(prop) }
            if (propStops.isEmpty()) continue
            if (propStops.size == 1) {
                out[prop] = propStops[0].properties[prop].orEmpty()
                continue
            }
            var prev = propStops.first()
            var next = propStops.last()
            val pFirst = prev.offset ?: 0.0
            val pLast = next.offset ?: 1.0
            if (progress <= pFirst) {
                out[prop] = prev.properties[prop].orEmpty()
                continue
            }
            if (progress >= pLast) {
                out[prop] = next.properties[prop].orEmpty()
                continue
            }
            for (i in 0 until propStops.size - 1) {
                val o0 = propStops[i].offset ?: 0.0
                val o1 = propStops[i + 1].offset ?: 1.0
                if (progress >= o0 && progress <= o1) {
                    prev = propStops[i]
                    next = propStops[i + 1]
                    break
                }
            }
            val o0 = prev.offset ?: 0.0
            val o1 = next.offset ?: 1.0
            val span = o1 - o0
            val rawLocalT = if (span <= 1e-9) 1.0 else ((progress - o0) / span).coerceIn(0.0, 1.0)
            val localT = evaluateEasing(prev.easing, rawLocalT)
            out[prop] = interpolateCssValue(prev.properties[prop].orEmpty(), next.properties[prop].orEmpty(), localT)
        }
        return out
    }

    private fun interpolateCssValue(fromRaw: String, toRaw: String, t: Double): String {
        if (t <= 0.0) return fromRaw
        if (t >= 1.0) return toRaw
        val a = fromRaw.trim()
        val b = toRaw.trim()

        // 1. Numeric + optional CSS unit
        val mA = NUMBER_UNIT_REGEX.matchEntire(a)
        val mB = NUMBER_UNIT_REGEX.matchEntire(b)
        if (mA != null && mB != null && mA.groupValues[2].equals(mB.groupValues[2], ignoreCase = true)) {
            val vA = mA.groupValues[1].toDoubleOrNull()
            val vB = mB.groupValues[1].toDoubleOrNull()
            if (vA != null && vB != null) {
                val v = vA + (vB - vA) * t
                val unit = mA.groupValues[2]
                return "${formatNumber(v)}$unit"
            }
        }

        // 2. Colors
        val cA = RgbaColor.fromCss(a)
        val cB = RgbaColor.fromCss(b)
        if (cA != null && cB != null) {
            val r = (cA.r + (cB.r - cA.r) * t).roundToInt().coerceIn(0, 255)
            val g = (cA.g + (cB.g - cA.g) * t).roundToInt().coerceIn(0, 255)
            val bl = (cA.b + (cB.b - cA.b) * t).roundToInt().coerceIn(0, 255)
            val alpha = ((cA.a + (cB.a - cA.a) * t) / 255.0).coerceIn(0.0, 1.0)
            return if (cA.a >= 255 && cB.a >= 255) {
                "rgb($r, $g, $bl)"
            } else {
                "rgba($r, $g, $bl, ${formatNumber(alpha)})"
            }
        }

        // 3. Matching CSS transform function lists (e.g., translateX(0px) -> translateX(100px))
        val fnA = TRANSFORM_FN_REGEX.findAll(a).toList()
        val fnB = TRANSFORM_FN_REGEX.findAll(b).toList()
        if (fnA.isNotEmpty() && fnA.size == fnB.size &&
            fnA.indices.all { fnA[it].groupValues[1].equals(fnB[it].groupValues[1], ignoreCase = true) }
        ) {
            val parts = ArrayList<String>(fnA.size)
            for (idx in fnA.indices) {
                val name = fnA[idx].groupValues[1]
                val argsA = fnA[idx].groupValues[2].split(',').map { it.trim() }
                val argsB = fnB[idx].groupValues[2].split(',').map { it.trim() }
                if (argsA.size != argsB.size) {
                    return if (t < 0.5) fromRaw else toRaw
                }
                val interpArgs = argsA.indices.map { j -> interpolateCssValue(argsA[j], argsB[j], t) }
                parts.add("$name(${interpArgs.joinToString(", ")})")
            }
            return parts.joinToString(" ")
        }

        return if (t < 0.5) fromRaw else toRaw
    }

    private fun evaluateEasing(easingRaw: String, xIn: Double): Double {
        val x = xIn.coerceIn(0.0, 1.0)
        val e = easingRaw.trim().lowercase()
        return when {
            e.isEmpty() || e == "linear" -> x
            e == "ease" -> solveCubicBezier(0.25, 0.1, 0.25, 1.0, x)
            e == "ease-in" -> solveCubicBezier(0.42, 0.0, 1.0, 1.0, x)
            e == "ease-out" -> solveCubicBezier(0.0, 0.0, 0.58, 1.0, x)
            e == "ease-in-out" -> solveCubicBezier(0.42, 0.0, 0.58, 1.0, x)
            e == "step-start" -> if (x >= 0.0) 1.0 else 0.0
            e == "step-end" -> if (x >= 1.0) 1.0 else 0.0
            e.startsWith("cubic-bezier(") && e.endsWith(")") -> {
                val nums = e.removePrefix("cubic-bezier(").removeSuffix(")").split(',').mapNotNull { it.trim().toDoubleOrNull() }
                if (nums.size == 4) solveCubicBezier(nums[0], nums[1], nums[2], nums[3], x) else x
            }
            e.startsWith("steps(") && e.endsWith(")") -> {
                val parts = e.removePrefix("steps(").removeSuffix(")").split(',').map { it.trim() }
                val count = (parts.getOrNull(0)?.toIntOrNull() ?: 1).coerceAtLeast(1)
                val jumpStart = parts.getOrNull(1)?.contains("start") == true
                if (jumpStart) (ceil(x * count).toInt().coerceIn(0, count)).toDouble() / count
                else (floor(x * count).toInt().coerceIn(0, count)).toDouble() / count
            }
            else -> x
        }
    }

    private fun solveCubicBezier(x1: Double, y1: Double, x2: Double, y2: Double, x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        fun sampleX(t: Double): Double {
            val inv = 1.0 - t
            return 3.0 * inv * inv * t * x1 + 3.0 * inv * t * t * x2 + t * t * t
        }
        fun sampleDX(t: Double): Double {
            val inv = 1.0 - t
            return 3.0 * inv * inv * x1 + 6.0 * inv * t * (x2 - x1) + 3.0 * t * t * (1.0 - x2)
        }
        fun sampleY(t: Double): Double {
            val inv = 1.0 - t
            return 3.0 * inv * inv * t * y1 + 3.0 * inv * t * t * y2 + t * t * t
        }

        var t = x
        for (iter in 0 until 8) {
            val err = sampleX(t) - x
            if (abs(err) < 1e-6) return sampleY(t)
            val d = sampleDX(t)
            if (abs(d) < 1e-6) break
            t = (t - err / d).coerceIn(0.0, 1.0)
        }
        var lo = 0.0
        var hi = 1.0
        t = x
        repeat(16) {
            val sx = sampleX(t)
            if (abs(sx - x) < 1e-6) return sampleY(t)
            if (sx < x) lo = t else hi = t
            t = (lo + hi) * 0.5
        }
        return sampleY(t)
    }

    private fun parseKeyframes(keyframesArg: BaseObject): MutableList<KeyframeStop> {
        val stops = ArrayList<KeyframeStop>()
        if (keyframesArg === Null || keyframesArg === Undefined) return stops

        if (keyframesArg is AbstractArray<*> || keyframesArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined } != null) {
            val len = keyframesArg.get("length", Scopable.OR_NULL)?.toInt() ?: 0
            for (i in 0 until len) {
                val frame = keyframesArg.get(i, Scopable.OR_NULL) ?: continue
                if (frame === Null || frame === Undefined) continue
                val offset = frame.get("offset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble()
                val easing = frame.get("easing", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "linear"
                val props = LinkedHashMap<String, String>()
                if (frame is GenericObject) {
                    for (k in frame.keys()) {
                        if (k == "offset" || k == "easing" || k == "composite") continue
                        val v = frame.get(k, Scopable.OR_NULL)
                        if (v != null && v !== Undefined && v !== Null) {
                            props[toKebabCase(k)] = v.toString()
                        }
                    }
                }
                stops.add(KeyframeStop(offset, easing, props))
            }
        } else if (keyframesArg is GenericObject) {
            // Property-indexed keyframes: { opacity: [0, 1], transform: ['translateX(0px)', 'translateX(100px)'] }
            val easing = keyframesArg.get("easing", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "linear"
            val perPropValues = LinkedHashMap<String, List<String>>()
            var maxCount = 0
            for (k in keyframesArg.keys()) {
                if (k == "offset" || k == "easing" || k == "composite") continue
                val rawVal = keyframesArg.get(k, Scopable.OR_NULL) ?: continue
                if (rawVal === Undefined || rawVal === Null) continue
                val cssProp = toKebabCase(k)
                val list = if (rawVal is AbstractArray<*> || rawVal.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined } != null) {
                    val len = rawVal.get("length", Scopable.OR_NULL)?.toInt() ?: 0
                    (0 until len).mapNotNull { idx ->
                        rawVal.get(idx, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    }
                } else {
                    listOf(rawVal.toString())
                }
                if (list.isNotEmpty()) {
                    perPropValues[cssProp] = list
                    if (list.size > maxCount) maxCount = list.size
                }
            }
            for (idx in 0 until maxCount) {
                val props = LinkedHashMap<String, String>()
                for ((prop, vals) in perPropValues) {
                    val vIdx = if (vals.size == 1) 0 else ((idx.toDouble() / (maxCount - 1).coerceAtLeast(1)) * (vals.size - 1)).roundToInt()
                    props[prop] = vals[vIdx.coerceIn(0, vals.lastIndex)]
                }
                stops.add(KeyframeStop(null, easing, props))
            }
        }

        // Fill in missing offsets evenly per W3C Keyframe spacing algorithm
        if (stops.isNotEmpty()) {
            if (stops.first().offset == null) stops.first().offset = 0.0
            if (stops.size > 1 && stops.last().offset == null) stops.last().offset = 1.0
            var prevKnownIdx = 0
            for (i in 1 until stops.size) {
                val curOff = stops[i].offset
                if (curOff != null) {
                    val gap = i - prevKnownIdx
                    if (gap > 1) {
                        val startOff = stops[prevKnownIdx].offset ?: 0.0
                        val step = (curOff - startOff) / gap
                        for (j in 1 until gap) {
                            stops[prevKnownIdx + j].offset = startOff + step * j
                        }
                    }
                    prevKnownIdx = i
                }
            }
            stops.sortBy { it.offset ?: 0.0 }
        }
        return stops
    }

    private fun parseTimingOptions(optionsArg: BaseObject?): AnimationTiming {
        val timing = AnimationTiming()
        mergeTimingOptions(timing, optionsArg)
        return timing
    }

    private fun mergeTimingOptions(timing: AnimationTiming, optionsArg: BaseObject?) {
        if (optionsArg == null || optionsArg === Undefined || optionsArg === Null) return
        if (optionsArg.typeOf() == "number") {
            timing.durationMs = optionsArg.toDouble().coerceAtLeast(0.0)
            return
        }
        optionsArg.get("duration", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let { d ->
            if (d.typeOf() == "number") {
                timing.durationMs = d.toDouble().coerceAtLeast(0.0)
            } else if (d.toString().equals("auto", ignoreCase = true)) {
                timing.durationMs = 0.0
            } else {
                d.toString().toDoubleOrNull()?.let { timing.durationMs = it.coerceAtLeast(0.0) }
            }
        }
        optionsArg.get("delay", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            timing.delayMs = it.toDouble()
        }
        optionsArg.get("endDelay", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            timing.endDelayMs = it.toDouble()
        }
        optionsArg.get("iterations", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            val v = it.toDouble()
            timing.iterations = if (v.isNaN()) 1.0 else v.coerceAtLeast(0.0)
        }
        optionsArg.get("iterationStart", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            timing.iterationStart = it.toDouble().coerceAtLeast(0.0)
        }
        optionsArg.get("direction", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            timing.direction = it.toString().trim().lowercase()
        }
        optionsArg.get("fill", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            timing.fill = it.toString().trim().lowercase()
        }
        optionsArg.get("easing", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
            timing.easing = it.toString().trim()
        }
    }

    private fun serializeKeyframes(stops: List<KeyframeStop>): GenericArray {
        val arr = stops.map { stop ->
            GenericObject(jsGlobal).apply {
                set("offset", stop.offset?.let { jsGlobal.wrap(it) } ?: Null)
                set("computedOffset", stop.offset?.let { jsGlobal.wrap(it) } ?: jsGlobal.wrap(0.0))
                set("easing", jsGlobal.wrap(stop.easing))
                set("composite", jsGlobal.wrap("auto"))
                for ((k, v) in stop.properties) {
                    set(toCamelCase(k), jsGlobal.wrap(v))
                }
            } as BaseObject?
        }.toTypedArray()
        return GenericArray(jsGlobal, jsGlobal.Array, arr)
    }

    private fun serializeTiming(t: AnimationTiming): GenericObject =
        GenericObject(jsGlobal).apply {
            set("duration", jsGlobal.wrap(t.durationMs))
            set("delay", jsGlobal.wrap(t.delayMs))
            set("endDelay", jsGlobal.wrap(t.endDelayMs))
            set("iterations", jsGlobal.wrap(t.iterations))
            set("iterationStart", jsGlobal.wrap(t.iterationStart))
            set("direction", jsGlobal.wrap(t.direction))
            set("fill", jsGlobal.wrap(t.fill))
            set("easing", jsGlobal.wrap(t.easing))
        }

    private fun serializeComputedTiming(eff: EffectState): GenericObject =
        serializeTiming(eff.timing).apply {
            set("activeDuration", jsGlobal.wrap(eff.timing.activeDurationMs))
            set("endTime", jsGlobal.wrap(eff.timing.endTimeMs))
        }

    private fun createResolvedPromise(value: BaseObject): JSPromise.Instance =
        JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(value) }

    private fun exposeGlobal(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        (jsGlobal.get("window", Scopable.OR_NULL) as? GenericObject)?.setHidden(name, value)
    }

    private fun toKebabCase(raw: String): String {
        if ('-' in raw) return raw.lowercase()
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) {
            if (ch.isUpperCase()) sb.append('-').append(ch.lowercaseChar()) else sb.append(ch)
        }
        return sb.toString()
    }

    private fun toCamelCase(raw: String): String {
        if ('-' !in raw) return raw
        val parts = raw.split('-')
        return buildString {
            append(parts[0])
            for (i in 1 until parts.size) {
                val p = parts[i]
                if (p.isNotEmpty()) append(p[0].uppercaseChar()).append(p.substring(1))
            }
        }
    }

    private fun formatNumber(v: Double): String {
        val rounded = (v * 1000.0).roundToInt() / 1000.0
        val str = rounded.toString()
        return if (str.endsWith(".0")) str.dropLast(2) else str
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }

    private companion object {
        private val NUMBER_UNIT_REGEX = Regex("^(-?\\d+(?:\\.\\d+)?)(px|em|rem|%|deg|rad|turn|vw|vh)?$", RegexOption.IGNORE_CASE)
        private val TRANSFORM_FN_REGEX = Regex("([a-zA-Z0-9]+)\\(([^)]*)\\)")
    }
}
