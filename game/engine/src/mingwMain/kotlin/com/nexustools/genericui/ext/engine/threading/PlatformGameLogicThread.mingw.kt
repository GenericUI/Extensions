@file:OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.nexustools.genericui.ext.engine.threading

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import platform.windows.GetCurrentThreadId

/**
 * Windows native (`mingwMain`) implementation of [PlatformGameLogicThread] backed by a dedicated
 * single-thread coroutine dispatcher named `"GenericUI-GameLogic-Thread"`.
 */
actual object PlatformGameLogicThread {
    actual val threadName: String = "GenericUI-GameLogic-Thread"

    private val lock = KNodePlatformLock()
    private var dispatcher: CloseableCoroutineDispatcher? = null
    private var scope: CoroutineScope? = null
    private var workerThreadId: Int? = null

    private fun ensureScope(): CoroutineScope = lock.withLock {
        val existing = scope
        if (existing != null) return@withLock existing
        val createdDispatcher = newSingleThreadContext(threadName)
        val createdScope = CoroutineScope(SupervisorJob() + createdDispatcher)
        dispatcher = createdDispatcher
        scope = createdScope
        createdScope.launch {
            lock.withLock { workerThreadId = GetCurrentThreadId().toInt() }
        }
        createdScope
    }

    actual fun isOnDedicatedThread(): Boolean {
        val tid = lock.withLock { workerThreadId } ?: return false
        return GetCurrentThreadId().toInt() == tid
    }

    actual fun dispatch(task: () -> Unit) {
        ensureScope().launch {
            lock.withLock {
                if (workerThreadId == null) {
                    workerThreadId = GetCurrentThreadId().toInt()
                }
            }
            task()
        }
    }

    actual fun dispatchDelayed(delayMs: Long, task: () -> Unit) {
        val safeDelay = delayMs.coerceAtLeast(0L)
        ensureScope().launch {
            if (safeDelay > 0L) {
                delay(safeDelay)
            }
            lock.withLock {
                if (workerThreadId == null) {
                    workerThreadId = GetCurrentThreadId().toInt()
                }
            }
            task()
        }
    }

    actual fun shutdown() {
        val (prevScope, prevDispatcher) = lock.withLock {
            val s = scope
            val d = dispatcher
            scope = null
            dispatcher = null
            workerThreadId = null
            s to d
        }
        prevScope?.cancel()
        prevDispatcher?.close()
    }
}
