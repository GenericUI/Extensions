@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.capture

@JsFun("() => typeof navigator !== 'undefined' && !!navigator && !!navigator.mediaDevices && typeof navigator.mediaDevices.getUserMedia === 'function'")
private external fun wasmIsMediaDevicesSupported(): Boolean

@JsFun("() => typeof navigator !== 'undefined' && !!navigator && !!navigator.mediaDevices && typeof navigator.mediaDevices.getDisplayMedia === 'function'")
private external fun wasmIsDisplayMediaSupported(): Boolean

@JsFun("() => (typeof window !== 'undefined' && window.__genericUiCaptureDevices) ? String(window.__genericUiCaptureDevices) : ''")
private external fun wasmGetCachedDevices(): String

@JsFun("""(onComplete) => {
    if (typeof navigator === 'undefined' || !navigator || !navigator.mediaDevices || typeof navigator.mediaDevices.enumerateDevices !== 'function') {
        onComplete('');
        return;
    }
    navigator.mediaDevices.enumerateDevices().then(
        (devs) => {
            const rows = [];
            for (let i = 0; i < (devs ? devs.length : 0); i++) {
                const d = devs[i]; if (!d) continue;
                rows.push(String(d.deviceId || '') + '\u001F' + String(d.kind || '') + '\u001F' + String(d.label || '') + '\u001F' + String(d.groupId || ''));
            }
            const enc = rows.join('\u001E');
            if (typeof window !== 'undefined') window.__genericUiCaptureDevices = enc;
            onComplete(enc);
        },
        () => onComplete('')
    );
}""")
private external fun wasmRefreshDevices(onComplete: (String) -> Unit)

@JsFun("""(audio, video, audioDeviceId, videoDeviceId, width, height, frameRate, facingMode, sampleRate, channelCount, onSuccess, onError) => {
    if (typeof navigator === 'undefined' || !navigator || !navigator.mediaDevices || typeof navigator.mediaDevices.getUserMedia !== 'function') {
        onError('NotSupportedError', 'navigator.mediaDevices.getUserMedia is unavailable.');
        return;
    }
    const c = {};
    if (audio) {
        const a = {};
        if (audioDeviceId) a.deviceId = audioDeviceId;
        if (sampleRate > 0) a.sampleRate = sampleRate;
        if (channelCount > 0) a.channelCount = channelCount;
        c.audio = a;
    } else {
        c.audio = false;
    }
    if (video) {
        const v = {};
        if (videoDeviceId) v.deviceId = videoDeviceId;
        if (width > 0) v.width = width;
        if (height > 0) v.height = height;
        if (frameRate > 0) v.frameRate = frameRate;
        if (facingMode) v.facingMode = facingMode;
        c.video = v;
    } else {
        c.video = false;
    }
    navigator.mediaDevices.getUserMedia(c).then(
        (stream) => {
            const tracks = stream.getTracks();
            const map = (typeof window !== 'undefined') ? (window.__genericUiCaptureTracks = window.__genericUiCaptureTracks || {}) : {};
            const rows = [];
            for (let i = 0; i < tracks.length; i++) {
                const t = tracks[i]; if (!t) continue;
                const id = String(t.id || ('web-track-' + i));
                map[id] = t;
                const s = (typeof t.getSettings === 'function') ? (t.getSettings() || {}) : {};
                rows.push(id + '\u001F' + String(t.kind || 'audio') + '\u001F' + String(t.label || '') + '\u001F' + String(s.deviceId || '') + '\u001F' + String(s.sampleRate || 48000) + '\u001F' + String(s.channelCount || 1) + '\u001F' + String(s.width || 0) + '\u001F' + String(s.height || 0) + '\u001F' + String(s.frameRate || 30));
            }
            onSuccess(rows.join('\u001E'));
        },
        (err) => onError(String((err && err.name) || 'NotAllowedError'), String((err && err.message) || 'getUserMedia failed'))
    );
}""")
private external fun wasmRequestUserMedia(
    audio: Boolean,
    video: Boolean,
    audioDeviceId: String,
    videoDeviceId: String,
    width: Int,
    height: Int,
    frameRate: Double,
    facingMode: String,
    sampleRate: Int,
    channelCount: Int,
    onSuccess: (String) -> Unit,
    onError: (String, String) -> Unit
)

