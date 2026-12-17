package com.nexustools.genericui.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

private val catchLogger = NullLogger("genericui:media")

internal actual object WebAudioContextBridge {

    actual fun ensureCrossOriginAnonymous(mediaPeer: Any?) {
        val rawPeer = if (mediaPeer is WebDomElement) mediaPeer.nativeBrowserPeer else mediaPeer
        if (!WebBrowserDomBridge.isBrowserEnvironment || rawPeer == null) return
        val el: dynamic = rawPeer
        try {
            if (el.crossOrigin != "anonymous") {
                el.crossOrigin = "anonymous"
            }
            if (js("typeof el.setAttribute === 'function'") as Boolean) {
                el.setAttribute("crossorigin", "anonymous")
            }
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }

    actual fun connectMediaElement(mediaPeer: Any?, fftSize: Int): Boolean {
        val rawPeer = if (mediaPeer is WebDomElement) mediaPeer.nativeBrowserPeer else mediaPeer
        if (!WebBrowserDomBridge.isBrowserEnvironment || rawPeer == null) return false
        val el: dynamic = rawPeer
        return try {
            ensureCrossOriginAnonymous(el)
            val win: dynamic = js("window")
            val validFft = coercePowerOfTwoFft(fftSize)
            var ctx: dynamic = win.__genericUiAudioCtx
            if (ctx == null) {
                val ctor: dynamic = win.AudioContext ?: win.webkitAudioContext
                if (ctor == null) return false
                ctx = js("new ctor()")
                win.__genericUiAudioCtx = ctx
            }
            var analyser: dynamic = el.__genericUiAnalyserNode
            if (analyser == null) {
                analyser = ctx.createAnalyser()
                analyser.fftSize = validFft
                analyser.smoothingTimeConstant = 0.8
                val source: dynamic = ctx.createMediaElementSource(el)
                source.connect(analyser)
                analyser.connect(ctx.destination)
                el.__genericUiMediaSourceNode = source
                el.__genericUiAnalyserNode = analyser
            } else {
                analyser.fftSize = validFft
            }
            win.__genericUiActiveAnalyserNode = analyser
            true
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            false
        }
    }

    actual fun resumeAudioContext(): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return try {
            val win: dynamic = js("window")
            val ctx: dynamic = win.__genericUiAudioCtx ?: return false
            if (ctx.state == "suspended" && (js("typeof ctx.resume === 'function'") as Boolean)) {
                ctx.resume()
            }
            true
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            false
        }
    }

    actual fun hasActiveAnalyser(): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment) return false
        return try {
            val win: dynamic = js("window")
            win.__genericUiActiveAnalyserNode != null
        } catch (caughtEx4: Throwable) {
            if (caughtEx4 is CancellationException) throw caughtEx4
            if (caughtEx4 is Error) throw caughtEx4
            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
            false
        }
    }

    actual fun readByteTimeDomainData(fftSize: Int, destination: ByteArray): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment || destination.isEmpty()) return false
        return try {
            val win: dynamic = js("window")
            val analyser: dynamic = win.__genericUiActiveAnalyserNode ?: return false
            val validFft = coercePowerOfTwoFft(fftSize)
            if ((analyser.fftSize as? Int) != validFft) {
                analyser.fftSize = validFft
            }
            val n = destination.size
            val u8: dynamic = js("new Uint8Array(n)")
            analyser.getByteTimeDomainData(u8)
            for (i in 0 until n) {
                destination[i] = ((u8[i] as Int) and 0xFF).toByte()
            }
            true
        } catch (caughtEx5: Throwable) {
            if (caughtEx5 is CancellationException) throw caughtEx5
            if (caughtEx5 is Error) throw caughtEx5
            catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
            false
        }
    }

    actual fun readFloatTimeDomainData(fftSize: Int, destination: FloatArray): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment || destination.isEmpty()) return false
        return try {
            val win: dynamic = js("window")
            val analyser: dynamic = win.__genericUiActiveAnalyserNode ?: return false
            val validFft = coercePowerOfTwoFft(fftSize)
            if ((analyser.fftSize as? Int) != validFft) {
                analyser.fftSize = validFft
            }
            val n = destination.size
            val f32: dynamic = js("new Float32Array(n)")
            analyser.getFloatTimeDomainData(f32)
            for (i in 0 until n) {
                destination[i] = (f32[i] as Number).toFloat()
            }
            true
        } catch (caughtEx6: Throwable) {
            if (caughtEx6 is CancellationException) throw caughtEx6
            if (caughtEx6 is Error) throw caughtEx6
            catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}")
            false
        }
    }

    actual fun readByteFrequencyData(fftSize: Int, destination: ByteArray): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment || destination.isEmpty()) return false
        return try {
            val win: dynamic = js("window")
            val analyser: dynamic = win.__genericUiActiveAnalyserNode ?: return false
            val validFft = coercePowerOfTwoFft(fftSize)
            if ((analyser.fftSize as? Int) != validFft) {
                analyser.fftSize = validFft
            }
            val n = destination.size
            val u8: dynamic = js("new Uint8Array(n)")
            analyser.getByteFrequencyData(u8)
            for (i in 0 until n) {
                destination[i] = ((u8[i] as Int) and 0xFF).toByte()
            }
            true
        } catch (caughtEx7: Throwable) {
            if (caughtEx7 is CancellationException) throw caughtEx7
            if (caughtEx7 is Error) throw caughtEx7
            catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}")
            false
        }
    }

    actual fun readFloatFrequencyData(fftSize: Int, destination: FloatArray): Boolean {
        if (!WebBrowserDomBridge.isBrowserEnvironment || destination.isEmpty()) return false
        return try {
            val win: dynamic = js("window")
            val analyser: dynamic = win.__genericUiActiveAnalyserNode ?: return false
            val validFft = coercePowerOfTwoFft(fftSize)
            if ((analyser.fftSize as? Int) != validFft) {
                analyser.fftSize = validFft
            }
            val n = destination.size
            val f32: dynamic = js("new Float32Array(n)")
            analyser.getFloatFrequencyData(f32)
            for (i in 0 until n) {
                destination[i] = (f32[i] as Number).toFloat()
            }
            true
        } catch (caughtEx8: Throwable) {
            if (caughtEx8 is CancellationException) throw caughtEx8
            if (caughtEx8 is Error) throw caughtEx8
            catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
            false
        }
    }

    private fun coercePowerOfTwoFft(fftSize: Int): Int {
        val clamped = fftSize.coerceIn(32, 32768)
        var p = 32
        while (p < clamped && p < 32768) {
            p = p shl 1
        }
        return p
    }
}
