@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.media.audio

@JsFun(
    "() => typeof window !== 'undefined' && window !== null && " +
        "(typeof window.AudioContext === 'function' || typeof window.webkitAudioContext === 'function') && " +
        "typeof AudioWorkletNode === 'function' && typeof Blob === 'function' && " +
        "typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function'"
)
private external fun wasmIsAudioWorkletOutputSupported(): Boolean

@JsFun("""(streamId, sampleRate, channels, workletCapacityFrames, onNeedData, onStats, onError) => {
    if (typeof window === 'undefined' || !window) {
        onError('Web Audio is unavailable outside browser window.');
        return;
    }
    try {
        const Ctor = window.AudioContext || window.webkitAudioContext;
        if (!Ctor) {
            onError('AudioContext is unavailable.');
            return;
        }
        let ctx;
        try {
            ctx = new Ctor({ sampleRate: sampleRate });
        } catch (_e) {
            ctx = new Ctor();
        }
        const map = (window.__genericUiAudioOutputStreams = window.__genericUiAudioOutputStreams || {});
        const entry = { ctx: ctx, node: null, workletReady: false, closed: false };
        map[streamId] = entry;
        const src = `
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
      const s = msg.samples;
      const frames = (s.length / this.channels) | 0;
      const used = this.writePos - this.readPos;
      const free = this.capacityFrames - used;
      const toWrite = Math.min(frames, free);
      for (let f = 0; f < toWrite; f++) {
        const dstBase = ((this.writePos + f) % this.capacityFrames) * this.channels;
        const srcBase = f * this.channels;
        for (let c = 0; c < this.channels; c++) {
          this.ring[dstBase + c] = s[srcBase + c];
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
registerProcessor('genericui-pcm-output', GenericUiPcmOutputProcessor);`;
        const blob = new Blob([src], { type: 'application/javascript' });
        const blobUrl = URL.createObjectURL(blob);
        ctx.audioWorklet.addModule(blobUrl).then(
            () => {
                URL.revokeObjectURL(blobUrl);
                if (entry.closed) {
                    if (typeof ctx.close === 'function') ctx.close();
                    return;
                }
                const node = new AudioWorkletNode(ctx, 'genericui-pcm-output', {
                    numberOfInputs: 0,
                    numberOfOutputs: 1,
                    outputChannelCount: [channels],
                    processorOptions: { channels: channels, capacityFrames: workletCapacityFrames }
                });
                node.port.onmessage = (ev) => {
                    const d = ev && ev.data;
                    if (d && d.type === 'stats') {
                        onStats(d.consumed | 0, d.underruns | 0);
                        onNeedData();
                    }
                };
                node.connect(ctx.destination);
                entry.node = node;
                entry.workletReady = true;
                onNeedData();
            },
            (err) => {
                URL.revokeObjectURL(blobUrl);
                onError(String((err && err.message) || 'AudioWorklet addModule failed'));
            }
        );
    } catch (e) {
        onError(String((e && e.message) || 'Failed to initialize Web AudioWorklet output.'));
    }
}""")
private external fun wasmStartStream(
    streamId: Int,
    sampleRate: Int,
    channels: Int,
    workletCapacityFrames: Int,
    onNeedData: () -> Unit,
    onStats: (Int, Int) -> Unit,
    onError: (String) -> Unit
)

@JsFun("(streamId) => !!(typeof window !== 'undefined' && window.__genericUiAudioOutputStreams && window.__genericUiAudioOutputStreams[streamId] && window.__genericUiAudioOutputStreams[streamId].workletReady && !window.__genericUiAudioOutputStreams[streamId].closed)")
private external fun wasmIsStreamReady(streamId: Int): Boolean

@JsFun("(n) => new Float32Array(n)")
private external fun wasmCreateFloat32Array(n: Int): JsAny

@JsFun("(arr, i, v) => { arr[i] = v; }")
private external fun wasmSetFloat32(arr: JsAny, i: Int, v: Float)

@JsFun("""(streamId, f32) => {
    const map = typeof window !== 'undefined' ? window.__genericUiAudioOutputStreams : null;
    if (!map) return false;
    const entry = map[streamId];
    if (!entry || entry.closed || !entry.workletReady || !entry.node) return false;
    entry.node.port.postMessage({ type: 'pcm', samples: f32 }, [f32.buffer]);
    return true;
}""")
private external fun wasmPostFloat32(streamId: Int, f32: JsAny): Boolean

@JsFun("""(streamId) => {
    const map = typeof window !== 'undefined' ? window.__genericUiAudioOutputStreams : null;
    if (!map) return;
    const entry = map[streamId];
    if (!entry) return;
    entry.closed = true;
    entry.workletReady = false;
    if (entry.node) {
        try { entry.node.port.onmessage = null; entry.node.disconnect(); } catch (_e) {}
    }
    if (entry.ctx && typeof entry.ctx.close === 'function') {
        try { entry.ctx.close(); } catch (_e) {}
    }
    delete map[streamId];
}""")
private external fun wasmStopStream(streamId: Int)

@JsFun("""(hasId, streamId) => {
    if (typeof window === 'undefined') return;
    const map = window.__genericUiAudioOutputStreams;
    if (hasId && map) {
        const entry = map[streamId];
        if (entry && entry.ctx && entry.ctx.state === 'suspended' && typeof entry.ctx.resume === 'function') {
            try { entry.ctx.resume(); } catch (_e) {}
        }
        return;
    }
    if (map) {
        for (const k of Object.keys(map)) {
            const e = map[k];
            if (e && e.ctx && e.ctx.state === 'suspended' && typeof e.ctx.resume === 'function') {
                try { e.ctx.resume(); } catch (_e) {}
            }
        }
    }
    const shared = window.__genericUiAudioCtx;
    if (shared && shared.state === 'suspended' && typeof shared.resume === 'function') {
        try { shared.resume(); } catch (_e) {}
    }
}""")
private external fun wasmResumeAudioContext(hasId: Boolean, streamId: Int)

internal actual object WebAudioOutputInterop {
    actual fun isAudioWorkletOutputSupported(): Boolean = wasmIsAudioWorkletOutputSupported()

    actual fun startStream(
        streamId: Int,
        sampleRate: Int,
        channels: Int,
        workletCapacityFrames: Int,
        onNeedData: () -> Unit,
        onStats: (consumedFrames: Int, totalWorkletUnderruns: Int) -> Unit,
        onError: (message: String) -> Unit
    ) {
        wasmStartStream(streamId, sampleRate, channels, workletCapacityFrames, onNeedData, onStats, onError)
    }

    actual fun postFloatPcm(streamId: Int, samples: FloatArray, sampleCount: Int): Boolean {
        if (sampleCount <= 0 || !wasmIsAudioWorkletOutputSupported() || !wasmIsStreamReady(streamId)) {
            return false
        }
        val f32 = wasmCreateFloat32Array(sampleCount)
        for (i in 0 until sampleCount) {
            wasmSetFloat32(f32, i, samples[i])
        }
        return wasmPostFloat32(streamId, f32)
    }

    actual fun stopStream(streamId: Int) = wasmStopStream(streamId)

    actual fun resumeAudioContext(streamId: Int?) {
        wasmResumeAudioContext(streamId != null, streamId ?: 0)
    }
}
