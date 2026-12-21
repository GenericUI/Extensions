package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.EventLoop
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import com.nexustools.njs.runtime.Undefined
import kotlin.time.TimeSource

/**
 * Single-threaded cooperative scheduler inside the isolated WebView worker managing:
 * - Microtasks & `EventLoop.run()` flushing (Promise chains & `queueMicrotask`)
 * - `setTimeout` / `clearTimeout` / `setInterval` / `clearInterval`
 * - `requestAnimationFrame` / `cancelAnimationFrame`
 * - Deferred observer / transition / animation tick deliveries
 */
class NjsEventScheduler(private val isolatedMicrotasks: Boolean = false) {

    companion object {
        internal fun isBudgetExceeded(t: Throwable?): Boolean {
            var cur = t
            var depth = 0
            while (cur != null && depth < 8) {
                if (cur is NjsExecutionBudgetExceededException) return true
                cur = when (cur) {
                    is JSError.JavaException -> cur.cause
                    else -> cur.cause
                }
                depth++
            }
            return false
        }
    }

    private data class ScheduledTimer(
        val id: Int,
        val dueAtMs: Double,
        val intervalMs: Double?,
        val debugLabel: String = "",
        val callback: () -> Unit
    )

    private data class ScheduledRaf(
        val id: Int,
        val debugLabel: String = "",
        val callback: (Double) -> Unit
    )

    private val startMark = TimeSource.Monotonic.markNow()
    private val microtaskLock = KNodePlatformLock()
    private val localMicrotasks = ArrayDeque<() -> Unit>()
    private val timers = ArrayList<ScheduledTimer>()
    private val rafCallbacks = LinkedHashMap<Int, ScheduledRaf>()
    private var rafStarvedOnPreviousFlush: Boolean = false
    private var nextId: Int = 1

    var onError: ((Throwable) -> Unit)? = null
    var onFrameRenderedTick: (() -> Unit)? = null
    var onSlowTask: ((kind: String, durationMs: Long, detail: String, aborted: Boolean) -> Unit)? = null

    fun nowMs(): Double = startMark.elapsedNow().inWholeMicroseconds / 1000.0

    fun queueMicrotask(task: () -> Unit) {
        val wrapped: () -> Unit = {
            try {
                task()
            } catch (t: Throwable) {
                if (isBudgetExceeded(t)) throw t
                onError?.invoke(t)
            }
        }
        microtaskLock.withLock {
            localMicrotasks.addLast(wrapped)
        }
    }

    fun setTimeout(delayMs: Double, callback: () -> Unit): Int =
        setTimeout(delayMs, "", callback)

    fun setTimeout(delayMs: Double, debugLabel: String, callback: () -> Unit): Int {
        val id = nextId++
        val due = nowMs() + delayMs.coerceAtLeast(0.0)
        timers.add(ScheduledTimer(id, due, null, debugLabel, callback))
        timers.sortBy { it.dueAtMs }
        return id
    }

    fun setInterval(intervalMs: Double, callback: () -> Unit): Int =
        setInterval(intervalMs, "", callback)

    fun setInterval(intervalMs: Double, debugLabel: String, callback: () -> Unit): Int {
        val id = nextId++
        val safeInterval = intervalMs.coerceAtLeast(4.0)
        val due = nowMs() + safeInterval
        timers.add(ScheduledTimer(id, due, safeInterval, debugLabel, callback))
        timers.sortBy { it.dueAtMs }
        return id
    }

    fun clearTimer(id: Int) {
        timers.removeAll { it.id == id }
    }

    fun requestAnimationFrame(callback: (Double) -> Unit): Int =
        requestAnimationFrame("", callback)

    fun requestAnimationFrame(debugLabel: String, callback: (Double) -> Unit): Int {
        val id = nextId++
        rafCallbacks[id] = ScheduledRaf(id, debugLabel, callback)
        return id
    }

    fun cancelAnimationFrame(id: Int) {
        rafCallbacks.remove(id)
    }

    fun drainMicrotasks(onTaskStart: () -> Unit = {}) {
        onTaskStart()
        val start = TimeSource.Monotonic.markNow()
        try {
            var guard = 0
            while (guard < 65_536) {
                val nextLocal = microtaskLock.withLock { localMicrotasks.removeFirstOrNull() }
                if (nextLocal != null) {
                    guard++
                    onTaskStart()
                    nextLocal()
                    continue
                }
                if (!isolatedMicrotasks && EventLoop.pendingMicrotaskCount() > 0) {
                    EventLoop.drainMicrotasks(onMicrotaskStart = onTaskStart)
                    val hasMoreLocal = microtaskLock.withLock { localMicrotasks.isNotEmpty() }
                    if (hasMoreLocal) continue
                }
                break
            }
        } catch (t: Throwable) {
            if (isBudgetExceeded(t)) {
                onSlowTask?.invoke("microtasks", start.elapsedNow().inWholeMilliseconds, "", true)
            }
            throw t
        }
        val elapsedMs = start.elapsedNow().inWholeMilliseconds
        if (elapsedMs >= 500L) {
            onSlowTask?.invoke("microtasks", elapsedMs, "", false)
        }
    }

