package com.nexustools.genericui.android

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import com.nexustools.genericui.core.Disposable
import kotlin.concurrent.Volatile

/**
 * Registry providing the active [AndroidFrameClock] used by [AndroidAbstractCanvasImpl].
 */
object AndroidFrameClockProvider {
    @Volatile
    private var customClock: AndroidFrameClock? = null

    private val defaultClock: AndroidFrameClock = ChoreographerAndroidFrameClock()

    @Volatile
    internal var syntheticImmediateVsyncDetected: Boolean = false
        private set

    internal val isRobolectricRuntime: Boolean by lazy {
        val fingerprintMatch = try {
            android.os.Build.FINGERPRINT?.equals("robolectric", ignoreCase = true) == true
        } catch (_: Throwable) {
            false
        }
        if (fingerprintMatch) return@lazy true
        try {
            Class.forName("org.robolectric.RuntimeEnvironment")
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getClock(): AndroidFrameClock = customClock ?: defaultClock

    fun hasCustomClock(): Boolean = customClock != null

    fun overrideForTesting(clock: AndroidFrameClock) {
        customClock = clock
    }

    fun reset() {
        customClock = null
        syntheticImmediateVsyncDetected = false
    }

    private class ChoreographerAndroidFrameClock : AndroidFrameClock {
        override fun scheduleFrame(onFrame: (timestampMs: Double) -> Unit): Disposable {
            val mainLooper = Looper.getMainLooper()
                ?: error("Choreographer requires a prepared main Looper; install a test clock via AndroidFrameClockProvider.overrideForTesting.")
            var cancelled = false
            var postedCallback: Choreographer.FrameCallback? = null
            val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
                if (!cancelled) {
                    onFrame(frameTimeNanos / 1_000_000.0)
                }
            }
            val postCallback = {
                if (!cancelled) {
                    postedCallback = frameCallback
                    val beforeUptimeMs = try {
                        SystemClock.uptimeMillis()
                    } catch (_: Throwable) {
                        Long.MIN_VALUE
                    }
                    val beforeWallNs = System.nanoTime()
                    Choreographer.getInstance().postFrameCallback(frameCallback)
                    if (beforeUptimeMs >= 0L) {
                        val afterUptimeMs = try {
                            SystemClock.uptimeMillis()
                        } catch (_: Throwable) {
                            Long.MIN_VALUE
                        }
                        val wallElapsedNs = (System.nanoTime() - beforeWallNs).coerceAtLeast(0L)
                        val uptimeDeltaMs = afterUptimeMs - beforeUptimeMs
                        syntheticImmediateVsyncDetected =
                            uptimeDeltaMs >= 2L && uptimeDeltaMs * 1_000_000L > wallElapsedNs + 1_500_000L
                    }
                }
            }
            if (Thread.currentThread() === mainLooper.thread) {
                postCallback()
            } else {
                Handler(mainLooper).post(postCallback)
            }
            return object : Disposable {
                override var isDisposed: Boolean = false
                override fun dispose() {
                    if (isDisposed) return
                    isDisposed = true
                    cancelled = true
                    val cb = postedCallback ?: return
                    if (Thread.currentThread() === mainLooper.thread) {
                        Choreographer.getInstance().removeFrameCallback(cb)
                    } else {
                        Handler(mainLooper).post {
                            Choreographer.getInstance().removeFrameCallback(cb)
                        }
                    }
                }
            }
        }
    }
}
