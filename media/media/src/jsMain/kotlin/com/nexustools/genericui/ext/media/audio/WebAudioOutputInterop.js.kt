package com.nexustools.genericui.ext.media.audio

import com.nexustools.knode.nulllogger.NullLogger
import kotlin.coroutines.cancellation.CancellationException

private val catchLogger = NullLogger("genericui:media:audio")

private const val WORKLET_PROCESSOR_JS: String = """
class GenericUiPcmOutputProcessor extends AudioWorkletProcessor {
  constructor(options) {
    super();
    const opts = (options && options.processorOptions) || {};
    this.channels = Math.max(1, opts.channels || 1);
    this.capacityFrames = Math.max(256, opts.capacityFrames || 2048);
    this.ring = new Float32Array(this.capacityFrames * this.channels);
    this.writePos = 0;
    this.readPos = 0;
    this.underruns = 0;
    this.lastReportedRead = 0;
    this.lastReportedUnderruns = 0;
    this.port.onmessage = (ev) => {
      const msg = ev.data;
      if (!msg || msg.type !== 'pcm' || !msg.samples) return;
      const src = msg.samples;
      const frames = (src.length / this.channels) | 0;
      const used = this.writePos - this.readPos;
      const free = this.capacityFrames - used;
      const toWrite = Math.min(frames, free);
      for (let f = 0; f < toWrite; f++) {
        const dstBase = ((this.writePos + f) % this.capacityFrames) * this.channels;
        const srcBase = f * this.channels;
        for (let c = 0; c < this.channels; c++) {
          this.ring[dstBase + c] = src[srcBase + c];
        }
      }
      this.writePos += toWrite;
    };
  }
  process(inputs, outputs) {
    const output = outputs[0];
    if (!output || output.length === 0) return true;
    const frames = output[0].length;
    const avail = this.writePos - this.readPos;
    const toRead = Math.min(frames, avail);
    for (let f = 0; f < toRead; f++) {
      const srcBase = ((this.readPos + f) % this.capacityFrames) * this.channels;
      for (let ch = 0; ch < output.length; ch++) {
        const srcCh = ch < this.channels ? ch : 0;
        output[ch][f] = this.ring[srcBase + srcCh];
      }
    }
    if (toRead < frames) {
      for (let ch = 0; ch < output.length; ch++) {
        for (let f = toRead; f < frames; f++) {
          output[ch][f] = 0;
        }
      }
      this.underruns++;
    }
    this.readPos += toRead;
    const deltaRead = this.readPos - this.lastReportedRead;
    if (deltaRead > 0 || this.underruns !== this.lastReportedUnderruns) {
      this.lastReportedRead = this.readPos;
      this.lastReportedUnderruns = this.underruns;
      this.port.postMessage({ type: 'stats', consumed: deltaRead, underruns: this.underruns });
    }
    return true;
  }
}
registerProcessor('genericui-pcm-output', GenericUiPcmOutputProcessor);
"""