    fun hasPendingAnimationFrames(): Boolean = rafCallbacks.isNotEmpty()

    fun pendingAnimationFrameCount(): Int = rafCallbacks.size

    fun hasImminentTimers(withinMs: Double = 250.0): Boolean {
        val cutoff = nowMs() + withinMs
        return timers.any { it.dueAtMs <= cutoff }
    }

    fun nextTimerDelayMs(): Long? {
        if (timers.isEmpty()) return null
        val now = nowMs()
        var minDue = Double.POSITIVE_INFINITY
        for (timer in timers) {
            if (timer.dueAtMs < minDue) minDue = timer.dueAtMs
        }
        return (minDue - now).coerceAtLeast(0.0).toLong()
    }

    fun stepAnimationFrames() {
        stepAnimationFramesInternal(shouldYield = { false })
    }

    private fun stepAnimationFramesInternal(
        shouldYield: () -> Boolean,
        onTaskStart: () -> Unit = {}
    ): Int {
        if (rafCallbacks.isEmpty()) return 0
        val timestamp = nowMs()
        val snapshot = rafCallbacks.values.toList()
        rafCallbacks.clear()
        var invoked = 0
        fun requeueFrom(startIndex: Int) {
            if (startIndex >= snapshot.size) return
            val newlyQueued = LinkedHashMap(rafCallbacks)
            rafCallbacks.clear()
            for (j in startIndex until snapshot.size) {
                val entry = snapshot[j]
                rafCallbacks[entry.id] = entry
            }
            rafCallbacks.putAll(newlyQueued)
        }
        for (idx in snapshot.indices) {
            if (idx > 0 && shouldYield()) {
                requeueFrom(idx)
                rafStarvedOnPreviousFlush = true
                break
            }
            invoked++
            val entry = snapshot[idx]
            onTaskStart()
            val rafStart = TimeSource.Monotonic.markNow()
            var rafAborted = false
            try {
                entry.callback(timestamp)
            } catch (t: Throwable) {
                if (isBudgetExceeded(t)) {
                    rafAborted = true
                    onSlowTask?.invoke("raf", rafStart.elapsedNow().inWholeMilliseconds, entry.debugLabel, true)
                    requeueFrom(idx + 1)
                    rafStarvedOnPreviousFlush = true
                    throw t
                }
                onError?.invoke(t)
            }
            if (!rafAborted) {
                val rafElapsed = rafStart.elapsedNow().inWholeMilliseconds
                if (rafElapsed >= 500L) {
                    onSlowTask?.invoke("raf", rafElapsed, entry.debugLabel, false)
                }
            }
        }
        drainMicrotasks(onTaskStart)
        onFrameRenderedTick?.invoke()
        return invoked
    }

    private fun runReadyTimers(
        maxTimers: Int,
        budgetMs: Long,
        flushStart: TimeSource.Monotonic.ValueTimeMark?,
        shouldYield: () -> Boolean,
        onTaskStart: () -> Unit,
        hasRafPendingCheck: Boolean,
        minTimerId: Int = 0
    ): Int {
        var executed = 0
        while (executed < maxTimers) {
            val effectiveTimerBudgetMs = if (hasRafPendingCheck && rafCallbacks.isNotEmpty() && budgetMs < Long.MAX_VALUE) {
                (budgetMs / 2L).coerceAtLeast(50L)
            } else {
                budgetMs
            }
            if (executed > 0 && (shouldYield() || (flushStart != null && flushStart.elapsedNow().inWholeMilliseconds >= effectiveTimerBudgetMs))) {
                break
            }
            val now = nowMs()
            val readyIdx = if (minTimerId > 0) {
                timers.indexOfFirst { it.id >= minTimerId && it.dueAtMs <= now }
            } else {
                timers.indexOfFirst { it.dueAtMs <= now }
            }
            if (readyIdx < 0) break
            val timer = timers.removeAt(readyIdx)
            if (timer.intervalMs != null) {
                timers.add(timer.copy(dueAtMs = now + timer.intervalMs))
                timers.sortBy { it.dueAtMs }
            }
            onTaskStart()
            val timerStart = TimeSource.Monotonic.markNow()
            val timerKind = if (timer.intervalMs != null) "interval" else "timer"
            var timerAborted = false
            try {
                timer.callback()
            } catch (t: Throwable) {
                if (isBudgetExceeded(t)) {
                    timerAborted = true
                    onSlowTask?.invoke(timerKind, timerStart.elapsedNow().inWholeMilliseconds, timer.debugLabel, true)
                    throw t
                }
                onError?.invoke(t)
            }
            if (!timerAborted) {
                val timerElapsed = timerStart.elapsedNow().inWholeMilliseconds
                if (timerElapsed >= 500L) {
                    onSlowTask?.invoke(timerKind, timerElapsed, timer.debugLabel, false)
                }
            }
            drainMicrotasks(onTaskStart)
            executed++
        }
        return executed
    }