@JsFun("""(video, audio, width, height, frameRate, onSuccess, onError) => {
    if (typeof navigator === 'undefined' || !navigator || !navigator.mediaDevices || typeof navigator.mediaDevices.getDisplayMedia !== 'function') {
        onError('NotSupportedError', 'navigator.mediaDevices.getDisplayMedia is unavailable.');
        return;
    }
    const c = { audio: !!audio };
    if (video) {
        const v = {};
        if (width > 0) v.width = width;
        if (height > 0) v.height = height;
        if (frameRate > 0) v.frameRate = frameRate;
        c.video = v;
    } else {
        c.video = true;
    }
    navigator.mediaDevices.getDisplayMedia(c).then(
        (stream) => {
            const tracks = stream.getTracks();
            const map = (typeof window !== 'undefined') ? (window.__genericUiCaptureTracks = window.__genericUiCaptureTracks || {}) : {};
            const rows = [];
            for (let i = 0; i < tracks.length; i++) {
                const t = tracks[i]; if (!t) continue;
                const id = String(t.id || ('web-display-' + i));
                map[id] = t;
                const s = (typeof t.getSettings === 'function') ? (t.getSettings() || {}) : {};
                rows.push(id + '\u001F' + String(t.kind || 'video') + '\u001F' + String(t.label || '') + '\u001F' + String(s.deviceId || '') + '\u001F' + String(s.sampleRate || 48000) + '\u001F' + String(s.channelCount || 1) + '\u001F' + String(s.width || 0) + '\u001F' + String(s.height || 0) + '\u001F' + String(s.frameRate || 30));
            }
            onSuccess(rows.join('\u001E'));
        },
        (err) => onError(String((err && err.name) || 'NotAllowedError'), String((err && err.message) || 'getDisplayMedia failed'))
    );
}""")
private external fun wasmRequestDisplayMedia(
    video: Boolean,
    audio: Boolean,
    width: Int,
    height: Int,
    frameRate: Double,
    onSuccess: (String) -> Unit,
    onError: (String, String) -> Unit
)

@JsFun("""(trackId) => {
    if (typeof window === 'undefined') return;
    if (window.__genericUiCaptureAudioPipelines && window.__genericUiCaptureAudioPipelines[trackId]) {
        const p = window.__genericUiCaptureAudioPipelines[trackId];
        p.stopped = true;
        try { if (p.reader) p.reader.cancel(); } catch (_e) {}
        try { if (p.node) { p.node.port.onmessage = null; p.node.disconnect(); } } catch (_e) {}
        try { if (p.source) p.source.disconnect(); } catch (_e) {}
        try { if (p.gain) p.gain.disconnect(); } catch (_e) {}
        try { if (p.ctx && typeof p.ctx.close === 'function') p.ctx.close(); } catch (_e) {}
        delete window.__genericUiCaptureAudioPipelines[trackId];
    }
    if (window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) {
        window.__genericUiCaptureTracks[trackId].stop();
        delete window.__genericUiCaptureTracks[trackId];
    }
}""")
private external fun wasmStopTrack(trackId: String)

@JsFun("(trackId, enabled) => { if (typeof window !== 'undefined' && window.__genericUiCaptureTracks && window.__genericUiCaptureTracks[trackId]) { window.__genericUiCaptureTracks[trackId].enabled = !!enabled; } }")
private external fun wasmSetTrackEnabled(trackId: String, enabled: Boolean)

@JsFun("(arr, idx) => (arr[idx] | 0)")
private external fun wasmGetInt16(arr: JsAny, idx: Int): Int

