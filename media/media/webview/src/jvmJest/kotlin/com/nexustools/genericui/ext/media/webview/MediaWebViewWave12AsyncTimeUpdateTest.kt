package com.nexustools.genericui.ext.media.webview

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private fun createWave12MediaRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    MediaWebViewExtension.register()
    MediaWebViewFeaturePlugin.registerAlienExtensions()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_MEDIA to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = { },
        onHostBridgeCall = { _, _ -> "" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun buildMonoWavDataUrl(durationSeconds: Double = 2.0, sampleRateHz: Int = 8000): String {
    val sampleCount = (durationSeconds * sampleRateHz).roundToInt().coerceAtLeast(1)
    val dataSize = sampleCount * 2
    val bytes = ByteArray(44 + dataSize)
    fun putAscii(off: Int, text: String) {
        for (i in text.indices) bytes[off + i] = text[i].code.toByte()
    }
    fun putIntLE(off: Int, value: Int) {
        bytes[off] = (value and 0xFF).toByte()
        bytes[off + 1] = ((value ushr 8) and 0xFF).toByte()
        bytes[off + 2] = ((value ushr 16) and 0xFF).toByte()
        bytes[off + 3] = ((value ushr 24) and 0xFF).toByte()
    }
    fun putShortLE(off: Int, value: Int) {
        bytes[off] = (value and 0xFF).toByte()
        bytes[off + 1] = ((value ushr 8) and 0xFF).toByte()
    }
    putAscii(0, "RIFF")
    putIntLE(4, 36 + dataSize)
    putAscii(8, "WAVE")
    putAscii(12, "fmt ")
    putIntLE(16, 16)
    putShortLE(20, 1)
    putShortLE(22, 1)
    putIntLE(24, sampleRateHz)
    putIntLE(28, sampleRateHz * 2)
    putShortLE(32, 2)
    putShortLE(34, 16)
    putAscii(36, "data")
    putIntLE(40, dataSize)
    for (i in 0 until sampleCount) {
        val sample = (sin(2.0 * PI * 440.0 * i / sampleRateHz.toDouble()) * 16000.0).roundToInt()
        putShortLE(44 + i * 2, sample)
    }
    return DataUrlCodec.encodeBytes(bytes, "audio/wav")
}

@JestSuite
val mediaWebViewWave12AsyncTimeUpdateSuite: JestSuiteNode =
    jestSuite("MediaWebViewWave12AsyncTimeUpdateTest") {

        it("mediaHeadlessBufferPlayerGuardsAdvanceFromClockReentrancyAndThrottlesTimeUpdateTo50ms", timeoutMs = 15_000L) {
            val player = MediaHeadlessBufferPlayer()
            try {
                player.setSource(
                    url = "https://example.invalid/reentrancy-test.mp4",
                    options = MediaSourceOptions(
                        seekOffsetSeconds = 0.0,
                        durationOverrideSeconds = 5.0
                    )
                )
                val emittedTimes = ArrayList<Double>()
                val observedPlayingInsideCallback = ArrayList<Boolean>()
                val observedCurrentTimeInsideCallback = ArrayList<Double>()

                player.setOnTimeUpdate { reportedTime ->
                    emittedTimes.add(reportedTime)
                    if (emittedTimes.size > 100) {
                        throw AssertionError("Re-entrant onTimeUpdate loop detected (count=${emittedTimes.size})")
                    }
                    // Reading isPlaying() and getCurrentTimeSeconds() from inside onTimeUpdate must NOT
                    // re-enter advanceFromClock() or recurse infinitely.
                    observedPlayingInsideCallback.add(player.isPlaying())
                    observedCurrentTimeInsideCallback.add(player.getCurrentTimeSeconds())
                }

                player.play()
                expect(emittedTimes.size).toEqual(0)

                // First progression emits initial timeupdate because lastTimeUpdateEmittedSec starts at -1.0.
                player.stepHeadlessPlaybackIfNeeded(0.01)
                expect(emittedTimes.size).toEqual(1)
                expect(observedPlayingInsideCallback).toEqual(listOf(true))
                expect(observedCurrentTimeInsideCallback.size).toEqual(1)

                // Subsequent sub-50ms steps must be throttled.
                player.stepHeadlessPlaybackIfNeeded(0.01)
                player.stepHeadlessPlaybackIfNeeded(0.01)
                expect(emittedTimes.size).toEqual(1)

                // Advancing >= 0.05s beyond the last emitted time triggers the next update.
                player.stepHeadlessPlaybackIfNeeded(0.06)
                expect(emittedTimes.size).toEqual(2)
                expect(abs(emittedTimes[1] - emittedTimes[0]) >= 0.05).toBe(true)

                // Real monotonic clock elapsed >= 50ms -> getCurrentTimeSeconds() triggers advanceFromClock()
                // safely with the re-entrancy guard active during the callback.
                runBlocking { delay(65L) }
                val currentAfterDelay = player.getCurrentTimeSeconds()
                expect(currentAfterDelay > emittedTimes[1]).toBe(true)
                expect(emittedTimes.size).toEqual(3)
                expect(observedPlayingInsideCallback).toEqual(listOf(true, true, true))

                // seekTo resets throttle state so the next small step emits immediately.
                player.seekTo(4.99)
                expect(emittedTimes.size).toEqual(4)
                player.stepHeadlessPlaybackIfNeeded(0.005)
                expect(emittedTimes.size).toEqual(5)

                // Reaching duration (ended) must always emit the final timeupdate even if < 50ms since previous emit.
                var endedCount = 0
                player.setOnEnded { endedCount++ }
                player.stepHeadlessPlaybackIfNeeded(0.02)
                expect(endedCount).toEqual(1)
                expect(emittedTimes.size).toEqual(6)
                expect(emittedTimes.last()).toEqual(5.0)
                expect(player.isPlaying()).toBe(false)

                // stop() resets throttle state cleanly as well.
                player.stop()
                expect(emittedTimes.size).toEqual(7)
                expect(emittedTimes.last()).toEqual(0.0)
            } finally {
                player.dispose()
            }
        }

        it("videoElementCoalescesAndQueuesTimeUpdateAsynchronouslyWithoutSynchronousPropertyGetterDispatch", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave12MediaRuntime(jsErrors = jsErrors)
            MediaExtension.clearProviders()
            MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
            try {
                val wavDataUrl = buildMonoWavDataUrl(durationSeconds = 2.0, sampleRateHz = 8000)
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body>
                      <video id="vid" width="320" height="180"></video>
                      <script>
                        window.__timeUpdates = [];
                        const v = document.getElementById('vid');
                        v.addEventListener('timeupdate', () => {
                          window.__timeUpdates.push({
                            paused: v.paused,
                            currentTime: v.currentTime
                          });
                        });
                      </script>
                    </body></html>
                    """.trimIndent(),
                    "https://media.example.invalid/async-timeupdate.html"
                )

                runtime.evaluateJavaScript("document.getElementById('vid').src = '$wavDataUrl';")
                runtime.stepPeriodicTick(16f)
                runtime.evaluateJavaScript("window.__timeUpdates = [];")

                val vidEl = runtime.engine.document.getElementById("vid")!!
                val playerImpl = WebMediaElementController.getAttachedVideoPlayerImpl(vidEl)!!

                // Start playback and trigger multiple onTimeUpdate notifications before flushing scheduler timers.
                runtime.evaluateJavaScript("document.getElementById('vid').play();")
                playerImpl.delegate.stepHeadlessPlaybackIfNeeded(0.06)
                playerImpl.delegate.stepHeadlessPlaybackIfNeeded(0.06)
                playerImpl.delegate.stepHeadlessPlaybackIfNeeded(0.06)

                // Allow > 50ms monotonic clock advancement, then read v.paused and v.currentTime from JS.
                // timeupdate must NOT fire synchronously during property getter access.
                runBlocking { delay(65L) }
                val beforeFlush = runtime.evaluateJavaScript(
                    """
                    (function () {
                      const v = document.getElementById('vid');
                      const isPaused = v.paused;
                      const ct = v.currentTime;
                      return isPaused + '|' + (ct > 0) + '|' + window.__timeUpdates.length;
                    })();
                    """.trimIndent()
                ).second
                expect(beforeFlush).toEqual("false|true|0")

                // Flushing scheduler timers must deliver a single coalesced timeupdate event.
                runtime.stepPeriodicTick(16f)
                val afterFlushLen = runtime.evaluateJavaScript("window.__timeUpdates.length").second
                val afterFlushEntry = runtime.evaluateJavaScript(
                    "window.__timeUpdates[0].paused + '|' + (window.__timeUpdates[0].currentTime > 0)"
                ).second
                expect(afterFlushLen).toEqual("1")
                expect(afterFlushEntry).toEqual("false|true")
                expect(jsErrors).toEqual(emptyList<String>())
            } finally {
                runtime.dispose()
                MediaExtension.clearProviders()
            }
        }
    }