    fun flushReadyTimersAndPump(
        maxTimers: Int = 64,
        budgetMs: Long = Long.MAX_VALUE,
        shouldYield: () -> Boolean = { false },
        postRafShouldYield: () -> Boolean = shouldYield,
        onTaskStart: () -> Unit = {},
        ensureRafRunsBeforeFrame: Boolean = false
    ): Int {
        var executed = 0
        val flushStart = if (budgetMs < Long.MAX_VALUE) TimeSource.Monotonic.markNow() else null

        fun flushPostRafReadyTimers(minPostRafTimerId: Int): Int {
            if (postRafShouldYield()) return 0
            val now = nowMs()
            val hasNewPostRafTimer = timers.any { it.id >= minPostRafTimerId && it.dueAtMs <= now }
            if (!hasNewPostRafTimer && timers.none { it.dueAtMs <= now }) return 0
            val softExceeded = shouldYield() || (flushStart != null && flushStart.elapsedNow().inWholeMilliseconds >= budgetMs)
            if (!hasNewPostRafTimer && softExceeded) return 0
            val postStart = if (budgetMs < Long.MAX_VALUE) TimeSource.Monotonic.markNow() else null
            val remainingBudgetMs = if (flushStart == null || budgetMs == Long.MAX_VALUE) {
                Long.MAX_VALUE
            } else {
                (budgetMs - flushStart.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
            }
            val postBudgetMs = if (budgetMs == Long.MAX_VALUE) {
                Long.MAX_VALUE
            } else if (hasNewPostRafTimer) {
                maxOf(remainingBudgetMs, 1_500L)
            } else {
                maxOf(remainingBudgetMs, 250L)
            }
            val postMaxTimers = if (hasNewPostRafTimer) minOf(maxTimers, 32) else minOf(maxTimers, 16)
            return runReadyTimers(
                maxTimers = postMaxTimers,
                budgetMs = postBudgetMs,
                flushStart = postStart,
                shouldYield = postRafShouldYield,
                onTaskStart = onTaskStart,
                hasRafPendingCheck = false,
                minTimerId = if (hasNewPostRafTimer) minPostRafTimerId else 0
            )
        }

        drainMicrotasks(onTaskStart)
        val runRafFirst = rafCallbacks.isNotEmpty() &&
            (rafStarvedOnPreviousFlush || budgetMs <= 500L)
        if (runRafFirst) {
            rafStarvedOnPreviousFlush = false
            val minPostRafTimerId = nextId
            val rafRan = stepAnimationFramesInternal(shouldYield, onTaskStart)
            executed += rafRan
            if (rafRan > 0) {
                executed += flushPostRafReadyTimers(minPostRafTimerId)
            }
            if (shouldYield() || (flushStart != null && flushStart.elapsedNow().inWholeMilliseconds >= budgetMs)) {
                return executed
            }
        }
        executed += runReadyTimers(
            maxTimers = maxTimers,
            budgetMs = budgetMs,
            flushStart = flushStart,
            shouldYield = shouldYield,
            onTaskStart = onTaskStart,
            hasRafPendingCheck = true
        )
        if (rafCallbacks.isNotEmpty()) {
            if (!shouldYield() && (ensureRafRunsBeforeFrame || flushStart == null || flushStart.elapsedNow().inWholeMilliseconds < budgetMs)) {
                rafStarvedOnPreviousFlush = false
                val minPostRafTimerId = nextId
                val rafRan = stepAnimationFramesInternal(shouldYield, onTaskStart)
                executed += rafRan
                if (rafRan > 0) {
                    executed += flushPostRafReadyTimers(minPostRafTimerId)
                }
            } else {
                rafStarvedOnPreviousFlush = true
            }
        } else {
            rafStarvedOnPreviousFlush = false
        }
        return executed
    }

    fun clearAll() {
        microtaskLock.withLock {
            localMicrotasks.clear()
        }
        timers.clear()
        rafCallbacks.clear()
        rafStarvedOnPreviousFlush = false
    }

    fun invokeJsCallbackSafely(fn: BaseFunction, _this: BaseObject = Undefined, vararg args: BaseObject) {
        try {
            fn.call(_this, *args)
        } catch (t: Throwable) {
            if (isBudgetExceeded(t)) throw t
            onError?.invoke(t)
        }
    }
}