@JsFun("""(trackId, sampleRate, channelCount, onChunk) => {
    if (typeof window === 'undefined') return;
    const tracks = window.__genericUiCaptureTracks;
    const track = tracks && tracks[trackId];
    if (!track || track.kind !== 'audio') return;
    const pipelines = (window.__genericUiCaptureAudioPipelines = window.__genericUiCaptureAudioPipelines || {});
    const pipeline = { stopped: false, reader: null, ctx: null, node: null, source: null, gain: null };
    pipelines[trackId] = pipeline;

    const workletSrc = `
class GenericUiPcmCaptureProcessor extends AudioWorkletProcessor {
  constructor(options) {
    super();
    const opts = (options && options.processorOptions) || {};
    this.targetChannels = Math.max(1, Math.min(2, opts.channels || 1));
  }
  process(inputs) {
    const input = inputs[0];
    if (!input || input.length === 0) return true;
    const frames = input[0].length;
    if (frames <= 0) return true;
    const srcCh = input.length;
    const dstCh = this.targetChannels;
    const pcm16 = new Int16Array(frames * dstCh);
    for (let f = 0; f < frames; f++) {
      if (dstCh === 1) {
        let sum = 0;
        for (let c = 0; c < srcCh; c++) sum += input[c][f];
        const s = Math.max(-1, Math.min(1, sum / srcCh));
        pcm16[f] = Math.round(s * 32767);
      } else {
        for (let c = 0; c < dstCh; c++) {
          const sc = c < srcCh ? c : 0;
          const s = Math.max(-1, Math.min(1, input[sc][f]));
          pcm16[f * dstCh + c] = Math.round(s * 32767);
        }
      }
    }
    this.port.postMessage(pcm16, [pcm16.buffer]);
    return true;
  }
}
registerProcessor('genericui-pcm-capture', GenericUiPcmCaptureProcessor);`;

    function startWorklet() {
        if (pipeline.stopped) return;
        const Ctor = window.AudioContext || window.webkitAudioContext;
        if (!Ctor || typeof AudioWorkletNode !== 'function' || typeof Blob !== 'function' || typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
            return;
        }
        let ctx;
        try { ctx = new Ctor({ sampleRate: sampleRate }); } catch (_e) { ctx = new Ctor(); }
        pipeline.ctx = ctx;
        if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
            try { ctx.resume(); } catch (_e) {}
        }
        const source = ctx.createMediaStreamSource(new MediaStream([track]));
        pipeline.source = source;
        const blob = new Blob([workletSrc], { type: 'application/javascript' });
        const blobUrl = URL.createObjectURL(blob);
        ctx.audioWorklet.addModule(blobUrl).then(
            () => {
                URL.revokeObjectURL(blobUrl);
                if (pipeline.stopped) {
                    try { if (typeof ctx.close === 'function') ctx.close(); } catch (_e) {}
                    return;
                }
                const targetCh = Math.max(1, Math.min(2, channelCount || 1));
                const node = new AudioWorkletNode(ctx, 'genericui-pcm-capture', {
                    numberOfInputs: 1,
                    numberOfOutputs: 1,
                    channelCount: targetCh,
                    processorOptions: { channels: targetCh }
                });
                const gain = ctx.createGain();
                gain.gain.value = 0;
                node.port.onmessage = (ev) => {
                    if (!pipeline.stopped && ev && ev.data && ev.data.length > 0) {
                        onChunk(ctx.sampleRate | 0, targetCh, ev.data, ev.data.length | 0);
                    }
                };
                source.connect(node);
                node.connect(gain);
                gain.connect(ctx.destination);
                pipeline.node = node;
                pipeline.gain = gain;
            },
            () => { URL.revokeObjectURL(blobUrl); }
        );
    }

    if (typeof MediaStreamTrackProcessor === 'function') {
        try {
            const processor = new MediaStreamTrackProcessor({ track: track });
            const reader = processor.readable.getReader();
            pipeline.reader = reader;
            let firstRead = true;
            const pump = () => {
                if (pipeline.stopped) return;
                reader.read().then(
                    (res) => {
                        if (pipeline.stopped || !res || res.done) {
                            if (res && res.value && typeof res.value.close === 'function') res.value.close();
                            return;
                        }
                        const audioData = res.value;
                        const wasFirst = firstRead;
                        firstRead = false;
                        try {
                            const frames = audioData.numberOfFrames | 0;
                            const ch = Math.max(1, audioData.numberOfChannels | 0);
                            const sr = (audioData.sampleRate | 0) || sampleRate || 48000;
                            if (frames > 0) {
                                const targetCh = Math.max(1, Math.min(2, channelCount || ch));
                                const planar = [];
                                for (let c = 0; c < ch; c++) {
                                    const plane = new Float32Array(frames);
                                    audioData.copyTo(plane, { planeIndex: c, format: 'f32-planar' });
                                    planar.push(plane);
                                }
                                const pcm16 = new Int16Array(frames * targetCh);
                                for (let f = 0; f < frames; f++) {
                                    if (targetCh === 1) {
                                        let sum = 0;
                                        for (let ci = 0; ci < ch; ci++) sum += planar[ci][f];
                                        const sv = Math.max(-1, Math.min(1, sum / ch));
                                        pcm16[f] = Math.round(sv * 32767);
                                    } else {
                                        for (let co = 0; co < targetCh; co++) {
                                            const sc = co < ch ? co : 0;
                                            const svm = Math.max(-1, Math.min(1, planar[sc][f]));
                                            pcm16[f * targetCh + co] = Math.round(svm * 32767);
                                        }
                                    }
                                }
                                onChunk(sr, targetCh, pcm16, pcm16.length | 0);
                            }
                        } catch (_copyErr) {
                            if (wasFirst) {
                                if (typeof audioData.close === 'function') audioData.close();
                                try { reader.cancel(); } catch (_ce) {}
                                pipeline.reader = null;
                                startWorklet();
                                return;
                            }
                        }
                        if (typeof audioData.close === 'function') audioData.close();
                        pump();
                    },
                    () => {
                        if (!pipeline.stopped && firstRead) {
                            pipeline.reader = null;
                            startWorklet();
                        }
                    }
                );
            };
            pump();
            return;
        } catch (_procErr) {}
    }
    startWorklet();
}""")
private external fun wasmStartAudioCapturePipeline(
    trackId: String,
    sampleRate: Int,
    channelCount: Int,
    onChunk: (Int, Int, JsAny, Int) -> Unit
)