internal actual object WebAudioOutputInterop {

    actual fun isAudioWorkletOutputSupported(): Boolean = js(
        "typeof window !== 'undefined' && window !== null && " +
            "(typeof window.AudioContext === 'function' || typeof window.webkitAudioContext === 'function') && " +
            "typeof AudioWorkletNode === 'function' && typeof Blob === 'function' && " +
            "typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function'"
    ) as Boolean

    actual fun startStream(
        streamId: Int,
        sampleRate: Int,
        channels: Int,
        workletCapacityFrames: Int,
        onNeedData: () -> Unit,
        onStats: (consumedFrames: Int, totalWorkletUnderruns: Int) -> Unit,
        onError: (message: String) -> Unit
    ) {
        if (!isAudioWorkletOutputSupported()) {
            onError("Web AudioWorklet is unavailable.")
            return
        }
        try {
            val win: dynamic = js("window")
            val ctor: dynamic = win.AudioContext ?: win.webkitAudioContext
            val ctx: dynamic = try {
                js("new ctor({ sampleRate: sampleRate })")
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                js("new ctor()")
            }
            val map: dynamic = js("(window.__genericUiAudioOutputStreams = window.__genericUiAudioOutputStreams || {})")
            val entry: dynamic = js("({ ctx: ctx, node: null, workletReady: false, closed: false })")
            map[streamId] = entry

            val processorSource = WORKLET_PROCESSOR_JS
            val blob: dynamic = js("new Blob([processorSource], { type: 'application/javascript' })")
            val blobUrl: String = js("URL.createObjectURL(blob)") as String
            ctx.audioWorklet.addModule(blobUrl).then(
                { _: dynamic ->
                    js("URL.revokeObjectURL(blobUrl)")
                    if (entry.closed == true) {
                        try {
                            ctx.close()
                        } catch (closeErr: Throwable) {
                            if (closeErr is Error) throw closeErr
                            catchLogger.debug("Recovered AudioContext close error: ${closeErr.message ?: closeErr}")
                        }
                        return@then null
                    }
                    val nodeOpts: dynamic = js(
                        "({ numberOfInputs: 0, numberOfOutputs: 1, outputChannelCount: [channels], " +
                            "processorOptions: { channels: channels, capacityFrames: workletCapacityFrames } })"
                    )
                    val node: dynamic = js("new AudioWorkletNode(ctx, 'genericui-pcm-output', nodeOpts)")
                    node.port.onmessage = { ev: dynamic ->
                        val data: dynamic = ev?.data
                        if (data != null && data.type == "stats") {
                            val consumed = (data.consumed as? Number)?.toInt() ?: 0
                            val underruns = (data.underruns as? Number)?.toInt() ?: 0
                            onStats(consumed, underruns)
                            onNeedData()
                        }
                    }
                    node.connect(ctx.destination)
                    entry.node = node
                    entry.workletReady = true
                    onNeedData()
                    null
                },
                { err: dynamic ->
                    js("URL.revokeObjectURL(blobUrl)")
                    val msg = (err?.message as? String) ?: "AudioWorklet addModule failed"
                    onError(msg)
                    null
                }
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            onError(t.message ?: "Failed to initialize Web AudioWorklet output.")
        }
    }

    actual fun postFloatPcm(streamId: Int, samples: FloatArray, sampleCount: Int): Boolean {
        if (!isAudioWorkletOutputSupported() || sampleCount <= 0) return false
        return try {
            val map: dynamic = js("window.__genericUiAudioOutputStreams") ?: return false
            val entry: dynamic = map[streamId] ?: return false
            if (entry.closed == true || entry.workletReady != true || entry.node == null) return false
            val f32: dynamic = js("new Float32Array(sampleCount)")
            for (i in 0 until sampleCount) {
                f32[i] = samples[i]
            }
            val msg: dynamic = js("({ type: 'pcm', samples: f32 })")
            val transfer: dynamic = js("([f32.buffer])")
            entry.node.port.postMessage(msg, transfer)
            true
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            catchLogger.debug("Recovered Web postFloatPcm error: ${t.message ?: t}")
            false
        }
    }

    actual fun stopStream(streamId: Int) {
        if (!isAudioWorkletOutputSupported()) return
        try {
            val map: dynamic = js("window.__genericUiAudioOutputStreams") ?: return
            val entry: dynamic = map[streamId] ?: return
            entry.closed = true
            entry.workletReady = false
            val node: dynamic = entry.node
            if (node != null) {
                try {
                    node.port.onmessage = null
                    node.disconnect()
                } catch (t: Throwable) {
                    if (t is Error) throw t
                    catchLogger.debug("Recovered AudioWorkletNode disconnect error: ${t.message ?: t}")
                }
            }
            val ctx: dynamic = entry.ctx
            if (ctx != null && js("typeof ctx.close === 'function'") as Boolean) {
                ctx.close()
            }
            js("delete window.__genericUiAudioOutputStreams[streamId]")
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            catchLogger.debug("Recovered Web stopStream error: ${t.message ?: t}")
        }
    }

    actual fun resumeAudioContext(streamId: Int?) {
        if (!isAudioWorkletOutputSupported()) return
        try {
            val map: dynamic = js("window.__genericUiAudioOutputStreams")
            if (streamId != null && map != null) {
                val entry: dynamic = map[streamId]
                val ctx: dynamic = entry?.ctx
                if (ctx != null && ctx.state == "suspended" && (js("typeof ctx.resume === 'function'") as Boolean)) {
                    ctx.resume()
                }
                return
            }
            if (map != null) {
                js(
                    "for (var k in window.__genericUiAudioOutputStreams) { " +
                        "var e = window.__genericUiAudioOutputStreams[k]; " +
                        "if (e && e.ctx && e.ctx.state === 'suspended' && typeof e.ctx.resume === 'function') e.ctx.resume(); }"
                )
            }
            val sharedCtx: dynamic = js("window.__genericUiAudioCtx")
            if (sharedCtx != null && sharedCtx.state == "suspended" && (js("typeof sharedCtx.resume === 'function'") as Boolean)) {
                sharedCtx.resume()
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            catchLogger.debug("Recovered Web resumeAudioContext error: ${t.message ?: t}")
        }
    }
}