@JsFun("(onChanged) => { if (typeof navigator !== 'undefined' && navigator && navigator.mediaDevices && typeof navigator.mediaDevices.addEventListener === 'function') { navigator.mediaDevices.addEventListener('devicechange', () => onChanged()); } }")
private external fun wasmInstallDeviceChangeListener(onChanged: () -> Unit)

internal actual object WebMediaCaptureInterop {
    actual fun isMediaDevicesSupported(): Boolean = wasmIsMediaDevicesSupported()
    actual fun isDisplayMediaSupported(): Boolean = wasmIsDisplayMediaSupported()
    actual fun enumerateCachedDevicesEncoded(): String = wasmGetCachedDevices()
    actual fun refreshDevices(onComplete: (encoded: String) -> Unit) = wasmRefreshDevices(onComplete)
    actual fun requestUserMedia(
        audio: Boolean,
        video: Boolean,
        audioDeviceId: String,
        videoDeviceId: String,
        width: Int,
        height: Int,
        frameRate: Double,
        facingMode: String,
        sampleRate: Int,
        channelCount: Int,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) = wasmRequestUserMedia(
        audio,
        video,
        audioDeviceId,
        videoDeviceId,
        width,
        height,
        frameRate,
        facingMode,
        sampleRate,
        channelCount,
        onSuccess,
        onError
    )

    actual fun requestDisplayMedia(
        video: Boolean,
        audio: Boolean,
        width: Int,
        height: Int,
        frameRate: Double,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    ) = wasmRequestDisplayMedia(video, audio, width, height, frameRate, onSuccess, onError)

    actual fun stopTrack(trackId: String) = wasmStopTrack(trackId)
    actual fun setTrackEnabled(trackId: String, enabled: Boolean) = wasmSetTrackEnabled(trackId, enabled)
    actual fun startAudioCapturePipeline(
        trackId: String,
        sampleRate: Int,
        channelCount: Int,
        onPcm16Frame: (sampleRate: Int, channelCount: Int, samples: ShortArray) -> Unit
    ) {
        wasmStartAudioCapturePipeline(trackId, sampleRate, channelCount) { sr, ch, jsArr, len ->
            if (len > 0) {
                val samples = ShortArray(len) { idx -> wasmGetInt16(jsArr, idx).toShort() }
                onPcm16Frame(sr, ch, samples)
            }
        }
    }
    actual fun installDeviceChangeListener(onChanged: () -> Unit) = wasmInstallDeviceChangeListener(onChanged)
}
